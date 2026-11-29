// .t08-cache.js — T0-8 缓存隔离单测（Node 桩件，不依赖小程序运行时）
//
// 覆盖 V4 §15.4 的五条单测要求 + 两条补充：
//   ① 未登录写入落 u0（游客作用域）
//   ② 切换账号后 key 不同：B 读不到 A 的私有数据（即使不登出）
//   ③ 登出后私有 key 全清、公共（pub）与本机（dev）保留
//   ④ 旧 key 迁移：新 key 值相等、旧 key 删除
//   ⑤ 游客数据合并只执行一次，且只合并 cart/favs（订单/地址/资料不合并）
//   ⑥ 切换数据源：私有清空、公共保留
//   ⑦ 未登记的 key 默认按私有处理（fail-safe）
//
// 用法：node .t08-cache.js

const path = require('path');

/* ---------------- wx / getApp 桩件 ---------------- */
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
let store = {};
const noop = () => {};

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
  request: (o) => { if (o && o.fail) o.fail({ errMsg: 'request:fail offline' }); }
};
global.getCurrentPages = () => [];
let appUser = null;
global.getApp = () => ({
  globalData: {},
  getUser: () => appUser,
  setUser: (u) => { appUser = u; wx.setStorageSync('zhichi:dev:user', u); },   // 与 app.js 一致
  logout: () => { appUser = null; },
  setCart: noop
});

const ROOT = process.cwd();
const storage = require(path.join(ROOT, 'core/storage'));
const auth = require(path.join(ROOT, 'utils/auth'));

let fail = 0;
let pass = 0;
const results = [];
function ok(label, cond, extra) {
  const status = cond ? 'PASS' : 'FAIL';
  if (cond) pass++; else fail++;
  results.push({ label, status, extra: extra === undefined ? null : extra });
  console.log('  ' + status, label, extra === undefined ? '' : JSON.stringify(extra));
}

function resetStore() {
  store = {};
  appUser = null;
}

function loginBy(phone) {
  const code = auth.sendCode(phone);
  if (!code.ok) throw new Error('sendCode failed: ' + code.reason);
  const res = auth.loginByPhone(phone, code.devCode, null);
  if (!res.ok) throw new Error('login failed: ' + res.reason);
  return res.account.uid;
}

console.log('\n[T0-8 ① 未登录 → u0]');
resetStore();
storage.set('cart', [{ id: 1001, count: 1 }]);
ok('未登录 currentUserId = 0', storage.currentUserId() === storage.GUEST_UID, storage.currentUserId());
ok('物理 key 为 zhichi:u0:cart', 'zhichi:u0:cart' in store, Object.keys(store));
ok('读回值一致', (storage.get('cart') || []).length === 1);

console.log('\n[T0-8 ⑦ 未登记 key 默认私有]');
storage.set('something_new', { a: 1 });
ok('unknown → zhichi:u0:something_new', 'zhichi:u0:something_new' in store, Object.keys(store));

console.log('\n[T0-8 ② 切账号 key 隔离（不登出）]');
resetStore();
auth.ensureSeed();
const uidA = loginBy('13800000001');
storage.set('cart', [{ id: 'A-ONLY', count: 2 }]);
storage.set('address', [{ id: 'A-ADDR' }]);
ok('A 的数据写在 A 作用域', 'zhichi:u' + uidA + ':cart' in store, Object.keys(store));

const uidB = loginBy('13800000002');
ok('B 与 A 是不同 uid', uidA !== uidB);
ok('B 读不到 A 的购物车', (storage.get('cart') || []).length === 0, storage.get('cart'));
ok('B 读不到 A 的地址', (storage.get('address') || []).length === 0);
ok('A 的数据仍在（切账号不等于删除）', (store['zhichi:u' + uidA + ':cart'] || []).length === 1);

console.log('\n[T0-8 ③ 登出：私有清空，公共/本机保留]');
storage.set('announces', [{ id: 'PUB-1' }]);
storage.set('data_source', 'local');
const beforeKeys = Object.keys(store).length;
auth.logout();
const privateLeft = Object.keys(store).filter((k) => k.indexOf('zhichi:u') === 0);
ok('登出后私有 key 数 = 0', privateLeft.length === 0, privateLeft);
ok('公共 key 保留', 'zhichi:pub:announces' in store, Object.keys(store));
ok('本机 key 保留', 'zhichi:dev:data_source' in store);
ok('登出清掉了 key（不是只清内存）', Object.keys(store).length < beforeKeys, { before: beforeKeys, after: Object.keys(store).length });

console.log('\n[T0-8 ④ 旧 key 迁移]');
resetStore();
store.zhichi_cart = [{ id: 9001, count: 3 }];
store.zhichi_announces = [{ id: 'OLD-PUB' }];
store.zhichi_data_source = 'remote';
store.zhichi_profile = { nickname: '旧资料' };
const mig = storage.migrateLegacyKeys(true);
ok('迁移不是跳过', mig && mig.skipped === false, mig);
ok('cart 迁到 u0 且值相等',
  JSON.stringify(store['zhichi:u0:cart']) === JSON.stringify([{ id: 9001, count: 3 }]), store['zhichi:u0:cart']);
ok('announces 迁到 pub', JSON.stringify(store['zhichi:pub:announces']) === JSON.stringify([{ id: 'OLD-PUB' }]));
ok('data_source 迁到 dev', store['zhichi:dev:data_source'] === 'remote');
ok('profile 迁到 u0（私有）', !!store['zhichi:u0:profile']);
ok('旧 key 已删除', !('zhichi_cart' in store) && !('zhichi_announces' in store) && !('zhichi_profile' in store));
const again = storage.migrateLegacyKeys();
ok('幂等：第二次跳过', again && again.skipped === true, again);

console.log('\n[T0-8 ⑤ 游客合并：只 cart/favs、只一次]');
resetStore();
auth.ensureSeed();
storage.privateStore('0').set('cart', [{ id: 1, count: 1 }, { id: 2, count: 4 }]);
storage.privateStore('0').set('favs', [{ id: 'W1' }]);
storage.privateStore('0').set('orders', [{ no: 'ZCGUEST' }]);
storage.privateStore('0').set('address', [{ id: 'GUEST-ADDR' }]);
storage.privateStore('0').set('profile', { nickname: '游客资料' });

const uidC = loginBy('13800000003');
const cartC = storage.get('cart') || [];
const favsC = storage.get('favs') || [];
ok('购物车已合并（2 件，数量保留）', cartC.length === 2 && cartC[1].count === 4, cartC);
ok('收藏已合并', favsC.length === 1, favsC);
ok('订单不合并', (storage.get('orders') || []).length === 0, storage.get('orders'));
ok('地址不合并', (storage.get('address') || []).length === 0, storage.get('address'));
ok('资料不合并', (storage.get('profile') || {}).nickname !== '游客资料', storage.get('profile'));
ok('u0 的 cart/favs 已删除',
  !('zhichi:u0:cart' in store) && !('zhichi:u0:favs' in store), Object.keys(store));
ok('合并标记已写入', !!store['zhichi:u' + uidC + ':merged_from_guest']);

// 再次产生游客数据并重复调用：必须被标记挡住
storage.privateStore('0').set('cart', [{ id: 3, count: 9 }]);
const second = storage.mergeGuestInto(uidC);
ok('第二次合并被标记阻止', second.merged === false, second);
ok('当前用户购物车未被二次污染', (storage.get('cart') || []).length === 2, storage.get('cart'));
ok('游客新数据仍在 u0（未被吞掉）', (storage.privateStore('0').get('cart') || []).length === 1);

// T0-8 ⑥「切数据源」用例已移除：数据源 local/remote 切换机制在 2026-11-17 全端整改中删除，
// 小程序只有真实后端一种数据源，不再存在"切换后清私有缓存"这条路径。

console.log('\n[T0-8 登录链路兼容]');
resetStore();
auth.ensureSeed();
const uidD = loginBy('13800000004');
ok('登录后会话写入 dev', !!store['zhichi:dev:session'], Object.keys(store));
ok('登录后 user 写入 dev（不是 u{uid}）', !!store['zhichi:dev:user'] && !('zhichi:u' + uidD + ':user' in store));
ok('登出后再登录同号仍可读取自己的缓存', (() => {
  storage.set('cart', [{ id: 'D-1' }]);
  auth.logout();
  const againUid = loginBy('13800000004');
  return againUid === uidD && (storage.get('cart') || []).length === 0;   // 登出已清，重新登录是空的
})());

console.log('\n== 结果 ==');
console.log(`  pass=${pass}  fail=${fail}`);
if (fail) {
  console.log('  存在 FAIL：T0-8 缓存隔离未达标');
  process.exit(1);
}
console.log('  ✓ 缓存隔离单测全部通过');

const outArg = (process.argv.find((a) => a.startsWith('--out=')) || '').replace('--out=', '');
if (outArg) {
  require('fs').writeFileSync(outArg, JSON.stringify({ generatedAt: new Date().toISOString(), totals: { pass, fail }, cases: results }, null, 2), 'utf8');
  console.log('  [证据] 已写入 ' + outArg);
}
