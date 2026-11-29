// utils/currentShop.js — 当前操作店铺（P1 / U-10 一人多店）
//
// 为什么需要单独一层：
//   一人多店后，"我在操作哪家店"必须是一个**用户的选择**，不能由后端或前端代码"取第一家"决定。
//   取第一家的后果是：同一账号两次进入可能落到不同店铺，改错店的资料还很难复现。
//
// 存储：
//   走 core/storage 的 private 作用域（`zhichi:u{uid}:current_shop`），
//   换账号读不到别人的选择，登出时随 private 作用域一起清空。
//
// 选择规则（不可放宽）：
//   · 0 家 → null（未开店是合法状态）
//   · 1 家 → 直接用它（不存在"多选一"，不算默认第一家）
//   · ≥2 家 → 只认用户显式选择过的店；没有选择就返回 null，由页面弹出选择器
//   · 已选店铺被移除/不可用 → 视为未选择（绝不自动滑到另一家）

const storage = require('../core/storage');

const KEY = 'current_shop';

function get() {
  const v = storage.get(KEY);
  if (!v || !v.id) return null;
  return { id: Number(v.id), sid: v.sid || '' };
}

function set(shop) {
  if (!shop || !shop.id) {
    storage.remove(KEY);
    return null;
  }
  const value = { id: Number(shop.id), sid: shop.sid || '' };
  storage.set(KEY, value);
  return value;
}

function clear() {
  storage.remove(KEY);
}

/**
 * 按真实店铺列表校正当前选择。
 * @param {Array} shops 来自 GET /merchant/shops
 * @returns {{shop: object|null, needPick: boolean}}
 */
function resolve(shops) {
  const list = Array.isArray(shops) ? shops.filter((s) => s && s.id) : [];
  if (list.length === 0) {
    clear();
    return { shop: null, needPick: false };
  }
  const saved = get();
  if (saved) {
    const hit = list.find((s) => Number(s.id) === saved.id);
    if (hit) return { shop: hit, needPick: false };
    // 选过的店不在了：不滑到别人家，要求重新选
    clear();
  }
  if (list.length === 1) {
    set(list[0]);
    return { shop: list[0], needPick: false };
  }
  return { shop: null, needPick: true };
}

module.exports = { get, set, clear, resolve };
