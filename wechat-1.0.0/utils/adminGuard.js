// utils/adminGuard.js — 管理员页面统一守卫（T0-8）
//
// 三层判定，任何一层不过都不进业务：
//   ① 已登录且账号角色含 admin（角色来自服务端下发的 roles）
//   ② 数据源是 remote（本地模拟没有服务端裁定，直接拒绝，避免"本地已验证"的假阳性）
//   ③ 服务端 step-up 有效（GET /auth/admin-verify → verified=true）
//
// 40302 的统一处置（提示过期 + 退回上一页、不跳登录）在 core/http.js 里，
// 因为后台页的每个接口调用都可能收到它，逐页 catch 必然会漏。

const account = require('../services/account.service');

function goBack() {
  const pages = getCurrentPages();
  if (pages.length > 1) wx.navigateBack({ delta: 1 });
  else wx.switchTab({ url: '/pages/profile/profile' });
}

function deny(title, content) {
  wx.showModal({
    title,
    content,
    showCancel: false,
    confirmColor: '#B06550',
    success: () => goBack()
  });
}

/**
 * @param {object} [opts] { title, content } 自定义无权限文案
 * @returns {Promise<boolean>} true = 允许进入
 */
async function guardAdmin(opts) {
  const o = opts || {};
  const acc = await account.current();
  if (!acc || !account.canUseRole('admin', acc)) {
    deny(o.title || '无访问权限', o.content || '该页面仅平台管理员可访问。');
    return false;
  }

  const st = await account.adminStepUpState();
  if (st.unavailable) {
    deny('当前为本地数据源', '本地模拟数据不提供管理员验证，请切换到远端数据源后重试。');
    return false;
  }
  if (!st.verified) {
    deny(
      '需要管理员验证',
      st.error
        ? `无法获取验证状态：${st.error}`
        : '请先在「我的」页切换到管理员视图，完成短信验证码校验后再进入。'
    );
    return false;
  }
  return true;
}

module.exports = { guardAdmin };
