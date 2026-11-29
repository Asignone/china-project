const storage = require('../../core/storage');
// pages/index/index.js — 首页：搜索 + Hero 分屏卡片 + 匠人故事 + 推荐作品
// 页面职责：只做渲染与跳转；数据来自 home.service（Hero 投放 / 推荐位 / 匠人故事）
const { heroCards: STATIC_HERO } = require('../../data/products');
const homeService = require('../../services/home.service');
const account = require('../../services/account.service');
const navbar = require('../../utils/navbar');

const { STORY_QUOTES } = require('../../data/stories');

Page({
  data: {
    user: null,
    heroCards: STATIC_HERO,
    isLogin: false,

    // 顶部搜索框的实际输入值（真实 <input>，见 index.wxml 注释）
    searchDraft: '',

    // 顶部标题栏安全区（与微信胶囊按钮同栏居中）
    navStyle: '',

    // 匠人故事
    stories: [],

    // 推荐作品
    list: [],
    total: 0
  },

  onLoad() {
    navbar.sync(this);
    // 首屏数据统一在 onShow 里加载，避免 onLoad / onShow 重复请求与重复曝光打点
  },

  async onShow() {
    navbar.sync(this);
    const user = account.user() || { nickname: '景德镇匠人 · 阿瓷', avatarText: '瓷' };
    const isLogin = await account.isLogin();
    this.setData({ user, isLogin });
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setData({ selected: 0 });
    }
    // 离开 / 返回时刷新，让广告位上下架与推荐位权重自然反映到前台
    await this.loadHome();
  },

  async loadHome() {
    const data = await homeService.load(STATIC_HERO);
    const stories = (data.stories || []).map((s) => Object.assign({}, s, {
      quote: STORY_QUOTES[s.name] || '器由匠造，一手柴烧'
    }));
    this.setData({
      heroCards: data.heroCards,
      stories,
      list: data.list,
      total: data.total
    });
    homeService.exposure(data.heroCards);
  },

  tapStory(e) {
    const name = e.currentTarget.dataset.name;
    const story = (this.data.stories || []).find((s) => s.name === name);
    if (story && story.sid) wx.navigateTo({ url: `/pages/shop/shop?sid=${story.sid}` });
  },

  /* ---------- Hero 点击：按投放配置跳转 ---------- */
  tapHero(e) {
    const idx = e.currentTarget.dataset.index;
    const card = this.data.heroCards[idx];
    if (!card) return;
    if (card.id) homeService.track(card.id, 'click');

    switch (card.linkType) {
      case 'work':
        if (card.linkId) wx.navigateTo({ url: `/pages/detail/detail?id=${card.linkId}` });
        return;
      case 'shop':
        if (card.linkId) wx.navigateTo({ url: `/pages/shop/shop?sid=${card.linkId}` });
        return;
      case 'page':
        this.goPage(card.linkId, card.link);
        return;
      case 'none':
        wx.showToast({ title: '广告 · ' + (card._advertiser || ''), icon: 'none' });
        return;
      default:
        break;
    }
    // 回落静态卡的原行为
    if (card.type === 'video') {
      wx.showToast({ title: '品牌概念片播放（示例）', icon: 'none' });
    } else {
      wx.switchTab({ url: '/pages/category/category' });
    }
  },

  goPage(pageId, kw) {
    const map = {
      market: () => wx.switchTab({ url: '/pages/category/category' }),
      coupons: () => wx.navigateTo({ url: '/pages/coupons/coupons' }),
      apply: () => wx.navigateTo({ url: '/pages/apply/apply' }),
      service: () => wx.navigateTo({ url: '/pages/service/service' }),
      search: () => {
        storage.set('zhichi_pending', { type: 'keyword', value: kw || '' });
        wx.switchTab({ url: '/pages/category/category' });
      }
    };
    (map[pageId] || map.market)();
  },

  /* ---------- 搜索 / 跳转 ---------- */
  // 输入只更新草稿，不发请求、不跳页：避免"输入中途被 setData 覆盖/页面重渲染失焦"
  onSearchInput(e) {
    this.setData({ searchDraft: e.detail && e.detail.value !== undefined ? e.detail.value : '' });
  },
  // 键盘「搜索」→ 带词切到市集（查询仍由市集页执行，业务规则不变）
  onSearchConfirm() {
    const kw = String(this.data.searchDraft || '').trim();
    storage.set('zhichi_pending', { type: 'keyword', value: kw });
    wx.switchTab({ url: '/pages/category/category' });
  },
  goSearch() {
    storage.set('zhichi_pending', { type: 'keyword', value: '' });
    wx.switchTab({ url: '/pages/category/category' });
  },
  goMarket() {
    wx.switchTab({ url: '/pages/category/category' });
  },
  // 未登录先去登录页
  async goProfile() {
    if (!(await account.isLogin())) {
      wx.navigateTo({ url: '/pages/login/login' });
      return;
    }
    wx.switchTab({ url: '/pages/profile/profile' });
  },
  tapWork(e) {
    const id = e.detail.id || e.currentTarget.dataset.id;
    wx.navigateTo({ url: `/pages/detail/detail?id=${id}` });
  }
});
