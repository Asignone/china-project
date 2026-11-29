// services/account.service.js — 账号、登录、角色与「我的」页聚合
//
// 三层职责切分：
//   repository：账号记录、会话、验证码、资料读写（本地存储 / 服务端）
//   service   ：登录态写入 App、角色权限判定、页面 view model 聚合
//   page      ：只负责渲染与交互
//
// 角色模型：顾客（默认）→ 匠人（入驻审核通过）→ 管理员（白名单 + 二次口令验证）。

const repos = require('../repositories/index.js');
const http = require('../core/http');
const storage = require('../core/storage');
const feedback = require('../core/feedback');

const GUEST = repos.GUEST;

function app() {
  try { return getApp(); } catch (e) { return null; }
}

/* ---------------- 会话 ---------------- */
async function ensureSeed() {
  try { await repos.account.ensureSeed(); } catch (e) { /* 忽略 */ }
}

async function session() {
  try { return await repos.account.session(); } catch (e) { return null; }
}

async function current() {
  try { return await repos.account.current(); } catch (e) { return null; }
}

async function isLogin() {
  const acc = await current();
  return !!acc;
}

// App 全局用户（同步读取，页面 onShow 直接取）
function user() {
  const a = app();
  return (a && a.getUser && a.getUser()) || null;
}

function setUser(u) {
  const a = app();
  if (a && a.setUser) a.setUser(u);
}

// 登录成功后统一落地：token + App 用户态 + 游客数据合并（只一次）
async function applyLogin(res) {
  if (!res) return null;
  if (res.token) http.setToken(res.token);
  const u = res.user || null;
  if (u) {
    setUser(u);
    // V4 §15.3：只合并 cart / favs，且以 u{id}:merged_from_guest 标记保证只执行一次
    const uid = u.uid || u.id;
    if (uid) storage.mergeGuestInto(uid);
  }
  return u;
}

/**
 * 退出登录（T0-8）：
 *   1) 通知服务端（remote 会让 step-up 会话失效）；
 *   2) 清 token / session / user；
 *   3) 清**当前用户**的私有缓存（公共与本机配置保留）。
 * 顺序很重要：先拿 uid 再清 session，否则算不出要清谁的 key。
 */
async function logout() {
  const u = user() || {};
  const uid = u.uid || u.id;
  try { await repos.account.logout(); } catch (e) { /* 服务端失败也要清本地 */ }
  http.setToken('');
  if (uid) storage.clearPrivate(uid);
  storage.remove('session');
  storage.remove('user_no');
  setUser(GUEST);
  return true;
}

/* ---------------- 角色权限 ---------------- */
function isAdminAccount(acc) {
  if (!acc) return false;
  if (acc.isAdmin || acc.role === 'admin') return true;
  return (acc.roles || []).indexOf('admin') >= 0;
}

function availableRoles(acc) {
  const roles = ['customer'];
  if (!acc) return roles;
  const raw = acc.roles || [];
  if (acc.isArtisan || acc.role === 'artisan' || raw.indexOf('artisan') >= 0) roles.push('artisan');
  if (isAdminAccount(acc)) roles.push('admin');
  return roles;
}

function canUseRole(role, acc) {
  return availableRoles(acc).indexOf(role) >= 0;
}

/* ---------------- 管理员二次验证（T0-6 契约，T0-8 接入） ----------------
 * 状态**只**来自服务端 GET /auth/admin-verify；前端不保存任何"已验证"标记。
 * 四种返回：required / verified / expiresAt / unavailable（本地数据源）。
 * ------------------------------------------------------------------ */

/** 当前 step-up 状态；远程失败时按"未验证"处理（fail-closed） */
async function adminStepUpState() {
  try {
    return await repos.account.adminStepUpState();
  } catch (e) {
    return { required: true, verified: false, expiresAt: '', error: (e && e.message) || '状态获取失败' };
  }
}

/** 兼容旧调用名：只返回布尔，语义同 state.verified */
async function isAdminVerified() {
  const st = await adminStepUpState();
  return !!st.verified;
}

/** 发码（管理员账号绑定手机；请求体不带手机号） */
async function sendAdminCode() {
  try {
    return await repos.account.sendAdminCode();
  } catch (e) {
    return { ok: false, reason: (e && e.message) || '验证码发送失败' };
  }
}

/** 校验验证码；成功即建立 step-up 会话（绑定当前 JWT 的 jti） */
async function verifyAdminCode(code) {
  const c = String(code || '').trim();
  if (!/^\d{6}$/.test(c)) return { ok: false, reason: '请输入 6 位验证码' };
  try {
    const res = await repos.account.verifyAdminCode(c);
    return res || { ok: false, reason: '验证失败，请稍后重试' };
  } catch (e) {
    return { ok: false, code: e && e.code, reason: (e && e.message) || '验证失败，请稍后重试' };
  }
}

/** 主动退出管理员态（撤销当前 jti 的 step-up 会话） */
async function exitAdminStepUp() {
  try {
    return await repos.account.exitAdminStepUp();
  } catch (e) {
    return { ok: false, reason: (e && e.message) || '退出失败' };
  }
}

/**
 * 统一处理管理员接口的 40302：
 * 提示"验证已过期"并退回上一页，**不跳登录页**（主身份仍然有效）。
 * @returns {boolean} true 表示已识别并处理
 */
function handleStepUpRequired(e) {
  const code = e && (e.code || (e.payload && e.payload.code));
  if (Number(code) !== 40302) return false;
  wx.showToast({ title: '管理员验证已过期，请重新验证', icon: 'none', duration: 2000 });
  setTimeout(() => {
    const pages = getCurrentPages();
    if (pages.length > 1) wx.navigateBack({ delta: 1 });
    else wx.switchTab({ url: '/pages/profile/profile' });
  }, 900);
  return true;
}

/* ---------------- 短信验证码登录 ---------------- */
function isValidPhone(p) { return /^1[3-9]\d{9}$/.test(String(p || '').trim()); }

function maskPhone(p) {
  if (!p || p.length !== 11) return p || '';
  return p.slice(0, 3) + '****' + p.slice(7);
}

async function sendCode(phone) {
  if (!isValidPhone(phone)) return { ok: false, reason: '请输入正确的 11 位手机号' };
  try {
    return await repos.account.sendCode(phone);
  } catch (e) {
    feedback.error(e, '验证码发送失败');
    return { ok: false, reason: '验证码发送失败' };
  }
}

async function loginByPhone(phone, code, profile) {
  if (!isValidPhone(phone)) return { ok: false, reason: '请输入正确的 11 位手机号' };
  try {
    const res = await repos.account.loginByPhone(phone, code, profile);
    if (!res || !res.ok) return res || { ok: false, reason: '登录失败' };
    await applyLogin(res);
    return res;
  } catch (e) {
    const reason = (e && e.message) || '登录失败';
    return { ok: false, reason };
  }
}

async function bindPhone(code, phone) {
  try {
    const res = await repos.account.bindPhone(code, phone);
    if (res && res.ok) await applyLogin(res);
    return res;
  } catch (e) {
    return { ok: false, reason: (e && e.message) || '绑定失败' };
  }
}

function wxLoginCode() {
  return new Promise((resolve) => {
    try {
      wx.login({
        success: (r) => resolve((r && r.code) || ''),
        fail: () => resolve('')
      });
    } catch (e) { resolve(''); }
  });
}

async function loginByWechat(profile) {
  try {
    const code = await wxLoginCode();
    // 空 code 一定被后端拒绝，发出去只会多一条无效登录日志并给用户含糊的失败提示；
    // 这里直接返回明确原因，且不使用旧 code / 固定 code / Mock code 兜底。
    if (typeof code !== 'string' || !code.trim()) {
      return { ok: false, reason: '微信登录凭证获取失败，请重试' };
    }
    const res = await repos.account.loginByWechat(code.trim(), profile);
    if (!res || !res.ok) return res || { ok: false, reason: '微信登录失败' };
    await applyLogin(res);
    return res;
  } catch (e) {
    return { ok: false, reason: (e && e.message) || '微信登录失败' };
  }
}

/* ---------------- 入驻与匠人身份 ---------------- */
/**
 * 入驻申请状态（W6-1）。
 *
 * 两种数据源的返回形状不同，页面只读统一后的对象：
 *   · 本地：{ submitted, approved, applyNo, shopName }
 *   · 远端：GET /shops/applications/mine 返回 **数组**（ShopApplicationVO），
 *     优先取 pending（那才是可撤回的那条），否则取最新一条。
 * 统一后额外带 status / canWithdraw，供「撤回申请」按钮判定可见性。
 */
async function applyStatus() {
  try {
    const raw = await repos.account.applyStatus();
    if (Array.isArray(raw)) {
      const latest = raw.find((a) => a && a.status === 'pending') || raw[0] || null;
      if (!latest) return { submitted: false, approved: false, status: '', canWithdraw: false };
      const status = latest.status || '';
      return {
        submitted: status !== 'withdrawn',
        approved: status === 'approved',
        applyNo: latest.applyNo || '',
        shopName: latest.shopName || '',
        status,
        canWithdraw: status === 'pending'
      };
    }
    const base = raw || { submitted: false, approved: false };
    return Object.assign({ status: '', canWithdraw: false }, base);
  } catch (e) {
    return { submitted: false, approved: false, status: '', canWithdraw: false };
  }
}

/** W6-1 用户侧接线：撤回入驻申请。失败返回可读原因，不抛到页面外。 */
async function withdrawShopApply(applyNo) {
  const no = String(applyNo || '').trim();
  if (!no) return { ok: false, reason: '申请编号为空，请刷新后重试' };
  try {
    const res = await repos.account.withdrawShopApply(no);
    if (res && res.unavailable) {
      return { ok: false, unavailable: true, reason: res.reason || '当前数据源不支持撤回' };
    }
    return { ok: true, applyNo: no, status: (res && res.status) || 'withdrawn' };
  } catch (e) {
    return {
      ok: false,
      code: e && e.code,
      reason: (e && e.message) || '撤回失败，请稍后重试'
    };
  }
}

async function grantArtisan(shop) {
  try { return await repos.account.grantArtisan(shop); } catch (e) {
    return { ok: false, reason: '开通失败' };
  }
}

async function revokeArtisan() {
  try { return await repos.account.revokeArtisan(); } catch (e) {
    return { ok: false, reason: '操作失败' };
  }
}

async function submitShopApply(payload) {
  try { return await repos.account.submitShopApply(payload); } catch (e) {
    feedback.error(e, '提交失败');
    return null;
  }
}

/* ---------------- 资料 ---------------- */
async function profile() {
  try { return await repos.account.getProfile(); } catch (e) {
    return { nickname: '青瓷客', gender: '保密', region: [], birthday: '', bio: '', avatarUrl: '' };
  }
}

async function saveProfile(patch) {
  try {
    const merged = await repos.account.saveProfile(patch);
    // 昵称 / 头像首字同步到 App 用户态（"我的"页头部即时刷新）
    if (merged && merged.nickname) {
      const u = user() || {};
      setUser(Object.assign({}, u, {
        nickname: merged.nickname,
        avatarText: (merged.nickname || '瓷')[0]
      }));
    }
    return merged;
  } catch (e) {
    feedback.error(e, '资料保存失败');
    return null;
  }
}

/* ---------------- 「我的」页聚合 ---------------- */
async function overview() {
  const acc = await current();
  const isLoginFlag = !!acc;
  const u = user() || {};

  const [favCount, shopFavCount, historyCount, addressCount, msgUnread, couponGroup, orderBadges] = await Promise.all([
    require('./favorite.service').count(),
    require('./favorite.service').shopCount(),
    require('./history.service').count(),
    require('./address.service').count(),
    require('./message.service').unreadTotal(),
    require('./coupon.service').mine('group'),
    require('./order.service').counts()
  ]);

  // P1 / U-10：店铺来自真实接口（GET /merchant/shops）+ 用户选择，不再按匠人姓名反查。
  // 展示字段（粉丝/年限/好评）取自公开店铺详情；测试店没有公开数据时保持 0/—，不编造数字。
  let myShop = null;
  let workCount = 0;
  let myShopCount = 0;
  if (acc && acc.isArtisan) {
    try {
      const resolved = await require('./merchant.service').resolveCurrent();
      myShopCount = (resolved.shops || []).length;
      const cur = resolved.shop;
      if (cur) {
        let full = null;
        try { full = await require('./shop.service').detail(cur.sid); } catch (e) { full = null; }
        myShop = {
          sid: cur.sid,
          id: cur.id,
          shopName: cur.shopName || (full && full.shopName) || '我的店铺',
          city: cur.city || (full && full.city) || '',
          memberRole: cur.memberRole || '',
          avatarText: ((cur.shopName || '店')[0]),
          avatarUrl: (full && full.avatarUrl) || '',
          cert: cur.memberRole === 'owner' ? '店主' : '员工',
          hue: (full && full.hue && full.hue[0]) ? full.hue : ['#B06550', '#7A4A3A'],
          fans: (full && full.fans) || 0,
          years: (full && full.years) || 0,
          rate: (full && full.rate == null) ? null : (full && full.rate),
          rateText: (full && full.rate != null) ? full.rate + '%' : '—'
        };
        try {
          const works = await repos.shop.works(cur.sid);
          workCount = (works || []).length;
        } catch (e) { workCount = 0; }
      }
    } catch (e) {
      myShop = null;
    }
  }

  const roles = availableRoles(acc);
  return {
    isLogin: isLoginFlag,
    account: acc,
    user: u,
    roles,
    isArtisan: roles.indexOf('artisan') >= 0,
    isAdmin: roles.indexOf('admin') >= 0,
    admin_verified: await isAdminVerified(),
    myShop,
    myShopCount,
    workCount,
    favCount,
    shopFavCount,
    historyCount,
    addressCount,
    msgUnread,
    couponCount: (couponGroup.unused || []).length,
    orderBadges
  };
}

module.exports = {
  GUEST,
  ensureSeed, session, current, isLogin, user, setUser, applyLogin, logout,
  isAdminAccount, availableRoles, canUseRole,
  adminStepUpState, isAdminVerified, sendAdminCode, verifyAdminCode,
  exitAdminStepUp, handleStepUpRequired,
  isValidPhone, maskPhone, sendCode, loginByPhone, loginByWechat, bindPhone,
  applyStatus, grantArtisan, revokeArtisan, submitShopApply, withdrawShopApply,
  profile, saveProfile, overview
};
