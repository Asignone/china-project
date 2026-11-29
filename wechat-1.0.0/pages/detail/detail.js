// pages/detail/detail.js — 作品详情（一口价闪购）
// 分类维度：场景 / 装饰工艺 / 材质与烧成 / 产区窑口
// 页面只做渲染：作品本体、评价统计、店铺、收藏态、购物车角标由 work.service 聚合返回。
const workService = require('../../services/work.service');
const cartService = require('../../services/cart.service');
const favoriteService = require('../../services/favorite.service');

Page({
  data: {
    w: null,
    levelText: '',
    qty: 1,
    gallery: [],
    activeImgs: [],
    reviews: [],          // 当前展示的评价
    allReviews: [],       // 全部评价
    showAllReviews: false,
    revCount: 0,
    revStars: '5.0',
    revRate: '100',
    revDist: [],
    cartCount: 0,
    isFav: false,
    favCount: 0,
    // 商家自定义（作品短视频 / 介绍图）
    workVideo: null,
    workImgs: []
  },

  async onLoad(opts) {
    // catalog.byId 只把「不存在 / 已下架」转成 null；401 / 403 / 超时 / 网络失败会原样抛出，
    // 这里必须接住并按真实原因提示，不能一律折叠成「作品不存在或已下架」。
    let detail;
    try {
      detail = await workService.detail(opts && opts.id);
    } catch (e) {
      wx.showToast({ title: (e && e.message) || '作品加载失败，请稍后重试', icon: 'none' });
      return;
    }
    if (!detail) {
      wx.showToast({ title: '作品不存在或已下架', icon: 'none' });
      return;
    }
    this.setData({
      w: detail.work,
      qty: 1,
      levelText: detail.levelText,
      gallery: detail.gallery,
      activeImgs: detail.gallery,
      allReviews: detail.reviews.all,
      reviews: detail.reviews.page,
      revCount: detail.reviews.count,
      revStars: detail.reviews.stars,
      revRate: detail.reviews.rate,
      revDist: detail.reviews.dist,
      isFav: detail.isFav,
      favCount: detail.favCount,
      cartCount: detail.cartCount,
      sceneText: detail.sceneText,
      craftName: detail.craftName,
      craftCheck: detail.craftCheck,
      regionRow: detail.regionRow,
      materialRows: detail.materialRows,
      shop: detail.shop,
      shopWorkCount: detail.shopWorkCount,
      workVideo: detail.workVideo,
      workImgs: detail.workImgs
    });

    // 记录浏览足迹（隐私开关在 history.service 内部判断）
    workService.track(detail.work);
  },

  // 进店：跳转商家店铺页
  goShop() {
    const shop = this.data.shop;
    if (!shop) { wx.showToast({ title: '店铺信息准备中', icon: 'none' }); return; }
    wx.navigateTo({ url: `/pages/shop/shop?sid=${shop.sid}` });
  },

  async onShow() {
    const cartCount = await cartService.count();
    this.setData({
      cartCount,
      isFav: this.data.w ? await favoriteService.hasWork(this.data.w.id) : false,
      favCount: await favoriteService.count()
    });
  },

  // 查看全部评价 / 收起
  toggleAllReviews() {
    const showAll = !this.data.showAllReviews;
    this.setData({
      showAllReviews: showAll,
      reviews: showAll ? this.data.allReviews : this.data.allReviews.slice(0, 3)
    });
  },

  // 收藏 / 取消收藏
  async toggleFav() {
    const w = this.data.w;
    if (!w) return;
    let nowFav;
    try {
      nowFav = await favoriteService.toggleWork(w.id);
    } catch (err) {
      return;   // 失败已提示，不能把 isFav 改成本地猜测值
    }
    this.setData({ isFav: nowFav, favCount: await favoriteService.count() });
    if (nowFav) wx.showToast({ title: '已收藏 ❤️', icon: 'none' });
    else wx.showToast({ title: '已取消收藏', icon: 'none' });
  },

  goFavs() { wx.navigateTo({ url: '/pages/favorites/favorites' }); },

  onCartChanged(cart) {
    this.setData({ cartCount: (cart || []).reduce((s, i) => s + i.count, 0) });
  },

  changeQty(e) {
    const d = Number(e.currentTarget.dataset.d);
    let qty = this.data.qty + d;
    if (qty < 1) qty = 1;
    if (qty > 20) qty = 20;
    this.setData({ qty });
  },
  preview(e) {
    const cur = e.currentTarget.dataset.src;
    wx.previewImage({ urls: this.data.gallery, current: cur });
  },

  // 作品短视频（商家自主上传，10 秒）
  playWorkVideo() {
    const v = this.data.workVideo;
    if (!v || !v.url) { wx.showToast({ title: '作品短视频待商家上传', icon: 'none' }); return; }
    wx.previewMedia ? wx.previewMedia({ sources: [{ url: v.url, type: 'video' }] }) : wx.previewImage({ urls: [v.poster || v.url] });
  },

  async addCart() {
    const { w, qty } = this.data;
    try {
      await cartService.add({
        id: w.id,
        title: w.title,
        price: w.price,
        cover: w.cover,
        hue: w.hue,
        level: w.level,
        artisan: w.artisan.name
      }, qty);
    } catch (err) {
      return;   // 失败已由 service 提示（如库存不足 / 未登录），不弹"已加入购物车"
    }
    wx.showToast({ title: '已加入购物车', icon: 'success' });
  },

  async buyNow() {
    const { w, qty } = this.data;
    try {
      await cartService.add({
        id: w.id,
        title: w.title,
        price: w.price,
        cover: w.cover,
        hue: w.hue,
        level: w.level,
        artisan: w.artisan.name
      }, qty);
    } catch (err) {
      return;   // 加购失败就不进入结算，避免用空车下单
    }
    wx.navigateTo({ url: '/pages/checkout/checkout?mode=buy' });
  },

  goCart() { wx.switchTab({ url: '/pages/cart/cart' }); },
  onShareAppMessage() {
    const { w } = this.data;
    if (!w) return { title: '执瓷 · 手作陶瓷' };
    return { title: `${w.title} · ¥${w.price}`, path: `/pages/detail/detail?id=${w.id}` };
  }
});
