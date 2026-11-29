#!/usr/bin/env node
/**
 * e2e-chain.mjs — 三端真实业务链路验收（顾客 → 匠人 → 顾客）
 *
 * 为什么用脚本而不是手工点：这条链路涉及 6 个接口、3 个身份、4 次状态变更，
 * 手工点只能证明"某一次成功"，脚本能证明"每次都能成功"，并把证据写成 JSON。
 *
 * 用法：
 *   node scripts/e2e-chain.mjs                     # 默认 http://127.0.0.1:8080/api/v1
 *   ZC_BASE=http://127.0.0.1:18080/api/v1 node scripts/e2e-chain.mjs
 *
 * 前置：
 *   · 后端已启动；数据库已执行 db/init（需要 S-DEV-01 店铺、T-P0001 作品、测试账号）
 *   · .env 中 DEV_LOGIN_ENABLED=true，DEV_LOGIN_CODE=123456，白名单含 4 个测试号
 *
 * 证据落盘：var/e2e-chain-run.json（每次覆盖，含时间戳与逐步响应摘要）
 *
 * 数据标识（便于事后识别与统计，不影响业务逻辑）：
 *   · client_request_id 以 `e2e-` 开头（幂等键，也是最强标识）
 *   · buyer_note 以 `[E2E]` 开头
 *   · 评价正文以 `[E2E]` 开头
 *   统计与核对用 `scripts/e2e-audit.sql`（只读），**不自动删除任何订单**。
 *
 * 重复执行策略：每次运行必然新建 1 单（支付/发货/收货需要一条全新的状态链），
 * 这是验收脚本的正常代价；因此不在脚本里做"清理"，而是靠标识 + 只读审计 SQL 统计。
 *
 * 不做什么：
 *   · 不修改任何金额（金额一律服务端计算，脚本只传 product_id + quantity）
 *   · 不绕过状态机（支付只走 mock-pay，发货/收货只走 status 接口）
 *   · 不清理数据（订单是真实业务记录，保留；重复执行会产生新订单，属预期）
 */
import { writeFileSync, mkdirSync } from 'node:fs';

const BASE = (process.env.ZC_BASE || 'http://127.0.0.1:8080/api/v1').replace(/\/+$/, '');
const DEV_CODE = process.env.ZC_DEV_CODE || '123456';
const BUYER_PHONE = '13800000001';
const ARTISAN_PHONE = '13800000004';

const steps = [];
let failed = 0;

function record(name, ok, detail) {
  steps.push({ step: name, ok, detail });
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}  ${detail || ''}`);
  if (!ok) failed += 1;
}

async function call(method, path, { token, body } = {}) {
  const headers = { 'content-type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { /* 非 JSON */ }
  return { status: res.status, json, text };
}

/** 取业务数据；code 非 0/200 视为失败。 */
function dataOf(res) {
  const code = res.json && res.json.code;
  if (code === 0 || code === 200) return res.json.data;
  return null;
}

/**
 * 登录并缓存 token。
 *
 * 为什么要缓存：验证码有同号 60 秒签发间隔（SMS_INTERVAL），每次跑脚本都重新登录
 * 会在 1 分钟内第二次失败——这不是接口坏了，而是频控在正常工作。
 * 缓存前先调 /auth/session 验证 token 仍有效，失效则重新登录。
 * 缓存文件在 var/（已 gitignore），只存 token 与 user_no，不存口令。
 */
const TOKEN_CACHE = new URL('../var/e2e-tokens.json', import.meta.url);

async function readCache() {
  try {
    const { readFileSync } = await import('node:fs');
    return JSON.parse(readFileSync(TOKEN_CACHE, 'utf8'));
  } catch {
    return {};
  }
}

async function writeCache(cache) {
  const { writeFileSync, mkdirSync } = await import('node:fs');
  mkdirSync(new URL('../var/', import.meta.url), { recursive: true });
  writeFileSync(TOKEN_CACHE, JSON.stringify(cache, null, 2), 'utf8');
}

async function login(phone) {
  const cache = await readCache();
  const cached = cache[phone];
  if (cached && cached.token) {
    const check = await call('GET', '/auth/session', { token: cached.token });
    const payload = dataOf(check);
    // /auth/session 返回 { account: {...} }；不同版本也可能直接返回 account。
    const account = payload && (payload.account || (payload.id ? payload : null));
    if (account && account.id) {
      console.log(`(reuse token) ${phone} → ${(cached.account && cached.account.userNo) || account.id}`);
      // 用缓存里的 account 快照做断言（含 userNo），避免依赖 session 接口的字段子集
      return { token: cached.token, account: cached.account || account };
    }
  }

  await call('POST', '/auth/sms-code', { body: { phone, scene: 'login' } });
  const res = await call('POST', '/auth/login/phone', { body: { phone, code: DEV_CODE } });
  const data = dataOf(res);
  if (!data || !data.token) {
    throw new Error(`登录失败 phone=${phone} status=${res.status} body=${res.text.slice(0, 200)}`);
  }
  cache[phone] = { token: data.token, account: data.account, at: Date.now() };
  await writeCache(cache);
  return { token: data.token, account: data.account };
}

async function main() {
  const startedAt = new Date().toISOString();
  console.log(`\n=== 执瓷三端链路验收 @ ${BASE} ===\n`);

  /* ---------- 0. 未登录基线：公开接口必须可用，私有接口必须 401 ---------- */
  const pub = await call('GET', '/catalog/categories');
  record('公开接口 /catalog/categories', pub.status === 200 && dataOf(pub) != null,
    `HTTP ${pub.status}`);

  const priv = await call('GET', '/orders');
  record('未登录访问 /orders 应 401', priv.status === 401, `HTTP ${priv.status}`);

  /* ---------- 1. 顾客登录 + 读取真实数据 ---------- */
  const buyer = await login(BUYER_PHONE);
  record('顾客登录（13800000001 → 顾客身份）',
    !!buyer.account && buyer.account.isAdmin !== true && buyer.account.isArtisan !== true,
    `id=${buyer.account && buyer.account.id} roles=${(buyer.account && buyer.account.roles || []).join('/')}`);

  const addrRes = await call('GET', '/addresses', { token: buyer.token });
  const addresses = dataOf(addrRes) || [];
  const addr = addresses.find((a) => a.isDefault) || addresses[0];
  record('顾客收货地址来自数据库', Array.isArray(addresses) && addresses.length > 0,
    `共 ${addresses.length} 条，选用 ${addr ? addr.id : '无'}`);
  if (!addr) throw new Error('没有可用收货地址，无法继续下单');

  /* ---------- 2. 下单（金额由服务端算） ---------- */
  const productNo = process.env.ZC_E2E_PRODUCT_NO || 'T-P0001';
  const productsRes = await call('GET', `/products?keyword=${encodeURIComponent('测试作品')}&page=1&size=20`);
  const productList = (dataOf(productsRes) || {}).list || [];
  const product = productList.find((p) => p.productNo === productNo);
  if (!product) throw new Error(`找不到可下单作品 ${productNo}（测试店 S-DEV-01 的测试作品）`);

  const requestId = `e2e-${Date.now()}`;
  const createRes = await call('POST', '/orders', {
    token: buyer.token,
    body: {
      client_request_id: requestId,
      items: [{ product_id: Number(product.id), quantity: 1 }],
      address_id: Number(addr.id),
      buyer_note: '[E2E] 链路验收下单',
    },
  });
  const order = dataOf(createRes);
  record('下单成功（初始状态 unpaid）',
    order != null && order.status === 'unpaid',
    order ? `${order.orderNo} 应付 ${order.payableAmount}` : `HTTP ${createRes.status} ${createRes.text.slice(0, 120)}`);
  if (!order) throw new Error('下单失败，链路终止');

  /* ---------- 3. 幂等：同 client_request_id 再下一次，必须返回同一单 ---------- */
  const dupRes = await call('POST', '/orders', {
    token: buyer.token,
    body: {
      client_request_id: requestId,
      items: [{ product_id: Number(product.id), quantity: 1 }],
      address_id: Number(addr.id),
    },
  });
  const dup = dataOf(dupRes);
  record('下单幂等（同 key 返回同一单）',
    dup != null && dup.orderNo === order.orderNo,
    dup ? dup.orderNo : `HTTP ${dupRes.status}`);

  /* ---------- 4. 支付（mock 通道；不得改变金额） ---------- */
  const payRes = await call('POST', `/orders/${order.orderNo}/mock-pay`, { token: buyer.token });
  const pay = dataOf(payRes);
  record('支付成功（payer=mock）',
    pay != null && (pay.status === 'paid' || pay.orderStatus === 'paid'),
    `HTTP ${payRes.status} provider=${pay && pay.provider} mock=${pay && pay.mock}`);

  const afterPay = await call('GET', `/orders/${order.orderNo}`, { token: buyer.token });
  const paidOrder = dataOf(afterPay);
  record('订单状态已落库为 paid',
    paidOrder != null && paidOrder.status === 'paid' && Number(paidOrder.paidAmount) === Number(order.payableAmount),
    paidOrder ? `status=${paidOrder.status} paid=${paidOrder.paidAmount}` : '读取失败');

  /* ---------- 5. 匠人发货 ---------- */
  const artisan = await login(ARTISAN_PHONE);
  record('匠人登录（13800000004 → 匠人身份）',
    !!artisan.account && artisan.account.isArtisan === true,
    `id=${artisan.account && artisan.account.id} roles=${(artisan.account && artisan.account.roles || []).join('/')}`);

  const artisanOrders = dataOf(await call('GET', '/orders?as=seller', { token: artisan.token })) || {};
  const sellerSees = (artisanOrders.list || []).some((o) => o.orderNo === order.orderNo);
  record('匠人订单列表能看到该单（as=seller，按店铺归属）', sellerSees,
    `匠人可见 ${(artisanOrders.list || []).length} 单`);

  const shipRes = await call('POST', `/orders/${order.orderNo}/status`, {
    token: artisan.token, body: { to: 'shipped', note: 'E2E 验收发货' },
  });
  const shipped = dataOf(shipRes);
  record('匠人发货（paid → shipped）',
    shipped != null && shipped.status === 'shipped',
    shipped ? `status=${shipped.status}` : `HTTP ${shipRes.status} ${shipRes.text.slice(0, 120)}`);

  /* ---------- 6. 顾客收货 ---------- */
  const doneRes = await call('POST', `/orders/${order.orderNo}/status`, {
    token: buyer.token, body: { to: 'completed', note: 'E2E 验收收货' },
  });
  const done = dataOf(doneRes);
  record('顾客确认收货（shipped → completed）',
    done != null && done.status === 'completed',
    done ? `status=${done.status}` : `HTTP ${doneRes.status} ${doneRes.text.slice(0, 120)}`);

  /* ---------- 7. 评价 ---------- */
  const reviewRes = await call('POST', '/reviews', {
    token: buyer.token,
    body: {
      order_no: order.orderNo,
      product_id: Number(product.id),
      stars: 5,
      text: '[E2E] 链路验收评价：釉色与描述一致，包装完好。',
      anon: false,
      imgs: [],
      tags: ['包装用心'],
    },
  });
  const review = dataOf(reviewRes);
  record('提交评价成功', review != null,
    review ? `reviewId=${review.id}` : `HTTP ${reviewRes.status} ${reviewRes.text.slice(0, 120)}`);

  const repeatReview = await call('POST', '/reviews', {
    token: buyer.token,
    body: { order_no: order.orderNo, product_id: Number(product.id), stars: 5, text: '重复提交应被拒绝' },
  });
  record('同一订单行不可重复评价（409）', repeatReview.status === 409, `HTTP ${repeatReview.status}`);

  /* ---------- 8. 读侧一致性：作品评价接口应能看到新评价 ---------- */
  const reviewsRes = await call('GET', `/products/${product.id}/reviews`);
  const reviews = dataOf(reviewsRes) || [];
  const seen = reviews.some((r) => String(r.id) === String(review && review.id));
  record('作品评价接口已包含新评价（真实读链路）', seen,
    `reviews=${reviews.length}`);

  /* ---------- 9. 足迹与会话（读接口已实装） ---------- */
  const history = dataOf(await call('GET', '/history', { token: buyer.token }));
  record('浏览足迹返回数组', Array.isArray(history), `条数=${Array.isArray(history) ? history.length : 'n/a'}`);

  const convs = dataOf(await call('GET', '/conversations', { token: buyer.token }));
  record('会话列表返回数组', Array.isArray(convs), `条数=${Array.isArray(convs) ? convs.length : 'n/a'}`);

  const board = dataOf(await call('GET', '/shops/S-DEV-01/messages'));
  record('店铺留言板公开可读', Array.isArray(board) && board.length > 0,
    `条数=${Array.isArray(board) ? board.length : 'n/a'}`);

  /* ---------- 10. 管理端（先过二次验证，再读真实数据；不写业务数据） ---------- */
  const admin = await login('13800000003');
  record('管理员登录（13800000003 → 管理员身份）',
    !!admin.account && admin.account.isAdmin === true,
    `id=${admin.account && admin.account.id} isAdmin=${admin.account && admin.account.isAdmin}`);

  // /admin/** 要求 step-up（二次验证）。这是安全控制，不是缺陷：
  // 未验证时返回 403/40302，前端据此弹验证框。脚本按同一路径走一遍，证明"验证后可读"。
  const statusRes = await call('GET', '/auth/admin-verify', { token: admin.token });
  const status = dataOf(statusRes) || {};
  if (!status.verified) {
    await call('POST', '/auth/admin-verify/sms-code', { token: admin.token });
    const verifyRes = await call('POST', '/auth/admin-verify', {
      token: admin.token, body: { code: process.env.ZC_STEP_UP_CODE || '654321' },
    });
    record('管理员二次验证（step-up）', dataOf(verifyRes) != null || verifyRes.status === 200,
      `HTTP ${verifyRes.status} ${verifyRes.status === 200 ? '' : (verifyRes.json && verifyRes.json.message) || ''}`);
  } else {
    record('管理员二次验证（step-up）', true, '会话仍有效，复用');
  }

  const accounts = await call('GET', '/admin/accounts?page=1&size=5', { token: admin.token });
  record('管理端账号列表（真实库）', accounts.status === 200 && dataOf(accounts) != null,
    `HTTP ${accounts.status} ${accounts.status === 200 ? '' : (accounts.json && accounts.json.message) || ''}`);

  const adminShops = await call('GET', '/admin/shops?page=1&size=5', { token: admin.token });
  record('管理端店铺列表（真实库）', adminShops.status === 200 && dataOf(adminShops) != null,
    `HTTP ${adminShops.status} ${adminShops.status === 200 ? '' : (adminShops.json && adminShops.json.message) || ''}`);

  const evidence = {
    base: BASE,
    startedAt,
    finishedAt: new Date().toISOString(),
    orderNo: order.orderNo,
    productId: String(product.id),
    productNo: product.productNo,
    total: steps.length,
    passed: steps.filter((s) => s.ok).length,
    failed,
    steps,
  };
  mkdirSync('var', { recursive: true });
  writeFileSync('var/e2e-chain-run.json', JSON.stringify(evidence, null, 2), 'utf8');

  console.log(`\n=== 汇总：${evidence.passed}/${evidence.total} 通过，失败 ${failed} ===`);
  console.log(`证据：var/e2e-chain-run.json\n`);
  process.exit(failed === 0 ? 0 : 1);
}

main().catch((e) => {
  console.error('\n[ABORT]', e.message);
  process.exit(2);
});
