// pages/aftersale/aftersale.js — 退换货 / 售后申请与进度
// 售后单的创建与订单状态回写由 aftersale.service / order.service 完成。
const orderService = require('../../services/order.service');
const aftersaleService = require('../../services/aftersale.service');

const TYPES = [
  { k: 'refundOnly', n: '仅退款', d: '未收到货，或无需退回商品' },
  { k: 'returnRefund', n: '退货退款', d: '已收到货，退回商品并退款' },
  { k: 'exchange', n: '换货', d: '换一件同款或等价的陶瓷作品' }
];

Page({
  data: {
    mode: 'create',          // create | detail
    order: null,
    record: null,
    progress: [],
    types: TYPES,
    type: 'returnRefund',
    reasons: [],
    reason: '',
    desc: '',
    imgs: [],
    amount: 0,
    refundText: '原路退回',
    submitting: false
  },

  async onLoad(opts) {
    // 查看已有售后进度
    if (opts.no) {
      const record = await aftersaleService.getOne(opts.no);
      const order = record ? await orderService.get(record.orderNo) : null;
      this.setData({ mode: 'detail', record, order, progress: this.progressOf(record) });
      wx.setNavigationBarTitle && wx.setNavigationBarTitle({ title: '售后详情' });
      return;
    }
    const order = await orderService.get(opts.orderNo);
    this.setData({
      order,
      amount: order ? order.amount : 0,
      reasons: aftersaleService.REASONS[this.data.type],
      refundText: aftersaleService.METHODS[this.data.type]
    });
  },

  // 售后进度节点
  progressOf(record) {
    if (!record) return [];
    const seq = ['pending', 'agreed', 'inspecting', 'refunding', 'done'];
    const cur = seq.indexOf(record.status);
    const nodes = [
      { k: 'pending', t: '提交售后申请', d: '等待商家处理' },
      { k: 'agreed', t: '商家同意', d: '寄回商品或等待上门取件' },
      { k: 'inspecting', t: '平台验货', d: '确认商品状态' },
      { k: 'refunding', t: '退款 / 换新', d: '款项原路退回或补发' },
      { k: 'done', t: '售后完成', d: '感谢你的理解与支持' }
    ];
    return nodes.map((n, i) => Object.assign({}, n, { done: cur >= i, current: cur === i }));
  },

  pickType(e) {
    const k = e.currentTarget.dataset.k;
    this.setData({
      type: k,
      reasons: aftersaleService.REASONS[k],
      reason: '',
      refundText: aftersaleService.METHODS[k]
    });
  },
  pickReason(e) { this.setData({ reason: e.currentTarget.dataset.r }); },
  onDesc(e) { this.setData({ desc: e.detail.value }); },

  chooseImgs() {
    const left = 6 - this.data.imgs.length;
    if (left <= 0) { wx.showToast({ title: '最多 6 张', icon: 'none' }); return; }
    wx.chooseMedia({
      count: left, mediaType: ['image'], sourceType: ['album', 'camera'], sizeType: ['compressed'],
      success: (res) => this.setData({ imgs: this.data.imgs.concat(res.tempFiles.map((f) => f.tempFilePath)) })
    });
  },
  removeImg(e) {
    const i = Number(e.currentTarget.dataset.i);
    const imgs = this.data.imgs.slice();
    imgs.splice(i, 1);
    this.setData({ imgs });
  },
  previewImg(e) { wx.previewImage({ urls: this.data.imgs, current: e.currentTarget.dataset.src }); },

  async submit() {
    if (this.data.submitting) return;
    if (!this.data.reason) { wx.showToast({ title: '请选择售后原因', icon: 'none' }); return; }
    this.setData({ submitting: true });

    // 凭证先上传（scope=aftersale），拿 objectKey 再提交；后端校验 key 归属
    const imgs = this.data.imgs || [];
    let keys = [];
    if (imgs.length) {
      try {
        keys = await aftersaleService.uploadImages(imgs);
      } catch (e) {
        this.setData({ submitting: false });
        wx.showToast({ title: '凭证上传失败，请重试', icon: 'none' });
        return;
      }
    }

    const { order, type, reason, desc, amount } = this.data;
    // 只传后端白名单字段，不再传 typeText/refundText（后端会据此回填展示文案）
    const record = await aftersaleService.create(order ? order.orderNo : '', {
      type, reason, desc, imgs: keys, amount
    });

    this.setData({ submitting: false });
    if (!record) { wx.showToast({ title: '提交失败，请重试', icon: 'none' }); return; }
    wx.showToast({ title: '售后申请已提交', icon: 'success' });
    setTimeout(() => {
      wx.redirectTo({ url: `/pages/aftersale/aftersale?no=${record.no}` });
    }, 900);
  },

  // 催办 / 联系商家
  urge() {
    wx.showToast({ title: '已提醒商家尽快处理', icon: 'none' });
  },
  goShop() {
    wx.showToast({ title: '可在"我的-接单消息"联系商家', icon: 'none' });
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); }
});
