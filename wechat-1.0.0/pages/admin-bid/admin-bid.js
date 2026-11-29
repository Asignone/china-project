const adminGuard = require('../../utils/adminGuard');
const storage = require('../../core/storage');
// pages/admin-bid/admin-bid.js — 管理员 · 关键词竞价
// 出价 × 质量分 = 竞价得分，得分决定预估排名；前台搜索命中时置顶对应落地页
const ads = require('../../utils/ads');
const { works } = require('../../data/products');
const { shops } = require('../../data/shops');

const SORTS = [
  { key: 'rank', label: '按排名' },
  { key: 'bid', label: '按出价' },
  { key: 'spent', label: '按消耗' },
  { key: 'quality', label: '按质量分' }
];

const LANDING_TYPES = [
  { id: 'work', name: '作品详情' },
  { id: 'shop', name: '匠人店铺' },
  { id: 'page', name: '平台内页' }
];

const PAGES = [
  { id: 'market', name: '市集首页' },
  { id: 'coupons', name: '领券中心' },
  { id: 'apply', name: '商家入驻' }
];

Page({
  data: {
    metrics: {},
    list: [],
    sorts: SORTS,
    sort: 'rank',

    // 编辑器
    editor: false,
    form: null,
    editError: '',

    // 字典（picker 用纯文本数组）
    matchOpts: [],
    matchNames: [],
    matchIndex: 0,
    regionNames: [],
    regionIndex: 0,
    periodNames: [],
    periodIndex: 0,
    landingTypeNames: [],
    landingTypeIndex: 0,
    landingNames: [],
    landingIndex: 0,

    hotList: []   // 前台热词预览
  },

  onLoad() {
    ads.ensureSeed();
    this.setData({
      matchOpts: Object.keys(ads.MATCH).map((k) => ({ id: k, name: ads.MATCH[k] })),
      matchNames: Object.keys(ads.MATCH).map((k) => ads.MATCH[k]),
      regionNames: ads.REGIONS.slice(),
      periodNames: Object.keys(ads.PERIODS).map((k) => ads.PERIODS[k]),
      landingTypeNames: LANDING_TYPES.map((t) => t.name)
    });
    this.refresh();
  },

  async onShow() {
    if (!(await this.guardAdmin())) return;
    this.refresh();
  },

  // 管理员守卫（T0-8）：角色 → 数据源 → 服务端 step-up。
  // 40302（验证过期/撤销）由 core/http.js 统一提示并退回上一页，不跳登录。
  async guardAdmin() {
    return adminGuard.guardAdmin();
  },


  refresh() {
    let list = ads.listKeywords();
    const sort = this.data.sort;
    if (sort === 'bid') list.sort((a, b) => Number(b.bid) - Number(a.bid));
    else if (sort === 'spent') list.sort((a, b) => Number(b.spent) - Number(a.spent));
    else if (sort === 'quality') list.sort((a, b) => Number(b.quality) - Number(a.quality));

    const kw = ads.kwMetrics();
    const hot = ads.hotKeywords(6).map((h) => ({
      keyword: h.keyword,
      _isAd: !!h._adId,
      _tagText: h._adId ? '热词条投放' : '竞价词'
    }));
    this.setData({
      list,
      hotList: hot,
      metrics: Object.assign({}, kw, {
        avgBidText: '¥' + Number(kw.avgBid).toFixed(2),
        spentText: '¥' + Number(kw.spent).toLocaleString('zh-CN'),
        impText: Number(kw.impressions).toLocaleString('zh-CN'),
        clkText: Number(kw.clicks).toLocaleString('zh-CN'),
        ctr: kw.impressions ? Math.round((kw.clicks / kw.impressions) * 1000) / 10 : 0
      })
    });
  },

  onSort(e) {
    const sort = e.currentTarget.dataset.s;
    if (sort === this.data.sort) return;
    this.setData({ sort });
    this.refresh();
  },

  /* ---------- 落地页候选 ---------- */
  buildLanding(landingType) {
    let opts = [];
    if (landingType === 'work') opts = works.slice(0, 30).map((w) => ({ id: String(w.id), name: w.title }));
    else if (landingType === 'shop') opts = shops.slice(0, 30).map((s) => ({ id: s.sid, name: s.shopName }));
    else opts = PAGES.slice();
    this.setData({ landingNames: opts.map((o) => o.name) });
    return opts;
  },

  /* ---------- 编辑器 ---------- */
  openNew() {
    const opts = this.buildLanding('work');
    const form = {
      id: '', keyword: '', match: 'exact', bid: 1.0, quality: 6,
      region: '全国', period: 'all', dailyBudget: 0, enabled: true,
      landingType: 'work', landingId: opts[0] ? opts[0].id : '',
      landingTitle: opts[0] ? opts[0].name : '',
      // 派生展示
      _matchText: ads.MATCH.exact,
      _regionText: '全国',
      _periodText: ads.PERIODS.all,
      _landingTypeText: '作品详情',
      _landingName: opts[0] ? opts[0].name : '未选择',
      _scoreText: '6.00',
      _rankText: '—',
      _qualityHint: '质量分越高，同等出价下排名越靠前'
    };
    this.setData({
      editor: true, form, editError: '',
      matchIndex: 0, regionIndex: 0, periodIndex: 0,
      landingTypeIndex: 0, landingIndex: 0
    });
  },

  openEdit(e) {
    const id = e.currentTarget.dataset.id;
    const it = ads.get(id);
    if (!it) return;
    const opts = this.buildLanding(it.landingType || 'work');
    const li = opts.findIndex((o) => String(o.id) === String(it.landingId || ''));
    const mk = Object.keys(ads.MATCH).indexOf(it.match || 'exact');
    const ri = Math.max(0, ads.REGIONS.indexOf(it.region || '全国'));
    const pi = Object.keys(ads.PERIODS).indexOf(it.period || 'all');
    const lt = LANDING_TYPES.findIndex((t) => t.id === (it.landingType || 'work'));
    const d = ads.decorateKw(it);
    const form = Object.assign({}, it, {
      _matchText: ads.MATCH[it.match || 'exact'],
      _regionText: it.region || '全国',
      _periodText: ads.PERIODS[it.period || 'all'],
      _landingTypeText: (LANDING_TYPES[lt < 0 ? 0 : lt] || {}).name,
      _landingName: li >= 0 ? opts[li].name : '未选择',
      _scoreText: d._scoreText,
      _rankText: d._rankText,
      _qualityHint: '质量分越高，同等出价下排名越靠前'
    });
    this.setData({
      editor: true, form, editError: '',
      matchIndex: mk < 0 ? 0 : mk,
      regionIndex: ri,
      periodIndex: pi < 0 ? 0 : pi,
      landingTypeIndex: lt < 0 ? 0 : lt,
      landingIndex: li < 0 ? 0 : li
    });
  },

  closeEditor() { this.setData({ editor: false, form: null, editError: '' }); },

  /* ---------- 表单 ---------- */
  onKeyword(e) { this.setData({ 'form.keyword': e.detail.value }); },

  onMatch(e) {
    const i = Number(e.detail.value);
    const k = Object.keys(ads.MATCH)[i];
    this.setData({ matchIndex: i, 'form.match': k, 'form._matchText': ads.MATCH[k] });
  },

  onBid(e) {
    const v = Math.max(0.1, Math.min(99, Number(e.detail.value || 0.1)));
    const f = this.data.form;
    const score = (v * Number(f.quality || 1)).toFixed(2);
    this.setData({ 'form.bid': v, 'form._scoreText': score });
  },

  onQuality(e) {
    const v = Math.max(1, Math.min(10, Number(e.detail.value || 1)));
    const f = this.data.form;
    const score = (Number(f.bid || 0) * v).toFixed(2);
    this.setData({ 'form.quality': v, 'form._scoreText': score });
  },

  onRegion(e) {
    const i = Number(e.detail.value);
    this.setData({ regionIndex: i, 'form.region': ads.REGIONS[i], 'form._regionText': ads.REGIONS[i] });
  },

  onPeriod(e) {
    const i = Number(e.detail.value);
    const k = Object.keys(ads.PERIODS)[i];
    this.setData({ periodIndex: i, 'form.period': k, 'form._periodText': ads.PERIODS[k] });
  },

  onDailyBudget(e) {
    this.setData({ 'form.dailyBudget': Math.max(0, Number(e.detail.value || 0)) });
  },

  onLandingType(e) {
    const i = Number(e.detail.value);
    const t = LANDING_TYPES[i];
    const opts = this.buildLanding(t.id);
    this.setData({
      landingTypeIndex: i,
      'form.landingType': t.id,
      'form._landingTypeText': t.name,
      'form.landingId': opts[0] ? opts[0].id : '',
      'form.landingTitle': opts[0] ? opts[0].name : '',
      'form._landingName': opts[0] ? opts[0].name : '未选择',
      landingIndex: 0
    });
  },

  onLanding(e) {
    const i = Number(e.detail.value);
    const opts = this.buildLanding(this.data.form.landingType);
    const o = opts[i];
    if (!o) return;
    this.setData({
      landingIndex: i,
      'form.landingId': o.id,
      'form.landingTitle': o.name,
      'form._landingName': o.name
    });
  },

  toggleEnabled() { this.setData({ 'form.enabled': !this.data.form.enabled }); },

  /* ---------- 保存 / 操作 ---------- */
  save() {
    const f = this.data.form;
    if (!f) return;
    const kw = String(f.keyword || '').trim();
    if (!kw) { this.setData({ editError: '请填写关键词' }); return; }
    if (kw.length > 20) { this.setData({ editError: '单个关键词不超过 20 字' }); return; }
    if (Number(f.bid) <= 0) { this.setData({ editError: '出价需大于 0' }); return; }
    if (!f.landingId) { this.setData({ editError: '请选择落地页' }); return; }

    const payload = {
      keyword: kw,
      match: f.match,
      bid: Number(f.bid),
      quality: Number(f.quality),
      region: f.region,
      period: f.period,
      dailyBudget: Number(f.dailyBudget || 0),
      landingType: f.landingType,
      landingId: f.landingId,
      landingTitle: f.landingTitle,
      enabled: f.enabled !== false
    };
    if (f.id) ads.updateKeyword(f.id, payload);
    else ads.createKeyword(payload);

    this.closeEditor();
    this.refresh();
    wx.showToast({ title: '已保存', icon: 'success' });
  },

  // 快捷调价
  quickBid(e) {
    const id = e.currentTarget.dataset.id;
    const step = Number(e.currentTarget.dataset.step || 0);
    const it = ads.get(id);
    if (!it) return;
    const next = Math.max(0.1, Math.round((Number(it.bid) + step) * 100) / 100);
    ads.updateKeyword(id, { bid: next });
    this.refresh();
    wx.showToast({ title: '出价 ¥' + next.toFixed(2), icon: 'none' });
  },

  toggle(e) {
    const id = e.currentTarget.dataset.id;
    const it = ads.get(id);
    if (!it) return;
    const next = it.enabled === false;
    ads.toggleKeyword(id, next);
    this.refresh();
    wx.showToast({ title: next ? '已开启推广' : '已暂停推广', icon: 'none' });
  },

  remove(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '删除关键词',
      content: '删除后该词不再参与竞价，历史点击与消耗统计一并清除。确认删除？',
      confirmColor: '#C0392B',
      success: (r) => {
        if (r.confirm) {
          ads.removeKeyword(id);
          this.refresh();
          wx.showToast({ title: '已删除', icon: 'none' });
        }
      }
    });
  },

  /* ---------- 说明 / 入口 ---------- */
  showRule() {
    wx.showModal({
      title: '关键词竞价规则',
      content: '① 竞价得分 = 出价 × 质量分，得分越高预估排名越靠前；\n' +
        '② 同一关键词多位广告主出价时，得分最高者获得首位曝光；\n' +
        '③ 质量分 1-10，由点击率、落地页相关度、历史表现综合得出；\n' +
        '④ 匹配方式：精确（完全一致）/短语（含词或反向包含）/广泛（词可拆分包含）；\n' +
        '⑤ 前台搜索命中该关键词时，胜出方的落地页在结果顶部展示。',
      showCancel: false,
      confirmText: '知道了'
    });
  },

  goAds() { wx.navigateTo({ url: '/pages/admin-ads/admin-ads' }); },

  // 用该词去前台搜索（验证竞价效果）
  testSearch(e) {
    const kw = e.currentTarget.dataset.kw;
    storage.set('zhichi_pending', { type: 'keyword', value: kw });
    wx.switchTab({ url: '/pages/category/category' });
  }
});
