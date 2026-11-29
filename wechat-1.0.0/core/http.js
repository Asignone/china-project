const storage = require('./storage');
// core/http.js — 正式后端请求封装（remote 数据源专用）
//
// 约定后端响应体：
//   { "code": 0, "message": "ok", "data": {...} }   code = 0 或 200 视为成功
// 也可直接返回业务数据（无 code 字段），此时整个响应体即 data。
//
// 统一处理：
//   · baseURL / 超时 / 鉴权头（Bearer token）
//   · 401 清空登录态，交给页面跳登录
//   · 业务错误码 → ApiError，页面只需 catch
//
// 重点：remote 请求失败时【绝不回退到 local 模拟数据】。
// 线上后端挂了却悄悄返回本地 Mock，会让用户把假订单、假库存、假溯源当成真的。
// 本地模拟数据只在「显式切换到 local 数据源」时使用，两条链路严格隔离。

const env = require('../config/env');

// 网络层失败的用户可见文案（原始 errMsg 只进控制台）
const MSG_UNREACHABLE = '服务器暂时无法连接，请稍后重试';
const MSG_TIMEOUT = '请求超时，请检查网络后重试';

const TOKEN_KEY = 'zhichi_token';
const USER_NO_KEY = 'zhichi_user_no';

// 40302 的统一处置：提示过期 + 退回上一页（**不跳登录**，主身份仍然有效）。
// 后台页每个接口都可能收到，逐页 catch 必然漏，因此收敛在这里。
let stepUpNotifiedAt = 0;
function onStepUpRequired() {
  const now = Date.now();
  if (now - stepUpNotifiedAt < 1500) return;   // 防抖：并发请求只提示一次
  stepUpNotifiedAt = now;
  try {
    wx.showToast({ title: '管理员验证已过期，请重新验证', icon: 'none', duration: 2000 });
    setTimeout(() => {
      const pages = getCurrentPages();
      if (pages.length > 1) wx.navigateBack({ delta: 1 });
      else wx.switchTab({ url: '/pages/profile/profile' });
    }, 900);
  } catch (e) { /* 非页面环境（单测）忽略 */ }
}

class ApiError extends Error {
  constructor(message, code, statusCode, payload) {
    super(message || '请求失败');
    this.name = 'ApiError';
    this.code = code == null ? -1 : code;
    this.statusCode = statusCode || 0;
    this.payload = payload || null;
  }
}

function getToken() {
  try { return storage.get(TOKEN_KEY) || ''; } catch (e) { return ''; }
}

function setToken(token) {
  try {
    if (token) storage.set(TOKEN_KEY, token);
    else storage.remove(TOKEN_KEY);
  } catch (e) { /* 忽略 */ }
}

/**
 * 401 处理：token 已失效，清掉会话与当前用户快照。
 * 私有缓存**不删**——它们按 uid 隔离，同一个人重新登录还能接着用，换人登录也读不到。
 */
function dropSession() {
  setToken('');
  try {
    storage.remove('session');
    const app = getApp();
    if (app && app.logout) app.logout();
  } catch (e) { /* App 未就绪（单测）忽略 */ }
}

function buildQuery(query) {
  if (!query) return '';
  const parts = [];
  Object.keys(query).forEach((k) => {
    const v = query[k];
    if (v === undefined || v === null || v === '') return;
    parts.push(encodeURIComponent(k) + '=' + encodeURIComponent(v));
  });
  return parts.length ? '?' + parts.join('&') : '';
}

function buildUrl(path, query) {
  const base = env.apiBase();
  const full = /^https?:\/\//.test(path) ? path : base + (path.charAt(0) === '/' ? path : '/' + path);
  return full + buildQuery(query);
}

function normalizeSuccess(body) {
  if (body && typeof body === 'object' && 'code' in body && ('data' in body || 'message' in body)) {
    const code = Number(body.code);
    if (code === 0 || code === 200) return body.data;
    // 40302 = 管理员二次验证缺失/过期/撤销：统一提示并退回，不跳登录
    if (code === 40302) onStepUpRequired();
    throw new ApiError(body.message || '业务处理失败', code, 200, body);
  }
  return body;
}

/**
 * 发起请求
 * @param {string} path 形如 '/orders' 或完整 URL
 * @param {object} options { method, data, query, header, auth, timeout }
 * @returns {Promise<any>} 已解包的业务数据
 */
function request(path, options) {
  const opts = options || {};
  const method = (opts.method || 'GET').toUpperCase();
  const header = Object.assign({ 'content-type': 'application/json' }, opts.header || {});
  const token = getToken();
  if (opts.auth !== false && token) header.Authorization = 'Bearer ' + token;

  const url = buildUrl(path, opts.query);

  return new Promise((resolve, reject) => {
    wx.request({
      url,
      method,
      data: opts.data,
      header,
      timeout: opts.timeout || env.timeout(),
      success(res) {
        const status = res.statusCode || 0;
        if (status === 401) {
          dropSession();
          reject(new ApiError('登录已过期，请重新登录', 401, 401));
          return;
        }
        if (status < 200 || status >= 300) {
          // 业务码在响应体里（如 403/40302）：优先用它，页面才能区分"没权限"与"要重新验证"
          const bizCode = res.data && res.data.code != null ? Number(res.data.code) : status;
          if (bizCode === 40302) onStepUpRequired();
          const msg = (res.data && (res.data.message || res.data.msg)) || ('接口异常（HTTP ' + status + '）');
          reject(new ApiError(msg, bizCode, status, res.data));
          return;
        }
        try {
          resolve(normalizeSuccess(res.data));
        } catch (e) {
          reject(e);
        }
      },
      fail(err) {
        const raw = (err && err.errMsg) || 'request:fail';
        const isTimeout = /timeout|超时/i.test(raw);
        const e = new ApiError(isTimeout ? MSG_TIMEOUT : MSG_UNREACHABLE, isTimeout ? -3 : -2, 0);
        e.offline = true;
        e.raw = raw;
        e.url = url;
        console.warn('[request] 网络失败（不回退本地数据）', url, raw);
        reject(e);
      }
    });
  });
}

/**
 * 上传文件（P1 媒体）。
 *
 * 为什么单独一个函数：wx.request 不能发 multipart，必须用 wx.uploadFile；
 * 但鉴权头、401 处置、业务码解包、错误文案必须与 request 完全一致，
 * 否则"上传失败"会变成另一套错误语义（历史上最容易出现"上传成功但状态码是 500"的假成功）。
 *
 * @param {string} path 形如 '/media/upload'
 * @param {string} filePath 本地临时文件路径（chooseMedia 返回的 tempFilePath）
 * @param {object} options { name, formData, header }
 * @returns {Promise<any>} 已解包的业务数据（{objectKey,url,contentType,sizeBytes}）
 */
function upload(path, filePath, options) {
  const opts = options || {};
  const header = Object.assign({}, opts.header || {});
  const token = getToken();
  if (token) header.Authorization = 'Bearer ' + token;
  const url = buildUrl(path);

  return new Promise((resolve, reject) => {
    wx.uploadFile({
      url,
      filePath,
      name: opts.name || 'file',
      formData: opts.formData || {},
      header,
      timeout: opts.timeout || 60000,
      success(res) {
        const status = res.statusCode || 0;
        let body = res.data;
        if (typeof body === 'string') {
          try { body = JSON.parse(body); } catch (e) { body = null; }
        }
        if (status === 401) {
          dropSession();
          reject(new ApiError('登录已过期，请重新登录', 401, 401));
          return;
        }
        if (status < 200 || status >= 300) {
          const bizCode = body && body.code != null ? Number(body.code) : status;
          const msg = (body && (body.message || body.msg)) || ('上传失败（HTTP ' + status + '）');
          reject(new ApiError(msg, bizCode, status, body));
          return;
        }
        try {
          resolve(normalizeSuccess(body));
        } catch (e) {
          reject(e);
        }
      },
      fail(err) {
        const raw = (err && err.errMsg) || 'uploadFile:fail';
        const e = new ApiError(/timeout|超时/i.test(raw) ? MSG_TIMEOUT : '文件上传失败，请检查网络后重试', -2, 0);
        e.offline = true;
        e.raw = raw;
        e.url = url;
        reject(e);
      }
    });
  });
}

const get = (path, query, options) => request(path, Object.assign({ method: 'GET', query }, options));
const post = (path, data, options) => request(path, Object.assign({ method: 'POST', data }, options));
const patch = (path, data, options) => request(path, Object.assign({ method: 'PATCH', data }, options));
const put = (path, data, options) => request(path, Object.assign({ method: 'PUT', data }, options));
const del = (path, data, options) => request(path, Object.assign({ method: 'DELETE', data }, options));

/**
 * 连通性探测（开发调试面板用）：不抛异常，只回报结果
 * @param {object} options { path, timeout }
 * @returns {Promise<{ok:boolean,status:number,ms:number,message:string,url:string}>}
 */
function probe(options) {
  const opts = options || {};
  const path = opts.path || '/catalog/categories';
  const started = Date.now();
  const url = buildUrl(path, opts.query);
  return new Promise((resolve) => {
    wx.request({
      url,
      method: 'GET',
      timeout: opts.timeout || 4000,
      success(res) {
        const status = res.statusCode || 0;
        let body = res.data;
        if (typeof body === 'string') { try { body = JSON.parse(body); } catch (e) { /* 非 JSON */ } }
        const codeOk = !!(body && typeof body === 'object' && (Number(body.code) === 0 || Number(body.code) === 200));
        const ok = status >= 200 && status < 300 && (codeOk || typeof body === 'object');
        resolve({
          ok,
          status,
          ms: Date.now() - started,
          url,
          message: ok ? '接口连通' : ((body && (body.message || body.msg)) || ('HTTP ' + status))
        });
      },
      fail(err) {
        const raw = (err && err.errMsg) || 'request:fail';
        resolve({
          ok: false,
          status: 0,
          ms: Date.now() - started,
          url,
          message: /timeout|超时/i.test(raw) ? MSG_TIMEOUT : MSG_UNREACHABLE,
          raw
        });
      }
    });
  });
}

module.exports = {
  ApiError,
  request, get, post, patch, put, del, upload,
  probe,
  getToken, setToken,
  TOKEN_KEY, USER_NO_KEY,
  MSG_UNREACHABLE, MSG_TIMEOUT
};
