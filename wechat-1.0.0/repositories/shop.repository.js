// repositories/shop.repository.js — 店铺（匠人）数据访问
// 店铺由作品库聚合而来（原型），正式环境由 /shops 返回已聚合好的店铺实体。

const storage = require('../core/storage');
const mock = require('../core/mock');
const http = require('../core/http');
const catalog = require('./catalog.repository');

const SHOP_CUSTOM_KEY = 'zhichi_shop_custom';

const { shops, worksOfShop, getShop, getShopByArtisan } = require('../data/shops');

function withCustom(shop) {
  if (!shop) return shop;
  const custom = storage.get(SHOP_CUSTOM_KEY, {})[shop.sid];
  if (!custom) return shop;
  const merged = Object.assign({}, shop, custom);
  if (custom.video) merged.video = Object.assign({}, shop.video || {}, custom.video);
  return merged;
}

const local = {
  list() {
    return mock.resolve(shops.map(withCustom));
  },

  get(sid) {
    return mock.resolve(withCustom(getShop(sid) || null));
  },

  // 按匠人姓名反查店铺（作品 → 店铺的桥接）
  byArtisan(name) {
    return mock.resolve(withCustom(getShopByArtisan(name) || null));
  },

  works(sid) {
    const shop = getShop(sid);
    if (!shop) return mock.resolve([]);
    return catalog.local.list({ shopId: sid, artisanName: shop.artisan });
  },

  // 店铺留言板（原型用店铺本地留言，正式环境为会话消息）
  messages(sid) {
    const all = storage.get('zhichi_shop_msgs', {});
    return mock.resolve(all[sid] || null);
  },

  addMessage(sid, message) {
    const all = storage.get('zhichi_shop_msgs', {});
    const list = all[sid] || [];
    list.unshift(message);
    all[sid] = list;
    storage.set('zhichi_shop_msgs', all);
    return mock.write(list);
  }
};

const remote = {
  list() {
    return http.get('/shops').then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  get(sid) {
    return http.get('/shops/' + sid);
  },
  byArtisan(name) {
    return http.get('/shops', { artisan: name }).then((res) => {
      const list = Array.isArray(res) ? res : (res && res.list) || [];
      return list[0] || null;
    });
  },
  works(sid) {
    return http.get('/shops/' + sid + '/products')
      .then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  messages(sid) {
    return http.get('/shops/' + sid + '/messages').then((res) => res || null);
  },
  addMessage(sid, message) {
    return http.post('/shops/' + sid + '/messages', message);
  }
};

module.exports = { local, remote, worksOfShop };
