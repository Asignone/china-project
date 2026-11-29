// pages/publish/publish.js — 匠人 · 新建 / 编辑作品（P2-B 真实接口）
//
// 两种模式：
//   /pages/publish/publish          新建
//   /pages/publish/publish?id=1234  编辑（按状态决定是否可改）
//
// 提交编排（与 P1 店铺管理同一套做法）：
//   1. 选图/选视频 **立刻上传** 换 objectKey（POST /media/upload，scope=product + shopId）；
//      临时路径永不进入提交体，也不做"先本地显示再补传"的乐观 UI；
//   2. 保存基础信息：新建 POST /products（落 draft）/ 编辑 PATCH /products/{id}；
//   3. 保存素材：PATCH /products/{id}/profile（cover/gallery/introImgs/video 的 key）；
//   4. 需要提审时再 POST /products/{id}/status {to:'pending'}。
// 中断在哪一步，列表里就停在哪个真实状态（草稿/待审），不会出现"提示成功但库里没有"。
const catalog = require('../../services/catalog.service');
const productAdmin = require('../../services/productAdmin.service');
const merchant = require('../../services/merchant.service');

const MAX_IMGS = 6;        // 主图 1 + 作品图 5
const MAX_INTRO = 9;

Page({
  data: {
    mode: 'create',
    id: '',

    loading: true,
    shop: null,
    errText: '',

    status: '',
    statusText: '',
    editable: true,
    rejectReason: '',

    // 表单（字段名与后端读写契约一致：scene/craft/region 是编码，craftSub 是名称）
    form: {
      title: '',
      price: '',
      originalPrice: '',
      stockMode: 'spot',
      inventory: '',
      sizeNote: '',
      description: '',
      scene: '',
      craft: '',
      craftSub: '',
      region: ''
    },

    sceneList: [],
    craftList: [],
    craftSubs: [],
    regionList: [],
    mGroups: [],
    mSel: { body: '', firing: '', surface: '', pigment: '' },

    imgs: [],          // [{ key, url, temp }] 第一张 = 主图(cover)，其余 = gallery
    introImgs: [],     // [{ key, url, temp }]
    video: null,       // { key, url, posterKey, durationSeconds, durationText }

    uploading: '',     // '' | 'imgs' | 'intro' | 'video'
    saving: false,
    dirty: false,
    maxImgs: MAX_IMGS,
    maxIntro: MAX_INTRO
  },

  async onLoad(options) {
    const id = (options && options.id) || '';
    this.setData({ mode: id ? 'edit' : 'create', id });

    const dict = await catalog.dict();
    this.dict = dict || {};
    this.setData({
      sceneList: ((dict && dict.scenes) || []).filter((x) => x.id !== 'all'),
      craftList: ((dict && dict.crafts) || []).filter((x) => x.id !== 'all'),
      regionList: ((dict && dict.regions) || []).filter((x) => x.id !== 'all'),
      mGroups: (dict && dict.materials) || []
    });

    // 店铺上下文：没有店/多店未选时不进入编辑，避免把作品存到"猜出来"的店
    let ctx;
    try {
      ctx = await productAdmin.context();
    } catch (e) {
      ctx = { shop: null, needPick: false };
    }
    if (!ctx.shop) {
      this.setData({
        loading: false,
        errText: ctx.needPick ? '你有多个店铺，请先在作品管理里选择店铺' : '当前账号还没有店铺，请先入驻开店'
      });
      return;
    }
    this.setData({ shop: ctx.shop });

    if (id) {
      await this.loadDetail(id);
    } else {
      this.setData({ loading: false });
    }
  },

  /** 编辑回填：拿管理端详情（含 draft/pending/off_shelf 与媒体 key） */
  async loadDetail(id) {
    let d;
    try {
      d = await productAdmin.detail(id);
    } catch (e) {
      this.setData({ loading: false, errText: (e && e.message) || '作品加载失败', editable: false });
      return;
    }
    const imgs = [];
    if (d.cover) imgs.push({ key: d.coverKey || '', url: d.cover, temp: false });
    (d.gallery || []).forEach((u, i) => {
      const key = (d.galleryKeys && d.galleryKeys[i]) || '';
      if (u && u !== d.cover) imgs.push({ key, url: u, temp: false });
    });
    if (!imgs.length && d.cover) imgs.push({ key: d.coverKey || '', url: d.cover, temp: false });

    const introImgs = (d.introImgs || []).map((u, i) => ({
      key: (d.introKeys && d.introKeys[i]) || '',
      url: typeof u === 'string' ? u : u.url,
      temp: false
    }));

    const video = d.video && d.video.url
      ? {
        key: d.videoKey || d.video.key || '',
        url: d.video.url,
        posterKey: d.video.posterKey || '',
        durationSeconds: Number(d.video.durationSeconds || 0),
        durationText: d.video.duration || ''
      }
      : null;

    const mSel = Object.assign({ body: '', firing: '', surface: '', pigment: '' }, d.material || {});

    this.setData({
      loading: false,
      status: d.status,
      statusText: d.statusText,
      editable: !!d.editable,
      rejectReason: d.rejectReason || '',
      form: {
        title: d.title || '',
        price: d.price == null ? '' : String(d.price),
        originalPrice: d.originalPrice == null ? '' : String(d.originalPrice),
        stockMode: d.stockMode === 'custom' ? 'custom' : 'spot',
        inventory: d.inventory == null ? '' : String(d.inventory),
        sizeNote: d.sizeNote || '',
        description: d.description || d.desc || '',
        scene: d.scene || '',
        craft: d.craft || '',
        craftSub: d.craftSub || '',
        region: d.region || ''
      },
      craftSubs: this.subsOf(d.craft),
      imgs,
      introImgs,
      video,
      mSel,
      dirty: false
    });
  },

  subsOf(craftCode) {
    const c = (this.dict && this.dict.crafts || []).find((x) => x.id === craftCode);
    return (c && c.subs) || [];
  },

  /* ============================================================
   * 表单交互
   * ============================================================ */

  guardEditable() {
    if (!this.data.editable) {
      wx.showToast({ title: '当前状态不可编辑，请先下架', icon: 'none' });
      return false;
    }
    return true;
  },

  onTitle(e) { this.setData({ 'form.title': e.detail.value, dirty: true }); },
  onPrice(e) { this.setData({ 'form.price': e.detail.value, dirty: true }); },
  onOriginal(e) { this.setData({ 'form.originalPrice': e.detail.value, dirty: true }); },
  onInventory(e) { this.setData({ 'form.inventory': e.detail.value, dirty: true }); },
  onSizeNote(e) { this.setData({ 'form.sizeNote': e.detail.value, dirty: true }); },
  onDesc(e) { this.setData({ 'form.description': e.detail.value, dirty: true }); },

  tapStock(e) {
    const v = e.currentTarget.dataset.v;
    this.setData({ 'form.stockMode': v, dirty: true });
  },

  tapScene(e) {
    this.setData({ 'form.scene': e.currentTarget.dataset.v, dirty: true });
  },
  tapCraft(e) {
    const id = e.currentTarget.dataset.v;
    this.setData({ 'form.craft': id, 'form.craftSub': '', craftSubs: this.subsOf(id), dirty: true });
  },
  tapCraftSub(e) {
    const v = e.currentTarget.dataset.v;
    this.setData({ 'form.craftSub': this.data.form.craftSub === v ? '' : v, dirty: true });
  },
  tapRegion(e) {
    this.setData({ 'form.region': e.currentTarget.dataset.v, dirty: true });
  },
  tapMaterial(e) {
    const { k, v } = e.currentTarget.dataset;
    const mSel = Object.assign({}, this.data.mSel);
    mSel[k] = mSel[k] === v ? '' : v;
    this.setData({ mSel, dirty: true });
  },

  /* ============================================================
   * 媒体：选完立即上传，只保留 objectKey
   * ============================================================ */

  /**
   * W6-1 用户侧接线：只登记「本次会话上传」的 key。
   * 编辑回填的历史素材可能仍被别的作品/店铺引用，绝不能顺手删。
   */
  _markUploaded(key) {
    if (!key) return;
    this._uploadedKeys = this._uploadedKeys || [];
    if (this._uploadedKeys.indexOf(key) < 0) this._uploadedKeys.push(key);
  },

  /** 移除一个未保存的误传素材；best-effort，不阻塞 UI。 */
  _cleanupUploaded(key) {
    if (!key || !this._uploadedKeys || this._uploadedKeys.indexOf(key) < 0) return;
    // 仍被视频封面引用时不删，否则会把在用的封面图一起删掉
    const video = this.data.video;
    if (video && (video.key === key || video.posterKey === key)) return;
    this._uploadedKeys = this._uploadedKeys.filter((k) => k !== key);
    productAdmin.removeUploadedMedia(key);
  },

  /** 放弃修改 / 返回时，把会话里所有未保存素材一次性清掉。 */
  _cleanupAllUploaded() {
    const keys = (this._uploadedKeys || []).slice();
    this._uploadedKeys = [];
    keys.forEach((key) => productAdmin.removeUploadedMedia(key));
  },

  chooseImgs() {
    if (!this.guardEditable()) return;
    const left = MAX_IMGS - this.data.imgs.length;
    if (left <= 0) return wx.showToast({ title: '最多 ' + MAX_IMGS + ' 张', icon: 'none' });
    wx.chooseMedia({
      count: left, mediaType: ['image'], sizeType: ['compressed'], sourceType: ['album', 'camera'],
      success: (res) => this.uploadMany(res.tempFiles.map((f) => f.tempFilePath), 'imgs')
    });
  },

  chooseIntroImgs() {
    if (!this.guardEditable()) return;
    const left = MAX_INTRO - this.data.introImgs.length;
    if (left <= 0) return wx.showToast({ title: '最多 ' + MAX_INTRO + ' 张', icon: 'none' });
    wx.chooseMedia({
      count: left, mediaType: ['image'], sizeType: ['compressed'], sourceType: ['album', 'camera'],
      success: (res) => this.uploadMany(res.tempFiles.map((f) => f.tempFilePath), 'intro')
    });
  },

  /**
   * 顺序上传（并发会让"第几张失败"难以解释，且小图数量少，串行体验更稳）。
   * 失败即整体中止并保留已成功的那几张——它们已经是服务端的真实资源。
   */
  async uploadMany(files, bucket) {
    if (!files || !files.length) return;
    this.setData({ uploading: bucket });
    const added = [];
    try {
      for (let i = 0; i < files.length; i++) {
        const up = await productAdmin.upload(files[i]);
        added.push({ key: up.key, url: up.url, temp: false });
        this._markUploaded(up.key);
      }
    } catch (e) {
      // service 已提示失败原因；已成功的先落地，避免重复上传
      if (added.length) this.appendMedia(bucket, added);
      this.setData({ uploading: '' });
      return;
    }
    this.setData({ uploading: '' });
    this.appendMedia(bucket, added);
  },

  appendMedia(bucket, added) {
    if (!added.length) return;
    if (bucket === 'intro') {
      this.setData({ introImgs: this.data.introImgs.concat(added), dirty: true });
    } else {
      this.setData({ imgs: this.data.imgs.concat(added), dirty: true });
    }
  },

  removeImg(e) {
    if (!this.guardEditable()) return;
    const i = Number(e.currentTarget.dataset.i);
    const list = this.data.imgs.slice();
    const removed = list.splice(i, 1)[0];
    this.setData({ imgs: list, dirty: true });
    if (removed) this._cleanupUploaded(removed.key);
  },

  removeIntroImg(e) {
    if (!this.guardEditable()) return;
    const i = Number(e.currentTarget.dataset.i);
    const list = this.data.introImgs.slice();
    const removed = list.splice(i, 1)[0];
    this.setData({ introImgs: list, dirty: true });
    if (removed) this._cleanupUploaded(removed.key);
  },

  previewImg(e) {
    const urls = this.data.imgs.map((x) => x.url);
    wx.previewImage({ urls, current: e.currentTarget.dataset.src });
  },
  previewIntro(e) {
    const urls = this.data.introImgs.map((x) => x.url);
    wx.previewImage({ urls, current: e.currentTarget.dataset.src });
  },

  chooseVideo() {
    if (!this.guardEditable()) return;
    wx.chooseMedia({
      count: 1, mediaType: ['video'], sourceType: ['album', 'camera'],
      maxDuration: 10, camera: 'back', compressed: true,
      success: (res) => {
        const f = res.tempFiles[0];
        const seconds = Math.round(f.duration || 0);
        if (seconds > 10) return wx.showToast({ title: '作品视频请控制在 10 秒内', icon: 'none' });
        this.setData({ uploading: 'video' });
        productAdmin.upload(f.tempFilePath)
          .then((up) => {
            this._markUploaded(up.key);
            this.setData({
              uploading: '',
              video: {
                key: up.key,
                url: up.url,
                posterKey: this.data.imgs[0] ? this.data.imgs[0].key : '',
                durationSeconds: seconds,
                durationText: '00:' + String(seconds).padStart(2, '0')
              },
              dirty: true
            });
          })
          .catch(() => this.setData({ uploading: '' }));   // 失败已提示，保持原状
      }
    });
  },

  removeVideo() {
    if (!this.guardEditable()) return;
    const v = this.data.video;
    this.setData({ video: null, dirty: true });
    // posterKey 通常复用主图，不在这里删；只清视频对象本身
    if (v) this._cleanupUploaded(v.key);
  },

  previewVideo() {
    const v = this.data.video;
    if (!v || !v.url) return;
    if (wx.previewMedia) wx.previewMedia({ sources: [{ url: v.url, type: 'video' }] });
    else wx.showToast({ title: '视频地址：' + v.url, icon: 'none' });
  },

  /* ============================================================
   * 保存 / 提交审核
   * ============================================================ */

  /** WXML 只能静态绑事件，两个按钮共用入口，按 data-mode 分派 */
  onSubmitTap(e) {
    this.submit(e.currentTarget.dataset.mode);
  },

  async submit(intent) {
    if (this.data.saving || this.data.uploading) {
      return wx.showToast({ title: this.data.uploading ? '素材还在上传，请稍候' : '正在保存…', icon: 'none' });
    }
    if (!this.data.shop) return wx.showToast({ title: '请先选择店铺', icon: 'none' });
    if (!this.data.editable) return wx.showToast({ title: '当前状态不可编辑', icon: 'none' });

    const form = this.data.form;
    const errors = intent === 'submit'
      ? productAdmin.validateForSubmit({
        title: form.title,
        price: form.price,
        scene: form.scene,
        craft: form.craft,
        region: form.region,
        stockMode: form.stockMode,
        inventory: form.inventory,
        cover: this.data.imgs[0] && this.data.imgs[0].key,
        gallery: this.data.imgs.slice(1)
      })
      : productAdmin.validateForDraft(form);
    if (errors.length) return wx.showToast({ title: errors[0], icon: 'none' });

    this.setData({ saving: true });
    let saved;
    try {
      saved = await productAdmin.save({
        id: this.data.id || null,
        payload: Object.assign({}, form, { material: this.data.mSel }),
        media: {
          cover: this.data.imgs[0] || null,
          gallery: this.data.imgs.slice(1),
          introImgs: this.data.introImgs,
          video: this.data.video
        }
      });
    } catch (e) {
      // service 已提示（含"接口未就绪"），保留表单让用户重试
      this.setData({ saving: false });
      return;
    }

    // 保存成功后当前素材都已绑定到作品，不再属于「误传」；清空会话登记，
    // 避免后续移除动作把仍在库中被引用的媒体对象删掉。
    this._uploadedKeys = [];

    if (intent === 'submit') {
      try {
        await productAdmin.submit(saved.id);
      } catch (e) {
        this.setData({ saving: false });
        // 草稿已保存成功，但提审失败：说清楚"已存为草稿"，避免用户以为全丢了
        wx.showModal({
          title: '已保存为草稿',
          content: '作品内容已保存，但提交审核没有成功，请在列表里重新提交。',
          showCancel: false, confirmText: '知道了', confirmColor: '#B06550'
        });
        return;
      }
    }

    this.setData({ saving: false, dirty: false });
    wx.showToast({ title: intent === 'submit' ? '已提交审核' : '已保存草稿', icon: 'success' });
    setTimeout(() => wx.navigateBack({ delta: 1 }), 600);
  },

  goBack() {
    if (this.data.dirty) {
      wx.showModal({
        title: '放弃修改？',
        content: '当前修改还未保存，返回将丢失。',
        confirmColor: '#B06550',
        success: (r) => {
          if (!r.confirm) return;
          // W6-1：放弃修改时清理本次会话上传但未保存的媒体，避免留下无主文件
          this._cleanupAllUploaded();
          wx.navigateBack({ delta: 1 });
        }
      });
      return;
    }
    this._cleanupAllUploaded();
    wx.navigateBack({ delta: 1 });
  },

  goShopmanage() {
    wx.navigateTo({ url: '/pages/shopmanage/shopmanage' });
  }
});
