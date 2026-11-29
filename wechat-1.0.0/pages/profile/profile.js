// pages/profile/profile.js — 我的：顾客 / 匠人（商家） / 管理员 三角色
// 平台为"顾客 — 商家（匠人） — 平台"三方结构，同一账号可切换不同身份视图。
// 页面只做视图切换；登录态、角色权限与各项计数由 account.service 聚合。
const account = require('../../services/account.service');
const productReview = require('../../services/productReview.service');

const navbar = require('../../utils/navbar');

Page({
  data: {
    // 角色视图：顾客 / 匠人 / 管理员（受权限隔离控制）
    roleTabs: [
      { id: 'customer', name: '顾客', icon: '🛍' },
      { id: 'artisan', name: '匠人', icon: '🏺' },
      { id: 'admin', name: '管理员', icon: '🛡' }
    ],
    roles: [],
    role: 'customer',
    roleLocked: false,        // 当前视图是否无权限（用于提示）

    user: null,
    isLogin: false,
    loginFromText: '',
    accountLine: '',
    roleSub: '',
    favCount: 0,
    shopFavCount: 0,
    historyCount: 0,
    addressCount: 0,
    msgUnread: 0,
    workCount: 0,
    couponCount: 0,
    orderBadges: { paid: 0, shipped: 0, afterSale: 0 },
    isArtisan: false,
    isAdmin: false,
    myShop: null,
    // 管理员二次验证弹层（T0-8：短信验证码，状态只认服务端）
    adminGate: false,
    adminCode: '',
    adminErr: '',
    adminSending: false,
    adminSent: false,
    adminCountdown: 0,
    // 管理员看板：**只放真实可算的数字**，未接入的一律 '—'。
    // 历史版本这里是一组写死常量（待审 6 / 匠人 3 / 商家 16 / 仲裁 2 / 今日 128 单 ¥86,420…），
    // 管理员一进页面就看到与库里完全不符的数字，比空白更容易误导。
    admin: {
      pendingWorks: 0,       // 作品待审（真实：GET /admin/products）
      shops: 0,              // 待审店铺 / 入驻（真实：GET /admin/shops?status=pending）
      auditTotal: 0,         // 上面两项之和
      todayOrders: 0,        // 今日订单（真实：GET /orders 全平台）
      todayRevenue: '0',     // 今日成交额（真实）
      gmv: '0',              // 累计成交额（真实）
      // 以下能力后端尚未提供，显示 '—' 而不是编造数字
      pendingArtisans: '—',
      disputes: '—',
      afterSale: '—',
      refunds: '—',
      abnormalLogistics: '—',
      sysMsg: '—',
      shopMsg: '—',
      feedback: '—',
      platMsg: '—'
    }
  },

  onLoad(opts) {
    navbar.sync(this);
    if (opts && opts.role) this.setData({ role: opts.role });
  },

  async onShow() {
    navbar.sync(this);
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setData({ selected: 3 });
    }

    await account.ensureSeed();
    // 游客态兜底：未登录先给一份可浏览的展示身份
    if (!account.user()) {
      account.setUser({
        nickname: '景德镇匠人 · 阿瓷',
        avatarText: '瓷',
        level: 'cert', levelText: '认证匠人',
        isArtisan: false,
        artisanName: '',
        role: 'customer'
      });
    }

    const ov = await account.overview();
    const cur = ov.user || account.user() || {};

    // 角色视图隔离：按账号权限渲染可切换的角色 Tab
    const allowed = ov.roles;
    let role = this.data.role;
    if (allowed.indexOf(role) < 0) role = 'customer';
    // 管理员视图需先通过验证；未验证则拉起验证弹层
    const adminGate = role === 'admin' && !ov.admin_verified;

    this.setData({
      user: cur,
      roles: this.data.roleTabs.filter((r) => allowed.indexOf(r.id) >= 0),
      role,
      adminGate,
      isLogin: ov.isLogin,
      isArtisan: ov.isArtisan,
      isAdmin: ov.isAdmin,
      loginFromText: ov.isLogin
        ? (cur.loginFrom === 'wechat' ? '微信授权登录' : '手机号登录')
        : '未登录 · 点击登录',
      accountLine: this.accountLine(cur, ov.isLogin),
      myShop: ov.myShop,
      favCount: ov.favCount,
      shopFavCount: ov.shopFavCount,
      historyCount: ov.historyCount,
      addressCount: ov.addressCount,
      msgUnread: ov.msgUnread,
      workCount: ov.workCount,
      couponCount: ov.couponCount,
      orderBadges: ov.orderBadges,
      roleSub: this.roleSub(cur, role)
    });

    // 管理员视图：用真实待审数覆盖本地演示数字。
    // 否则入口写着「6 件待审」、点进去是 0 件，管理员会以为页面坏了。
    // 必须 verified 才请求：未 step-up 时 /admin/** 返回 40302，core/http 会统一提示并退回，
    // 在「我的」页触发这条全局处置会把用户直接弹走（角标不值得打断用户）。
    if (role === 'admin' && ov.isLogin && ov.admin_verified) this.refreshPendingWorks();
  },

  /**
   * 刷新管理员看板的真实数字。
   * 全部来自后端：作品待审 / 待审店铺 / 今日订单与成交额 / 累计成交额。
   * 取不到就保持 0，不使用任何兜底假数字（失败时的 0 会被"加载失败"提示覆盖，不会冒充真实值）。
   */
  async refreshPendingWorks() {
    const adminRepo = require('../../repositories/admin.repository');
    const orderService = require('../../services/order.service');

    const a = this.data.admin || {};
    const next = Object.assign({}, a);

    try {
      const works = await productReview.pendingCount();
      if (works != null) next.pendingWorks = works;
    } catch (e) { /* 保持原值 */ }

    try {
      const shops = await adminRepo.listShops({ status: 'pending', pageSize: 1 });
      next.shops = Number(shops.total || 0);
    } catch (e) { /* 保持原值 */ }

    try {
      const orders = await orderService.list({ pageSize: 100 });
      const deals = (orders || []).filter((o) => ['paid', 'shipped', 'completed'].indexOf(o.status) >= 0);
      const today0 = new Date();
      today0.setHours(0, 0, 0, 0);
      const today = deals.filter((o) => {
        const t = o.createdAt ? new Date(o.createdAt).getTime() : 0;
        return t >= today0.getTime();
      });
      next.todayOrders = today.length;
      next.todayRevenue = today.reduce((s, o) => s + Number(o.amount || 0), 0).toLocaleString('zh-CN');
      next.gmv = deals.reduce((s, o) => s + Number(o.amount || 0), 0).toLocaleString('zh-CN');
    } catch (e) { /* 保持原值 */ }

    next.auditTotal = Number(next.pendingWorks || 0) + Number(next.shops || 0);
    this.setData({ admin: next });
  },

  roleSub(user, role) {
    const r = role || this.data.role;
    if (r === 'admin') return '执瓷平台运营后台';
    if (r === 'artisan') return ((user && user.city) || '景德镇') + ' · 匠人商家';
    return '景德镇 · 陶瓷手作社区';
  },

  // 账号行文案：已登录显示昵称/手机号，未登录提示点击登录
  accountLine(user, isLogin) {
    if (!isLogin) return '登录后可同步订单、优惠券与收藏';
    if (user && user.phoneMask) return '手机号 ' + user.phoneMask;
    if (user && user.openid) return '微信授权账号';
    return '执瓷会员';
  },

  /* ---------- 角色切换（受权限隔离控制） ---------- */
  async switchRole(e) {
    const role = e.currentTarget.dataset.id;
    if (role === this.data.role) return;

    // 未登录：先登录
    if (!(await account.isLogin())) {
      this.requireLogin('登录后可切换身份视图');
      return;
    }

    const acc = await account.current();

    // 匠人视图：必须已入驻（审核通过）
    if (role === 'artisan' && !account.canUseRole('artisan', acc)) {
      wx.showModal({
        title: '尚未开通匠人身份',
        content: '匠人页面需先提交入驻申请，平台审核通过后自动开通。是否现在去申请？',
        confirmText: '去申请入驻',
        confirmColor: '#B06550',
        success: (r) => {
          if (r.confirm) wx.navigateTo({ url: '/pages/apply/apply' });
        }
      });
      return;
    }

    // 管理员视图：必须是管理员账号
    if (role === 'admin' && !account.canUseRole('admin', acc)) {
      wx.showToast({ title: '该账号无管理员权限', icon: 'none' });
      return;
    }

    // 管理员视图：需服务端 step-up（本地不保存任何"已验证"标记）
    if (role === 'admin') {
      const st = await account.adminStepUpState();
      if (st.unavailable) {
        wx.showToast({ title: '本地数据源不支持管理员验证，请切换到远端', icon: 'none', duration: 2200 });
        return;
      }
      if (!st.verified) {
        this.setData({ role, adminGate: true, adminCode: '', adminErr: '' });
        // 弹门即发码：少一步点击，也避免用户以为要自己找码
        this.sendAdminCode();
        return;
      }
    }

    this.setData({ role, roleSub: this.roleSub(this.data.user, role) });
  },

  /* ---------- 管理员二次验证（短信码，T0-6 契约） ---------- */
  onAdminCode(e) {
    const code = String(e.detail.value || '').replace(/\D/g, '').slice(0, 6);
    this.setData({ adminCode: code, adminErr: '' });
  },

  async sendAdminCode() {
    if (this.data.adminSending || this.data.adminCountdown > 0) return;
    this.setData({ adminSending: true, adminErr: '' });
    const r = await account.sendAdminCode();
    this.setData({ adminSending: false });
    if (!r || !r.ok) {
      this.setData({ adminErr: (r && r.reason) || '验证码发送失败' });
      return;
    }
    this.setData({ adminSent: true, adminCountdown: 60 });
    wx.showToast({ title: '验证码已发送至账号绑定手机', icon: 'none' });
    this.adminTimer = setInterval(() => {
      const n = this.data.adminCountdown - 1;
      if (n <= 0) {
        clearInterval(this.adminTimer);
        this.adminTimer = null;
        this.setData({ adminCountdown: 0 });
      } else {
        this.setData({ adminCountdown: n });
      }
    }, 1000);
  },

  async submitAdminGate() {
    if (!/^\d{6}$/.test(this.data.adminCode)) {
      this.setData({ adminErr: '请输入 6 位验证码' });
      return;
    }
    this.setData({ adminErr: '' });
    const r = await account.verifyAdminCode(this.data.adminCode);
    if (!r.ok) {
      // 40002/40005 等由服务端给文案；40302 表示仍未通过，保持在弹层内重试
      this.setData({ adminErr: r.reason || '验证未通过，请重试' });
      return;
    }
    this.setData({
      adminGate: false, adminCode: '', adminErr: '',
      adminSent: false, adminCountdown: 0,
      role: 'admin', roleSub: this.roleSub(this.data.user, 'admin')
    });
    wx.showToast({ title: '验证通过', icon: 'success' });
  },

  cancelAdminGate() {
    if (this.adminTimer) { clearInterval(this.adminTimer); this.adminTimer = null; }
    // 取消验证 → 退回顾客视图
    this.setData({
      adminGate: false, adminCode: '', adminErr: '',
      adminSent: false, adminCountdown: 0,
      role: 'customer', roleSub: this.roleSub(this.data.user, 'customer')
    });
  },

  noop() { /* 阻止弹层内部点击穿透 */ },

  onUnload() {
    if (this.adminTimer) { clearInterval(this.adminTimer); this.adminTimer = null; }
  },

  /* ---------- 通用 ---------- */
  goOrders(e) {
    // 历史 tab 值 done/afterSale → 库值 completed/refunding（F-01 兼容）
    const LEGACY = { done: 'completed', afterSale: 'refunding' };
    const raw = (e.currentTarget.dataset.tab) || 'all';
    const tab = LEGACY[raw] || raw;
    wx.navigateTo({ url: `/pages/orders/orders?tab=${tab}` });
  },
  goFavs() { wx.navigateTo({ url: '/pages/favorites/favorites' }); },
  goShopFavs() { wx.navigateTo({ url: '/pages/favorites/favorites?tab=shop' }); },
  goSettings() { wx.navigateTo({ url: '/pages/settings/settings' }); },
  goPublish() { wx.navigateTo({ url: '/pages/publish/publish' }); },
  goHistory() { wx.navigateTo({ url: '/pages/history/history' }); },
  goAddress() { wx.navigateTo({ url: '/pages/address/address' }); },
  goService() { wx.navigateTo({ url: '/pages/service/service' }); },
  goEditProfile() { wx.navigateTo({ url: '/pages/profile-edit/profile-edit' }); },
  goCoupons() { wx.navigateTo({ url: '/pages/coupons/coupons?tab=unused' }); },
  goAdminCoupons() { wx.navigateTo({ url: '/pages/admin-coupons/admin-coupons' }); },
  goArtisanCoupons() { wx.navigateTo({ url: '/pages/artisan-coupons/artisan-coupons' }); },
  goMyShop() {
    const shop = this.data.myShop;
    if (!shop) { wx.showToast({ title: '店铺信息准备中', icon: 'none' }); return; }
    wx.navigateTo({ url: `/pages/shop/shop?sid=${shop.sid}` });
  },

  /* ---------- 顾客侧 ---------- */
  // 成为执瓷商家 → 进入入驻申请页（需登录）
  async applyShop() {
    if (!(await this.requireLogin('入驻开店需要先登录账号'))) return;
    wx.navigateTo({ url: '/pages/apply/apply' });
  },
  onAgreement() {
    wx.showModal({
      title: '执瓷三方平台协议',
      content: '执瓷为"顾客 — 商家（匠人）— 平台"三方平台：商家自主开店、自主发布与定价；平台提供认证审核、交易托管与售后仲裁。',
      showCancel: false, confirmColor: '#B06550'
    });
  },

  /* ---------- 匠人侧 ---------- */
  goShopManage() { wx.navigateTo({ url: '/pages/shopmanage/shopmanage' }); },
  goWorkManage() { wx.navigateTo({ url: '/pages/workmanage/workmanage' }); },
  goMessages() { wx.navigateTo({ url: '/pages/messages/messages' }); },
  goAnalytics() { wx.navigateTo({ url: '/pages/analytics/analytics' }); },

  /* ---------- 登录 / 注册 ---------- */
  goLogin() {
    wx.navigateTo({ url: '/pages/login/login' });
  },

  logout() {
    wx.showModal({
      title: '退出登录',
      content: '退出后需重新登录才能下单、领券与查看订单。确认退出？',
      confirmColor: '#C0392B',
      success: async (r) => {
        if (!r.confirm) return;
        await account.logout();
        await this.onShow();
        wx.showToast({ title: '已退出登录', icon: 'none' });
      }
    });
  },

  // 需要登录才能执行时的统一拦截（未登录 → 去登录页）
  async requireLogin(tip) {
    if (await account.isLogin()) return true;
    wx.showModal({
      title: '需要登录',
      content: tip || '该功能需要登录后使用',
      confirmText: '去登录',
      success: (r) => {
        if (r.confirm) this.goLogin();
      }
    });
    return false;
  },

  /* ---------- 管理员侧 ---------- */
  goFinance() { wx.navigateTo({ url: '/pages/finance/finance' }); },
  onAuditWorks() { wx.navigateTo({ url: '/pages/admin-products/admin-products' }); },
  onAuditApplications() { wx.navigateTo({ url: '/pages/admin-applications/admin-applications' }); },
  onAuditArtisans() {
    wx.showModal({
      title: '匠人认证未接入',
      content: '匠人认证审核需要独立的认证申请与审核接口，后端尚未提供，因此这里没有待审数量。作品审核与店铺审核已接真实数据。',
      showCancel: false, confirmColor: '#B06550'
    });
  },
  // 头部「审核」入口：作品 / 匠人 / 店铺资质三类待审汇总
  onAdminAuditCenter() {
    const a = this.data.admin;
    wx.showModal({
      title: '审核中心',
      content: '待审合计 ' + a.auditTotal + ' 项：作品 ' + a.pendingWorks + ' 件 · 待审店铺 ' +
        a.shops + ' 家。匠人认证审核尚未接入，不计入合计。',
      showCancel: false, confirmColor: '#B06550'
    });
  },
  onShopQualify() { wx.navigateTo({ url: '/pages/admin-shops/admin-shops' }); },
  onDispute() { wx.navigateTo({ url: '/pages/admin-dispute/admin-dispute' }); },
  onOrdersMonitor() { wx.navigateTo({ url: '/pages/admin-orders/admin-orders' }); },
  onCategoryConfig() { wx.navigateTo({ url: '/pages/admin-category/admin-category' }); },
  goAdminSettings() { wx.navigateTo({ url: '/pages/admin-settings/admin-settings' }); },
  goAdminAds() { wx.navigateTo({ url: '/pages/admin-ads/admin-ads' }); },
  goAdminBid() { wx.navigateTo({ url: '/pages/admin-bid/admin-bid' }); },
  onAdConfig() { wx.navigateTo({ url: '/pages/admin-ads/admin-ads' }); },
  onReport() { wx.navigateTo({ url: '/pages/analytics/analytics' }); },

  /* ---------- 管理员侧 · 售后与订单 ---------- */
  onAdminAftersale() {
    wx.navigateTo({ url: '/pages/admin-dispute/admin-dispute?tab=aftersale' });
  },
  onRefundReview() {
    wx.navigateTo({ url: '/pages/admin-dispute/admin-dispute?tab=refund' });
  },
  onLogisticsAbnormal() {
    wx.navigateTo({ url: '/pages/admin-orders/admin-orders?tab=abnormal' });
  },

  /* ---------- 管理员侧 · 后台消息 ---------- */
  goAdminMessages() {
    wx.showModal({
      title: '后台消息中心',
      content: '后台消息中心尚未接入：系统通知 / 商家消息 / 用户反馈需要站内信与推送服务，当前不展示任何未读数量，避免把占位数字当成真实待办。顾客与匠人的会话消息请到「消息」页查看。',
      showCancel: false, confirmColor: '#B06550'
    });
  },
  goAdminAnnounce() { wx.navigateTo({ url: '/pages/admin-announce/admin-announce' }); },
  goAdminOperations() { wx.navigateTo({ url: '/pages/admin-operations/admin-operations' }); }
});
