// services/history.service.js — 浏览足迹
// 隐私开关（zhichi_privacy.trackHistory === false）时不记录，只读历史不受影响。

const repos = require('../repositories/index.js');
const storage = require('../core/storage');
const feedback = require('../core/feedback');

function trackingEnabled() {
  try {
    const p = storage.get('zhichi_privacy') || {};
    return p.trackHistory !== false;
  } catch (e) {
    return true;
  }
}

/**
 * 足迹列表：后端给 {id(足迹行), productId(作品), title, price, cover, hueFrom, hueTo, artisan, at}，
 * 页面要 {id, title, price, cover, hue[2], artisan, at}。
 * ★ id 与 productId 必须分开：删除用足迹行 id，跳详情用作品 id。
 */
function mapItem(x) {
  return {
    id: String(x.id),
    productId: String(x.productId || ''),
    title: x.title || '',
    price: x.price || '',
    cover: x.cover || '',
    hue: [x.hueFrom || '#C87B5A', x.hueTo || '#B06550'],
    artisan: x.artisan || '',
    at: Number(x.at || 0)
  };
}

async function list() {
  try {
    const rows = await repos.history.list();
    return (rows || []).map(mapItem);
  } catch (e) { return []; }
}

async function add(work) {
  if (!work || !work.id || !trackingEnabled()) return false;
  try {
    await repos.history.add(work);
    return true;
  } catch (e) {
    return false;
  }
}

async function remove(id) {
  try { await repos.history.remove(id); return true; } catch (e) { return false; }
}

async function clear() {
  try { await repos.history.clear(); return true; } catch (e) {
    feedback.error(e, '足迹清理失败');
    return false;
  }
}

async function count() {
  try { return (await list()).length; } catch (e) { return 0; }
}

// 按日分组：今天 / 昨天 / 更早
async function grouped() {
  const all = await list();
  if (!all.length) return [];
  const now = new Date();
  const day0 = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const day1 = day0 - 86400000;
  const bucket = { today: [], yesterday: [], earlier: [] };
  all.forEach((x) => {
    if (x.at >= day0) bucket.today.push(x);
    else if (x.at >= day1) bucket.yesterday.push(x);
    else bucket.earlier.push(x);
  });
  const groups = [];
  if (bucket.today.length) groups.push({ name: '今天', items: bucket.today });
  if (bucket.yesterday.length) groups.push({ name: '昨天', items: bucket.yesterday });
  if (bucket.earlier.length) groups.push({ name: '更早', items: bucket.earlier });
  return groups;
}

module.exports = { list, add, remove, clear, count, grouped, trackingEnabled };
