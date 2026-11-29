// repositories/favorite.repository.js — 收藏（作品 / 店铺）
// 对应数据模型 user_favorite(user_id, target_type, target_id)。
// 本地实现沿用 zhichi_favs（作品）、zhichi_shop_favs（店铺）两份历史存储。

const mock = require('../core/mock');
const http = require('../core/http');
const works = require('../utils/favorites');
const shopFavs = require('../utils/shopStore');

const local = {
  works() {
    return mock.resolve(works.getFavs());
  },
  hasWork(id) {
    return mock.resolve(works.has(id));
  },
  addWork(id) {
    return mock.write(works.add(id));
  },
  removeWork(id) {
    return mock.write(works.remove(id));
  },
  shops() {
    return mock.resolve(shopFavs.getShopFavs());
  },
  hasShop(sid) {
    return mock.resolve(shopFavs.hasShopFav(sid));
  },
  addShop(shop) {
    return mock.write(shopFavs.addShopFav(shop));
  },
  removeShop(sid) {
    return mock.write(shopFavs.removeShopFav(sid));
  }
};

const remote = {
  works() {
    return http.get('/favorites', { target_type: 'product' })
      .then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  hasWork(id) {
    return http.get('/favorites/product/' + id).then((res) => !!(res && res.favorited));
  },
  addWork(id) { return http.post('/favorites', { target_type: 'product', target_id: id }); },
  removeWork(id) { return http.del('/favorites/product/' + id); },
  shops() {
    return http.get('/favorites', { target_type: 'shop' })
      .then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  hasShop(sid) {
    return http.get('/favorites/shop/' + sid).then((res) => !!(res && res.favorited));
  },
  addShop(shop) { return http.post('/favorites', { target_type: 'shop', target_id: shop.sid }); },
  removeShop(sid) { return http.del('/favorites/shop/' + sid); }
};

module.exports = { local, remote };
