const adminGuard = require('../../utils/adminGuard');
// pages/admin-shops/admin-shops.js — 管理员 · 店铺资质管理
// 资质审核状态机：pending（待审核）→ approved（已认证）/ rejected（已驳回）
//                  approved → auditing（年审中）→ approved / suspended（暂停）
// 资质工作台：逐项证照审核 · 到期预警 · 驳回模板 · 批量通过 · 变更历史 · 商家信用分
const platform = require('../../utils/platform');
const auth = require('../../utils/auth');
const { shops, worksOfShop } = require('../../data/shops');

const TABS = [
  { key: 'all', label: '全部' },
  { key: 'pending', label: '待审核' },
  { key: 'approved', label: '已认证' },
  { key: 'auditing', label: '年审中' },
  { key: 'rejected', label: '已驳回' },
  { key: 'suspended', label: '已暂停' }
];

// 常用驳回原因（快捷短语，WXML 铁律：预计算）
const REJECT_REASONS = ['营业执照信息不一致', '法人身份证缺失', '工艺师证书已过期', '工作室地址无法核实', '商标注册证未提供'];

Page({
  data: {
    tabs: TABS,
    tab: 'all',
    stats: {},
    list: [],
    keyword: '',

    // 到期预警
    expiring: [],
    _expiringCount: 0,

    // 批量模式
    batchMode: false,
    batchSel: {},
    _batchCount: 0,
    _batchAllChecked: false,

    detail: null,
    detailOpen: false,

    // 审核意见面板
    notePanel: false,
    noteTitle: '',
    noteValue: '',
    noteAction: '',
    rejectReasons: REJECT_REASONS,
    useReasons: false,
    // 驳回模板
    tplList: [],
    tplPanel: false,
    pickedTpl: '',

    // 单份证照审核面板
    docPanel: false,
    docKey: '',
    docName: '',
    docTip: '',
    docPass: true,
    docNote: '',
    docError: ''
  },

  onLoad() {
    platform.ensureSeed();
    this.setData({ tplList: platform.REJECT_TEMPLATES });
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
    const kw = String(this.data.keyword || '').trim();
    const all = shops.map((s) => {
      const ws = worksOfShop(s.sid) || [];
      const d = platform.decorateShop(s, ws.length);
      d._matchText = (s.shopName + ' ' + (s.artisanName || '') + ' ' + (s.city || '')).toLowerCase();
      return d;
    });

    let list = all;
    if (this.data.tab !== 'all') list = all.filter((s) => s._status === this.data.tab);
    if (kw) list = list.filter((s) => s._matchText.indexOf(kw.toLowerCase()) >= 0);

    // 到期预警置顶
    list = list.slice().sort((a, b) => {
      const ea = a._expiring ? 0 : 1;
      const eb = b._expiring ? 0 : 1;
      if (ea !== eb) return ea - eb;
      const da = a._validDays === null ? 99999 : a._validDays;
      const db = b._validDays === null ? 99999 : b._validDays;
      return da - db;
    });

    const expiring = platform.qualifyExpiring(shops);

    // 批量勾选态重算
    const sel = {};
    let selCount = 0;
    list.forEach((s) => { if (this.data.batchSel[s.sid]) { sel[s.sid] = true; selCount++; } });
    const selectable = list.filter((s) => s._canApprove).length;

    this.setData({
      list,
      stats: platform.qualifyStats(shops),
      expiring,
      _expiringCount: expiring.length,
      batchSel: sel,
      _batchCount: selCount,
      _batchAllChecked: selectable > 0 && selCount === selectable,
      _tabCounts: {
        all: all.length,
        pending: all.filter((s) => s._status === 'pending').length,
        approved: all.filter((s) => s._status === 'approved').length,
        auditing: all.filter((s) => s._status === 'auditing').length,
        rejected: all.filter((s) => s._status === 'rejected').length,
        suspended: all.filter((s) => s._status === 'suspended').length
      }
    });
  },

  switchTab(e) {
    this.setData({ tab: e.currentTarget.dataset.k, batchSel: {}, _batchCount: 0, _batchAllChecked: false }, () => this.refresh());
  },
  onSearch(e) {
    this.setData({ keyword: e.detail.value }, () => this.refresh());
  },
  clearSearch() { this.setData({ keyword: '' }, () => this.refresh()); },
  noop() { /* 阻止穿透 */ },

  /* ---------- 批量模式 ---------- */
  toggleBatch() {
    this.setData({ batchMode: !this.data.batchMode, batchSel: {}, _batchCount: 0, _batchAllChecked: false });
  },
  togglePick(e) {
    const sid = e.currentTarget.dataset.sid;
    const sel = Object.assign({}, this.data.batchSel);
    if (sel[sid]) delete sel[sid];
    else sel[sid] = true;
    const count = Object.keys(sel).length;
    const selectable = this.data.list.filter((s) => s._canApprove).length;
    this.setData({ batchSel: sel, _batchCount: count, _batchAllChecked: selectable > 0 && count === selectable });
  },
  togglePickAll() {
    const selectable = this.data.list.filter((s) => s._canApprove);
    const allOn = this.data._batchAllChecked;
    const sel = {};
    if (!allOn) selectable.forEach((s) => { sel[s.sid] = true; });
    this.setData({ batchSel: sel, _batchCount: Object.keys(sel).length, _batchAllChecked: !allOn && selectable.length > 0 });
  },
  batchApprove() {
    const sids = Object.keys(this.data.batchSel);
    if (!sids.length) { wx.showToast({ title: '请先勾选店铺', icon: 'none' }); return; }
    wx.showModal({
      title: '批量通过资质',
      content: '将把已勾选的 ' + sids.length + ' 家店铺标记为「已认证」，请确认其资质材料真实有效。',
      confirmColor: '#B06550',
      success: (res) => {
        if (!res.confirm) return;
        const r = platform.batchApprove(sids);
        this.setData({ batchSel: {}, _batchCount: 0, _batchAllChecked: false });
        this.refresh();
        wx.showToast({ title: '已通过 ' + r.count + ' 家', icon: 'success' });
      }
    });
  },

  /* ---------- 详情 ---------- */
  openDetail(e) {
    const sid = e.currentTarget.dataset.sid;
    if (this.data.batchMode) { this.togglePick(e); return; }
    const shop = shops.find((s) => s.sid === sid);
    if (!shop) return;
    const ws = worksOfShop(sid) || [];
    const d = platform.decorateShop(shop, ws.length);
    d._missingRequiredText = d._missingRequired > 0 ? d._missingRequired + ' 项必填证照缺失' : '';
    this.setData({ detail: d, detailOpen: true });
  },
  closeDetail() {
    this.setData({
      detailOpen: false, detail: null, notePanel: false, tplPanel: false,
      docPanel: false, useReasons: false
    });
  },

  syncDetail(sid) {
    const shop = shops.find((s) => s.sid === sid);
    if (!shop) return;
    const ws = worksOfShop(sid) || [];
    const d = platform.decorateShop(shop, ws.length);
    d._missingRequiredText = d._missingRequired > 0 ? d._missingRequired + ' 项必填证照缺失' : '';
    this.setData({ detail: d });
  },

  /* ---------- 逐项证照审核 ---------- */
  openDoc(e) {
    const key = e.currentTarget.dataset.k;
    const cert = (this.data.detail._certList || []).find((c) => c.key === key);
    if (!cert) return;
    if (!cert.provided) { wx.showToast({ title: '该证照未提交', icon: 'none' }); return; }
    this.setData({
      docPanel: true, docKey: key, docName: cert.name, docTip: cert.tip,
      docPass: cert.reviewed ? cert.pass : true,
      docNote: cert.reviewed ? cert.note : '',
      docError: ''
    });
  },
  closeDoc() { this.setData({ docPanel: false, docError: '' }); },
  pickDocResult(e) { this.setData({ docPass: e.currentTarget.dataset.p === '1', docError: '' }); },
  onDocNote(e) { this.setData({ docNote: e.detail.value, docError: '' }); },
  saveDoc() {
    const d = this.data.detail;
    if (!d) return;
    const pass = this.data.docPass;
    const note = String(this.data.docNote || '').trim();
    if (!pass && !note) { this.setData({ docError: '驳回该证照需填写具体原因' }); return; }
    const r = platform.reviewDoc(d.sid, this.data.docKey, pass, note);
    if (!r.ok) { this.setData({ docError: r.reason }); return; }
    this.setData({ docPanel: false });
    this.syncDetail(d.sid);
    this.refresh();
    wx.showToast({ title: pass ? '证照已通过核验' : '证照已驳回', icon: 'none' });
  },

  /* ---------- 审核动作 ---------- */
  openNote(e) {
    const action = e.currentTarget.dataset.a;
    const titles = {
      approve: '通过资质审核',
      reject: '驳回资质申请',
      suspend: '暂停店铺经营',
      auditYear: '发起年度复核',
      resume: '恢复店铺经营'
    };
    this.setData({
      notePanel: true,
      noteAction: action,
      noteTitle: titles[action] || '审核意见',
      noteValue: '',
      useReasons: action === 'reject',
      tplPanel: false,
      pickedTpl: ''
    });
  },
  closeNote() { this.setData({ notePanel: false, tplPanel: false }); },
  onNoteInput(e) { this.setData({ noteValue: e.detail.value }); },
  pickReason(e) {
    const r = e.currentTarget.dataset.r;
    const cur = String(this.data.noteValue || '').trim();
    this.setData({ noteValue: (cur ? cur + '；' : '') + r });
  },
  toggleReasons() { this.setData({ useReasons: !this.data.useReasons }); },

  /* ---------- 驳回模板 ---------- */
  openTpl() { this.setData({ tplPanel: true }); },
  closeTpl() { this.setData({ tplPanel: false }); },
  pickTpl(e) {
    const k = e.currentTarget.dataset.k;
    const t = (platform.REJECT_TEMPLATES || []).find((x) => x.key === k);
    if (!t) return;
    this.setData({ noteValue: t.detail, pickedTpl: k, tplPanel: false, useReasons: true });
    wx.showToast({ title: '已套用「' + t.name + '」', icon: 'none' });
  },

  confirmNote() {
    const d = this.data.detail;
    if (!d) return;
    const action = this.data.noteAction;
    const note = String(this.data.noteValue || '').trim();
    if (action === 'reject' && !note) {
      wx.showToast({ title: '请填写驳回原因', icon: 'none' });
      return;
    }
    if (action === 'reject') {
      const missing = d._missingRequired;
      if (missing > 0) {
        // 必填证照缺失时给出提醒，但仍允许带原因驳回
        wx.showToast({ title: '注意：仍有 ' + missing + ' 项必填证照缺失', icon: 'none' });
      }
    }
    const r = platform.auditShop(d.sid, action, note);
    if (!r.ok) { wx.showToast({ title: r.reason, icon: 'none' }); return; }

    const toasts = {
      approve: '资质审核已通过',
      reject: '资质申请已驳回',
      suspend: '店铺经营已暂停',
      auditYear: '已发起年度复核',
      resume: '店铺经营已恢复'
    };
    this.setData({ notePanel: false, detailOpen: false, detail: null, useReasons: false });
    this.refresh();
    wx.showToast({ title: toasts[action] || '已更新', icon: 'success' });
  },

  /* ---------- 快捷操作 ---------- */
  quickApprove(e) {
    const sid = e.currentTarget.dataset.sid;
    const acc = shops.find((s) => s.sid === sid);
    wx.showModal({
      title: '通过资质审核',
      content: '确认「' + (acc ? acc.shopName : '') + '」的资质材料真实有效并通过审核？',
      confirmColor: '#B06550',
      success: (res) => {
        if (!res.confirm) return;
        platform.auditShop(sid, 'approve');
        this.refresh();
        wx.showToast({ title: '已通过审核', icon: 'success' });
      }
    });
  },

  copyLicense(e) {
    const v = e.currentTarget.dataset.v || '';
    if (!v || v === '未提交') { wx.showToast({ title: '暂无证照编号', icon: 'none' }); return; }
    wx.setClipboardData({ data: v, success: () => wx.showToast({ title: '证照编号已复制', icon: 'none' }) });
  },

  goShop(e) {
    const sid = e.currentTarget.dataset.sid;
    wx.navigateTo({ url: '/pages/shop/shop?sid=' + sid });
  },

  // 从预警区点击直达该店铺详情
  openExpiring(e) {
    const sid = e.currentTarget.dataset.sid;
    const fake = { currentTarget: { dataset: { sid } } };
    this.openDetail(fake);
  }
});
