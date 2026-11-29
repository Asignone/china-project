const adminGuard = require('../../utils/adminGuard');
// pages/admin-coupons/admin-coupons.js — 管理员·优惠券管理（P0-2 · ZC-033）
// 数据来源：后端 /coupons/templates 全套读写接口（管理员看全量含停用/过期）。
// 字段契约：后端 couponType/thresholdAmount/discountValue/discountUnit/totalQuantity/perUserLimit/startsAt/endsAt/scopes[]，
//          页面表单用前端词汇 type/threshold/amount/total/perUser/startAt/endAt/scene，在此做双向转换。
const couponService = require('../../services/coupon.service');
const env = require('../../config/env');

const TYPE_OPTS = [
  { id: 'full',     name: '满减券' },
  { id: 'discount', name: '折扣券' },
  { id: 'free',     name: '无门槛券' }
];
const SCENE_OPTS = [
  { id: 'all',    name: '全部场景' },
  { id: 'tea',    name: '茶事雅集' },
  { id: 'dining', name: '酒食之器' },
  { id: 'study',  name: '文房清供' },
  { id: 'space',  name: '空间陈设' },
  { id: 'wear',   name: '随身佩戴' }
];

/** 表单 → 后端 payload（字段名 + discountUnit 转换） */
function toBackend(f) {
  const couponType = f.type;
  // discount 类型：前端 amount=90 表示 9 折 → 后端 discountValue=9000、unit=rate_bp
  // full/free：前端 amount=金额 → 后端 discountValue=金额、unit=amount_off
  const isDiscount = couponType === 'discount';
  const payload = {
    couponType,
    name: (f.name || '').trim(),
    thresholdAmount: Number(f.threshold || 0),
    discountValue: isDiscount ? Math.round(Number(f.amount || 0) * 100) : Number(f.amount || 0),
    discountUnit: isDiscount ? 'rate_bp' : 'amount_off',
    totalQuantity: Number(f.total || 0),
    perUserLimit: Math.max(1, Number(f.perUser || 1)),
    note: (f.note || '').trim(),
    startsAt: f.startAt ? f.startAt + 'T00:00:00' : null,
    endsAt: f.endAt ? f.endAt + 'T23:59:59' : null
  };
  if (f.scene && f.scene !== 'all') {
    payload.scopes = [{ scopeType: 'scene', scopeRefId: f.scene }];
  }
  return payload;
}

Page({
  data: {
    list: [],
    metrics: { tplTotal: 0, claimed: 0, used: 0, totalDiscount: 0 },
    typeOpts: TYPE_OPTS,
    sceneOpts: SCENE_OPTS,
    unavailable: false,

    // 编辑器
    editor: false,
    form: {
      id: '',
      type: 'full',
      name: '',
      threshold: 99,
      amount: 30,
      total: 0,
      perUser: 1,
      startAt: '2026-01-01',
      endAt: '2026-12-31',
      scene: 'all',
      note: ''
    },
    editError: ''
  },

  onLoad() {
    this.refresh();
  },

  async onShow() {
    if (!(await this.guardAdmin())) return;
    this.refresh();
  },

  async guardAdmin() {
    return adminGuard.guardAdmin();
  },

  async refresh() {
    const list = (await couponService.listTemplates({})).map((t) => this.decoate(t));
    const metrics = this.computeMetrics(list);
    this.setData({ list, metrics, unavailable: false });
  },

  decoate(t) {
    const issued = t.total || 0;
    const claimed = t.claimed || 0;
    const used = t.used || 0;
    return Object.assign({}, t, {
      _typeText: (TYPE_OPTS.find((o) => o.id === t.type) || {}).name || t.type,
      _sceneText: this.sceneText(t.scene),
      _claimRate: issued ? Math.round(claimed / issued * 100) : 0,
      _useRate: claimed ? Math.round(used / claimed * 100) : 0,
      _face: t.type === 'discount' ? (Number(t.amount || 100) / 10).toFixed(1) + '折' : '¥' + (t.amount || 0)
    });
  },

  computeMetrics(list) {
    const tplTotal = list.length;
    const claimed = list.reduce((s, t) => s + (t.claimed || 0), 0);
    const used = list.reduce((s, t) => s + (t.used || 0), 0);
    return { tplTotal, claimed, used, totalDiscount: 0 };
  },

  sceneText(id) {
    const found = SCENE_OPTS.find((s) => s.id === id);
    return found ? found.name : id;
  },

  syncForm(form) {
    const ti = TYPE_OPTS.findIndex((o) => o.id === form.type);
    const t = TYPE_OPTS[ti >= 0 ? ti : 0];
    return Object.assign({}, form, {
      _typeIndex: ti >= 0 ? ti : 0,
      _typeText: t.name,
      _sceneText: this.sceneText(form.scene)
    });
  },

  /* ---------- 编辑器 ---------- */
  openNew() {
    this.setData({
      editor: true,
      form: this.syncForm({
        id: '', type: 'full', name: '', threshold: 99, amount: 30,
        total: 0, perUser: 1, startAt: '2026-01-01', endAt: '2026-12-31',
        scene: 'all', note: ''
      }),
      editError: ''
    });
  },
  async openEdit(e) {
    const id = e.currentTarget.dataset.id;
    const t = await couponService.getTemplate(id);
    if (!t) return;
    this.setData({
      editor: true,
      form: this.syncForm(Object.assign({}, t)),
      editError: ''
    });
  },
  closeEditor() { this.setData({ editor: false }); },

  onType(e) { this.setData({ form: this.syncForm(Object.assign({}, this.data.form, { type: TYPE_OPTS[e.detail.value].id })) }); },
  onScene(e) { this.setData({ form: this.syncForm(Object.assign({}, this.data.form, { scene: SCENE_OPTS[e.detail.value].id })) }); },
  onName(e) { this.setData({ 'form.name': e.detail.value }); },
  onThreshold(e) { this.setData({ 'form.threshold': Number(e.detail.value || 0) }); },
  onAmount(e) { this.setData({ 'form.amount': Number(e.detail.value || 0) }); },
  onTotal(e) { this.setData({ 'form.total': Number(e.detail.value || 0) }); },
  onPerUser(e) { this.setData({ 'form.perUser': Math.max(1, Number(e.detail.value || 1)) }); },
  onStart(e) { this.setData({ 'form.startAt': e.detail.value }); },
  onEnd(e) { this.setData({ 'form.endAt': e.detail.value }); },
  onNote(e) { this.setData({ 'form.note': e.detail.value }); },

  async save() {
    const f = this.data.form;
    if (!f.name || !f.name.trim()) {
      this.setData({ editError: '请输入券名称' }); return;
    }
    if (f.type !== 'discount' && Number(f.amount) <= 0) {
      this.setData({ editError: '请输入大于 0 的面额' }); return;
    }
    if (f.type === 'discount' && (Number(f.amount) <= 0 || Number(f.amount) >= 100)) {
      this.setData({ editError: '折扣值应在 1-99 之间（90=9折）' }); return;
    }
    if (f.type === 'full' && Number(f.threshold) <= 0) {
      this.setData({ editError: '满减券请设置大于 0 的使用门槛' }); return;
    }

    const payload = toBackend(f);
    let ok = false;
    if (f.id) {
      const r = await couponService.updateTemplate(f.id, payload);
      ok = !!r;
    } else {
      const r = await couponService.createTemplate(payload);
      ok = !!r;
    }
    if (!ok) {
      this.setData({ editError: '保存失败，请重试' });
      return;
    }
    this.setData({ editor: false });
    await this.refresh();
    wx.showToast({ title: '已保存', icon: 'success' });
  },

  async toggle(e) {
    const id = e.currentTarget.dataset.id;
    const t = this.data.list.find((x) => x.id === id);
    await couponService.toggleTemplate(id, !(t && t.enabled));
    await this.refresh();
    wx.showToast({ title: t && t.enabled ? '已下架' : '已上架', icon: 'none' });
  },

  remove(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '删除券模板',
      content: '已领取的顾客券不会同步删除（核销/查看仍可用）。确认删除该模板？',
      confirmColor: '#C0392B',
      success: async (r) => {
        if (!r.confirm) return;
        const ok = await couponService.removeTemplate(id);
        if (!ok) { wx.showToast({ title: '删除失败', icon: 'none' }); return; }
        await this.refresh();
        wx.showToast({ title: '已删除', icon: 'none' });
      }
    });
  },

  /* ---------- 统计 ---------- */
  exportBill() {
    wx.showToast({ title: '对账单导出暂未接入', icon: 'none' });
  }
});