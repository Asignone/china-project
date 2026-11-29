// repositories/coupon.repository.js — 优惠券数据访问
//
// 三张表对应关系（见数据模型 3.4）：
//   coupon_template        → 券模板
//   user_coupon            → 我的券
//   shop_coupon_policy     → 匠人对某模板的接受设置（范围 / 门槛）
//
// 本地实现复用 utils/coupons 的存储与编号，后台券管理页仍在读写同一份数据，
// 保证"管理员发券 → 顾客领券"在本地演示态下闭环。

const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/coupons');

const local = {
  ensureSeed() {
    legacy.ensureSeed();
    return mock.write(true);
  },
  listTemplates(opts) {
    return mock.resolve(legacy.listTemplates(opts));
  },
  getTemplate(id) {
    return mock.resolve(legacy.getTemplate(id));
  },
  createTemplate(payload) {
    return mock.write(legacy.createTemplate(payload));
  },
  updateTemplate(id, patch) {
    return mock.write(legacy.updateTemplate(id, patch));
  },
  toggleTemplate(id, enabled) {
    return mock.write(legacy.toggleTemplate(id, enabled));
  },
  removeTemplate(id) {
    legacy.removeTemplate(id);
    return mock.write(true);
  },
  listMine() {
    // 原始 user_coupon 记录（含 tplId / usedAt），状态由 service 计算
    return mock.resolve(legacy.listMine());
  },
  claim(tplId) {
    return mock.write(legacy.claim(tplId));
  },
  consume(userCouponId, orderNo) {
    return mock.write(legacy.consume(userCouponId, orderNo));
  },
  getScope(sid, tplId) {
    return mock.resolve(legacy.getScope(sid, tplId));
  },
  setScope(sid, tplId, scope) {
    return mock.write(legacy.setScope(sid, tplId, scope));
  },
  listMineScope(sid) {
    return mock.resolve(legacy.listMineScope(sid));
  }
};

// 后端模板字段 → 前端模板字段（页面与 service 统一用前端旧词汇）
//   couponType → type；thresholdAmount → threshold；discountValue/Unit → amount；
//   totalQuantity → total；perUserLimit → perUser；claimedCount → claimed；usedCount → used；
//   startsAt/endsAt → startAt/endAt；scopes[] → scene / craftSubs
function normalizeTemplate(t) {
  if (!t) return t;
  const amount = (t.couponType === 'discount')
    ? Math.round(Number(t.discountValue || 0) / 100)   // rate_bp 9000 → 90（9 折）
    : Number(t.discountValue || 0);                    // full/free 金额直减
  const scopes = t.scopes || [];
  const scene = scopes.filter((s) => s.scopeType === 'scene').map((s) => s.scopeCode).find(Boolean) || 'all';
  const craftSubs = scopes.filter((s) => s.scopeType === 'craft_sub')
    .map((s) => s.scopeName || s.scopeCode).filter(Boolean);
  return Object.assign({}, t, {
    type: t.couponType,
    amount,
    threshold: Number(t.thresholdAmount || 0),
    total: Number(t.totalQuantity || 0),
    claimed: Number(t.claimedCount || 0),
    used: Number(t.usedCount || 0),
    perUser: Number(t.perUserLimit || 1),
    startAt: t.startsAt,
    endAt: t.endsAt,
    scene,
    craftSubs
  });
}

// 后端 UserCouponVO → 前端 user_coupon 记录（{id, tplId, usedAt, _tpl}）
function normalizeUserCoupon(u) {
  if (!u) return u;
  const tpl = u.template ? normalizeTemplate(u.template) : null;
  return {
    id: u.id,
    tplId: u.templateId,
    usedAt: u.usedAt || '',
    status: u.status,       // unused/used/expired（服务端已推导）
    _tpl: tpl || { id: u.templateId }
  };
}

// 后端 ShopCouponScopeVO → 前端 scope 形状（accepted/scenes/craftSubs/minThreshold）
function normalizeScope(scope) {
  if (!scope) return scope;
  const scenes = (scope.scopes || []).filter((s) => s.scopeType === 'scene')
    .map((s) => s.scopeCode).filter(Boolean);
  const craftSubs = (scope.scopes || []).filter((s) => s.scopeType === 'craft_sub')
    .map((s) => s.scopeName || s.scopeCode).filter(Boolean);
  return {
    accepted: scope.accepted,
    minThreshold: Number(scope.minThreshold || 0),
    scenes,
    craftSubs,
    productIds: []
  };
}

const remote = {
  ensureSeed() { return Promise.resolve(true); },
  listTemplates(opts) {
    return http.get('/coupons/templates', { enabled: opts && opts.onlyEnabled ? 1 : '', type: opts && opts.type })
      .then((res) => (Array.isArray(res) ? res : (res && res.list) || []).map(normalizeTemplate));
  },
  getTemplate(id) { return http.get('/coupons/templates/' + id).then(normalizeTemplate); },
  createTemplate(payload) { return http.post('/coupons/templates', payload); },
  updateTemplate(id, patch) { return http.patch('/coupons/templates/' + id, patch); },
  toggleTemplate(id, enabled) { return http.post('/coupons/templates/' + id + '/toggle', { enabled }); },
  removeTemplate(id) { return http.del('/coupons/templates/' + id); },
  listMine() {
    return http.get('/coupons/mine').then((res) =>
      (Array.isArray(res) ? res : (res && res.list) || []).map(normalizeUserCoupon));
  },
  claim(tplId) { return http.post('/coupons/' + tplId + '/claim'); },
  // 核销已随下单事务内部化（F-04），前端不再调用；保留空实现避免调用方报错
  consume(userCouponId, orderNo) { return Promise.resolve(false); },
  getScope(sid, tplId) { return http.get('/shops/' + sid + '/coupon-scopes/' + tplId).then(normalizeScope); },
  setScope(sid, tplId, scope) { return http.put('/shops/' + sid + '/coupon-scopes/' + tplId, scope); },
  listMineScope(sid) {
    return http.get('/shops/' + sid + '/coupon-scopes').then((res) => {
      const list = Array.isArray(res) ? res : (res && res.list) || [];
      const map = {};
      list.forEach((sc) => { map[sc.templateId] = normalizeScope(sc); });
      return map;
    });
  }
};

module.exports = { local, remote, TYPE: legacy.TYPE, legacy };
