// repositories/settings.repository.js — 平台设置
//
// 对应数据模型：platform_setting（键值，setting_value 为 JSON）+ platform_setting_audit（逐键留痕）。
//
// 设计要点：
//   1. **两种数据源、同一份对外形状**：local 包 utils/platform 的既有实现，
//      remote 打 /api/v1/admin/settings；上层 service 不感知差别。
//   2. **键名翻译只在适配层**：页面/本地用的是驼峰（shipLimit、noticeScope…），
//      库/后端用的是下划线（ship_limit、notice_scope…）。翻译只出现在本文件，
//      页面永远用驼峰，不散落 if (key === 'ship_limit')。
//   3. **失败一律抛错**：local 的 {ok:false,reason} 也转 throw，页面只有一条错误通道。
//   4. **折扣/佣金换算只在适配层**：platform_fee_rate 库语义是 0–1 比率（0.06 = 6%），
//      页面展示/编辑用百分数（6），commissionRate 字段存百分数。
//
// ⚠ 不修改 utils/platform.js：本地模拟仍由它承载，切到 remote 后完全不参与。

const http = require('../core/http');
const mock = require('../core/mock');
const platform = require('../utils/platform');

/* ============================================================
 * 0. 键名翻译（驼峰 ←→ 下划线，唯一出处）
 * ============================================================ */

// 页面键（驼峰）→ 库键（下划线）。页面历史上有的键没有库对应，这里不映射 = 只读展示、不落库。
const KEY_TO_DB = {
  shipLimit: 'ship_limit',
  autoConfirm: 'auto_confirm_days',
  returnWindow: 'return_window_days',
  supportRefundOnly: 'support_refund_only',
  supportExchange: 'support_exchange',
  fullRefundOnly: 'full_refund_only',

  settleCycle: 'settle_cycle',
  commissionRate: 'platform_fee_rate',
  minWithdraw: 'min_withdraw_amount',
  autoSettle: 'auto_settle',

  auditShop: 'audit_shop',
  auditWorks: 'audit_works',
  auditAutoVip: 'audit_auto_vip',
  reauditDays: 'reaudit_days',
  rejectFreeze: 'reject_freeze',

  bigAmount: 'big_amount',
  repeatTimes: 'repeat_times',
  autoFreeze: 'auto_freeze',
  disputeEscalateHours: 'dispute_escalate_hours',

  noticeEnabled: 'notice_enabled',
  notice: 'notice_text',
  noticeScope: 'notice_scope',

  allowRegister: 'allow_register',
  allowWechatLogin: 'allow_wechat_login',
  maintenance: 'maintenance_mode',
  showAds: 'show_ads',
  showRecommend: 'show_recommend'
};

const DB_TO_KEY = {};
Object.keys(KEY_TO_DB).forEach((k) => { DB_TO_KEY[KEY_TO_DB[k]] = k; });

// 库枚举 → 页面枚举（notice_scope 用库取值 all/customer/artisan，页面用 all/shops/buyers）
const SCOPE_DB_TO_UI = { all: 'all', customer: 'buyers', artisan: 'shops' };
const SCOPE_UI_TO_DB = { all: 'all', buyers: 'customer', shops: 'artisan' };

/* ============================================================
 * 1. 换算（唯一出处）
 * ============================================================ */

function feeToPercent(ratio) {
  const n = Number(ratio);
  if (!n) return 0;
  return Math.round(n * 1000) / 10; // 0.06 → 6；0.065 → 6.5
}
function percentToFee(pct) {
  const n = Number(pct);
  if (!n) return 0;
  return Math.round(n * 1000) / 100000; // 6 → 0.06；6.5 → 0.065
}

/* ============================================================
 * 2. 归一化出参（库值 → 页面驼峰值）
 * ============================================================ */

function normValue(key, value) {
  if (key === 'notice_scope') return SCOPE_DB_TO_UI[value] || value;
  return value;
}

function denormValue(key, value) {
  if (key === 'notice_scope') return SCOPE_UI_TO_DB[value] || value;
  return value;
}

/** 把后端 values map（下划线键）转成页面驼峰对象 */
function toUiMap(values) {
  const out = {};
  Object.keys(values || {}).forEach((dbKey) => {
    const uiKey = DB_TO_KEY[dbKey];
    if (!uiKey) return;
    out[uiKey] = normValue(dbKey, values[dbKey]);
  });
  // commissionRate 页面存百分数
  if (out.commissionRate !== undefined) out.commissionRate = feeToPercent(out.commissionRate);
  return out;
}

/* ============================================================
 * 3. 公告（local）
 * ============================================================ */

const local = {
  ensureSeed() {
    platform.ensureSeed();
    return mock.write(true);
  },
  list() {
    const s = platform.loadSettings();
    return mock.resolve({ values: Object.assign({}, s) });
  },
  save(patch) {
    // patch 是驼峰键的部分更新
    const cur = platform.loadSettings();
    Object.keys(patch || {}).forEach((k) => { cur[k] = patch[k]; });
    platform.saveSettings(cur);
    return mock.resolve({ values: Object.assign({}, cur) });
  },
  reset() {
    platform.resetSettings();
    return mock.resolve({ values: Object.assign({}, platform.loadSettings()) });
  }
};

/* ============================================================
 * 4. remote
 * ============================================================ */

const remote = {
  ensureSeed() { return Promise.resolve(true); },
  list() {
    return http.get('/admin/settings').then((res) => ({ values: toUiMap((res && res.values) || {}) }));
  },
  save(patch) {
    // 驼峰 → 下划线，且把佣金百分数 → 比率
    const updates = {};
    Object.keys(patch || {}).forEach((k) => {
      const dbKey = KEY_TO_DB[k];
      if (!dbKey) return; // 无库对应键：忽略（不把页面遗留字段塞给后端）
      let v = patch[k];
      if (dbKey === 'platform_fee_rate') v = percentToFee(v);
      else v = denormValue(dbKey, v);
      updates[dbKey] = v;
    });
    return http.patch('/admin/settings', { updates }).then((res) => ({ values: toUiMap((res && res.values) || {}) }));
  },
  reset() {
    return http.post('/admin/settings/reset', {}).then((res) => ({ values: toUiMap((res && res.values) || {}) }));
  }
};

module.exports = { local, remote, KEY_TO_DB, DB_TO_KEY, feeToPercent, percentToFee, toUiMap };
