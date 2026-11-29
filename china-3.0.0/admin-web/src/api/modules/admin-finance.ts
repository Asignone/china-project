/**
 * 财务与结算 API（只读）。
 *
 * 事实来源：`AdminFinanceController`（`/admin/finance/**`）。
 * 后端没有写路由，前端也不提供任何"打款 / 标记结算"按钮。
 */

import { httpGet } from '@/api/http'
import type { PageResult } from '@/types/api'
import type {
  FinanceOverview,
  LedgerEntry,
  LedgerQuery,
  SettlementDetail,
  SettlementQuery,
  SettlementRecord,
} from '@/types/finance'

export function fetchFinanceOverview(): Promise<FinanceOverview> {
  return httpGet<FinanceOverview>('/admin/finance/overview')
}

export function fetchSettlements(
  params: SettlementQuery,
): Promise<PageResult<SettlementRecord>> {
  return httpGet<PageResult<SettlementRecord>, SettlementQuery>(
    '/admin/finance/settlements',
    params,
  )
}

export function fetchSettlementDetail(settlementNo: string): Promise<SettlementDetail> {
  return httpGet<SettlementDetail>(
    `/admin/finance/settlements/${encodeURIComponent(settlementNo)}`,
  )
}

export function fetchLedger(params: LedgerQuery): Promise<PageResult<LedgerEntry>> {
  return httpGet<PageResult<LedgerEntry>, LedgerQuery>('/admin/finance/ledger', params)
}
