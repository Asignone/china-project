// services/message.service.js — 会话 / 消息中心（真实后端）
//
// 后端契约（v1）：
//   GET  /conversations            → [{id,type,title,shopId,shopName,orderId,orderNo,memberRole,unreadCount,lastText,updatedAt}]
//   GET  /conversations/{id}       → 同上 + messages:[{id,senderUserId,messageType,content,mediaKey,createdAt,mine}]
//   POST /conversations            → {id, ...}
//   POST /conversations/{id}/messages
//   POST /conversations/{id}/read
//
// 页面沿用原有展示结构（thread: {id,type,name,avatar,orderNo,unread,time,last}；
// 气泡: {from:'me'|'them'|'system', text, at}），因此这里做一层**只做展示映射**的适配：
// 不改后端字段名，也不让页面直接依赖后端字段差异。
const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');

/** 时间展示：今天只给时分，其余给 MM-DD HH:mm */
function timeText(iso) {
  if (!iso) return '';
  const d = new Date(String(iso).replace(' ', 'T'));
  if (isNaN(d.getTime())) return String(iso).slice(11, 16);
  const now = new Date();
  const sameDay = d.getFullYear() === now.getFullYear()
    && d.getMonth() === now.getMonth() && d.getDate() === now.getDate();
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  if (sameDay) return hh + ':' + mm;
  return (d.getMonth() + 1) + '-' + d.getDate() + ' ' + hh + ':' + mm;
}

/** 列表项：后端摘要 → 页面 thread 结构 */
function toThread(s) {
  const name = s.shopName || s.title || '咨询';
  return {
    id: String(s.id),
    type: s.type || 'consult',
    name,
    avatar: name.slice(0, 1),
    orderNo: s.orderNo || '',
    unread: Number(s.unreadCount || 0),
    time: timeText(s.updatedAt),
    last: s.lastText || '',
    // 列表只需要 last；保留空数组让结构与详情一致
    msgs: []
  };
}

/** 详情：后端 detail → 页面 cur 结构 */
function toThreadDetail(d) {
  const name = d.shopName || d.title || '咨询';
  return {
    id: String(d.id),
    type: d.type || 'consult',
    name,
    avatar: name.slice(0, 1),
    orderNo: d.orderNo || '',
    unread: 0,
    time: timeText(d.updatedAt),
    msgs: (d.messages || []).map((m) => ({
      from: m.mine ? 'me' : 'them',
      text: m.messageType === 'text' ? (m.content || '') : '[图片/视频]',
      at: timeText(m.createdAt)
    }))
  };
}

async function threads(type) {
  try {
    const list = await repos.message.threads();
    const mapped = (list || []).map(toThread);
    return type && type !== 'all' ? mapped.filter((t) => t.type === type) : mapped;
  } catch (e) {
    feedback.error(e, '消息加载失败');
    return [];
  }
}

async function thread(id) {
  try {
    const d = await repos.message.thread(id);
    return d ? toThreadDetail(d) : null;
  } catch (e) {
    return null;
  }
}

async function send(threadId, text) {
  if (!text) return null;
  try {
    return await repos.message.send(threadId, { text });
  } catch (e) {
    feedback.error(e, '发送失败');
    return null;
  }
}

async function markRead(threadId) {
  try { return await repos.message.markRead(threadId); } catch (e) { return null; }
}

async function unreadTotal() {
  try {
    const list = await repos.message.threads();
    return (list || []).reduce((s, t) => s + Number(t.unreadCount || 0), 0);
  } catch (e) {
    return 0;
  }
}

async function startConsult(name, text) {
  try { return await repos.message.create({ name, text }); } catch (e) {
    feedback.error(e, '发起咨询失败');
    return '';
  }
}

// 消息页一次取全：当前会话 + 列表 + 未读
async function overview(tab, curId) {
  const [cur, list] = await Promise.all([
    curId ? thread(curId) : Promise.resolve(null),
    threads(tab)
  ]);
  return {
    cur,
    threads: list,
    unread: list.reduce((s, t) => s + Number(t.unread || 0), 0),
    scrollTo: 'msg-end'
  };
}

module.exports = { threads, thread, send, markRead, unreadTotal, startConsult, overview };
