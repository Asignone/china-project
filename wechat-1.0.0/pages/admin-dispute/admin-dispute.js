const adminGuard = require('../../utils/adminGuard');
// pages/admin-dispute/admin-dispute.js — 管理员 · 售后仲裁
// 争议订单的平台介入与裁决：待仲裁 → 仲裁中 → 已裁决 → 已结案
// 裁决结论：支持买家 / 支持商家 / 部分退款 / 补发换货
// 仲裁员工作台：举证详情 · 仲裁员备注 · 裁决模板 · 超时升级 · 批量受理/结案 · 商家信用联动
const platform = require('../../utils/platform');
const auth = require('../../utils/auth');

const TABS = [
  { key: 'todo', label: '待处理' },
  { key: 'all', label: '全部' },
  { key: 'pending', label: '待仲裁' },
  { key: 'reviewing', label: '仲裁中' },
  { key: 'resolved', label: '已裁决' },
  { key: 'closed', label: '已结案' }
];

// 裁决结论按钮（WXML 铁律：预计算为数组）
const VERDICT_LIST = [
  { key: 'buyer', text: '支持买家', desc: '按买家诉求退款/退货，商家承担往返运费' },
  { key: 'seller', text: '支持商家', desc: '驳回买家诉求，售后关闭' },
  { key: 'partial', text: '部分退款', desc: '平台居中调解，按比例退款' },
  { key: 'redo', text: '补发/换货', desc: '要求商家补发或换货，平台监督履约' }
];

// 备注标签（仲裁员快捷标注）
const NOTE_TAG_LIST = ['待补举证', '已联系双方', '需现场鉴定', '涉诉风险', '建议和解'];

Page({
  data: {
    tabs: TABS,
    tab: 'todo',
    stats: {},
    list: [],

    // 原因分布
    reasonStats: [],
    reasonTotal: 0,

    // 批量模式
    batchMode: false,
    batchSel: {},
    _batchCount: 0,
    _batchAllChecked: false,

    // 详情抽屉
    detail: null,
    detailOpen: false,

    // 裁决面板
    verdictPanel: false,
    verdictList: VERDICT_LIST,
    verdict: '',
    refundAmount: '',
    verdictNote: '',
    verdictError: '',
    // 裁决模板
    templates: [],
    tplPanel: false,
    pickedTpl: '',

    // 受理备注面板
    replyPanel: false,
    replyText: '',
    // 仲裁员备注（带标签）
    notePanel: false,
    noteText: '',
    noteTagList: NOTE_TAG_LIST,
    noteTag: '',
    noteError: ''
  },

  onLoad() {
    platform.ensureSeed();
    // 扫描超时未受理仲裁单，自动升级为优先处理
    platform.escalateOverdue();
    this.setData({ templates: platform.VERDICT_TEMPLATES });
    this.refresh();
  },

  async onShow() {
    if (!(await this.guardAdmin())) return;
    platform.escalateOverdue();
    this.refresh();
  },

  // 管理员守卫（T0-8）：角色 → 数据源 → 服务端 step-up。
  // 40302（验证过期/撤销）由 core/http.js 统一提示并退回上一页，不跳登录。
  async guardAdmin() {
    return adminGuard.guardAdmin();
  },

  refresh() {
    const all = platform.listDisputes().map((d) => platform.decorateDispute(d));
    const tab = this.data.tab;
    let list = all;
    if (tab === 'todo') list = all.filter((d) => d.status === 'pending' || d.status === 'reviewing');
    else if (tab !== 'all') list = all.filter((d) => d.status === tab);

    // 紧急单优先排在前面
    list = list.slice().sort((a, b) => {
      const ea = a._escalated || a._urgency ? 0 : 1;
      const eb = b._escalated || b._urgency ? 0 : 1;
      if (ea !== eb) return ea - eb;
      return (b.createdAt || 0) - (a.createdAt || 0);
    });

    // 批量勾选态重算
    const sel = {};
    let selCount = 0;
    list.forEach((d) => {
      if (this.data.batchSel[d.no]) { sel[d.no] = true; selCount++; }
    });
    const selectable = list.filter((d) => d._canBatch).length;

    const rs = platform.disputeReasonStats();

    this.setData({
      list,
      stats: platform.disputeStats(),
      reasonStats: rs,
      reasonTotal: rs.reduce((s, r) => s + r.count, 0),
      batchSel: sel,
      _batchCount: selCount,
      _batchAllChecked: selectable > 0 && selCount === selectable,
      _tabCounts: {
        todo: all.filter((d) => d.status === 'pending' || d.status === 'reviewing').length,
        all: all.length,
        pending: all.filter((d) => d.status === 'pending').length,
        reviewing: all.filter((d) => d.status === 'reviewing').length,
        resolved: all.filter((d) => d.status === 'resolved').length,
        closed: all.filter((d) => d.status === 'closed').length
      }
    });
  },

  switchTab(e) {
    const k = e.currentTarget.dataset.k;
    this.setData({ tab: k, batchSel: {}, _batchCount: 0, _batchAllChecked: false }, () => this.refresh());
  },
  noop() { /* 阻止穿透 */ },

  /* ---------- 批量模式 ---------- */
  toggleBatch() {
    const on = !this.data.batchMode;
    this.setData({ batchMode: on, batchSel: {}, _batchCount: 0, _batchAllChecked: false });
  },
  togglePick(e) {
    const no = e.currentTarget.dataset.no;
    const sel = Object.assign({}, this.data.batchSel);
    if (sel[no]) delete sel[no];
    else sel[no] = true;
    const count = Object.keys(sel).length;
    const selectable = this.data.list.filter((d) => d._canBatch).length;
    this.setData({
      batchSel: sel,
      _batchCount: count,
      _batchAllChecked: selectable > 0 && count === selectable
    });
  },
  togglePickAll() {
    const selectable = this.data.list.filter((d) => d._canBatch);
    const allOn = this.data._batchAllChecked;
    const sel = {};
    if (!allOn) selectable.forEach((d) => { sel[d.no] = true; });
    this.setData({
      batchSel: sel,
      _batchCount: Object.keys(sel).length,
      _batchAllChecked: !allOn && selectable.length > 0
    });
  },
  batchReview() {
    const nos = Object.keys(this.data.batchSel);
    if (!nos.length) { wx.showToast({ title: '请先勾选仲裁单', icon: 'none' }); return; }
    const r = platform.batchStartReview(nos);
    this.setData({ batchSel: {}, _batchCount: 0, _batchAllChecked: false });
    this.refresh();
    wx.showToast({ title: '已批量受理 ' + r.count + ' 单', icon: 'none' });
  },
  batchClose() {
    const nos = Object.keys(this.data.batchSel);
    if (!nos.length) { wx.showToast({ title: '请先勾选仲裁单', icon: 'none' }); return; }
    wx.showModal({
      title: '批量结案',
      content: '将对已勾选的 ' + nos.length + ' 张已裁决单归档，归档后不可再就同一订单发起仲裁。',
      confirmColor: '#B06550',
      success: (res) => {
        if (!res.confirm) return;
        const r = platform.batchClose(nos);
        this.setData({ batchSel: {}, _batchCount: 0, _batchAllChecked: false });
        this.refresh();
        wx.showToast({ title: '已结案 ' + r.count + ' 单', icon: 'none' });
      }
    });
  },

  /* ---------- 详情 ---------- */
  openDetail(e) {
    const no = e.currentTarget.dataset.no;
    if (this.data.batchMode) { this.togglePick(e); return; }
    const raw = platform.getDispute(no);
    if (!raw) return;
    this.setData({ detail: platform.decorateDispute(raw), detailOpen: true });
  },
  closeDetail() {
    this.setData({
      detailOpen: false, detail: null, verdictPanel: false, replyPanel: false,
      notePanel: false, tplPanel: false, noteText: '', noteTag: '', noteError: ''
    });
  },

  syncDetail(no) {
    const raw = platform.getDispute(no);
    if (raw) this.setData({ detail: platform.decorateDispute(raw) });
  },

  /* ---------- 受理 / 转仲裁中 ---------- */
  startReview() {
    const d = this.data.detail;
    if (!d) return;
    platform.updateDispute(d.no, { status: 'reviewing' });
    platform.pushTimeline(d.no, '平台受理，进入仲裁中');
    this.syncDetail(d.no);
    this.refresh();
    wx.showToast({ title: '已受理，进入仲裁中', icon: 'none' });
  },

  /* ---------- 平台说明（对外） ---------- */
  openReply() {
    const d = this.data.detail;
    if (!d) return;
    this.setData({ replyPanel: true, replyText: '' });
  },
  closeReply() { this.setData({ replyPanel: false }); },
  onReplyInput(e) { this.setData({ replyText: e.detail.value }); },
  saveReply() {
    const d = this.data.detail;
    const t = String(this.data.replyText || '').trim();
    if (!d || !t) { wx.showToast({ title: '请填写平台说明', icon: 'none' }); return; }
    platform.pushTimeline(d.no, '平台补充说明：' + t);
    platform.updateDispute(d.no, { platformNote: t });
    this.setData({ replyPanel: false });
    this.syncDetail(d.no);
    wx.showToast({ title: '已记录平台说明', icon: 'none' });
  },

  /* ---------- 仲裁员备注（内部工作记录，带标签） ---------- */
  openNote() {
    const d = this.data.detail;
    if (!d) return;
    this.setData({ notePanel: true, noteText: '', noteTag: '', noteError: '' });
  },
  closeNote() { this.setData({ notePanel: false, noteError: '' }); },
  onNoteInput(e) { this.setData({ noteText: e.detail.value, noteError: '' }); },
  pickNoteTag(e) {
    const t = e.currentTarget.dataset.t;
    this.setData({ noteTag: this.data.noteTag === t ? '' : t });
  },
  saveNote() {
    const d = this.data.detail;
    const t = String(this.data.noteText || '').trim();
    if (!d) return;
    if (!t) { this.setData({ noteError: '请填写备注内容' }); return; }
    const r = platform.addArbNote(d.no, t, this.data.noteTag);
    if (!r.ok) { this.setData({ noteError: r.reason }); return; }
    this.setData({ notePanel: false, noteText: '', noteTag: '' });
    this.syncDetail(d.no);
    wx.showToast({ title: '备注已记录', icon: 'none' });
  },

  /* ---------- 裁决 ---------- */
  openVerdict() {
    const d = this.data.detail;
    if (!d) return;
    // 按争议原因推荐模板：同原因若有多条，优先"部分退款"（居间调解最常见）
    const all = (platform.VERDICT_TEMPLATES || []).filter((t) => t.reason === d.reasonKey);
    const rec = all.find((t) => t.verdict === 'partial') || all[0] || null;
    this.setData({
      verdictPanel: true, verdict: '', refundAmount: '', verdictNote: '',
      verdictError: '', pickedTpl: '', tplPanel: false
    });
    if (rec) this.applyTpl(rec.id, true);
  },
  closeVerdict() { this.setData({ verdictPanel: false, verdictError: '', tplPanel: false }); },

  // 手动选择结论 = 放弃模板套用（避免模板 note/verdict 与手选结论不一致）
  pickVerdict(e) { this.setData({ verdict: e.currentTarget.dataset.v, pickedTpl: '', verdictError: '' }); },
  onRefundInput(e) { this.setData({ refundAmount: e.detail.value, verdictError: '' }); },
  onVerdictNote(e) { this.setData({ verdictNote: e.detail.value }); },

  /* ---------- 裁决模板 ---------- */
  openTpl() { this.setData({ tplPanel: true }); },
  closeTpl() { this.setData({ tplPanel: false }); },
  pickTpl(e) { this.applyTpl(e.currentTarget.dataset.id); },
  // silent=true 时用于进入面板时静默预填推荐模板
  applyTpl(id, silent) {
    const t = (platform.VERDICT_TEMPLATES || []).find((x) => x.id === id);
    if (!t) return;
    const patch = {
      verdict: t.verdict,
      verdictNote: t.note,
      pickedTpl: t.id,
      tplPanel: false,
      verdictError: ''
    };
    // 模板建议"部分退款"：按买家申请金额预填，便于居间调解直接微调
    if (t.verdict === 'partial') {
      const d = this.data.detail;
      const applied = Number((d && d.refundAmount) || 0);
      if (applied > 0) patch.refundAmount = String(applied);
    }
    this.setData(patch);
    if (!silent) wx.showToast({ title: '已套用「' + t.name + '」', icon: 'none' });
  },

  confirmVerdict() {
    const d = this.data.detail;
    if (!d) return;
    const v = this.data.verdict;
    if (!v) { this.setData({ verdictError: '请选择裁决结论' }); return; }
    const amt = Number(this.data.refundAmount || 0);
    if (v === 'partial' && !(amt > 0)) { this.setData({ verdictError: '部分退款需填写退款金额' }); return; }
    if (v === 'partial' && amt > 100000) { this.setData({ verdictError: '退款金额超出上限，请核对' }); return; }
    if (v === 'partial' && amt > Number(d.refundAmount || 0)) {
      this.setData({ verdictError: '部分退款金额不应高于买家申请金额 ¥' + d.refundAmount });
      return;
    }

    const r = platform.resolveDispute(d.no, v, amt, this.data.verdictNote, this.data.pickedTpl);
    if (!r.ok) { this.setData({ verdictError: r.reason }); return; }

    this.setData({ verdictPanel: false, detailOpen: false, detail: null, pickedTpl: '' });
    this.refresh();
    wx.showToast({ title: '裁决已生效', icon: 'success' });
  },

  /* ---------- 结案 ---------- */
  closeCase() {
    const d = this.data.detail;
    if (!d) return;
    wx.showModal({
      title: '确认结案',
      content: '结案后该仲裁单将归档，双方不可再就同一订单发起仲裁。',
      confirmColor: '#B06550',
      success: (res) => {
        if (!res.confirm) return;
        platform.closeDispute(d.no);
        platform.pushTimeline(d.no, '平台结案归档');
        this.setData({ detailOpen: false, detail: null });
        this.refresh();
        wx.showToast({ title: '已结案', icon: 'none' });
      }
    });
  },

  /* ---------- 跳转订单监控 ---------- */
  goOrder() {
    const d = this.data.detail;
    if (!d) return;
    const orderNo = d.orderNo || '';
    this.setData({ detailOpen: false, detail: null });
    wx.navigateTo({ url: '/pages/admin-orders/admin-orders?kw=' + orderNo });
  },
  copyNo() {
    const d = this.data.detail;
    if (!d) return;
    wx.setClipboardData({ data: d.no, success: () => wx.showToast({ title: '仲裁单号已复制', icon: 'none' }) });
  },
  copyEvidence() {
    const d = this.data.detail;
    if (!d) return;
    const lines = (d._evidenceList || []).map((e) => '· ' + e.name + '（' + e._fromText + '）' + (e.note ? ' — ' + e.note : ''));
    if (!lines.length) { wx.showToast({ title: '暂无举证材料', icon: 'none' }); return; }
    wx.setClipboardData({
      data: d.no + ' 举证清单\n' + lines.join('\n'),
      success: () => wx.showToast({ title: '举证清单已复制', icon: 'none' })
    });
  }
});
