const adminGuard = require('../../utils/adminGuard');
// pages/admin-operations/admin-operations.js — 管理员 · 运营日历与活动
// 数据全部走 services/content.service（remote 打 /api/v1/admin/activities）。
//
// 状态机以库为准：draft（筹备中）→ enrolling（报名中）→ online（进行中）→ ended（已结束）。
// 历史页面用过 5 段（draft→enroll→review→online→ended），其中 "review（审核中）"
// 在 operation_activity.status 里没有对应取值——报名审核是 activity_application 的维度，
// 因此本次接入取消该阶段，待审数量仍以"待审报名 N 条"展示，不丢失信息。
const content = require('../../services/content.service');

const TABS = [
  { key: 'calendar', label: '运营日历' },
  { key: 'all', label: '全部活动' },
  { key: 'draft', label: '筹备中' },
  { key: 'enroll', label: '报名中' },
  { key: 'online', label: '进行中' },
  { key: 'ended', label: '已结束' }
];

// 活动类型对齐库取值（discount / new_arrival / festival / live），不再使用页面自定义的 5 类
const TYPE_OPTS = [
  { key: 'discount', name: '折扣活动' },
  { key: 'new_arrival', name: '上新活动' },
  { key: 'festival', name: '节庆活动' },
  { key: 'live', name: '直播活动' }
];

function toastError(e, fallback) {
  const msg = (e && (e.message || e.errMsg)) || fallback || '操作失败';
  wx.showToast({ title: String(msg).slice(0, 60), icon: 'none', duration: 2500 });
}

Page({
  data: {
    tabs: TABS,
    tab: 'calendar',
    stats: {},

    // 日历
    cal: null,
    calMarks: {},

    list: [],
    allList: [],
    loading: false,

    // 活动编辑面板
    editor: false,
    editKind: '',            // create / edit
    editId: '',
    editTitle: '',
    form: { title: '', type: 'festival', desc: '', startAt: '', endAt: '', slots: '40', minDiscount: '' },
    typeOpts: TYPE_OPTS,
    editError: '',
    submitting: false,

    // 活动详情
    detail: null,
    detailOpen: false,

    // 报名审核面板
    joinPanel: false,
    joinList: [],
    joinChecked: [],
    joinNote: '',
    joinBusy: false,

    // 效果回收面板
    resultPanel: false,
    resultForm: { gmv: '', orders: '', buyers: '', note: '' },
    resultError: '',
    resultBusy: false,

    // 通用确认
    confirmPanel: false,
    confirmTitle: '',
    confirmText: '',
    confirmAction: ''
  },

  async onLoad() {
    this.buildCalendar(new Date().getFullYear(), new Date().getMonth());
    await this.refresh();
  },

  async onShow() {
    if (!(await this.guardAdmin())) return;
    await this.refresh();
  },

  async guardAdmin() {
    return adminGuard.guardAdmin();
  },

  /** 一次取全量（管理台量级小），状态筛选在本地完成，保证日历与列表同源 */
  async refresh() {
    this.setData({ loading: true });
    try {
      const res = await content.activities.list({ status: 'all', pageSize: 100 });
      const all = res.list || [];
      const tab = this.data.tab;
      const list = (tab === 'all' || tab === 'calendar') ? all : all.filter((a) => a.status === tab);

      const marks = {};
      all.forEach((a) => {
        if (!a.startAt) return;
        marks[a.startAt] = marks[a.startAt] || [];
        marks[a.startAt].push({ id: a.id, title: a.title, cls: a._statusCls, _isStart: true });
        if (a.endAt && a.endAt !== a.startAt) {
          marks[a.endAt] = marks[a.endAt] || [];
          marks[a.endAt].push({ id: a.id, title: a.title, cls: a._statusCls, _isEnd: true });
        }
      });

      this.setData({
        allList: all,
        list,
        calMarks: marks,
        stats: res.stats,
        _tabCounts: res._tabCounts,
        loading: false
      });
      this.applyCalMarks();
    } catch (e) {
      this.setData({ loading: false });
      toastError(e, '活动列表加载失败');
    }
  },

  /* ---------- 日历 ---------- */
  buildCalendar(year, month) {
    const first = new Date(year, month, 1);
    const daysInMonth = new Date(year, month + 1, 0).getDate();
    const lead = (first.getDay() + 6) % 7;
    const cells = [];
    for (let i = 0; i < lead; i++) cells.push({ key: 'p' + i, _empty: true });
    const pad = (n) => (n < 10 ? '0' + n : '' + n);
    for (let d = 1; d <= daysInMonth; d++) {
      const ds = year + '-' + pad(month + 1) + '-' + pad(d);
      cells.push({ key: ds, day: d, date: ds, _today: ds === this.todayStr() });
    }
    this.setData({
      cal: {
        year, month,
        label: year + ' 年 ' + (month + 1) + ' 月',
        cells,
        _weekdays: ['一', '二', '三', '四', '五', '六', '日']
      }
    });
  },

  todayStr() {
    const d = new Date();
    const pad = (n) => (n < 10 ? '0' + n : '' + n);
    return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
  },

  applyCalMarks() {
    const cal = this.data.cal;
    if (!cal) return;
    const marks = this.data.calMarks;
    const cells = cal.cells.map((c) => Object.assign({}, c, {
      marks: c._empty ? [] : (marks[c.date] || []),
      _hasMark: !c._empty && (marks[c.date] || []).length > 0
    }));
    this.setData({ 'cal.cells': cells });
  },

  prevMonth() {
    const cal = this.data.cal;
    const m = cal.month - 1;
    const y = m < 0 ? cal.year - 1 : cal.year;
    this.buildCalendar(y, m < 0 ? 11 : m);
    this.applyCalMarks();
  },
  nextMonth() {
    const cal = this.data.cal;
    const m = cal.month + 1;
    const y = m > 11 ? cal.year + 1 : cal.year;
    this.buildCalendar(y, m > 11 ? 0 : m);
    this.applyCalMarks();
  },
  tapDay(e) {
    const date = e.currentTarget.dataset.date;
    const marks = this.data.calMarks[date] || [];
    if (!marks.length) return;
    this.openDetail({ currentTarget: { dataset: { id: marks[0].id } } });
  },

  switchTab(e) {
    this.setData({ tab: e.currentTarget.dataset.k }, () => this.refresh());
  },
  noop() { /* 阻止穿透 */ },

  /* ---------- 详情 ---------- */
  async openDetail(e) {
    const id = e.currentTarget.dataset.id;
    try {
      const d = await content.activities.detail(id);
      this.setData({ detail: d, detailOpen: true });
    } catch (err) {
      toastError(err, '活动详情加载失败');
    }
  },
  closeDetail() { this.setData({ detailOpen: false, detail: null }); },

  // 详情里每次写操作后统一从服务端重取，避免"按钮状态"和库里不一致
  async reloadDetail(id) {
    try {
      const d = await content.activities.detail(id);
      this.setData({ detail: d });
      return d;
    } catch (e) {
      toastError(e, '活动详情刷新失败');
      return null;
    }
  },

  /* ---------- 状态流转 ---------- */
  async advanceStatus() {
    const d = this.data.detail;
    if (!d || !d._flow) return;
    try {
      const vm = await content.activities.changeStatus(d.id, d._flow.next);
      this.setData({ detail: vm });
      await this.refresh();
      wx.showToast({ title: '已更新为「' + vm._statusText + '」', icon: 'none' });
    } catch (e) {
      // 典型失败：无商家审核通过却点"上线活动"→ 服务端 409，原样提示
      toastError(e, '状态变更失败');
    }
  },

  /* ---------- 新建 / 编辑 ---------- */
  openCreate() {
    this.setData({
      editor: true, editKind: 'create', editId: '', editTitle: '新建运营活动',
      form: { title: '', type: 'festival', desc: '', startAt: this.todayStr(), endAt: '', slots: '40', minDiscount: '' },
      editError: ''
    });
  },
  openEdit() {
    const d = this.data.detail;
    if (!d) return;
    this.setData({
      editor: true, editKind: 'edit', editId: d.id, editTitle: '编辑运营活动',
      form: {
        title: d.title, type: d.type, desc: d.desc || '',
        startAt: d.startAt, endAt: d.endAt,
        slots: String(d.slots || 0), minDiscount: d.minDiscount ? String(d.minDiscount) : ''
      },
      editError: ''
    });
  },
  closeEditor() { this.setData({ editor: false, editError: '' }); },

  onFormTitle(e) { this.setData({ 'form.title': e.detail.value, editError: '' }); },
  onFormDesc(e) { this.setData({ 'form.desc': e.detail.value }); },
  onFormSlots(e) { this.setData({ 'form.slots': e.detail.value, editError: '' }); },
  onFormDiscount(e) { this.setData({ 'form.minDiscount': e.detail.value, editError: '' }); },
  pickType(e) { this.setData({ 'form.type': e.currentTarget.dataset.k }); },
  onStartDate(e) { this.setData({ 'form.startAt': e.detail.value, editError: '' }); },
  onEndDate(e) { this.setData({ 'form.endAt': e.detail.value, editError: '' }); },

  async submitEditor() {
    if (this.data.submitting) return;
    const f = this.data.form;
    const title = String(f.title || '').trim();
    if (!title) { this.setData({ editError: '请填写活动名称' }); return; }
    if (!f.startAt || !f.endAt) { this.setData({ editError: '请选择活动起止日期' }); return; }
    if (f.endAt < f.startAt) { this.setData({ editError: '结束日期需晚于开始日期' }); return; }
    const slots = Number(f.slots);
    if (!(slots > 0)) { this.setData({ editError: '报名席位需为大于 0 的整数' }); return; }
    const discount = f.minDiscount === '' ? 0 : Number(f.minDiscount);
    if (f.minDiscount !== '' && (!(discount > 0) || discount > 10)) {
      this.setData({ editError: '折扣需在 0–10 之间（如 8.5 表示 8.5 折）' }); return;
    }

    const payload = {
      title, type: f.type, desc: f.desc, startAt: f.startAt, endAt: f.endAt,
      slots, minDiscount: discount
    };

    this.setData({ submitting: true, editError: '' });
    try {
      const vm = this.data.editKind === 'edit'
        ? await content.activities.update(this.data.editId, payload)
        : await content.activities.create(payload);

      this.setData({ editor: false, submitting: false });
      if (this.data.detailOpen && this.data.editId === vm.id) {
        this.setData({ detail: vm });
      }
      await this.refresh();
      wx.showToast({ title: this.data.editKind === 'edit' ? '活动已更新' : '活动已创建', icon: 'success' });
    } catch (e) {
      this.setData({ submitting: false, editError: (e && e.message) || '保存失败，请重试' });
    }
  },

  /* ---------- 删除 ---------- */
  delActivity() {
    const d = this.data.detail;
    if (!d) return;
    this.openConfirm('删除活动', '「' + d.title + '」及其 ' + d._joinCount + ' 条报名记录将被移除，操作不可撤销。', 'delete');
  },
  openConfirm(title, text, action) {
    this.setData({ confirmPanel: true, confirmTitle: title, confirmText: text, confirmAction: action });
  },
  closeConfirm() { this.setData({ confirmPanel: false }); },
  async doConfirm() {
    const d = this.data.detail;
    if (this.data.confirmAction !== 'delete' || !d) {
      this.setData({ confirmPanel: false });
      return;
    }
    try {
      await content.activities.remove(d.id);
      this.setData({ confirmPanel: false, detailOpen: false, detail: null });
      await this.refresh();
      wx.showToast({ title: '活动已删除', icon: 'none' });
    } catch (e) {
      this.setData({ confirmPanel: false });
      toastError(e, '删除失败');
    }
  },

  /* ---------- 报名审核 ---------- */
  openJoinPanel() {
    const d = this.data.detail;
    if (!d) return;
    this.setData({
      joinPanel: true,
      joinList: d._joinList,
      joinChecked: [],
      joinNote: ''
    });
  },
  closeJoinPanel() { this.setData({ joinPanel: false }); },

  toggleJoinCheck(e) {
    const id = e.currentTarget.dataset.id;
    const arr = this.data.joinChecked.slice();
    const i = arr.indexOf(id);
    if (i >= 0) arr.splice(i, 1); else arr.push(id);
    this.setData({ joinChecked: arr });
  },
  checkAllPending() {
    const pend = this.data.joinList.filter((j) => j._pending).map((j) => j.id);
    const all = this.data.joinChecked.length === pend.length && pend.length > 0;
    this.setData({ joinChecked: all ? [] : pend });
  },
  onJoinNote(e) { this.setData({ joinNote: e.detail.value }); },

  async reviewOne(e) {
    const pass = e.currentTarget.dataset.pass === 'true' || e.currentTarget.dataset.pass === true;
    const id = e.currentTarget.dataset.id;
    const d = this.data.detail;
    if (!d || this.data.joinBusy) return;
    if (!pass && !String(this.data.joinNote || '').trim()) {
      wx.showToast({ title: '驳回请先填写审核意见', icon: 'none' });
      return;
    }
    this.setData({ joinBusy: true });
    try {
      await content.activities.reviewApplication(d.id, id, pass, this.data.joinNote);
      const nd = await this.reloadDetail(d.id);
      this.setData({
        joinBusy: false,
        joinList: nd ? nd._joinList : this.data.joinList,
        _pendingJoinCount: nd ? nd._pendingCount : 0
      });
      await this.refresh();
      wx.showToast({ title: pass ? '已通过报名' : '已驳回报名', icon: 'none' });
    } catch (err) {
      this.setData({ joinBusy: false });
      toastError(err, '审核失败');
    }
  },

  async batchReview(e) {
    const pass = e.currentTarget.dataset.pass === 'true' || e.currentTarget.dataset.pass === true;
    const d = this.data.detail;
    if (!d || this.data.joinBusy) return;
    if (!this.data.joinChecked.length) { wx.showToast({ title: '请先勾选报名商家', icon: 'none' }); return; }
    this.setData({ joinBusy: true });
    try {
      const count = await content.activities.batchReview(d.id, this.data.joinChecked, pass);
      const nd = await this.reloadDetail(d.id);
      this.setData({
        joinBusy: false,
        joinChecked: [],
        joinList: nd ? nd._joinList : this.data.joinList
      });
      await this.refresh();
      // 只报服务端实际处理条数（并发下可能小于勾选数），不夸大
      wx.showToast({ title: '已' + (pass ? '通过' : '驳回') + ' ' + count + ' 家', icon: 'none' });
    } catch (err) {
      this.setData({ joinBusy: false });
      toastError(err, '批量审核失败');
    }
  },

  /* ---------- 商家报名（平台代报名） ---------- */
  async openJoinAdd() {
    const d = this.data.detail;
    if (!d) return;
    if (d.status !== 'enroll') { wx.showToast({ title: '当前不在报名期', icon: 'none' }); return; }
    try {
      const shops = await content.activities.shopOptions();
      if (!shops.length) { wx.showToast({ title: '暂无可报名店铺', icon: 'none' }); return; }
      wx.showActionSheet({
        itemList: shops.slice(0, 6).map((s) => s.name),
        success: async (res) => {
          const s = shops[res.tapIndex];
          if (!s) return;
          try {
            await content.activities.addApplication(d.id, { id: s.id, sid: s.sid, name: s.name, worksCount: 0, discount: 0 });
            const nd = await this.reloadDetail(d.id);
            this.setData({ joinList: nd ? nd._joinList : this.data.joinList });
            await this.refresh();
            wx.showToast({ title: '已添加报名商家', icon: 'success' });
          } catch (err) {
            toastError(err, '报名失败');
          }
        }
      });
    } catch (e) {
      toastError(e, '店铺列表加载失败');
    }
  },

  /* ---------- 效果回收 ---------- */
  openResult() {
    const d = this.data.detail;
    if (!d) return;
    this.setData({
      resultPanel: true,
      resultForm: { gmv: '', orders: '', buyers: '', note: '' },
      resultError: ''
    });
  },
  closeResult() { this.setData({ resultPanel: false, resultError: '' }); },
  onResultGmv(e) { this.setData({ 'resultForm.gmv': e.detail.value, resultError: '' }); },
  onResultOrders(e) { this.setData({ 'resultForm.orders': e.detail.value, resultError: '' }); },
  onResultBuyers(e) { this.setData({ 'resultForm.buyers': e.detail.value, resultError: '' }); },
  onResultNote(e) { this.setData({ 'resultForm.note': e.detail.value }); },

  async saveResult() {
    const d = this.data.detail;
    if (!d || this.data.resultBusy) return;
    const f = this.data.resultForm;
    const gmv = Number(f.gmv || 0);
    const orders = Number(f.orders || 0);
    if (!(gmv > 0)) { this.setData({ resultError: '请填写活动期间 GMV' }); return; }
    if (!(orders > 0)) { this.setData({ resultError: '请填写活动订单数' }); return; }
    if (orders > 1000000) { this.setData({ resultError: '订单数超出合理范围，请核对' }); return; }

    this.setData({ resultBusy: true });
    try {
      const vm = await content.activities.collectResult(d.id, {
        gmv, orders, buyers: Number(f.buyers || 0), note: f.note
      });
      this.setData({ resultBusy: false, resultPanel: false, detail: vm });
      await this.refresh();
      wx.showToast({ title: '效果数据已回收', icon: 'success' });
    } catch (e) {
      this.setData({ resultBusy: false, resultError: (e && e.message) || '回收失败，请重试' });
    }
  },

  copyId() {
    const d = this.data.detail;
    if (!d) return;
    const no = d.no || String(d.id);
    wx.setClipboardData({ data: no, success: () => wx.showToast({ title: '活动编号已复制', icon: 'none' }) });
  }
});
