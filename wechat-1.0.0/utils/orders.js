const storage = require('../core/storage');
// utils/orders.js — 订单模拟：一口价闪购下单 -> 支付 -> 待发货 -> 待收货 -> 已完成 / 售后
const STATUS = {
  unpaid: '待付款',
  paid: '待发货',
  shipped: '待收货',
  done: '已完成',
  afterSale: '售后中'
};

function getOrders() {
  return storage.get('zhichi_orders') || [];
}
function saveOrders(list) {
  storage.set('zhichi_orders', list);
  return list;
}

// 由购物车结算生成订单
function createOrder(items, address, note, remark) {
  const now = new Date();
  const pad = (n) => (n < 10 ? '0' + n : '' + n);
  const orderNo =
    'ZC' + now.getFullYear() + pad(now.getMonth() + 1) + pad(now.getDate()) +
    pad(now.getHours()) + pad(now.getMinutes()) + pad(now.getSeconds()) +
    Math.floor(Math.random() * 900 + 100);

  let amount = 0;
  const products = items.map((it) => {
    amount += it.price * it.count;
    return { ...it };
  });

  const order = {
    orderNo,
    status: 'paid', // 模拟：下单即完成支付，进入"待发货"
    statusText: STATUS.paid,
    amount,
    count: items.reduce((s, i) => s + i.count, 0),
    products,
    address: address || '',
    note: note || '',
    remark: remark || '',
    createdAt: now.toISOString()
  };
  const list = getOrders();
  list.unshift(order);
  saveOrders(list);
  return order;
}

function updateStatus(orderNo, status) {
  const list = getOrders();
  const o = list.find((x) => x.orderNo === orderNo);
  if (o) {
    o.status = status;
    o.statusText = STATUS[status];
    saveOrders(list);
  }
  return o;
}

// 状态流转推进（用于"模拟物流"演示）
function nextStatus(orderNo) {
  const o = getOrders().find((x) => x.orderNo === orderNo);
  if (!o) return;
  const flow = { unpaid: 'paid', paid: 'shipped', shipped: 'done' };
  const next = flow[o.status];
  if (next) updateStatus(orderNo, next);
}

module.exports = { STATUS, getOrders, saveOrders, createOrder, updateStatus, nextStatus };
