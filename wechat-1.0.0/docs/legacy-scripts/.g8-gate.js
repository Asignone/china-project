// .g8-gate.js — G8 门禁用例（T0-8）
//
// 对应总控计划 §6.9.11 / V4 §15.5 中需要"真实行为"的四条：
//   F-01 remote 500 时不渲染/不返回本地数据
//   F-02 remote 断网时 offline=true 且无本地业务数据
//   F-04 A 登出 → B 登录：购物车/订单/地址/券/足迹五项均为空
//   E-04b 伪造本地 admin_verified 后，首个 /admin/** 调用必须是 40302
//
// E-04b 需要真实后端（默认 http://127.0.0.1:18080）。
// E-04a 在后端侧（scripts/p0-permission.mjs，同一路由但用无角色顾客B，期望 40301）：
//   两者同一 case 的不同维度——E-04a 证明"伪造客户端的标记不能把无角色用户送进后台"，
//   E-04b 证明"管理员没有 step-up 时仍被 40302 拦住"。编号已拆分，不要再合并成一个 E-04。
//
// 开发手机号不再硬编码：从 ZHICHI_DEV_ADMIN_PHONE 或 .env（ZHICHI_ENV_FILE）的 DEV_ADMIN_PHONE 读取。
// 日志只打印掩码，不输出完整号码。
// 用法：node .g8-gate.js [baseUrl] [--out=path.json]

const path = require('path');
const fs = require('fs');

const BASE = (process.argv[2] && process.argv[2].indexOf('--') !== 0 ? process.argv[2] : 'http://127.0.0.1:18080').replace(/\/$/, '');
const OUT = (process.argv.find((a) => a.startsWith('--out=')) || '').replace('--out=', '') || '';

/* ---------------- wx / getApp 桩件 ---------------- */
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
/* ---------------- 环境配置：开发管理员手机号（不再硬编码） ---------------- */
function readEnvFile(file) {
  const out = {};
  try {
    const text = require('fs').readFileSync(file, 'utf8');
    for (const line of text.split(/\r?\n/)) {
      const m = /^([A-Za-z0-9_]+)=(.*)$/.exec(line.trim());
      if (m) out[m[1]] = m[2].trim();
    }
  } catch (e) { /* 无文件正常 */ }
  return out;
}
const ENV_FILE = process.env.ZHICHI_ENV_FILE || '';
const FILE_ENV = ENV_FILE ? readEnvFile(ENV_FILE) : {};
const ADMIN_PHONE = process.env.ZHICHI_DEV_ADMIN_PHONE || FILE_ENV.DEV_ADMIN_PHONE || '';
if (!ADMIN_PHONE) {
  console.error('缺少开发管理员手机号：请设置环境变量 ZHICHI_DEV_ADMIN_PHONE，'
    + '或设置 ZHICHI_ENV_FILE 指向含 DEV_ADMIN_PHONE 的 .env（见后端 .env.example）。');
  process.exit(1);
}
const maskPhone = (p) => (p && p.length >= 7 ? p.slice(0, 3) + '****' + p.slice(-4) : '***');

let store = {};
const noop = () => {};
let requestMode = 'real';   // real | http500 | offline

global.wx = {
  getStorageSync: (k) => (k in store ? clone(store[k]) : ''),
  setStorageSync: (k, v) => { store[k] = clone(v); },
  removeStorageSync: (k) => { delete store[k]; },
  getStorageInfoSync: () => ({ keys: Object.keys(store) }),
  showToast: noop,
  showModal: (o) => { if (o && o.success) o.success({ confirm: true }); },
  navigateBack: noop,
  switchTab: noop,
  getAccountInfoSync: () => ({ miniProgram: { appId: 'wxTEST', envVersion: 'develop' } }),
  login: (o) => { if (o && o.success) o.success({ code: 'CODE-G8' }); },
  request(o) {
    if (requestMode === 'offline') {
      setTimeout(() => o.fail && o.fail({ errMsg: 'request:fail offline' }), 0);
      return;
    }
    if (requestMode === 'http500') {
      setTimeout(() => o.success && o.success({ statusCode: 500, data: { code: 50000, message: '服务暂时不可用', data: null } }), 0);
      return;
    }
    fetch(o.url, { method: o.method || 'GET', headers: o.header || {}, body: o.data ? JSON.stringify(o.data) : undefined })
      .then(async (res) => {
        const text = await res.text();
        let body = text;
        try { body = text ? JSON.parse(text) : null; } catch (e) { /* 非 JSON */ }
        o.success && o.success({ statusCode: res.status, data: body });
      })
      .catch((e) => o.fail && o.fail({ errMsg: 'request:fail ' + (e && e.message) }));
  }
};
global.getCurrentPages = () => [];
let appUser = null;
global.getApp = () => ({
  globalData: {},
  getUser: () => appUser,
  setUser: (u) => { appUser = u; },
  logout: () => { appUser = null; },
  setCart: noop
});

const ROOT = process.cwd();
const storage = require(path.join(ROOT, 'core/storage'));
const env = require(path.join(ROOT, 'config/env'));
const http = require(path.join(ROOT, 'core/http'));
const auth = require(path.join(ROOT, 'utils/auth'));
const repos = require(path.join(ROOT, 'repositories'));
const accountService = require(path.join(ROOT, 'services/account.service'));
const cartService = require(path.join(ROOT, 'services/cart.service'));
const favoriteService = require(path.join(ROOT, 'services/favorite.service'));
const orderService = require(path.join(ROOT, 'services/order.service'));
const addressService = require(path.join(ROOT, 'services/address.service'));
const historyService = require(path.join(ROOT, 'services/history.service'));

let pass = 0;
let fail = 0;
const results = [];
function ok(id, label, cond, extra) {
  const status = cond ? 'PASS' : 'FAIL';
  if (cond) pass++; else fail++;
  results.push({ id, label, status, extra: extra === undefined ? null : extra });
  console.log(`  ${cond ? 'PASS' : 'FAIL'} [${id}] ${label}`, extra === undefined ? '' : JSON.stringify(extra));
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

(async () => {
  console.log(`\n=== G8 门禁 @ ${BASE} ===`);

  /* ---------- F-01 / F-02：remote 失败绝不回退本地 ---------- */
  env.setApiBase(BASE + '/api/v1');
  env.setDataSource('remote');
  console.log(`  数据源=${env.dataSource()}  apiBase=${env.apiBase()}`);

  requestMode = 'offline';
  let offlineErr = null;
  let offlineData = null;
  try { offlineData = await repos.catalog.list({}); } catch (e) { offlineErr = e; }
  ok('F-02', '断网时抛错且 offline=true', !!offlineErr && offlineErr.offline === true,
    { code: offlineErr && offlineErr.code, offline: offlineErr && offlineErr.offline });
  ok('F-02', '断网时不返回本地作品数据', offlineData === null || (Array.isArray(offlineData) && offlineData.length === 0),
    { got: offlineData === null ? null : (offlineData && offlineData.length) });

  requestMode = 'http500';
  let err500 = null;
  let data500 = null;
  try { data500 = await repos.catalog.list({}); } catch (e) { err500 = e; }
  ok('F-01', '后端 500 时抛业务错误（不静默兜底）', !!err500, { code: err500 && err500.code, msg: err500 && err500.message });
  ok('F-01', '后端 500 时不渲染本地数据', data500 === null || (Array.isArray(data500) && data500.length === 0),
    { got: data500 === null ? null : (data500 && data500.length) });

  /* ---------- E-04b：伪造本地 admin_verified → 首个 /admin/** = 40302 ---------- */
  requestMode = 'real';
  let e04 = { fake: false, code: null, sessionVerified: null };
  try {
    // 登录验证码有 60s 同号冷却：命中 40006 时按 retryAfter 等一次
    let sms = null;
    try { sms = await http.post('/auth/sms-code', { phone: ADMIN_PHONE }, { auth: false }); }
    catch (e) {
      if (Number(e && e.code) !== 40006) throw e;
      const wait = Math.min(65, Number((e.payload && e.payload.data && e.payload.data.retryAfter) || 60));
      console.log(`  · 验证码冷却，等待 ${wait}s`);
      await sleep((wait + 1) * 1000);
      sms = await http.post('/auth/sms-code', { phone: ADMIN_PHONE }, { auth: false });
    }
    const login = await http.post('/auth/login/phone', { phone: ADMIN_PHONE, code: sms.devCode }, { auth: false });
    http.setToken(login.token);
    appUser = login.user;
    storage.set('user', login.user);

    // 伪造"本地已验证"：把旧版所有可能的标记都写一遍（它们都不该被采信）
    const uid = String((login.user && (login.user.uid || login.user.id)) || '119');
    storage.privateStore(uid).set('adminVerifiedAt', Date.now());
    storage.privateStore(uid).set('admin_verified', true);
    storage.privateStore(uid).set('session', { uid, adminVerifiedAt: Date.now() });
    storage.set('session', { uid, adminVerifiedAt: Date.now() });
    e04.fake = true;

    // 字段已统一为契约里的 admin_verified（后端 SessionVO @JsonProperty，前端只认这一个）
    e04.sessionVerified = await repos.account.sessionAdminVerified();

    let hitErr = null;
    try { await http.get('/admin/accounts'); } catch (e) { hitErr = e; }
    e04.code = hitErr && hitErr.code;
    ok('E-04b', '伪造本地标记后 /admin/** 返回 40302', e04.code === 40302, { code: e04.code });
    ok('E-04b', '/auth/session 的 admin_verified 仍为 false', e04.sessionVerified === false, { admin_verified: e04.sessionVerified });
  } catch (e) {
    ok('E-04b', 'E-04b 前置（远端登录）成功', false, { error: e && e.message });
  }

  /* ---------- F-04：A 登出 → B 登录，五项私有数据为空 ---------- */
  env.setDataSource('local');   // 用本地账号体系造 A/B
  requestMode = 'real';
  try {
    auth.ensureSeed();
    const loginLocal = (phone) => {
      const c = auth.sendCode(phone);
      return auth.loginByPhone(phone, c.devCode, null);
    };
    loginLocal('13800000001');
    storage.set('cart', [{ id: 1, count: 2, checked: true, price: 100 }]);
    storage.set('favs', [{ id: 1001 }]);
    storage.set('history', [{ id: 1001, viewedAt: Date.now() }]);
    // 订单/地址直接落库，模拟 A 产生过业务数据
    storage.set('orders', [{ orderNo: 'ZC-A-1', status: 'paid' }]);
    storage.set('address', [{ id: 'ADDR-A', name: 'A' }]);
    const aCounts = {
      cart: (storage.get('cart') || []).length,
      favs: (storage.get('favs') || []).length,
      orders: (storage.get('orders') || []).length,
      address: (storage.get('address') || []).length
    };

    await accountService.logout();          // A 登出
    loginLocal('13800000002');              // B 登录

    const bCounts = {
      cart: (await cartService.get() || []).length,
      favs: await favoriteService.count(),
      orders: ((await orderService.list({ status: 'all' })) || []).length,
      address: await addressService.count(),
      history: await historyService.count()
    };
    const allZero = Object.keys(bCounts).every((k) => Number(bCounts[k]) === 0);
    ok('F-04', 'A 有数据、B 登录后五项均为空', aCounts.cart > 0 && allZero, { a: aCounts, b: bCounts });
  } catch (e) {
    ok('F-04', 'F-04 执行未抛错', false, { error: e && e.message });
  }

  console.log(`\n== G8 辅助用例：pass=${pass} fail=${fail} ==`);
  if (OUT) {
    fs.writeFileSync(OUT, JSON.stringify({
      base: BASE, generatedAt: new Date().toISOString(), totals: { pass, fail }, cases: results
    }, null, 2), 'utf8');
    console.log(`[证据] 已写入 ${OUT}`);
  }
  process.exit(fail ? 1 : 0);
})().catch((e) => {
  console.error('G8 校验异常：', e && e.stack || e);
  process.exit(1);
});
