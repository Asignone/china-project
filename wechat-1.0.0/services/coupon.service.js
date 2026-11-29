// services/coupon.service.js — 优惠券
//
// 业务规则集中在这里：
//   · 券状态（未使用 / 已使用 / 已过期）由模板有效期 + 核销时间共同判定
//   · 可用券 = 我的未使用券 ∩ 平台门槛 ∩ 匠人接受范围（拒绝 / 场景 / 工艺 / 本店门槛）
//   · 折扣券 amount 为"折扣率 ×100"（90 = 9 折），避免 9 折 / 90% 歧义
//
// 后台券管理页仍走 utils/coupons（同一份本地存储），本服务与其数据互通。

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');

const TYPE_TEXT = { full: '满减券', discount: '折扣券', free: '无门槛券' };
const SCENE_ALL = 'all';

function within(start, end) {
  const t = Date.now();
  if (start && t < +new Date(start)) return false;
  if (end && t > +new Date(end) + 86400000 - 1) return false;
  return true;
}

function statusOf(userCoupon, tpl) {
  if (!userCoupon) return 'unused';
  // 后端已推导 status（unused/used/expired）时优先取它，避免前端重复判过期口径不一致
  if (userCoupon.status && ['unused', 'used', 'expired'].indexOf(userCoupon.status) >= 0) {
    return userCoupon.status;
  }
  if (userCoupon.usedAt) return 'used';
  if (!tpl || !within(tpl.startAt, tpl.endAt)) return 'expired';
  return 'unused';
}

function typeText(type) { return TYPE_TEXT[type] || '优惠券'; }

function faceOf(t) {
  if (!t) return '';
  if (t.type === 'discount') return (Number(t.amount || 100) / 10).toFixed(1) + '折';
  return '¥' + (t.amount || 0);
}

// 单张券在某订单金额下能减免多少
function discount(userCoupon, orderTotal) {
  if (!userCoupon) return 0;
  const t = userCoupon._tpl || {};
  const total = Number(orderTotal || 0);
  if (t.type === 'full' || t.type === 'free') return Math.min(Number(t.amount || 0), total);
  if (t.type === 'discount') {
    const rate = Number(t.amount || 100) / 100;
    return Math.round(total * (1 - rate) * 100) / 100;
  }
  return 0;
}

function annotate(user, tpl) {
  const t = tpl || {};
  return Object.assign({}, user, {
    _tpl: t,
    _status: statusOf(user, t),
    _typeText: typeText(t.type),
    _startText: t.startAt ? String(t.startAt).slice(0, 10) : '',
    _endText: t.endAt ? String(t.endAt).slice(0, 10) : ''
  });
}

/* ============================================================
 * 顾客侧
 * ============================================================ */
async function ensureSeed() {
  try { await repos.coupon.ensureSeed(); } catch (e) { /* 种子失败不影响主流程 */ }
}

// 我的券；group=true 时按状态分组
async function mine(group) {
  try {
    // 后端已推导 status（unused/used/expired）并内联模板到 _tpl，这里直接标注展示字段
    const raw = await repos.coupon.listMine();
    const list = (raw || []).map((u) => annotate(u, u._tpl || null));
    if (!group) return list;
    return {
      unused: list.filter((u) => u._status === 'unused'),
      used: list.filter((u) => u._status === 'used'),
      expired: list.filter((u) => u._status === 'expired')
    };
  } catch (e) {
    feedback.error(e, '优惠券加载失败');
    return group ? { unused: [], used: [], expired: [] } : [];
  }
}

// 可领取的平台券（启用中 / 在有效期内 / 未发完 / 未超单人上限）
async function available() {
  try {
    const [tpls, raw] = await Promise.all([
      repos.coupon.listTemplates({ onlyEnabled: true }),
      repos.coupon.listMine()
    ]);
    const mineList = raw || [];
    const result = [];
    (tpls || []).forEach((t) => {
      if (!within(t.startAt, t.endAt)) return;
      if (t.total > 0 && t.claimed >= t.total) return;
      const got = mineList.filter((u) => u.tplId === t.id).length;
      if (got >= (t.perUser || 1)) return;
      result.push(Object.assign({}, t, { _remainingForMe: (t.perUser || 1) - got }));
    });
    return result;
  } catch (e) {
    feedback.error(e, '优惠券加载失败');
    return [];
  }
}

async function claim(tplId) {
  try {
    return await repos.coupon.claim(tplId);
  } catch (e) {
    feedback.error(e, '领取失败');
    return { ok: false, reason: '领取失败，请稍后重试' };
  }
}

// 核销（下单时调用）
async function consume(userCouponId, orderNo) {
  try { return await repos.coupon.consume(userCouponId, orderNo); } catch (e) { return false; }
}

/**
 * 订单可用券
 * @param {Array} items 订单商品行 [{id, price, count}]
 * @param {object} ctx  { sid } 可显式指定店铺
 */
async function availableFor(items, ctx) {
  const rows = items || [];
  const total = rows.reduce((s, i) => s + Number(i.price || 0) * Number(i.count || 0), 0);
  if (!rows.length) return [];

  let group;
  let tpls;
  let allWorks;
  let allShops;
  try {
    group = await mine('group');
    tpls = await repos.coupon.listTemplates();
    allWorks = await repos.catalog.list({});
    allShops = await repos.shop.list().catch(() => []);
  } catch (e) {
    return [];
  }

  const index = {};
  (allWorks || []).forEach((w) => { index[String(w.id)] = w; });
  const shopByArtisan = {};
  (allShops || []).forEach((s) => { shopByArtisan[s.artisan] = s.sid; });

  const scenes = [];
  const craftSubs = [];
  const sids = [];
  rows.forEach((i) => {
    const w = index[String(i.id)];
    if (!w) return;
    if (w.scene && scenes.indexOf(w.scene) < 0) scenes.push(w.scene);
    if (w.craftSub && craftSubs.indexOf(w.craftSub) < 0) craftSubs.push(w.craftSub);
    const sid = i.shopId || w.shopId || (w.artisan && shopByArtisan[w.artisan.name]);
    if (sid && sids.indexOf(sid) < 0) sids.push(sid);
  });
  const shopIds = (ctx && ctx.sid) ? [ctx.sid] : sids;

  const tplIndex = {};
  (tpls || []).forEach((t) => { tplIndex[t.id] = t; });

  const usable = [];
  for (let k = 0; k < group.unused.length; k++) {
    const u = group.unused[k];
    const t = u._tpl || tplIndex[u.tplId];
    if (!t || t.enabled === false) continue;

    let shopThreshold = 0;
    let rejected = false;
    for (let i = 0; i < shopIds.length; i++) {
      const scope = await repos.coupon.getScope(shopIds[i], t.id).catch(() => null);
      if (!scope) continue;
      if (scope.accepted === false) { rejected = true; break; }
      if (scope.scenes && scope.scenes.length && !scope.scenes.some((s) => scenes.indexOf(s) >= 0)) { rejected = true; break; }
      if (scope.craftSubs && scope.craftSubs.length && !scope.craftSubs.some((s) => craftSubs.indexOf(s) >= 0)) { rejected = true; break; }
      shopThreshold = Math.max(shopThreshold, Number(scope.minThreshold || 0));
    }
    if (rejected) continue;

    const need = Math.max(Number(t.threshold || 0), shopThreshold);
    if (total < need) continue;

    usable.push(Object.assign({}, u, {
      _discount: discount(u, total),
      _face: faceOf(t),
      _name: t.name || '优惠券',
      _limitText: need > 0 ? '满 ' + need + ' 可用' : '无门槛',
      _need: need,
      _shopThreshold: shopThreshold
    }));
  }

  usable.sort((a, b) => b._discount - a._discount);
  return usable;
}

/* ============================================================
 * 后台 / 匠人侧
 * ============================================================ */
async function listTemplates(opts) {
  try { return await repos.coupon.listTemplates(opts); } catch (e) { return []; }
}

async function getTemplate(id) {
  try { return await repos.coupon.getTemplate(id); } catch (e) { return null; }
}

async function createTemplate(payload) {
  try { return await repos.coupon.createTemplate(payload); } catch (e) {
    feedback.error(e, '创建失败');
    return null;
  }
}

async function updateTemplate(id, patch) {
  try { return await repos.coupon.updateTemplate(id, patch); } catch (e) {
    feedback.error(e, '保存失败');
    return null;
  }
}

async function toggleTemplate(id, enabled) {
  try { return await repos.coupon.toggleTemplate(id, enabled); } catch (e) { return null; }
}

async function removeTemplate(id) {
  try { await repos.coupon.removeTemplate(id); return true; } catch (e) { return false; }
}

async function listMineScope(sid) {
  try { return await repos.coupon.listMineScope(sid); } catch (e) { return {}; }
}

async function getScope(sid, tplId) {
  try { return await repos.coupon.getScope(sid, tplId); } catch (e) { return null; }
}

async function setScope(sid, tplId, scope) {
  try { return await repos.coupon.setScope(sid, tplId, scope); } catch (e) {
    feedback.error(e, '范围保存失败');
    return null;
  }
}

module.exports = {
  TYPE_TEXT, SCENE_ALL,
  ensureSeed, mine, available, availableFor, claim, consume,
  discount, statusOf, typeText, faceOf,
  listTemplates, getTemplate, createTemplate, updateTemplate, toggleTemplate, removeTemplate,
  listMineScope, getScope, setScope
};
