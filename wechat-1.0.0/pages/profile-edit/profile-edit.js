// pages/profile-edit/profile-edit.js — 个人资料
// 资料读写走 account.service；保存后由服务同步 App 用户态（"我的"页头像/昵称即时生效）。
const account = require('../../services/account.service');

Page({
  data: {
    avatarChar: '瓷',
    form: {
      nickname: '',
      gender: '保密',
      region: [],
      regionText: '',
      birthday: '',
      bio: '',
      avatarUrl: ''
    },
    saving: false
  },

  async onLoad() {
    const p = await account.profile();
    this.setData({
      form: Object.assign({}, this.data.form, p, {
        regionText: (p.region || []).join(' ')
      }),
      avatarChar: (p.nickname || '瓷')[0]
    });
  },

  /* ---------- 头像 ---------- */
  chooseAvatar() {
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sizeType: ['compressed'],
      success: (res) => {
        const tmp = res.tempFiles[0].tempFilePath;
        this.setData({ 'form.avatarUrl': tmp });
      }
    });
  },

  /* ---------- 表单 ---------- */
  onNickname(e) {
    this.setData({
      'form.nickname': e.detail.value,
      avatarChar: (e.detail.value || '瓷')[0] || '瓷'
    });
  },
  onBio(e) { this.setData({ 'form.bio': e.detail.value }); },
  tapGender(e) {
    this.setData({ 'form.gender': e.currentTarget.dataset.v });
  },
  onRegion(e) {
    const v = e.detail.value || [];
    this.setData({ 'form.region': v, 'form.regionText': v.join(' ') });
  },
  onBirthday(e) {
    this.setData({ 'form.birthday': e.detail.value });
  },

  /* ---------- 保存 ---------- */
  async save() {
    const f = this.data.form;
    const nickname = (f.nickname || '').trim();
    if (!nickname) {
      wx.showToast({ title: '请填写昵称', icon: 'none' });
      return;
    }
    if (nickname.length > 12) {
      wx.showToast({ title: '昵称最长 12 字', icon: 'none' });
      return;
    }
    this.setData({ saving: true });
    await account.saveProfile({
      nickname,
      gender: f.gender,
      region: f.region || [],
      birthday: f.birthday || '',
      bio: (f.bio || '').trim(),
      avatarUrl: f.avatarUrl || ''
    });
    wx.showToast({ title: '已保存', icon: 'success' });
    setTimeout(() => wx.navigateBack(), 600);
  }
});
