const storage = require('../../core/storage');
// pages/settings/settings.js — 设置
const env = require('../../config/env');
const accountService = require('../../services/account.service');

const KEY = 'zhichi_settings';
const defaults = {
  notifNew: true,     // 上新提醒
  notifOrder: true,   // 订单动态
  notifPromo: false,  // 活动优惠
  notifCommunity: true // 匠人社区
};

Page({
  data: {
    s: defaults,
    cacheSize: '0KB',
    // 开发自检入口（正式版不展示）
    showDebug: false,
    envInfo: { dataSource: 'remote', apiBase: '' }
  },

  onLoad() {
    this.loadPrefs();
    this.calcCache();
  },

  onShow() {
    this.refreshEnv();
  },

  refreshEnv() {
    this.setData({
      showDebug: env.envVersion() !== 'release',
      envInfo: env.describe()
    });
  },

  openDebug() {
    wx.navigateTo({ url: '/pages/debug/debug' });
  },

  loadPrefs() {
    const saved = storage.get(KEY) || {};
    this.setData({ s: Object.assign({}, defaults, saved) });
  },
  save() {
    storage.set(KEY, this.data.s);
    wx.showToast({ title: '已保存', icon: 'success' });
  },

  // 开关切换
  onSwitch(e) {
    const field = e.currentTarget.dataset.k;
    const s = Object.assign({}, this.data.s, { [field]: e.detail.value });
    this.setData({ s });
    storage.set(KEY, s);
  },

  calcCache() {
    // 统计本地缓存占用：各 key 长度估算
    let bytes = 0;
    ['zhichi_cart', 'zhichi_orders', 'zhichi_favs', 'zhichi_user', 'zhichi_settings'].forEach((k) => {
      const v = storage.get(k);
      if (v) bytes += JSON.stringify(v).length;
    });
    this.setData({ cacheSize: bytes > 1024 ? (bytes / 1024).toFixed(1) + 'KB' : bytes + 'B' });
  },
  clearCache() {
    wx.showModal({
      title: '清理缓存', content: '将清除本地缓存的购物车/订单等数据（业务数据以后端为准，清理缓存不影响后端数据），是否继续？',
      confirmColor: '#B06550',
      success: (r) => {
        if (!r.confirm) return;
        ['zhichi_cart', 'zhichi_orders', 'zhichi_favs', 'zhichi_pending',
          'zhichi_shop_favs', 'zhichi_shop_msgs', 'zhichi_address', 'zhichi_history',
          'zhichi_reviews', 'zhichi_reviewed_orders', 'zhichi_msg_threads',
          'zhichi_aftersale', 'zhichi_shop_custom', 'zhichi_work_custom', 'zhichi_shop_apply',
          'zhichi_profile', 'zhichi_privacy'
        ].forEach((k) => storage.remove(k));
        // 同步全局
        const app = getApp();
        app.globalData.cart = [];
        const pages = getCurrentPages();
        pages.forEach((p) => { if (typeof p.onCartChanged === 'function') p.onCartChanged([]); });
        this.calcCache();
        wx.showToast({ title: '已清理', icon: 'success' });
      }
    });
  },

  // 个人资料 / 隐私设置（独立页面）
  editProfile() {
    wx.navigateTo({ url: '/pages/profile-edit/profile-edit' });
  },
  privacy() {
    wx.navigateTo({ url: '/pages/privacy/privacy' });
  },
  agreement() {
    wx.showModal({ title: '用户协议', content: '执瓷平台用户协议与匠人入驻协议详情。本原型为演示内容。', showCancel: false, confirmColor: '#B06550' });
  },
  about() {
    wx.showModal({
      title: '关于执瓷',
      content: '执瓷 v1.0.0\n景德镇陶瓷手作垂直电商 · 一口价闪购\n匠人认证 · 过程透明 · 七天退换',
      showCancel: false, confirmText: '知道了', confirmColor: '#B06550'
    });
  },
  logout() {
    wx.showModal({
      title: '退出登录', content: '退出后需要重新登录才能查看订单与收藏，确定退出吗？',
      confirmColor: '#C0392B',
      success: async (r) => {
        if (!r.confirm) return;
        // 先通知服务端吊销 token，再清本地：否则 token 仍可用，等于"假退出"
        await accountService.logout();
        wx.showToast({ title: '已退出', icon: 'none' });
        setTimeout(() => {
          wx.reLaunch({ url: '/pages/index/index' });
        }, 600);
      }
    });
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); }
});
