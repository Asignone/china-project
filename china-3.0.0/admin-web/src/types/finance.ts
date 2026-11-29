/**
 * 财务与结算类型。
 *
 * 事实来源：`module/admin/vo/AdminFinanceOverviewVO`、`AdminFinanceMapper`。
 *
 * 口径纪律：
 * - `trade` 是订单口径，`settlements` 是结算单口径，`ledger` 是流 water 口径，三者**不加总**；
 * - `payoutsAvailable` 当前恒 false，原因是资金动作未授权（退款/打款需支付接入 + 双人复核）。
 */

export interface FinanceTrade {
  totalOrderCount: number
  paidOrderCount: number
  completedOrderCount: number
  paidAmount: number
  refundedAmount: number
}

export interface FinanceSettlementSummary {
  count: number
  payableAmount: number
}

export interface FinanceLedgerSummary {
  inCount: number
  inAmount: number
  outCount: number
  outAmount: number
}

export interface FinanceOverview {
  trade: FinanceTrade
  settlements: Record<string, FinanceSettlementSummary>
  pendingSettleAmount: number
  ledger: FinanceLedgerSummary
  payoutsAvailable: boolean
  payoutsBlockedReason: string
}

export interface SettlementRecord {
  id: number
  settlementNo: string
  shopId: number
  shopName: string
  periodStart: string
  periodEnd: string
  grossAmount: number
  commissionAmount: number
  refundAmount: number
  payableAmount: number
  status: 'pending' | 'paid' | 'closed'
  paidAt: string | null
  createdAt: string | null
  itemCount: number
}

export interface SettlementItem {
  id: number
  orderId: number
  orderNo: string
  shopOrderNo: string
  amount: number
  commissionAmount: number
  refundAmount: number
  createdAt: string | null
}

export interface SettlementDetail {
  settlement: SettlementRecord
  items: SettlementItem[]
  payoutAvailable: boolean
  payoutBlockedReason: string
}

export interface LedgerEntry {
  id: number
  entryNo: string
  accountType: string
  direction: 'in' | 'out'
  amount: number
  sourceType: string
  sourceId: number | null
  occurredAt: string | null
}

export interface SettlementQuery {
  page: number
  page_size: number
  shop_id?: number
  status?: string
  period_from?: string
  period_to?: string
}

export interface LedgerQuery {
  page: number
  page_size: number
  account_type?: string
  direction?: string
  source_type?: string
  from?: string
  to?: string
}
