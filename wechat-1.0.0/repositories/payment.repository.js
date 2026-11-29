// repositories/payment.repository.js — 支付数据访问
//
// 唯一支付出口：将来接微信支付时，只改这里的 mockPay 实现，页面/服务不动。
// 生产（release）不调用 mock 支付：真实微信支付属专项接入，当前明确不可用。

const http = require('../core/http');

const remote = {
  /**
   * 模拟支付（仅非生产环境后端注册；生产该路由不存在）。
   * @param {string} orderNo
   * @returns {Promise<object>} 支付结果（{status:'paid', ...}）
   */
  mockPay(orderNo) {
    return http.post('/orders/' + orderNo + '/mock-pay', {});
  },

  /** 回读订单真实状态（支付是否成功以服务端为准）。 */
  orderStatus(orderNo) {
    return http.get('/orders/' + orderNo).then((o) => o && o.status);
  }
};

module.exports = { remote };
