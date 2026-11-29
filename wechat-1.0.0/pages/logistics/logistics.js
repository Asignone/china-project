// pages/logistics/logistics.js — 物流详情（轨迹时间轴）
// 订单 + 轨迹由 logistics.service 一次返回。
const logisticsService = require('../../services/logistics.service');

Page({
  data: { order: null, info: null },

  async onLoad(opts) {
    const data = await logisticsService.detail(opts.orderNo);
    this.setData({ order: data.order, info: data.info });
  },

  copyNo() {
    wx.setClipboardData({
      data: this.data.info.no,
      success: () => wx.showToast({ title: '运单号已复制', icon: 'none' })
    });
  },
  callTel() {
    wx.makePhoneCall({
      phoneNumber: this.data.info.tel,
      fail: () => wx.showToast({ title: '客服电话 ' + this.data.info.tel, icon: 'none' })
    });
  },
  goAftersale() {
    wx.navigateTo({ url: `/pages/aftersale/aftersale?orderNo=${this.data.order.orderNo}` });
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); }
});
