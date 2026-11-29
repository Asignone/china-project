const storage = require('../core/storage');
// utils/auth.js — 注册 / 登录（本地持久化，原型演示）
// 支持两种注册登录方式：
//   ① 微信注册/登录：wx.login 拿 code → 换取本地 openid → 建号/登录（无需填表）
//   ② 手机号注册/登录：手机号 + 验证码（原型用本地生成的 6 位码，devCode 直接回显便于演示）
//
// 存储（T0-8 起全部经由 core/storage 作用域层，physical key 见 core/storage.js KEY_SCOPE）：
//   session   → zhichi:dev:session   当前会话 { uid, loginAt, from }
//   accounts  → zhichi:dev:accounts  本地模式的账号表（相当于服务端，不是某个人的缓存）
//   sms       → zhichi:dev:sms       验证码
// 说明：管理员二次验证状态**不再**写 session，只认服务端 GET /auth/admin-verify（T0-6/T0-8）。

const ACC_KEY = 'zhichi_accounts';
const SESSION_KEY = 'zhichi_session';
const SMS_KEY = 'zhichi_sms';
// 与 core/http.js 同一份会话材料（登出时必须一起清，否则旧 token 会被下一个账号沿用）
const TOKEN_KEY = 'zhichi_token';
const USER_NO_KEY = 'zhichi_user_no';

const CODE_TTL = 5 * 60 * 1000;      // 验证码有效期 5 分钟
const RESEND_GAP = 60 * 1000;        // 重发间隔 60 秒
const PHONE_RE = /^1[3-9]\d{9}$/;

/* ============================================================
 * 内部工具
 * ============================================================ */
function loadAccounts() { return storage.get(ACC_KEY) || []; }
function saveAccounts(a) { storage.set(ACC_KEY, a); return a; }
function loadSms() { return storage.get(SMS_KEY) || []; }
function saveSms(a) { storage.set(SMS_KEY, a); return a; }

function uid() {
  return 'U' + Date.now() + Math.floor(Math.random() * 1000).toString().padStart(3, '0');
}
// 原型演示用验证码（不接短信网关，固定算法便于复现）
function genCode() {
  return String(Math.floor(100000 + Math.random() * 900000));
}
function maskPhone(p) {
  if (!p || p.length !== 11) return p || '';
  return p.slice(0, 3) + '****' + p.slice(7);
}
function isValidPhone(p) { return PHONE_RE.test(String(p || '').trim()); }

function findAccount(pred) {
  return loadAccounts().find(pred) || null;
}

/* ============================================================
 * 会话
 * ============================================================ */
function getSession() {
  return storage.get(SESSION_KEY) || null;
}

// 把账号写进 app 的登录态（"我的"页据此渲染），并清掉"未登录"标记
function writeUser(acc, from) {
  const user = {
    uid: acc.uid,
    isLogin: true,
    loginFrom: from || 'phone',
    phone: acc.phone || '',
    phoneMask: maskPhone(acc.phone),
    openid: acc.openid || '',
    nickname: acc.nickname,
    avatarText: acc.avatarText || (acc.nickname || '瓷')[0],
    avatarUrl: acc.avatarUrl || '',
    level: acc.level || 'cert',
    levelText: acc.levelText || '认证匠人',
    role: acc.role || 'customer',
    isArtisan: !!acc.isArtisan,
    isAdmin: isAdminAccount(acc),
    artisanName: acc.artisanName || '',
    city: acc.city || '江西 · 景德镇',
    createdAt: acc.createdAt
  };
  try {
    const app = getApp();
    app.setUser(user);
  } catch (e) { /* App 未就绪时忽略 */ }
  storage.set(SESSION_KEY, {
    uid: acc.uid,
    loginAt: new Date().toISOString(),
    from: user.loginFrom
  });
  return user;
}

// 当前登录用户（未登录返回 null）
function current() {
  const s = getSession();
  if (!s || !s.uid) return null;
  return findAccount((a) => a.uid === s.uid);
}

function isLogin() { return !!current(); }

/**
 * 退出登录（T0-8）：清**全部私有缓存** + 会话材料，公共内容与本机配置保留。
 *
 * 为什么清"全部"而不是只清当前 uid：
 *   · 登出语义是"在这台设备上结束会话"，下一位登录者不应看到上一位的任何私有数据；
 *   · 私有缓存是**缓存**，不是事实来源，清掉后重新登录会从服务端/本地库重建；
 *   · G8 判据要求登出后 `wx.getStorageInfoSync()` 里私有 key 为 0，只清当前 uid 在
 *     多账号切换过的设备上不成立。
 * 不清什么：`zhichi:pub:*`（公告/广告/类目…）、`zhichi:dev:*`（数据源/接口地址/验证码）。
 */
function logout() {
  storage.clearAllPrivate();
  storage.remove(TOKEN_KEY);
  storage.remove(USER_NO_KEY);
  storage.remove(SESSION_KEY);
  try {
    const app = getApp();
    app.logout && app.logout();
    // 保留游客身份，避免"我的"页空白
    app.setUser && app.setUser(GUEST);
  } catch (e) { /* 忽略 */ }
  return true;
}

// 游客数据合并（V4 §15.3）：只合并 cart / favs，只在登录成功后调用一次。
// 放在这里而不是 app.setUser，是因为 setUser 会被多处调用，重复合并会翻倍。
function mergeGuestInto(uid) {
  try { return storage.mergeGuestInto(uid); } catch (e) { return { merged: false, cart: 0, favs: 0 }; }
}

// 游客默认身份（未开店，只能以顾客视图浏览）
const GUEST = {
  nickname: '景德镇匠人 · 阿瓷',
  avatarText: '瓷',
  level: 'cert',
  levelText: '认证匠人',
  isArtisan: false,
  artisanName: '',
  role: 'customer',
  isLogin: false
};

/* ============================================================
 * 角色权限（顾客 / 匠人 / 管理员 三视图隔离）
 *   顾客：注册后的默认身份，未入驻前**只能**进顾客视图
 *   匠人：需提交入驻申请并审核通过（isArtisan）后才能切换
 *   管理员：**只**由服务端下发的角色决定（user.roles 含 admin）
 *
 * T0-8 起删除本地口令与白名单：
 *   · 管理员身份不再由手机号/uid 白名单推断，只认服务端 user.roles；
 *   · 二次验证不再有本地口令与本地标记，状态只认 GET /auth/admin-verify（见 account.service）。
 *   前端任何地方都不得再出现可绕过服务端的"管理员已验证"布尔值。
 * ============================================================ */

// 是否为管理员账号：只认角色（服务端 /auth/session、/auth/login 下发的 roles）
function isAdminAccount(acc) {
  if (!acc) return false;
  if (Array.isArray(acc.roles) && acc.roles.indexOf('admin') >= 0) return true;
  // 兼容旧字段：role 由服务端按 roles 归并得出（role==='admin' 当且仅当 roles 含 admin）
  return acc.role === 'admin';
}

// 该账号可用的角色视图列表
function availableRoles(acc) {
  const roles = ['customer'];
  if (acc && acc.isArtisan) roles.push('artisan');
  if (isAdminAccount(acc)) roles.push('admin');
  return roles;
}

// 是否可切换到某角色
function canUseRole(role, acc) {
  return availableRoles(acc || current()).indexOf(role) >= 0;
}

/* ============================================================
 * 入驻申请 → 匠人身份开通
 * ============================================================ */
const APPLY_KEY = 'zhichi_shop_apply';

// 入驻审核是否已通过（原型：提交申请后由平台审核，此处读审核状态）
function applyStatus() {
  const a = storage.get(APPLY_KEY);
  if (!a || !a.submitted) return { submitted: false, approved: false };
  // 原型：演示账号默认审核通过；真实项目由后台写 approved
  const approved = a.approved !== false;
  return { submitted: true, approved, applyNo: a.applyNo, shopName: a.shopName };
}

// 入驻通过后把匠人身份写入当前账号（并同步 app 登录态）
function grantArtisan(shop) {
  const acc = current();
  if (!acc) return { ok: false, reason: '请先登录' };
  const all = loadAccounts();
  const i = all.findIndex((a) => a.uid === acc.uid);
  if (i < 0) return { ok: false, reason: '账号不存在' };
  all[i].isArtisan = true;
  all[i].role = 'artisan';
  all[i].artisanName = (shop && (shop.artisanName || shop.shopName)) || all[i].nickname;
  saveAccounts(all);
  writeUser(all[i], getSession() ? getSession().from : 'phone');
  return { ok: true, account: all[i] };
}

// 撤销匠人身份（退出商家 / 注销店铺）
function revokeArtisan() {
  const acc = current();
  if (!acc) return { ok: false, reason: '请先登录' };
  const all = loadAccounts();
  const i = all.findIndex((a) => a.uid === acc.uid);
  if (i < 0) return { ok: false, reason: '账号不存在' };
  all[i].isArtisan = false;
  all[i].role = 'customer';
  saveAccounts(all);
  writeUser(all[i], getSession() ? getSession().from : 'phone');
  return { ok: true };
}

/* ============================================================
 * 手机号 + 验证码
 * ============================================================ */
// 发送验证码（原型：本地生成，devCode 回显给页面做提示）
function sendCode(phone) {
  const p = String(phone || '').trim();
  if (!isValidPhone(p)) return { ok: false, reason: '请输入正确的 11 位手机号' };

  const list = loadSms();
  const prev = list.find((s) => s.phone === p);
  const now = Date.now();
  if (prev && now - prev.sentAt < RESEND_GAP) {
    const wait = Math.ceil((RESEND_GAP - (now - prev.sentAt)) / 1000);
    return { ok: false, reason: `${wait} 秒后可重新发送`, wait };
  }

  const code = genCode();
  const next = list.filter((s) => s.phone !== p);
  next.push({ phone: p, code, sentAt: now, expireAt: now + CODE_TTL });
  saveSms(next);
  // 演示环境：把验证码回显，方便直接体验
  return { ok: true, devCode: code, ttl: CODE_TTL };
}

function verifyCode(phone, code) {
  const p = String(phone || '').trim();
  const c = String(code || '').trim();
  if (!isValidPhone(p)) return { ok: false, reason: '请输入正确的 11 位手机号' };
  if (!/^\d{6}$/.test(c)) return { ok: false, reason: '请输入 6 位验证码' };
  const rec = loadSms().find((s) => s.phone === p);
  if (!rec) return { ok: false, reason: '请先获取验证码' };
  if (Date.now() > rec.expireAt) return { ok: false, reason: '验证码已过期，请重新获取' };
  if (rec.code !== c) return { ok: false, reason: '验证码不正确' };
  return { ok: true };
}

// 手机号注册 / 登录（已注册则直接登录）
function loginByPhone(phone, code, profile) {
  const v = verifyCode(phone, code);
  if (!v.ok) return v;

  const p = String(phone).trim();
  let acc = findAccount((a) => a.phone === p);
  let isNew = false;
  if (!acc) {
    isNew = true;
    acc = {
      uid: uid(),
      phone: p,
      openid: '',
      nickname: (profile && profile.nickname) || '瓷友' + p.slice(7),
      avatarText: ((profile && profile.nickname) || '瓷')[0],
      avatarUrl: (profile && profile.avatarUrl) || '',
      level: 'cert',
      levelText: '认证会员',
      role: 'customer',
      isArtisan: false,
      city: '江西 · 景德镇',
      createdAt: new Date().toISOString(),
      lastLoginAt: '',
      registerFrom: 'phone'
    };
    const list = loadAccounts();
    list.unshift(acc);
    saveAccounts(list);
  } else {
    // 已注册：更新资料 + 登录时间
    const list = loadAccounts();
    const i = list.findIndex((a) => a.uid === acc.uid);
    list[i].lastLoginAt = new Date().toISOString();
    if (profile && profile.nickname) {
      list[i].nickname = profile.nickname;
      list[i].avatarText = profile.nickname[0];
    }
    saveAccounts(list);
    acc = list[i];
  }
  // 用过的验证码立即作废
  saveSms(loadSms().filter((s) => s.phone !== p));
  const user = writeUser(acc, 'phone');
  mergeGuestInto(acc.uid);
  return { ok: true, isNew, user, account: acc };
}

/* ============================================================
 * 微信注册 / 登录
 * ============================================================ */
// 取本地模拟 openid（真实项目由 wx.login + 后端 code2session 返回）
function fetchOpenid() {
  return new Promise((resolve) => {
    try {
      wx.login({
        success: (res) => {
          const code = (res && res.code) || String(Date.now());
          // 原型：由 code 派生稳定的本地 openid，便于同一账号重复登录
          let h = 0;
          for (let i = 0; i < code.length; i++) h = (h * 31 + code.charCodeAt(i)) % 2147483647;
          resolve('o_local_' + Math.abs(h).toString(36) + '_' + code.slice(0, 6));
        },
        fail: () => resolve('o_local_' + Date.now().toString(36))
      });
    } catch (e) {
      resolve('o_local_' + Date.now().toString(36));
    }
  });
}

// 微信注册 / 登录（同一 openid 已有账号则登录，否则建号）
function loginByWechat(profile) {
  return fetchOpenid().then((openid) => {
    let acc = findAccount((a) => a.openid === openid);
    let isNew = false;
    const nick = (profile && profile.nickname) || '微信用户';
    const avatar = (profile && profile.avatarUrl) || '';
    if (!acc) {
      isNew = true;
      acc = {
        uid: uid(),
        phone: '',
        openid,
        nickname: nick === '微信用户' ? '瓷友' + openid.slice(-4) : nick,
        avatarText: (nick || '瓷')[0],
        avatarUrl: avatar,
        level: 'cert',
        levelText: '微信授权用户',
        role: 'customer',
        isArtisan: false,
        city: '江西 · 景德镇',
        createdAt: new Date().toISOString(),
        lastLoginAt: '',
        registerFrom: 'wechat'
      };
      const list = loadAccounts();
      list.unshift(acc);
      saveAccounts(list);
    } else {
      const list = loadAccounts();
      const i = list.findIndex((a) => a.uid === acc.uid);
      list[i].lastLoginAt = new Date().toISOString();
      if (avatar) list[i].avatarUrl = avatar;
      if (profile && profile.nickname) {
        list[i].nickname = profile.nickname;
        list[i].avatarText = profile.nickname[0];
      }
      saveAccounts(list);
      acc = list[i];
    }
    const user = writeUser(acc, 'wechat');
    mergeGuestInto(acc.uid);
    return { ok: true, isNew, user, account: acc };
  });
}

// 微信注册后补充手机号（绑手机）
function bindPhone(code, phone) {
  const acc = current();
  if (!acc) return { ok: false, reason: '请先登录' };
  const v = verifyCode(phone, code);
  if (!v.ok) return v;
  const list = loadAccounts();
  const i = list.findIndex((a) => a.uid === acc.uid);
  if (list.some((a) => a.phone === phone && a.uid !== acc.uid)) {
    return { ok: false, reason: '该手机号已绑定其他账号' };
  }
  list[i].phone = String(phone).trim();
  saveAccounts(list);
  saveSms(loadSms().filter((s) => s.phone !== String(phone).trim()));
  const user = writeUser(list[i], 'phone');
  return { ok: true, user, account: list[i] };
}

/* ============================================================
 * 账号查询（后台）
 * ============================================================ */
function listAccounts() {
  return loadAccounts().slice().sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)));
}
function accountCount() { return loadAccounts().length; }

/* ============================================================
 * 种子数据：预置 3 个账号，便于演示三种角色
 *   手机号 13800000001        → 普通顾客（未开店，只能进顾客视图）
 *   微信   openid o_seed_wechat → 顾客
 *   手机号 13900000000        → 平台管理员（登录需验证口令）
 *   验证码走 sendCode 动态生成，不预置
 * ============================================================ */
const SEED_ACCOUNTS = [
  {
    uid: 'U-SEED-PHONE',
    phone: '13800000001',
    openid: '',
    nickname: '青瓷客',
    avatarText: '青',
    avatarUrl: '',
    level: 'cert',
    levelText: '认证会员',
    role: 'customer',
    isArtisan: false,
    city: '江西 · 景德镇',
    createdAt: '2026-08-12T09:00:00.000Z',
    lastLoginAt: '2026-09-09T10:00:00.000Z',
    registerFrom: 'phone'
  },
  {
    uid: 'U-SEED-WX',
    phone: '',
    openid: 'o_seed_wechat',
    nickname: '窑火不熄',
    avatarText: '窑',
    avatarUrl: '',
    level: 'cert',
    levelText: '微信授权用户',
    role: 'customer',
    isArtisan: false,
    city: '浙江 · 杭州',
    createdAt: '2026-08-20T14:30:00.000Z',
    lastLoginAt: '2026-09-10T20:10:00.000Z',
    registerFrom: 'wechat'
  },
  {
    uid: 'A_ADMIN_0001',
    phone: '13900000000',
    openid: '',
    nickname: '执瓷平台运营',
    avatarText: '执',
    avatarUrl: '',
    level: 'master',
    levelText: '平台管理员',
    role: 'admin',
    isAdmin: true,
    isArtisan: false,
    city: '江西 · 景德镇',
    createdAt: '2026-07-01T09:00:00.000Z',
    lastLoginAt: '2026-09-11T09:00:00.000Z',
    registerFrom: 'phone'
  }
];

function ensureSeed() {
  if (!loadAccounts().length) saveAccounts(SEED_ACCOUNTS);
}

module.exports = {
  // 常量
  CODE_TTL, RESEND_GAP, GUEST,
  // 工具
  isValidPhone, maskPhone,
  // 手机号
  sendCode, verifyCode, loginByPhone, bindPhone,
  // 微信
  loginByWechat, fetchOpenid,
  // 会话
  current, isLogin, logout, getSession,
  // 角色权限（不含任何本地管理员验证）
  isAdminAccount, availableRoles, canUseRole,
  applyStatus, grantArtisan, revokeArtisan,
  // 后台
  listAccounts, accountCount,
  // 游客数据合并（登录后调用一次）
  mergeGuestInto,
  // 种子
  ensureSeed
};
