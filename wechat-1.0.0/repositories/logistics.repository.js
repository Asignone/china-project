// repositories/logistics.repository.js — 物流轨迹
// local：按订单号确定性生成轨迹（原型演示，不是承运商数据）
// remote：/orders/{no}/logistics 返回真实轨迹节点

const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/logistics');

const local = {
  tracking(order) {
    return mock.resolve(legacy.info(order));
  }
};

const remote = {
  tracking(order) {
    if (!order || !order.orderNo) return Promise.resolve(null);
    return http.get('/orders/' + order.orderNo + '/logistics').then((res) => {
      if (!res || !res.shipped) {
        // 未发货：返回 null，页面据此显示"商家尚未发货"，不伪造轨迹
        return null;
      }
      const shipments = res.shipments || [];
      // 多包裹时取第一个展示（详情页后续可扩展分组）；无包裹同样按未发货处理
      const first = shipments[0];
      if (!first) return null;
      const steps = (first.tracks || []).map((t) => ({
        text: t.description || t.status,
        at: t.time ? String(t.time).replace('T', ' ').slice(0, 16) : '',
        latest: false
      }));
      if (steps.length) steps[steps.length - 1].latest = true;
      return {
        carrier: first.carrierName || first.carrierCode || '物流承运商',
        no: first.trackingNo || '',
        tel: '400-888-8888',
        signed: first.status === 'signed',
        steps
      };
    });
  }
};

module.exports = { local, remote, CARRIERS: legacy.CARRIERS };
