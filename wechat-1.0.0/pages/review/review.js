// pages/review/review.js — 评价作品（星级 / 标签 / 图文 / 匿名 / 追加评价）
const orderService = require('../../services/order.service');
const reviewService = require('../../services/review.service');

const STAR_TEXT = ['', '很差', '一般', '还行', '满意', '非常满意'];

Page({
  data: {
    orderNo: '',
    products: [],
    stars: 5,
    starText: '非常满意',
    presetTags: ['釉色正', '做工细', '包装好', '发货快', '手感好', '有质感', '无破损', '性价比高'],
    activeTags: [],
    text: '',
    imgs: [],
    anon: true,
    appendMode: false,
    submitting: false
  },

  async onLoad(opts) {
    const orderNo = opts.orderNo || '';
    const order = await orderService.get(orderNo);
    this.setData({
      orderNo,
      products: order ? order.products : [],
      appendMode: opts.append === '1'
    });
  },

  setStars(e) {
    const s = Number(e.currentTarget.dataset.s);
    this.setData({ stars: s, starText: STAR_TEXT[s] || '' });
  },
  toggleTag(e) {
    const t = e.currentTarget.dataset.t;
    const a = this.data.activeTags.slice();
    const i = a.indexOf(t);
    if (i > -1) a.splice(i, 1); else a.push(t);
    this.setData({ activeTags: a });
  },
  onText(e) { this.setData({ text: e.detail.value }); },

  chooseImgs() {
    const left = 9 - this.data.imgs.length;
    if (left <= 0) { wx.showToast({ title: '最多 9 张', icon: 'none' }); return; }
    wx.chooseMedia({
      count: left, mediaType: ['image'], sourceType: ['album', 'camera'], sizeType: ['compressed'],
      success: (res) => {
        const imgs = this.data.imgs.concat(res.tempFiles.map((f) => f.tempFilePath));
        this.setData({ imgs });
      }
    });
  },
  removeImg(e) {
    const i = Number(e.currentTarget.dataset.i);
    const imgs = this.data.imgs.slice();
    imgs.splice(i, 1);
    this.setData({ imgs });
  },
  previewImg(e) {
    wx.previewImage({ urls: this.data.imgs, current: e.currentTarget.dataset.src });
  },
  toggleAnon() { this.setData({ anon: !this.data.anon }); },

  async submit() {
    if (this.data.submitting) return;
    if (!this.data.text.trim()) { wx.showToast({ title: '写点使用感受吧', icon: 'none' }); return; }
    this.setData({ submitting: true });

    // 评价图先上传（scope=review），拿 objectKey 再提交；后端校验 key 归属与 scope
    const imgs = this.data.imgs || [];
    let keys = [];
    if (imgs.length) {
      try {
        keys = await reviewService.uploadImages(imgs);
      } catch (e) {
        this.setData({ submitting: false });
        wx.showToast({ title: '图片上传失败，请重试', icon: 'none' });
        return;
      }
    }

    const wid = this.data.products[0] && this.data.products[0].id;
    let ok = false;
    if (wid && this.data.orderNo) {
      ok = await reviewService.add(wid, {
        order_no: this.data.orderNo,
        anon: this.data.anon,
        stars: this.data.stars,
        text: this.data.text.trim(),
        imgs: keys,
        append: this.data.appendMode ? '（追加）' : '',
        tags: this.data.activeTags
      });
    }

    this.setData({ submitting: false });
    if (!ok) { wx.showToast({ title: '评价提交失败，请重试', icon: 'none' }); return; }
    wx.showToast({ title: '评价已发布', icon: 'success' });
    setTimeout(() => wx.navigateBack(), 900);
  }
});
