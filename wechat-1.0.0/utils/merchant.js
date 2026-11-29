const storage = require('../core/storage');
// utils/merchant.js — 商家自定义资料层
// 商家可自主修改：店铺头像 / 店铺封面 / 15 秒短视频 / 介绍图片 / 店铺资料
// 作品可自主修改：10 秒短视频 / 介绍图片 / 各类介绍文字
// 说明：自定义内容以覆盖层形式与本地的 shops/works 数据合并
const KEY_SHOP = 'zhichi_shop_custom';
const KEY_WORK = 'zhichi_work_custom';

/* ---------------- 店铺自定义 ---------------- */
function getShopCustoms() {
  return storage.get(KEY_SHOP) || {};
}
function getShopCustom(sid) {
  return getShopCustoms()[sid] || {};
}
function saveShopCustom(sid, patch) {
  const all = getShopCustoms();
  all[sid] = Object.assign({}, all[sid], patch, { updatedAt: Date.now() });
  storage.set(KEY_SHOP, all);
  return all[sid];
}
// 把自定义资料合并进店铺对象（供店铺页 / 我的-店铺卡展示）
function mergeShop(shop) {
  if (!shop) return shop;
  const c = getShopCustom(shop.sid);
  const merged = Object.assign({}, shop, c);
  if (c.video) merged.video = Object.assign({}, shop.video, c.video);
  return merged;
}

/* ---------------- 作品自定义 ---------------- */
function getWorkCustoms() {
  return storage.get(KEY_WORK) || {};
}
function getWorkCustom(wid) {
  return getWorkCustoms()[wid] || {};
}
function saveWorkCustom(wid, patch) {
  const all = getWorkCustoms();
  all[wid] = Object.assign({}, all[wid], patch, { updatedAt: Date.now() });
  storage.set(KEY_WORK, all);
  return all[wid];
}
function mergeWork(work) {
  if (!work) return work;
  return Object.assign({}, work, getWorkCustom(work.id));
}

module.exports = {
  getShopCustom, saveShopCustom, mergeShop,
  getWorkCustom, saveWorkCustom, mergeWork
};
