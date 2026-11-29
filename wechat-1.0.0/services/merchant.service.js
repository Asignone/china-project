// services/merchant.service.js — 商家自有数据（店铺 / 作品）
//
// 职责边界：
//   repository：接口/本地存储
//   service   ：当前店铺选择、上传、错误提示、数据整形（页面不直接碰 repository）
//   page      ：渲染与交互
//
// 两条硬规则（P1）：
//   1. 媒体必须"先上传拿 key，再提交业务接口"；临时路径（wxfile:// / http://tmp/）绝不入库；
//   2. 保存失败必须显式提示并保留表单，**不得**用本地覆盖层假装成功。

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');
const legacy = require('../utils/merchant');
const currentShop = require('../utils/currentShop');

/** 我的店铺列表（0..N）。失败返回空数组并提示，不伪造一家店。 */
async function myShops() {
  try {
    const list = await repos.merchant.shopList();
    return Array.isArray(list) ? list : [];
  } catch (e) {
    feedback.error(e, '店铺列表加载失败');
    return [];
  }
}

/**
 * 当前操作店铺。
 * @returns {Promise<{shop: object|null, needPick: boolean, shops: Array}>}
 *   needPick=true 表示"有多家店且用户还没选"，页面必须让用户选，不能自己挑一家。
 */
async function resolveCurrent() {
  const shops = await myShops();
  const r = currentShop.resolve(shops);
  return { shop: r.shop, needPick: r.needPick, shops };
}

function selectShop(shop) {
  return currentShop.set(shop);
}

/** 管理端读店铺装修（含测试店，需成员身份）。 */
async function profile(sid) {
  if (!sid) return null;
  try {
    return await repos.merchant.profile(sid);
  } catch (e) {
    feedback.error(e, '店铺资料加载失败');
    return null;
  }
}

/** 基础资料（名称/简介/城市/创立年份）。返回服务端合并后的结果，失败返回 null。 */
async function saveBasic(sid, patch) {
  try {
    return await repos.merchant.saveBasic(sid, patch);
  } catch (e) {
    feedback.error(e, '店铺资料保存失败');
    return null;
  }
}

/** 装修（头像/封面/视频/介绍图）。只传变化的槽位，未变的槽位（尤其历史外链）不要回传。 */
async function saveProfile(sid, patch) {
  try {
    return await repos.merchant.saveProfile(sid, patch);
  } catch (e) {
    feedback.error(e, '店铺形象保存失败');
    return null;
  }
}

/**
 * 上传媒体，返回 {objectKey,url,...}；失败返回 null（页面必须中止后续保存）。
 * @param {string} filePath wx.chooseMedia 的 tempFilePath
 * @param {object} options { scope: 'shop'|'avatar'|'product'|'review', shopId }
 */
async function uploadMedia(filePath, options) {
  const opts = options || {};
  const formData = { scope: opts.scope || 'shop' };
  if (opts.shopId != null) formData.shopId = String(opts.shopId);
  try {
    const res = await repos.merchant.uploadMedia(filePath, formData);
    if (!res || !res.objectKey) {
      feedback.error(null, '上传返回缺少 objectKey');
      return null;
    }
    return res;
  } catch (e) {
    feedback.error(e, '素材上传失败');
    return null;
  }
}

async function mergedShop(shop) {
  if (!shop) return shop;
  try { return await repos.merchant.mergedShop(shop); } catch (e) { return shop; }
}

async function mergedWork(work) {
  if (!work) return work;
  try { return await repos.merchant.mergedWork(work); } catch (e) { return work; }
}

async function saveShopCustom(sid, patch) {
  try {
    return await repos.merchant.saveShopCustom(sid, patch);
  } catch (e) {
    feedback.error(e, '店铺资料保存失败');
    return null;
  }
}

async function saveWorkCustom(wid, patch) {
  try {
    return await repos.merchant.saveWorkCustom(wid, patch);
  } catch (e) {
    feedback.error(e, '作品资料保存失败');
    return null;
  }
}

function getShopCustom(sid) { return legacy.getShopCustom(sid); }
function getWorkCustom(wid) { return legacy.getWorkCustom(wid); }

module.exports = {
  myShops, resolveCurrent, selectShop,
  profile, saveBasic, saveProfile, uploadMedia,
  mergedShop, mergedWork, saveShopCustom, saveWorkCustom, getShopCustom, getWorkCustom
};
