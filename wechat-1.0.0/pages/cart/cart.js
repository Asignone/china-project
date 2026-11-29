// pages/cart/cart.js — 购物车管理 + 相似商品推荐
// 购物车的读写与全局同步（app.setCart → onCartChanged）全部由 cart.service 负责。
const cartService = require('../../services/cart.service');
const recommend = require('../../services/recommend.service');
const navbar = require('../../utils/navbar');

Page({
  data: {
    items: [],
    allChecked: true,
    count: 0,
    total: 0,
    recommend: [],

    // 顶部标题栏安全区（与微信胶囊按钮同栏居中）
    navStyle: ''
  },

  onLoad() {
    navbar.sync(this);
  },

  async onShow() {
    navbar.sync(this);
    await this.refresh();
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setData({ selected: 2 });
    }
  },
  onCartChanged() { this.refresh(); },

  async refresh() {
    const items = await cartService.get();
    const summary = cartService.summary(items);
    // 相似推荐要的是「作品 id」：远程购物车行的 id 是行主键，作品 id 在 productId 上
    const ids = items.map((i) => i.productId || i.id);
    const recList = await recommend.similar({ baseIds: ids, excludeIds: ids, limit: 6 });
    this.setData({
      items,
      allChecked: summary.allChecked,
      count: summary.checkedCount,
      total: summary.total,
      recommend: recList
    });
  },

  // 写操作统一：失败由 service 提示并抛出，这里只负责刷新列表（不弹成功提示）
  async toggleOne(e) {
    const id = e.currentTarget.dataset.id;
    try { await cartService.toggle(id); } catch (err) { /* 已提示 */ }
    await this.refresh();
  },
  async toggleAll() {
    try { await cartService.toggleAll(!this.data.allChecked); } catch (err) { /* 已提示 */ }
    await this.refresh();
  },
  async changeQty(e) {
    const { id, d } = e.currentTarget.dataset;
    const items = await cartService.get();
    const it = items.find((i) => String(i.id) === String(id));
    if (!it) return;
    const next = Number(it.count) + Number(d);
    if (next < 1) { await this.remove(id); return; }
    try { await cartService.patch(id, { count: next }); } catch (err) { /* 已提示 */ }
    await this.refresh();
  },
  async remove(id) {
    try { await cartService.remove(id); } catch (err) { /* 已提示 */ }
    await this.refresh();
  },
  onRemove(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '移除作品', content: '确定从购物车移除吗？',
      confirmColor: '#B06550',
      success: (r) => { if (r.confirm) this.remove(id); }
    });
  },
  goDetail(e) {
    const id = e.currentTarget.dataset.pid;
    if (!id) return;
    wx.navigateTo({ url: `/pages/detail/detail?id=${id}` });
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); },
  goMarket() { wx.switchTab({ url: '/pages/category/category' }); },
  async addRec(e) {
    const id = e.currentTarget.dataset.id;
    const w = this.data.recommend.find((x) => String(x.id) === String(id));
    if (!w) return;
    try {
      await cartService.add(w, 1);
    } catch (err) {
      return;   // service 已提示失败原因，不再弹"已加入购物车"
    }
    wx.showToast({ title: '已加入购物车', icon: 'none' });
    await this.refresh();
  },

  checkout() {
    if (!this.data.count) {
      wx.showToast({ title: '请先勾选作品', icon: 'none' });
      return;
    }
    wx.navigateTo({ url: '/pages/checkout/checkout' });
  }
});
