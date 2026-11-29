const adminGuard = require('../../utils/adminGuard');
// pages/admin-category/admin-category.js — 管理员 · 类目与标签配置
// 三级类目：场景（一级）→ 器形（二级）→ 工艺（三级 + 细分）
// 独立标签库：分组 / 启用 / 热门 / 批量 / 类目关联
const platform = require('../../utils/platform');
const auth = require('../../utils/auth');

const TABS = [
  { key: 'scene', label: '场景类目' },
  { key: 'vessel', label: '器形（二级）' },
  { key: 'craft', label: '工艺类目' },
  { key: 'tag', label: '标签库' }
];

const TAG_GROUPS = ['工艺特征', '釉色', '器型', '交易属性', '认证等级', '其他'];

Page({
  data: {
    tabs: TABS,
    tab: 'scene',
    stats: {},
    scenes: [],
    crafts: [],
    tags: [],
    tagsFiltered: [],
    tagGroups: TAG_GROUPS,

    // 场景：当前展开的二级（器形）
    openScene: '',

    // 工艺：当前展开的细分面板
    openCraft: '',

    // 标签分组筛选
    tagGroup: 'all',
    tagGroupOpts: [],

    // 标签批量模式
    tagBatch: false,
    tagSel: {},
    _tagSelCount: 0,
    _tagAllChecked: false,

    // 通用编辑面板
    editor: false,
    editKind: '',      // scene / vessel / craft / craftsub / tag
    editTitle: '',
    form: { name: '', desc: '', group: '' },
    editError: '',
    editErrKey: '',
    editScope: '',     // vessel / craftsub 归属 id

    // 标签编辑附加
    tagEnabled: true,
    tagHot: false,

    // 标签-类目关联面板
    bindPanel: false,
    bindSceneId: '',
    bindSceneName: '',
    bindList: [],      // 全部标签 + 是否已绑定
    _bindCount: 0,

    // 通用确认面板（删除保护）
    confirmPanel: false,
    confirmTitle: '',
    confirmText: '',
    confirmAction: '',
    confirmSid: ''
  },

  onLoad() {
    platform.ensureSeed();
    this.refresh();
  },

  async onShow() {
    if (!(await this.guardAdmin())) return;
    this.refresh();
  },

  // 管理员守卫（T0-8）：角色 → 数据源 → 服务端 step-up。
  // 40302（验证过期/撤销）由 core/http.js 统一提示并退回上一页，不跳登录。
  async guardAdmin() {
    return adminGuard.guardAdmin();
  },

  refresh() {
    const c = platform.loadCategory();
    const tagNameMap = {};
    c.tags.forEach((t) => { tagNameMap[t.id] = t.name; });

    // 场景：附器形数量 / 绑定标签名 / 排序位
    const scenes = c.scenes.map((s, i) => {
      const boundTags = (s.tags || []).map((id) => ({
        id, name: tagNameMap[id] || id, _missing: !tagNameMap[id]
      }));
      return Object.assign({}, s, {
        _subCount: s.subs.length,
        _subText: s.subs.join(' · ') || '暂无器形',
        _vesselList: s.subs.map((n) => ({ name: n })),
        _tagList: boundTags,
        _tagCount: boundTags.length,
        _tagMissing: boundTags.filter((t) => t._missing).length,
        _idx: i + 1,
        _canUp: i > 0,
        _canDown: i < c.scenes.length - 1
      });
    });

    // 工艺：附细分
    const crafts = c.crafts.map((x, i) => Object.assign({}, x, {
      _subCount: x.subs.length,
      _subText: x.subs.join(' · ') || '暂无细分',
      _subList: x.subs.map((n) => ({ name: n })),
      _idx: i + 1,
      _canUp: i > 0,
      _canDown: i < c.crafts.length - 1
    }));

    // 标签
    const groupSet = [];
    c.tags.forEach((t) => { if (groupSet.indexOf(t.group) < 0) groupSet.push(t.group); });
    const tagGroupOpts = [{ key: 'all', name: '全部' }].concat(groupSet.map((g) => ({ key: g, name: g })));
    const tagGroup = this.data.tagGroup;
    const tags = c.tags.map((t) => Object.assign({}, t, {
      _groupText: t.group || '其他',
      _stateText: t.enabled ? '已启用' : '已停用',
      _usage: platform.tagUsage(t.id),
      _usageText: platform.tagUsage(t.id) > 0 ? '被 ' + platform.tagUsage(t.id) + ' 个类目引用' : '未被类目引用'
    }));
    const tagsFiltered = tagGroup === 'all' ? tags : tags.filter((t) => t.group === tagGroup);

    // 批量勾选态重算
    const sel = {};
    let selCount = 0;
    tagsFiltered.forEach((t) => { if (this.data.tagSel[t.id]) { sel[t.id] = true; selCount++; } });

    this.setData({
      scenes,
      crafts,
      tags,
      tagsFiltered,
      tagGroupOpts,
      tagSel: sel,
      _tagSelCount: selCount,
      _tagAllChecked: tagsFiltered.length > 0 && selCount === tagsFiltered.length,
      stats: platform.catStats()
    });
  },

  switchTab(e) {
    this.setData({
      tab: e.currentTarget.dataset.k, openScene: '', openCraft: '',
      tagBatch: false, tagSel: {}, _tagSelCount: 0, _tagAllChecked: false
    }, () => this.refresh());
  },
  noop() { /* 阻止穿透 */ },

  /* ---------- 展开 ---------- */
  toggleScene(e) {
    const id = e.currentTarget.dataset.id;
    this.setData({ openScene: this.data.openScene === id ? '' : id });
  },
  toggleCraft(e) {
    const id = e.currentTarget.dataset.id;
    this.setData({ openCraft: this.data.openCraft === id ? '' : id });
  },

  /* ---------- 排序 ---------- */
  moveScene(e) {
    const id = e.currentTarget.dataset.id;
    const dir = e.currentTarget.dataset.d;
    const r = platform.moveScene(id, dir);
    if (!r.ok) { wx.showToast({ title: r.reason, icon: 'none' }); return; }
    this.refresh();
  },
  moveCraft(e) {
    const id = e.currentTarget.dataset.id;
    const dir = e.currentTarget.dataset.d;
    const r = platform.moveCraft(id, dir);
    if (!r.ok) { wx.showToast({ title: r.reason, icon: 'none' }); return; }
    this.refresh();
  },

  /* ---------- 标签-类目关联 ---------- */
  openBind(e) {
    const id = e.currentTarget.dataset.id;
    const s = this.data.scenes.find((x) => x.id === id);
    if (!s) return;
    const c = platform.loadCategory();
    const bound = s.tags || [];
    const bindList = c.tags.map((t) => ({
      id: t.id, name: t.name,
      group: t.group || '其他',
      _on: bound.indexOf(t.id) >= 0,
      _disabled: !t.enabled
    }));
    this.setData({
      bindPanel: true, bindSceneId: id, bindSceneName: s.name,
      bindList, _bindCount: bindList.filter((b) => b._on).length
    });
  },
  closeBind() { this.setData({ bindPanel: false }); },
  toggleBind(e) {
    const tid = e.currentTarget.dataset.tid;
    const list = this.data.bindList.map((b) => (b.id === tid ? Object.assign({}, b, { _on: !b._on }) : b));
    this.setData({ bindList: list, _bindCount: list.filter((b) => b._on).length });
  },
  saveBind() {
    const c = platform.loadCategory();
    const sceneId = this.data.bindSceneId;
    const s = c.scenes.find((x) => x.id === sceneId);
    if (!s) { wx.showToast({ title: '类目不存在', icon: 'none' }); return; }
    const cur = s.tags || [];
    const want = this.data.bindList.filter((b) => b._on).map((b) => b.id);
    // 解绑已移除项
    cur.filter((id) => want.indexOf(id) < 0).forEach((id) => platform.unbindTag(sceneId, id));
    // 绑定新增项
    want.filter((id) => cur.indexOf(id) < 0).forEach((id) => platform.bindTag(sceneId, id));
    this.setData({ bindPanel: false });
    this.refresh();
    wx.showToast({ title: '已保存 ' + want.length + ' 个关联标签', icon: 'none' });
  },

  /* ---------- 通用编辑器 ---------- */
  openAdd(e) {
    const kind = e.currentTarget.dataset.k;
    const scope = e.currentTarget.dataset.scope || '';
    const titles = {
      scene: '新增场景类目',
      vessel: '新增器形',
      craft: '新增工艺类目',
      craftsub: '新增工艺细分',
      tag: '新增标签'
    };
    this.setData({
      editor: true, editKind: kind, editScope: scope,
      editTitle: titles[kind] || '新增',
      form: { name: '', desc: '', group: TAG_GROUPS[0] },
      editError: '', editErrKey: '',
      tagEnabled: true, tagHot: false
    });
  },
  openEditScene(e) {
    const id = e.currentTarget.dataset.id;
    const s = this.data.scenes.find((x) => x.id === id);
    if (!s) return;
    this.setData({
      editor: true, editKind: 'sceneEdit', editScope: id, editTitle: '编辑场景类目',
      form: { name: s.name, desc: s.desc || '', group: '' }, editError: '', editErrKey: ''
    });
  },
  openEditCraft(e) {
    const id = e.currentTarget.dataset.id;
    const c = this.data.crafts.find((x) => x.id === id);
    if (!c) return;
    this.setData({
      editor: true, editKind: 'craftEdit', editScope: id, editTitle: '编辑工艺类目',
      form: { name: c.name, desc: c.check || '', group: '' }, editError: '', editErrKey: ''
    });
  },
  openEditTag(e) {
    const id = e.currentTarget.dataset.id;
    const t = this.data.tags.find((x) => x.id === id);
    if (!t) return;
    this.setData({
      editor: true, editKind: 'tagEdit', editScope: id, editTitle: '编辑标签',
      form: { name: t.name, desc: '', group: t.group || '其他' },
      editError: '', editErrKey: '',
      tagEnabled: !!t.enabled, tagHot: !!t.hot
    });
  },
  closeEditor() { this.setData({ editor: false, editError: '', editErrKey: '' }); },

  onFormName(e) { this.setData({ 'form.name': e.detail.value, editError: '' }); },
  onFormDesc(e) { this.setData({ 'form.desc': e.detail.value }); },
  pickTagGroup(e) { this.setData({ 'form.group': e.currentTarget.dataset.g }); },
  toggleTagEnabledForm() { this.setData({ tagEnabled: !this.data.tagEnabled }); },
  toggleTagHotForm() { this.setData({ tagHot: !this.data.tagHot }); },

  /* ---------- 提交 ---------- */
  submitEditor() {
    const kind = this.data.editKind;
    const f = this.data.form;
    const name = String(f.name || '').trim();
    if (!name) { this.err('name', '请填写名称'); return; }

    let r = { ok: true };
    if (kind === 'scene') r = platform.addScene({ name, desc: f.desc });
    else if (kind === 'sceneEdit') r = platform.updateScene(this.data.editScope, { name, desc: f.desc });
    else if (kind === 'vessel') r = platform.addVessel(this.data.editScope, name);
    else if (kind === 'craft') r = platform.addCraft({ name, check: f.desc });
    else if (kind === 'craftEdit') r = platform.updateCraft(this.data.editScope, { name, check: f.desc });
    else if (kind === 'craftsub') r = platform.addCraftSub(this.data.editScope, name);
    else if (kind === 'tag') r = platform.addTag({ name, group: f.group, hot: this.data.tagHot });
    else if (kind === 'tagEdit') {
      r = platform.updateTag(this.data.editScope, {
        name, group: f.group, enabled: this.data.tagEnabled, hot: this.data.tagHot
      });
    }

    if (!r.ok) { this.err('name', r.reason); return; }

    const toasts = {
      scene: '场景类目已新增', sceneEdit: '场景类目已更新',
      vessel: '器形已新增', craft: '工艺类目已新增', craftEdit: '工艺类目已更新',
      craftsub: '工艺细分已新增', tag: '标签已新增', tagEdit: '标签已更新'
    };
    this.setData({ editor: false });
    this.refresh();
    wx.showToast({ title: toasts[kind] || '已保存', icon: 'success' });
  },
  err(key, msg) { this.setData({ editError: msg, editErrKey: key }); },

  /* ---------- 删除（含引用保护） ---------- */
  delScene(e) {
    const id = e.currentTarget.dataset.id;
    const s = this.data.scenes.find((x) => x.id === id);
    if (!s) return;
    const refs = platform.sceneRefs(id);
    // 有引用：走二次确认面板
    if (refs.ok && (refs.subs > 0 || refs.tags > 0)) {
      this.setData({
        confirmPanel: true, confirmAction: 'delScene', confirmSid: id,
        confirmTitle: '删除场景类目',
        confirmText: '「' + s.name + '」下仍有 ' + refs.subs + ' 个器形、' + refs.tags +
          ' 个绑定标签。删除后该类目将从市集筛选与发布引导中移除，条目标签关联一并解除，已发布作品不受影响。'
      });
      return;
    }
    this.confirmDel('删除场景类目', '确认删除「' + s.name + '」？', () => {
      platform.removeScene(id, true);
      this.refresh();
    });
  },
  delVessel(e) {
    const sceneId = e.currentTarget.dataset.sid;
    const name = e.currentTarget.dataset.name;
    this.confirmDel('删除器形', '确认从该类目移除器形「' + name + '」？', () => {
      const r = platform.removeVessel(sceneId, name);
      if (!r.ok) { wx.showToast({ title: r.reason, icon: 'none' }); return; }
      this.refresh();
    });
  },
  delCraft(e) {
    const id = e.currentTarget.dataset.id;
    const c = this.data.crafts.find((x) => x.id === id);
    if (!c) return;
    this.confirmDel('删除工艺类目', '「' + c.name + '」及其 ' + c._subCount + ' 个细分将被移除。', () => {
      platform.removeCraft(id);
      this.refresh();
    });
  },
  delCraftSub(e) {
    const craftId = e.currentTarget.dataset.cid;
    const name = e.currentTarget.dataset.name;
    this.confirmDel('删除工艺细分', '确认移除「' + name + '」？', () => {
      platform.removeCraftSub(craftId, name);
      this.refresh();
    });
  },
  delTag(e) {
    const id = e.currentTarget.dataset.id;
    const t = this.data.tags.find((x) => x.id === id);
    if (!t) return;
    const usage = platform.tagUsage(id);
    const extra = usage > 0 ? '该标签已被 ' + usage + ' 个类目引用，删除后将同步解除这些关联。' : '';
    this.confirmDel('删除标签', '确认删除标签「' + t.name + '」？' + extra, () => {
      platform.removeTag(id);
      this.refresh();
    });
  },

  confirmDel(title, content, fn) {
    wx.showModal({
      title, content, confirmColor: '#C0392B',
      success: (res) => { if (res.confirm) { fn(); wx.showToast({ title: '已删除', icon: 'none' }); } }
    });
  },

  // 引用保护确认面板
  closeConfirm() { this.setData({ confirmPanel: false }); },
  doConfirm() {
    const a = this.data.confirmAction;
    if (a === 'delScene') {
      platform.removeScene(this.data.confirmSid, true);
      this.setData({ confirmPanel: false });
      this.refresh();
      wx.showToast({ title: '已删除类目', icon: 'none' });
    }
  },

  /* ---------- 启用 / 停用 ---------- */
  toggleSceneEnabled(e) {
    const id = e.currentTarget.dataset.id;
    const s = this.data.scenes.find((x) => x.id === id);
    if (!s) return;
    platform.updateScene(id, { enabled: !s.enabled });
    this.refresh();
    wx.showToast({ title: s.enabled ? '已停用' : '已启用', icon: 'none' });
  },
  toggleCraftEnabled(e) {
    const id = e.currentTarget.dataset.id;
    const c = this.data.crafts.find((x) => x.id === id);
    if (!c) return;
    platform.updateCraft(id, { enabled: !c.enabled });
    this.refresh();
    wx.showToast({ title: c.enabled ? '已停用' : '已启用', icon: 'none' });
  },
  toggleTagEnabled(e) {
    const id = e.currentTarget.dataset.id;
    const t = this.data.tags.find((x) => x.id === id);
    if (!t) return;
    platform.updateTag(id, { enabled: !t.enabled });
    this.refresh();
    wx.showToast({ title: t.enabled ? '已停用' : '已启用', icon: 'none' });
  },
  toggleTagHot(e) {
    const id = e.currentTarget.dataset.id;
    const t = this.data.tags.find((x) => x.id === id);
    if (!t) return;
    platform.updateTag(id, { hot: !t.hot });
    this.refresh();
    wx.showToast({ title: t.hot ? '已取消热门' : '已设为热门', icon: 'none' });
  },

  /* ---------- 标签批量 ---------- */
  toggleTagBatch() {
    this.setData({
      tagBatch: !this.data.tagBatch, tagSel: {}, _tagSelCount: 0, _tagAllChecked: false
    });
  },
  toggleTagPick(e) {
    const id = e.currentTarget.dataset.id;
    const sel = Object.assign({}, this.data.tagSel);
    if (sel[id]) delete sel[id];
    else sel[id] = true;
    const count = Object.keys(sel).length;
    this.setData({
      tagSel: sel, _tagSelCount: count,
      _tagAllChecked: this.data.tagsFiltered.length > 0 && count === this.data.tagsFiltered.length
    });
  },
  toggleTagPickAll() {
    const allOn = this.data._tagAllChecked;
    const sel = {};
    if (!allOn) this.data.tagsFiltered.forEach((t) => { sel[t.id] = true; });
    this.setData({
      tagSel: sel, _tagSelCount: Object.keys(sel).length, _tagAllChecked: !allOn && this.data.tagsFiltered.length > 0
    });
  },
  batchTagAction(e) {
    const action = e.currentTarget.dataset.a;
    const ids = Object.keys(this.data.tagSel);
    if (!ids.length) { wx.showToast({ title: '请先选择标签', icon: 'none' }); return; }
    const r = platform.batchTags(ids, action);
    if (!r.ok) { wx.showToast({ title: r.reason, icon: 'none' }); return; }
    const texts = { enable: '已批量启用', disable: '已批量停用', hot: '已批量设为热门', unhot: '已批量取消热门' };
    this.setData({ tagSel: {}, _tagSelCount: 0, _tagAllChecked: false });
    this.refresh();
    wx.showToast({ title: texts[action] + ' ' + r.count + ' 个', icon: 'none' });
  },
  batchTagRemove() {
    const ids = Object.keys(this.data.tagSel);
    if (!ids.length) { wx.showToast({ title: '请先选择标签', icon: 'none' }); return; }
    wx.showModal({
      title: '批量删除标签',
      content: '将删除已勾选的 ' + ids.length + ' 个标签，并同步解除其与类目的关联，操作不可撤销。',
      confirmColor: '#C0392B',
      success: (res) => {
        if (!res.confirm) return;
        const r = platform.batchRemoveTags(ids);
        this.setData({ tagSel: {}, _tagSelCount: 0, _tagAllChecked: false });
        this.refresh();
        wx.showToast({ title: '已删除 ' + r.count + ' 个标签', icon: 'none' });
      }
    });
  },

  /* ---------- 标签分组筛选 ---------- */
  switchTagGroup(e) {
    this.setData({ tagGroup: e.currentTarget.dataset.k, tagSel: {}, _tagSelCount: 0, _tagAllChecked: false }, () => this.refresh());
  }
});
