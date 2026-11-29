// services/shop.service.js — 店铺页数据组装
// 页面只拿一份 view model：店铺 + 作品 + 留言 + 是否已收藏。

const repos = require('../repositories/index.js');
const favorite = require('./favorite.service');
const feedback = require('../core/feedback');
const fmt = require('../core/format');
const storage = require('../core/storage');

/**
 * 店铺留言板：后端返回 {senderUserNo, senderNickname, content, createdAt, senderRole}，
 * 页面需要 {user, text, at, mine}。这里做唯一一次映射。
 * mine 由 senderUserNo 与本地登录 user_no 比对得出（不用数字 id，避免小程序精度问题）。
 */
function mapBoard(list) {
  const me = storage.get('zhichi_user_no') || '';
  return (list || []).map((m) => ({
    id: String(m.id),
    user: m.senderNickname || (m.senderRole === 'seller' ? '掌柜' : '顾客'),
    text: m.content || '',
    at: m.createdAt ? fmt.dateTime(m.createdAt) : '',
    mine: !!(me && m.senderUserNo === me)
  }));
}

async function byArtisan(name) {
  if (!name) return null;
  try { return await repos.shop.byArtisan(name); } catch (e) { return null; }
}

/* ---------------- 店铺详情：错误语义（第一批修复） ----------------
 * 修复前：整个 detail() 包在一个 try/catch 里，任何异常都 return null，
 * 页面只能播报「店铺不存在」——把「没登录(401)」「没权限(403)」
 * 「请求超时」「网络不可达」全部伪装成「这家店不存在」。
 *
 * 现在的口径（三档，互不混淆）：
 *   ① 核心：GET /shops/{sid} 失败
 *      · 仅 HTTP 404 / 业务码 40401（店家确实不存在）→ 返回 null，页面提示「店铺不存在」；
 *      · 其余（401/403/超时/网络）→ 原样上抛，页面按真实原因提示。
 *   ② 附属：作品 / 留言 / 收藏态
 *      · 单项失败只降级该块（空列表 / 未收藏），不推翻整个店铺详情；
 *      · 降级写 console.warn，不弹 toast 掩盖核心信息的可用性。
 *   ③ 参数：缺少 sid（含 URL 里拼进了 "undefined"）
 *      · 属调用方错误，抛明确原因；不再「猜第一家店」当兜底。
 * ------------------------------------------------------------------ */

const NOT_FOUND_CODE = 40401;

/** 是否「店铺资源确实不存在」——唯一允许把失败转成 null 的情形 */
function isShopNotFound(e) {
  if (!e) return false;
  if (Number(e.statusCode) === 404) return true;
  return Number(e.code) === NOT_FOUND_CODE;
}

/** sid 清洗：空值 / 字符串 "undefined" / "null" 一律视为未提供 */
function normalizeSid(raw) {
  const key = raw == null ? '' : String(raw).trim();
  if (!key || key === 'undefined' || key === 'null') return '';
  return key;
}

/**
 * 附属数据：失败只降级、不抛出。
 * @param {string} label 日志用的数据块名
 * @param {Promise} task 已发起的请求
 * @param {*} fallback 降级值
 */
async function optional(label, task, fallback) {
  try {
    const value = await task;
    return value == null ? fallback : value;
  } catch (e) {
    console.warn('[shop.detail] 附属数据加载失败，已降级：' + label,
      (e && (e.statusCode || e.code)) || '', (e && e.message) || '');
    return fallback;
  }
}

async function detail(rawSid) {
  const sid = normalizeSid(rawSid);
  if (!sid) {
    const err = new Error('缺少店铺编号，请返回重新进入');
    err.code = 'SHOP_SID_MISSING';
    throw err;
  }

  let shop;
  try {
    shop = await repos.shop.get(sid);
  } catch (e) {
    if (isShopNotFound(e)) return null;          // 仅此一种情形算「店铺不存在」
    console.warn('[shop.detail] 店铺核心信息加载失败',
      (e && e.statusCode) || '', (e && e.message) || '');
    throw e;                                      // 401/403/超时/网络：保留原始语义
  }
  if (!shop) return null;

  // 附属请求统一用已解析出的 sid（修复前误用入参：sid 为空时会打 /shops/undefined/*）
  const [works, board, isFav] = await Promise.all([
    optional('works', repos.shop.works(sid), []),
    optional('messages', repos.shop.messages(sid), []),
    optional('favorite', favorite.hasShop(sid), false)
  ]);

  return {
    shop,
    works,
    messages: mapBoard(board),
    msgTotal: (board || []).length,
    fansText: fmt.count(shop.fans),
    isFavShop: isFav
  };
}

// 店铺作品搜索（标题 / 工艺细分 / 标签 / 器形），在前端过滤已加载的作品
function search(works, keyword) {
  const k = (keyword || '').trim();
  if (!k) return works;
  return works.filter((w) => w.title.indexOf(k) > -1
    || (w.craftSub || '').indexOf(k) > -1
    || (w.tags || []).some((t) => t.indexOf(k) > -1)
    || (w.sub || []).some((t) => t.indexOf(k) > -1));
}

async function sendMessage(sid, text) {
  const message = { user: '我', text, at: '刚刚', mine: true };
  try {
    return await repos.shop.addMessage(sid, message);
  } catch (e) {
    feedback.error(e, '留言发送失败');
    return null;
  }
}

async function messages(sid) {
  try { return mapBoard(await repos.shop.messages(sid)); } catch (e) { return []; }
}

// 店铺作品列表（匠人后台 / 经营看板复用）
async function works(sid) {
  try { return await repos.shop.works(sid); } catch (e) { return []; }
}

module.exports = { detail, byArtisan, search, sendMessage, messages, works };
