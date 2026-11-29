// pages/finance/finance.js — 管理员 · 财务概览
//
// ★ 口径说明（重要）
//   本页原来的营收 / 流水 / 结算单全是写死常量（今日 86,420、本周 486,300、结算 986,000…），
//   再叠一句"结算已发起"的假成功。这类数字一旦被当成真实经营数据使用，后果比页面空白严重得多。
//
//   现在只保留**能由真实订单算出来**的部分：
//     区间成交额 / 成交订单数 / 客单价 / 平台累计 GMV / 成交流水（来自已支付订单）
//   结算、服务费分成、账户提现依赖「结算与分账接口」，当前后端没有，页面显式标注"未接入"，
//   按钮不再提示成功，而是说明为什么点不了。
const adminGuard = require('../../utils/adminGuard');
const orderService = require('../../services/order.service');

const DEAL_STATUS = ['paid', 'shipped', 'completed'];

function money(n) {
  const v = Number(n || 0);
  return v.toLocaleString('zh-CN', { maximumFractionDigits: 2 });
}

function startOf(range) {
  const now = new Date();
  if (range === 'today') return new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  if (range === 'week') return Date.now() - 7 * 86400000;
  return new Date(now.getFullYear(), now.getMonth(), 1).getTime();
}

Page({
  data: {
    range: 'today',
    ranges: [
      { k: 'today', n: '今日' }, { k: 'week', n: '近 7 天' }, { k: 'month', n: '本月' }
    ],
    main: {},
    flows: [],
    emptyFlow: false
  },

  async onLoad() { await this.compute('today'); },

  // 与 pages/admin-* 同口径：onShow 先过门禁再允许停留
  async onShow() {
    if (!(await this.guardAdmin())) return;
  },

  async guardAdmin() {
    return adminGuard.guardAdmin();
  },

  async switchRange(e) {
    const k = e.currentTarget.dataset.k;
    if (k === this.data.range) return;
    this.setData({ range: k });
    await this.compute(k);
  },

  async compute(range) {
    // 管理员身份下后端忽略 as，返回全平台订单
    const orders = await orderService.list({ pageSize: 100 });
    const deals = (orders || []).filter((o) => DEAL_STATUS.indexOf(o.status) >= 0);
    const since = startOf(range);
    const inRange = deals.filter((o) => {
      const t = o.createdAt ? new Date(o.createdAt).getTime() : 0;
      return !t || t >= since;
    });

    const revenue = inRange.reduce((s, o) => s + Number(o.amount || 0), 0);
    const totalGmv = deals.reduce((s, o) => s + Number(o.amount || 0), 0);

    const labelMap = { today: '今日成交额', week: '近 7 天成交额', month: '本月成交额' };

    const flows = inRange.slice(0, 20).map((o) => ({
      n: (o.orderNo || '') + (o.buyerName ? ' · ' + o.buyerName : ''),
      t: '订单成交',
      at: o.createdAtText || '',
      v: '+¥' + money(o.amount),
      type: 'in'
    }));

    this.setData({
      main: {
        label: labelMap[range] || labelMap.today,
        revenue: '¥' + money(revenue),
        orders: inRange.length,
        avg: '¥' + money(inRange.length ? revenue / inRange.length : 0),
        totalGmv: '¥' + money(totalGmv)
      },
      flows,
      emptyFlow: flows.length === 0
    });
  },

  /* 以下三项都依赖尚未接入的结算 / 分账 / 导出接口，禁止假成功 */
  settle() {
    wx.showModal({
      title: '结算未接入',
      content: '商家结算与分账接口尚未接入，后台不能在这里打款。当前可核对真实成交额与订单明细。',
      showCancel: false, confirmColor: '#B06550'
    });
  },
  exportBill() {
    wx.showToast({ title: '对账单导出未接入', icon: 'none' });
  },
  withdraw() {
    wx.showModal({
      title: '提现未接入',
      content: '平台账户提现依赖资金账户与结算接口，当前未接入。',
      showCancel: false, confirmColor: '#B06550'
    });
  }
});
