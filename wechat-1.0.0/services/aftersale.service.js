// services/aftersale.service.js — 售后申请
// 单号由仓储（模拟服务端）生成；状态文案与申请类型/原因字典一并透出，页面直接取用。

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');

const TYPE = repos.AFTERSALE_TYPE;
const REASONS = repos.AFTERSALE_REASONS;
const METHODS = repos.AFTERSALE_METHODS;
const STATUS = repos.AFTERSALE_STATUS;

async function list() {
  try { return await repos.aftersale.list(); } catch (e) {
    feedback.error(e, '售后单加载失败');
    return [];
  }
}

async function byOrder(orderNo) {
  try { return await repos.aftersale.byOrder(orderNo); } catch (e) { return []; }
}

async function getOne(no) {
  try { return await repos.aftersale.getOne(no); } catch (e) { return null; }
}

async function create(orderNo, payload) {
  try {
    return await repos.aftersale.create(orderNo, payload);
  } catch (e) {
    feedback.error(e, '提交售后失败');
    return null;
  }
}

/** 上传售后凭证（scope=aftersale），返回 objectKey 数组；失败抛出由页面兜底提示。 */
async function uploadImages(filePaths) {
  const keys = [];
  for (const fp of filePaths || []) {
    const key = await repos.aftersale.uploadImage(fp);
    if (!key) throw new Error('upload failed');
    keys.push(key);
  }
  return keys;
}

async function advance(no, to) {
  try { return await repos.aftersale.advance(no, to); } catch (e) { return null; }
}

module.exports = { TYPE, REASONS, METHODS, STATUS, list, byOrder, getOne, create, uploadImages, advance };
