// .home-hero-fallback-test.js — 首页 Hero 取值与回落逻辑
// 用法: node .home-hero-fallback-test.js
//
// 断言的是 services/home.service.js 的 pickHero 语义：
//   · 后端返回非空广告数组 → 用真实投放（真实优先原则不变）
//   · 后端返回空数组       → 回落 data/products.js 的三张静态卡
//   · 后端返回非数组       → 回落静态卡
//   · 后端请求失败         → 回落静态卡，且推荐位 / 匠人故事不受牵连
// 同时确认曝光、点击上报链路没有被改坏（静态卡 id 不会被当成在投广告上报）。
//
// 只替换 repositories/*.repository.js 的 remote 实现，不碰 local 实现，
// 也不改写任何业务规则；数据全部是测试内联夹具，不写数据库、不造后端数据。

const path = require('path');

const ROOT = __dirname;

/* ---------------- wx 桩件（不发真实请求） ---------------- */
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
let store = {};
const noop = () => {};
global.wx = {
  getStorageSync: (k) => (k in store ? clone(store[k]) : ''),
  setStorageSync: (k, v) => { store[k] = clone(v); },
  removeStorageSync: (k) => { delete store[k]; },
  clearStorageSync: () => { store = {}; },
  showToast: noop, hideToast: noop, showLoading: noop, hideLoading: noop,
  showModal: (o) => { if (o && o.success) o.success({ confirm: true, cancel: false }); },
  navigateTo: noop, redirectTo: noop, switchTab: noop, navigateBack: noop, reLaunch: noop,
  getSystemInfoSync: () => ({ windowWidth: 375, windowHeight: 667, statusBarHeight: 44 }),
  getWindowInfo: () => ({ windowWidth: 375, windowHeight: 667, statusBarHeight: 44 }),
  getAccountInfoSync: () => ({ miniProgram: { appId: 'wxTEST', envVersion: 'develop' } }),
  // 任何漏网的真实请求都直接失败，避免测试静默打到开发后端
  request: (o) => { if (o && o.fail) o.fail({ errMsg: 'request:fail offline(test)' }); }
};
global.getApp = () => ({ globalData: {} });
global.getCurrentPages = () => [];

const catalogRepo = require(path.join(ROOT, 'repositories/catalog.repository'));
const shopRepo = require(path.join(ROOT, 'repositories/shop.repository'));
const adRepo = require(path.join(ROOT, 'repositories/ad.repository'));
const homeService = require(path.join(ROOT, 'services/home.service'));
const { heroCards: STATIC_HERO } = require(path.join(ROOT, 'data/products'));

/* ---------------- 断言 ---------------- */
let pass = 0;
const fails = [];
function ok(cond, label, extra) {
  if (cond) { pass++; console.log('  ✓ ' + label); return; }
  fails.push(label + (extra === undefined ? '' : '  →  ' + JSON.stringify(extra).slice(0, 200)));
  console.log('  ✗ ' + label + (extra === undefined ? '' : '  →  ' + JSON.stringify(extra).slice(0, 200)));
}
const eq = (actual, expected, label) => ok(actual === expected, label, { actual, expected });
const sec = (t) => console.log('\n' + t);
const tick = () => new Promise((r) => setTimeout(r, 0));

/* ---------------- 后端夹具（测试内联，不入库） ---------------- */
const WORKS = [
  { id: 1001, title: '天青釉柴烧主人杯', cover: 'https://example.test/cover-1001.jpg', artisan: { name: '章景泰' } },
  { id: 1002, title: '粉彩荷塘手绘盖碗', cover: 'https://example.test/cover-1002.jpg', artisan: { name: '程素云' } }
];
const SHOPS = [
  { sid: 'S1', level: 'master', artisan: '章景泰', shopName: '章景泰手作坊', city: '景德镇', avatarText: '章' }
];
// 一条「后台在投」的 Hero 广告（字段与 ad.repository remote.homeHero 归一化后一致）
const AD_CARD = {
  id: 9001, type: 'banner', title: '双十一 · 柴烧季', sub: '限时孤品',
  cta: '立即选购', img: 'https://example.test/ad-9001.jpg', bg: '#6E3B2A',
  linkType: 'work', linkId: 1001, _ad: true, _advertiser: '执瓷官方'
};

/* ---------------- 替换 remote 实现（不触网） ---------------- */
catalogRepo.remote.categories = async () => ({ scenes: [], crafts: [], regions: [], materials: [], levels: {}, vessels: [] });
catalogRepo.remote.list = async () => WORKS.slice();
shopRepo.remote.list = async () => SHOPS.slice();
adRepo.remote.applyRec = async (items) => items;
adRepo.remote.liveAt = async () => [];
adRepo.remote.track = async () => true;

const ORIGIN_HOME_HERO = adRepo.remote.homeHero;

// adCards：homeHero 的返回值，或返回 Promise 的函数（用于模拟请求失败）
async function loadWith(adCards) {
  adRepo.remote.homeHero = (typeof adCards === 'function') ? adCards : async () => adCards;
  try {
    return await homeService.load(STATIC_HERO);
  } finally {
    adRepo.remote.homeHero = ORIGIN_HOME_HERO;
  }
}

async function main() {
  /* ============ 0. 前置：静态卡本身可用 ============ */
  sec('===== 0. 前置：静态 Hero 卡（验收「无投放时展示三张静态卡」的数据基础） =====');
  ok(Array.isArray(STATIC_HERO), 'staticHero 是数组');
  eq(STATIC_HERO.length, 3, '静态卡共 3 张');
  ok(STATIC_HERO.every((c) => c && typeof c.img === 'string' && /^https:\/\//.test(c.img)),
    '静态卡图片字段 img 为 HTTPS 地址', STATIC_HERO.map((c) => c.img));
  ok(STATIC_HERO.every((c) => c.id && c.title && c.cta), '静态卡具备 id / title / cta（点击与曝光链路依赖 id）');

  /* ============ 1. 后端返回非空广告数组 ============ */
  sec('===== 1. 后端返回非空广告数组 → 用真实投放 =====');
  let data = await loadWith([AD_CARD]);
  eq(data.heroCards.length, 1, 'Hero 取后端投放（1 张）');
  eq(data.heroCards[0].id, AD_CARD.id, 'Hero 卡片 id 来自后端');
  eq(data.heroCards[0].img, AD_CARD.img, 'Hero 卡片图片来自后端');
  eq(data.heroCards[0].linkType, 'work', 'Hero 跳转配置来自后端（点击行为不变）');
  ok(data.heroCards.indexOf(STATIC_HERO[0]) < 0, '真实投放时不再混入静态卡');
  ok(data.list.length > 0 && data.stories.length > 0, '推荐位 / 匠人故事同时正常返回');

  /* ============ 2. 后端返回空数组 ============ */
  sec('===== 2. 后端返回空数组（data: []，本次故障现场）→ 回落静态卡 =====');
  data = await loadWith([]);
  eq(data.heroCards.length, 3, 'Hero 回落为 3 张静态卡');
  eq(data.heroCards.map((c) => c.id).join(','), 'ad,h1,h2', '静态卡 id 顺序与 data/products.js 一致');
  ok(data.heroCards.every((c) => /^https:\/\//.test(c.img)), '回落后的卡片带可用图片地址');
  ok(data.list.length > 0 && data.stories.length > 0, '空投放不影响推荐位 / 匠人故事');

  /* ============ 3. 后端返回异常格式 ============ */
  sec('===== 3. 后端返回值不是数组 → 安全回落 =====');
  for (const [label, value] of [
    ['null', null],
    ['undefined', undefined],
    ['字符串 "[]"', '[]'],
    ['对象 { list: [] }', { list: [] }],
    ['数字 0', 0]
  ]) {
    const d = await loadWith(value);
    ok(Array.isArray(d.heroCards) && d.heroCards.length === 3, '异常格式 ' + label + ' → 回落 3 张静态卡');
  }

  /* ============ 4. 后端请求失败 ============ */
  sec('===== 4. 后端广告接口请求失败 → 静态卡仍可展示 =====');
  data = await loadWith(() => Promise.reject(new Error('request:fail timeout')));
  eq(data.heroCards.length, 3, '广告接口抛错时回落 3 张静态卡');
  ok(data.heroCards.every((c) => !!c.img), '静态卡图片地址完好');
  ok(data.stories.length > 0, '广告接口故障不牵连匠人故事');
  ok(data.list.length > 0, '广告接口故障不牵连推荐作品');

  /* ============ 5. 曝光 / 点击上报未受影响 ============ */
  sec('===== 5. 曝光 / 点击上报链路保持不变 =====');
  const tracked = [];
  adRepo.remote.track = async (id, type) => { tracked.push([id, type]); return true; };

  // 5.1 真实投放：liveAt 返回在投广告 → 逐条上报 impression
  adRepo.remote.liveAt = async () => [AD_CARD];
  tracked.length = 0;
  homeService.exposure([AD_CARD]);
  await tick();
  eq(tracked.filter((t) => t[1] === 'impression').length, 1, '真实投放曝光上报 1 次');
  eq(tracked[0] && tracked[0][0], AD_CARD.id, '曝光上报使用后端广告 id');

  // 5.2 静态回落：liveAt 为空 → 不得把静态卡 id 当广告上报
  adRepo.remote.liveAt = async () => [];
  tracked.length = 0;
  homeService.exposure(STATIC_HERO);
  await tick();
  eq(tracked.length, 0, '静态卡不产生曝光上报（不污染真实广告统计）');

  // 5.3 点击：仍按卡片 id 上报 click
  tracked.length = 0;
  homeService.track(AD_CARD.id, 'click');
  await tick();
  ok(tracked.some((t) => t[0] === AD_CARD.id && t[1] === 'click'), '点击上报 click 仍可用');

  // 5.4 无 id 卡片不上报
  tracked.length = 0;
  homeService.track(null, 'click');
  await tick();
  eq(tracked.length, 0, '无 id 时不上报');

  /* ============ 报告 ============ */
  console.log('\n通过 ' + pass + ' 项，失败 ' + fails.length + ' 项');
  if (fails.length) {
    fails.forEach((f) => console.log('  ✗ ' + f));
    process.exit(1);
  }
  console.log('✓ 首页 Hero：真实投放优先，空 / 异常 / 失败均回落静态卡');
  process.exit(0);
}

main().catch((e) => {
  console.error('测试异常:', e);
  process.exit(1);
});
