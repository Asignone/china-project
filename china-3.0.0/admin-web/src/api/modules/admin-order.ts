/**
 * 后台订单 API。
 *
 * 事实来源：`module/admin/controller/AdminOrderController`。
 * 全部路径在 `/api/v1/admin/**` 下 → 后端 `ROLE_ADMIN` + step-up，
 * 前端不做权限判断，只按 40301/40302 的既有分流处理。
 */

import { httpGet, httpPost } from '@/api/http'
import type { PageResult } from '@/types/api'
import type {
  AdminOrderDetail,
  AdminOrderFlag,
  AdminOrderListItem,
  AdminOrderQuery,
  AdminOrderRisk,
  AdminOrderStats,
} from '@/types/order-admin'

export function fetchAdminOrders(
  params: AdminOrderQuery,
): Promise<PageResult<AdminOrderListItem>> {
  return httpGet<PageResult<AdminOrderListItem>, AdminOrderQuery>('/admin/orders', params)
}

export function fetchAdminOrderStats(): Promise<AdminOrderStats> {
  return httpGet<AdminOrderStats>('/admin/orders/stats')
}

export function fetchAdminOrderDetail(orderNo: string): Promise<AdminOrderDetail> {
  return httpGet<AdminOrderDetail>(`/admin/orders/${encodeURIComponent(orderNo)}`)
}

/** 人工打标（`flag_code` 白名单由后端校验，前端只提供可选值）。 */
export function addAdminOrderFlag(
  orderNo: string,
  flagCode: string,
): Promise<AdminOrderFlag> {
  return httpPost<AdminOrderFlag, { flag_code: string }>(
    `/admin/orders/${encodeURIComponent(orderNo)}/flags`,
    { flag_code: flagCode },
  )
}

export function clearAdminOrderFlag(
  orderNo: string,
  flagId: number,
): Promise<AdminOrderFlag> {
  return httpPost<AdminOrderFlag>(
    `/admin/orders/${encodeURIComponent(orderNo)}/flags/${flagId}/clear`,
  )
}

/** 风险等级与人工备注（一单一条，重复提交覆盖备注）。 */
export function updateAdminOrderRisk(
  orderNo: string,
  payload: { risk_level: 'low' | 'medium' | 'high'; note: string },
): Promise<AdminOrderRisk> {
  return httpPost<AdminOrderRisk, typeof payload>(
    `/admin/orders/${encodeURIComponent(orderNo)}/risk`,
    payload,
  )
}
