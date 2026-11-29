// .pages-smoke.js — 全页面加载冒烟：以真实 wx.* 桩件逐页执行生命周期，捕获运行时报错
// 用法: node .pages-smoke.js
const fs = require('fs');
const path = require('path');

const ROOT = process.cwd();
const rel = (p) => path.relative(ROOT, p).replace(/\\/g, '/');

/* ---------------- wx.* 桩件 ---------------- */
// 真实 wx.getStorageSync 返回反序列化副本，这里用深拷贝保持同样语义（可暴露原地修改 bug）
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
let store = {};
const noop = () => {};
const promised = (name) => (...args) => {
  const o = args[args.length - 1];
  if (o && typeof o === 'object' && typeof o.success === 'function') o.success({ errMsg: name + ':ok' });
  return Promise.resolve({ errMsg: name + ':ok' });
};
const navStub = (name) => (o) => {
  if (o && typeof o.success === 'function') o.success({ errMsg: name + ':ok' });
};

const queryStub = () => {
  const obj = {
    select: () => obj, selectAll: () => obj, selectViewport: () => obj,
    boundingClientRect: (cb) => { if (cb) cb({ width: 300, height: 200, top: 0, left: 0 }); return obj; },
    scrollOffset: (cb) => { if (cb) cb({ scrollTop: 0 }); return obj; },
    fields: (f, cb) => { if (cb) cb({}); return obj; },
    exec: (cb) => { if (cb) cb([]); return obj; },
    in: () => obj
  };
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
  removeTabBarBadge: noop, showTabBarRedDot: noop, hideTabBarRedDot: noop,
  pageScrollTo: noop, vibrateShort: noop, vibrateLong: noop, setClipboardData: noop,
  makePhoneCall: noop, previewImage: navStub('previewImage'), saveImageToPhotosAlbum: noop,
  createSelectorQuery: queryStub, createIntersectionObserver: () => ({ relativeTo: () => ({ observe: noop, disconnect: noop }), observe: noop, disconnect: noop }),
  createAnimation: () => ({ translate: function () { return this; }, scale: function () { return this; }, opacity: function () { return this; }, step: () => ({}), export: () => ({}) }),
  getSystemInfoSync: () => ({ windowWidth: 375, windowHeight: 667, screenWidth: 375, screenHeight: 667, platform: 'devtools', system: 'iOS 17', SDKVersion: '3.5.0', statusBarHeight: 44, safeArea: { top: 44, bottom: 667, height: 623 } }),
  getSystemInfo: (o) => { if (o && o.success) o.success(global.wx.getSystemInfoSync()); },
  getWindowInfo: () => ({ windowWidth: 375, windowHeight: 667, statusBarHeight: 44, safeArea: { top: 44, bottom: 667, height: 623 } }),
  getDeviceInfo: () => ({ platform: 'devtools' }),
  // 顶部标题栏安全区：模拟微信胶囊按钮（右上角"转发 / 关闭"）的几何信息
  getMenuButtonBoundingClientRect: () => ({ top: 52, bottom: 84, left: 278, right: 365, width: 87, height: 32 }),
  getAppBaseInfo: () => ({ SDKVersion: '3.5.0', language: 'zh_CN', version: '8.0.50' }),
  getAccountInfoSync: () => ({ miniProgram: { appId: 'wxTEST', envVersion: 'develop' } }),
  getLaunchOptionsSync: () => ({ scene: 1001, query: {} }),
  getEnterOptionsSync: () => ({ scene: 1001, query: {} }),
  getUpdateManager: () => ({ onCheckForUpdate: noop, onUpdateReady: noop, onUpdateFailed: noop, applyUpdate: noop }),
  onNetworkStatusChange: noop, onAppShow: noop, onAppHide: noop, offNetworkStatusChange: noop,
  canIUse: () => true, nextTick: (fn) => setTimeout(fn, 0),
  login: (o) => { if (o && o.success) o.success({ code: 'CODE' }); },
  checkSession: (o) => { if (o && o.success) o.success({}); },
  getUserProfile: (o) => { if (o && o.success) o.success({ userInfo: { nickName: '测试', avatarUrl: '' } }); },
  getUserInfo: (o) => { if (o && o.success) o.success({ userInfo: { nickName: '测试', avatarUrl: '' } }); },
  getSetting: (o) => { if (o && o.success) o.success({ authSetting: {} }); },
  authorize: (o) => { if (o && o.success) o.success({}); },
  request: (o) => { if (o && o.fail) o.fail({ errMsg: 'request:fail mock' }); },
  requestPayment: (o) => { if (o && o.success) o.success({ errMsg: 'requestPayment:ok' }); },
  requestSubscribeMessage: (o) => { if (o && o.success) o.success({}); },
  chooseImage: (o) => { if (o && o.success) o.success({ tempFilePaths: [], tempFiles: [] }); },
  chooseMedia: (o) => { if (o && o.success) o.success({ tempFiles: [] }); },
  chooseVideo: (o) => { if (o && o.success) o.success({ tempFilePath: '', duration: 0 }); },
  chooseAddress: (o) => { if (o && o.fail) o.fail({ errMsg: 'chooseAddress:fail' }); },
  uploadFile: (o) => { if (o && o.fail) o.fail({ errMsg: 'uploadFile:fail mock' }); },
  downloadFile: (o) => { if (o && o.fail) o.fail({ errMsg: 'downloadFile:fail mock' }); },
  getFileSystemManager: () => ({ readFile: noop, writeFile: noop, mkdir: noop, access: noop, getFileInfo: noop, saveFile: noop }),
  createInnerAudioContext: () => ({ play: noop, pause: noop, stop: noop, seek: noop, destroy: noop, onEnded: noop, onError: noop, onTimeUpdate: noop, src: '' }),
  createVideoContext: () => ({ play: noop, pause: noop, seek: noop, stop: noop, requestFullScreen: noop, exitFullScreen: noop, sendDanmu: noop }),
  createCameraContext: () => ({ takePhoto: noop, startRecord: noop, stopRecord: noop }),
  createMapContext: () => ({ moveToLocation: noop, getCenterLocation: noop }),
  createRewardedVideoAd: () => ({ load: () => Promise.resolve(), show: () => Promise.resolve(), onLoad: noop, onError: noop, onClose: noop }),
  setKeepScreenOn: noop, setScreenBrightness: noop, getScreenBrightness: (o) => { if (o && o.success) o.success({ value: 0.8 }); },
  navigateTo: navStub('navigateTo'), redirectTo: navStub('redirectTo'),
  switchTab: navStub('switchTab'), navigateBack: navStub('navigateBack'),
  reLaunch: navStub('reLaunch'), exitMiniProgram: noop,
  hideKeyboard: noop, updateShareMenu: noop, showShareMenu: noop, showShareImageMenu: noop,
  openSetting: (o) => { if (o && o.success) o.success({}); },
  reportEvent: noop, reportAnalytics: noop,
  setEnableDebug: noop, getBatteryInfoSync: () => ({ level: 100 })
};

/* ---------------- App / Page / Component 桩件 ---------------- */
let captured = null;
let capturedApp = null;
global.Page = (cfg) => { captured = cfg; };
global.Component = (cfg) => { captured = cfg; };
global.Behavior = (cfg) => cfg;
global.App = (cfg) => { capturedApp = cfg; };

require(path.join(ROOT, 'app.js'));
const appConfig = capturedApp || {};
const appInstance = Object.assign({}, appConfig);
appInstance.globalData = clone(appConfig.globalData) || {};
global.getApp = () => appInstance;
global.getCurrentPages = () => [];
if (typeof appInstance.onLaunch === 'function') appInstance.onLaunch();

/* ---------------- 页面实例化 ---------------- */
function setPath(obj, p, val) {
  const parts = p.split('.');
  let cur = obj;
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
    if (patch) {
      Object.keys(patch).forEach((k) => {
        if (k.indexOf('.') >= 0) setPath(inst.data, k, patch[k]);
        else inst.data[k] = clone(patch[k]);
      });
    }
    if (typeof cb === 'function') cb();
  };
  inst.route = '';
  inst.__setDataCalls = 0;
  const rawSetData = inst.setData;
  inst.setData = function (patch, cb) { inst.__setDataCalls++; return rawSetData(patch, cb); };
  return inst;
}

const APP_JSON = JSON.parse(fs.readFileSync(path.join(ROOT, 'app.json'), 'utf8'));
const pages = APP_JSON.pages || [];
const TAB_ROUTES = ((APP_JSON.tabBar && APP_JSON.tabBar.list) || []).map((t) => t.pagePath);

const ROLES = [
  { label: '顾客', user: { nickname: '青禾', avatarText: '青', role: 'customer', isArtisan: false } },
  { label: '匠人', user: { nickname: '章景泰', avatarText: '章', role: 'artisan', isArtisan: true, artisanName: '章景泰', shopName: '建阳窑' } },
  { label: '管理员', user: { nickname: '平台运营', avatarText: '运', role: 'admin', isArtisan: false } }
];

const OPTIONS = {
  id: '1001', wid: '1001', workId: '1001', workID: '1001', goodsId: '1001',
  sid: 'S1', shopId: 'S1', orderNo: 'ZC20260910000001', no: 'AS20260910001',
  type: 'consult', threadId: 't1', role: 'customer', from: 'list', scene: 'tea', tab: 'all'
};

const failures = [];
let checks = 0;

// 页面生命周期已改为 async（数据来自 service / repository），必须等待 Promise 结算后再判定
async function run(fn, label) {
  checks++;
  try {
    const r = fn();
    if (r && typeof r.then === 'function') await r;
    return true;
  } catch (e) {
    failures.push(`${label}\n      ${e && e.message}\n      ${(e && e.stack || '').split('\n').slice(1, 4).join('\n      ')}`);
    return false;
  }
}

// 等待微任务与 0ms 定时器清空，确保异步链路上的异常能被捕获
function flush() {
  return new Promise((done) => setTimeout(done, 0));
}

async function main() {
  console.log(`全页面冒烟: ${pages.length} 个页面 × ${ROLES.length} 个角色\n`);

  for (const role of ROLES) {
    console.log(`── 角色: ${role.label} ──`);
    for (const route of pages) {
      const jsFile = path.join(ROOT, route + '.js');
      if (!fs.existsSync(jsFile)) continue;
      store = {};
      store.zhichi_user = clone(role.user);
      delete require.cache[require.resolve(jsFile)];
      captured = null;
      try { require(jsFile); }
      catch (e) { failures.push(`${route}.js 加载失败\n      ${e.message}`); console.log(`  ✗ ${route}  加载失败: ${e.message}`); continue; }

      const cfg = captured;
      if (!cfg) { failures.push(`${route}.js 未调用 Page()`); continue; }

      const inst = instantiate(cfg);
      if (TAB_ROUTES.includes(route)) {
        inst.getTabBar = () => ({ setData: noop });
      }
      const label = route;
      // 生命周期全链路
      await run(() => inst.onLoad && inst.onLoad(clone(OPTIONS)), label + ' onLoad');
      await flush();
      await run(() => inst.onShow && inst.onShow(), label + ' onShow');
      await flush();
      await run(() => inst.onReady && inst.onReady(), label + ' onReady');
      await run(() => inst.onShareAppMessage && inst.onShareAppMessage(), label + ' onShareAppMessage');
      await run(() => inst.onShareTimeline && inst.onShareTimeline(), label + ' onShareTimeline');
      await run(() => inst.onPullDownRefresh && inst.onPullDownRefresh(), label + ' onPullDownRefresh');
      await run(() => inst.onReachBottom && inst.onReachBottom(), label + ' onReachBottom');
      await run(() => inst.onHide && inst.onHide(), label + ' onHide');
      await run(() => inst.onUnload && inst.onUnload(), label + ' onUnload');

      // 关键交互（有则调用）
      const taps = ['switchTab', 'tapTab', 'openNew', 'openEditor', 'closeEditor', 'save', 'toggle', 'quickToggle',
        'toggleAccept', 'toggleScene', 'toggleCraft', 'select', 'pickCoupon', 'clearCoupon', 'onSwitch', 'onSearch'];
      for (const t of taps) {
        if (typeof inst[t] !== 'function') continue;
        const ev = { currentTarget: { dataset: { k: 'unused', id: (inst.data.list && inst.data.list[0] && inst.data.list[0].id) || '1', v: '青花', tab: 'all', i: 0 } }, detail: { value: '1' }, target: { dataset: {} } };
        await run(() => inst[t](clone(ev)), `${label} ${t}()`);
        await flush();
      }

      if (failures.some((f) => f.startsWith(label))) console.log(`  ✗ ${label}`);
      else console.log(`  ✓ ${label}`);
    }
    console.log('');
  }

  /* ---------------- 自定义 TabBar 组件 ---------------- */
  console.log('── 自定义 TabBar ──');
  const tabBarJs = path.join(ROOT, 'custom-tab-bar', 'index.js');
  if (fs.existsSync(tabBarJs)) {
    store = {};
    store.zhichi_user = clone(ROLES[0].user);
    delete require.cache[require.resolve(tabBarJs)];
    captured = null;
    try { require(tabBarJs); } catch (e) { failures.push('custom-tab-bar 加载失败: ' + e.message); }
    if (captured) {
      const inst = instantiate(captured);
      inst.attached = () => {};
      await run(() => inst.attached && inst.attached(), 'custom-tab-bar attached');
      await run(() => inst.methods && inst.methods.switchTab && inst.methods.switchTab.call(inst, { currentTarget: { dataset: { index: 0, path: '/pages/index/index' } } }), 'custom-tab-bar switchTab');
      console.log('  ✓ custom-tab-bar');
    }
  }

  /* ---------------- 报告 ---------------- */
  console.log(`\n共执行 ${checks} 项生命周期/交互检查`);
  if (failures.length) {
    console.log(`\n错误 ${failures.length} 项:`);
    failures.forEach((f) => console.log('  ✗ ' + f));
    process.exit(1);
  } else {
    console.log('✓ 全部页面加载与生命周期无异常');
    process.exit(0);
  }
}

main();
