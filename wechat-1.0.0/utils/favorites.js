const storage = require('../core/storage');
// utils/favorites.js — 收藏（心愿单）数据层
// 收藏内容 = 商品快照 + 收藏时间，持久化到本地，跨页全局同步

const { works } = require('../data/products');

const KEY = 'zhichi_favs';

function getFavs() {
  return storage.get(KEY) || [];
}

// 全局写回 + 持久化 + 同步角标
function setFavs(list) {
  storage.set(KEY, list);
  const app = getApp();
  if (app) app.globalData.favCount = list.length;
  return list;
}

function has(id) {
  return getFavs().some((f) => f.id === id);
}

// 收藏：写入商品最新快照（价格/封面等可能变化）
function add(id) {
  const prod = works.find((w) => w.id === id);
  if (!prod || has(id)) return getFavs();
  const list = getFavs();
  list.unshift({
    id: prod.id,
    title: prod.title,
    price: prod.price,
    original: prod.original,
    cover: prod.cover,
    hue: prod.hue,
    level: prod.level,
    artisan: prod.artisan,
    tags: prod.tags,
    favAt: Date.now()
  });
  return setFavs(list);
}

function remove(id) {
  return setFavs(getFavs().filter((f) => f.id !== id));
}

// 切换并返回最新收藏状态（true=已收藏）
function toggle(id) {
  return has(id) ? (remove(id), false) : (add(id), true);
}

function count() {
  return getFavs().length;
}

// 供详情页判断并返回最新快照，若已收藏但商品下架则自动清理
function ensureFresh() {
  const list = getFavs();
  const valid = list.filter((f) => works.some((w) => w.id === f.id));
  if (valid.length !== list.length) setFavs(valid);
  return valid;
}

module.exports = { getFavs, setFavs, has, add, remove, toggle, count, ensureFresh };
