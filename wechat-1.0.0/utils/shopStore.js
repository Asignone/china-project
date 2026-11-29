const storage = require('../core/storage');
// utils/shopStore.js — 店铺收藏 + 店铺留言 数据层（本地持久化）
// 平台"三方"模式下，顾客可收藏店铺、给店铺留言；商家可在店铺页查看留言

const KEY_FAV = 'zhichi_shop_favs';
const KEY_MSG = 'zhichi_shop_msgs';

/* ---------------- 店铺收藏 ---------------- */
function getShopFavs() {
  return storage.get(KEY_FAV) || [];
}
function setShopFavs(list) {
  storage.set(KEY_FAV, list);
  const app = getApp();
  if (app) app.globalData.shopFavCount = list.length;
  return list;
}
function hasShopFav(sid) {
  return getShopFavs().some((s) => s.sid === sid);
}
function addShopFav(shop) {
  if (!shop || hasShopFav(shop.sid)) return getShopFavs();
  const list = getShopFavs();
  list.unshift({
    sid: shop.sid, shopName: shop.shopName, artisan: shop.artisan,
    avatarText: shop.avatarText, hue: shop.hue, level: shop.level,
    levelText: shop.levelText, city: shop.city, fans: shop.fans,
    intro: shop.intro, favAt: Date.now()
  });
  return setShopFavs(list);
}
function removeShopFav(sid) {
  return setShopFavs(getShopFavs().filter((s) => s.sid !== sid));
}
function toggleShopFav(shop) {
  if (hasShopFav(shop.sid)) { removeShopFav(shop.sid); return false; }
  addShopFav(shop); return true;
}
function shopFavCount() {
  return getShopFavs().length;
}

/* ---------------- 店铺留言 ---------------- */
// 首次进入店铺时给几条演示留言（仅原型）
const SEED = {
  default: [
    { user: '茶友**青', text: '掌柜的手作很有温度，收到就迫不及待用上了。', at: '2天前' },
    { user: '藏家**白', text: '请问这款还能定制尺寸吗？', at: '5天前' }
  ]
};

function getAllMsgs() {
  return storage.get(KEY_MSG) || {};
}
function getMessages(sid) {
  const all = getAllMsgs();
  if (all[sid]) return all[sid];
  return SEED.default;
}
function addMessage(sid, text, user) {
  const all = getAllMsgs();
  const list = all[sid] || SEED.default.slice();
  list.unshift({ user: user || '我', text, at: '刚刚', mine: true });
  all[sid] = list;
  storage.set(KEY_MSG, all);
  return list;
}
function msgCount(sid) {
  const all = getAllMsgs();
  return (all[sid] || SEED.default).length;
}

module.exports = {
  getShopFavs, hasShopFav, addShopFav, removeShopFav, toggleShopFav, shopFavCount,
  getMessages, addMessage, msgCount
};
