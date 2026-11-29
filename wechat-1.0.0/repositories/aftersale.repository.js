// repositories/aftersale.repository.js — 售后申请单
// 对应 aftersale_request / aftersale_item / aftersale_evidence / aftersale_status_log。
// 原型只落一张扁平单据（zhichi_aftersale），字段名保持与远程一致。

const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/aftersale');

const local = {
  list() {
    return mock.resolve(legacy.getList());
  },
  create(orderNo, payload) {
    return mock.write(legacy.create(orderNo, payload));
  },
  getOne(no) {
    return mock.resolve(legacy.getOne(no));
  },
  byOrder(orderNo) {
    return mock.resolve(legacy.getByOrder(orderNo));
  },
  advance(no, status) {
    return mock.write(legacy.advance(no, status));
  }
};

const remote = {
  list() {
    return http.get('/aftersales').then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  // 上传售后凭证：scope=aftersale
  uploadImage(filePath) {
    return http.upload('/media/upload', filePath, { formData: { scope: 'aftersale' } })
      .then((res) => res && res.objectKey);
  },
  create(orderNo, payload) {
    // 只传后端白名单字段：order_no/type/reason/desc/imgs/amount（不含 typeText/refundText）
    return http.post('/aftersales', Object.assign({ order_no: orderNo }, payload));
  },
  getOne(no) {
    return http.get('/aftersales/' + no);
  },
  byOrder(orderNo) {
    return http.get('/aftersales', { order_no: orderNo })
      .then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  advance(no, to) {
    return http.post('/aftersales/' + no + '/status', { to });
  }
};

module.exports = {
  local, remote,
  TYPE: legacy.TYPE,
  REASONS: legacy.REASONS,
  METHODS: legacy.METHODS,
  STATUS: legacy.STATUS
};
