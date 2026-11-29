/**
 * 店铺与资质（管理端只读）。
 *
 * 事实来源：`AdminShopAuditController`
 * - `GET  /admin/shops`                               店铺队列，参数 `status / keyword / is_test / page / page_size`；
 * - `GET  /admin/shops/{shopId}/qualifications`        资质文件（不分页，返回数组）；
 * - `POST /admin/shops/{shopId}/status` 与
 *   `POST /admin/shops/{shopId}/qualifications/{docId}/review` **未接入**（写操作不在本阶段范围）。
 */

import { httpGet, httpPost } from '@/api/http'
import type { PageResult } from '@/types/api'
import type { AdminQualificationVO, AdminShopVO, ShopAuditQuery } from '@/types/shop'

export function fetchAdminShopPage(params: ShopAuditQuery): Promise<PageResult<AdminShopVO>> {
  return httpGet<PageResult<AdminShopVO>, ShopAuditQuery>('/admin/shops', params)
}

/** 资质文件列表；后端返回裸数组，不是分页结构。 */
export function fetchAdminShopQualifications(shopId: number): Promise<AdminQualificationVO[]> {
  return httpGet<AdminQualificationVO[]>(`/admin/shops/${shopId}/qualifications`)
}

/* ============================================================
 * 写操作（W6-1）
 * ============================================================ */

/** 店铺状态变更请求体（注意：这里字段名是 `to`，与账号的 `status` 不同）。 */
export interface AdminShopStatusPayload {
  /** active 恢复 / suspended 暂停 */
  to: 'active' | 'suspended'
  note?: string
}

/**
 * `POST /api/v1/admin/shops/{shopId}/status`
 *
 * 后端：`AdminShopAuditController.changeStatus` → `ShopAuditService`
 * 约束：`pending → active`、`active ⇄ suspended`；`closed` 未开放（400）；写 `shop_audit_log` + 审计。
 */
export function updateAdminShopStatus(
  shopId: number,
  payload: AdminShopStatusPayload,
): Promise<AdminShopVO> {
  return httpPost<AdminShopVO, AdminShopStatusPayload>(`/admin/shops/${shopId}/status`, payload)
}

/** 资质审核请求体。 */
export interface AdminQualificationReviewPayload {
  /** passed 通过 / rejected 驳回（驳回必须给 note） */
  decision: 'passed' | 'rejected'
  note?: string
}

/**
 * `POST /api/v1/admin/shops/{shopId}/qualifications/{docId}/review`
 *
 * 后端：`AdminShopAuditController.reviewQualification` → `ShopAuditService`
 * 约束：docId 必须属于该店铺（否则 404）；只有 `pending` 可审；重复审核 409。
 * 返回体中的 `reviewedAt` 为库中写入值（W6-0.3 已修）。
 */
export function reviewAdminShopQualification(
  shopId: number,
  docId: number,
  payload: AdminQualificationReviewPayload,
): Promise<AdminQualificationVO> {
  return httpPost<AdminQualificationVO, AdminQualificationReviewPayload>(
    `/admin/shops/${shopId}/qualifications/${docId}/review`,
    payload,
  )
}
