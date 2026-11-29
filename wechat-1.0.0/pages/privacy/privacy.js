const storage = require('../../core/storage');
// pages/privacy/privacy.js — 隐私设置
const historyService = require('../../services/history.service');

const KEY = 'zhichi_privacy';
const DEFAULTS = {
  personalizedRec: true,   // 个性化推荐
  strangersSeeFavs: false, // 陌生人可见我的收藏
  trackHistory: true,      // 浏览足迹记录
  personalizedAds: false   // 个性化广告
};

Page({
  data: {
    p: DEFAULTS
  },

  onLoad() {
    const saved = storage.get(KEY) || {};
    this.setData({ p: Object.assign({}, DEFAULTS, saved) });
  },

  save(p) {
    storage.set(KEY, p);
  },

  onSwitch(e) {
    const k = e.currentTarget.dataset.k;
    const p = Object.assign({}, this.data.p, { [k]: e.detail.value });
    this.setData({ p });
    this.save(p);
    // 关闭足迹记录时提示
    if (k === 'trackHistory' && e.detail.value === false) {
      wx.showToast({ title: '已停止记录浏览足迹', icon: 'none' });
    }
  },

  clearHistory() {
    wx.showModal({
      title: '清空浏览足迹',
      content: '将删除本机记录的全部浏览足迹，无法恢复。确定清空吗？',
      confirmColor: '#C0392B',
      success: async (r) => {
        if (!r.confirm) return;
        await historyService.clear();
        wx.showToast({ title: '已清空', icon: 'success' });
      }
    });
  },

  openAgreement() {
    wx.showModal({
      title: '用户协议与隐私政策',
      content: '执瓷遵循《个人信息保护法》：收货地址仅用于订单履约；评价、收藏、浏览足迹按你的隐私设置处理。',
      showCancel: false, confirmText: '知道了', confirmColor: '#B06550'
    });
  },

  deactivate() {
    wx.showModal({
      title: '注销账号',
      content: '账号注销功能暂未开放。如需删除账号或数据，请联系平台客服。',
      showCancel: false, confirmText: '知道了', confirmColor: '#B06550'
    });
  }
});
