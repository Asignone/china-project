// repositories/order.repository.js — 订单数据访问
//
// 字段口径对齐后端《W6 契约冻结》：
//   订单状态只用 7 个库值 unpaid/paid/shipped/completed/cancelled/refunding/closed（F-01）。
//   前端只在 STATUS 映射层做「库值 → 文案」，页面用库值判断，不再出现 done/afterSale。
// 下单只传「选择」（client_request_id + items + address_id + coupon_id + buyer_note），
//   金额由服务端计价，前端不传金额/状态（F-05/F-06）。

const storage = require('../core/storage');
const mock = require('../core/mock');
const http = require('../core/http');

const KEY = 'zhichi_orders';

// F-01：库值 → 前端文案（唯一映射点）
const STATUS = {
  unpaid: '待付款',
  paid: '待发货',
  shipped: '待收货',
  completed: '已完成',
  cancelled: '已取消',
  refunding: '退款中',
  closed: '已关闭'
};

// 读取层兼容：旧本地数据里的 done/afterSale → 库值（只读兼容，写入一律用库值）
const LEGACY_STATUS = { done: 'completed', afterSale: 'refunding' };

function normalizeStatus(s) {
  if (STATUS[s]) return s;
  if (LEGACY_STATUS[s]) return LEGACY_STATUS[s];
  return s;
}

function pad(n) { return n < 10 ? '0' + n : '' + n; }

function makeOrderNo() {
  const d = new Date();
  return 'ZC' + d.getFullYear() + pad(d.getMonth() + 1) + pad(d.getDate())
    + pad(d.getHours()) + pad(d.getMinutes()) + pad(d.getSeconds())
    + Math.floor(Math.random() * 900 + 100);
}

function all() {
  return storage.get(KEY, []);
}

function save(list) {
  storage.set(KEY, list);
  return list;
}

const local = {
  statusMap: STATUS,

  list(query) {
    const q = query || {};
    let list = all().map((o) => Object.assign({}, o, { status: normalizeStatus(o.status) }));
    if (q.status && q.status !== 'all') list = list.filter((o) => o.status === q.status);
    return mock.resolve(list);
  },

  get(orderNo) {
    const o = all().find((x) => x.orderNo === orderNo) || null;
    return mock.resolve(o ? Object.assign({}, o, { status: normalizeStatus(o.status) }) : null);
  },

  create(draft) {
    const now = new Date();
    const order = Object.assign({}, draft, {
      orderNo: makeOrderNo(),
      status: 'unpaid',
      statusText: STATUS.unpaid,
      createdAt: now.toISOString(),
      paidAt: '',
      completedAt: '',
      cancelledAt: ''
    });
    const list = all();
    list.unshift(order);
    save(list);
    return mock.write(order);
  },

  updateStatus(orderNo, to) {
    const list = all();
    const o = list.find((x) => x.orderNo === orderNo);
    if (!o) return mock.write(null);
    o.status = to;
    o.statusText = STATUS[to] || o.statusText;
    if (to === 'completed') o.completedAt = new Date().toISOString();
    save(list);
    return mock.write(o);
  },

  patch(orderNo, changes) {
    const list = all();
    const idx = list.findIndex((x) => x.orderNo === orderNo);
    if (idx < 0) return mock.write(null);
    list[idx] = Object.assign({}, list[idx], changes || {});
    save(list);
    return mock.write(list[idx]);
  }
};

// 后端 OrderVO / OrderListVO → 页面统一模型：
//   orderNo / status / amount(=payableAmount) / goodsAmount / discountAmount / shippingFee
//   products(=items) / shops / statusText / createdAt / paidAt / payExpireAt
function normalizeOrder(o) {
  if (!o) return null;
  const items = (o.items || []).map((i) => ({
    id: i.productId, productId: i.productId, title: i.title, cover: i.cover,
    price: Number(i.unitPrice || 0), count: Number(i.quantity || 1),
    shopName: i.shopName || ''
  }));
  return Object.assign({}, o, {
    amount: Number(o.payableAmount || 0),
    goodsAmount: Number(o.goodsAmount || 0),
    discountAmount: Number(o.couponDiscountAmount || 0),
    shippingFee: Number(o.shippingFee || 0),
    products: items,
    statusText: STATUS[o.status] || o.status
  });
}

const remote = {
  statusMap: STATUS,

  list(query) {
    const q = query || {};
    return http.get('/orders', {
      as: q.as || 'buyer',
      status: q.status && q.status !== 'all' ? q.status : undefined,
      page: q.page || 1,
      page_size: q.pageSize || 50
    }).then((res) => {
      const list = (Array.isArray(res) ? res : (res && res.list) || []);
      return list.map(normalizeOrder);
    });
  },
  get(orderNo) {
    return http.get('/orders/' + orderNo).then(normalizeOrder);
  },
  create(draft) {
    // 只传「选择」，金额/状态由服务端计价与裁定
    return http.post('/orders', {
      client_request_id: draft.clientRequestId,
      items: (draft.items || []).map((i) => ({ product_id: i.productId, quantity: i.count })),
      address_id: draft.addressId,
      coupon_id: draft.couponId || undefined,
      buyer_note: draft.note || ''
    }).then(normalizeOrder);
  },
  updateStatus(orderNo, to) {
    return http.post('/orders/' + orderNo + '/status', { to }).then(normalizeOrder);
  },
  patch(orderNo, changes) {
    return http.patch('/orders/' + orderNo, changes).then(normalizeOrder);
  }
};

module.exports = { local, remote, STATUS, makeOrderNo };
