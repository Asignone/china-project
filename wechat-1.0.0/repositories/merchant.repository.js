// repositories/merchant.repository.js — 商家自有数据（店铺 / 作品）
//
// local  ：以"覆盖层"形式存在 zhichi_shop_custom / zhichi_work_custom，与种子数据合并展示（演示态）
// remote ：真实接口。P1 起路径固定为：
//            GET   /merchant/shops                我的店铺列表（0..N）
//            GET   /merchant/shop?shopId=          指定店铺
//            GET   /merchant/shops/{sid}/profile   管理端读装修（含测试店）
//            PATCH /shops/{sid}                    基础资料
//            PATCH /shops/{sid}/profile            装修（媒体 key）
//            POST  /media/upload                   先上传拿 key，再提交业务接口
//
// 路由迁移（P1，必须先于 P2 完成）：
//   装修从 PATCH /shops/{sid} → PATCH /shops/{sid}/profile
//   作品装修从 PATCH /products/{id} → PATCH /products/{id}/profile
// 旧路径在 P2 会被"商品基础资料"占用，若不同步迁移，后端启动即 Ambiguous mapping。

const storage = require('../core/storage');
const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/merchant');
const { shops } = require('../data/shops');

// 本地种子店铺只有 sid，没有后端主键；补一个稳定 id（数组下标+1）供页面统一按 id 处理
function withLocalId(shop, index) {
  return Object.assign({}, shop, { id: shop.id || index + 1 });
}

const local = {
  shopList() {
    // 本地演示态没有登录身份，固定展示第一家（仅 local 数据源；remote 一律用真实列表）
    const demo = shops[0];
    return mock.resolve(demo ? [withLocalId(legacy.mergeShop(demo), 0)] : []);
  },
  shop(shopId) {
    const demo = shops[0];
    if (!demo) return mock.resolve(null);
    const item = withLocalId(legacy.mergeShop(demo), 0);
    if (shopId && String(item.id) !== String(shopId) && item.sid !== String(shopId)) {
      return mock.resolve(null);
    }
    return mock.resolve(item);
  },
  profile(sid) {
    const demo = shops.find((s) => s.sid === sid) || shops[0];
    if (!demo) return mock.resolve(null);
    const merged = withLocalId(legacy.mergeShop(demo), shops.indexOf(demo));
    return mock.resolve({
      sid: merged.sid,
      shopId: merged.id,
      shopName: merged.shopName,
      intro: merged.intro,
      city: merged.city,
      foundedYear: merged.since,
      avatar: { key: merged.avatarUrl || '', url: merged.avatarUrl || '' },
      cover: { key: merged.coverUrl || '', url: merged.coverUrl || '' },
      video: merged.video || { key: '', url: '', posterKey: '', posterUrl: '', durationSeconds: 0, duration: '' },
      introImgs: (merged.introImgs || []).map((u) => ({ key: u, url: u }))
    });
  },
  saveBasic(sid, patch) {
    return mock.write(legacy.saveShopCustom(sid, patch));
  },
  saveProfile(sid, patch) {
    return mock.write(legacy.saveShopCustom(sid, patch));
  },
  uploadMedia(filePath) {
    // 本地态没有后端，直接把临时路径当"key"用（仅演示，remote 必走真实上传）
    return mock.write({ objectKey: filePath, url: filePath });
  },
  shopCustom(sid) {
    return mock.resolve(legacy.getShopCustom(sid));
  },
  saveShopCustom(sid, patch) {
    return mock.write(legacy.saveShopCustom(sid, patch));
  },
  workCustom(wid) {
    return mock.resolve(legacy.getWorkCustom(wid));
  },
  saveWorkCustom(wid, patch) {
    return mock.write(legacy.saveWorkCustom(wid, patch));
  },
  mergedShop(shop) {
    return mock.resolve(legacy.mergeShop(shop));
  },
  mergedWork(work) {
    return mock.resolve(legacy.mergeWork(work));
  }
};

const remote = {
  shopList() {
    return http.get('/merchant/shops').then((res) => (Array.isArray(res) ? res : []));
  },
  shop(shopId) {
    return http.get('/merchant/shop', shopId ? { shopId } : null);
  },
  profile(sid) {
    return http.get('/merchant/shops/' + sid + '/profile');
  },
  saveBasic(sid, patch) {
    return http.patch('/shops/' + sid, patch);
  },
  saveProfile(sid, patch) {
    return http.patch('/shops/' + sid + '/profile', patch);
  },
  uploadMedia(filePath, formData) {
    return http.upload('/media/upload', filePath, { formData });
  },
  shopCustom(sid) {
    return http.get('/merchant/shops/' + sid + '/profile');
  },
  saveShopCustom(sid, patch) {
    return http.patch('/shops/' + sid + '/profile', patch);
  },
  workCustom(wid) {
    return http.get('/products/' + wid + '/profile');
  },
  saveWorkCustom(wid, patch) {
    return http.patch('/products/' + wid + '/profile', patch);
  },
  mergedShop(shop) {
    return Promise.resolve(shop);
  },
  mergedWork(work) {
    return Promise.resolve(work);
  }
};

module.exports = { local, remote, storage };
