// test-shim.js — 前端 Node 测试的公共桩件（D12）
//
// 抽出来的原因：.admin-platform-test.js 与 .admin-orders-test.js 的 wx / storage / Page 桩件
// 原本逐字重复（前 ~68 行几乎完全一致），改一处要改两遍，且容易漏。
//
// 用法：
//   const { bootstrap } = require('./test-shim');
//   const { storage, clone, instantiate, ROOT, log } = bootstrap({ capture: true });
//
// 行为约定（与抽取前完全一致，改这里等于改所有调用方，慎改）：
//   · 先绕过 adminGuard（页面模块在 require 时就会读到它），再 require app.js；
//   · storage 的物理 key 由 core/storage 决定（zhichi:u{uid}:* / :pub: / :dev:），本文件不碰 key 规则；
//   · instantiate 的 setData 语义可配置 afterSetData（订单页需要触发 __rendered，后台 5 页不需要）。
//
// 注意：这些桩件只是"让页面逻辑能在 Node 里跑"，不代表生产行为；
// 真实门禁（伪造标记、失败不回退）由 .g8-gate.js 用真实后端验证。

const path = require('path');

function bootstrap(options = {}) {
  const ROOT = process.cwd();
  const { capture = false, afterSetData = null } = options;

  /* ---------------- 1. 管理员门禁桩件 ---------------- */
  // T0-8 起本地口令/本地"已验证"标记已移除；页面逻辑测试只需放行，真实门禁见 .g8-gate.js
  const adminGuard = require(path.join(ROOT, 'utils/adminGuard'));
  adminGuard.guardAdmin = async () => true;

  /* ---------------- 2. storage / wx.* 桩件 ---------------- */
  const storage = require(path.join(ROOT, 'core/storage'));
  const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
  const store = {};
  const noop = () => {};
  const navStub = (name) => (o) => { if (o && typeof o.success === 'function') o.success({ errMsg: name + ':ok' }); };
  const queryStub = () => {
    const obj = { select: () => obj, selectAll: () => obj, selectViewport: () => obj,
      boundingClientRect: (cb) => { if (cb) cb({ width: 300, height: 200, top: 0, left: 0 }); return obj; },
      scrollOffset: (cb) => { if (cb) cb({ scrollTop: 0 }); return obj; },
      fields: (f, cb) => { if (cb) cb({}); return obj; }, exec: (cb) => { if (cb) cb([]); return obj; }, in: () => obj };
    return obj;
  };

global.wx = {
  getStorageSync: (k) => (k in store ? clone(store[k]) : ''),
  setStorageSync: (k, v) => { store[k] = clone(v); },
  removeStorageSync: (k) => { delete store[k]; },
  clearStorageSync: () => { store = {}; },
  getStorageInfoSync: () => ({ keys: Object.keys(store), currentSize: 0, limitSize: 10240 }),
  showToast: noop, hideToast: noop, showLoading: noop, hideLoading: noop,
  showModal: (o) => { if (o && o.success) o.success({ confirm: true, cancel: false }); },
  showActionSheet: (o) => { if (o && o.success) o.success({ tapIndex: 0 }); },
  stopPullDownRefresh: noop, startPullDownRefresh: noop,
  setNavigationBarTitle: noop, setNavigationBarColor: noop, setTabBarBadge: noop,
  removeTabBarBadge: noop, pageScrollTo: noop, setClipboardData: noop,
  createSelectorQuery: queryStub,
  createIntersectionObserver: () => ({ relativeTo: () => ({ observe: noop, disconnect: noop }), observe: noop, disconnect: noop }),
  createAnimation: () => ({ translate: function () { return this; }, scale: function () { return this; }, opacity: function () { return this; }, step: () => ({}), export: () => ({}) }),
  getSystemInfoSync: () => ({ windowWidth: 375, windowHeight: 667, screenWidth: 375, screenHeight: 667, platform: 'devtools', system: 'iOS 17', SDKVersion: '3.5.0', statusBarHeight: 44, safeArea: { top: 44, bottom: 667, height: 623 } }),
  getWindowInfo: () => ({ windowWidth: 375, windowHeight: 667, statusBarHeight: 44, safeArea: { top: 44, bottom: 667, height: 623 } }),
  getDeviceInfo: () => ({ platform: 'devtools' }),
  getAppBaseInfo: () => ({ SDKVersion: '3.5.0', language: 'zh_CN', version: '8.0.50' }),
  getAccountInfoSync: () => ({ miniProgram: { appId: 'wxTEST', envVersion: 'develop' } }),
  navigateTo: navStub('navigateTo'), redirectTo: navStub('redirectTo'),
  switchTab: navStub('switchTab'), navigateBack: navStub('navigateBack'), reLaunch: navStub('reLaunch'),
  canIUse: () => true, nextTick: (fn) => setTimeout(fn, 0),
  getSetting: (o) => { if (o && o.success) o.success({ authSetting: {} }); },
  getUserInfo: (o) => { if (o && o.success) o.success({ userInfo: {} }); },
  login: (o) => { if (o && o.success) o.success({ code: 'CODE' }); }
};

  /* ---------------- 3. 调用捕获（可选，平台后台页用来断言跳转/弹窗） ---------------- */
  const log = { nav: [], toast: [], modal: [] };
  if (capture) {
    const origNav = global.wx.navigateTo;
    global.wx.navigateTo = (o) => { log.nav.push(o.url); return origNav(o); };
    global.wx.redirectTo = (o) => { log.nav.push(o.url); };
    global.wx.showToast = (o) => { log.toast.push(o.title); };
    global.wx.showModal = (o) => { log.modal.push(o.title); if (o && o.success) o.success({ confirm: true, cancel: false }); };
  }

  /* ---------------- 4. Page / App 桩件 ---------------- */
  const pages = [];
  global.Page = (cfg) => { pages.push(cfg); };
  global.Component = (cfg) => { pages.push(cfg); };
  global.Behavior = (cfg) => cfg;
  let capturedApp = null;
  global.App = (cfg) => { capturedApp = cfg; };

  require(path.join(ROOT, 'app.js'));
  const appInstance = Object.assign({}, capturedApp || {});
  appInstance.globalData = clone((capturedApp || {}).globalData) || {};
  global.getApp = () => appInstance;
  global.getCurrentPages = () => [];
  if (typeof appInstance.onLaunch === 'function') appInstance.onLaunch();

  /* ---------------- 5. 页面实例化工具（与原脚本逐字一致） ---------------- */
  function setPath(obj, p, val) {
    const parts = p.split('.'); let cur = obj;
    for (let i = 0; i < parts.length - 1; i++) {
      if (typeof cur[parts[i]] !== 'object' || cur[parts[i]] === null) cur[parts[i]] = {};
      cur = cur[parts[i]];
    }
    cur[parts[parts.length - 1]] = val;
  }

  function instantiate(cfg) {
    const inst = Object.assign({}, cfg);
    inst.data = clone(cfg.data) || {};
    inst.setData = function (patch, cb) {
      if (patch) Object.keys(patch).forEach((k) => {
        if (k.indexOf('.') >= 0) setPath(inst.data, k, patch[k]); else inst.data[k] = clone(patch[k]);
      });
      if (typeof cb === 'function') cb();
      if (afterSetData) afterSetData(inst);
    };
    return inst;
  }

  return { ROOT, adminGuard, storage, clone, noop, navStub, queryStub, pages, appInstance, setPath, instantiate, log, store };
}

module.exports = { bootstrap };
