const adminGuard = require('../../utils/adminGuard');
// pages/admin-ads/admin-ads.js — 管理员 · 广告位 / 推荐位管理
// 双 Tab：广告位（ad）/ 推荐位（rec）；席位可视化 + 投放数据 + 新建/编辑/启停/删除
const ads = require('../../utils/ads');
const { works } = require('../../data/products');
const { shops } = require('../../data/shops');

const KIND_TABS = [
  { key: 'ad', label: '广告位' },
  { key: 'rec', label: '推荐位' }
];

Page({
  data: {
    kindTabs: KIND_TABS,
    kind: 'ad',

    metrics: {},
    list: [],
    seats: [],          // 当前 kind 涉及的位置席位占用

    // 位置下拉
    posOpts: [],
    posIndex: 0,
    kindPositions: [],

    // 编辑器
    editor: false,
    form: null,
    editError: '',

    // 关联对象选择（作品/店铺/内页）
    linkOpts: [],
    linkNames: [],
    linkIndex: 0,

    // 字典
    periodOpts: [],
    periodNames: [],
    periodIndex: 0,
    audienceOpts: [],
    audienceNames: [],
    audienceIndex: 0,
    linkTypeOpts: [
      { id: 'work', name: '作品详情' },
      { id: 'shop', name: '匠人店铺' },
      { id: 'page', name: '平台内页' },
      { id: 'none', name: '不跳转' }
    ],
    linkTypeNames: ['作品详情', '匠人店铺', '平台内页', '不跳转'],
    linkTypeIndex: 0,

    // 平台内页可选
    pageOpts: [
      { id: 'market', name: '市集首页' },
      { id: 'coupons', name: '领券中心' },
      { id: 'apply', name: '商家入驻' },
      { id: 'service', name: '联系客服' },
      { id: 'search', name: '搜索页（需填关键词）' }
    ],

    // 预设配色
    colors: ['#B06550', '#8C4A38', '#4E7499', '#6E3B2A', '#7A8C5E', '#A67B22']
  },

  onLoad() {
    ads.ensureSeed();
    this.setKindOpts();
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


  /* ---------- 字典 ---------- */
  setKindOpts() {
    const kindPositions = ads.POSITIONS.filter((p) =>
      this.data.kind === 'ad' ? ads.AD_POSITIONS.indexOf(p.id) >= 0 : ads.AD_POSITIONS.indexOf(p.id) < 0
    );
    this.setData({
      kindPositions,
      posOpts: kindPositions.map((p) => p.name),
      posIndex: 0,
      periodOpts: Object.keys(ads.PERIODS).map((k) => ({ id: k, name: ads.PERIODS[k] })),
      periodNames: Object.keys(ads.PERIODS).map((k) => ads.PERIODS[k]),
      audienceOpts: Object.keys(ads.AUDIENCES).map((k) => ({ id: k, name: ads.AUDIENCES[k] })),
      audienceNames: Object.keys(ads.AUDIENCES).map((k) => ads.AUDIENCES[k])
    });
  },

  // 关联对象候选：作品 / 店铺 / 内页
  buildLinkOpts(linkType) {
    let opts = [];
    let names = [];
    if (linkType === 'work') {
      opts = works.slice(0, 30).map((w) => ({ id: String(w.id), name: w.title }));
    } else if (linkType === 'shop') {
      opts = shops.slice(0, 30).map((s) => ({ id: s.sid, name: s.shopName }));
    } else if (linkType === 'page') {
      opts = this.data.pageOpts;
    }
    names = opts.map((o) => o.name);
    this.setData({ linkOpts: opts, linkNames: names, linkIndex: 0 });
    return opts;
  },

  /* ---------- 列表 ---------- */
  refresh() {
    const kind = this.data.kind;
    const list = ads.listDecorated(kind);
    const posIds = this.data.kindPositions.map((p) => p.id);
    const seats = posIds.map((pid) => {
      const o = ads.occupancy(pid);
      const pos = ads.positionOf(pid);
      return {
        id: pid,
        name: o.name,
        price: pos.price,
        desc: pos.desc,
        slots: o.slots,
        used: o.used,
        free: o.free,
        full: o.full,
        _seatText: o.used + ' / ' + o.slots,
        _stateText: o.full ? '已满' : (o.used ? '剩余 ' + o.free + ' 席' : '空缺'),
        _stateCls: o.full ? 'full' : (o.used ? 'part' : 'free'),
        _dots: Array.from({ length: o.slots }, (_, i) => i < o.used)
      };
    });
    this.setData({ list, metrics: ads.metrics(), seats });
  },

  switchKind(e) {
    const kind = e.currentTarget.dataset.k;
    if (kind === this.data.kind) return;
    this.setData({ kind });
    this.setKindOpts();
    this.refresh();
  },

  /* ---------- 编辑器 ---------- */
  emptyForm() {
    const first = this.data.kindPositions[0] || { id: 'home_hero' };
    return {
      id: '', kind: this.data.kind, position: first.id,
      title: '', sub: '', cta: '查看详情', img: '', bg: '#B06550',
      linkType: 'work', linkId: '', link: '', advertiser: '执瓷平台自营',
      period: 'all', audience: 'all', startAt: '', endAt: '',
      budget: 0, dailyBudget: 0, weight: 80, enabled: true,
      // 派生展示字段
      _posName: first.name, _posIndex: 0, _slotsText: ads.positionOf(first.id).slots + ' 席',
      _periodText: ads.PERIODS.all, _audienceText: ads.AUDIENCES.all,
      _linkTypeText: '作品详情', _linkName: '未选择', _statusText: '投放中',
      _budgetText: '不限', _dailyText: '不限', _imgHint: ''
    };
  },

  openNew() {
    const form = this.emptyForm();
    this.buildLinkOpts(form.linkType);
    this.setData({ editor: true, form, editError: '' });
  },

  openEdit(e) {
    const id = e.currentTarget.dataset.id;
    const item = ads.get(id);
    if (!item) return;
    const posIdx = this.data.kindPositions.findIndex((p) => p.id === item.position);
    const opts = this.buildLinkOpts(item.linkType);
    const li = opts.findIndex((o) => o.id === String(item.linkId || ''));
    const form = Object.assign({}, item, {
      _posName: ads.positionOf(item.position).name,
      _posIndex: posIdx < 0 ? 0 : posIdx,
      _slotsText: ads.positionOf(item.position).slots + ' 席',
      _periodText: ads.PERIODS[item.period || 'all'],
      _audienceText: ads.AUDIENCES[item.audience || 'all'],
      _linkTypeText: (this.data.linkTypeOpts.find((t) => t.id === (item.linkType || 'work')) || {}).name || '作品详情',
      _linkName: li >= 0 ? opts[li].name : '未选择',
      _statusText: ads.STATUS_TEXT[ads.statusOf(item)] || '',
      _budgetText: item.budget > 0 ? '¥' + item.budget : '不限',
      _dailyText: item.dailyBudget > 0 ? '¥' + item.dailyBudget : '不限'
    });
    this.setData({
      editor: true, form, editError: '',
      periodIndex: Object.keys(ads.PERIODS).indexOf(item.period || 'all'),
      audienceIndex: Object.keys(ads.AUDIENCES).indexOf(item.audience || 'all'),
      linkTypeIndex: this.data.linkTypeOpts.findIndex((t) => t.id === (item.linkType || 'work')),
      linkIndex: li < 0 ? 0 : li
    });
  },

  closeEditor() { this.setData({ editor: false, form: null, editError: '' }); },

  /* ---------- 表单字段 ---------- */
  onPos(e) {
    const i = Number(e.detail.value);
    const pos = this.data.kindPositions[i];
    if (!pos) return;
    this.setData({
      'form.position': pos.id,
      'form._posName': pos.name,
      'form._posIndex': i,
      'form._slotsText': pos.slots + ' 席'
    });
  },

  onTitle(e) { this.setData({ 'form.title': e.detail.value }); },
  onSub(e) { this.setData({ 'form.sub': e.detail.value }); },
  onCta(e) { this.setData({ 'form.cta': e.detail.value }); },
  onImg(e) { this.setData({ 'form.img': e.detail.value }); },
  onLink(e) { this.setData({ 'form.link': e.detail.value }); },
  onAdvertiser(e) { this.setData({ 'form.advertiser': e.detail.value }); },
  onStart(e) { this.setData({ 'form.startAt': e.detail.value }); },
  onEnd(e) { this.setData({ 'form.endAt': e.detail.value }); },
  onBudget(e) { this.setData({ 'form.budget': Math.max(0, Number(e.detail.value || 0)) }); },
  onDailyBudget(e) { this.setData({ 'form.dailyBudget': Math.max(0, Number(e.detail.value || 0)) }); },
  onWeight(e) {
    const v = Math.min(100, Math.max(1, Number(e.detail.value || 1)));
    this.setData({ 'form.weight': v });
  },
  pickColor(e) {
    this.setData({ 'form.bg': e.currentTarget.dataset.c });
  },

  onPeriod(e) {
    const i = Number(e.detail.value);
    const k = Object.keys(ads.PERIODS)[i];
    this.setData({ periodIndex: i, 'form.period': k, 'form._periodText': ads.PERIODS[k] });
  },

  onAudience(e) {
    const i = Number(e.detail.value);
    const k = Object.keys(ads.AUDIENCES)[i];
    this.setData({ audienceIndex: i, 'form.audience': k, 'form._audienceText': ads.AUDIENCES[k] });
  },

  onLinkType(e) {
    const i = Number(e.detail.value);
    const t = this.data.linkTypeOpts[i];
    this.buildLinkOpts(t.id);
    this.setData({
      linkTypeIndex: i,
      'form.linkType': t.id,
      'form._linkTypeText': t.name,
      'form.linkId': '',
      'form._linkName': '未选择'
    });
  },

  onLinkObj(e) {
    const i = Number(e.detail.value);
    const o = this.data.linkOpts[i];
    if (!o) return;
    this.setData({ linkIndex: i, 'form.linkId': o.id, 'form._linkName': o.name });
  },

  toggleEnabled() {
    this.setData({ 'form.enabled': !this.data.form.enabled });
  },

  /* ---------- 保存 / 操作 ---------- */
  save() {
    const f = this.data.form;
    if (!f) return;
    if (!f.title || !f.title.trim()) { this.setData({ editError: '请填写标题' }); return; }
    if (f.kind === 'ad' && f.budget > 0 && f.dailyBudget > f.budget) {
      this.setData({ editError: '日预算不应高于总预算' }); return;
    }
    if (f.linkType !== 'none' && !f.linkId && !(f.linkType === 'page' && f.link)) {
      this.setData({ editError: '请选择跳转目标' }); return;
    }

    const payload = {
      kind: f.kind,
      position: f.position,
      title: f.title.trim(),
      sub: f.sub,
      cta: f.cta || '查看详情',
      img: f.img,
      bg: f.bg,
      linkType: f.linkType,
      linkId: f.linkType === 'none' ? '' : f.linkId,
      link: f.link,
      advertiser: f.advertiser,
      period: f.period,
      audience: f.audience,
      startAt: f.startAt,
      endAt: f.endAt,
      budget: Number(f.budget || 0),
      dailyBudget: Number(f.dailyBudget || 0),
      weight: Number(f.weight || 80),
      enabled: f.enabled !== false
    };
    if (f.id) ads.update(f.id, payload);
    else ads.create(payload);

    this.closeEditor();
    this.refresh();
    wx.showToast({ title: '已保存', icon: 'success' });
  },

  toggle(e) {
    const id = e.currentTarget.dataset.id;
    const it = ads.get(id);
    if (!it) return;
    const next = it.enabled === false;
    ads.toggle(id, next);
    this.refresh();
    wx.showToast({ title: next ? '已恢复投放' : '已暂停', icon: 'none' });
  },

  remove(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '删除投放',
      content: '删除后该素材立即从对应位置下线，历史统计数据一并清除。确认删除？',
      confirmColor: '#C0392B',
      success: (r) => {
        if (r.confirm) {
          ads.remove(id);
          this.refresh();
          wx.showToast({ title: '已删除', icon: 'none' });
        }
      }
    });
  },

  resetStats(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '重置统计',
      content: '将清空该投放的曝光、点击与消耗数据（不影响投放状态）。',
      success: (r) => {
        if (r.confirm) {
          ads.resetStats(id);
          this.refresh();
          wx.showToast({ title: '已重置', icon: 'none' });
        }
      }
    });
  },

  /* ---------- 竞价入口 ---------- */
  goBid() { wx.navigateTo({ url: '/pages/admin-bid/admin-bid' }); },

  previewSeat(e) {
    const id = e.currentTarget.dataset.id;
    const o = ads.occupancy(id);
    wx.showModal({
      title: o.name,
      content: `席位数 ${o.slots} 个，投放中 ${o.used} 条，剩余 ${o.free} 个。\n` +
        (o.items.length ? '已占位：' + o.items.map((x) => x.title).join('、') : '当前该位置空缺，可新建投放。'),
      showCancel: false
    });
  }
});
