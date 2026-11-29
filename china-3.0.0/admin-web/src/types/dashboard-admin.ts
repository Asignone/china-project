/**
 * 工作台 / 后台统计类型。
 *
 * 事实来源：`module/admin/vo/AdminDashboardVO`。
 * 只有计数与已存在的金额，没有趋势/增长率——库中无历史快照，反推即为编造。
 * API 调用在 `api/modules/admin-dashboard.ts`。
 */

export interface DashboardAccounts {
  total: number
  active: number
  today: number
  artisans: number
}

export interface DashboardShops {
  total: number
  active: number
}

export interface DashboardTodo {
  applicationsPending: number
  qualificationsPending: number
  productsPending: number
  ordersUnpaid: number
  ordersOverdue: number
  aftersalesOpen: number
  disputesOpen: number
  riskFlagsOpen: number
}

export interface DashboardTrade {
  ordersPaid: number
  ordersShipped: number
  ordersToday: number
  paidToday: number
  productsOnSale: number
}

export interface DashboardStats {
  accounts: DashboardAccounts
  shops: DashboardShops
  todo: DashboardTodo
  trade: DashboardTrade
}
