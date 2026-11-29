const storage = require('../core/storage');
// utils/aftersale.js — 退换货 / 售后申请单（本地持久化）
const KEY = 'zhichi_aftersale';

// 售后单号：AS + 时间戳后 10 位 + 2 位随机，保证唯一且可读
function makeNo() {
  return 'AS' + String(Date.now()).slice(-10) + Math.floor(Math.random() * 90 + 10);
}

const TYPE = { refundOnly: '仅退款', returnRefund: '退货退款', exchange: '换货' };

const REASONS = {
  refundOnly: ['不想要了', '商家未按时发货', '少件 / 漏发', '其他'],
  returnRefund: ['质量问题（开裂 / 变形）', '与描述不符', '运输破损', '七天无理由退货', '其他'],
  exchange: ['颜色 / 器型与描述不符', '存在瑕疵', '运输破损', '其他']
};

const METHODS = { exchange: '换新补发', returnRefund: '原路退回', refundOnly: '原路退回' };

const STATUS = {
  pending: '待商家处理',
  agreed: '商家已同意 · 待寄回',
  inspecting: '平台验货中',
  refunding: '退款中',
  done: '售后完成',
  rejected: '商家已驳回'
};

function getList() {
  return storage.get(KEY) || [];
}
function save(list) {
  storage.set(KEY, list);
  return list;
}
function create(orderNo, payload) {
  const list = getList();
  const item = Object.assign({
    no: makeNo(),
    orderNo,
    status: 'pending',
    statusText: STATUS.pending,
    createdAt: Date.now(),
    imgs: []
  }, payload);
  list.unshift(item);
  save(list);
  return item;
}
function getByOrder(orderNo) {
  return getList().filter((x) => x.orderNo === orderNo);
}
function getOne(no) {
  return getList().find((x) => x.no === no) || null;
}
function advance(no, status) {
  const list = getList().map((x) => (x.no === no ? Object.assign({}, x, { status, statusText: STATUS[status] }) : x));
  return save(list);
}

module.exports = { TYPE, REASONS, METHODS, STATUS, getList, create, getByOrder, getOne, advance };
