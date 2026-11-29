const storage = require('../core/storage');
// utils/address.js — 顾客收货地址（本地持久化）
// 支持增 / 删 / 改 / 设默认；结算页读取默认地址
const KEY = 'zhichi_address';

// 生成唯一 id（时间戳 + 随机后缀，避免同一毫秒内连续新增发生碰撞）
function uid() {
  return 'addr' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
}

function getList() {
  return storage.get(KEY) || [];
}
function save(list) {
  storage.set(KEY, list);
  return list;
}
function add(a) {
  const list = getList();
  if (a.isDefault) list.forEach((x) => { x.isDefault = false; });
  const item = Object.assign({ id: uid(), isDefault: list.length === 0 }, a);
  if (a.isDefault) item.isDefault = true;
  list.push(item);
  save(list);
  return item;
}
function update(id, patch) {
  const list = getList().map((x) => (x.id === id ? Object.assign({}, x, patch) : x));
  if (patch && patch.isDefault) list.forEach((x) => { if (x.id !== id) x.isDefault = false; });
  return save(list);
}
function remove(id) {
  const list = save(getList().filter((x) => x.id !== id));
  if (list.length && !list.some((x) => x.isDefault)) list[0].isDefault = true;
  save(list);
  return list;
}
function setDefault(id) {
  return save(getList().map((x) => Object.assign({}, x, { isDefault: x.id === id })));
}
function getDefault() {
  const list = getList();
  return list.find((x) => x.isDefault) || list[0] || null;
}
function count() {
  return getList().length;
}
// 地址一行文本
function line(a) {
  if (!a) return '';
  return `${a.province || ''}${a.city || ''}${a.district || ''}${a.detail || ''}`;
}

module.exports = { getList, add, update, remove, setDefault, getDefault, count, line };
