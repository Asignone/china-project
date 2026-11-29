import type { RouteRecordRaw } from 'vue-router'

import AdminLayout from '@/layouts/AdminLayout.vue'

/**
 * 静态路由表 = 菜单唯一事实来源。
 *
 * 分组按平台管理人员的实际工作流组织（W4-1）：
 * 工作概览 → 业务管理 → 内容运营 → 平台管理。
 *
 * 边界：
 * - 菜单过滤只影响"看得见什么"，权限由后端 `hasRole("ADMIN")` + `AdminStepUpInterceptor` 兜底；
 * - 详情页不进菜单，用 `meta.activeMenu` 高亮所属列表，用 `meta.parent` 生成面包屑层级；
 * - 不虚构岗位 RBAC / 权限码 / 菜单管理：后端只有 `user_role` 一张表。
 */
export const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { title: '登录', public: true },
  },
  {
    path: '/forbidden',
    name: 'forbidden',
    component: () => import('@/views/forbidden/ForbiddenView.vue'),
    meta: { title: '无权限', public: true },
  },
  {
    path: '/',
    component: AdminLayout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/dashboard/DashboardView.vue'),
        meta: { title: '工作台', menu: true, roles: ['admin'], group: 'overview' },
      },
      {
        path: 'orders',
        name: 'orders',
        component: () => import('@/views/order/OrderListView.vue'),
        meta: { title: '订单管理', menu: true, roles: ['admin'], group: 'trade', requiresStepUp: true },
      },
      {
        // 不进菜单：从列表行进入；真实接口 GET /admin/orders/{no}
        path: 'orders/:no',
        name: 'order-detail',
        component: () => import('@/views/order/OrderDetailView.vue'),
        meta: {
          title: '订单详情',
          roles: ['admin'],
          group: 'trade',
          requiresStepUp: true,
          activeMenu: '/orders',
          parent: { name: 'orders', title: '订单管理' },
        },
      },
      {
        path: 'aftersales',
        name: 'aftersales',
        component: () => import('@/views/aftersale/AftersaleListView.vue'),
        meta: {
          title: '售后管理',
          menu: true,
          roles: ['admin'],
          group: 'trade',
          requiresStepUp: true,
        },
      },
      {
        path: 'disputes',
        name: 'disputes',
        component: () => import('@/views/dispute/DisputeListView.vue'),
        meta: {
          title: '争议仲裁',
          menu: true,
          roles: ['admin'],
          group: 'trade',
          requiresStepUp: true,
        },
      },
      {
        path: 'products/audit',
        name: 'product-audit',
        component: () => import('@/views/product-audit/ProductAuditListView.vue'),
        meta: {
          title: '作品管理与审核',
          menu: true,
          roles: ['admin'],
          group: 'business',
          requiresStepUp: true,
        },
      },
      {
        // 不进菜单：详情由列表行进入；真实接口 GET /admin/products/{id}
        path: 'products/audit/:id',
        name: 'product-audit-detail',
        component: () => import('@/views/product-audit/ProductAuditDetailView.vue'),
        meta: {
          title: '作品详情',
          roles: ['admin'],
          group: 'business',
          requiresStepUp: true,
          activeMenu: '/products/audit',
          parent: { name: 'product-audit', title: '作品管理与审核' },
        },
      },
      {
        path: 'shop-applications',
        name: 'shop-applications',
        component: () => import('@/views/shop-application/ShopApplicationListView.vue'),
        meta: {
          title: '匠人入驻管理',
          menu: true,
          roles: ['admin'],
          group: 'business',
          requiresStepUp: true,
        },
      },
      {
        path: 'shops',
        name: 'shops',
        component: () => import('@/views/shop/ShopListView.vue'),
        meta: {
          title: '店铺管理',
          menu: true,
          roles: ['admin'],
          group: 'business',
          requiresStepUp: true,
        },
      },
      {
        path: 'accounts',
        name: 'accounts',
        component: () => import('@/views/account/AccountListView.vue'),
        meta: {
          title: '账号管理',
          menu: true,
          roles: ['admin'],
          group: 'business',
          requiresStepUp: true,
        },
      },
      {
        path: 'ops/categories',
        name: 'ops-categories',
        component: () => import('@/views/ops/CategoryListView.vue'),
        meta: {
          title: '商品类目',
          menu: true,
          roles: ['admin'],
          group: 'business',
          requiresStepUp: true,
        },
      },
      {
        path: 'ops/ads',
        name: 'ops-ads',
        component: () => import('@/views/ops/AdManagementView.vue'),
        meta: {
          title: '广告与竞价',
          menu: true,
          roles: ['admin'],
          group: 'content',
          requiresStepUp: true,
        },
      },
      {
        path: 'ops/coupons',
        name: 'ops-coupons',
        component: () => import('@/views/coupon/CouponTemplateListView.vue'),
        meta: {
          title: '优惠券',
          menu: true,
          roles: ['admin'],
          group: 'content',
          requiresStepUp: true,
        },
      },
      {
        path: 'finance',
        name: 'finance',
        component: () => import('@/views/finance/FinanceView.vue'),
        meta: {
          title: '财务结算',
          menu: true,
          roles: ['admin'],
          group: 'platform',
          requiresStepUp: true,
        },
      },
      {
        path: 'announcements',
        name: 'announcements',
        component: () => import('@/views/announcement/AnnouncementListView.vue'),
        meta: {
          title: '公告管理',
          menu: true,
          roles: ['admin'],
          group: 'content',
          requiresStepUp: true,
        },
      },
      {
        path: 'activities',
        name: 'activities',
        component: () => import('@/views/activity/ActivityListView.vue'),
        meta: {
          title: '运营活动',
          menu: true,
          roles: ['admin'],
          group: 'content',
          requiresStepUp: true,
        },
      },
      {
        path: 'settings',
        name: 'settings',
        component: () => import('@/views/setting/SettingView.vue'),
        meta: {
          title: '平台设置',
          menu: true,
          roles: ['admin'],
          group: 'platform',
          requiresStepUp: true,
        },
      },
      {
        path: 'audit-logs',
        name: 'audit-logs',
        component: () => import('@/views/audit/AuditLogListView.vue'),
        meta: {
          title: '审计日志',
          menu: true,
          roles: ['admin'],
          group: 'platform',
          requiresStepUp: true,
        },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/error/NotFoundView.vue'),
    meta: { title: '页面不存在', public: true },
  },
]

/** 分组顺序（侧边栏显示顺序，唯一来源）。 */
export const MENU_GROUPS = [
  { key: 'overview', title: '工作概览' },
  { key: 'trade', title: '交易与服务' },
  { key: 'business', title: '商家与商品' },
  { key: 'content', title: '内容运营' },
  { key: 'platform', title: '平台与财务' },
] as const

export interface MenuItem {
  path: string
  title: string
}

export interface MenuGroup {
  key: string
  title: string
  items: MenuItem[]
}

/** 按角色过滤并按分组归位的菜单。 */
export function buildMenuGroups(roles: readonly string[]): MenuGroup[] {
  const layoutRoute = routes.find((route) => route.path === '/')
  const children = layoutRoute?.children ?? []

  const visible = children
    .filter((child) => child.meta?.menu === true)
    .filter((child) => {
      const allowed = child.meta?.roles
      if (!allowed || allowed.length === 0) {
        return true
      }
      return allowed.some((role) => roles.includes(role))
    })
    .map((child) => ({
      path: child.path.startsWith('/') ? child.path : `/${child.path}`,
      title: child.meta?.title ?? '',
      group: child.meta?.group ?? 'business',
    }))

  return MENU_GROUPS.map((group) => ({
    key: group.key,
    title: group.title,
    items: visible
      .filter((item) => item.group === group.key)
      .map((item) => ({ path: item.path, title: item.title })),
  })).filter((group) => group.items.length > 0)
}
