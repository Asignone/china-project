// pages/history/history.js — 浏览足迹（按今天 / 昨天 / 更早分组）
const historyService = require('../../services/history.service');

Page({
  data: {
    groups: [],
    total: 0
  },

  async onShow() { await this.load(); },

  async load() {
    const [groups, total] = await Promise.all([
      historyService.grouped(),
      historyService.count()
    ]);
    this.setData({ groups, total });
  },

  goDetail(e) {
    wx.navigateTo({ url: `/pages/detail/detail?id=${e.currentTarget.dataset.id}` });
  },
  async removeOne(e) {
    await historyService.remove(e.currentTarget.dataset.id);
    await this.load();
  },
  clearAll() {
    wx.showModal({
      title: '清空浏览足迹', content: '确定清空全部浏览记录吗？', confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        await historyService.clear();
        await this.load();
        wx.showToast({ title: '已清空', icon: 'none' });
      }
    });
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); }
});
