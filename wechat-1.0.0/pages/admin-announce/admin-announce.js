const adminGuard = require('../../utils/adminGuard');
// pages/admin-announce/admin-announce.js — 管理员 · 平台公告发布
// 数据全部走 services/content.service（local / remote 由数据源开关决定；
// remote 打 /api/v1/admin/announcements，非管理员 403、未 step-up 40302 由 core/http.js 统一处理）。
//
// 状态机以库为准：草稿 → 待发布（定时）→ 已发布 → 已下架 →（转草稿）
// 页面只做两件事：给出合法按钮 + 把服务端失败原样反馈给管理员，不做任何"本地假成功"。
const platform = require('../../utils/platform');
const content = require('../../services/content.service');

const TABS = [
  { key: 'all', label: '全部' },
  { key: 'published', label: '已发布' },
  { key: 'scheduled', label: '待发布' },
  { key: 'draft', label: '草稿' },
  { key: 'withdrawn', label: '已下架' }
];

// 类型取值必须落在库注释的 4 个值内（notice / rule / activity / maintenance）；
// 原来的「风险提示 warn」库里没有对应值，已取消。
const TYPE_OPTS = [
  { key: 'notice', name: '平台公告' },
  { key: 'activity', name: '活动通知' },
  { key: 'rule', name: '规则变更' },
  { key: 'maintain', name: '系统维护' }
];

const SCOPE_OPTS = [
  { key: 'all', name: '全部用户', desc: '全站顾客与商家均可见' },
  { key: 'shops', name: '仅商家', desc: '仅在商家后台与匠人端展示' },
  { key: 'buyers', name: '仅顾客', desc: '仅在顾客端首页与消息中心展示' }
];

/** 错误提示：服务端 message 直接透出，不吞、不改写成成功文案 */
function toastError(e, fallback) {
  const msg = (e && (e.message || e.errMsg)) || fallback || '操作失败';
  wx.showToast({ title: String(msg).slice(0, 60), icon: 'none', duration: 2500 });
}

Page({
  data: {
    tabs: TABS,
    tab: 'all',
    stats: {},
    list: [],
    loading: false,

    // 编辑面板
    editor: false,
    editKind: '',       // create / edit
    editId: '',
    editTitle: '',
    form: {
      title: '', content: '', type: 'notice', scope: 'all', top: false,
      scheduled: false, scheduledDate: '', scheduledTime: ''
    },
    typeOpts: TYPE_OPTS,
    scopeOpts: SCOPE_OPTS,
    templates: [],
    tplPanel: false,
    editError: '',
    submitting: false,

    // 详情
    detail: null,
    detailOpen: false
  },

  async onLoad() {
    this.setData({ templates: platform.ANNOUNCE_TEMPLATES });
    try {
      const s = platform.loadSettings();
      this.setData({ _defaultScope: s.noticeScope || 'all' });
    } catch (e) { /* 本地设置读不到就用默认定向 */ }
    await this.refresh();
  },

  async onShow() {
    if (!(await this.guardAdmin())) return;
    await this.refresh();
  },

  // 管理员守卫（T0-8）：角色 → 数据源 → 服务端 step-up。
  // 40302（验证过期/撤销）由 core/http.js 统一提示并退回上一页，不跳登录。
  async guardAdmin() {
    return adminGuard.guardAdmin();
  },

  /** 从服务端重新拉列表与统计（写操作后也走这里，不用本地推算结果） */
  async refresh() {
    this.setData({ loading: true });
    try {
      const res = await content.announcements.list({ status: this.data.tab });
      this.setData({
        list: res.list,
        stats: res.stats,
        _tabCounts: res._tabCounts,
        _scopeCounts: res._scopeCounts,
        loading: false
      });
    } catch (e) {
      this.setData({ loading: false });
      toastError(e, '公告列表加载失败');
    }
  },

  switchTab(e) {
    this.setData({ tab: e.currentTarget.dataset.k }, () => this.refresh());
  },
  noop() { /* 阻止穿透 */ },

  /* ---------- 详情 ---------- */
  async openDetail(e) {
    const id = e.currentTarget.dataset.id;
    try {
      const d = await content.announcements.detail(id);
      this.setData({ detail: d, detailOpen: true });
    } catch (err) {
      toastError(err, '公告详情加载失败');
    }
  },
  closeDetail() { this.setData({ detailOpen: false, detail: null }); },

  /* ---------- 新建 / 编辑 ---------- */
  openCreate() {
    this.setData({
      editor: true, editKind: 'create', editId: '', editTitle: '发布新公告',
      form: {
        title: '', content: '', type: 'notice',
        scope: this.data._defaultScope || 'all', top: false,
        scheduled: false, scheduledDate: '', scheduledTime: ''
      },
      editError: ''
    });
  },
  openEdit() {
    const d = this.data.detail;
    if (!d) return;
    let sd = '';
    let st = '';
    if (d.scheduledAt) {
      const dt = new Date(d.scheduledAt);
      const pad = (n) => (n < 10 ? '0' + n : '' + n);
      sd = dt.getFullYear() + '-' + pad(dt.getMonth() + 1) + '-' + pad(dt.getDate());
      st = pad(dt.getHours()) + ':' + pad(dt.getMinutes());
    }
    this.setData({
      editor: true, editKind: 'edit', editId: d.id, editTitle: '编辑公告',
      form: {
        title: d.title, content: d.content, type: d.type, scope: d.scope,
        top: !!d.top, scheduled: !!d.scheduledAt, scheduledDate: sd, scheduledTime: st
      },
      editError: ''
    });
  },
  closeEditor() { this.setData({ editor: false, editError: '', tplPanel: false }); },

  onFormTitle(e) { this.setData({ 'form.title': e.detail.value, editError: '' }); },
  onFormContent(e) { this.setData({ 'form.content': e.detail.value, editError: '' }); },
  pickType(e) { this.setData({ 'form.type': e.currentTarget.dataset.k }); },
  pickScope(e) { this.setData({ 'form.scope': e.currentTarget.dataset.k }); },
  toggleTop() { this.setData({ 'form.top': !this.data.form.top }); },
  toggleScheduled() {
    const on = !this.data.form.scheduled;
    this.setData({ 'form.scheduled': on, editError: '' });
    if (on && !this.data.form.scheduledDate) {
      const d = new Date(Date.now() + 86400000);
      const pad = (n) => (n < 10 ? '0' + n : '' + n);
      this.setData({
        'form.scheduledDate': d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()),
        'form.scheduledTime': '09:00'
      });
    }
  },
  onSchedDate(e) { this.setData({ 'form.scheduledDate': e.detail.value, editError: '' }); },
  onSchedTime(e) { this.setData({ 'form.scheduledTime': e.detail.value, editError: '' }); },

  /* ---------- 模板（纯文案，不产生业务数据） ---------- */
  openTpl() { this.setData({ tplPanel: true }); },
  closeTpl() { this.setData({ tplPanel: false }); },
  useTpl(e) {
    const key = e.currentTarget.dataset.k;
    const t = platform.ANNOUNCE_TEMPLATES.find((x) => x.key === key);
    if (!t) return;
    const d = new Date(Date.now() + 7 * 86400000);
    const pad = (n) => (n < 10 ? '0' + n : '' + n);
    const ds = d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
    const filled = t.content
      .replace('{date}', ds)
      .replace('{name}', '秋日茶器季')
      .replace('{detail}', '无理由退换窗口延长至 7 个自然日、超时未发货纳入信用记录')
      .replace('{detail}', '详见平台规则中心');
    // 模板 key → 库类型：maintain→maintain，rule→rule，activity→activity，
    // 其余（含历史 warn）统一按平台公告落库
    const type = t.key === 'rule' ? 'rule' : (t.key === 'maintain' ? 'maintain' : (t.key === 'activity' ? 'activity' : 'notice'));
    this.setData({
      'form.title': t.title,
      'form.content': filled,
      'form.type': type,
      tplPanel: false,
      editError: ''
    });
    wx.showToast({ title: '已套用模板', icon: 'none' });
  },

  /* ---------- 提交 ---------- */
  async submitEditor() {
    if (this.data.submitting) return;
    const f = this.data.form;
    const title = String(f.title || '').trim();
    const body = String(f.content || '').trim();
    if (!title) { this.setData({ editError: '请填写公告标题' }); return; }
    if (title.length < 4) { this.setData({ editError: '标题不少于 4 个字' }); return; }
    if (!body) { this.setData({ editError: '请填写公告正文' }); return; }
    if (body.length < 10) { this.setData({ editError: '正文不少于 10 个字，请补充说明' }); return; }

    let scheduledAt = 0;
    if (f.scheduled) {
      if (!f.scheduledDate) { this.setData({ editError: '请选择定时发布日期' }); return; }
      const t = f.scheduledTime || '09:00';
      scheduledAt = new Date(f.scheduledDate + 'T' + t + ':00').getTime();
      if (isNaN(scheduledAt)) { this.setData({ editError: '定时时间格式有误' }); return; }
      if (scheduledAt <= Date.now()) { this.setData({ editError: '定时时间需晚于当前时间' }); return; }
    }

    const payload = {
      title, content: body, type: f.type, scope: f.scope, top: !!f.top, scheduledAt
    };

    this.setData({ submitting: true, editError: '' });
    try {
      const vm = this.data.editKind === 'edit'
        ? await content.announcements.update(this.data.editId, payload)
        : await content.announcements.create(payload);

      this.setData({ editor: false, submitting: false });
      if (this.data.detailOpen && this.data.editId === vm.id) {
        this.setData({ detail: vm });
      }
      await this.refresh();
      wx.showToast({
        title: vm.status === 'scheduled' ? '已设为定时发布' : '公告已发布',
        icon: 'success'
      });
    } catch (e) {
      // 失败必须留在面板里并给出真实原因，不关闭、不提示成功
      this.setData({ submitting: false, editError: e && e.message ? e.message : '保存失败，请重试' });
    }
  },

  /* ---------- 状态流转 ---------- */
  async doPublish() {
    const d = this.data.detail;
    if (!d) return;
    try {
      const vm = await content.announcements.publish(d.id);
      this.setData({ detail: vm });
      await this.refresh();
      wx.showToast({ title: '公告已发布', icon: 'success' });
    } catch (e) {
      toastError(e, '发布失败');
    }
  },

  async doWithdraw() {
    const d = this.data.detail;
    if (!d) return;
    try {
      const vm = await content.announcements.withdraw(d.id);
      this.setData({ detail: vm });
      await this.refresh();
      wx.showToast({ title: '公告已下架', icon: 'none' });
    } catch (e) {
      toastError(e, '下架失败');
    }
  },

  async doRestore() {
    const d = this.data.detail;
    if (!d) return;
    try {
      const vm = await content.announcements.restore(d.id);
      this.setData({ detail: vm });
      await this.refresh();
      wx.showToast({ title: '已转为草稿，可重新编辑', icon: 'none' });
    } catch (e) {
      toastError(e, '转草稿失败');
    }
  },

  doDelete() {
    const d = this.data.detail;
    if (!d) return;
    wx.showModal({
      title: '删除公告',
      content: '「' + d.title + '」将被永久移除，操作不可撤销。',
      confirmColor: '#C0392B',
      success: async (res) => {
        if (!res.confirm) return;
        try {
          await content.announcements.remove(d.id);
          this.setData({ detailOpen: false, detail: null });
          await this.refresh();
          wx.showToast({ title: '公告已删除', icon: 'none' });
        } catch (e) {
          // 已发布等不可删状态：服务端 409 的原因原样展示
          toastError(e, '删除失败');
        }
      }
    });
  },

  copyTitle() {
    const d = this.data.detail;
    if (!d) return;
    wx.setClipboardData({ data: d.title, success: () => wx.showToast({ title: '标题已复制', icon: 'none' }) });
  }
});
