// repositories/cart.repository.js — 购物车数据访问
//
// 购物车是一份"用户私有"的暂存数据：
//   local  ：沿用原型的 zhichi_cart 本地存储（utils/store）
//   remote ：/cart（服务端以登录用户维度存储，价格以下单时为准）
// 购物车里的 price / title 只是展示快照，不作为成交凭据。

const storage = require('../core/storage');
const mock = require('../core/mock');
const http = require('../core/http');
const store = require('../utils/store');

const KEY = 'zhichi_cart';

// 列表项标准形状（与远程返回保持一致，页面直接用）
// 注意：artisan 兼容两种入参——作品对象 { name } 或已拍平的匠人姓名
function artisanNameOf(artisan) {
  if (!artisan) return '';
  return typeof artisan === 'object' ? (artisan.name || '') : artisan;
}

function normalize(item) {
  return {
    id: item.id,
    // 远程实现里 id 是「购物车行 id」，只用于改数量/删除；
    // 跳详情页、相似推荐必须用 productId，否则会拿行 id 当作品 id。
    // 本地实现的行 id 就是作品 id，故兜底为 id。
    productId: item.productId || item.product_id || item.id,
    shopId: item.shopId || '',
    title: item.title || '',
    price: Number(item.price || 0),
    cover: item.cover || '',
    hue: item.hue || [],
    level: item.level || 'cert',
    artisan: artisanNameOf(item.artisan),
    count: Number(item.count || 1),
    checked: item.checked !== false,
    available: item.available !== false
  };
}

const local = {
  get() {
    return mock.resolve(storage.get(KEY, []).map(normalize));
  },

  save(items) {
    const list = (items || []).map(normalize);
    storage.set(KEY, list);
    return mock.write(list);
  },

  // 追加一件：同商品叠加数量
  add(product, qty) {
    const list = storage.get(KEY, []).map(normalize);
    const n = Math.max(1, Number(qty) || 1);
    const idx = list.findIndex((i) => String(i.id) === String(product.id));
    if (idx >= 0) {
      list[idx].count += n;
      list[idx].checked = true;
    } else {
      list.push(normalize(Object.assign({}, product, { count: n, checked: true })));
    }
    storage.set(KEY, list);
    return mock.write(list);
  },

  patch(id, changes) {
    const list = storage.get(KEY, []).map(normalize);
    const idx = list.findIndex((i) => String(i.id) === String(id));
    if (idx < 0) return mock.write(list);
    Object.assign(list[idx], changes || {});
    if (list[idx].count <= 0) list.splice(idx, 1);
    storage.set(KEY, list);
    return mock.write(list);
  },

  remove(id) {
    const list = storage.get(KEY, []).filter((i) => String(i.id) !== String(id));
    storage.set(KEY, list);
    return mock.write(list);
  },

  clear() {
    storage.set(KEY, []);
    return mock.write([]);
  }
};

// 购物车接口只认这四个字段：行 id / 作品 id / 数量 / 勾选。
// 展示快照（title/price/cover…）一律不发：价格与标题由服务端按 MySQL 现值决定，
// 传上去也会被后端 DTO 拒绝（400/40001）。
function toRemote(item) {
  const row = {
    id: item.id,
    product_id: item.productId || item.product_id || item.id,
    quantity: Math.max(1, Number(item.count) || 1),
    selected: item.checked !== false
  };
  return row;
}

const remote = {
  get() {
    return http.get('/cart').then((res) => ((res && res.items) || []).map(normalize));
  },
  save(items) {
    return http.put('/cart', { items: (items || []).map(toRemote) })
      .then((res) => ((res && res.items) || []).map(normalize));
  },
  add(product, qty) {
    return http.post('/cart/items', { product_id: product.id, quantity: Math.max(1, Number(qty) || 1) })
      .then((res) => ((res && res.items) || []).map(normalize));
  },
  patch(id, changes) {
    const patch = {};
    if (changes && changes.count !== undefined) patch.quantity = Number(changes.count);
    if (changes && changes.checked !== undefined) patch.selected = !!changes.checked;
    return http.patch('/cart/items/' + id, patch)
      .then((res) => ((res && res.items) || []).map(normalize));
  },
  remove(id) {
    return http.del('/cart/items/' + id).then((res) => ((res && res.items) || []).map(normalize));
  },
  clear() {
    return http.del('/cart').then(() => []);
  }
};

module.exports = { local, remote, normalize, legacy: store };