// config/env.js — 全项目**唯一**的后端地址配置入口
//
// ── 只有一件事要配置 ──────────────────────────────────────────────
//   API_BASE_URL：小程序请求的完整基址（含 /api/v1 前缀）。
//   开发者工具、真机预览、体验版一律用这一个地址；部署到客户时只改这一行。
//
// ── 为什么不再提供"多地址切换" ────────────────────────────────────
//   历史版本允许在调试面板里切"本机 / 局域网 / 自定义"，并把选择写进本机存储，
//   结果出现三类问题：
//     1. 换一台机器后旧地址仍然生效，请求打到不存在的服务上，报错指向"后端挂了"；
//     2. 同一份代码在不同人手机上指向不同后端，问题无法复现；
//     3. 真机预览误用 127.0.0.1（指向手机自己），却以为是服务端故障。
//   现在只有一个常量，改地址就是改代码（一处），排查时也只有一个地方要确认。
//
// ── 为什么不再提供"本地模拟数据"开关 ──────────────────────────────
//   正式业务页面必须读真实后端。本地 mock 数据（data/*.js）只保留给离线脚本使用，
//   运行链路里不可达：core/mock.js 一旦被调用会直接抛错，而不是悄悄返回假数据。
//   理由是"假订单 / 假库存 / 假溯源"对陶瓷交易是实质欺骗，不是体验问题。
//
// ── 其它 ──────────────────────────────────────────────────────────
//   · 正式环境要求该域名已配置为「request 合法域名」且必须 HTTPS；
//   · 本地 http 联调需在开发者工具勾选「不校验合法域名」；
//   · 请求失败绝不回退任何本地数据，由 core/http.js 抛出明确提示。

// ★ 唯一 API 地址：改这里就等于换后端（本地局域网 / 客户域名）
//   例：'https://api.zhichi.com/api/v1'
const API_BASE_URL = 'http://192.168.1.60:8080/api/v1';

// 接口统一前缀（与后端约定一致，仅此一处定义）
const API_PREFIX = '/api/v1';

// 小程序运行版本：develop（开发版）/ trial（体验版）/ release（正式版）
function envVersion() {
  try {
    const info = wx.getAccountInfoSync && wx.getAccountInfoSync();
    const v = info && info.miniProgram && info.miniProgram.envVersion;
    if (v) return v;
  } catch (e) { /* 低版本基础库或非小程序容器 */ }
  return 'develop';
}

function isRelease() {
  return envVersion() === 'release';
}

// 后端基址（全项目唯一取值点）
function apiBase() {
  return API_BASE_URL;
}

// 请求超时（毫秒）：真实后端统一 15s，弱网下也不至于无限等待
function timeout() {
  return 15000;
}

// 数据源恒为真实后端。保留这两个函数只为让调用方读起来明确，
// 不再存在 local 分支（mock 已从运行链路移除）。
function isRemote() { return true; }
function isLocal() { return false; }

// 环境摘要：调试页 / 日志展示用（只读信息，不含任何可切换项）
function describe() {
  return {
    envVersion: envVersion(),
    dataSource: 'remote',
    apiBase: API_BASE_URL,
    timeoutMs: timeout()
  };
}

module.exports = {
  envVersion,
  isRelease,
  apiBase,
  timeout,
  isRemote,
  isLocal,
  describe,
  API_BASE_URL,
  API_PREFIX
};
