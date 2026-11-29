// utils/logistics.js — 物流轨迹（确定性生成，便于演示）
const CARRIERS = ['顺丰速运', '京东物流', '中通快递', '德邦快递'];

function hash(s) {
  let h = 0;
  const str = String(s || 'x');
  for (let i = 0; i < str.length; i++) h = (h * 31 + str.charCodeAt(i)) >>> 0;
  return h;
}

function pad(n) { return n < 10 ? '0' + n : '' + n; }
function fmt(d) {
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

// 生成物流信息：{ carrier, no, tel, steps:[{text, at, done}] , current }
function info(order) {
  const h = hash(order && order.orderNo);
  const carrier = CARRIERS[h % CARRIERS.length];
  const phone = '400' + String((h % 900000) + 100000);
  const no = 'SF' + String(h % 900000000 + 100000000) + (h % 90 + 10);

  const base = order && order.createdAt ? new Date(order.createdAt) : new Date();
  const city = (order && order.address ? order.address.slice(0, 6) : '景德镇');
  const t = (offsetH) => {
    const d = new Date(base.getTime() + offsetH * 3600 * 1000);
    return fmt(d);
  };

  const status = (order && order.status) || 'paid';
  const all = [
    { text: `商家已接单，正在打包（${city}）`, at: t(1), node: '已下单' },
    { text: `【${city}】${carrier} 已揽收`, at: t(20), node: '已揽收' },
    { text: `快件已发往转运中心`, at: t(26), node: '运输中' },
    { text: `快件已到达【收件城市转运中心】`, at: t(38), node: '运输中' },
    { text: `快递员正在派送，请保持电话畅通`, at: t(52), node: '派送中' },
    { text: `快件已签收，感谢使用${carrier}`, at: t(56), node: '已签收' }
  ];

  let upto = 1;
  if (status === 'shipped') upto = 4;
  else if (status === 'done' || status === 'afterSale') upto = 6;

  const steps = all.slice(0, upto).map((s, i) => Object.assign({}, s, { done: true, latest: i === upto - 1 }));

  return {
    carrier,
    no,
    tel: phone,
    city,
    steps: steps.reverse(), // 最新在前
    signed: status === 'done' || status === 'afterSale'
  };
}

module.exports = { info, CARRIERS };
