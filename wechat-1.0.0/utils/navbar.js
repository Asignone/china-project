// utils/navbar.js — 顶部标题栏安全区计算
// 需求：各 Tab 页的板块名称（首页 / 市集 / 购物车 / 我的）需与微信右上角胶囊按钮
//       （转发 / 关闭）处于同一栏，并整行居中显示。
//
// 微信胶囊按钮为系统原生控件，位置固定不可移动。因此做法是：
//   1. 用 wx.getMenuButtonBoundingClientRect() 拿到胶囊的 top / height；
//   2. 把页面标题行的 margin-top 设为"胶囊 top"，行高设为"胶囊 height"，
//      使标题文字与胶囊垂直居中对齐；
//   3. 右侧按"胶囊宽度 + 左右间距"预留 padding-right。
//      （等价于左右各预留胶囊宽度 → 文字视觉落在整屏中心，且绝不被胶囊压住）
//
// 兼容：若接口不可用（低版本基础库 / 开发者工具冷启动），
//       回落到 statusBarHeight + 44px 导航栏的标准布局。

const FALLBACK_NAV_H = 44;   // 标准导航栏高度（px）
const FALLBACK_GAP = 8;      // 胶囊与屏幕右边缘的间隙兜底值（px）
const FALLBACK_W = 87;       // 胶囊宽度兜底值（px）

/**
 * 计算顶部标题栏的安全区样式，返回可直接绑到 style 的字符串。
 * @returns {string} 形如 "--nav-top:44px;--nav-h:32px;--nav-right:175px;"
 */
function titleBarStyle() {
  let capsule = null;
  try {
    capsule = wx.getMenuButtonBoundingClientRect && wx.getMenuButtonBoundingClientRect();
  } catch (e) {
    capsule = null;
  }

  // 主路径：胶囊信息可用
  if (capsule && capsule.height > 0 && capsule.top > 0) {
    const right = Math.round(capsule.width + (capsule.right >= capsule.width
      ? (getScreenWidth() - capsule.right)
      : FALLBACK_GAP) * 2);
    return `--nav-top:${Math.round(capsule.top)}px;`
      + `--nav-h:${Math.round(capsule.height)}px;`
      + `--nav-right:${right}px;`;
  }

  // 兜底路径：按状态栏 + 标准导航栏推算
  let statusBarHeight = 20;
  try {
    const info = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync();
    statusBarHeight = info.statusBarHeight || 20;
  } catch (e) { /* 保守兜底 */ }

  const top = statusBarHeight + (FALLBACK_NAV_H + FALLBACK_GAP * 2 - 32) / 2;
  const right = Math.round(FALLBACK_W + FALLBACK_GAP * 2);
  return `--nav-top:${Math.round(top)}px;--nav-h:32px;--nav-right:${right}px;`;
}

function getScreenWidth() {
  try {
    const info = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync();
    return info.screenWidth || info.windowWidth || 375;
  } catch (e) {
    return 375;
  }
}

/**
 * 供 Page 直接调用：把安全区样式写入 data.navStyle。
 * 用法：在 onLoad / onShow 中调用 navbar.sync(this);
 * @param {object} page Page 实例（this）
 */
function sync(page) {
  const navStyle = titleBarStyle();
  if (page.data.navStyle !== navStyle) page.setData({ navStyle });
}

module.exports = { titleBarStyle, sync };
