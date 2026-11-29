const storage = require('../../core/storage');
// pages/checkout/checkout.js — 订单确认 + 支付（一口价闪购）
// 金额由服务端计价，支付结果以回读订单真实状态为准；非生产走 mock 支付，生产明确提示接入中。
// 金额计算、券可用性校验、核销与清购物车全部由 checkout.service 完成。
const checkoutService = require('../../services/checkout.service');
const addressService = require('../../services/address.service');
const account = require('../../services/account.service');

Page({
  data: {
    items: [],
    total: 0,
    count: 0,
    address: '',
    addressName: '',
    note: '',
    paying: false,

    // 优惠券
    usableCoupons: [],     // 当前可用券（按减免额排序）
    couponHint: '',        // 被门槛/商家范围挡掉的券提示
    selectedCoupon: null,  // {id, _face, _discount, _name, ...}
    discount: 0,           // 减免金额
    finalTotal: 0          // 实付
  },

  async onLoad(opts) {
    const presetId = (opts && opts.coupon) || '';
    const preview = await checkoutService.preview();
    this.setData({
      items: preview.items,
      total: preview.total,
      count: preview.count,
      address: preview.addressText,
      addressName: preview.addressName,
      selectedCoupon: null,
      discount: 0,
      finalTotal: preview.total
    });
    this.ready = true; // 首屏数据就绪后，onShow 才允许重算券
    await this.refreshCoupons(presetId);
  },

  async onShow() {
    await this.loadDefaultAddress();
    // onLoad 是异步的，首帧 onShow 可能先到：此时商品还没就绪，交给 onLoad 收尾
    if (!this.ready) return;
    // 检查是否在优惠券页选了一张券
    const pending = storage.get('zhichi_pending_coupon');
    if (pending && pending.cid !== (this.data.selectedCoupon && this.data.selectedCoupon.id)) {
      storage.remove('zhichi_pending_coupon');
      await this.refreshCoupons(pending.cid);
    } else {
      await this.refreshCoupons((this.data.selectedCoupon && this.data.selectedCoupon.id) || '');
    }
  },

  async loadDefaultAddress() {
    const a = await addressService.getDefault();
    this.setData({
      address: addressService.text(a),
      addressName: (a && a.name) || ''
    });
  },

  // 计算当前可用券 + 选中的减免（服务端规则：平台门槛 + 匠人接受范围）
  async refreshCoupons(selectedId) {
    const plan = await checkoutService.couponPlan(this.data.items, this.data.total, selectedId);
    this.setData({
      usableCoupons: plan.usableCoupons,
      couponHint: plan.couponHint,
      selectedCoupon: plan.selectedCoupon,
      discount: plan.discount,
      finalTotal: plan.finalTotal
    });
  },

  pickCoupon() {
    // 跳到优惠券页（带 source 参数），用户点选后回到本结算页
    const cur = (this.data.selectedCoupon && this.data.selectedCoupon.id) || '';
    storage.set('zhichi_pending_coupon', { cid: '' }); // 清掉旧
    wx.navigateTo({ url: `/pages/coupons/coupons?tab=unused&from=checkout&cur=${cur}` });
  },

  // 优惠券页选择后回写（用 storage 中转 + onShow 兜底）
  selectCoupon(e) {
    const id = e.currentTarget.dataset.id;
    this.refreshCoupons(id);
  },

  clearCoupon() {
    this.refreshCoupons('');
  },

  async chooseAddress() {
    const list = await addressService.list();
    if (!list.length) {
      wx.showModal({
        title: '还没有收货地址',
        content: '先去添加一个收货地址吧',
        confirmText: '去添加', confirmColor: '#B06550',
        success: (r) => { if (r.confirm) wx.navigateTo({ url: '/pages/address/address' }); }
      });
      return;
    }
    wx.showActionSheet({
      itemList: list.map((a) => `${a.name} ${a.phone}｜${addressService.line(a)}`),
      success: (r) => {
        const a = list[r.tapIndex];
        this.setData({ address: addressService.text(a), addressName: a.name });
      }
    });
  },
  onNote(e) { this.setData({ note: e.detail.value }); },

  // 提交订单 → 支付（结果以服务端订单真实状态为准）
  async submit() {
    if (this.data.paying) return;
    // 下单需登录（登录后订单才能归属到账号）
    if (!(await account.isLogin())) {
      wx.showModal({
        title: '需要登录',
        content: '登录后才能提交订单，是否现在登录？',
        confirmText: '去登录',
        success: (r) => {
          if (r.confirm) wx.navigateTo({ url: '/pages/login/login?redirect=/pages/checkout/checkout' });
        }
      });
      return;
    }
    if (!this.data.address) {
      wx.showToast({ title: '请选择收货地址', icon: 'none' });
      return;
    }

    this.setData({ paying: true });
    wx.showLoading({ title: '提交订单…', mask: true });

    const res = await checkoutService.submit({
      items: this.data.items,
      note: this.data.note,
      coupon: this.data.selectedCoupon
    });
    if (!res.ok) {
      wx.hideLoading();
      this.setData({ paying: false });
      wx.showToast({ title: res.reason || '下单失败', icon: 'none' });
      return;
    }

    // 下单成功（unpaid）后走支付；非生产 mock-pay，生产明确提示不可用，绝不伪造支付成功
    wx.showLoading({ title: '拉起支付…', mask: true });
    const payRes = await checkoutService.pay(res.order.orderNo);
    wx.hideLoading();
    this.setData({ paying: false });

    if (!payRes.ok) {
      wx.showToast({ title: payRes.reason || '支付未完成', icon: 'none' });
      // 订单已保存为 unpaid，跳订单页让用户后续处理（去支付/取消）
      setTimeout(() => {
        wx.redirectTo({ url: `/pages/orders/orders?focus=${res.order.orderNo}` });
      }, 900);
      return;
    }
    wx.showToast({ title: '支付成功', icon: 'success' });
    setTimeout(() => {
      wx.redirectTo({ url: `/pages/orders/orders?focus=${res.order.orderNo}` });
    }, 900);
  }
});
