// pages/workmanage/workmanage.js — 匠人 · 商品管理（P2-B 真实接口）
//
// 数据来源：GET /merchant/shops/{sid}/products（管理端列表，含草稿/待审/在售/下架/驳回）。
// 为什么不用 C 端的 GET /shops/{sid}/products：那条只返回 status=on_sale，
// 草稿和待审在这里会凭空消失，管理列表必须用管理端接口。
//
// 三条约束：
//   1. 店铺由用户选定（P1 currentShop），多店未选时先选店，绝不"默认第一家"；
//   2. 状态与可执行动作全部来自 productAdmin.service 的 ACTIONS，
//      页面不自己判断"这个状态能不能编辑"；
//   3. 写操作失败只提示失败，不刷新成成功态；本地演示数据源明确标"只读"。
const productAdmin = require('../../services/productAdmin.service');
const merchant = require('../../services/merchant.service');

const TABS = [
  { key: 'all', label: '全部' },
  { key: 'draft', label: '草稿' },
  { key: 'pending', label: '待审核' },
  { key: 'on_sale', label: '在售' },
  { key: 'off_shelf', label: '已下架' },
  { key: 'rejected', label: '已驳回' }
];

Page({
  data: {
    loading: true,
    needPick: false,
    readonly: false,
    shops: [],
    shopNames: [],
    shopIndex: 0,
    shop: null,

    tabs: TABS,
    status: 'all',
    keyword: '',

    list: [],
    total: 0,
    page: 1,
    pageSize: 20,
    hasMore: false,

    detail: null,
    acting: '',
    errorText: '',
    /** 动作 → 按钮文案（页面只做展示，动作集合由 service 的 ACTIONS 决定） */
    actText: { edit: '编辑', submit: '提交审核', off_shelf: '下架', remove: '删除' }
  },

  onLoad() {
    this.load();
  },

  onShow() {
    // 从发布/编辑页返回时刷新（新建的作品要立刻出现在列表里）
    if (this.loadedOnce) this.load();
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
      res = await productAdmin.list({
        status: this.data.status,
        keyword: this.data.keyword,
        page,
        pageSize: this.data.pageSize
      });
    } catch (e) {
      // 没有店铺 / 需要选店 / 接口异常：都在这里收敛成可读提示，不弹成功态
      this.loadedOnce = true;
      const msg = (e && e.message) || '商品加载失败';
      this.setData({
        loading: false,
        list: opts.append ? this.data.list : [],
        shop: null,
        needPick: e && e.code === 'NEED_PICK_SHOP',
        errorText: msg
      });
      return;
    }

    this.loadedOnce = true;
    const list = opts.append ? this.data.list.concat(res.list) : res.list;
    this.setData({
      loading: false,
      readonly: !!res.readonly,
      shop: res.shop,
      shops: res.shops || [],
      shopNames: (res.shops || []).map((s) => s.shopName + '（' + s.sid + '）'),
      shopIndex: Math.max(0, (res.shops || []).findIndex((s) => Number(s.id) === Number(res.shop.id))),
      list,
      total: res.total,
      page: res.page,
      hasMore: list.length < res.total
    });
  },

  async onPickShop(e) {
    const idx = Number(e.detail.value);
    const shop = this.data.shops[idx];
    if (!shop) return;
    // 显式记住用户的选择（多店场景不默认第一家，选择随账号私有存储）
    merchant.selectShop(shop);
    await this.load();
  },

  switchStatus(e) {
    const key = e.currentTarget.dataset.key;
    if (key === this.data.status) return;
    this.setData({ status: key, page: 1 });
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
    this.setData({ keyword: '' });
    this.load();
  },

  loadMore() {
    if (!this.data.hasMore || this.data.loading) return;
    this.load({ append: true });
  },

  /* ============================================================
   * 详情（管理端字段：状态 / 编号 / 库存 / 更新时间 / 驳回原因）
   * ============================================================ */

  openDetail(e) {
    const id = e.currentTarget.dataset.id;
    const hit = this.data.list.find((w) => String(w.id) === String(id));
    if (!hit) return;
    wx.showModal({
      title: hit.title || '作品详情',
      content: [
        '编号：' + (hit.productNo || hit.id),
        '状态：' + hit.statusText,
        '价格：¥' + (hit.priceText || '-'),
        '库存：' + (hit.stockMode === 'custom' ? '定制' : (hit.inventory == null ? '-' : hit.inventory + ' 件')),
        '已售：' + (hit.salesCount == null ? '-' : hit.salesCount + ' 件'),
        '更新：' + (hit.updatedAt || '-')
      ].concat(hit.rejectReason ? ['驳回原因：' + hit.rejectReason] : []).join('\n'),
      showCancel: false,
      confirmText: '知道了',
      confirmColor: '#B06550'
    });
  },

  /* ============================================================
   * 动作：编辑 / 提审 / 下架 / 删除 / 预览
   * ============================================================ */

  /** 统一动作入口：WXML 只能静态绑事件名，按 data-action 分派 */
  onAction(e) {
    const { id, action } = e.currentTarget.dataset;
    if (this.data.readonly) return this.toast('本地演示数据源只读，请切换到真实接口');
    if (action === 'edit') return this.goEdit(id);
    if (action === 'submit') return this.onSubmit(id);
    if (action === 'off_shelf') return this.onOffShelf(id);
    if (action === 'remove') return this.onRemove(id);
    if (action === 'preview') return this.onPreview(id);
    return this.openDetail({ currentTarget: { dataset: { id } } });
  },

  goPublish() {
    if (this.data.readonly) return this.toast('本地演示数据源只读，请切换到真实接口');
    if (!this.data.shop) return this.toast('请先选择要管理的店铺');
    wx.navigateTo({ url: '/pages/publish/publish' });
  },

  goEdit(id) {
    const w = this.find(id);
    if (!w) return;
    if (!w.editable) return this.toast('当前状态不可编辑，请先下架');
    wx.navigateTo({ url: '/pages/publish/publish?id=' + id });
  },

  onSubmit(id) {
    const w = this.find(id);
    if (!w) return;
    this.confirm(
      '提交审核',
      `《${w.title}》将提交平台审核，审核期间不可编辑。`,
      async () => {
        const ok = await this.run(w, () => productAdmin.submit(w.id));
        if (ok) {
          this.toast('已提交审核', 'success');
          await this.load();
        }
      }
    );
  },

  onOffShelf(id) {
    const w = this.find(id);
    if (!w) return;
    this.confirm(
      '下架作品',
      `《${w.title}》下架后买家看不到，可修改后重新提审。`,
      async () => {
        const ok = await this.run(w, () => productAdmin.offShelf(w.id));
        if (ok) {
          this.toast('已下架', 'none');
          await this.load();
        }
      }
    );
  },

  onRemove(id) {
    const w = this.find(id);
    if (!w) return;
    this.confirm(
      '删除作品',
      `《${w.title}》将被删除且不可恢复，确定吗？`,
      async () => {
        const ok = await this.run(w, () => productAdmin.remove(w.id, w.status));
        if (ok) {
          this.toast('已删除', 'none');
          await this.load();
        }
      }
    );
  },

  onPreview(id) {
    const w = this.find(id);
    if (!w) return;
    if (w.status !== 'on_sale') {
      return this.toast('未上架作品没有公开详情页，请用「编辑」查看内容');
    }
    wx.navigateTo({ url: '/pages/detail/detail?id=' + w.id });
  },

  /* ============================================================
   * 内部
   * ============================================================ */

  find(id) {
    return this.data.list.find((w) => String(w.id) === String(id)) || null;
  },

  /** 统一执行一个写动作：防重复点击 + 失败只提示（不刷新成成功态） */
  async run(w, fn) {
    if (this.data.acting) return false;
    this.setData({ acting: String(w.id) });
    try {
      await fn();
      return true;
    } catch (e) {
      // service 已 toast 具体原因（含"接口未就绪"），这里不再重复弹
      return false;
    } finally {
      this.setData({ acting: '' });
    }
  },

  confirm(title, content, onOk) {
    if (this.data.readonly) return this.toast('本地演示数据源只读，请切换到真实接口');
    wx.showModal({
      title,
      content,
      confirmColor: '#B06550',
      success: (r) => { if (r.confirm) onOk(); }
    });
  },

  toast(title, icon) {
    wx.showToast({ title, icon: icon || 'none' });
  },

  goShopmanage() {
    wx.navigateTo({ url: '/pages/shopmanage/shopmanage' });
  },
  goApply() {
    wx.navigateTo({ url: '/pages/apply/apply' });
  }
});
