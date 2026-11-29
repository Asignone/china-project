// services/order.service.js — 订单
//
// 下单只传「选择」（商品 + 数量 + 地址 + 券），金额与状态由服务端计价、裁定。
// 前端不再本地计算金额、不再本地拆单、不再写 status:'paid'（F-05/F-06）。

const repos = require('../repositories/index.js');
const fmt = require('../core/format');
const feedback = require('../core/feedback');

const STATUS = repos.ORDER_STATUS;

function decorate(order, reviewedNos) {
  return Object.assign({}, order, {
    createdAtText: order.createdAt ? fmt.dateTime(order.createdAt) : '',
    amountText: '¥' + fmt.money(order.amount),
    reviewed: (reviewedNos || []).indexOf(order.orderNo) >= 0
  });
}

async function list(query) {
  const q = query || {};
  try {
    const [orders, reviewed] = await Promise.all([
      repos.order.list({ as: q.as || 'buyer', status: q.status, page: q.page, pageSize: q.pageSize }),
      repos.review.reviewedOrderNos().catch(() => [])
    ]);
    return (orders || []).map((o) => decorate(o, reviewed));
  } catch (e) {
    feedback.error(e, '订单加载失败');
    return [];
  }
}

async function get(orderNo) {
  try { return await repos.order.get(orderNo); } catch (e) { return null; }
}

async function counts() {
  // 默认买家视图统计；匠人视图由页面自行按 as=seller 拉取
  const list = await (async () => {
    try { return await repos.order.list({ as: 'buyer', page: 1, pageSize: 50 }); } catch (e) { return []; }
  })();
  return {
    paid: list.filter((o) => o.status === 'paid').length,
    shipped: list.filter((o) => o.status === 'shipped').length,
    afterSale: list.filter((o) => o.status === 'refunding').length,
    total: list.length
  };
}

/** 生成幂等键：1–64 位 [A-Za-z0-9_-]。用随机串，避免本地时间戳重复（重试同单要同键）。 */
function clientRequestId() {
  const base = 'zc' + Date.now().toString(36);
  let rnd = '';
  for (let i = 0; i < 12; i++) rnd += '0123456789abcdefghijklmnopqrstuvwxyz'[Math.floor(Math.random() * 36)];
  return (base + rnd).slice(0, 64);
}

/**
 * 创建订单（结算页调用）。
 * @param {object} p { items:[{id,count,productId}], addressId, note, coupon }
 * @returns {Promise<object|null>} 归一化后的订单
 */
async function create(p) {
  const items = p.items || [];
  if (!items.length) return null;
  const addressId = p.addressId;
  if (!addressId) return null;

  const draft = {
    clientRequestId: p.clientRequestId || clientRequestId(),
    items: items.map((i) => ({
      productId: i.productId || i.id,
      count: Math.max(1, Number(i.count) || 1)
    })),
    addressId: addressId,
    couponId: (p.coupon && p.coupon.id) || undefined,
    note: p.note || ''
  };

  try {
    return await repos.order.create(draft);
  } catch (e) {
    feedback.error(e, '下单失败');
    return null;
  }
}

// 状态流转：只接受库值，且只做买家可做的两条边（取消 unpaid、确认收货 shipped）。
async function updateStatus(orderNo, to) {
  try {
    return await repos.order.updateStatus(orderNo, to);
  } catch (e) {
    feedback.error(e, '订单状态更新失败');
    return null;
  }
}

// 买家可操作的合法流转（服务端也会校验，这里做 UI 层兜底，避免发出必然 409 的请求）
const BUYER_FLOW = { unpaid: 'cancelled', shipped: 'completed' };

async function advance(orderNo) {
  const order = await get(orderNo);
  if (!order) return null;
  const next = BUYER_FLOW[order.status];
  if (!next) return order;
  return updateStatus(orderNo, next);
}

// 售后单提交后回写订单（注：后端状态由售后状态流转驱动，这里不再本地 patch 订单状态）
async function attachAftersale(orderNo, aftersaleNo) {
  // F-01：订单状态由服务端售后流转决定；前端不再本地把订单写成 afterSale。
  // 保留该函数签名以兼容调用方，但不再发状态 patch。
  return null;
}

module.exports = {
  STATUS, list, get, counts, create, updateStatus, advance, attachAftersale, decorate, clientRequestId
};
