const storage = require('../core/storage');
// utils/messages.js — 接单消息（顾客咨询 / 订单消息 / 系统通知）
// 商家侧"接单消息"与店铺留言共用会话；顾客侧可发起咨询
const KEY = 'zhichi_msg_threads';

const SEED = [
  {
    id: 't1', type: 'consult', name: '茶友**青', avatar: '茶',
    orderNo: '', unread: 2, time: '10:24',
    msgs: [
      { from: 'them', text: '请问这只天青主人杯还能定制口径吗？', at: '10:20' },
      { from: 'me', text: '可以的，口径 7–9cm 都能做，工期约 7 天。', at: '10:22' },
      { from: 'them', text: '那我要 8.5cm 的，麻烦开个链接～', at: '10:24' }
    ]
  },
  {
    id: 't2', type: 'order', name: '买家**白', avatar: '白',
    orderNo: 'ZC20260908120022318', unread: 0, time: '昨天',
    msgs: [
      { from: 'system', text: '买家已下单并完成支付，请在 48 小时内发货。', at: '昨天 12:00' },
      { from: 'them', text: '麻烦包装仔细一点，是送人的，谢谢！', at: '昨天 12:05' },
      { from: 'me', text: '收到，会加双层防震包装，附手写卡。', at: '昨天 12:20' }
    ]
  },
  {
    id: 't3', type: 'order', name: '买家**谷', avatar: '谷',
    orderNo: 'ZC20260907184411902', unread: 0, time: '周一',
    msgs: [
      { from: 'them', text: '已经收到货了，开片很漂亮，谢谢掌柜。', at: '周一 18:40' },
      { from: 'me', text: '感谢支持！记得用前温水泡一下养护。', at: '周一 18:52' }
    ]
  },
  {
    id: 't4', type: 'system', name: '平台通知', avatar: '瓷',
    orderNo: '', unread: 1, time: '周一',
    msgs: [
      { from: 'system', text: '您的店铺已通过平台资质年审，认证标识已更新。', at: '周一 09:00' },
      { from: 'system', text: '本周店铺流量较上周提升 18%，建议补充短视频提升转化。', at: '周一 09:02' }
    ]
  }
];

function getThreads() {
  const saved = storage.get(KEY);
  if (saved && saved.length) return saved;
  storage.set(KEY, SEED);
  return SEED;
}
function save(list) {
  storage.set(KEY, list);
  return list;
}
function ofType(type) {
  const list = getThreads();
  if (type === 'all') return list;
  return list.filter((t) => t.type === type);
}
function getThread(id) {
  return getThreads().find((t) => t.id === id) || null;
}
function send(id, text, from) {
  const list = getThreads();
  const t = list.find((x) => x.id === id);
  if (!t) return list;
  t.msgs.push({ from: from || 'me', text, at: '刚刚' });
  t.time = '刚刚';
  return save(list);
}
function markRead(id) {
  const list = getThreads();
  const t = list.find((x) => x.id === id);
  if (t) { t.unread = 0; save(list); }
  return list;
}
function unreadTotal() {
  return getThreads().reduce((s, t) => s + (t.unread || 0), 0);
}
// 顾客发起咨询：按店铺/匠人新建会话
function startConsult(name, text) {
  const list = getThreads();
  const id = 'c' + Date.now().toString(36) + Math.random().toString(36).slice(2, 5);
  list.unshift({
    id, type: 'consult', name: name || '我', avatar: '我', orderNo: '', unread: 0, time: '刚刚',
    msgs: [{ from: 'me', text, at: '刚刚' }]
  });
  save(list);
  return id;
}

module.exports = { getThreads, ofType, getThread, send, markRead, unreadTotal, startConsult };
