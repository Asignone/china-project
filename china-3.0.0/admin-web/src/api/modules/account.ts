/**
 * 账号管理。
 *
 * 事实来源：`AdminController`
 * - `GET /admin/accounts`：参数 `role` / `status` / `keyword` / `is_test` / `page` / `page_size`；
 * - `GET /admin/accounts/{id}`：单账号详情（W7 补口：店铺归属 + 业务计数）；
 * - `POST /admin/accounts/{id}/status`：禁用 / 启用。
 *
 * 后端不返回手机号与证件，详情里的地址只给**条数**；前端也不请求。
 */

import { httpGet, httpPost } from '@/api/http'
import type { PageResult } from '@/types/api'
import type { AdminAccountDetail, AdminAccountQuery, AdminAccountVO } from '@/types/account'

export function fetchAdminAccounts(
  params: AdminAccountQuery,
): Promise<PageResult<AdminAccountVO>> {
  return httpGet<PageResult<AdminAccountVO>, AdminAccountQuery>('/admin/accounts', params)
}

/** 单账号详情：店铺归属 + 订单/售后/评价/地址计数（不含 PII）。 */
export function fetchAdminAccountDetail(id: number): Promise<AdminAccountDetail> {
  return httpGet<AdminAccountDetail>(`/admin/accounts/${id}`)
}

/* ============================================================
 * 写操作（W6-1）
 * ============================================================ */

/** 账号启用/禁用请求体。 */
export interface AdminAccountStatusPayload {
  /** active 启用 / disabled 禁用（后端字段名是 status，不是 to） */
  status: 'active' | 'disabled'
  note?: string
}

/**
 * `POST /api/v1/admin/accounts/{id}/status`
 *
 * 后端：`AdminController.updateStatus` → `AdminAccountService`
 * 权限：`ADMIN` + step-up（`/admin/**` 天然覆盖）；不能禁用自己或其他管理员。
 * 禁用会撤销该账号全部 step-up 会话并 evict 账号状态缓存。
 */
export function updateAdminAccountStatus(
  id: number,
  payload: AdminAccountStatusPayload,
): Promise<AdminAccountVO> {
  return httpPost<AdminAccountVO, AdminAccountStatusPayload>(`/admin/accounts/${id}/status`, payload)
}
