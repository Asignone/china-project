// repositories/review.repository.js — 作品评价
// 对应 product_review / review_media / review_followup。
// 原型把评价挂在作品上（zhichi_reviews），并以 zhichi_reviewed_orders 防重复评价。

const storage = require('../core/storage');
const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/reviews');

const REVIEWED_KEY = 'zhichi_reviewed_orders';

const local = {
  listByWork(workId) {
    return mock.resolve(legacy.getByWork(workId));
  },
  add(workId, review) {
    return mock.write(legacy.add(workId, review));
  },
  reviewedOrderNos() {
    return mock.resolve(storage.get(REVIEWED_KEY, []));
  },
  markReviewed(orderNo) {
    return mock.write(legacy.markReviewed(orderNo));
  }
};

const remote = {
  listByWork(workId) {
    return http.get('/products/' + workId + '/reviews')
      .then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  // 上传评价图：scope=review，返回 objectKey
  uploadImage(filePath) {
    return http.upload('/media/upload', filePath, { formData: { scope: 'review' } })
      .then((res) => res && res.objectKey);
  },
  add(workId, review) {
    return http.post('/reviews', Object.assign({ product_id: workId }, review));
  },
  // 已评价订单：后端返回 PendingReviewVO 数组，这里归一为 orderNo 数组
  reviewedOrderNos() {
    return http.get('/reviews/mine/orders').then((res) => {
      const list = Array.isArray(res) ? res : (res && res.list) || [];
      return list.map((r) => r.orderNo || r.order_no || '').filter(Boolean);
    });
  },
  markReviewed(orderNo) {
    return http.post('/reviews/mine/orders', { order_no: orderNo });
  }
};

module.exports = { local, remote };
