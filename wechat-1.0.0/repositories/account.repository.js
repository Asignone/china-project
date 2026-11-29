const storage = require('../core/storage');
// repositories/account.repository.js — 账号 / 会话 / 资料
//
// 对应数据模型：
//   user_account + user_identity   → 账号与登录标识
//   user_profile / user_privacy_setting → 资料与隐私设置
//   user_role                      → 顾客 / 匠人 / 管理员
//
// 本地实现复用 utils/auth 与 utils/profile 的存储（zhichi_accounts / zhichi_session /
// zhichi_sms / zhichi_profile），后台页仍在读同一份数据。
// 远程实现返回 { token, user }：token 由 core/http 统一保存并附加到后续请求。

const mock = require('../core/mock');
const http = require('../core/http');
const auth = require('../utils/auth');
const profile = require('../utils/profile');

const local = {
  ensureSeed() {
    auth.ensureSeed();
    return mock.write(true);
  },

  session() {
    return mock.resolve(auth.getSession());
  },

  current() {
    return mock.resolve(auth.current());
  },

  /* ---------- 手机号验证码 ---------- */
  sendCode(phone) {
    return mock.write(auth.sendCode(phone));
  },

  loginByPhone(phone, code, extra) {
    return mock.write(auth.loginByPhone(phone, code, extra));
  },

  bindPhone(code, phone) {
    return mock.write(auth.bindPhone(code, phone));
  },

  /* ---------- 微信登录 ---------- */
  // 本地：由 utils/auth 自行用 wx.login 派生 openid；code 仅用于远程换 token
  loginByWechat(code, extra) {
    return auth.loginByWechat(extra).then((res) => res);
  },

  logout() {
    auth.logout();
    return mock.write(true);
  },

  /* ---------- 角色与权限 ---------- */
  // T0-8：管理员二次验证只能由服务端裁定。本地数据源是原型模拟，没有服务端，
  // 因此这里明确回 unavailable，绝不返回"本地已验证"的假阳性。
  isAdminVerified() {
    return mock.resolve(false);
  },
  sessionAdminVerified() {
    return mock.resolve(false);
  },
  sendAdminCode() {
    return mock.resolve({ ok: false, unavailable: true, reason: '本地数据源不支持管理员二次验证，请切换到远端后重试' });
  },
  verifyAdminCode(code) {
    return mock.resolve({ ok: false, unavailable: true, reason: '本地数据源不支持管理员二次验证，请切换到远端后重试' });
  },
  adminStepUpState() {
    return mock.resolve({ required: false, verified: false, expiresAt: '', unavailable: true, source: 'local' });
  },
  exitAdminStepUp() {
    return mock.resolve({ ok: false, unavailable: true });
  },
  grantArtisan(shop) {
    return mock.write(auth.grantArtisan(shop));
  },
  revokeArtisan() {
    return mock.write(auth.revokeArtisan());
  },
  applyStatus() {
    return mock.resolve(auth.applyStatus());
  },

  /**
   * W6-1 用户侧接线：撤回入驻申请。
   * 本地演示数据源没有服务端状态机，明确返回「不可用」，绝不假装撤回成功。
   */
  withdrawShopApply(applyNo) {
    return mock.resolve({
      ok: false,
      unavailable: true,
      applyNo: String(applyNo || ''),
      reason: '本地数据源不支持撤回，请切换到远端后重试'
    });
  },

  /* ---------- 后台账号列表 ---------- */
  listAccounts() {
    return mock.resolve(auth.listAccounts());
  },

  /* ---------- 资料 / 隐私 ---------- */
  getProfile() {
    return mock.resolve(profile.get());
  },
  saveProfile(patch) {
    return mock.write(profile.save(patch));
  },
  submitShopApply(payload) {
    const KEY = 'zhichi_shop_apply';
    const data = Object.assign({ submitted: true, submittedAt: new Date().toISOString() }, payload);
    storage.set(KEY, data);
    return mock.write(data);
  }
};

function toUser(res) {
  // 后端返回的 user 已是前端视图模型（可直接 setUser）
  return res && (res.user || res);
}

const remote = {
  ensureSeed() { return Promise.resolve(true); },

  session() {
    return http.get('/auth/session', null, { auth: false }).catch(() => null);
  },

  current() {
    return http.get('/auth/session').then((res) => (res && res.account) || null);
  },

  /**
   * 会话里的管理员验证标记（唯一字段：`admin_verified`，与 T0-6 冻结契约一致）。
   *
   * 只认 `admin_verified === true`；字段缺失、为 null、为字符串 'true' 或任何非布尔真值
   * 一律按未验证处理（fail-closed）。不再兼容 `adminVerified` 驼峰写法——
   * 后端 SessionVO 已用 @JsonProperty("admin_verified") 固定输出，兼容分支已删除。
   */
  sessionAdminVerified() {
    return http.get('/auth/session').then((res) => {
      if (!res) return false;
      return res.admin_verified === true;
    }).catch(() => false);
  },

  sendCode(phone) {
    return http.post('/auth/sms-code', { phone }, { auth: false });
  },

  loginByPhone(phone, code, extra) {
    return http.post('/auth/login/phone', Object.assign({ phone, code }, extra || {}), { auth: false })
      .then((res) => Object.assign({ ok: true }, res));
  },

  bindPhone(code, phone) {
    return http.post('/auth/bind-phone', { phone, code });
  },

  /**
   * POST /auth/login/wechat — 后端 DTO 只接受 code / nickname / avatar_url。
   * 页面按小程序习惯传 avatarUrl，这里在发请求前转换成 avatar_url 并删除驼峰字段，
   * 避免后端白名单报「不支持的字段：avatarUrl」。调用方若已显式传 avatar_url，以它为准。
   */
  loginByWechat(code, extra) {
    const payload = Object.assign({}, extra || {});
    if ('avatarUrl' in payload) {
      if (!payload.avatar_url) payload.avatar_url = payload.avatarUrl || '';
      delete payload.avatarUrl;
    }
    return http.post('/auth/login/wechat', Object.assign({ code }, payload), { auth: false })
      .then((res) => Object.assign({ ok: true }, res));
  },

  logout() {
    return http.post('/auth/logout').catch(() => true);
  },

  /**
   * 管理员二次验证（T0-6 契约）：
   *   GET    /auth/admin-verify              → { required, verified, expiresAt }
   *   POST   /auth/admin-verify/sms-code     → { ttl }
   *   POST   /auth/admin-verify {code}       → { verified, expiresAt }
   *   DELETE /auth/admin-verify              → true
   * 状态只来自服务端；前端不落任何"已验证"标记。
   */
  isAdminVerified() {
    return http.get('/auth/admin-verify')
      .then((res) => !!(res && res.verified))
      .catch(() => false);
  },
  sendAdminCode() {
    return http.post('/auth/admin-verify/sms-code', {})
      .then((res) => ({ ok: true, ttl: (res && res.ttl) || 300 }))
      .catch((e) => ({
        ok: false,
        code: e && e.code,
        retryAfter: e && e.payload && e.payload.data && e.payload.data.retryAfter,
        reason: (e && e.message) || '验证码发送失败'
      }));
  },
  verifyAdminCode(code) {
    return http.post('/auth/admin-verify', { code: String(code || '').trim() })
      .then((res) => ({
        ok: !!(res && res.verified),
        verified: !!(res && res.verified),
        expiresAt: (res && res.expiresAt) || '',
        reason: res && res.verified ? '' : '验证未通过'
      }))
      .catch((e) => ({
        ok: false,
        code: e && e.code,
        reason: (e && e.message) || '验证失败，请稍后重试'
      }));
  },
  adminStepUpState() {
    return http.get('/auth/admin-verify')
      .then((res) => ({
        required: !!(res && res.required),
        verified: !!(res && res.verified),
        expiresAt: (res && res.expiresAt) || '',
        source: 'remote'
      }))
      .catch((e) => ({
        required: true,
        verified: false,
        expiresAt: '',
        source: 'remote',
        error: (e && e.message) || '状态获取失败',
        code: e && e.code
      }));
  },
  exitAdminStepUp() {
    return http.del('/auth/admin-verify').then((res) => ({ ok: res === true }));
  },
  grantArtisan(shop) {
    return http.post('/auth/artisan/grant', { shop_id: shop && shop.sid });
  },
  revokeArtisan() {
    return http.post('/auth/artisan/revoke');
  },
  applyStatus() {
    return http.get('/shops/applications/mine');
  },

  listAccounts() {
    return http.get('/admin/accounts').then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },

  getProfile() {
    return http.get('/me/profile');
  },
  saveProfile(patch) {
    return http.patch('/me/profile', patch);
  },
  submitShopApply(payload) {
    return http.post('/shops/applications', payload);
  },

  /**
   * W6-1 用户侧接线：POST /shops/applications/{no}/withdraw
   * 只接受本人 + pending，由服务端判定；编号走 URL，encodeURIComponent 防止特殊字符破坏路径。
   */
  withdrawShopApply(applyNo) {
    const no = encodeURIComponent(String(applyNo || '').trim());
    return http.post('/shops/applications/' + no + '/withdraw', {});
  }
};

module.exports = { local, remote, toUser, GUEST: auth.GUEST };
