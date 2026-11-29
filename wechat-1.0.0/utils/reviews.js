const storage = require('../core/storage');
// utils/reviews.js — 作品评价（本地持久化 + 演示种子数据）
// 评价结构：{ user, anon, stars, text, imgs: [], append: '', at, tags: [] }
const KEY = 'zhichi_reviews';
const KEY_USERS = 'zhichi_reviewed_orders'; // 已评价订单，避免重复评价

const SEED_DEFAULT = [
  { user: '茶友**青', anon: true, stars: 5, text: '釉色很正，柴烧开片细腻，和描述一致，值这个价。', imgs: [], append: '', at: '2天前', tags: ['釉色正', '做工细'] },
  { user: '客人**谷', anon: true, stars: 5, text: '包装很用心，器物比图片更有质感，送人也体面。', imgs: [], append: '', at: '6天前', tags: ['包装好'] },
  { user: '藏家**白', anon: false, stars: 4, text: '整体满意，口径比预想略小一点，泡茶正合适。', imgs: [], append: '用了一个月，越养越润。', at: '12天前', tags: ['手感好'] }
];

function getAll() {
  return storage.get(KEY) || {};
}
// 某作品的评价列表（含新增 + 种子）
function getByWork(id) {
  const all = getAll();
  const mine = all[id] || [];
  const seed = SEED_DEFAULT.slice(0, 2 + ((Number(id) % 2) || 0));
  return mine.concat(seed);
}
function add(workId, review) {
  const all = getAll();
  const list = all[workId] || [];
  list.unshift(Object.assign({ at: '刚刚', tags: [] }, review));
  all[workId] = list;
  storage.set(KEY, all);
  return list;
}
function count(id) {
  return getByWork(id).length;
}
// 好评率（4 星及以上占比）
function goodRate(id) {
  const list = getByWork(id);
  if (!list.length) return '100';
  const good = list.filter((r) => (r.stars || 5) >= 4).length;
  return ((good / list.length) * 100).toFixed(0);
}
function avgStars(id) {
  const list = getByWork(id);
  if (!list.length) return '5.0';
  const sum = list.reduce((s, r) => s + (r.stars || 5), 0);
  return (sum / list.length).toFixed(1);
}
// 星级分布 {5:n,4:n,...}
function starDist(id) {
  const list = getByWork(id);
  const d = { 5: 0, 4: 0, 3: 0, 2: 0, 1: 0 };
  list.forEach((r) => { d[r.stars || 5] = (d[r.stars || 5] || 0) + 1; });
  return [5, 4, 3, 2, 1].map((s) => ({ star: s, n: d[s] || 0 }));
}

/* ---------- 已评价订单 ---------- */
function reviewedOrders() {
  return storage.get(KEY_USERS) || [];
}
function markReviewed(orderNo) {
  const list = reviewedOrders();
  if (!list.includes(orderNo)) list.push(orderNo);
  storage.set(KEY_USERS, list);
  return list;
}
function isReviewed(orderNo) {
  return reviewedOrders().includes(orderNo);
}

module.exports = { getByWork, add, count, goodRate, avgStars, starDist, markReviewed, isReviewed };
