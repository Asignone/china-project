// pages/apply/apply.js — 成为执瓷商家 · 入驻申请
// 申请提交与匠人身份开通走 account.service（对应 shop_application + user_role）。
const catalog = require('../../services/catalog.service');
const account = require('../../services/account.service');

// W6-1：申请状态文案与后端 ShopApplicationVO.status 一一对应，不做别名猜测。
const APPLY_STATUS_TEXT = {
  pending: '待审核',
  approved: '已通过',
  rejected: '未通过',
  withdrawn: '已撤回'
};

Page({
  data: {
    entityTypes: [
      { k: 'personal', n: '个人匠人', d: '工作室 / 独立手艺人' },
      { k: 'company', n: '公司 / 品牌', d: '企业主体 · 需营业执照' }
    ],
    entityType: 'personal',
    sceneOptions: [],
    activeScenes: [],
    shopName: '',
    contact: '',
    phone: '',
    licenseNo: '',
    intro: '',
    imgs: [],
    agree: false,
    submitted: false,
    applyNo: '',
    applyStatus: '',
    applyStatusText: '',
    canWithdraw: false,
    withdrawing: false,
    submitting: false
  },

  async onLoad() {
    const [status, dict] = await Promise.all([account.applyStatus(), catalog.dict()]);
    if (status && status.submitted) {
      this.setData({
        submitted: true,
        applyNo: status.applyNo || '',
        applyStatus: status.status || '',
        applyStatusText: APPLY_STATUS_TEXT[status.status] || '处理中',
        canWithdraw: !!status.canWithdraw,
        withdrawing: false
      });
    }
    this.setData({ sceneOptions: (dict.scenes || []).filter((s) => s.id !== 'all') });
  },

  pickEntity(e) { this.setData({ entityType: e.currentTarget.dataset.k }); },
  pickScene(e) {
    const id = e.currentTarget.dataset.id;
    const a = this.data.activeScenes.slice();
    const i = a.indexOf(id);
    if (i > -1) a.splice(i, 1); else a.push(id);
    this.setData({ activeScenes: a });
  },

  onShopName(e) { this.setData({ shopName: e.detail.value }); },
  onContact(e) { this.setData({ contact: e.detail.value }); },
  onPhone(e) { this.setData({ phone: e.detail.value }); },
  onLicense(e) { this.setData({ licenseNo: e.detail.value }); },
  onIntro(e) { this.setData({ intro: e.detail.value }); },
  toggleAgree() { this.setData({ agree: !this.data.agree }); },

  chooseImgs() {
    const left = 6 - this.data.imgs.length;
    if (left <= 0) { wx.showToast({ title: '最多 6 张', icon: 'none' }); return; }
    wx.chooseMedia({
      count: left, mediaType: ['image'], sourceType: ['album', 'camera'], sizeType: ['compressed'],
      success: (res) => this.setData({ imgs: this.data.imgs.concat(res.tempFiles.map((f) => f.tempFilePath)) })
    });
  },
  removeImg(e) {
    const i = Number(e.currentTarget.dataset.i);
    const imgs = this.data.imgs.slice();
    imgs.splice(i, 1);
    this.setData({ imgs });
  },
  previewImg(e) { wx.previewImage({ urls: this.data.imgs, current: e.currentTarget.dataset.src }); },

  viewAgreement() {
    wx.showModal({
      title: '执瓷商家入驻协议',
      content: '入驻需保证作品为本人原创手作，如实提供资质材料；平台提供认证审核、交易托管与售后仲裁；商家自主定价并对作品真伪与质量负责。',
      showCancel: false, confirmColor: '#B06550'
    });
  },

  async submit() {
    const d = this.data;
    if (!(await account.isLogin())) {
      wx.showModal({
        title: '需要登录',
        content: '入驻开店需要先登录账号，是否现在去登录？',
        confirmText: '去登录', confirmColor: '#B06550',
        success: (r) => {
          if (r.confirm) wx.navigateTo({ url: '/pages/login/login?redirect=/pages/apply/apply' });
        }
      });
      return;
    }
    if (!d.shopName.trim()) { wx.showToast({ title: '请填写店铺名称', icon: 'none' }); return; }
    if (!d.activeScenes.length) { wx.showToast({ title: '请选择主营场景', icon: 'none' }); return; }
    if (!d.contact.trim()) { wx.showToast({ title: '请填写联系人', icon: 'none' }); return; }
    if (!/^1\d{10}$/.test(d.phone.trim())) { wx.showToast({ title: '请填写正确的手机号', icon: 'none' }); return; }
    if (d.entityType === 'company' && !d.licenseNo.trim()) { wx.showToast({ title: '请填写营业执照号', icon: 'none' }); return; }
    if (!d.intro.trim()) { wx.showToast({ title: '请填写店铺简介', icon: 'none' }); return; }
    if (!d.agree) { wx.showToast({ title: '请先阅读并同意入驻协议', icon: 'none' }); return; }

    wx.showModal({
      title: '提交入驻申请',
      content: '提交后平台将在 1-3 个工作日内完成审核，审核结果将通过消息通知你。',
      confirmText: '确认提交', confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        this.setData({ submitting: true });
        // W6-1：申请编号必须取服务端返回的 applyNo —— 撤回接口按这个编号找记录，
        // 本地临时编号会 404。后端 DTO 不接受 approved / status / applicantUserId，
        // 「提交即通过、提交即开通匠人」是原型行为，真实流程由平台审批决定。
        const fallbackNo = 'SQ' + Date.now().toString().slice(-10);
        const res = await account.submitShopApply({
          applyNo: fallbackNo,
          entityType: d.entityType,
          shopName: d.shopName,
          scenes: d.activeScenes,
          contact: d.contact,
          phone: d.phone,
          intro: d.intro,
          imgs: d.imgs,
          appliedAt: Date.now()
        });
        if (!res) { this.setData({ submitting: false }); return; }  // service 已提示失败
        const applyNo = res.applyNo || fallbackNo;
        setTimeout(() => {
          this.setData({
            submitting: false,
            submitted: true,
            applyNo,
            applyStatus: 'pending',
            applyStatusText: APPLY_STATUS_TEXT.pending,
            canWithdraw: true
          });
          wx.showModal({
            title: '申请已提交',
            content: '平台将在 1-3 个工作日内完成资质审核；审核期间可在下方撤回申请。',
            showCancel: false, confirmText: '知道了', confirmColor: '#B06550'
          });
        }, 800);
      }
    });
  },

  /**
   * W6-1 用户侧接线：撤回 pending 入驻申请。
   * 二次确认 → POST /shops/applications/{no}/withdraw → 成功后回到表单态。
   * 归属与状态都由服务端判定（非本人 404 / 非 pending 409），前端不预判。
   */
  withdraw() {
    const d = this.data;
    if (!d.canWithdraw || d.withdrawing) return;
    wx.showModal({
      title: '撤回入驻申请',
      content: '撤回后本次申请作废，需要重新填写才能再次提交。确认撤回？',
      confirmText: '确认撤回', confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        this.setData({ withdrawing: true });
        const res = await account.withdrawShopApply(d.applyNo);
        this.setData({ withdrawing: false });
        if (!res || !res.ok) {
          wx.showToast({ title: (res && res.reason) || '撤回失败', icon: 'none' });
          return;
        }
        this.setData({
          submitted: false,
          applyNo: '',
          applyStatus: 'withdrawn',
          applyStatusText: APPLY_STATUS_TEXT.withdrawn,
          canWithdraw: false
        });
        wx.showToast({ title: '已撤回申请', icon: 'success' });
      }
    });
  },

  goMine() {
    wx.showToast({ title: '可在"我的 → 匠人"查看开店进度', icon: 'none' });
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); }
});
