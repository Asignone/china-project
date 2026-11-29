// pages/orders/orders.js — 订单列表：按状态查看（含物流 / 评价 / 售后入口）
// 状态只用库值（F-01）；买家视图：待付款可取消/支付，待收货可确认，已完成可评价。
const orderService = require('../../services/order.service');

const TABS = [
  { key: 'all', name: '全部' },
  { key: 'unpaid', name: '待付款' },
  { key: 'paid', name: '待发货' },
  { key: 'shipped', name: '待收货' },
  { key: 'completed', name: '已完成' },
  { key: 'refunding', name: '售后' }
];

Page({
  data: {
    tabs: TABS,
    active: 'all',
    orders: [],
    emptyMsg: '暂无相关订单'
  },

  onLoad(opts) {
    if (opts.tab) this.setData({ active: opts.tab });
    if (opts.focus) this.focusNo = opts.focus;
  },
  async onShow() {
    await this.filter();
    if (this.focusNo) {
      this.focusNo = null;
      setTimeout(() => wx.showToast({ title: '订单已提交，等待发货', icon: 'none' }), 300);
    }
  },
  async onPullDownRefresh() {
    await this.filter();
    wx.stopPullDownRefresh();
  },

  async switchTab(e) {
    this.setData({ active: e.currentTarget.dataset.k });
    await this.filter();
  },

  async filter() {
    const orders = await orderService.list({ status: this.data.active });
    this.setData({ orders });
  },

  /* ---------- 物流 ---------- */
  goLogistics(e) {
    wx.navigateTo({ url: `/pages/logistics/logistics?orderNo=${e.currentTarget.dataset.no}` });
  },

  /* ---------- 订单操作（买家） ---------- */
  async onStatusAction(e) {
    const orderNo = e.currentTarget.dataset.no;
    const o = await orderService.get(orderNo);
    if (!o) return;
    if (o.status === 'shipped') {
      wx.showModal({
        title: '确认收货', content: '确认已收到作品？确认后 7 天平台将放款给商家。',
        confirmColor: '#B06550',
        success: async (r) => {
          if (!r.confirm) return;
          await orderService.updateStatus(orderNo, 'completed');
          wx.showToast({ title: '已确认收货', icon: 'success' });
          await this.filter();
        }
      });
    }
  },

  /* ---------- 取消订单（买家，仅待付款） ---------- */
  async cancelOrder(e) {
    const orderNo = e.currentTarget.dataset.no;
    wx.showModal({
      title: '取消订单', content: '确定取消该订单？',
      confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        await orderService.updateStatus(orderNo, 'cancelled');
        wx.showToast({ title: '已取消', icon: 'none' });
        await this.filter();
      }
    });
  },

  /* ---------- 去支付（买家，仅待付款） ---------- */
  async payOrder(e) {
    const orderNo = e.currentTarget.dataset.no;
    const checkoutService = require('../../services/checkout.service');
    wx.showLoading({ title: '拉起支付…', mask: true });
    const res = await checkoutService.pay(orderNo);
    wx.hideLoading();
    if (!res.ok) {
      wx.showToast({ title: res.reason || '支付未完成', icon: 'none' });
      return;
    }
    wx.showToast({ title: '支付成功', icon: 'success' });
    await this.filter();
  },

  /* ---------- 评价作品 ---------- */
  goReview(e) {
    wx.navigateTo({ url: `/pages/review/review?orderNo=${e.currentTarget.dataset.no}` });
  },
  goAppendReview(e) {
    wx.navigateTo({ url: `/pages/review/review?orderNo=${e.currentTarget.dataset.no}&append=1` });
  },

  /* ---------- 售后 ---------- */
  applyAfterSale(e) {
    wx.navigateTo({ url: `/pages/aftersale/aftersale?orderNo=${e.currentTarget.dataset.no}` });
  },
  goAfterSaleDetail(e) {
    const no = e.currentTarget.dataset.asno;
    if (no) { wx.navigateTo({ url: `/pages/aftersale/aftersale?no=${no}` }); return; }
    wx.navigateTo({ url: `/pages/aftersale/aftersale?orderNo=${e.currentTarget.dataset.no}` });
  },

  goHome() { wx.switchTab({ url: '/pages/index/index' }); }
});
