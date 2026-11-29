// core/feedback.js — 统一的轻提示与错误提示
// 服务层捕获异常后调用，避免每个页面重复写 wx.showToast

function toast(title, icon) {
  if (!title) return;
  wx.showToast({ title: String(title).slice(0, 40), icon: icon || 'none' });
}

function error(err, fallback) {
  const msg = (err && (err.message || err.errMsg)) || fallback || '网络异常，请稍后重试';
  console.warn('[request]', msg, err);
  toast(msg);
}

module.exports = { toast, error };
