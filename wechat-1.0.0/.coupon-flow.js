// .coupon-flow.js — 优惠券三角色闭环集成测试（管理员发券 → 顾客领用 → 匠人限范围 → 结算抵扣）
const path = require('path');
const ROOT = process.cwd();

/* ---------- wx 桩件 ---------- */
let store = {};
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
const noop = () => {};
global.wx = {
  getStorageSync: (k) => (k in store ? clone(store[k]) : ''),
  setStorageSync: (k, v) => { store[k] = clone(v); },
  removeStorageSync: (k) => { delete store[k]; },
  showToast: noop, hideToast: noop, showLoading: noop, hideLoading: noop,
  showModal: (o) => { if (o && o.success) o.success({ confirm: true }); },
  navigateTo: noop, navigateBack: noop, switchTab: noop, redirectTo: noop,
  createSelectorQuery: () => ({ select: function () { return this; }, selectAll: function () { return this; }, boundingClientRect: function (cb) { if (cb) cb({}); return this; }, exec: function (cb) { if (cb) cb([]); return this; } }),
  getSystemInfoSync: () => ({ windowWidth: 375, windowHeight: 667, statusBarHeight: 44 }),
  nextTick: (fn) => setTimeout(fn, 0)
};
let captured = null;
const capturedApp = { globalData: {}, getUser: () => clone(store.zhichi_user) || null, setUser: noop, setCart: noop };
global.getApp = () => capturedApp;
global.getCurrentPages = () => [];
global.App = noop;
global.Page = (c) => { captured = c; };
global.Component = (c) => { captured = c; };
global.Behavior = (c) => c;

let fail = 0;
function ok(label, cond, extra) {
  if (cond) console.log('  PASS', label, extra === undefined ? '' : JSON.stringify(extra));
  else { fail++; console.log('  FAIL', label, extra === undefined ? '' : JSON.stringify(extra)); }
}
function page(rel) {
  const f = path.join(ROOT, rel);
  delete require.cache[require.resolve(f)];
  captured = null;
  require(f);
  const cfg = captured;
  const inst = Object.assign({}, cfg);
  inst.data = clone(cfg.data) || {};
  inst.setData = function (p, cb) {
    if (p) Object.keys(p).forEach((k) => {
      if (k.indexOf('.') >= 0) {
        const parts = k.split('.'); let cur = inst.data;
        for (let i = 0; i < parts.length - 1; i++) { cur[parts[i]] = cur[parts[i]] || {}; cur = cur[parts[i]]; }
        cur[parts[parts.length - 1]] = clone(p[k]);
      } else inst.data[k] = clone(p[k]);
    });
    if (typeof cb === 'function') cb();
  };
  return inst;
}

const coupons = require(path.join(ROOT, 'utils/coupons'));
const { getShopByArtisan } = require(path.join(ROOT, 'data/shops'));
const SID = getShopByArtisan('章景泰').sid;

// 茶器作品（scene=tea）
const teaCart = [{ id: 1001, price: 368, count: 1 }];
// 酒食作品（scene=dining）
const diningCart = [{ id: 1101, price: 268, count: 1 }];

console.log('\n[1] 种子数据');
store = {};
coupons.ensureSeed();
ok('3 张模板', coupons.listTemplates().length === 3, coupons.listTemplates().length);
ok('2 张我的券', coupons.listMine().length === 2);

console.log('\n[2] 顾客领券');
ok('可领取含 9折/无门槛', coupons.listAvailable().length === 2, coupons.listAvailable().map((t) => t.name));
ok('新人券已领过 → 不可重复领', !coupons.listAvailable().some((t) => t.id === 'CP-SEED-100'));
const r1 = coupons.claim('CP-SEED-200');
ok('领取 9 折券成功', r1.ok === true, r1.reason);
ok('重复领取被拦', coupons.claim('CP-SEED-200').ok === false, coupons.claim('CP-SEED-200').reason);
coupons.claim('CP-SEED-300');
coupons.claim('CP-SEED-300');
ok('无门槛券单人限领 3 张', coupons.claim('CP-SEED-300').ok === false, coupons.claim('CP-SEED-300').reason);

console.log('\n[3] 结算可用券（平台门槛 + 预计算字段）');
let usable = coupons.availableFor(teaCart);
ok('茶器订单有可用券', usable.length > 0, usable.map((u) => u._name + '/' + u._face));
ok('每张券都有 _face 文案', usable.every((u) => !!u._face), usable.map((u) => u._face));
ok('每张券都有 _name', usable.every((u) => !!u._name));
ok('每张券都有 _limitText', usable.every((u) => !!u._limitText), usable.map((u) => u._limitText));
ok('按减免额降序', usable.every((u, i, a) => i === 0 || a[i - 1]._discount >= u._discount), usable.map((u) => u._discount));
const cheap = [{ id: 1001, price: 50, count: 1 }];
ok('门槛不足时新人券不可用', !coupons.availableFor(cheap).some((u) => u.tplId === 'CP-SEED-100'));
ok('无门槛券在低价单仍可用', coupons.availableFor(cheap).some((u) => u.tplId === 'CP-SEED-300'));

console.log('\n[4] 匠人设置使用范围');
const myCoupon9 = coupons.listMine().find((u) => u.tplId === 'CP-SEED-100');
coupons.setScope(SID, 'CP-SEED-100', { accepted: false });
ok('拒绝后顾客不可用', !coupons.availableFor(teaCart).some((u) => u.tplId === 'CP-SEED-100'));
coupons.setScope(SID, 'CP-SEED-100', { accepted: true, scenes: ['dining'] });
ok('限定酒食场景 → 茶器单不可用', !coupons.availableFor(teaCart).some((u) => u.tplId === 'CP-SEED-100'));
ok('限定酒食场景 → 酒食单可用', coupons.availableFor(diningCart).some((u) => u.tplId === 'CP-SEED-100'));
coupons.setScope(SID, 'CP-SEED-100', { accepted: true, scenes: [], craftSubs: [], minThreshold: 500 });
ok('匠人抬高门槛 → 368 元不可用', !coupons.availableFor(teaCart).some((u) => u.tplId === 'CP-SEED-100'));
ok('匠人抬高门槛 → 600 元可用', coupons.availableFor([{ id: 1001, price: 600, count: 1 }]).some((u) => u.tplId === 'CP-SEED-100'));
ok('scopeContext 识别店铺', coupons.scopeContext(teaCart).sids.indexOf(SID) >= 0, coupons.scopeContext(teaCart));
coupons.setScope(SID, 'CP-SEED-100', { accepted: true, scenes: [], craftSubs: [], minThreshold: 0 });

console.log('\n[5] 减免计算与核销');
usable = coupons.availableFor(teaCart);
const u9 = usable.find((u) => u.tplId === 'CP-SEED-200');
const uNew = usable.find((u) => u.tplId === 'CP-SEED-100');
ok('9 折券 368 → 36.8', Math.abs(coupons.discount(u9, 368) - 36.8) < 0.01, coupons.discount(u9, 368));
ok('满减券 368 → 30', coupons.discount(uNew, 368) === 30, coupons.discount(uNew, 368));
ok('满减券不超过订单额', coupons.discount(uNew, 20) === 20, coupons.discount(uNew, 20));
ok('核销成功', coupons.consume(uNew.id, 'ZC-TEST-1') === true);
ok('核销后状态 used', coupons.listMine('group').used.some((u) => u.id === uNew.id));
ok('重复核销被拦', coupons.consume(uNew.id, 'ZC-TEST-2') === false);
ok('模板核销数 +1', coupons.getTemplate('CP-SEED-100').used === 1, coupons.getTemplate('CP-SEED-100').used);
ok('已用券不再出现在可用列表', !coupons.availableFor(teaCart).some((u) => u.id === uNew.id));

console.log('\n[6] 管理员页：发券 + 派生字段');
const admin = page('pages/admin-coupons/admin-coupons.js');
admin.onLoad();
ok('KPI 统计', admin.data.metrics.tplTotal === 3, admin.data.metrics);
admin.openNew();
ok('openNew → _typeIndex=0', admin.data.form._typeIndex === 0);
ok('openNew → _typeText=满减券', admin.data.form._typeText === '满减券', admin.data.form._typeText);
ok('openNew → _sceneText=全部场景', admin.data.form._sceneText === '全部场景', admin.data.form._sceneText);
admin.onType({ detail: { value: 1 } });
ok('切到折扣券 → _typeIndex=1', admin.data.form._typeIndex === 1 && admin.data.form.type === 'discount', admin.data.form._typeText);
admin.onScene({ detail: { value: 2 } });
ok('切到酒食之器 → _sceneText 同步', admin.data.form._sceneText === '酒食之器', admin.data.form._sceneText);
admin.onName({ detail: { value: '测试·酒食满减' } });
admin.onType({ detail: { value: 0 } });
admin.setData({ 'form.threshold': 200, 'form.amount': 40 });
admin.save();
ok('新建模板成功', coupons.listTemplates().length === 4, coupons.listTemplates().length);
const created = coupons.listTemplates()[0];
ok('落库不含派生字段', created._typeIndex === undefined && created._typeText === undefined, Object.keys(created).filter((k) => k[0] === '_'));
ok('落库字段正确', created.name === '测试·酒食满减' && created.threshold === 200 && created.amount === 40, { n: created.name, t: created.threshold, a: created.amount });

console.log('\n[7] 匠人页：设置范围（含编辑器展示字段）');
const art = page('pages/artisan-coupons/artisan-coupons.js');
store.zhichi_user = { role: 'artisan', isArtisan: true, artisanName: '章景泰' };
art.onLoad();
ok('列出全部模板', art.data.list.length === 4, art.data.list.length);
ok('每行有 _face', art.data.list.every((x) => !!x._face), art.data.list.map((x) => x._face));
ok('每行有 _faceCls', art.data.list.every((x) => !!x._faceCls), art.data.list.map((x) => x._faceCls));
ok('每行有 _scopeText', art.data.list.every((x) => !!x._scopeText), art.data.list.map((x) => x._scopeText));
ok('接受/拒绝计数', art.data.acceptedCount + art.data.rejectedCount === 4, { a: art.data.acceptedCount, r: art.data.rejectedCount });
const row1 = art.data.list[0];
art.openEditor({ currentTarget: { dataset: { id: row1.id } } });
ok('编辑器打开', art.data.editor === true);
ok('editingTpl 有 _face', !!art.data.editingTpl._face, art.data.editingTpl._face);
ok('editingTpl 有 _faceCls', !!art.data.editingTpl._faceCls, art.data.editingTpl._faceCls);
ok('editingTpl 有 _typeText', !!art.data.editingTpl._typeText, art.data.editingTpl._typeText);
ok('editingTpl 仍保留 id', art.data.editingTpl.id === row1.id);
art.toggleScene({ currentTarget: { dataset: { id: 'tea' } } });
ok('勾选场景 tea', art.data.editingScope.scenes.indexOf('tea') >= 0, art.data.editingScope.scenes);
art.toggleCraft({ currentTarget: { dataset: { v: '青花' } } });
ok('勾选工艺 青花', art.data.editingScope.craftSubs.indexOf('青花') >= 0, art.data.editingScope.craftSubs);
art.onMinThreshold({ detail: { value: '300' } });
ok('门槛 300', art.data.editingScope.minThreshold === 300);
art.save();
ok('保存后写入 scope', !!coupons.getScope(SID, row1.id), coupons.getScope(SID, row1.id));
ok('保存后关闭编辑器', art.data.editor === false);
ok('保存后行内 scopeText 更新', /限场景/.test(art.data.list[0]._scopeText), art.data.list[0]._scopeText);
art.quickToggle({ currentTarget: { dataset: { id: row1.id } } });
ok('快捷开关切到拒绝', coupons.getScope(SID, row1.id).accepted === false);
art.quickToggle({ currentTarget: { dataset: { id: row1.id } } });
ok('快捷开关切回接受', coupons.getScope(SID, row1.id).accepted !== false);
// 拒绝后顾客侧应立刻不可用
const tplId = row1.id;
coupons.setScope(SID, tplId, { accepted: false });
ok('匠人拒绝 → 顾客立即不可用', !coupons.availableFor(teaCart).some((u) => u.tplId === tplId));
coupons.setScope(SID, tplId, { accepted: true, scenes: [], craftSubs: [], minThreshold: 0 });

console.log('\n[8] 顾客券页：为本单选券');
const cp = page('pages/coupons/coupons.js');
cp.onLoad({ tab: 'unused', from: 'checkout' });
ok('from=checkout', cp.data.from === 'checkout');
ok('默认落在未使用 Tab', cp.data.tab === 'unused', cp.data.tab);
ok('未使用列表非空', cp.data.list.length > 0, cp.data.list.length);
ok('每张券有 _face', cp.data.list.every((u) => !!u._face));
cp.switchTab({ currentTarget: { dataset: { k: 'used' } } });
ok('切到已使用 Tab', cp.data.tab === 'used' && cp.data.list.some((u) => u._status === 'used'));
cp.switchTab({ currentTarget: { dataset: { k: 'available' } } });
ok('切到可领取 Tab', cp.data.tab === 'available' && cp.data.list.length > 0, cp.data.list.length);
cp.claim({ currentTarget: { dataset: { id: 'CP-SEED-100' } } });
ok('已领过的券领取被拒（toast 提示）', coupons.listMine().filter((u) => u.tplId === 'CP-SEED-100').length === 1);
cp.switchTab({ currentTarget: { dataset: { k: 'unused' } } });
const pickId = cp.data.list[0].id;
cp.pickForOrder({ currentTarget: { dataset: { id: pickId } } });
ok('选券写入 pending', (wx.getStorageSync('zhichi_pending_coupon') || {}).cid === pickId, wx.getStorageSync('zhichi_pending_coupon'));

console.log('\n[9] 结算页：额度抵扣与提示');
store.zhichi_cart = [{ id: 1001, price: 368, count: 1, checked: true, title: '天青釉柴烧主人杯' }];
const co = page('pages/checkout/checkout.js');
co.onLoad({});
ok('可用券列表非空', co.data.usableCoupons.length > 0, co.data.usableCoupons.map((u) => u._face));
ok('券卡有文案（不是空白）', co.data.usableCoupons.every((u) => !!u._face && !!u._name && !!u._limitText));
ok('未选券时实付=总额', co.data.finalTotal === co.data.total, { total: co.data.total, final: co.data.finalTotal });
const pick = co.data.usableCoupons[0];
co.selectCoupon({ currentTarget: { dataset: { id: pick.id } } });
ok('选券后产生减免', co.data.discount > 0, { d: co.data.discount, face: co.data.selectedCoupon._face });
ok('实付 = 总额 - 减免', Math.abs(co.data.finalTotal - (co.data.total - co.data.discount)) < 0.01, co.data.finalTotal);
co.clearCoupon();
ok('清除后恢复原价', co.data.discount === 0 && co.data.finalTotal === co.data.total);
// 回带一张不可用的券 → 给出提示
const bad = coupons.listMine().find((u) => u.tplId === 'CP-SEED-200');
coupons.setScope(SID, 'CP-SEED-200', { accepted: false });
co.refreshCoupons(bad.id);
ok('不可用券被回带时给出提示', /不满足/.test(co.data.couponHint), co.data.couponHint);
ok('不可用券未被选中', co.data.selectedCoupon === null);
coupons.setScope(SID, 'CP-SEED-200', { accepted: true });

console.log('\n==== ' + (fail === 0 ? 'ALL PASS' : fail + ' FAILED') + ' ====');
process.exit(fail === 0 ? 0 : 1);
