// services/cart.service.js — 购物车
//
// 页面只关心三件事：列表、勾选合计、增删改。
// 所有写操作完成后统一回写 App 全局购物车（app.setCart），
// 由 App 通知各页面 onCartChanged，页面不必自己同步角标。
//
// ── 失败语义（B 线统一约定）────────────────────────────────────
//   读：失败返回空列表（页面显示空态，错误已 toast）
//   写：失败 **继续抛出**，同时 toast 一次失败原因。
//       页面必须 try/catch，只在成功分支提示"已加入购物车/已移除"。
//       早先的实现失败时 return get()，页面拿到的看起来像成功，
//       于是"加入失败"也会弹"已加入购物车"——这条路径已封死。

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');

function syncApp(cart) {
  try {
    const app = getApp();
    if (app && app.setCart) app.setCart(cart);
  } catch (e) { /* App 未就绪（冷启动 / 单页调试）时忽略 */ }
}

async function get() {
  try { return await repos.cart.get(); } catch (e) {
    feedback.error(e, '购物车加载失败');
    return [];
  }
}

// 合计：勾选件数 / 勾选金额 / 是否全选
function summary(items) {
  const list = items || [];
  let checkedCount = 0;
  let total = 0;
  list.forEach((i) => {
    if (i.checked) {
      checkedCount += i.count;
      total += i.count * i.price;
    }
  });
  return {
    items: list,
    checkedCount,
    total: Math.round(total * 100) / 100,
    allChecked: list.length > 0 && list.every((i) => i.checked)
  };
}

/** 写操作失败：提示一次后继续抛，由页面决定不弹成功提示 */
function fail(e, message) {
  feedback.error(e, message);
  throw e;
}

async function add(product, qty) {
  let list;
  try {
    list = await repos.cart.add(product, qty || 1);
  } catch (e) {
    return fail(e, '加入购物车失败');
  }
  syncApp(list);
  return list;
}

async function patch(id, changes) {
  let list;
  try {
    list = await repos.cart.patch(id, changes);
  } catch (e) {
    return fail(e, '购物车更新失败');
  }
  syncApp(list);
  return list;
}

async function toggle(id) {
  const items = await get();
  const hit = items.find((i) => String(i.id) === String(id));
  if (!hit) return items;
  return patch(id, { checked: !hit.checked });
}

async function toggleAll(checked) {
  const items = await get();
  let list;
  try {
    list = await repos.cart.save(items.map((i) => Object.assign({}, i, { checked: !!checked })));
  } catch (e) {
    return fail(e, '购物车更新失败');
  }
  syncApp(list);
  return list;
}

async function changeCount(id, delta) {
  const items = await get();
  const hit = items.find((i) => String(i.id) === String(id));
  if (!hit) return items;
  const next = Number(hit.count) + Number(delta);
  if (next < 1) return remove(id);
  return patch(id, { count: next });
}

async function remove(id) {
  let list;
  try {
    list = await repos.cart.remove(id);
  } catch (e) {
    return fail(e, '购物车更新失败');
  }
  syncApp(list);
  return list;
}

async function clear() {
  try {
    await repos.cart.clear();
  } catch (e) {
    return fail(e, '购物车清空失败');
  }
  syncApp([]);
  return [];
}

// 只保留未勾选的（下单成功后移除已结算商品）
async function keepUnchecked() {
  const items = await get();
  const rest = items.filter((i) => !i.checked);
  let list;
  try {
    list = await repos.cart.save(rest);
  } catch (e) {
    return fail(e, '购物车更新失败');
  }
  syncApp(list);
  return list;
}

async function count() {
  const items = await get();
  return items.reduce((s, i) => s + i.count, 0);
}

module.exports = {
  get, summary, add, patch, toggle, toggleAll, changeCount, remove, clear, keepUnchecked, count, syncApp
};
