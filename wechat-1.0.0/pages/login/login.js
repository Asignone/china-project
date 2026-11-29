// pages/login/login.js — 注册 / 登录
// 两种方式：① 微信一键注册登录  ② 手机号 + 验证码注册登录
// 登录态、验证码、管理员二次验证均由 account.service 处理。
const account = require('../../services/account.service');

Page({
  data: {
    mode: 'wechat',        // wechat | phone
    agree: false,          // 用户协议勾选
    loading: false,
    errMsg: '',

    // 手机号
    phone: '',
    code: '',
    canSend: false,
    counting: false,
    countdown: 0,
    devCode: '',           // 演示环境回显的验证码

    // 微信授权资料（可选）
    wxNickname: '',
    wxAvatar: ''
  },

  async onLoad(opts) {
    await account.ensureSeed();
    // 已登录直接回跳，避免重复登录
    if (await account.isLogin() && !(opts && opts.relogin)) {
      this.back();
      return;
    }
    if (opts && opts.mode === 'phone') this.setData({ mode: 'phone' });
    this.redirect = (opts && opts.redirect) || '';
  },

  /* ---------- 通用 ---------- */
  switchMode(e) {
    const mode = e.currentTarget.dataset.mode;
    if (mode === this.data.mode) return;
    this.setData({ mode, errMsg: '' });
  },

  toggleAgree() {
    this.setData({ agree: !this.data.agree, errMsg: '' });
  },

  showAgreement() {
    wx.navigateTo({ url: '/pages/privacy/privacy' });
  },

  // 登录成功后的收尾（管理员账号引导去「我的」页做 step-up，不再在登录页收集口令）
  async afterLogin(res, label) {
    if (!res || !res.ok) {
      this.setData({ errMsg: (res && res.reason) || '登录失败，请重试', loading: false });
      return;
    }
    const acc = await account.current();
    if (account.isAdminAccount(acc)) {
      this.setData({ loading: false });
      wx.showToast({ title: '请在管理员视图完成二次验证', icon: 'none', duration: 1600 });
      setTimeout(() => {
        wx.switchTab({ url: '/pages/profile/profile?role=admin' });
      }, 900);
      return;
    }
    wx.showToast({ title: label + '成功', icon: 'success', duration: 1200 });
    setTimeout(() => this.back(), 900);
  },

  noop() { /* 阻止弹层内部点击穿透 */ },

  back() {
    const pages = getCurrentPages();
    if (this.redirect) {
      wx.redirectTo({ url: this.redirect });
      return;
    }
    if (pages.length > 1) wx.navigateBack({ delta: 1 });
    else wx.switchTab({ url: '/pages/index/index' });
  },

  /* ---------- 微信注册 / 登录 ---------- */
  onWxLogin() {
    if (!this.data.agree) { this.setData({ errMsg: '请先阅读并同意《用户协议》与《隐私政策》' }); return; }
    if (this.data.loading) return;
    this.setData({ loading: true, errMsg: '' });

    // 优先用 getUserProfile 的授权资料；失败则用昵称占位
    const finish = async (profile) => {
      const res = await account.loginByWechat(profile);
      await this.afterLogin(res, res && res.isNew ? '注册' : '登录');
    };

    if (wx.getUserProfile) {
      wx.getUserProfile({
        desc: '用于完善会员资料',
        success: (r) => {
          const info = (r && r.userInfo) || {};
          finish({ nickname: info.nickName, avatarUrl: info.avatarUrl });
        },
        // 用户拒绝授权：依然允许以微信身份注册登录（拿不到昵称头像）
        fail: () => finish(null)
      });
    } else {
      finish(null);
    }
  },

  // 微信手机号快捷登录（真实小程序用 <button open-type="getPhoneNumber">）
  // 注意：本次仅走微信注册登录，授权拿到的手机号**不**代表已完成绑定（绑定走 /auth/bind-phone，后续再做）
  async onWxPhone(e) {
    if (this.data.loading) return;
    if (!this.data.agree) { this.setData({ errMsg: '请先阅读并同意《用户协议》与《隐私政策》' }); return; }
    const detail = (e && e.detail) || {};
    if (!detail.code && !detail.encryptedData && !detail.phoneNumber) {
      this.setData({ errMsg: '已取消手机号授权，可改用验证码登录' });
      return;
    }
    this.setData({ loading: true, errMsg: '' });
    try {
      // 原型：授权成功后走一次微信注册登录（不在此处绑定手机号）
      const res = await account.loginByWechat({ nickname: '微信用户' });
      await this.afterLogin(res, '登录');
    } catch (err) {
      // 异常也要放开按钮，否则 loading 会卡死、无法重试
      this.setData({ loading: false, errMsg: (err && err.message) || '登录失败，请重试' });
    }
  },

  /* ---------- 手机号 ---------- */
  onPhone(e) {
    const phone = e.detail.value.replace(/\D/g, '').slice(0, 11);
    this.setData({ phone, canSend: account.isValidPhone(phone), errMsg: '' });
  },

  onCode(e) {
    const code = e.detail.value.replace(/\D/g, '').slice(0, 6);
    this.setData({ code, errMsg: '' });
  },

  async sendCode() {
    if (!this.data.canSend) { this.setData({ errMsg: '请输入正确的 11 位手机号' }); return; }
    if (this.data.counting) return;
    const r = await account.sendCode(this.data.phone);
    if (!r || !r.ok) { this.setData({ errMsg: (r && r.reason) || '发送失败' }); return; }

    // 演示环境回显验证码，方便直接体验
    this.setData({ errMsg: '', devCode: r.devCode || '', counting: true, countdown: 60 });
    wx.showToast({ title: '验证码已发送', icon: 'none' });
    this.timer = setInterval(() => {
      const n = this.data.countdown - 1;
      if (n <= 0) {
        clearInterval(this.timer);
        this.timer = null;
        this.setData({ counting: false, countdown: 0 });
      } else {
        this.setData({ countdown: n });
      }
    }, 1000);
  },

  // 演示用：一键填入验证码
  fillCode() {
    if (!this.data.devCode) return;
    this.setData({ code: this.data.devCode, errMsg: '' });
  },

  async onPhoneLogin() {
    if (!this.data.agree) { this.setData({ errMsg: '请先阅读并同意《用户协议》与《隐私政策》' }); return; }
    if (!account.isValidPhone(this.data.phone)) { this.setData({ errMsg: '请输入正确的 11 位手机号' }); return; }
    if (!/^\d{6}$/.test(this.data.code)) { this.setData({ errMsg: '请输入 6 位验证码' }); return; }
    if (this.data.loading) return;
    this.setData({ loading: true, errMsg: '' });
    const res = await account.loginByPhone(this.data.phone, this.data.code, null);
    await this.afterLogin(res, res && res.isNew ? '注册' : '登录');
  },

  /* ---------- 暂不登录 ---------- */
  skip() {
    this.back();
  },

  onUnload() {
    if (this.timer) clearInterval(this.timer);
  }
});
