const storage = require('../core/storage');
// utils/history.js — 浏览足迹（本地持久化，最多保留 60 条）
const KEY = 'zhichi_history';
const MAX = 60;

function getList() {
  return storage.get(KEY) || [];
}
function save(list) {
  storage.set(KEY, list);
  return list;
}
// 记录一次浏览（同一作品去重后置顶；受"隐私设置-浏览足迹记录"开关控制）
function add(work) {
  if (!work || !work.id) return getList();
  const privacy = storage.get('zhichi_privacy') || {};
  if (privacy.trackHistory === false) return getList();
  const item = {
    id: work.id,
    title: work.title,
    price: work.price,
    cover: work.cover,
    hue: work.hue || ['#C87B5A', '#B06550'],
    artisan: (work.artisan && work.artisan.name) || '',
    at: Date.now()
  };
  let list = getList().filter((x) => x.id !== work.id);
  list.unshift(item);
  if (list.length > MAX) list = list.slice(0, MAX);
  return save(list);
}
function remove(id) {
  return save(getList().filter((x) => x.id !== id));
}
function clear() {
  return save([]);
}
function count() {
  return getList().length;
}
// 按日期分组（今天 / 昨天 / 更早）
function grouped() {
  const list = getList();
  const now = new Date();
  const day0 = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const day1 = day0 - 86400000;
  const g = { today: [], yesterday: [], earlier: [] };
  list.forEach((x) => {
    if (x.at >= day0) g.today.push(x);
    else if (x.at >= day1) g.yesterday.push(x);
    else g.earlier.push(x);
  });
  const groups = [];
  if (g.today.length) groups.push({ name: '今天', items: g.today });
  if (g.yesterday.length) groups.push({ name: '昨天', items: g.yesterday });
  if (g.earlier.length) groups.push({ name: '更早', items: g.earlier });
  return groups;
}

module.exports = { getList, add, remove, clear, count, grouped };
