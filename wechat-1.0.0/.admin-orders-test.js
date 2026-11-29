// .admin-orders-test.js — 订单监控页逻辑验证
// 用法: node .admin-orders-test.js
const path = require('path');
const { bootstrap } = require('./test-shim');

// 桩件统一由 test-shim 提供（D12）。订单页的 setData 需要触发 __rendered，
// 页面内部靠它做二次渲染断言，因此传入 afterSetData。
const { ROOT, storage, clone, noop, navStub, queryStub, pages, appInstance, setPath, instantiate } = bootstrap({
  afterSetData: (inst) => { if (inst.__rendered) inst.__rendered(); }
});

/* ---- 准备：登录 + 管理员验证 ---- */
const auth = require(path.join(ROOT, 'utils/auth'));
const platform = require(path.join(ROOT, 'utils/platform'));
const ordersApi = require(path.join(ROOT, 'utils/orders'));

// T0-8：本地验证态已移除；页面逻辑测试用桩（真实门禁见 .g8-gate.js）
if (typeof auth === 'object') {
  auth.isAdminVerified = () => true;
  auth.markAdminVerified = () => true;
  auth.verifyAdminCode = () => ({ ok: true });
}
platform.ensureSeed();

// 造管理员会话（auth 约定：accounts 用 uid，session 用 uid + adminVerifiedAt）
storage.set('zhichi_accounts', [{
  uid: 'U_TEST_ADMIN', phone: '13900000000', nickname: '平台管理员',
  avatarText: '管', role: 'admin', roles: ['admin', 'customer'], isArtisan: false, createdAt: Date.now()
}]);
storage.set('zhichi_session', { uid: 'U_TEST_ADMIN', loginAt: new Date().toISOString(), from: 'phone' });

// 造订单数据：覆盖 超时未发货 / 大额 / 售后中 / 正常 四种
const nowMs = Date.now();
const hoursAgo = (h) => new Date(nowMs - h * 3600 * 1000).toISOString();
const worksData = require(path.join(ROOT, 'data/products')).works;
const wOf = (i) => worksData[i % worksData.length];
const mkItem = (i, count) => {
  const w = wOf(i);
  return { id: w.id, title: w.title, price: w.price, cover: w.cover, hue: w.hue, level: w.level, artisan: w.artisan.name, count: count || 1, checked: true };
};
storage.set('zhichi_orders', [
  // 超时未发货：paid 且 80h 未发货（>48h 阈值）
  { orderNo: 'ZC20260908000001', status: 'paid', amount: 1280, count: 1, products: [mkItem(0, 1)], address: '江西省景德镇市珠山区XX路1号 张先生 13800001111', note: '', createdAt: hoursAgo(80) },
  // 大额：金额 8600 > 3000
  { orderNo: 'ZC20260910000002', status: 'paid', amount: 8600, count: 2, products: [mkItem(1, 2)], address: '北京市朝阳区XX路88号 李女士 13900002222', note: '尽快发货', createdAt: hoursAgo(20) },
  // 售后中
  { orderNo: 'ZC20260909000003', status: 'afterSale', amount: 460, count: 1, products: [mkItem(2, 1)], address: '上海市徐汇区XX路5号 王先生 13700003333', note: '杯口有磕碰', createdAt: hoursAgo(50) },
  // 正常：新单、小额
  { orderNo: 'ZC20260911000004', status: 'paid', amount: 320, count: 1, products: [mkItem(3, 1)], address: '广东省深圳市南山区XX路9号 陈女士 13600004444', note: '', createdAt: hoursAgo(3) },
  // 同地址短时多单（与上单同地址，24h 内 ≥3 即触发，这里再加 2 单凑齐）
  { orderNo: 'ZC20260911000005', status: 'paid', amount: 180, count: 1, products: [mkItem(4, 1)], address: '广东省深圳市南山区XX路9号 陈女士 13600004444', note: '', createdAt: hoursAgo(2) },
  { orderNo: 'ZC20260911000006', status: 'paid', amount: 260, count: 1, products: [mkItem(5, 1)], address: '广东省深圳市南山区XX路9号 陈女士 13600004444', note: '', createdAt: hoursAgo(1) }
]);

console.log('isLogin:', auth.isLogin());
const acc = auth.current();
console.log('current:', acc && acc.phone, '| canUseRole(admin):', auth.canUseRole('admin', acc), '| isAdminVerified:', auth.isAdminVerified());

/* ---- 加载页面 ---- */
require(path.join(ROOT, 'pages/admin-orders/admin-orders.js'));
const cfg = pages[pages.length - 1];
const inst = instantiate(cfg);

let failed = 0;
const ok = (cond, label, extra) => {
  console.log((cond ? '  ✓ ' : '  ✗ ') + label + (extra !== undefined ? '  → ' + JSON.stringify(extra) : ''));
  if (!cond) failed++;
};

console.log('\n[1] onLoad / refresh');
inst.onLoad();
ok(!!inst.data.list, 'list 已填充', inst.data.list.length);
ok(!!inst.data.stats, 'stats 已填充', inst.data.stats);
ok(inst.data._tabCounts && typeof inst.data._tabCounts.all === 'number', '_tabCounts 存在', inst.data._tabCounts);

console.log('\n[2] 每张订单卡片字段完整（WXML 依赖）');
const first = inst.data.list[0];
if (first) {
  ['_risk', '_riskText', '_riskCls', '_tags', '_tagText', '_hasTags', '_note', '_handled', '_timeText', '_amountText', '_waitText', '_countText', '_firstProduct', '_moreCount', '_addrText', 'orderNo']
    .forEach((f) => ok(first[f] !== undefined, '字段 ' + f, typeof first[f] === 'object' ? JSON.stringify(first[f]).slice(0, 60) : first[f]));
} else ok(false, '存在订单数据');

console.log('\n[3] 筛选 Tab 计数一致性');
const counts = inst.data._tabCounts;
const allN = inst.data.list.length;
ok(counts.all === allN, 'all 计数 = 全部列表长度', { all: counts.all, list: allN });
ok(counts.abnormal <= counts.all && counts.timeout <= counts.all && counts.big <= counts.all && counts.afterSale <= counts.all, '各分类计数 <= 总数');

console.log('\n[4] 切换 Tab');
['abnormal', 'timeout', 'big', 'afterSale', 'all'].forEach((k) => {
  inst.switchTab({ currentTarget: { dataset: { k } } });
  ok(inst.data.tab === k && Array.isArray(inst.data.list), '切换到 ' + k, inst.data.list.length);
});
inst.switchTab({ currentTarget: { dataset: { k: 'abnormal' } } });
const abn = inst.data.list;
ok(abn.every((o) => o._risk !== 'normal'), '异常列表内全部非 normal');

console.log('\n[5] 打开详情 / 店铺反查');
if (abn.length) {
  inst.openDetail({ currentTarget: { dataset: { no: abn[0].orderNo } } });
  ok(inst.data.detailOpen === true, 'detailOpen=true');
  const d = inst.data.detail;
  ok(!!d && !!d.products && d.products.length > 0, '商品行存在', d && d.products.length);
  if (d && d.products[0]) {
    ok(d.products[0]._artisan !== undefined, '商品行 _artisan', d.products[0]._artisan);
    ok(/^¥/.test(d.products[0]._priceText), '商品行 _priceText', d.products[0]._priceText);
    ok(/^¥/.test(d.products[0]._sumText), '商品行 _sumText', d.products[0]._sumText);
  }
  ok(d._shopName !== undefined, '店铺名', d._shopName);
  ok(d._statusText !== undefined, '状态文案', d._statusText);

  console.log('\n[6] 人工标记落库');
  const no = d.orderNo;
  inst.openMark();
  ok(inst.data.markPanel === true, '标记面板打开');
  const before = platform.getOrdersMeta(no);
  inst.toggleMarkTag({ currentTarget: { dataset: { t: 'manualWatch' } } });
  inst.toggleMarkTag({ currentTarget: { dataset: { t: 'suspected' } } });
  inst.onMarkNote({ detail: { value: '疑似黄牛批量下单' } });
  inst.saveMark('high');
  const after = platform.getOrdersMeta(no);
  ok(after.risk === 'high', 'risk 写入 high', after.risk);
  ok(after.note === '疑似黄牛批量下单', 'note 写入', after.note);
  ok(after.tags.length >= 1, 'tags 写入', after.tags);
  ok(inst.data.detailOpen === false, '保存后关闭详情');

  console.log('\n[7] 列表反映人工风险等级');
  inst.switchTab({ currentTarget: { dataset: { k: 'all' } } });
  const hit = inst.data.list.find((o) => o.orderNo === no);
  ok(hit && hit._risk === 'high', '列表中该单为 high', hit && hit._risk);
  ok(hit && hit._riskCls === 'high', '_riskCls = high', hit && hit._riskCls);

  console.log('\n[8] 清除标记');
  inst.openDetail({ currentTarget: { dataset: { no } } });
  inst.clearMark();
  const cleared = platform.getOrdersMeta(no);
  ok(!cleared.note && (!cleared.tags || cleared.tags.length === 0), '标记已清空', cleared);
}

console.log('\n[9] 催发货 / 跳转仲裁');
inst.switchTab({ currentTarget: { dataset: { k: 'all' } } });
if (inst.data.list.length) {
  inst.openDetail({ currentTarget: { dataset: { no: inst.data.list[0].orderNo } } });
  inst.urgeShip();
  ok(true, 'urgeShip 无异常');
  inst.goDispute();
  ok(inst.data.detailOpen === false, 'goDispute 后关闭详情');
}

console.log('\n[10] 未授权守卫');
storage.set('zhichi_session', {});
const inst2 = instantiate(cfg);
inst2.onLoad();
ok(!inst2.data.list || inst2.data.list.length === 0, '未登录时 list 为空', inst2.data.list && inst2.data.list.length);

console.log('\n' + (failed === 0 ? '✅ 全部通过' : '❌ 失败 ' + failed + ' 项'));
process.exit(failed === 0 ? 0 : 1);
