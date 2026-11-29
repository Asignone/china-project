// pages/favorites/favorites.js — 我的收藏（作品 / 店铺）+ 相似推荐
// 收藏列表、最新快照合并与推荐位计算都在 favorite.service 内完成。
const favoriteService = require('../../services/favorite.service');

Page({
  data: {
    tab: 'work',         // work | shop
    list: [],            // 收藏的作品
    shopList: [],        // 收藏的店铺
    recWorks: [],        // 相似作品推荐
    recShops: [],        // 店铺推荐
    selectMode: false,   // 管理模式（多选删除）
    checked: {}          // {id: true}
  },

  onLoad(opts) {
    if (opts && opts.tab === 'shop') this.setData({ tab: 'shop' });
  },
  async onShow() {
    await this.load();
  },

  async load() {
    const data = await favoriteService.overview();
    this.setData({
      list: data.works,
      shopList: data.shops,
      recWorks: data.recWorks,
      recShops: data.recShops
    });
  },

  switchTab(e) {
    const tab = e.currentTarget.dataset.tab;
    if (tab === this.data.tab) return;
    this.setData({ tab, selectMode: false, checked: {} });
  },

  goDetail(e) {
    const id = e.detail.id;
    if (this.data.selectMode) {
      const checked = Object.assign({}, this.data.checked);
      if (checked[id]) delete checked[id]; else checked[id] = true;
      this.setData({ checked });
      return;
    }
    wx.navigateTo({ url: `/pages/detail/detail?id=${id}` });
  },

  // 单件取消收藏
  unFav(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '取消收藏', content: '确定不再收藏这件作品吗？',
      confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        try {
          await favoriteService.removeWork(id);
        } catch (err) {
          return;   // 失败已提示，不弹"已取消收藏"
        }
        await this.load();
        wx.showToast({ title: '已取消收藏', icon: 'none' });
      }
    });
  },

  // —— 店铺收藏 ——
  goShop(e) {
    const sid = e.currentTarget.dataset.sid;
    wx.navigateTo({ url: `/pages/shop/shop?sid=${sid}` });
  },
  unFavShop(e) {
    const sid = e.currentTarget.dataset.sid;
    wx.showModal({
      title: '取消收藏店铺', content: '确定不再收藏这家店铺吗？',
      confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        try {
          await favoriteService.removeShop(sid);
        } catch (err) {
          return;
        }
        await this.load();
        wx.showToast({ title: '已取消收藏', icon: 'none' });
      }
    });
  },

  // —— 管理模式 ——
  toggleMode() {
    this.setData({ selectMode: !this.data.selectMode, checked: {} });
  },
  tapSelect(e) {
    const id = e.currentTarget.dataset.id;
    const checked = Object.assign({}, this.data.checked);
    if (checked[id]) delete checked[id]; else checked[id] = true;
    this.setData({ checked });
  },
  isChecked(id) {
    return !!this.data.checked[id];
  },
  // 删除选中的收藏
  deleteChecked() {
    const ids = Object.keys(this.data.checked);
    if (!ids.length) {
      wx.showToast({ title: '请先勾选作品', icon: 'none' });
      return;
    }
    wx.showModal({
      title: '批量取消收藏', content: `将取消收藏 ${ids.length} 件作品`,
      confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        try {
          await favoriteService.removeWorks(ids);
        } catch (err) {
          await this.load();   // 部分失败也要回到真实列表，不能停在"看起来都删掉了"
          return;
        }
        this.setData({ selectMode: false, checked: {} });
        await this.load();
        wx.showToast({ title: '已移除', icon: 'success' });
      }
    });
  },

  goMarket() { wx.switchTab({ url: '/pages/category/category' }); },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); },

  /* ---------- 推荐位 ---------- */
  goRecWork(e) {
    const id = e.detail.id || e.currentTarget.dataset.id;
    wx.navigateTo({ url: `/pages/detail/detail?id=${id}` });
  },
  goRecShop(e) {
    const sid = e.currentTarget.dataset.sid;
    wx.navigateTo({ url: `/pages/shop/shop?sid=${sid}` });
  }
});
