const adminGuard = require('../../utils/adminGuard');
// pages/admin-orders/admin-orders.js — 管理员 · 订单监控
// 全平台订单总览 + 异常订单识别（超时未发货/大额/售后中/短时多单/地址异常）
// + 人工风控标记 + 订单详情与人工干预
const platform = require('../../utils/platform');
const ordersApi = require('../../utils/orders');
const auth = require('../../utils/auth');
const { works } = require('../../data/products');
const { getShop, getShopByArtisan } = require('../../data/shops');

const TABS = [
  { key: 'all', label: '全部' },
  { key: 'abnormal', label: '异常' },
  { key: 'timeout', label: '超时未发货' },
  { key: 'big', label: '大额订单' },
  { key: 'afterSale', label: '售后中' }
];

const NOTE_TAGS = ['suspected', 'manualWatch'];

Page({
  data: {
    tabs: TABS,
    tab: 'all',
    stats: {},
    list: [],
    detail: null,          // 当前查看的订单详情
    detailOpen: false,
    markPanel: false,      // 人工标记面板
    markTags: [],          // 面板中已勾选的标记
    markNote: '',
    noteTags: NOTE_TAGS,
    noteTagText: {}
  },

  onLoad() {
    platform.ensureSeed();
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
    const all = ordersApi.getOrders();
    const decorated = all.map((o) => platform.decorateOrder(o, all));
    const tab = this.data.tab;
    let list = decorated;
    if (tab === 'abnormal') list = decorated.filter((o) => o._risk !== 'normal');
    else if (tab === 'timeout') list = decorated.filter((o) => o._tags.indexOf('timeout') >= 0);
    else if (tab === 'big') list = decorated.filter((o) => o._tags.indexOf('bigAmount') >= 0);
    else if (tab === 'afterSale') list = decorated.filter((o) => o.status === 'afterSale');

    const noteTagText = {};
    NOTE_TAGS.forEach((t) => { noteTagText[t] = platform.RISK_TAGS[t] || t; });

    this.setData({
      list,
      stats: platform.monitorStats(all, all),
      noteTagText,
      _tabCounts: {
        all: decorated.length,
        abnormal: decorated.filter((o) => o._risk !== 'normal').length,
        timeout: decorated.filter((o) => o._tags.indexOf('timeout') >= 0).length,
        big: decorated.filter((o) => o._tags.indexOf('bigAmount') >= 0).length,
        afterSale: decorated.filter((o) => o.status === 'afterSale').length
      }
    });
  },

  switchTab(e) {
    this.setData({ tab: e.currentTarget.dataset.k }, () => this.refresh());
  },

  /* ---------- 详情 ---------- */
  openDetail(e) {
    const no = e.currentTarget.dataset.no;
    const all = ordersApi.getOrders();
    const raw = all.find((o) => o.orderNo === no);
    if (!raw) return;
    const d = platform.decorateOrder(raw, all);
    // 关联店铺：优先按作品 id 反查作品所属匠人，再取店铺
    let shop = null;
    const first = raw.products && raw.products[0];
    if (first) {
      const w = works.find((x) => String(x.id) === String(first.id));
      if (w && w.artisan && w.artisan.name) shop = getShopByArtisan(w.artisan.name);
    }
    // 商品行附带匠人名，便于列表展示
    const products = (raw.products || []).map((p) => {
      const w = works.find((x) => String(x.id) === String(p.id));
      return Object.assign({}, p, {
        _artisan: (w && w.artisan && w.artisan.name) || p.artisan || '—',
        _priceText: '¥' + Number(p.price || 0).toLocaleString('zh-CN'),
        _sumText: '¥' + (Number(p.price || 0) * Number(p.count || 1)).toLocaleString('zh-CN')
      });
    });
    this.setData({
      detail: Object.assign({}, d, {
        products,
        _shopName: shop ? shop.shopName : '—',
        _shopCert: shop ? shop.cert : '',
        _statusText: ordersApi.STATUS[raw.status] || raw.status
      }),
      detailOpen: true
    });
  },
  closeDetail() { this.setData({ detailOpen: false, detail: null, markPanel: false }); },
  noop() { /* 阻止穿透 */ },

  /* ---------- 人工标记 ---------- */
  openMark() {
    const d = this.data.detail;
    if (!d) return;
    const cur = platform.getOrdersMeta(d.orderNo);
    this.setData({
      markPanel: true,
      markTags: (cur.tags || []).filter((t) => NOTE_TAGS.indexOf(t) >= 0),
      markNote: cur.note || ''
    });
  },
  closeMark() { this.setData({ markPanel: false }); },

  toggleMarkTag(e) {
    const t = e.currentTarget.dataset.t;
    const a = this.data.markTags.slice();
    const i = a.indexOf(t);
    if (i > -1) a.splice(i, 1); else a.push(t);
    this.setData({ markTags: a });
  },
  onMarkNote(e) { this.setData({ markNote: e.detail.value }); },

  saveMark(risk) {
    const d = this.data.detail;
    if (!d) return;
    platform.markOrder(d.orderNo, {
      risk: risk || 'normal',
      tags: this.data.markTags,
      note: this.data.markNote
    });
    this.setData({ markPanel: false, detailOpen: false, detail: null });
    this.refresh();
    wx.showToast({ title: '已更新风控标记', icon: 'success' });
  },
  markWatch() { this.saveMark('watch'); },
  markHigh() { this.saveMark('high'); },
  clearMark() {
    const d = this.data.detail;
    if (!d) return;
    platform.clearOrderMark(d.orderNo);
    this.setData({ markPanel: false, detailOpen: false, detail: null });
    this.refresh();
    wx.showToast({ title: '已清除标记', icon: 'none' });
  },

  /* ---------- 人工干预 ---------- */
  urgeShip() {
    const d = this.data.detail;
    if (!d) return;
    platform.markOrder(d.orderNo, { note: (d._note ? d._note + ' / ' : '') + '已催发货' });
    wx.showToast({ title: '已向商家发送催发货通知', icon: 'none' });
    this.refresh();
  },
  remindBuyer() {
    wx.showToast({ title: '已向买家发送物流提醒', icon: 'none' });
  },
  goDispute() {
    this.setData({ detailOpen: false, detail: null });
    wx.redirectTo({ url: '/pages/admin-dispute/admin-dispute' });
  },
  copyNo() {
    const d = this.data.detail;
    if (!d) return;
    wx.setClipboardData({ data: d.orderNo, success: () => wx.showToast({ title: '单号已复制', icon: 'none' }) });
  }
});
