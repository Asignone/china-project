// core/mock.js — 本地模拟数据的**禁区守门器**（不再是运行链路的一环）
//
// 历史用途：给 data/*.js 那套本地假数据提供 Promise 语义，方便 local / remote 双数据源切换。
// 现在本地数据源已从运行链路移除（config/env.js 只有真实后端地址），本文件的作用反过来了：
//   **一旦有代码在运行期走到本地假数据，立刻抛错**，而不是悄悄返回空列表或假订单。
//
// 为什么保留文件而不是删除：data/*.js 与 utils/* 里的本地实现仍在仓库中（历史资产），
// 只要 mock 还挡在它们前面，就不会出现"页面看起来正常、数据全是假的"这种最难查的问题。
//
// 唯一的例外是离线脚本（node 环境跑单元断言）：显式设置
//   globalThis.__ZHICHI_ALLOW_MOCK__ = true
// 才允许读取本地数据。小程序运行环境没有这个开关，因此线上不可能命中本地数据。

const storage = require('./storage');
const { clone } = storage;

function allowed() {
  return typeof globalThis !== 'undefined' && globalThis.__ZHICHI_ALLOW_MOCK__ === true;
}

function forbidden(api) {
  const err = new Error(
    `本地模拟数据已停用：${api} 只能读取真实后端接口。` +
    '如需在离线脚本中使用本地数据，请先设置 globalThis.__ZHICHI_ALLOW_MOCK__ = true。'
  );
  err.code = 'MOCK_DISABLED';
  return err;
}

// 模拟一次本地查询：返回数据副本（调用方改动不会污染"数据库"）
function resolve(data) {
  if (!allowed()) throw forbidden('mock.resolve');
  return Promise.resolve(clone(data));
}

// 模拟一次本地写入
function write(result) {
  if (!allowed()) throw forbidden('mock.write');
  return resolve(result === undefined ? true : result);
}

// 保留给极端场景（离线脚本想人为加延迟），运行链路不会用到
function latency() {
  return 0;
}

// 运行期恒为 false：local 数据源已不存在
function enabled() {
  return false;
}

module.exports = { resolve, write, latency, enabled };
