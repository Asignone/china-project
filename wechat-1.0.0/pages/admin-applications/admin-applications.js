// pages/admin-applications/admin-applications.js — 平台 · 入驻申请审核（P0-2 · ZC-044）
//
// 开店闭环的唯一审批入口：商家提交入驻申请后在此通过/驳回，
// 通过后由后端授予 artisan 角色并开通店铺。
const adminGuard = require('../../utils/adminGuard');
const svc = require('../../services/shopApplicationAdmin.service');

const TABS = [
  { key: 'pending', label: '待审核' },
  { key: 'all', label: '全部' },
  { key: 'approved', label: '已通过' },
  { key: 'rejected', label: '已驳回' },
  { key: 'withdrawn', label: '已撤回' }
];

Page({
  data: {
    tabs: TABS,
    status: 'pending',
    keyword: '',
    loading: true,
    errorText: '',
    list: [],
    total: 0,
    page: 1,
    pageSize: 20,
    hasMore: false,
    // 审批面板
    decidePanel: false,
    deciding: null,       // 当前审批的申请
    decision: '',         // approved / rejected
    note: '',
    noteError: ''
  },

  async onLoad() {
    if (!(await adminGuard.guardAdmin())) return;
    this.refresh();
  },

  async onPullDownRefresh() {
    await this.refresh();
    wx.stopPullDownRefresh();
  },

  async refresh() {
    this.setData({ loading: true, errorText: '', page: 1 });
    const res = await svc.list({ status: this.data.status, keyword: this.data.keyword, page: 1, pageSize: this.data.pageSize });
    if (res.unavailable) {
      this.setData({ loading: false, errorText: '当前为本地数据源，入驻审核仅支持远端', list: [], total: 0, hasMore: false });
      return;
    }
    this.setData({
      loading: false, list: res.list, total: res.total,
      hasMore: res.list.length < res.total
    });
  },

  async loadMore() {
    if (!this.data.hasMore || this.data.loading) return;
    const page = this.data.page + 1;
    this.setData({ loading: true });
    const res = await svc.list({ status: this.data.status, keyword: this.data.keyword, page, pageSize: this.data.pageSize });
    this.setData({
      loading: false, page,
      list: this.data.list.concat(res.list),
      total: res.total,
      hasMore: (this.data.list.length + res.list.length) < res.total
    });
  },

  switchTab(e) {
    this.setData({ status: e.currentTarget.dataset.k }, () => this.refresh());
  },
  onSearchInput(e) { this.setData({ keyword: e.detail.value }); },
  onSearch() { this.refresh(); },
  clearSearch() { this.setData({ keyword: '' }, () => this.refresh()); },

  /* ---------- 审批 ---------- */
  openDecide(e) {
    const applyNo = e.currentTarget.dataset.no;
    const item = this.data.list.find((a) => a.applyNo === applyNo);
    if (!item || !item._canDecide) return;
    this.setData({ decidePanel: true, deciding: item, decision: '', note: '', noteError: '' });
  },
  closeDecide() { this.setData({ decidePanel: false, deciding: null, decision: '', note: '', noteError: '' }); },
  noop() { /* 阻止穿透 */ },
  pickDecision(e) { this.setData({ decision: e.currentTarget.dataset.d, noteError: '' }); },
  onNoteInput(e) { this.setData({ note: e.detail.value, noteError: '' }); },

  async confirmDecide() {
    const d = this.data.deciding;
    const decision = this.data.decision;
    if (!d || !decision) { wx.showToast({ title: '请选择通过或驳回', icon: 'none' }); return; }
    const note = this.data.note.trim();
    if (decision === 'rejected' && !note) { this.setData({ noteError: '驳回必须填写原因' }); return; }

    const res = await svc.decide(d.applyNo, decision, note);
    if (!res.ok) { this.setData({ noteError: res.reason || '操作失败' }); return; }
    wx.showToast({ title: decision === 'approved' ? '已通过入驻' : '已驳回申请', icon: 'success' });
    this.closeDecide();
    this.refresh();
  },

  /* ---------- 跳转 ---------- */
  goShop(e) {
    const sid = e.currentTarget.dataset.sid;
    if (sid) wx.navigateTo({ url: `/pages/shop/shop?sid=${sid}` });
  },
  copyNo(e) {
    wx.setClipboardData({ data: e.currentTarget.dataset.no });
  }
});
