const storage = require('../core/storage');
// utils/coupons.js — 优惠券三层存储与业务方法
// 三个存储：
//   zhichi_coupon_templates  券模板（管理员创建/上下架）
//   zhichi_user_coupons      顾客已领券（含领取时间、核销信息）
//   zhichi_shop_coupon_scopes 匠人对各券模板的接受设置（使用范围）
//
// 业务方法：
//   模板：createTemplate / listTemplates / updateTemplate / toggleTemplate / getTemplate / removeTemplate
//   顾客：claim / listMine / listAvailable / availableFor / consume / statusOf
//   匠人：setScope / getScope / listMineScope
//   计算：discount / format / typeText

const TPL_KEY = 'zhichi_coupon_templates';
const USER_KEY = 'zhichi_user_coupons';
const SCOPE_KEY = 'zhichi_shop_coupon_scopes';

const { works } = require('../data/products');
const { getShopByArtisan } = require('../data/shops');

// 券类型
const TYPE = {
  full:   '满减券',   // 满 X 减 Y
  discount: '折扣券', // 打 X 折（90 = 9 折）
  free:   '无门槛券'  // 直减 Y
};

// 适用范围（管理员发布时填写，匠人在"接受/拒绝"基础上再细化）
const SCENE_ALL = 'all'; // 全部场景

/* ============================================================
 * 内部：存储读写 + 编号
 * ============================================================ */
function loadTpls() { return storage.get(TPL_KEY) || []; }
function saveTpls(a) { storage.set(TPL_KEY, a); return a; }
function loadUser() { return storage.get(USER_KEY) || []; }
function saveUser(a) { storage.set(USER_KEY, a); return a; }
function loadScopes() { return storage.get(SCOPE_KEY) || {}; }
function saveScopes(a) { storage.set(SCOPE_KEY, a); return a; }

function tid() {
  return 'CP' + Date.now() + Math.floor(Math.random() * 1000).toString().padStart(3, '0');
}
function ucid() {
  return 'UC' + Date.now() + Math.floor(Math.random() * 10000).toString().padStart(4, '0');
}

/* ============================================================
 * 内部：时间与状态判定
 * ============================================================ */
function nowMs() { return Date.now(); }
function within(start, end) {
  const t = nowMs();
  if (start && t < +new Date(start)) return false;
  if (end && t > +new Date(end) + 86400000 - 1) return false;
  return true;
}

// 顾客券状态：unused/used/expired
function statusOf(userCoupon, tpl) {
  if (!userCoupon) return 'unused';
  if (userCoupon.usedAt) return 'used';
  if (!tpl || !within(tpl.startAt, tpl.endAt)) return 'expired';
  return 'unused';
}

/* ============================================================
 * 模板（管理员）
 * ============================================================ */
function createTemplate(payload) {
  const list = loadTpls();
  const tpl = Object.assign(
    {
      id: tid(),
      type: 'full',          // full / discount / free
      name: '满减券',
      threshold: 0,          // 满减门槛（元）
      amount: 0,             // 满减 / 无门槛 减额（元）；折扣则为 90（=9折）
      total: 0,              // 发行总量
      perUser: 1,            // 单人限领
      startAt: '',           // ISO 起
      endAt: '',             // ISO 止
      scene: SCENE_ALL,      // 适用场景 all/tea/dining/...
      craftSubs: [],         // 适用工艺细分（空=全部）
      note: '',
      enabled: true,         // 上/下架
      claimed: 0,            // 已领取数（运营统计）
      used: 0               // 已核销数
    },
    payload || {}
  );
  list.unshift(tpl);
  saveTpls(list);
  return tpl;
}

function listTemplates(opts) {
  const all = loadTpls();
  if (!opts) return all;
  let arr = all;
  if (opts.onlyEnabled) arr = arr.filter((t) => t.enabled);
  if (opts.type) arr = arr.filter((t) => t.type === opts.type);
  if (opts.scene && opts.scene !== SCENE_ALL) {
    arr = arr.filter((t) => t.scene === SCENE_ALL || t.scene === opts.scene);
  }
  return arr;
}

function getTemplate(id) {
  return loadTpls().find((t) => t.id === id) || null;
}

function updateTemplate(id, patch) {
  const list = loadTpls();
  const i = list.findIndex((t) => t.id === id);
  if (i < 0) return null;
  list[i] = Object.assign({}, list[i], patch);
  saveTpls(list);
  return list[i];
}

function toggleTemplate(id, enabled) {
  return updateTemplate(id, { enabled: enabled != null ? !!enabled : !getTemplate(id).enabled });
}

function removeTemplate(id) {
  saveTpls(loadTpls().filter((t) => t.id !== id));
}

/* ============================================================
 * 顾客：领取 / 列表 / 核销
 * ============================================================ */
// 顾客可领取的平台券（启用中、未超过单用户上限、在有效期内、且未领取过）
function listAvailable() {
  const tpls = loadTpls().filter((t) => t.enabled);
  const user = loadUser();
  const result = [];
  tpls.forEach((t) => {
    if (!within(t.startAt, t.endAt)) return;
    if (t.total > 0 && t.claimed >= t.total) return;
    const mineCount = user.filter((u) => u.tplId === t.id).length;
    if (mineCount >= (t.perUser || 1)) return;
    result.push(Object.assign({}, t, { _remainingForMe: (t.perUser || 1) - mineCount }));
  });
  return result;
}

// 我的优惠券：按状态分组
function listMine(group) {
  const user = loadUser();
  const tpls = loadTpls();
  const annotated = user.map((u) => {
    const tpl = tpls.find((t) => t.id === u.tplId) || {};
    return Object.assign({}, u, {
      _tpl: tpl,
      _status: statusOf(u, tpl),
      _typeText: TYPE[tpl.type] || '满减券',
      _startText: tpl.startAt ? tpl.startAt.slice(0, 10) : '',
      _endText: tpl.endAt ? tpl.endAt.slice(0, 10) : ''
    });
  });
  if (!group) return annotated;
  return {
    unused:  annotated.filter((u) => u._status === 'unused'),
    used:    annotated.filter((u) => u._status === 'used'),
    expired: annotated.filter((u) => u._status === 'expired')
  };
}

function claim(tplId) {
  const tpl = getTemplate(tplId);
  if (!tpl || !tpl.enabled) return { ok: false, reason: '优惠券不存在或已下架' };
  if (!within(tpl.startAt, tpl.endAt)) return { ok: false, reason: '不在领取时间内' };
  if (tpl.total > 0 && tpl.claimed >= tpl.total) return { ok: false, reason: '已发完' };

  const user = loadUser();
  const mineCount = user.filter((u) => u.tplId === tplId).length;
  if (mineCount >= (tpl.perUser || 1)) return { ok: false, reason: '已达单人领取上限' };

  const item = {
    id: ucid(),
    tplId: tplId,
    claimedAt: new Date().toISOString(),
    usedAt: '',
    usedOrderNo: ''
  };
  user.unshift(item);
  saveUser(user);
  // 统计：已领取 +1
  updateTemplate(tplId, { claimed: (tpl.claimed || 0) + 1 });
  return { ok: true, item };
}

// 计算订单金额可用的券（含门槛与适用范围），返回排序后的可用券
// 由订单商品推导出涉及的店铺与场景/工艺（用于匠人范围校验）
function scopeContext(orderItems) {
  const sids = [];
  const scenes = [];
  const craftSubs = [];
  (orderItems || []).forEach((i) => {
    const w = works.find((x) => String(x.id) === String(i.id));
    if (!w) return;
    if (w.scene && scenes.indexOf(w.scene) < 0) scenes.push(w.scene);
    if (w.craftSub && craftSubs.indexOf(w.craftSub) < 0) craftSubs.push(w.craftSub);
    const shop = w.artisan && getShopByArtisan(w.artisan.name);
    if (shop && sids.indexOf(shop.sid) < 0) sids.push(shop.sid);
  });
  return { sids, scenes, craftSubs };
}

// 计算订单金额可用的券（平台门槛 + 匠人设置的使用范围），返回按减免额排序的可用券
// ctx: { sid } 可显式指定店铺，否则由订单商品自动推导
function availableFor(orderItems, ctx) {
  const total = (orderItems || []).reduce((s, i) => s + i.price * i.count, 0);
  const mine = listMine();
  const info = scopeContext(orderItems);
  const sids = ctx && ctx.sid ? [ctx.sid] : info.sids;
  const usable = [];
  mine.forEach((u) => {
    if (u._status !== 'unused') return;
    const t = u._tpl;
    if (!t || !t.enabled) return;

    // ① 匠人范围：任一涉及店铺拒绝 → 不可用；限定场景/工艺 → 订单需命中；店铺门槛取最大
    let shopThreshold = 0;
    for (let k = 0; k < sids.length; k++) {
      const sc = getScope(sids[k], t.id);
      if (!sc) continue;
      if (sc.accepted === false) return;
      if (sc.scenes && sc.scenes.length && !sc.scenes.some((s) => info.scenes.indexOf(s) >= 0)) return;
      if (sc.craftSubs && sc.craftSubs.length && !sc.craftSubs.some((s) => info.craftSubs.indexOf(s) >= 0)) return;
      shopThreshold = Math.max(shopThreshold, Number(sc.minThreshold || 0));
    }

    // ② 平台门槛（匠人门槛更高时以更高的为准）
    const need = Math.max(Number(t.threshold || 0), shopThreshold);
    if (total < need) return;

    usable.push(Object.assign({}, u, {
      _discount: discount(u, total),
      _face: faceOf(t),
      _name: t.name || '优惠券',
      _limitText: need > 0 ? '满 ' + need + ' 可用' : '无门槛',
      _need: need,
      _shopThreshold: shopThreshold
    }));
  });
  // 减免额从大到小
  usable.sort((a, b) => b._discount - a._discount);
  return usable;
}

// 计算单张券在某订单金额下能减免多少（元）
function discount(userCoupon, orderTotal) {
  if (!userCoupon) return 0;
  const t = userCoupon._tpl || getTemplate(userCoupon.tplId) || {};
  if (t.type === 'full' || t.type === 'free') {
    return Math.min(Number(t.amount || 0), orderTotal);
  }
  if (t.type === 'discount') {
    const rate = Number(t.amount || 100) / 100; // 90 -> 0.9
    return Math.round(orderTotal * (1 - rate) * 100) / 100;
  }
  return 0;
}

// 结算下单时核销一张券
function consume(userCouponId, orderNo) {
  const user = loadUser();
  const i = user.findIndex((u) => u.id === userCouponId);
  if (i < 0) return false;
  const tpl = getTemplate(user[i].tplId);
  if (!tpl) return false;
  if (statusOf(user[i], tpl) !== 'unused') return false;
  user[i].usedAt = new Date().toISOString();
  user[i].usedOrderNo = orderNo || '';
  saveUser(user);
  updateTemplate(tpl.id, { used: (tpl.used || 0) + 1 });
  return true;
}

/* ============================================================
 * 匠人：适用范围
 * scope 结构：
//   { [tplId]: { accepted: bool, note, scenes:[], craftSubs:[], productIds:[], minThreshold } }
// ============================================================ */
function setScope(sid, tplId, scope) {
  const all = loadScopes();
  const shop = all[sid] || {};
  shop[tplId] = Object.assign({ accepted: true, scenes: [], craftSubs: [], productIds: [], minThreshold: 0 }, shop[tplId], scope || {});
  all[sid] = shop;
  saveScopes(all);
  return shop[tplId];
}
function getScope(sid, tplId) {
  const all = loadScopes();
  return (all[sid] && all[sid][tplId]) || null;
}
function listMineScope(sid) {
  const all = loadScopes();
  return (all[sid]) || {};
}

// 工具
function typeText(type) { return TYPE[type] || '优惠券'; }
// 券面值文案（折扣券显示 "9.0折"）
function faceOf(t) {
  if (!t) return '';
  if (t.type === 'discount') return (Number(t.amount || 100) / 10).toFixed(1) + '折';
  return '¥' + (t.amount || 0);
}
function format(userCoupon) {
  const t = userCoupon._tpl || getTemplate(userCoupon.tplId) || {};
  if (t.type === 'discount') return faceOf(t) + ' 折';
  return '¥' + (t.amount || 0);
}

/* ============================================================
 * 种子数据（首次运行时自动注入）
 *   平台券模板 3 张 + 顾客已领 2 张
 * ============================================================ */
const SEED_TPLS = [
  {
    id: 'CP-SEED-100',
    type: 'full',
    name: '新人首单立减 30',
    threshold: 99,
    amount: 30,
    total: 0,
    perUser: 1,
    startAt: '2026-01-01',
    endAt: '2026-12-31',
    scene: 'all',
    craftSubs: [],
    note: '首次下单可用，平台发放',
    enabled: true,
    claimed: 1,
    used: 0
  },
  {
    id: 'CP-SEED-200',
    type: 'discount',
    name: '景德镇手作 9 折',
    threshold: 200,
    amount: 90,
    total: 500,
    perUser: 1,
    startAt: '2026-01-01',
    endAt: '2026-12-31',
    scene: 'tea',
    craftSubs: [],
    note: '景德镇茶器专场',
    enabled: true,
    claimed: 36,
    used: 12
  },
  {
    id: 'CP-SEED-300',
    type: 'free',
    name: '无门槛 10 元券',
    threshold: 0,
    amount: 10,
    total: 1000,
    perUser: 3,
    startAt: '2026-01-01',
    endAt: '2026-12-31',
    scene: 'all',
    craftSubs: [],
    note: '全平台通用',
    enabled: true,
    claimed: 248,
    used: 86
  }
];
const SEED_USER = [
  {
    id: 'UC-SEED-A',
    tplId: 'CP-SEED-100',
    claimedAt: '2026-09-01T10:00:00.000Z',
    usedAt: '',
    usedOrderNo: ''
  },
  {
    id: 'UC-SEED-B',
    tplId: 'CP-SEED-300',
    claimedAt: '2026-09-05T10:00:00.000Z',
    usedAt: '2026-09-08T15:30:00.000Z',
    usedOrderNo: 'ZC-DEMO-USED'
  }
];

function ensureSeed() {
  if (!loadTpls().length) saveTpls(SEED_TPLS);
  if (!loadUser().length) saveUser(SEED_USER);
}

module.exports = {
  TYPE, SCENE_ALL,
  // 模板
  createTemplate, listTemplates, getTemplate, updateTemplate, toggleTemplate, removeTemplate,
  // 顾客
  claim, listMine, listAvailable, availableFor, scopeContext, consume, statusOf, discount, format,
  // 匠人范围
  setScope, getScope, listMineScope,
  // 工具
  typeText, faceOf, ensureSeed
};