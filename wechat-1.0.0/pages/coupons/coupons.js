const storage = require('../../core/storage');
// pages/coupons/coupons.js — 我的优惠券（顾客）
// 顶部 Tab：可领取 / 未使用 / 已使用 / 已过期
// 券状态与可领取判定由 coupon.service 计算（有效期 / 库存 / 单人限领）。
const couponService = require('../../services/coupon.service');

const TABS = [
  { key: 'available', label: '可领取' },
  { key: 'unused',    label: '未使用' },
  { key: 'used',      label: '已使用' },
  { key: 'expired',   label: '已过期' }
];

Page({
  data: {
    tabs: TABS,
    tab: 'available',
    from: '',            // from=checkout 时进入"为本单选券"模式
    list: [],
    counts: { available: 0, unused: 0, used: 0, expired: 0 },
    emptyText: '暂无可领取的优惠券',
    sceneNameMap: { all: '全部场景', tea: '茶事雅集', dining: '酒食之器', study: '文房清供', space: '空间陈设', wear: '随身佩戴' }
  },

  async onLoad(opts) {
    await couponService.ensureSeed();
    const from = (opts && opts.from) || '';
    this.setData({
      from,
      tab: (opts && opts.tab) || (from === 'checkout' ? 'unused' : 'available')
    });
    await this.refresh();
  },

  async onShow() {
    await this.refresh();
  },

  async refresh() {
    const { tab } = this.data;
    const [available, grouped] = await Promise.all([
      couponService.available(),
      couponService.mine('group')
    ]);

    let list = [];
    let emptyText = '';
    if (tab === 'available') {
      list = available;
      emptyText = '暂无可领取的优惠券';
    } else {
      list = grouped[tab] || [];
      emptyText = tab === 'unused' ? '没有未使用的券' : tab === 'used' ? '还没有使用过券' : '没有已过期的券';
    }

    this.setData({
      list: list.map((u) => this.decoate(u)),
      emptyText,
      counts: {
        available: available.length,
        unused: (grouped.unused || []).length,
        used: (grouped.used || []).length,
        expired: (grouped.expired || []).length
      }
    });
  },

  decoate(u) {
    const t = u._tpl || {};
    const typeText = couponService.typeText(t.type);
    const face = couponService.faceOf(t);

    let sceneText = this.data.sceneNameMap[t.scene] || t.scene || '全部场景';
    if (t.scene === 'all') sceneText = '全平台通用';
    if (t.type === 'discount') {
      sceneText = (sceneText === '全平台通用' ? '景德镇手作' : sceneText)
        + ' · ' + (t.craftSubs && t.craftSubs.length ? t.craftSubs.join('/') : '所有工艺');
    }

    return Object.assign({}, u, {
      _name: t.name || '优惠券',
      _typeText: typeText,
      _face: face,
      _threshold: t.threshold || 0,
      _startText: t.startAt ? String(t.startAt).slice(0, 10) : '',
      _endText: t.endAt ? String(t.endAt).slice(0, 10) : '',
      _sceneText: sceneText,
      _note: t.note || '',
      _enabled: t.enabled !== false,
      _total: t.total || 0,
      _claimed: t.claimed || 0,
      _used: t.used || 0,
      _perUser: t.perUser || 1
    });
  },

  switchTab(e) {
    const k = e.currentTarget.dataset.k;
    if (k === this.data.tab) return;
    this.setData({ tab: k });
    this.refresh();
  },

  async claim(e) {
    const id = e.currentTarget.dataset.id;
    const r = await couponService.claim(id);
    if (r && r.ok) {
      wx.showToast({ title: '领取成功', icon: 'success' });
      await this.refresh();
    } else {
      wx.showToast({ title: (r && r.reason) || '领取失败', icon: 'none' });
    }
  },

  // 结算页选择模式：记录选中的券并返回，结算页 onShow 读取 zhichi_pending_coupon 后自动抵扣
  pickForOrder(e) {
    const id = e.currentTarget.dataset.id;
    storage.set('zhichi_pending_coupon', { cid: id });
    wx.showToast({ title: '已选择', icon: 'success', duration: 800 });
    setTimeout(() => { wx.navigateBack({ delta: 1 }); }, 300);
  },

  goCheckout() {
    wx.switchTab({ url: '/pages/cart/cart' });
  }
});
