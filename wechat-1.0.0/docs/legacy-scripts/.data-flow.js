// .data-flow.js — 数据链路自检：page → service → repository 是否真正打通
// 用法: node .data-flow.js
// 覆盖：本地数据源下的目录/作品/购物车/结算/订单/优惠券/收藏/足迹/地址/消息/账号，
//      以及运行模式切换后仓储是否切到 remote 实现。
const path = require('path');
const ROOT = process.cwd();
const storage = require(path.join(ROOT, 'core/storage'));

/* ---------------- wx / App 桩件 ---------------- */
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
let store = {};
const noop = () => {};

global.wx = {
  getStorageSync: (k) => (k in store ? clone(store[k]) : ''),
  setStorageSync: (k, v) => { store[k] = clone(v); },
  removeStorageSync: (k) => { delete store[k]; },
  clearStorageSync: () => { store = {}; },
  showToast: noop, hideToast: noop, showLoading: noop, hideLoading: noop,
  showModal: (o) => { if (o && o.success) o.success({ confirm: true }); },
  setNavigationBarTitle: noop,
  getSystemInfoSync: () => ({ windowWidth: 375, windowHeight: 667, statusBarHeight: 44 }),
  getWindowInfo: () => ({ windowWidth: 375, windowHeight: 667, statusBarHeight: 44 }),
  getMenuButtonBoundingClientRect: () => ({ top: 52, bottom: 84, left: 278, right: 365, width: 87, height: 32 }),
  getAccountInfoSync: () => ({ miniProgram: { appId: 'wxTEST', envVersion: 'develop' } }),
  login: (o) => { if (o && o.success) o.success({ code: 'CODE-DEV' }); },
  request: (o) => { if (o && o.fail) o.fail({ errMsg: 'request:fail offline' }); },
  chooseMedia: noop, previewImage: noop, makePhoneCall: noop, setClipboardData: noop,
  pageScrollTo: noop, navigateTo: noop, switchTab: noop, redirectTo: noop, navigateBack: noop,
  stopPullDownRefresh: noop, createVideoContext: () => ({ play: noop, pause: noop })
};

const appInstance = {
  globalData: { cart: [], user: null },
  getUser() { return store.zhichi_user || this.globalData.user || null; },
  setUser(u) { store.zhichi_user = clone(u); this.globalData.user = u; },
  setCart(cart) {
    store.zhichi_cart = clone(cart);
    this.globalData.cart = cart;
    (global.getCurrentPages() || []).forEach((p) => {
      if (p && typeof p.onCartChanged === 'function') p.onCartChanged(cart);
    });
  }
};
global.getApp = () => appInstance;
global.getCurrentPages = () => [];

/* ---------------- 断言 ---------------- */
let pass = 0;
const fails = [];
function ok(cond, label, extra) {
  if (cond) { pass++; return; }
  fails.push(label + (extra === undefined ? '' : '  →  ' + JSON.stringify(extra).slice(0, 200)));
}
function eq(actual, expected, label) {
  ok(actual === expected, label, { actual, expected });
}

/* ---------------- 主流程 ---------------- */
async function main() {
  const env = require(path.join(ROOT, 'config/env'));
  const repos = require(path.join(ROOT, 'repositories'));
  const catalog = require(path.join(ROOT, 'services/catalog.service'));
  const workService = require(path.join(ROOT, 'services/work.service'));
  const cartService = require(path.join(ROOT, 'services/cart.service'));
  const checkoutService = require(path.join(ROOT, 'services/checkout.service'));
  const orderService = require(path.join(ROOT, 'services/order.service'));
  const couponService = require(path.join(ROOT, 'services/coupon.service'));
  const favoriteService = require(path.join(ROOT, 'services/favorite.service'));
  const historyService = require(path.join(ROOT, 'services/history.service'));
  const addressService = require(path.join(ROOT, 'services/address.service'));
  const messageService = require(path.join(ROOT, 'services/message.service'));
  const accountService = require(path.join(ROOT, 'services/account.service'));
  const homeService = require(path.join(ROOT, 'services/home.service'));

  console.log('数据源:', env.describe());
  eq(env.dataSource(), 'local', '开发版默认走本地模拟数据');

  /* 1. 目录与作品 */
  const dict = await catalog.dict();
  ok(dict.scenes.length >= 5, '类目字典：场景加载', dict.scenes.length);
  ok(dict.crafts.length >= 5, '类目字典：工艺加载', dict.crafts.length);

  const teaWorks = await catalog.list({ scene: 'tea' });
  ok(teaWorks.length > 0 && teaWorks.every((w) => w.scene === 'tea'), '市集按场景筛选', teaWorks.length);

  const sorted = await catalog.list({ sort: 'priceAsc' });
  ok(sorted[0].price <= sorted[sorted.length - 1].price, '按价格升序排序');

  /* 2. 作品详情聚合 */
  const detail = await workService.detail(1001);
  ok(!!detail && detail.work.id === 1001, '作品详情加载');
  ok(detail.levelText === '陶瓷大师', '作品等级文案', detail.levelText);
  ok(detail.materialRows.length === 4, '材质与烧成四要素', detail.materialRows.length);
  ok(detail.reviews.count > 0 && detail.reviews.stars !== '', '评价统计聚合', detail.reviews);

  /* 3. 购物车 */
  store.zhichi_cart = [];
  await cartService.add({ id: 1001, title: '天青釉柴烧主人杯', price: 368, cover: '', hue: [], level: 'master', artisan: '章景泰' }, 2);
  await cartService.add({ id: 1002, title: '粉彩荷塘手绘盖碗', price: 520, cover: '', hue: [], level: 'master', artisan: '程素云' }, 1);
  const cart = await cartService.get();
  eq(cart.length, 2, '加入购物车两件');
  const summary = cartService.summary(cart);
  eq(summary.checkedCount, 3, '勾选件数');
  eq(summary.total, 368 * 2 + 520, '勾选金额');
  ok(!!store.zhichi_cart, '写操作已同步 App 全局购物车');

  /* 4. 优惠券可用性（平台门槛 + 匠人范围） */
  await couponService.ensureSeed();
  const usable = await couponService.availableFor(cart);
  ok(Array.isArray(usable), '可用券计算返回数组', usable.length);
  const mine = await couponService.mine('group');
  ok(mine.unused.length > 0, '我的券分组：未使用', mine.unused.length);

  /* 4.5 收货地址（下单前置） */
  store.zhichi_address = [];
  const addr = await addressService.add({ name: '青禾', phone: '13800000001', province: '江西省', city: '景德镇市', district: '珠山区', detail: '三宝村 1 号' });
  ok(!!addr && addr.isDefault === true, '首个地址自动设为默认');
  const def = await addressService.getDefault();
  ok(def && def.name === '青禾', '取默认地址');
  ok(addressService.text(def).indexOf('青禾') > 0, '地址展示文案');

  /* 5. 结算 → 下单 */
  const preview = await checkoutService.preview();
  eq(preview.count, 3, '结算页商品件数');
  eq(preview.total, 1256, '结算页应付金额');

  const plan = await checkoutService.couponPlan(preview.items, preview.total, '');
  ok(plan.finalTotal === preview.total, '未选券时实付等于商品总额');
  const withCoupon = plan.usableCoupons[0]
    ? await checkoutService.couponPlan(preview.items, preview.total, plan.usableCoupons[0].id)
    : plan;
  if (plan.usableCoupons[0]) {
    ok(withCoupon.discount > 0, '选中可用券产生减免', withCoupon.discount);
    ok(withCoupon.finalTotal === Math.max(0, preview.total - withCoupon.discount), '实付 = 总额 - 减免');
  }

  const submit = await checkoutService.submit({
    items: preview.items,
    note: '测试下单',
    coupon: withCoupon.selectedCoupon
  });
  ok(submit.ok, '下单成功', submit.reason);
  const order = submit.order || {};
  if (!submit.ok) { console.log('\n通过 ' + pass + ' 项，失败 ' + (fails.length + 1) + ' 项'); fails.forEach((f) => console.log('  ✗ ' + f)); process.exit(1); }
  ok(!!order && order.orderNo.indexOf('ZC') === 0, '订单号生成', order && order.orderNo);
  eq(order.payableAmount, order.amount, '应付 = 实付（原型下单即支付）');
  ok(order.products.length === 2, '订单商品行快照', order.products.length);
  ok(order.shopOrders.length >= 1, '按店铺拆分订单', order.shopOrders.length);
  ok(!!order.addressDetail, '收货地址快照');

  const afterCart = await cartService.get();
  eq(afterCart.length, 0, '下单后清空已结算商品');

  const orders = await orderService.list({ status: 'all' });
  ok(orders.length >= 1 && !!orders[0].createdAtText, '订单列表带展示字段');

  /* 6. 收藏 / 足迹 / 地址 */
  storage.remove('favs');
  const faved = await favoriteService.toggleWork(1003);
  ok(faved === true, '收藏作品');
  eq(await favoriteService.count(), 1, '收藏计数');
  const overw = await favoriteService.overview();
  ok(overw.works.length === 1 && overw.recWorks.length > 0, '收藏页含推荐位');

  storage.remove('history');
  await historyService.add({ id: 1001, title: '天青釉柴烧主人杯', price: 368 });
  const groups = await historyService.grouped();
  ok(groups.length === 1 && groups[0].name === '今天', '足迹按日分组', groups.map((g) => g.name));

  /* 7. 消息 */
  const threads = await messageService.threads('all');
  ok(threads.length > 0 && typeof threads[0].last === 'string', '会话列表带最后一条消息');
  const unread = await messageService.unreadTotal();
  ok(unread >= 0, '未读计数', unread);

  /* 8. 账号与「我的」聚合 */
  await accountService.ensureSeed();
  // T0-8：登录前先放一件访客购物车，登录后应被合并（V4 §15.3 只合并 cart/favs）
  storage.set('cart', [{ id: 1001, count: 2, checked: true, price: 100 }]);
  const login = await accountService.loginByPhone('13800000001', '000000', null);
  // 验证码未发送时应当被拒绝，这里只校验异常路径不抛错
  ok(login && typeof login.ok === 'boolean', '手机号登录返回结构化结果');

  const code = await accountService.sendCode('13800000001');
  ok(code.ok && !!code.devCode, '发送验证码（演示回显）', code.reason);
  const login2 = await accountService.loginByPhone('13800000001', code.devCode, null);
  ok(login2.ok, '验证码登录成功', login2.reason);
  ok(await accountService.isLogin(), '登录态写入');
  const ov = await accountService.overview();
  ok(ov.isLogin === true, '「我的」聚合：登录态');
  ok(ov.roles.indexOf('customer') >= 0, '「我的」聚合：角色列表', ov.roles);
  // T0-8 §15.3：只合并 cart / favs；订单、地址、券、足迹、消息、资料不合并
  ok(ov.favCount === 1, '「我的」聚合：收藏已从访客合并', { fav: ov.favCount });
  ok(ov.addressCount === 0, '「我的」聚合：地址不合并（归属不同用户）', { addr: ov.addressCount });
  ok(ov.orderBadges.paid === 0, '「我的」聚合：订单不合并', ov.orderBadges);
  const mergedCart = await cartService.get();
  ok(mergedCart.length === 1 && Number(mergedCart[0].count) === 2, '登录后访客购物车合并且数量保留', mergedCart);

  /* 9. 首页 */
  const home = await homeService.load([{ id: 'static' }]);
  ok(home.heroCards.length >= 1, '首页 Hero 卡片');
  ok(home.stories.length > 0, '首页匠人故事', home.stories.length);
  ok(home.list.length > 0, '首页推荐作品', home.list.length);

  /* 10. 运行模式切换 → 仓储实现切换 */
  env.setDataSource('remote');
  eq(env.dataSource(), 'remote', '切换到正式后端数据源');
  const remoteRepos = require(path.join(ROOT, 'repositories'));
  ok(remoteRepos === repos, '仓储单例复用');
  let remoteFailed = false;
  try { await catalog.clearCache(); await remoteRepos.catalog.list({}); } catch (e) { remoteFailed = true; }
  ok(remoteFailed, 'remote 模式下请求走 HTTP（离线时抛错）');
  env.setDataSource('local');

  /* 报告 */
  console.log(`\n通过 ${pass} 项，失败 ${fails.length} 项`);
  if (fails.length) {
    fails.forEach((f) => console.log('  ✗ ' + f));
    process.exit(1);
  }
  console.log('✓ 数据链路（page → service → repository）自检通过');
  process.exit(0);
}

main().catch((e) => {
  console.error('自检异常:', e);
  process.exit(1);
});
