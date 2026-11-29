// pages/artisan-coupons/artisan-coupons.js — 匠人·优惠券适用范围
// 匠人对每个平台券模板设置：是否接受 + 适用场景/工艺/作品 + 最低门槛
const couponService = require('../../services/coupon.service');
const shopService = require('../../services/shop.service');
const account = require('../../services/account.service');

const SCENE_OPTS = [
  { id: 'all',    name: '全部场景' },
  { id: 'tea',    name: '茶事雅集' },
  { id: 'dining', name: '酒食之器' },
  { id: 'study',  name: '文房清供' },
  { id: 'space',  name: '空间陈设' },
  { id: 'wear',   name: '随身佩戴' }
];

Page({
  data: {
    sid: '',
    shopName: '',
    list: [],          // 平台所有券模板
    myScopes: {},     // 该店铺对每个模板的设置
    editor: false,
    editingTpl: null,
    editingScope: null,
    sceneOpts: SCENE_OPTS,
    craftSubs: ['釉下彩绘','釉上彩绘','青花','斗彩','颜色釉','开片','粉彩','新彩','柴烧','手捏','素胎','祭红','建盏','影青','青花釉里红','捏花','玲珑']
  },

  async onLoad() {
    await couponService.ensureSeed();
    const user = account.user() || {};
    const fallbackArtisan = require('../../data/shops').shops[0].artisan;
    const shop = await shopService.byArtisan(user.artisanName || fallbackArtisan);
    this.setData({ sid: shop ? shop.sid : 'S1', shopName: shop ? shop.shopName : '我的店铺' });
    await this.refresh();
  },

  async onShow() { await this.refresh(); },

  async refresh() {
    const tpls = await couponService.listTemplates();
    const my = await couponService.listMineScope(this.data.sid);
    let acceptedCount = 0;
    let rejectedCount = 0;
    const list = tpls.map((t) => {
      const sc = my[t.id] || { accepted: true, scenes: [], craftSubs: [], productIds: [], minThreshold: 0 };
      const row = this.decoate(t, sc);
      if (row._accepted) acceptedCount += 1; else rejectedCount += 1;
      return row;
    });
    this.setData({ list, myScopes: my, acceptedCount, rejectedCount });
  },

  // 注意：WXML 绑定不支持函数调用（如 toFixed / 模块方法），
  // 所有展示文案与样式类都在这里预计算，模板中只做取值。
  decoate(t, sc) {
    const accepted = sc.accepted !== false;
    let face = '';
    if (t.type === 'discount') face = (Number(t.amount || 100) / 10).toFixed(1) + '折';
    else face = '¥' + (t.amount || 0);
    const faceCls = t.type === 'discount' ? 'blue' : (t.type === 'free' ? 'green' : 'clay');
    let scopeText = '';
    if (!accepted) scopeText = '本店铺不接受';
    else if (sc.scenes && sc.scenes.length) scopeText = '限场景：' + sc.scenes.map((s) => this.sceneText(s)).join(' / ');
    else if (sc.craftSubs && sc.craftSubs.length) scopeText = '限工艺：' + sc.craftSubs.join(' / ');
    else scopeText = '本店铺全部作品可用';
    return Object.assign({}, t, {
      _accepted: accepted,
      _scopeText: scopeText,
      _minThreshold: sc.minThreshold || 0,
      _face: face,
      _faceCls: faceCls,
      _typeText: couponService.typeText(t.type)
    });
  },

  sceneText(id) {
    const found = SCENE_OPTS.find((s) => s.id === id);
    return found ? found.name : id;
  },

  async openEditor(e) {
    const id = e.currentTarget.dataset.id;
    const t = await couponService.getTemplate(id);
    if (!t) return;
    const my = await couponService.listMineScope(this.data.sid);
    const sc = Object.assign({ accepted: true, scenes: [], craftSubs: [], productIds: [], minThreshold: 0 }, my[id] || {});
    // 编辑器里同样只能用预计算字段（_face / _faceCls / _typeText）
    this.setData({ editor: true, editingTpl: this.decoate(t, sc), editingScope: sc });
  },
  closeEditor() { this.setData({ editor: false, editingTpl: null, editingScope: null }); },

  toggleAccept() {
    const sc = Object.assign({}, this.data.editingScope);
    sc.accepted = !sc.accepted;
    this.setData({ editingScope: sc });
  },

  toggleScene(e) {
    const id = e.currentTarget.dataset.id;
    const sc = Object.assign({}, this.data.editingScope);
    sc.scenes = sc.scenes || [];
    const i = sc.scenes.indexOf(id);
    if (i >= 0) sc.scenes.splice(i, 1);
    else sc.scenes.push(id);
    this.setData({ editingScope: sc });
  },

  toggleCraft(e) {
    const v = e.currentTarget.dataset.v;
    const sc = Object.assign({}, this.data.editingScope);
    sc.craftSubs = sc.craftSubs || [];
    const i = sc.craftSubs.indexOf(v);
    if (i >= 0) sc.craftSubs.splice(i, 1);
    else sc.craftSubs.push(v);
    this.setData({ editingScope: sc });
  },

  onMinThreshold(e) {
    const sc = Object.assign({}, this.data.editingScope);
    sc.minThreshold = Math.max(0, Number(e.detail.value || 0));
    this.setData({ editingScope: sc });
  },

  async save() {
    const sid = this.data.sid;
    if (!this.data.editingTpl) { this.closeEditor(); return; }
    const tplId = this.data.editingTpl.id;
    const sc = this.data.editingScope;
    await couponService.setScope(sid, tplId, sc);
    this.closeEditor();
    await this.refresh();
    wx.showToast({ title: '已保存', icon: 'success' });
  },

  // 快捷开关：接受 / 拒绝
  async quickToggle(e) {
    const id = e.currentTarget.dataset.id;
    const sid = this.data.sid;
    const cur = (await couponService.getScope(sid, id)) || {};
    await couponService.setScope(sid, id, Object.assign({}, cur, { accepted: !(cur.accepted !== false) }));
    await this.refresh();
    wx.showToast({ title: '已更新', icon: 'none' });
  }
});