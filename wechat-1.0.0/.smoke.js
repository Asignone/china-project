// 本地数据层冒烟测试（Node 环境，模拟 wx.* 存储）
const store = {};
global.wx = {
  getStorageSync: (k) => (k in store ? store[k] : ''),
  setStorageSync: (k, v) => { store[k] = v; },
  removeStorageSync: (k) => { delete store[k]; },
  getStorageInfoSync: () => ({ keys: Object.keys(store) })
};

const ROOT = './utils/';
const addr = require(ROOT + 'address');
const hist = require(ROOT + 'history');
const rev = require(ROOT + 'reviews');
const msg = require(ROOT + 'messages');
const as = require(ROOT + 'aftersale');
const logi = require(ROOT + 'logistics');
const merchant = require(ROOT + 'merchant');

let fail = 0;
function ok(label, cond, extra) {
  if (cond) console.log('  PASS', label, extra === undefined ? '' : JSON.stringify(extra));
  else { fail++; console.log('  FAIL', label, extra === undefined ? '' : JSON.stringify(extra)); }
}

console.log('\n[address]');
const a1 = addr.add({ name: '张三', phone: '13800000001', province: '福建省', city: '南平市', district: '建阳区', detail: '水吉镇 1 号' });
const a2 = addr.add({ name: '李四', phone: '13800000002', province: '浙江省', city: '杭州市', district: '西湖区', detail: '龙井路 8 号' });
ok('count=2', addr.count() === 2, addr.count());
ok('first is default', addr.getDefault().id === a1.id);
addr.setDefault(a2.id);
ok('setDefault switches', addr.getDefault().id === a2.id);
ok('line()', addr.line(a1).indexOf('福建省') === 0, addr.line(a1));
addr.remove(a2.id);
ok('remove → count=1', addr.count() === 1);
ok('re-defaulted', addr.getDefault().id === a1.id);

console.log('\n[history]');
hist.clear();
const w = (id, t) => ({ id, title: t, cover: '', price: 100, master: '章景泰' });
hist.add(w('W1', '建盏一'));
hist.add(w('W2', '建盏二'));
hist.add(w('W1', '建盏一'));
ok('dedupe → 2', hist.count() === 2, hist.count());
ok('newest first', hist.getList()[0].id === 'W1');
ok('grouped', hist.grouped().length >= 1, hist.grouped().map(g => g.label));
hist.remove('W1');
ok('removeItem → 1', hist.count() === 1);

console.log('\n[reviews]');
ok('seed on 1001 (3)', rev.getByWork(1001).length === 3, rev.getByWork(1001).length);
ok('seed on 1002 (2)', rev.getByWork(1002).length === 2, rev.getByWork(1002).length);
rev.add(1002, { stars: 4, text: '测试评价', user: '我', anon: false });
ok('add → 3', rev.getByWork(1002).length === 3, rev.getByWork(1002).length);
ok('avgStars', rev.avgStars(1001) > 0, rev.avgStars(1001));
ok('goodRate', rev.goodRate(1001) > 0, rev.goodRate(1001));
ok('starDist sum', rev.starDist(1001).reduce((s, x) => s + x.n, 0) === rev.count(1001), rev.starDist(1001));
rev.markReviewed('ZC9001');
ok('isReviewed', rev.isReviewed('ZC9001') === true);
ok('notReviewed', rev.isReviewed('ZC9002') === false);

console.log('\n[aftersale]');
ok('TYPE', Object.keys(as.TYPE).length === 3, as.TYPE);
const rec = as.create('ZC123', { type: 'returnRefund', typeText: as.TYPE.returnRefund, reason: '运输破损', amount: 268, refundText: as.METHODS.returnRefund });
ok('create returns item', !!rec && typeof rec.no === 'string' && rec.no.slice(0, 2) === 'AS', rec.no);
ok('statusText', rec.statusText === as.STATUS.pending, rec.statusText);
ok('getByOrder', as.getByOrder('ZC123').length === 1);
ok('getOne', as.getOne(rec.no).amount === 268);
as.advance(rec.no, 'agreed');
ok('advance', as.getOne(rec.no).statusText === as.STATUS.agreed, as.getOne(rec.no).statusText);
ok('REASONS keys', Object.keys(as.REASONS).length === 3);

console.log('\n[logistics]');
['paid', 'shipped', 'done', 'afterSale'].forEach((st) => {
  const i = logi.info({ orderNo: 'ZC2026091000' + st.length, status: st, shopName: '建阳窑', carrier: '顺丰速运' });
  ok(st + ' → steps', i && i.steps.length > 0, { carrier: i.carrier, n: i.steps.length, signed: i.signed, newest: i.steps[0].text });
});
ok('CARRIERS', Array.isArray(logi.CARRIERS) && logi.CARRIERS.length >= 3, logi.CARRIERS);
const li1 = logi.info({ orderNo: 'SAME', status: 'shipped' });
const li2 = logi.info({ orderNo: 'SAME', status: 'shipped' });
ok('deterministic', JSON.stringify(li1) === JSON.stringify(li2));

console.log('\n[merchant]');
merchant.saveShopCustom('S1', {
  shopName: '测试窑口', intro: '一句话简介',
  video: { url: 'wxfile://v.mp4', title: '店铺短片', duration: 14, poster: 'p.png' },
  introImgs: ['a.png', 'b.png'], avatarUrl: 'av.png', coverUrl: 'cv.png'
});
const ms = merchant.mergeShop({ sid: 'S1', shopName: '原名', intro: '原简介', fans: 10, video: { url: '', duration: 0 } });
ok('mergeShop.name', ms.shopName === '测试窑口', ms.shopName);
ok('mergeShop.video.url', ms.video && ms.video.url === 'wxfile://v.mp4', ms.video);
ok('mergeShop.video merged over base', ms.video.duration === 14, ms.video && ms.video.duration);
ok('mergeShop.introImgs', ms.introImgs.length === 2);
ok('mergeShop keeps base field', ms.fans === 10);
ok('mergeShop untouched sid', ms.sid === 'S1');
merchant.saveWorkCustom('1001', { title: '新标题', video: { url: 'p.mp4', duration: 9 }, imgs: ['x.png'] });
const mw = merchant.mergeWork({ id: '1001', title: '原题', desc: '原描述', price: 268 });
ok('mergeWork.title', mw.title === '新标题', mw.title);
ok('mergeWork.video.url', mw.video && mw.video.url === 'p.mp4');
ok('mergeWork.imgs', mw.imgs.length === 1);
ok('mergeWork keeps base', mw.price === 268);

console.log('\n[messages]');
const th = msg.getThreads();
ok('threads', th.length === 4, th.length);
ok('unreadTotal = 3', msg.unreadTotal() === 3, msg.unreadTotal());
ok('ofType order', msg.ofType('order').length === 2, msg.ofType('order').length);
ok('ofType consult', msg.ofType('consult').length === 1);
ok('ofType all', msg.ofType('all').length === 4);
const cid = msg.startConsult('执瓷客服', '你好');
ok('startConsult returns id', typeof cid === 'string' && cid[0] === 'c', cid);
ok('consult created', msg.getThreads().length === 5);
ok('consult has my msg', msg.getThread(cid).msgs[0].text === '你好');
msg.send(cid, '补充一句');
ok('send appends', msg.getThread(cid).msgs.length === 2);
const kv1 = msg.unreadTotal();
msg.markRead('t1');
ok('markRead reduces', msg.unreadTotal() === kv1 - 2, msg.unreadTotal());

console.log('\n==== ' + (fail === 0 ? 'ALL PASS' : fail + ' FAILED') + ' ====');
process.exit(fail === 0 ? 0 : 1);
