// services/review.service.js — 作品评价（读 + 写 + 统计）
// 统计口径：好评率 = 4 星及以上占比；平均分保留 1 位；星级分布固定 5→1。

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');

function normalize(list) {
  return (list || []).map((r) => Object.assign({
    stars: 5, anon: true, imgs: [], append: '', tags: []
  }, r));
}

function summaryOf(list) {
  const total = list.length;
  const dist = { 5: 0, 4: 0, 3: 0, 2: 0, 1: 0 };
  let sum = 0;
  let good = 0;
  list.forEach((r) => {
    const s = r.stars || 5;
    dist[s] = (dist[s] || 0) + 1;
    sum += s;
    if (s >= 4) good += 1;
  });
  return {
    list,
    count: total,
    stars: total ? (sum / total).toFixed(1) : '5.0',
    rate: total ? ((good / total) * 100).toFixed(0) : '100',
    dist: [5, 4, 3, 2, 1].map((s) => ({ star: s, n: dist[s] || 0 }))
  };
}

async function summary(workId) {
  try {
    const list = normalize(await repos.review.listByWork(workId));
    return summaryOf(list);
  } catch (e) {
    feedback.error(e, '评价加载失败');
    return summaryOf([]);
  }
}

async function add(workId, review) {
  try {
    await repos.review.add(workId, review);
    return true;
  } catch (e) {
    feedback.error(e, '评价提交失败');
    return false;
  }
}

/** 上传评价图（scope=review），返回 objectKey 数组；失败抛出由页面兜底提示。 */
async function uploadImages(filePaths) {
  const keys = [];
  for (const fp of filePaths || []) {
    const key = await repos.review.uploadImage(fp);
    if (!key) throw new Error('upload failed');
    keys.push(key);
  }
  return keys;
}

async function isReviewed(orderNo) {
  try {
    const list = await repos.review.reviewedOrderNos();
    return (list || []).indexOf(orderNo) >= 0;
  } catch (e) {
    return false;
  }
}

async function markReviewed(orderNo) {
  try { await repos.review.markReviewed(orderNo); } catch (e) { /* 失败不阻塞流程 */ }
}

module.exports = { summary, summaryOf, add, uploadImages, isReviewed, markReviewed };
