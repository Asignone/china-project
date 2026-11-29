/**
 * 平台作品审核接口。W0 接入列表，W2 补只读详情。
 *
 * 事实来源：`AdminProductAuditController`
 * - `GET /admin/products`：审核队列（跨店铺），参数 `status / keyword / shopId / page / page_size`；
 * - `GET /admin/products/{id}`：详情，额外返回媒体与 `auditLogs`；
 * - `POST /admin/products/{id}/audit` **未接入**（写操作不在本阶段范围）。
 */

import { httpGet, httpPost } from '@/api/http'
import type { PageResult } from '@/types/api'
import type { AdminProductQuery, ProductManageDetail, ProductManageVO } from '@/types/product'

/** 作品审核队列（分页）。 */
export function fetchAdminProductPage(
  params: AdminProductQuery,
): Promise<PageResult<ProductManageVO>> {
  return httpGet<PageResult<ProductManageVO>, AdminProductQuery>('/admin/products', params)
}

/** 作品详情（含媒体与审核历史）。不存在时后端返回 404/40401「作品不存在」。 */
export function fetchAdminProductDetail(id: number): Promise<ProductManageDetail> {
  return httpGet<ProductManageDetail>(`/admin/products/${id}`)
}

/* ============================================================
 * 写操作（W6-1）
 * ============================================================ */

/** 作品审核请求体。 */
export interface AdminProductAuditPayload {
  /** approve 通过（→ on_sale）/ reject 驳回（→ rejected） */
  decision: 'approve' | 'reject'
  note?: string
}

/**
 * `POST /api/v1/admin/products/{id}/audit`
 *
 * 后端：`AdminProductAuditController.audit` → `ProductAuditService`
 * 约束：只有 `pending` 可审；驳回必须给 note；行锁 + 源状态谓词，重复审核 409。
 * 通过后 `published_at` 置位，C 端立即可见。
 */
export function auditAdminProduct(
  id: number,
  payload: AdminProductAuditPayload,
): Promise<ProductManageDetail> {
  return httpPost<ProductManageDetail, AdminProductAuditPayload>(`/admin/products/${id}/audit`, payload)
}
