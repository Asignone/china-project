// pages/analytics/analytics.js — 匠人 · 经营看板
//
// ★ 数据口径（重要）：本页只显示**能由真实数据算出来**的指标。
//   历史版本用一组写死的 BASE 数字（GMV 42680 / 访客 8420 / 涨粉 +312 / 转化率 …），
//   再叠上本地订单假装"实时联动"——那是最坏的一种假：数字看起来专业，实际与经营无关。
//
//   现在：
//     成交额 / 订单数 / 客单价 / 成交趋势 / 热销作品 —— 全部由「本店订单 + 本店作品」实时算出；
//     访客数 / 流量来源 / 涨粉 / 转化率 —— **没有后端统计接口**，页面显式标注"未接入"，
//       不显示任何数字（宁可空着，也不编造）。
//
//   将来接统计接口时，只需替换 unavailableMetrics 的取数，页面结构不用动。
const orderService = require('../../services/order.service');
const shopService = require('../../services/shop.service');
const merchant = require('../../services/merchant.service');

// 计入成交的订单状态（unpaid / cancelled 不计）
const DEAL_STATUS = ['paid', 'shipped', 'completed'];

function money(n) {
  const v = Number(n || 0);
  return v.toLocaleString('zh-CN', { maximumFractionDigits: 2 });
}

Page({
  data: {
    range: '7d',
    ranges: [{ k: '7d', n: '近 7 天' }, { k: '30d', n: '近 30 天' }],
    summary: [],
    trend: [],
    hotWorks: [],
    // 无后端数据源的指标：只标注，不给数字
    unavailableMetrics: [
      { k: '访客数', why: '缺少埋点统计接口' },
      { k: '流量来源', why: '缺少渠道归因接口' },
      { k: '支付转化率', why: '需要访客分母' }
    ],
    fans: { total: 0, hasGrowth: false },
    empty: false,
    shop: null
  },

  async onLoad() {
    const { shop } = await merchant.resolveCurrent();
    this.setData({ shop });
    await this.compute('7d');
  },

  async switchRange(e) {
    const r = e.currentTarget.dataset.k;
    if (r === this.data.range) return;
    this.setData({ range: r });
    await this.compute(r);
  },

  async compute(range) {
    const days = range === '30d' ? 30 : 7;

    // 卖家视角订单：后端按店铺成员身份过滤，不传 shopId 也不会串店
    const orders = await orderService.list({ as: 'seller', pageSize: 100 });
    const deals = (orders || []).filter((o) => DEAL_STATUS.indexOf(o.status) >= 0);

    const since = Date.now() - days * 86400000;
    const inRange = deals.filter((o) => {
      const t = o.createdAt ? new Date(o.createdAt).getTime() : 0;
      return !t || t >= since;
    });

    const gmv = inRange.reduce((s, o) => s + Number(o.amount || 0), 0);
    const orderCount = inRange.length;
    const avg = orderCount ? gmv / orderCount : 0;

    // 趋势按天（7d）或按 5 天一段（30d）聚合真实成交额
    const buckets = range === '30d' ? 6 : 7;
    const span = range === '30d' ? 5 : 1; // 每桶天数
    const now = new Date();
    const points = [];
    for (let i = buckets - 1; i >= 0; i--) {
      const end = new Date(now.getFullYear(), now.getMonth(), now.getDate() - i * span + 1).getTime();
      const start = end - span * 86400000;
      const sum = deals.reduce((s, o) => {
        const t = o.createdAt ? new Date(o.createdAt).getTime() : 0;
        return t >= start && t < end ? s + Number(o.amount || 0) : s;
      }, 0);
      const label = range === '30d'
        ? '第' + (buckets - i) + '段'
        : ['日', '一', '二', '三', '四', '五', '六'][new Date(end - 1).getDay()];
      points.push({ label, value: Math.round(sum) });
    }
    const max = Math.max.apply(null, points.map((p) => p.value).concat([1]));
    const trend = points.map((p) => ({ label: p.label, value: money(p.value), pct: Math.round((p.value / max) * 100) }));

    const summary = [
      { k: '成交额 GMV', v: '¥' + money(gmv), up: '' },
      { k: '成交订单', v: orderCount + ' 单', up: '' },
      { k: '客单价', v: '¥' + money(avg), up: '' }
    ];

    // 热销作品：本店作品按真实销量排序（销量为 0 时不编造）
    const myWorks = this.data.shop ? await shopService.works(this.data.shop.sid) : [];
    const hotWorks = (myWorks || []).slice()
      .sort((a, b) => Number(b.sales || 0) - Number(a.sales || 0))
      .slice(0, 5)
      .map((w) => ({
        id: w.id, title: w.title, price: w.price, cover: w.cover,
        hue: w.hue || ['#C87B5A', '#B06550'],
        sales: Number(w.sales || 0), levelText: w.levelText || ''
      }));

    this.setData({
      summary,
      trend,
      hotWorks,
      empty: orderCount === 0,
      fans: {
        total: this.data.shop ? Number(this.data.shop.fans || 0) : 0,
        hasGrowth: false   // 涨粉需要历史快照，当前没有
      }
    });
  },

  goWork(e) {
    wx.navigateTo({ url: `/pages/detail/detail?id=${e.currentTarget.dataset.id}` });
  },
  goWorkManage() { wx.navigateTo({ url: '/pages/workmanage/workmanage' }); }
});
