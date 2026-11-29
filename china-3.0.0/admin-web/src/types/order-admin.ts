/**
 * 后台订单类型。
 *
 * 事实来源：`module/admin/vo/AdminOrderListItemVO` / `AdminOrderDetailVO` / `AdminOrderStatsVO`。
 *
 * 约定：
 * - 金额后端是 `DECIMAL(12,2)` → JSON number，前端只展示不参与计算；
 * - `status` 是 7 个库值之一，`statusText` 只是展示副本，任何判断都用 `status`；
 * - 订单详情**没有**收件电话明文（后端不解密），页面也不请求。
 */

export type AdminOrderStatus =
  | 'unpaid'
  | 'paid'
  | 'shipped'
  | 'completed'
  | 'cancelled'
  | 'refunding'
  | 'closed'

export interface AdminOrderListItem {
  orderNo: string
  status: AdminOrderStatus
  statusText: string
  buyerUserId: number
  buyerUserNo: string
  buyerNickname: string
  shopNames: string
  itemCount: number
  goodsAmount: number
  couponDiscountAmount: number
  shippingFee: number
  payableAmount: number
  paidAmount: number
  refundedAmount: number
  payExpireAt: string | null
  createdAt: string | null
  paidAt: string | null
  completedAt: string | null
  cancelledAt: string | null
  openFlagCount: number
  openAftersaleCount: number
  overdue: boolean
}

export interface AdminOrderItem {
  id: number
  shopOrderId: number
  productId: number
  productNo: string
  title: string
  cover: string
  shopName: string
  unitPrice: number
  quantity: number
  lineAmount: number
}

export interface AdminOrderShopOrder {
  id: number
  shopOrderNo: string
  shopId: number
  shopName: string
  status: string
  goodsAmount: number
  discountAmount: number
  shippingFee: number
  payableAmount: number
  settleStatus: string
  trackingNo: string | null
  carrierName: string | null
  shippedAt: string | null
  completedAt: string | null
  createdAt: string | null
}

export interface AdminOrderLog {
  id: number
  fromStatus: string
  toStatus: string
  actorType: string
  actorId: number | null
  note: string
  createdAt: string | null
}

export interface AdminOrderFlag {
  id: number
  flagCode: string
  source: string
  createdAt: string | null
  clearedAt: string | null
}

export interface AdminOrderRisk {
  riskLevel: 'low' | 'medium' | 'high'
  manualNote: string
  handledBy: number | null
  handledAt: string | null
  updatedAt: string | null
}

export interface AdminOrderAftersale {
  aftersaleNo: string
  type: string
  status: string
  requestedAmount: number
  approvedAmount: number | null
  createdAt: string | null
  resolvedAt: string | null
}

export interface AdminOrderPayment {
  id: number
  provider: string
  providerTransactionNo: string | null
  amount: number
  status: string
  paidAt: string | null
  createdAt: string | null
}

export interface AdminOrderRefund {
  id: number
  amount: number
  status: string
  reason: string
  refundedAt: string | null
  createdAt: string | null
}

export interface AdminOrderDetail {
  orderNo: string
  status: AdminOrderStatus
  statusText: string
  buyerUserId: number
  buyerUserNo: string
  buyerNickname: string
  itemCount: number
  goodsAmount: number
  couponDiscountAmount: number
  shippingFee: number
  payableAmount: number
  paidAmount: number
  refundedAmount: number
  buyerNote: string
  receiverName: string
  receiverProvince: string
  receiverCity: string
  receiverDistrict: string
  receiverDetail: string
  payExpireAt: string | null
  createdAt: string | null
  paidAt: string | null
  completedAt: string | null
  cancelledAt: string | null
  overdue: boolean
  items: AdminOrderItem[]
  shopOrders: AdminOrderShopOrder[]
  logs: AdminOrderLog[]
  flags: AdminOrderFlag[]
  risk: AdminOrderRisk | null
  aftersales: AdminOrderAftersale[]
  payments: AdminOrderPayment[]
  refunds: AdminOrderRefund[]
}

export interface AdminOrderStats {
  total: number
  byStatus: Record<string, number>
  todayCreated: number
  todayPaidAmount: number
  overdueUnpaid: number
  openAftersale: number
  openFlags: number
}

export interface AdminOrderQuery {
  page: number
  page_size: number
  status?: string
  keyword?: string
  shop_id?: number
  from?: string
  to?: string
  risk_only?: boolean
}
