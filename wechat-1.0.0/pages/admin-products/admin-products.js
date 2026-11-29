// pages/admin-products/admin-products.js — 平台 · 商品审核队列（P3-B）
//
// 数据来源：GET /api/v1/admin/products（跨店铺，默认 status=pending）。
// 为什么不用匠人端 GET /merchant/shops/{sid}/products：
//   · 管理员不属于任何店铺，ShopGuard 会 404；
//   · 审核要跨店看队列，不是逐店翻。
//
// 三条约束：
//   1. 先过 adminGuard（角色 → 数据源 → step-up），再发业务请求，避免必然的 40302；
//   2. 页面不自己判断"能不能审"，行上的 canAudit 由 service 按状态算；
//   3. 失败只展示失败态 + 重试，绝不回退本地假数据，也不显示"审核成功"。
const adminGuard = require('../../utils/adminGuard');
const productReview = require('../../services/productReview.service');

const TABS = [
  { key: 'pending', label: '待审核' },
  { key: 'all', label: '全部' },
  { key: 'rejected', label: '已驳回' },
  { key: 'on_sale', label: '在售' },
  { key: 'off_shelf', label: '已下架' },
  { key: 'draft', label: '草稿' }
];

Page({
  data: {
    tabs: TABS,
    status: 'pending',
    keyword: '',

    loading: true,
    errorText: '',
    list: [],
    total: 0,
    page: 1,
    pageSize: 20,
    hasMore: false,

    emptyTitle: '暂无待审核作品',
    emptyHint: '商家提交审核后，作品会出现在这里'
  },

  onLoad() {
    // 守卫与首次加载统一放到 onShow：onLoad 阶段 step-up 状态可能还没就绪
  },

  async onShow() {
    if (!(await adminGuard.guardAdmin())) {
      this.setData({ loading: false });
      return;
    }
    await this.load();
  },

  onPullDownRefresh() {
    this.load().then(() => wx.stopPullDownRefresh());
  },

  /* ============================================================
   * 列表
   * ============================================================ */

  async load(options) {
    const opts = options || {};
    const page = opts.append ? this.data.page + 1 : 1;
    this.setData({ loading: !opts.append, errorText: '' });

    let res;
    try {
      res = await productReview.list({
        status: this.data.status,
        keyword: this.data.keyword,
        page,
        pageSize: this.data.pageSize
      });
    } catch (e) {
      this.setData({
        loading: false,
        list: opts.append ? this.data.list : [],
        total: opts.append ? this.data.total : 0,
        hasMore: false,
        errorText: (e && e.message) || '审核队列加载失败'
      });
      return;
    }

    const list = opts.append ? this.data.list.concat(res.list) : res.list;
    this.setData({
      loading: false,
      errorText: '',
      list,
      total: res.total,
      page: res.page,
      hasMore: list.length < res.total,
      emptyTitle: this.data.keyword ? '没有匹配的作品' : '暂无待审核作品',
      emptyHint: this.data.keyword
        ? '换个关键词试试，或清空搜索'
        : '商家提交审核后，作品会出现在这里'
    });
  },

  switchStatus(e) {
    const key = e.currentTarget.dataset.key;
    if (key === this.data.status) return;
    this.setData({ status: key, page: 1, list: [], total: 0 });
    this.load();
  },

  onKeyword(e) {
    this.setData({ keyword: e.detail.value });
  },

  doSearch() {
    this.setData({ page: 1 });
    this.load();
  },

  clearKeyword() {
    this.setData({ keyword: '', page: 1 });
    this.load();
  },

  loadMore() {
    if (!this.data.hasMore || this.data.loading) return;
    this.load({ append: true });
  },

  retry() {
    this.load();
  },

  /* ============================================================
   * 跳转
   * ============================================================ */

  goReview(e) {
    const id = e.currentTarget.dataset.id;
    if (!id) return;
    wx.navigateTo({ url: '/pages/admin-product-review/admin-product-review?id=' + id });
  },

  goBack() {
    const pages = getCurrentPages();
    if (pages.length > 1) wx.navigateBack({ delta: 1 });
    else wx.switchTab({ url: '/pages/profile/profile' });
  }
});
