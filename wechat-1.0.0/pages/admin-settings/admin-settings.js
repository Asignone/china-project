const adminGuard = require('../../utils/adminGuard');
// pages/admin-settings/admin-settings.js — 管理员 · 平台设置
// ⚠️ 与「个人设置」(pages/settings) 严格区分：
//    个人设置：面向"我自己"（通知偏好 / 隐私 / 账号安全 / 缓存）
//    平台设置：面向"全平台"（交易与结算规则 / 审核策略 / 风控阈值 / 平台公告 / 运营开关）
//
// 渲染由 platform.SETTINGS_GROUPS 元数据驱动：
//   type = bool | number | enum | text
//   number 携带 unit / min / max / step / hint
//   所有展示文案预计算成 _xxx 字段（WXML 不支持函数调用）
const platform = require('../../utils/platform');
const settings = require('../../services/settings.service');

const GROUPS = platform.SETTINGS_GROUPS;

// Tab = 五个设置分组 + 运营开关（运营开关为独立分组，不在 SETTINGS_GROUPS 内）
const TABS = GROUPS.map((g) => ({ key: g.key, label: g.name, icon: g.icon }))
  .concat([{ key: 'ops', label: '运营开关', icon: '⚙️' }]);

// 运营开关组（保留原有细粒度开关，独立维护）
const OPS_GROUPS = [
  {
    title: '账号与访问',
    items: [
      { key: 'allowRegister', name: '开放注册', desc: '关闭后新用户无法注册账号' },
      { key: 'allowWechatLogin', name: '开放微信登录', desc: '允许使用微信授权快捷登录' },
      { key: 'maintenance', name: '维护模式', desc: '开启后前台提示系统维护中，商家后台仍可用' }
    ]
  },
  {
    title: '内容与流量',
    items: [
      { key: 'showAds', name: '展示广告位', desc: '控制首页与详情页广告/推荐位的整体开关' },
      { key: 'showRecommend', name: '展示推荐位', desc: '控制首页个性化推荐区块' }
    ]
  }
];

// 布尔开关的中文名（Toast 用）
const LABELS = {};
SETTINGS_WALK((it) => { LABELS[it.key] = it.name; });
OPS_GROUPS.forEach((g) => g.items.forEach((it) => { LABELS[it.key] = it.name; }));

function SETTINGS_WALK(fn) {
  GROUPS.forEach((g) => (g.items || []).forEach((it) => fn(it, g)));
}

Page({
  data: {
    tabs: TABS,
    tab: 'trade',
    groups: GROUPS,
    s: {},               // 平台设置（含 _ 预计算字段）

    // 当前 Tab 的渲染视图（元数据 + 值 + 展示文案）
    view: { key: 'trade', title: '', desc: '', items: [] },

    // 公告编辑
    noticeDraft: '',
    noticeEditing: false,
    noticeCount: 0,

    // 运营开关
    opsGroups: OPS_GROUPS,

    // 数字输入面板
    numPanel: false,
    numTitle: '',
    numKey: '',
    numValue: '',
    numUnit: '',
    numHint: '',
    numRange: '',
    numError: ''
  },

  onLoad() {
    this.refresh();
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

  /* ============ 刷新：预计算全部展示文案 ============ */
  async refresh() {
    let s;
    try {
      s = await settings.list();
    } catch (e) {
      const msg = (e && e.message) || '平台设置加载失败';
      wx.showToast({ title: String(msg).slice(0, 60), icon: 'none', duration: 2500 });
      return;
    }

    const view = Object.assign({}, s, {
      _settleText: this.enumText_('settleCycle', s.settleCycle),
      _commissionText: s.commissionRate > 0 ? s.commissionRate + '%' : '不抽成',
      _shipLimitText: s.shipLimit + ' 小时',
      _autoConfirmText: s.autoConfirm + ' 天',
      _returnWindowText: s.returnWindow + ' 天',
      _reauditText: s.reauditDays + ' 天',
      _bigAmountText: '¥' + Number(s.bigAmount).toLocaleString('zh-CN'),
      _repeatTimesText: s.repeatTimes + ' 次',
      _minWithdrawText: '¥' + Number(s.minWithdraw).toLocaleString('zh-CN'),
      _escalateText: s.disputeEscalateHours + ' 小时',
      _noticeScopeText: this.enumText_('noticeScope', s.noticeScope),
      // 佣金示例（WXML 无法做复杂算术时的兜底，同时保留原表达式兼容）
      _sampleSettle: s.commissionRate > 0 ? (1000 - s.commissionRate * 10) : 1000,
      _sampleFee: s.commissionRate > 0 ? s.commissionRate * 10 : 0
    });

    this.setData({
      s: view,
      noticeDraft: s.notice,
      noticeCount: String(s.notice || '').length
    });
    this.buildView(this.data.tab, view);
  },

  // 枚举取值 → 文案
  enumText_(itemKey, val) {
    let out = '';
    SETTINGS_WALK((it) => {
      if (it.key !== itemKey || it.type !== 'enum') return;
      const o = (it.options || []).find((x) => x.key === val);
      if (o) out = o.name;
    });
    return out || String(val || '');
  },

  // 组装当前 Tab 视图：元数据 + 值 + 展示文案 + 选中索引
  buildView(tabKey, s) {
    const raw = s || this.data.s;
    if (tabKey === 'ops') {
      this.setData({
        view: { key: 'ops', title: '运营开关', desc: '账号访问与内容流量总闸', items: [] },
        opsGroups: OPS_GROUPS.map((g) => ({
          title: g.title,
          items: g.items.map((it) => Object.assign({}, it, { val: !!raw[it.key] }))
        }))
      });
      return;
    }

    const g = platform.settingsGroup(tabKey);
    if (!g) return;
    const items = (g.items || []).map((it) => {
      const val = raw[it.key];
      const o = {
        key: it.key,
        name: it.name,
        type: it.type,
        hint: it.hint || '',
        unit: it.unit || '',
        val: val,
        boolVal: !!val
      };

      if (it.type === 'number') {
        o.text = this.numText_(it, val);
        o.range = '范围 ' + it.min + '–' + it.max + (it.unit || '');
        o.rangeText = it.min + '–' + it.max + (it.unit || '');
      } else if (it.type === 'enum') {
        const opts = it.options || [];
        let idx = opts.findIndex((x) => x.key === val);
        if (idx < 0) idx = 0;
        o.options = opts;
        o.optionNames = opts.map((x) => x.name);
        o.index = idx;
        o.text = (opts[idx] || {}).name || '';
      } else if (it.type === 'text') {
        o.text = String(val || '');
        o.brief = o.text.length > 24 ? o.text.slice(0, 24) + '…' : o.text;
      }
      return o;
    });

    this.setData({ view: { key: g.key, title: g.name, desc: g.desc, items: items } });
  },

  // 数字格式化（按单位）
  numText_(it, val) {
    const v = Number(val) || 0;
    if (it.unit === '元') return '¥' + v.toLocaleString('zh-CN');
    if (it.unit === '%') return v > 0 ? v + '%' : '不抽成';
    return v + (it.unit ? ' ' + it.unit : '');
  },

  switchTab(e) {
    const k = e.currentTarget.dataset.k;
    this.setData({ tab: k });
    this.buildView(k);
  },

  /* ---------- 布尔开关（元数据驱动，统一入口） ---------- */
  async toggle(e) {
    const key = e.currentTarget.dataset.k;
    const cur = !!this.data.s[key];
    try {
      const next = await settings.saveKey(key, !cur);
      this.data.s[key] = !cur;
      this.applyValues(next);
      wx.showToast({ title: (cur ? '已关闭' : '已开启') + this.labelOf(key), icon: 'none' });
    } catch (err) {
      this.fail(err, '保存失败');
    }
  },
  // 把服务端返回的值合并回当前视图（局部刷新，不重拉）
  applyValues(next) {
    const merged = Object.assign({}, this.data.s, next || {});
    this.setData({ s: merged });
    this.buildView(this.data.tab, merged);
  },
  labelOf(key) {
    return LABELS[key] || '设置';
  },
  fail(err, fallback) {
    const msg = (err && err.message) || fallback || '操作失败';
    wx.showToast({ title: String(msg).slice(0, 60), icon: 'none', duration: 2500 });
  },

  /* ---------- 枚举（picker） ---------- */
  async onEnumChange(e) {
    const itemKey = e.currentTarget.dataset.k;
    const idx = Number(e.detail.value);
    // 从元数据里找该项的 options，避免硬编码
    let picked = null;
    SETTINGS_WALK((it) => {
      if (it.key !== itemKey || it.type !== 'enum') return;
      const opts = it.options || [];
      picked = opts[idx] || null;
    });
    if (!picked) return;
    try {
      const next = await settings.saveKey(itemKey, picked.key);
      this.data.s[itemKey] = picked.key;
      this.applyValues(next);
      wx.showToast({ title: '已更新为' + picked.name, icon: 'none' });
    } catch (err) {
      this.fail(err, '保存失败');
    }
  },

  // 兼容旧方法名
  onSettleChange(e) {
    this.onEnumChange({
      currentTarget: { dataset: { k: 'settleCycle' } },
      detail: e.detail
    });
  },

  /* ---------- 数字输入面板（min/max/step 全部来自元数据） ---------- */
  openNum(e) {
    const key = e.currentTarget.dataset.k;
    let meta = null;
    SETTINGS_WALK((it) => { if (it.key === key) meta = it; });
    if (!meta) meta = { name: '设置', unit: '', hint: '', min: '', max: '' };

    this.setData({
      numPanel: true, numKey: key, numTitle: meta.name,
      numUnit: meta.unit || '', numHint: meta.hint || '',
      numRange: meta.min === '' ? '' : '范围 ' + meta.min + '–' + meta.max + (meta.unit || ''),
      numValue: String(this.data.s[key]), numError: ''
    });
  },
  closeNum() { this.setData({ numPanel: false, numError: '' }); },
  noop() { /* 阻止穿透 */ },
  onNumInput(e) { this.setData({ numValue: e.detail.value, numError: '' }); },

  saveNum() {
    const key = this.data.numKey;
    const raw = String(this.data.numValue || '').trim();
    const v = Number(raw);
    if (!raw || isNaN(v) || v < 0) { this.setData({ numError: '请输入有效的数字' }); return; }

    // 校验范围来自元数据
    let meta = null;
    SETTINGS_WALK((it) => { if (it.key === key) meta = it; });
    if (meta && meta.type === 'number') {
      if (v < meta.min || v > meta.max) {
        this.setData({ numError: meta.name + '应在 ' + meta.min + '–' + meta.max + (meta.unit || '') + ' 之间' });
        return;
      }
    }

    this.saveNumber(key, v);
  },
  async saveNumber(key, v) {
    try {
      const next = await settings.saveKey(key, v);
      this.data.s[key] = v;
      this.setData({ numPanel: false });
      this.applyValues(next);
      wx.showToast({ title: '已保存', icon: 'success' });
    } catch (err) {
      this.fail(err, '保存失败');
    }
  },

  /* ---------- 公告文本编辑 ---------- */
  editNotice() { this.setData({ noticeEditing: true, noticeDraft: this.data.s.notice, noticeCount: String(this.data.s.notice || '').length }); },
  onNoticeInput(e) {
    const t = e.detail.value;
    this.setData({ noticeDraft: t, noticeCount: String(t || '').length });
  },
  cancelNotice() { this.setData({ noticeEditing: false }); },
  saveNotice() {
    const t = String(this.data.noticeDraft || '').trim();
    if (t.length < 6) { wx.showToast({ title: '公告内容至少 6 个字', icon: 'none' }); return; }
    this.saveText('notice', t);
  },
  async saveText(key, t) {
    try {
      const next = await settings.saveKey(key, t);
      this.data.s[key] = t;
      this.setData({ noticeEditing: false });
      this.applyValues(next);
      wx.showToast({ title: '公告已更新', icon: 'success' });
    } catch (err) {
      this.fail(err, '保存失败');
    }
  },

  // 文本类设置（元数据 type=text）统一入口：目前仅公告内容
  openText(e) {
    const key = e.currentTarget.dataset.k;
    if (key === 'notice') { this.editNotice(); return; }
  },

  /* ---------- 重置 ---------- */
  reset() {
    wx.showModal({
      title: '恢复默认设置',
      content: '所有平台参数将恢复为出厂默认值（交易规则 / 结算佣金 / 审核策略 / 风控阈值 / 公告 / 运营开关）。',
      confirmColor: '#C0392B',
      success: async (res) => {
        if (!res.confirm) return;
        try {
          const next = await settings.reset();
          this.applyValues(next);
          wx.showToast({ title: '已恢复默认', icon: 'success' });
        } catch (err) {
          this.fail(err, '恢复默认失败');
        }
      }
    });
  },

  /* ---------- 跳转个人设置做对比 ---------- */
  goPersonal() {
    wx.showModal({
      title: '个人设置 vs 平台设置',
      content: '个人设置面向「我自己」（通知偏好、隐私、账号安全、缓存），入口在「我的 → 设置」。此处为平台级参数，影响全平台所有用户与商家。',
      showCancel: false, confirmColor: '#B06550'
    });
  },

  /* ---------- 关联跳转（公告发布 / 类目 / 仲裁 / 资质） ---------- */
  goAnnounce() {
    wx.navigateTo({ url: '/pages/admin-announce/admin-announce' });
  },
  goCategory() {
    wx.navigateTo({ url: '/pages/admin-category/admin-category' });
  },
  goRiskRules() {
    wx.navigateTo({ url: '/pages/admin-orders/admin-orders?filter=risk' });
  }
});
