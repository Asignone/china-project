#!/usr/bin/env node
/**
 * 接口契约巡检：逐个打真实路由，确认「前端契约里的每条路径都已注册」。
 *
 * 用法（**必须**指向隔离实例，没有默认地址）：
 *   node scripts/contract-check.mjs http://127.0.0.1:18090    # 直接跑需已有隔离实例的 attestation
 *   node scripts/contract-check.mjs --out=var/contract-check-run.json
 *   node scripts/contract-check.mjs --full-no-token  # 60 条受保护路由全部做"无 token"检查
 *   node scripts/contract-check.mjs --sample=20      # 未认证抽样条数（默认按前缀自动取 13 条）
 *
 * 隔离约束（W5 数据库隔离整改）：巡检会真实登录 + step-up + 上报广告事件（必然写库），
 * 因此目标实例必须能自证"跑在隔离库上"，否则拒绝执行（exit 3）。
 *
 * 统计口径（逐门更新，当前 = W6-6 后，合计 135 条）：
 *   · 已实现 127 条 = 公开业务 15 条（期望 200，含 P1 的 GET /shops/{sid}/profile）
 *     + 认证/资料/我的店铺/媒体写/个人数据/商品写/管理端/交易/评价/售后 110 条（无 token 期望 401/40101）
 *     + 公开资源 2 条（媒体读取样本不存在 404/40401、微信登录缺 code 400/40001）
 *   · 占位   8 条 = 公开 0 条 + 受保护 8 条（有效 token 需为 501/50100）
 *
 * 口径变更登记（M08：每次变更都要评审，禁止为了"通过"而改数字）：
 *   · G0b 基线 85 / 20 / 65
 *   · G3（T0-3）86 / 23 / 63 —— 2 条占位转实装（POST /shops/applications、
 *     GET /shops/applications/mine）+ 1 条新增（GET /merchant/shop），与 V4 §16.4 一致
 *   · G5（T0-4）87 / 24 / 63 —— 新增 POST /shops/applications/{no}/withdraw 转实装
 *   · G6（T0-5）88 / 25 / 63 —— 新增 POST /admin/shops/applications/{no}/decide 转实装
 *   · G7（T0-6）91 / 29 / 62 —— admin-verify 由占位转实装 + 3 条新增（sms-code / GET / DELETE）
 *   · G9（T0-9）91 / 29 / 62 —— 仅接线，总数不变；GET /shops/{sid}/profile 由"受保护占位"
 *     改判为"公开占位"（无 token 由 401 变 501，证明 permitAll 生效）
 *   · P1（2026-11-13）91 → 97：GET /shops/{sid}/profile 由公开占位转实装；PATCH /shops/{sid}
 *     与 PATCH /products/{id} 由受保护占位转实装（后者改名为 PATCH /products/{id}/profile）；
 *     新增 GET /merchant/shops、GET /merchant/shops/{sid}/profile、PATCH /shops/{sid}/profile、
 *     POST /media/upload、DELETE /media/**、GET /media/**（最后一类单列为"公开资源"，
 *     样本 key 不存在时期望 404，用于证明"路由存在且公开"，不冒充 200）。
 *   · T-OPT（2026-11-13）**数量不变 91/29/62，只改执行方式**（D7）：
 *       受保护占位的"无 token 401"由 60 条全打改为**每前缀抽样**（默认 13 条），
 *       其余路由的鉴权依据改由 `SecurityPathsStubAuditTest` 在 **matcher 层**逐条断言
 *       （isProtected == true）。"有效 token 501" 仍 **60 条全打**，一条不少。
 *       请求数 155 → 约 105，覆盖不减：每条路由仍有一条确定的鉴权依据（HTTP 或 matcher）。
 *   · B 线（2026-11-13）97 → 97（总数不变，只做分类迁移）：地址 5 + 购物车 6 + 收藏 6 共 17 条
 *     由"受保护占位"转为"已实现登录态"，即 implementedAuth 22 → 39、stubProtected 58 → 41。
 *     迁移依据是本轮实装（AddressController / CartController / FavoriteController 不再 501），
 *     它们仍然要求登录态（无 token 401/40101），因此**不需要**改 SecurityPaths.java，
 *     也不改变任何公开路由。业务行为断言（跨用户隔离 / 幂等 / 库存）不在本脚本，
 *   · P2（2026-11-13）97 → 97（总数不变，只做分类迁移）：`GET /products/{id}/profile`
 *     由"受保护占位"转为"已实现登录态"（无 token 401/40101；带 token 非店主 404/40401，
 *     由 p0-permission 的 B2-09 断言），即 implementedAuth 39 → 40、stubProtected 41 → 40。
 *   · 第三阶段（2026-11-13）97 → **128**（补齐台账缺口，非放宽断言）：新增 31 条已实现路由
 *     —— P2 商品管理 6（`POST /products`、`PATCH|DELETE /products/{id}`、
 *     `POST /products/{id}/status`、`GET /merchant/shops/{sid}/products[/{id}]`）、
 *     P3 商品审核 3（`GET /admin/products`、`GET /admin/products/{id}`、
 *     `POST /admin/products/{id}/audit`）、P6 公告/活动/设置 22。
 *     全部为"已实现 + 受保护"，无 token 一律 401/40101，因此计入 implementedAuth（40 → 71），
 *     不新增类别、不改任何 matcher、不改任何业务行为。
 *     逐条分类与"为什么不是占位/不是重复"的判定见
 *     `D:/陶瓷公司/chinaproject/05-收敛/执瓷-第三阶段-契约收敛核对-V1.md`。
 *
 *   · W6-2（2026-11-16）135 → 135（总数不变，只做分类迁移）：个人域与登录补齐 9 条写接口落地，
 *     其中 12 条由"受保护占位"迁入"已实现登录态"（`POST /auth/bind-phone` + 足迹 4 条 +
 *     会话/消息 5 条 + 店铺留言 2 条；无 token 一律 401/40101），
 *     `POST /auth/login/wechat` 由"公开占位"迁入"公开资源"（缺 code → 400/40001）。
 *     implementedAuth 81 → 93、stubProtected 37 → 25、stubPublic 1 → 0、implementedPublic 1 → 2。
 *     迁移依据是本轮实装（HistoryController / MessageController / AuthController 不再 501）；
 *     写行为的业务断言不在本脚本，由 `scripts/w6-2-personal-writes-acceptance.mjs` 承担（58 步）。
 *
 *   · W6-3（2026-11-16）135 → 135（总数不变，只做分类迁移）：券域 6 条写接口落地
 *     （模板 4 + 领券 1 + 店铺范围 1），全部由"受保护占位"迁入"已实现登录态"。
 *     其中 4 条模板写同时进入 ADMIN 分区（{@code SecurityPaths.ADMIN_AREA}）并纳管
 *     "仅写方法"的 step-up（{@code WebConfig.STEP_UP_WRITE_ONLY_PATTERNS}）——
 *     修掉审计 G-01「任何登录用户可发券」的分区缺口；同一路径的 GET 仍只要求登录态。
 *     implementedAuth 93 → 99、stubProtected 25 → 19。业务断言见
 *     `scripts/w6-3-coupon-writes-acceptance.mjs`。
 *
 *   · W6-4（2026-11-16）135 → 135（净 0，两处反向变化）：
 *     ① **删除** `POST /coupons/mine/{id}/consume`（契约冻结 F-04：核销内部化到下单事务）→ 134；
 *     ② **新增** `POST /orders/{no}/mock-pay`（仅 `@Profile("!prod")` 注册，生产不存在该路由）→ 135；
 *     ③ 订单三条写（下单/状态/改单）由"受保护占位"迁入"已实现登录态"。
 *     implementedAuth 99 → 103、stubProtected 19 → 15。业务断言见
 *     `scripts/w6-4-order-acceptance.mjs`。
 *
 *   · W6-5（2026-11-16）135 → 135（总数不变，只做分类迁移）：评价 3 条由"受保护占位"
 *     迁入"已实现登录态"（`POST /reviews`、`GET|POST /reviews/mine/orders`；
 *     无 token 一律 401/40101）。implementedAuth 103 → 106、stubProtected 15 → 12。
 *     业务断言（归属 / completed 限定 / 重复 409 / 内容与图片校验）见
 *     `scripts/w6-5-review-acceptance.mjs`。
 *
 *   · W6-6（2026-11-16）135 → 135（总数不变，只做分类迁移）：售后 4 条由"受保护占位"
 *     迁入"已实现登录态"（`GET|POST /aftersales`、`GET /aftersales/{no}`、
 *     `POST /aftersales/{no}/status`；无 token 一律 401/40101）。implementedAuth 106 → 110、
 *     stubProtected 12 → 8。业务断言（归属 / 状态限定 / 金额 ≤ 实付 / 非退款边白名单）见
 *     `scripts/w6-6-aftersale-acceptance.mjs`。
 *
 *   · P0-1（2026-11-16）135 → 135（总数不变，只做分类迁移）：最后 8 条读侧占位实装，
 *     迁入"已实现登录态"（`GET /orders`、`GET /orders/{no}`、`GET /orders/{no}/logistics`、
 *     `GET /coupons/templates`、`GET /coupons/templates/{id}`、`GET /coupons/mine`、
 *     `GET /shops/{sid}/coupon-scopes`、`GET /shops/{sid}/coupon-scopes/{tplId}`；
 *     无 token 一律 401/40101）。implementedAuth 110 → 118、stubProtected 8 → 0。
 *
 * 判定基准（不因实现进度放宽）：
 *   · 200 + code=0                 → 已实现且可用
 *   · 401 + 40101 / 400 + 40001    → 已实现，但需登录或缺参数（**不是**未实现）
 *   · 501 + 50100                  → 契约占位（前置未就绪）
 *   · 404 或其它                   → 失败：路由缺失 / 路径写错 / 鉴权配置回退
 *
 * 路由清单来源（唯一机器事实）：
 *   `src/test/resources/contract-routes.json` —— 本脚本与 Java 的
 *   `SecurityPathsStubAuditTest` 共用同一份，避免 Node / Java 各写一份导致口径漂移。
 *
 * 凭证获取：不硬编码 token。脚本按项目既有约定走 dev 登录
 * （白名单手机号 → 取验证码 → 登录取 token），手机号/验证码优先取环境变量，
 * 其次读工程根目录 .env 的 DEV_LOGIN_* 。取不到 token 时，受保护占位的
 * "带 token 501" 会被标记为未验证（不是通过），并在汇总里显式列出。
 *
 * 结论与退出码（三态，未验证项不计入通过）：
 *   · PASS       = 有断言失败? 否 + 有未验证项? 否  → exit 0，输出"全部路由与前端契约一致"
 *   · INCOMPLETE = 有断言失败? 否 + 有未验证项? 是  → exit 2，**不**输出全部通过文案
 *   · FAIL       = 有断言失败                        → exit 1
 *
 * 计时（T-OPT）：新增 `timing`（totalMs + 各阶段），只写进 --out JSON 与一行摘要，
 *   不参与任何断言、不改变退出码。
 */

import { existsSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { createTimer, formatTiming } from './lib/timing.mjs';
import { parseBaseUrl, requireWriteTarget, failClosed } from './lib/db-guard.mjs';

const SCRIPT = 'contract-check.mjs';

const argv = process.argv.slice(2);
const flags = new Map(
  argv.filter((a) => a.startsWith('--')).map((a) => {
    const [k, v = 'true'] = a.replace(/^--/, '').split('=');
    return [k, v];
  })
);
const BASE = (() => {
  const raw = flags.get('base') || argv.find((a) => !a.startsWith('--')) || '';
  try {
    return parseBaseUrl(raw, { label: 'contract-check base URL' }).base;
  } catch (e) {
    return failClosed(SCRIPT, e);
  }
})();
const OUT = flags.get('out') || null;
const FULL_NO_TOKEN = flags.get('full-no-token') === 'true';
const SAMPLE_N = Number(flags.get('sample') || 0) || null;

/* 隔离闸：巡检会写 last_login_at / admin_step_up_session / admin_operation_log / ad_event。 */
const GUARD = requireWriteTarget({ script: SCRIPT, base: BASE, purpose: '契约巡检（登录 + step-up + 广告事件）' });
console.log(`[${SCRIPT}] ${GUARD.banner}`);

/* ============================================================
 * 0. 路由清单（唯一来源：contract-routes.json）
 * ============================================================ */

const ROUTES_FILE = new URL('../src/test/resources/contract-routes.json', import.meta.url);
const ROUTES = JSON.parse(readFileSync(ROUTES_FILE, 'utf8'));

/** 统一成对象：body 缺省/null 一律视为"不发送"，保持与旧脚本完全一致的请求形状。 */
const row = ([method, path, body]) => ({ method, path, body: body === null ? undefined : body });

const DONE = ROUTES.done.map(row);
const IMPLEMENTED_AUTH = ROUTES.implementedAuth.map(([m, p, b, s, c]) => ({ ...row([m, p, b]), wantStatus: s, wantCode: c }));
const IMPLEMENTED_PUBLIC = (ROUTES.implementedPublic || []).map(([m, p, b, s, c]) => ({ ...row([m, p, b]), wantStatus: s, wantCode: c }));
const STUB_PUBLIC = ROUTES.stubPublic.map(row);
const STUB_PROTECTED = ROUTES.stubProtected.map(row);
const EXPECTED = ROUTES.expect;

/**
 * 未认证抽样：按路径首段分组，每组取第一条（组内第一条即代表该前缀的拦截行为）。
 * 抽样是**从 60 条里派生**的，不另写一份清单，避免漂移。
 */
function pickNoTokenSample(list) {
  const seen = new Set();
  const out = [];
  for (const item of list) {
    const seg = item.path.split('/').filter(Boolean)[0] || '';
    if (seen.has(seg)) continue;
    seen.add(seg);
    out.push(item);
  }
  return SAMPLE_N ? out.slice(0, SAMPLE_N) : out;
}
const NO_TOKEN_SAMPLE = FULL_NO_TOKEN ? STUB_PROTECTED : pickNoTokenSample(STUB_PROTECTED);

/* ============================================================
 * HTTP
 * ============================================================ */

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function hit(method, path, body, token) {
  const init = { method, headers: { 'content-type': 'application/json' } };
  const needsBody = method === 'POST' || method === 'PUT' || method === 'PATCH';
  if (body !== undefined) init.body = JSON.stringify(body);
  else if (needsBody) init.body = '{}';
  if (token) init.headers.authorization = 'Bearer ' + token;

  const res = await fetch(BASE + '/api/v1' + path, init);
  let json = null;
  try { json = await res.json(); } catch (e) { /* 非 JSON */ }
  return { status: res.status, body: json };
}

/* ============================================================
 * 开发环境凭证（不硬编码 token）
 * ============================================================ */

/** 读取工程根目录 .env（只取白名单号码与固定码；不存在也不报错） */
function readDotEnv() {
  const map = {};
  try {
    const text = readFileSync(new URL('../.env', import.meta.url), 'utf8');
    for (const line of text.split(/\r?\n/)) {
      const m = /^([A-Za-z0-9_]+)=(.*)$/.exec(line.trim());
      if (m) map[m[1]] = m[2].trim();
    }
  } catch (e) { /* 无 .env：交由环境变量兜底 */ }
  return map;
}

/** 白名单号码规范化：去掉 +86 / 0086 / 86 前缀与分隔符 */
function normalizePhone(raw) {
  if (!raw) return null;
  let s = String(raw).trim().replace(/[\s\u3000\-.(（)）]/g, '');
  if (s.startsWith('+86')) s = s.slice(3);
  else if (s.startsWith('0086')) s = s.slice(4);
  else if (s.startsWith('86') && s.length === 13) s = s.slice(2);
  return /^1[3-9]\d{9}$/.test(s) ? s : null;
}

/**
 * 走 dev 登录拿 token：
 * ① POST /auth/sms-code {phone} → 响应里的 devCode（dev 固定码，由服务端给出）
 * ② POST /auth/login/phone {phone, code} → token
 *
 * 会依次尝试白名单里的号码，**优先选管理员账号**：
 * /admin/** 这类受保护占位由 SecurityConfig 要求 ROLE_ADMIN，
 * 用顾客 token 会得到 403（那是正确的授权行为，不是路由缺失），
 * 因此巡检必须持管理员凭证才能断言 501。
 *
 * @returns {{token: string|null, phone: string|null, role: string|null, reason: string}}
 */
/**
 * 复用 p0-permission 的 dev token 缓存（同一台机、同一 dev 环境）。
 *
 * 为什么：验证码同号 60s 冷却会让"刚跑过 p0-permission 再跑契约巡检"白等 47–61s，
 * 而两个脚本要的其实是同一批开发账号。这里读同一份缓存，用 2 个只读请求确认
 * "token 仍有效 + 是管理员"，避免重复发码。缓存不可用则完全退回原登录路径。
 *
 * 安全性：token 只在本进程内使用，不打印；缓存文件本身由 p0-permission 维护。
 */
function readP0TokenCache() {
  const file = path.join(tmpdir(), 'zhichi-p0-tokens.json');
  try {
    if (!existsSync(file)) return [];
    const ageMs = Date.now() - statSync(file).mtimeMs;
    if (ageMs > 100 * 60 * 1000) return [];          // 与 p0 的 100 分钟 TTL 对齐
    const all = JSON.parse(readFileSync(file, 'utf8')) || {};
    // 结构：{ <key16>: { at, tokens: { userNo: { token, phone, roles } } } }
    // key 由 BASE + 白名单哈希得到，这里不重算，只要 at 新鲜就收（同机同环境）。
    const out = [];
    for (const entry of Object.values(all)) {
      if (!entry || !entry.tokens || typeof entry.at !== 'number') continue;
      if (Date.now() - entry.at > 100 * 60 * 1000) continue;
      for (const t of Object.values(entry.tokens)) {
        if (t && t.token) out.push(t);
      }
    }
    return out;
  } catch {
    return [];
  }
}

async function acquireDevToken(dotenv) {
  // ① 先试缓存（0 次发码）
  const cachedList = readP0TokenCache();
  let cachedFallback = null;
  for (const c of cachedList) {
    const sess = await hit('GET', '/auth/session', undefined, c.token);
    if (!(sess.status === 200 && sess.body && sess.body.code === 0)) continue;
    // 管理员判定：能过 /admin/** 的角色门（40302=管理员但未 step-up；40301=非管理员）。
    // 200 也必须算管理员：P3 已实装 `GET /admin/accounts`，管理员 + 有效 step-up 现在返回
    // 200 列表，不再是 501 占位。仍保留 501 分支是为了兼容"该路由回退成占位"的历史环境。
    // 若不认 200，会把已 step-up 的管理员误判成非管理员，回退到顾客 token，
    // 进而让 coupon-scopes 这类 ARTISAN|ADMIN 路由得到 40301（实测踩到过）。
    const probe = await hit('GET', '/admin/accounts', undefined, c.token);
    const isAdmin = probe.status === 200
      || probe.status === 501
      || (probe.status === 403 && probe.body && probe.body.code === 40302);
    if (isAdmin) {
      return { token: c.token, phone: c.phone || null, role: 'admin', reason: 'cache' };
    }
    if (!cachedFallback) cachedFallback = { token: c.token, phone: c.phone || null, role: 'cached' };
  }
  if (cachedFallback) return { ...cachedFallback, reason: 'cache(fallback，非管理员)' };

  const rawList = [];
  if (process.env.CONTRACT_PHONE) rawList.push(process.env.CONTRACT_PHONE);
  for (const item of (dotenv.DEV_LOGIN_WHITELIST || '').split(',')) rawList.push(item);

  const phones = [];
  for (const raw of rawList) {
    const p = normalizePhone(raw);
    if (p && !phones.includes(p)) phones.push(p);
  }
  if (phones.length === 0) {
    return { token: null, phone: null, role: null,
      reason: '未找到可用的开发登录白名单号码（CONTRACT_PHONE / DEV_LOGIN_WHITELIST）' };
  }

  const fixedCode = process.env.CONTRACT_CODE || dotenv.DEV_LOGIN_CODE || '';
  let fallback = null;   // 任意角色的可用 token
  let admin = null;      // 管理员 token（优先）
  const reasons = [];

  for (const phone of phones) {
    let code = fixedCode;
    let sms = await hit('POST', '/auth/sms-code', { phone });

    // 40006 = 同号 60s 冷却：等冷却结束再申请，否则会拿上一次已被消费的 challenge 去登录，
    // 得到 40002（验证码失效）。这里按服务端返回的 retryAfter 精确等待，最多重试一次。
    if (sms.status === 429 && sms.body && sms.body.code === 40006) {
      const retryAfter = Math.min(65, Number((sms.body.data && sms.body.data.retryAfter) || 60));
      console.log(`  · ${phone.slice(0, 3)}****${phone.slice(-4)} 处于验证码冷却，等待 ${retryAfter}s 后重试`);
      await sleep((retryAfter + 1) * 1000);
      sms = await hit('POST', '/auth/sms-code', { phone });
    }

    if (sms.status === 200 && sms.body && sms.body.data && sms.body.data.devCode) {
      code = sms.body.data.devCode;
    }

    const login = await hit('POST', '/auth/login/phone', { phone, code });
    const data = login.body && login.body.data;
    if (!data || !data.token) {
      reasons.push(`${phone.slice(0, 3)}****${phone.slice(-4)} 登录失败 ${login.status}/${login.body && login.body.code}`);
      continue;
    }
    const account = data.account || {};
    const candidate = { token: data.token, phone, role: account.role || null };
    if (account.isAdmin === true) {
      admin = candidate;
      break;                      // 拿到管理员即可停止
    }
    if (!fallback) fallback = candidate;
  }

  const picked = admin || fallback;
  if (!picked) {
    return { token: null, phone: null, role: null, reason: reasons.join('；') || '白名单号码均无法登录' };
  }
  return { ...picked, reason: 'ok' };
}

/**
 * 管理员 step-up（T0-6）：让 admin token 具备调用 `/admin/**` 的第二步凭证。
 *
 * 为什么巡检需要它：G7 起 `/admin/**` 在"角色通过"之后还要过 step-up 门，
 * 没有 step-up 的 admin token 调 `/admin/accounts` 会得到 403/40302 而不是 501/50100。
 * 这是**正确的授权行为**，不是路由缺失；巡检要么先把门打开，要么显式记为未验证，
 * 绝不能把 40302 当成通过（那就等于放弃了这条断言）。
 */
async function ensureStepUp(token, dotenv) {
  const code = process.env.CONTRACT_STEP_UP_CODE || dotenv.DEV_STEP_UP_CODE || '';
  if (!code) {
    return { ok: false, reason: '未配置 DEV_STEP_UP_CODE / CONTRACT_STEP_UP_CODE' };
  }

  // 已有有效会话就直接用：step-up 发码同样受 60s 同号冷却，连跑两次没必要重开一次会话。
  const status0 = await hit('GET', '/auth/admin-verify', undefined, token);
  const d0 = status0.body && status0.body.data;
  if (status0.status === 200 && d0 && d0.verified === true) {
    return { ok: true, cached: true, expiresAt: d0.expiresAt };
  }

  let sms = await hit('POST', '/auth/admin-verify/sms-code', {}, token);
  if (sms.status === 429 && sms.body && sms.body.code === 40006) {
    const retryAfter = Math.min(65, Number((sms.body.data && sms.body.data.retryAfter) || 60));
    await sleep((retryAfter + 1) * 1000);
    sms = await hit('POST', '/auth/admin-verify/sms-code', {}, token);
  }
  if (sms.status !== 200) {
    return { ok: false, reason: `step-up sms-code ${sms.status}/${sms.body && sms.body.code}` };
  }

  const verify = await hit('POST', '/auth/admin-verify', { code }, token);
  const data = verify.body && verify.body.data;
  if (verify.status !== 200 || !data || data.verified !== true) {
    return { ok: false, reason: `step-up verify ${verify.status}/${verify.body && verify.body.code}` };
  }
  return { ok: true, expiresAt: data.expiresAt };
}

/* ============================================================
 * 巡检
 * ============================================================ */
async function main() {
  const t = createTimer();
  console.log(`\n== 接口契约巡检 @ ${BASE} ==`);
  const fails = [];
  const skips = [];
  const tally = {
    done: { pass: 0, fail: 0 },
    implementedAuth: { pass: 0, fail: 0 },
    implementedPublic: { pass: 0, fail: 0 },
    stubPublic: { pass: 0, fail: 0 },
    protectedToken: { pass: 0, fail: 0, skip: 0 },
    protectedNoToken: { pass: 0, fail: 0, executed: 0, total: STUB_PROTECTED.length },
  };

  // 统计口径自检：数量对不上说明清单被改坏了，必须先暴露出来
  const actual = {
    done: DONE.length,
    implementedAuth: IMPLEMENTED_AUTH.length,
    implementedPublic: IMPLEMENTED_PUBLIC.length,
    stubPublic: STUB_PUBLIC.length,
    stubProtected: STUB_PROTECTED.length,
  };
  const actualTotal = actual.done + actual.implementedAuth + actual.implementedPublic
    + actual.stubPublic + actual.stubProtected;
  const countOk = actual.done === EXPECTED.done
    && actual.implementedAuth === EXPECTED.implementedAuth
    && actual.implementedPublic === EXPECTED.implementedPublic
    && actual.stubPublic === EXPECTED.stubPublic
    && actual.stubProtected === EXPECTED.stubProtected
    && actualTotal === EXPECTED.total;
  if (!countOk) {
    fails.push(`路由清单数量异常：${JSON.stringify(actual)} 合计 ${actualTotal}（期望 ${JSON.stringify(EXPECTED)}）`);
  }

  // ---------- 1. 原有 14 条已实现公开路由：200 ----------
  t.start('http:done');
  console.log(`\n[已实现 · 期望 200] 共 ${DONE.length} 条`);
  for (const { method: m, path: p, body: b } of DONE) {
    const r = await hit(m, p, b);
    const ok = r.status === 200 && r.body && r.body.code === 0;
    if (ok) tally.done.pass += 1; else tally.done.fail += 1;
    if (!ok) fails.push(`${m} ${p} → ${r.status}/${r.body && r.body.code} ${r.body && r.body.message}`);
    console.log(`  ${ok ? '\u2713' : '\u2717'} ${m.padEnd(6)} ${p}  (${r.status})`);
  }
  t.end('http:done');

  // ---------- 2. 新增已实现：401 或 400 ----------
  // 先探测 dev 登录开关：关闭时 /auth/sms-code 与 /auth/login/phone 的既定行为是
  // 403/40310（DEV_LOGIN_DISABLED），而不是 400/40001。这不是放宽断言，
  // 而是环境分支：两种情况下都要求精确的 status + code 组合。
  t.start('probe:dev-login');
  const devProbe = await hit('POST', '/auth/sms-code', {});
  const devLoginEnabled = !(devProbe.status === 403 && devProbe.body && devProbe.body.code === 40310);
  t.end('probe:dev-login');
  if (!devLoginEnabled) {
    console.log('\n  注意：开发登录未启用（sms-code 返回 403/40310），'
      + '两条登录前置接口按非开发环境预期 403/40310 校验。');
  }

  t.start('http:implemented-auth');
  console.log(`\n[已实现 · 期望 401/400（需登录或缺参，非未实现）] 共 ${IMPLEMENTED_AUTH.length} 条`);
  for (const { method: m, path: p, body: b, wantStatus, wantCode } of IMPLEMENTED_AUTH) {
    const devGateRoute = (p === '/auth/sms-code' || p === '/auth/login/phone');
    const expStatus = (!devLoginEnabled && devGateRoute) ? 403 : wantStatus;
    const expCode = (!devLoginEnabled && devGateRoute) ? 40310 : wantCode;

    const r = await hit(m, p, b);
    const gotCode = r.body && r.body.code;
    const ok = r.status === expStatus && gotCode === expCode;
    if (ok) tally.implementedAuth.pass += 1; else tally.implementedAuth.fail += 1;
    if (!ok) {
      fails.push(`${m} ${p} → ${r.status}/${gotCode}（期望 ${expStatus}/${expCode}）`);
    }
    console.log(`  ${ok ? '\u2713' : '\u2717'} ${m.padEnd(6)} ${p}  (${r.status}/${gotCode}) 期望 ${expStatus}/${expCode}`);
  }
  t.end('http:implemented-auth');

  // ---------- 2b. 公开已实现：样本不存在时 404/40401 ----------
  // 为什么单列一类："路由存在且公开"与"资源存在"是两件事。
  // 媒体读取的样本 key 不存在，正确行为是 404（而不是 401 未登录、也不是 501 未实现）。
  t.start('http:implemented-public');
  console.log(`\n[已实现 · 公开 · 期望 ${IMPLEMENTED_PUBLIC.length} 条按样本返回 404]`);
  for (const { method: m, path: p, body: b, wantStatus, wantCode } of IMPLEMENTED_PUBLIC) {
    const r = await hit(m, p, b);
    const gotCode = r.body && r.body.code;
    const ok = r.status === wantStatus && gotCode === wantCode;
    if (ok) tally.implementedPublic.pass += 1; else tally.implementedPublic.fail += 1;
    if (!ok) fails.push(`${m} ${p} → ${r.status}/${gotCode}（期望 ${wantStatus}/${wantCode}）`);
    console.log(`  ${ok ? '\u2713' : '\u2717'} ${m.padEnd(6)} ${p}  (${r.status}/${gotCode})`);
  }
  t.end('http:implemented-public');

  // ---------- 3. 公开占位：501 ----------
  t.start('http:stub-public');
  console.log(`\n[占位 · 公开 · 期望 501] 共 ${STUB_PUBLIC.length} 条`);
  for (const { method: m, path: p, body: b } of STUB_PUBLIC) {
    const r = await hit(m, p, b);
    const ok = r.status === 501 && r.body && r.body.code === 50100;
    if (ok) tally.stubPublic.pass += 1; else tally.stubPublic.fail += 1;
    if (!ok) fails.push(`${m} ${p} → ${r.status}/${r.body && r.body.code}（期望 501/50100）`);
    console.log(`  ${ok ? '\u2713' : '\u2717'} ${m.padEnd(6)} ${p}  (${r.status}/${r.body && r.body.code})`);
  }
  t.end('http:stub-public');

  // ---------- 4. 凭证 ----------
  t.start('auth:login');
  const dotenv = readDotEnv();
  const auth = devLoginEnabled
    ? await acquireDevToken(dotenv)
    : { token: null, phone: null, role: null, reason: '开发登录未启用，无法按既定约定获取开发 token' };
  const token = auth.token;
  t.end('auth:login');

  t.start('auth:step-up');
  // G7：/admin/** 还需 step-up。拿不到就只影响该前缀的"带 token 501"断言，记为未验证。
  const stepUp = token ? await ensureStepUp(token, dotenv) : { ok: false, reason: '无 token' };
  t.end('auth:step-up');
  if (token) {
    const how = stepUp.ok ? (stepUp.cached ? '复用有效会话' : '本次新开') : '未通过';
    console.log(`  step-up：${stepUp.ok ? `已通过 · ${how}（到期 ${stepUp.expiresAt}）` : `未通过（${stepUp.reason}）`}`);
  }

  // ---------- 5. 受保护占位 · 有效 token 501（60 条全打，一条不少） ----------
  t.start('http:protected-token');
  console.log(`\n[占位 · 受保护 · 有效 token 期望 501/50100] 共 ${STUB_PROTECTED.length} 条`);
  if (!token) {
    skips.push(`受保护占位的"带 token 501"未验证：${auth.reason}`);
    tally.protectedToken.skip = STUB_PROTECTED.length;
    console.log(`  ! 未取得有效开发 token（${auth.reason}）→ 本轮跳过，不计为通过`);
  } else {
    const who = auth.phone ? `${auth.phone.slice(0, 3)}****${auth.phone.slice(-4)}` : '（缓存）';
    console.log(`  凭证：${auth.reason === 'cache' || auth.reason.startsWith('cache') ? '复用缓存 token' : 'dev 登录成功'}`
      + `（手机号 ${who}，角色 ${auth.role}，token 长度 ${token.length}）`);
    for (const { method: m, path: p, body: b } of STUB_PROTECTED) {
      // G7：/admin/** 需要 step-up。没拿到就记为未验证（不计通过），不得判 FAIL，
      // 也不得反过来放宽期望——40302 是"权限门正确"，但无法证明"实现未就绪"。
      if (!stepUp.ok && p.startsWith('/admin')) {
        skips.push(`${m} ${p}（带 token）未验证：${stepUp.reason}`);
        tally.protectedToken.skip += 1;
        continue;
      }
      const r = await hit(m, p, b, token);
      const ok = r.status === 501 && r.body && r.body.code === 50100;
      if (ok) tally.protectedToken.pass += 1; else tally.protectedToken.fail += 1;
      if (!ok) fails.push(`${m} ${p}（带 token）→ ${r.status}/${r.body && r.body.code}（期望 501/50100）`);
    }
    console.log(`  通过：${tally.protectedToken.pass}/${STUB_PROTECTED.length}`);
  }
  t.end('http:protected-token');

  // ---------- 6. 受保护占位 · 未认证（抽样；其余路由由 matcher 单测覆盖） ----------
  t.start('http:protected-no-token');
  const modeLabel = FULL_NO_TOKEN ? '全量' : '抽样';
  console.log(`\n[占位 · 受保护 · 无 token 期望 401/40101] ${modeLabel} ${NO_TOKEN_SAMPLE.length}/${STUB_PROTECTED.length} 条`);
  for (const { method: m, path: p, body: b } of NO_TOKEN_SAMPLE) {
    const r = await hit(m, p, b);
    const ok = r.status === 401 && r.body && r.body.code === 40101;
    tally.protectedNoToken.executed += 1;
    if (ok) tally.protectedNoToken.pass += 1; else tally.protectedNoToken.fail += 1;
    if (!ok) fails.push(`${m} ${p}（无 token）→ ${r.status}/${r.body && r.body.code}（期望 401/40101）`);
  }
  console.log(`  通过：${tally.protectedNoToken.pass}/${tally.protectedNoToken.executed}`);
  if (!FULL_NO_TOKEN) {
    const rest = STUB_PROTECTED.length - tally.protectedNoToken.executed;
    console.log(`  说明：其余 ${rest} 条未发起真实请求，其"必须登录"的依据由 `
      + `SecurityPathsStubAuditTest 逐条断言 isProtected()==true（matcher 层，见 mvn test）。`
      + `需要全部打真实请求时加 --full-no-token。`);
  }
  t.end('http:protected-no-token');

  // ---------- 汇总 ----------
  const implemented = DONE.length + IMPLEMENTED_AUTH.length + IMPLEMENTED_PUBLIC.length;
  const stubs = STUB_PUBLIC.length + STUB_PROTECTED.length;
  console.log(`\n== 合计 ${actualTotal} 条路由：已实现 ${implemented} 条（公开业务 ${DONE.length} + 认证/资料 ${IMPLEMENTED_AUTH.length}`
    + ` + 公开资源 ${IMPLEMENTED_PUBLIC.length}），占位 ${stubs} 条（公开 ${STUB_PUBLIC.length} + 受保护 ${STUB_PROTECTED.length}） ==`);

  if (fails.length) {
    console.log(`\n失败 ${fails.length} 条：`);
    fails.forEach((f) => console.log('  - ' + f));
  }
  if (skips.length) {
    // 未验证项单独列出，且不进入任何"通过"计数
    console.log(`\n未验证 ${skips.length} 项（不计为通过）：`);
    skips.forEach((s) => console.log('  - ' + s));
  }

  // ---------- 结论：三态，退出码区分 ----------
  // FAIL       = 有实际断言失败                          → exit 1
  // INCOMPLETE = 无断言失败，但存在未验证项               → exit 2
  // PASS       = 无断言失败且无未验证项                    → exit 0
  const passCount = tally.done.pass + tally.implementedAuth.pass + tally.implementedPublic.pass + tally.stubPublic.pass
    + tally.protectedToken.pass + tally.protectedNoToken.pass;
  const failCount = fails.length;
  const skipCount = skips.length;

  let verdict;
  let exitCode;
  if (failCount) {
    verdict = 'FAIL';
    exitCode = 1;
    console.log(`\n== 结论：FAIL（断言失败 ${failCount} 条，未验证 ${skipCount} 项）==`);
  } else if (skipCount) {
    verdict = 'INCOMPLETE';
    exitCode = 2;
    console.log(`\n== 结论：INCOMPLETE（已执行检查全部通过，但有 ${skipCount} 项未验证）==`);
    console.log('   未验证项尚未执行，不能视为通过；补齐前置条件后重跑方可得到 PASS。');
  } else {
    verdict = 'PASS';
    exitCode = 0;
    console.log('\n== 结论：PASS（全部检查通过，无未验证项）==');
    console.log('全部路由与前端契约一致。');
  }

  const timing = t.finish();
  console.log(`\n[计时] ${formatTiming(timing)}`);

  if (OUT) {
    const payload = {
      base: BASE,
      generatedAt: new Date().toISOString(),
      verdict,
      counts: { ...actual, total: actualTotal },
      tally,
      pass: passCount,
      fail: failCount,
      skip: skipCount,
      noTokenMode: FULL_NO_TOKEN ? 'full' : 'sample',
      noTokenSample: NO_TOKEN_SAMPLE.map(({ method, path }) => `${method} ${path}`),
      failures: fails,
      unverified: skips,
      timing,
    };
    writeFileSync(OUT, JSON.stringify(payload, null, 2), 'utf8');
    console.log(`[证据] 已写入 ${OUT}（不含任何 token / 手机号明文）`);
  }

  process.exit(exitCode);
}

main().catch((e) => {
  console.error('巡检异常：', e.message);
  process.exit(1);
});
