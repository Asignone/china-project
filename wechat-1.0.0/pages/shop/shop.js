// pages/shop/shop.js — 商家（匠人）店铺页
// 顶部：分享 / 留言 / 收藏；店铺头：头像+等级+简介+短视频；产品搜索；作品列表；留言板
// 店铺资料、作品、留言、收藏态由 shop.service / favorite.service 提供。
const shopService = require('../../services/shop.service');
const favoriteService = require('../../services/favorite.service');
const fmt = require('../../core/format');

Page({
  data: {
    statusBarHeight: 20,
    shop: null,
    allWorks: [],
    works: [],
    keyword: '',
    isFavShop: false,
    followed: false,
    messages: [],
    msgTotal: 0,
    msgInput: '',
    msgFocus: false,
    videoPlaying: false,
    fansText: '',
    shareTip: false
  },

  async onLoad(opts) {
    let info = {};
    try { info = (wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync()) || {}; } catch (e) { info = {}; }
    // service 只把「店家确实不存在」转成 null；401 / 403 / 超时 / 网络失败会原样抛出，
    // 这里必须接住并按真实原因提示，不能一律折叠成「店铺不存在」。
    let data;
    try {
      data = await shopService.detail(opts && opts.sid);
    } catch (e) {
      wx.showToast({ title: (e && e.message) || '店铺加载失败，请稍后重试', icon: 'none' });
      return;
    }
    if (!data) {
      wx.showToast({ title: '店铺不存在', icon: 'none' });
      return;
    }
    const shop = data.shop;
    this.setData({
      statusBarHeight: info.statusBarHeight || 20,
      shop,
      allWorks: data.works,
      works: data.works,
      fansText: data.fansText,
      isFavShop: data.isFavShop,
      followed: data.isFavShop,
      messages: data.messages,
      msgTotal: data.msgTotal
    });
    wx.setNavigationBarTitle && wx.setNavigationBarTitle({ title: shop.shopName });
  },

  async onShow() {
    if (!this.data.shop) return;
    const sid = this.data.shop.sid;
    const [isFav, messages] = await Promise.all([
      favoriteService.hasShop(sid),
      shopService.messages(sid)
    ]);
    this.setData({
      isFavShop: isFav,
      followed: isFav,
      messages: messages || [],
      msgTotal: (messages || []).length
    });
  },

  fansFmt(n) { return fmt.count(n); },

  /* ---------- 产品搜索 ---------- */
  onKeyword(e) {
    this.setData({ keyword: e.detail.value });
    this.filterWorks(e.detail.value);
  },
  clearKeyword() {
    this.setData({ keyword: '' });
    this.filterWorks('');
  },
  filterWorks(kw) {
    this.setData({ works: shopService.search(this.data.allWorks, kw) });
  },

  /* ---------- 顶部动作：分享 / 留言 / 收藏 ---------- */
  goBack() { wx.navigateBack({ fail: () => wx.switchTab({ url: '/pages/index/index' }) }); },

  // 留言：滚动到留言板并聚焦
  goMessage() {
    wx.pageScrollTo({ selector: '#msgBoard', duration: 300 });
    this.setData({ msgFocus: true });
  },
  onMsgInput(e) { this.setData({ msgInput: e.detail.value }); },
  async sendMsg() {
    const t = (this.data.msgInput || '').trim();
    if (!t) { wx.showToast({ title: '先写点什么吧', icon: 'none' }); return; }
    const list = await shopService.sendMessage(this.data.shop.sid, t);
    this.setData({ messages: list || [], msgInput: '', msgTotal: (list || []).length });
    wx.showToast({ title: '留言已发送', icon: 'success' });
  },

  // 收藏店铺
  async toggleShopFav() {
    let now;
    try {
      now = await favoriteService.toggleShop(this.data.shop);
    } catch (err) {
      return;   // 失败已提示，不弹"已收藏店铺"
    }
    this.setData({ isFavShop: now });
    wx.showToast({ title: now ? '已收藏店铺 ❤️' : '已取消收藏', icon: 'none' });
  },
  // 关注店铺 = 真实收藏接口（不再本地 +1 粉丝）
  async toggleFollow() {
    try {
      const now = await favoriteService.toggleShop(this.data.shop);
      this.setData({ followed: now, isFavShop: now });
      wx.showToast({ title: now ? '已关注店铺' : '已取消关注', icon: 'none' });
    } catch (err) {
      // 失败已由 favoriteService 提示，不刷新成"已关注"
    }
  },

  // 短视频
  toggleVideo() {
    const url = this.data.shop.video && this.data.shop.video.url;
    if (!url) { wx.showToast({ title: '短视频源待接入（示例位）', icon: 'none' }); return; }
    const ctx = wx.createVideoContext('shopVideo', this);
    if (this.data.videoPlaying) ctx.pause(); else ctx.play();
  },
  onVideoPlay() { this.setData({ videoPlaying: true }); },
  onVideoPause() { this.setData({ videoPlaying: false }); },

  goDetail(e) {
    const id = e.detail.id || e.currentTarget.dataset.id;
    wx.navigateTo({ url: `/pages/detail/detail?id=${id}` });
  },
  previewIntroImg(e) {
    wx.previewImage({ urls: this.data.shop.introImgs || [], current: e.currentTarget.dataset.src });
  },
  goFavs() { wx.navigateTo({ url: '/pages/favorites/favorites?tab=shop' }); },

  onShareAppMessage() {
    const s = this.data.shop;
    if (!s) return { title: '执瓷 · 手作陶瓷' };
    return {
      title: `${s.shopName} · ${s.city} · 手作陶瓷店铺`,
      path: `/pages/shop/shop?sid=${s.sid}`,
      imageUrl: (s.video && s.video.poster) || ''
    };
  },
  onShareTimeline() {
    const s = this.data.shop;
    if (!s) return { title: '执瓷 · 手作陶瓷' };
    return { title: `${s.shopName} · 执瓷手作店铺`, query: `sid=${s.sid}`, imageUrl: (s.video && s.video.poster) || '' };
  }
});
