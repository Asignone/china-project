// services/logistics.service.js — 物流详情
// 页面只关心 { order, info }；轨迹来源由仓储决定（本地生成 / 承运商接口）。

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');
const orderService = require('./order.service');

// 物流仓储不在 repositories/index 的常用集合里，这里直接取真实后端实现
function trackingRepo() {
  return require('../repositories/logistics.repository').remote;
}

async function detail(orderNo) {
  const order = await orderService.get(orderNo);
  if (!order) return { order: null, info: null };
  try {
    const info = await trackingRepo().tracking(order);
    return { order, info };
  } catch (e) {
    feedback.error(e, '物流信息加载失败');
    return { order, info: null };
  }
}

module.exports = { detail };
