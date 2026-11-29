// pages/shopmanage/shopmanage.js — 匠人 · 店铺管理（P1 真实数据）
//
// 与改造前的区别（U-10 / P1）：
//   1. 不再用 DEMO_ARTISAN 反查店铺，改为 GET /merchant/shops 取**当前登录人**的店铺；
//   2. 一人多店时必须由用户选择"当前操作店铺"，不自动取第一家；
//   3. 媒体先上传拿 objectKey，再提交装修接口；页面里的临时路径永远不提交；
//   4. 基础资料与装修分两个接口保存，失败显式提示，不假装成功。
const merchant = require('../../services/merchant.service');

const DEFAULT_HUE = ['#B06550', '#7A4A3A'];

Page({
  data: {
    loading: true,
    needPick: false,
    shops: [],
    shopNames: [],
    shopIndex: 0,
    shop: null,

    shopName: '',
    intro: '',
    city: '',
    foundedYear: '',

    avatarKey: '',
    avatarUrl: '',
    coverKey: '',
    coverUrl: '',
    video: null,          // { key, url, poster, title, duration, durationSeconds }
    introImgs: [],        // [{ key, url }]

    basicDirty: false,
    profileDirty: false,
    saving: false,
    uploading: ''
  },

  onLoad() {
    this.load();
  },

  onShow() {
    // 从其它页面返回时刷新一次（例如刚上传完素材）
    if (this.loadedOnce) this.load();
  },

  async load() {
    this.setData({ loading: true });
    const { shop, needPick, shops } = await merchant.resolveCurrent();
    this.loadedOnce = true;
    if (!shop) {
      this.setData({
        loading: false,
        needPick,
        shops,
        shopNames: shops.map((s) => s.shopName + '（' + s.sid + '）'),
        shop: null
      });
      return;
    }
    await this.loadShop(shop, shops);
  },

  async loadShop(shop, shops) {
    const profile = await merchant.profile(shop.sid);
    if (!profile) {
      this.setData({ loading: false, shop: null });
      return;
    }
    const video = profile.video && profile.video.key
      ? {
        key: profile.video.key,
        url: profile.video.url,
        poster: profile.video.posterUrl || '',
        title: '店铺短视频',
        duration: profile.video.duration || '',
        durationSeconds: profile.video.durationSeconds || 0
      }
      : null;

    this.setData({
      loading: false,
      needPick: false,
      shops,
      shopNames: shops.map((s) => s.shopName + '（' + s.sid + '）'),
      shopIndex: Math.max(0, shops.findIndex((s) => Number(s.id) === Number(shop.id))),
      shop: {
        sid: profile.sid,
        id: profile.shopId,
        shopName: profile.shopName,
        memberRole: profile.memberRole,
        avatarText: (profile.shopName || '店')[0],
        hue: DEFAULT_HUE,
        cert: profile.memberRole === 'owner' ? '店主' : '员工'
      },
      shopName: profile.shopName || '',
      intro: profile.intro || '',
      city: profile.city || '',
      foundedYear: profile.foundedYear == null ? '' : String(profile.foundedYear),
      avatarKey: (profile.avatar && profile.avatar.key) || '',
      avatarUrl: (profile.avatar && profile.avatar.url) || '',
      coverKey: (profile.cover && profile.cover.key) || '',
      coverUrl: (profile.cover && profile.cover.url) || '',
      video,
      introImgs: (profile.introImgs || []).map((x) => ({ key: x.key, url: x.url })),
      basicDirty: false,
      profileDirty: false
    });
  },

  /* ---------- 当前店铺选择（必须由用户选，不自动取第一家） ---------- */
  async onPickShop(e) {
    const idx = Number(e.detail.value);
    const shop = this.data.shops[idx];
    if (!shop) return;
    merchant.selectShop(shop);
    this.setData({ loading: true });
    await this.loadShop(shop, this.data.shops);
  },

  markBasic() { this.setData({ basicDirty: true }); },
  markProfile() { this.setData({ profileDirty: true }); },

  /* ---------- 选图并上传（统一入口，避免每个槽位各写一遍） ---------- */
  pickAndUpload(options, onDone) {
    wx.chooseMedia({
      count: 1,
      mediaType: [options.mediaType || 'image'],
      sourceType: ['album', 'camera'],
      sizeType: ['compressed'],
      success: (r) => {
        const f = r.tempFiles[0];
        this.setData({ uploading: options.label || 'image' });
        merchant.uploadMedia(f.tempFilePath, { scope: 'shop', shopId: this.data.shop.id })
          .then((res) => {
            this.setData({ uploading: '' });
            if (!res) return;
            onDone(res);
          });
      }
    });
  },

  /* ---------- 店铺形象 ---------- */
  chooseAvatar() {
    this.pickAndUpload({ label: 'avatar' }, (res) => {
      this.setData({ avatarKey: res.objectKey, avatarUrl: res.url });
      this.markProfile();
    });
  },

  chooseCover() {
    this.pickAndUpload({ label: 'cover' }, (res) => {
      this.setData({ coverKey: res.objectKey, coverUrl: res.url });
      this.markProfile();
    });
  },

  clearCover() {
    this.setData({ coverKey: '', coverUrl: '' });
    this.markProfile();
  },

  /* ---------- 15 秒店铺短视频 ---------- */
  chooseVideo() {
    wx.chooseMedia({
      count: 1,
      mediaType: ['video'],
      sourceType: ['album', 'camera'],
      maxDuration: 15,
      camera: 'back',
      compressed: true,
      success: (r) => {
        const f = r.tempFiles[0];
        const seconds = Math.round(f.duration || 0);
        if (seconds > 15) {
          wx.showToast({ title: '店铺视频请控制在 15 秒内', icon: 'none' });
          return;
        }
        this.setData({ uploading: 'video' });
        merchant.uploadMedia(f.tempFilePath, { scope: 'shop', shopId: this.data.shop.id })
          .then((res) => {
            this.setData({ uploading: '' });
            if (!res) return;          // 上传失败已提示，保持原状态
            this.setData({
              video: {
                key: res.objectKey,
                url: res.url,
                poster: this.data.coverUrl || '',
                title: '店铺短视频',
                duration: '00:' + String(seconds).padStart(2, '0'),
                durationSeconds: seconds
              }
            });
            this.markProfile();
          });
      }
    });
  },

  removeVideo() {
    wx.showModal({
      title: '移除店铺短视频',
      content: '确定删除已上传的店铺视频吗？保存后生效。',
      confirmColor: '#B06550',
      success: (r) => {
        if (r.confirm) {
          this.setData({ video: null });
          this.markProfile();
        }
      }
    });
  },

  previewVideo() {
    const v = this.data.video;
    if (!v || !v.url) return;
    if (wx.previewMedia) wx.previewMedia({ sources: [{ url: v.url, type: 'video' }] });
    else wx.showToast({ title: '视频地址：' + v.url, icon: 'none' });
  },

  /* ---------- 介绍图片 ---------- */
  chooseIntroImgs() {
    const left = 9 - this.data.introImgs.length;
    if (left <= 0) {
      wx.showToast({ title: '最多 9 张', icon: 'none' });
      return;
    }
    wx.chooseMedia({
      count: left,
      mediaType: ['image'],
      sourceType: ['album', 'camera'],
      sizeType: ['compressed'],
      success: async (r) => {
        this.setData({ uploading: 'intro' });
        const added = [];
        for (const f of r.tempFiles) {
          const res = await merchant.uploadMedia(f.tempFilePath, { scope: 'shop', shopId: this.data.shop.id });
          if (res) added.push({ key: res.objectKey, url: res.url });
        }
        this.setData({ uploading: '' });
        if (!added.length) return;
        this.setData({ introImgs: this.data.introImgs.concat(added) });
        this.markProfile();
      }
    });
  },

  removeIntroImg(e) {
    const i = Number(e.currentTarget.dataset.i);
    const list = this.data.introImgs.slice();
    list.splice(i, 1);
    this.setData({ introImgs: list });
    this.markProfile();
  },

  previewImg(e) {
    const urls = this.data.introImgs.map((x) => x.url);
    wx.previewImage({ urls, current: e.currentTarget.dataset.src });
  },

  /* ---------- 资料 ---------- */
  onShopName(e) { this.setData({ shopName: e.detail.value }); this.markBasic(); },
  onIntro(e) { this.setData({ intro: e.detail.value }); this.markBasic(); },
  onCity(e) { this.setData({ city: e.detail.value }); this.markBasic(); },
  onFoundedYear(e) { this.setData({ foundedYear: e.detail.value }); this.markBasic(); },

  async save() {
    if (!this.data.shop) return;
    if (!this.data.shopName.trim()) {
      wx.showToast({ title: '店铺名称不能为空', icon: 'none' });
      return;
    }
    if (this.data.saving) return;
    if (this.data.uploading) {
      wx.showToast({ title: '素材还在上传，请稍候', icon: 'none' });
      return;
    }
    this.setData({ saving: true });
    const sid = this.data.shop.sid;

    let ok = true;
    if (this.data.basicDirty) {
      const patch = {
        shopName: this.data.shopName.trim(),
        intro: this.data.intro.trim(),
        city: this.data.city.trim()
      };
      const year = String(this.data.foundedYear || '').trim();
      if (year !== '') patch.foundedYear = Number(year);
      const saved = await merchant.saveBasic(sid, patch);
      ok = !!saved;
    }

    if (ok && this.data.profileDirty) {
      // 只提交改动过的槽位：未改的历史外链不回传（后端只允许"原值不变"的外链）
      const patch = {};
      patch.avatar = this.data.avatarKey || '';
      patch.cover = this.data.coverKey || '';
      patch.introImgs = this.data.introImgs.map((x) => x.key);
      patch.video = this.data.video
        ? {
          key: this.data.video.key,
          posterKey: '',
          durationSeconds: this.data.video.durationSeconds || 0
        }
        : null;
      const saved = await merchant.saveProfile(sid, patch);
      ok = !!saved;
    }

    this.setData({ saving: false });
    if (!ok) {
      wx.showToast({ title: '保存失败，请重试', icon: 'none' });
      return;
    }
    wx.showToast({ title: '已保存', icon: 'success' });
    await this.loadShop(this.data.shop, this.data.shops);
  },

  goShop() {
    if (!this.data.shop) return;
    wx.navigateTo({ url: `/pages/shop/shop?sid=${this.data.shop.sid}` });
  },

  goApply() {
    wx.navigateTo({ url: '/pages/apply/apply' });
  }
});
