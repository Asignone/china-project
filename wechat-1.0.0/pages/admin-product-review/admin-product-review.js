// pages/admin-product-review/admin-product-review.js — 平台 · 商品审核详情（P3-B）
//
// 数据来源：
//   GET  /api/v1/admin/products/{id}        详情（资料 + 全部媒体 + 审核历史）
//   POST /api/v1/admin/products/{id}/audit  通过 / 驳回
//
// 审核动作只有两个，且只在 status=pending 时出现：
//   · 通过 → on_sale（后端置 published_at，C 端立即可见）
//   · 驳回 → rejected（原因必填，≤512 字，商家可见）
//
// 防重复：页面 submitting 锁 + service 在途集合 + 服务端 409 三道；
// 任何一道拦下都不显示成功，也不把本地状态改成成功态。
const adminGuard = require('../../utils/adminGuard');
const productReview = require('../../services/productReview.service');

Page({
  data: {
    id: '',
    loading: true,
    errorText: '',
    detail: null,

    activeImg: 0,
    submitting: false,

    // 驳回面板
    rejectOpen: false,
    rejectReason: '',
    rejectError: '',
    reasonLen: 0,
    reasonMax: productReview.REJECT_REASON_MAX,
    quickReasons: productReview.QUICK_REASONS,

    // 审核结果（成功后就地展示，不依赖再次请求）
    result: null
  },

  onLoad(options) {
    this.setData({ id: (options && options.id) || '' });
  },

  async onShow() {
    if (!(await adminGuard.guardAdmin())) {
      this.setData({ loading: false });
      return;
    }
    if (this.loadedOnce) return;   // 从后台切回不覆盖审核结果
    await this.load();
  },

  onPullDownRefresh() {
    this.load().then(() => wx.stopPullDownRefresh());
  },

  /* ============================================================
   * 读
   * ============================================================ */

  async load() {
    const id = this.data.id;
    if (!id) {
      this.setData({ loading: false, errorText: '缺少作品编号，请从审核队列进入' });
      return;
    }
    this.setData({ loading: true, errorText: '', result: null });
    try {
      const d = await productReview.detail(id);
      this.loadedOnce = true;
      this.setData({ loading: false, detail: d, activeImg: 0 });
    } catch (e) {
      this.setData({
        loading: false,
        detail: null,
        errorText: (e && e.message) || '作品详情加载失败'
      });
    }
  },

  retry() {
    this.load();
  },

  /* ============================================================
   * 媒体
   * ============================================================ */

  onSwiperChange(e) {
    this.setData({ activeImg: Number((e.detail && e.detail.current) || 0) });
  },

  previewImg(e) {
    const d = this.data.detail;
    if (!d || !d.imgs || !d.imgs.length) return;
    const urls = d.imgs.map((x) => x.url);
    wx.previewImage({ urls, current: e.currentTarget.dataset.url || urls[0] });
  },

  previewIntro(e) {
    const d = this.data.detail;
    if (!d || !d.introImgs || !d.introImgs.length) return;
    const urls = d.introImgs.map((x) => x.url);
    wx.previewImage({ urls, current: e.currentTarget.dataset.url || urls[0] });
  },

  openVideo() {
    const d = this.data.detail;
    const v = d && d.video;
    if (!v || !v.url) return;
    if (wx.previewMedia) {
      wx.previewMedia({ sources: [{ url: v.url, type: 'video', poster: v.poster || '' }] });
      return;
    }
    wx.previewImage({ urls: [v.poster || v.url] });
  },

  copyNo() {
    const d = this.data.detail;
    const no = d && d.productNo;
    if (!no) return;
    wx.setClipboardData({ data: no, success: () => wx.showToast({ title: '编号已复制', icon: 'none' }) });
  },

  /* ============================================================
   * 通过
   * ============================================================ */

  onApprove() {
    const d = this.data.detail;
    if (!d || this.data.submitting) return;
    if (!d.canAudit) {
      wx.showToast({ title: '该作品已处理，请刷新', icon: 'none' });
      return;
    }
    wx.showModal({
      title: '通过审核',
      content: '《' + (d.title || '该作品') + '》将置为在售，C 端立即可见。确认通过？',
      confirmColor: '#B06550',
      success: (r) => {
        if (r.confirm) this.doAudit(productReview.DECISION.APPROVE, '');
      }
    });
  },

  /* ============================================================
   * 驳回
   * ============================================================ */

  openReject() {
    const d = this.data.detail;
    if (!d || this.data.submitting) return;
    if (!d.canAudit) {
      wx.showToast({ title: '该作品已处理，请刷新', icon: 'none' });
      return;
    }
    this.setData({ rejectOpen: true, rejectError: '' });
  },

  closeReject() {
    if (this.data.submitting) return;
    this.setData({ rejectOpen: false, rejectError: '' });
  },

  onReasonInput(e) {
    const v = e.detail.value || '';
    this.setData({ rejectReason: v, reasonLen: v.length, rejectError: '' });
  },

  pickQuickReason(e) {
    const text = e.currentTarget.dataset.text || '';
    const cur = String(this.data.rejectReason || '').trim();
    const next = cur ? cur + '；' + text : text;
    if (next.length > this.data.reasonMax) {
      this.setData({ rejectError: '驳回原因不能超过 ' + this.data.reasonMax + ' 字' });
      return;
    }
    this.setData({ rejectReason: next, reasonLen: next.length, rejectError: '' });
  },

  confirmReject() {
    if (this.data.submitting) return;
    const err = productReview.validateReject(this.data.rejectReason);
    if (err) {
      this.setData({ rejectError: err });
      return;
    }
    this.doAudit(productReview.DECISION.REJECT, this.data.rejectReason);
  },

  /* ============================================================
   * 审核执行（唯一出口）
   * ============================================================ */

  async doAudit(decision, note) {
    if (this.data.submitting) return;
    const d = this.data.detail;
    if (!d) return;
    if (!d.canAudit) {
      wx.showToast({ title: '该作品已处理，请刷新', icon: 'none' });
      return;
    }

    this.setData({ submitting: true, rejectError: '' });
    try {
      const res = decision === productReview.DECISION.APPROVE
        ? await productReview.approve(d.id, note, d.status)
        : await productReview.reject(d.id, note, d.status);
      this.applyResult(decision, note, res);
    } catch (e) {
      const msg = (e && e.message) || '审核失败，请重试';
      this.setData({
        submitting: false,
        rejectError: decision === productReview.DECISION.REJECT ? msg : ''
      });
      // 状态已变化：刷新成真实状态，避免用户对着过期数据反复点
      if (Number(e && e.code) === 40901) this.load();
    }
  },

  /** 审核成功后就地展示结果（状态、结论、原因），不再依赖二次请求 */
  applyResult(decision, note, res) {
    const d = this.data.detail || {};
    const isApprove = decision === productReview.DECISION.APPROVE;
    const fallbackStatus = isApprove ? 'on_sale' : 'rejected';
    const next = (res && (res.id || res.status))
      ? res
      : Object.assign({}, d, {
        status: fallbackStatus,
        statusText: productReview.statusText(fallbackStatus),
        canAudit: false
      });

    this.setData({
      submitting: false,
      rejectOpen: false,
      detail: next,
      result: {
        decision,
        title: isApprove ? '审核已通过' : '已驳回',
        statusText: next.statusText || productReview.statusText(fallbackStatus),
        desc: isApprove
          ? '作品已置为在售，C 端立即可见'
          : '驳回原因已同步给商家，商家可修改后重新提审',
        note: String(note || '').trim()
      }
    });
    wx.showToast({ title: isApprove ? '已通过审核' : '已驳回', icon: 'success' });
  },

  /* ============================================================
   * 其它
   * ============================================================ */

  goBack() {
    const pages = getCurrentPages();
    if (pages.length > 1) wx.navigateBack({ delta: 1 });
    else wx.switchTab({ url: '/pages/profile/profile' });
  },

  noop() { /* 阻止穿透 */ }
});
