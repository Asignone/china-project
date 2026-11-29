const storage = require('../core/storage');
// utils/store.js — 全局购物车与订单的纯读写封装（不依赖页面实例）

function getCart() {
  return storage.get('zhichi_cart') || [];
}
function setCart(cart) {
  storage.set('zhichi_cart', cart);
  // 触达 app.globalData 保持一致
  const app = getApp();
  if (app) app.globalData.cart = cart;
  return cart;
}

// 追加一件（同商品叠加数量）
function addItem(product, qty = 1) {
  const cart = getCart();
  const idx = cart.findIndex((i) => i.id === product.id);
  if (idx >= 0) {
    cart[idx].count += qty;
  } else {
    cart.push({
      id: product.id,
      title: product.title,
      price: product.price,
      cover: product.cover,
      hue: product.hue,
      level: product.level,
      artisan: product.artisan.name,
      count: qty,
      checked: true
    });
  }
  return setCart(cart);
}

// 改数量 / 删 / 勾选
function updateItem(id, patch) {
  const cart = getCart();
  const idx = cart.findIndex((i) => i.id === id);
  if (idx < 0) return cart;
  Object.assign(cart[idx], patch);
  if (cart[idx].count <= 0) cart.splice(idx, 1);
  return setCart(cart);
}
function removeItem(id) {
  return setCart(getCart().filter((i) => i.id !== id));
}
function clearCart() {
  return setCart([]);
}

// 结算统计：选中件数/总价
function checkoutSummary() {
  const cart = getCart();
  let checkedCount = 0, total = 0;
  cart.forEach((i) => {
    if (i.checked) {
      checkedCount += i.count;
      total += i.count * i.price;
    }
  });
  return { checkedCount, total };
}

module.exports = {
  getCart, setCart, addItem, updateItem, removeItem, clearCart, checkoutSummary
};
