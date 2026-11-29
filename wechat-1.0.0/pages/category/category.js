const storage = require('../../core/storage');
// pages/category/category.js — 市集
// 三级导航：场景（一级）→ 器形（二级）→ 工艺（三级）
// 页面只负责筛选状态与渲染；类目字典与作品查询统一走 catalog.service，
// 筛选/排序在远程模式下由服务端完成（本地模拟由仓储按同一套条件过滤）。
const catalog = require('../../services/catalog.service');
const account = require('../../services/account.service');
const navbar = require('../../utils/navbar');

Page({
  data: {
    user: null,

    // 一级 · 场景
    scenes: [],
    activeScene: 'all',

    // 二级 · 器形
    vesselTags: [],
    activeSub: '全部',

    // 三级 · 工艺（按当前场景 + 器形动态过滤）
    craftsAvail: [],
    activeCraft: 'all',
    craftSubs: [],
    activeCraftSub: '',

    keyword: '',
    // 从首页搜索框跳进来时自动聚焦，用户不用再点一次输入框
    searchFocus: false,
    sort: 'recommend', // recommend | newest | priceAsc | priceDesc
    list: []
  },

  async onLoad() {
    navbar.sync(this);
    const dict = await catalog.dict();
    this.dict = dict;
    this.setData({ scenes: dict.scenes || [] });
    this.syncVessels();
    await this.applyList();
  },

  async onShow() {
    navbar.sync(this);
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setData({ selected: 1 });
    }
    const user = account.user() || { nickname: '景德镇匠人 · 阿瓷', avatarText: '瓷' };
    this.setData({ user });
    // 消费首页 / 其他页下发的待处理筛选
    const pending = storage.get('zhichi_pending');
    if (pending) {
      storage.remove('zhichi_pending');
      if (pending.type === 'category') {
        this.setData({ activeScene: pending.value, keyword: '' });
        this.syncVessels('全部');
      } else if (pending.type === 'keyword') {
        this.setData({ keyword: pending.value || '', activeScene: 'all', searchFocus: true });
        this.syncVessels('全部');
      } else if (pending.type === 'filter') {
        this.setData({
          keyword: '',
          activeScene: pending.scene || 'all',
          activeCraft: pending.craft || 'all'
        });
        this.syncVessels(pending.sub || '全部');
      }
      await this.applyList();
    }
  },

  // 离开页面：清掉自动聚焦标记与未到期的防抖，避免下次进页面莫名弹键盘/补发请求
  onHide() {
    if (this._searchTimer) {
      clearTimeout(this._searchTimer);
      this._searchTimer = null;
    }
    if (this.data.searchFocus) this.setData({ searchFocus: false });
  },

  /* ---------- 联动辅助 ---------- */
  // 二级 · 器形：随场景展开；"全部场景"不展示
  syncVessels(sub) {
    const dict = this.dict || { scenes: [] };
    const sc = (dict.scenes || []).find((s) => s.id === this.data.activeScene);
    const subs = (sc && sc.subs) ? sc.subs.filter((x) => x !== '全部') : [];
    const activeSub = sub || '全部';
    this.setData({ vesselTags: ['全部'].concat(subs), activeSub });
    this.syncCrafts();
  },

  // 三级 · 工艺：仅列出当前场景 + 器形下实际存在的工艺
  async syncCrafts() {
    const { activeScene, activeSub, activeCraft } = this.data;
    const dict = this.dict || { crafts: [] };
    if (activeScene === 'all' || activeSub === '全部') {
      this.setData({ craftsAvail: [], craftSubs: [], activeCraftSub: '' });
      return;
    }
    const pool = await catalog.list({ scene: activeScene, vessel: activeSub });
    const ids = [];
    pool.forEach((w) => { if (ids.indexOf(w.craft) < 0) ids.push(w.craft); });
    const craftsAvail = (dict.crafts || []).filter((c) => c.id !== 'all' && ids.indexOf(c.id) >= 0);
    const craft = (dict.crafts || []).find((c) => c.id === activeCraft);
    this.setData({
      craftsAvail,
      craftSubs: (craft && craft.subs) ? craft.subs : [],
      activeCraftSub: ''
    });
  },

  /* ---------- 筛选计算（场景 → 器形 → 工艺 → 关键词 → 排序） ---------- */
  async applyList() {
    const { activeScene, activeSub, activeCraft, activeCraftSub, keyword, sort } = this.data;
    // 序号守卫：输入很快时多个请求可能乱序返回，晚到的旧结果会把列表刷回旧筛选，
    // 用户会以为"搜索没生效"。只认最后一次请求的结果。
    const seq = (this._listSeq || 0) + 1;
    this._listSeq = seq;
    const list = await catalog.list({
      scene: activeScene,
      vessel: activeSub,
      craft: activeCraft,
      craftSub: activeCraftSub,
      keyword,
      sort
    });
    if (seq !== this._listSeq) return;
    this.setData({ list });
  },

  /* ---------- 交互 ---------- */
  async tapScene(e) {
    const id = e.currentTarget.dataset.id;
    this.setData({ activeScene: id, activeCraft: 'all' });
    this.syncVessels('全部');
    await this.applyList();
  },
  async tapSub(e) {
    const v = e.currentTarget.dataset.v;
    this.setData({ activeSub: v, activeCraft: 'all' });
    await this.syncCrafts();
    await this.applyList();
  },
  async tapCraft(e) {
    const id = e.currentTarget.dataset.id;
    this.setData({ activeCraft: id });
    await this.syncCrafts();
    await this.applyList();
  },
  async tapCraftSub(e) {
    const v = e.currentTarget.dataset.v;
    this.setData({ activeCraftSub: this.data.activeCraftSub === v ? '' : v });
    await this.applyList();
  },
  async onSort(e) {
    this.setData({ sort: e.currentTarget.dataset.s });
    await this.applyList();
  },
  // 输入即更新关键词（不 await 查询，避免每个字符一次网络请求把输入卡住），
  // 300ms 防抖后才真正查询；查询结果由 applyList 的序号守卫保证不乱序覆盖。
  onKeyword(e) {
    const value = e.detail && e.detail.value !== undefined ? e.detail.value : '';
    this.setData({ keyword: value });
    if (this._searchTimer) clearTimeout(this._searchTimer);
    this._searchTimer = setTimeout(() => { this.applyList(); }, 300);
  },
  // 键盘「搜索」：立即查询，不等防抖
  onSearchConfirm() {
    if (this._searchTimer) {
      clearTimeout(this._searchTimer);
      this._searchTimer = null;
    }
    this.applyList();
  },
  clearKeyword() {
    if (this._searchTimer) {
      clearTimeout(this._searchTimer);
      this._searchTimer = null;
    }
    this.setData({ keyword: '' });
    this.applyList();
  },
  async resetFilter() {
    this.setData({ activeScene: 'all', activeCraft: 'all', keyword: '' });
    this.syncVessels('全部');
    await this.applyList();
  },

  tapWork(e) {
    const id = e.detail.id;
    wx.navigateTo({ url: `/pages/detail/detail?id=${id}` });
  },
  goProfile() {
    wx.switchTab({ url: '/pages/profile/profile' });
  }
});
