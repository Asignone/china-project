/**
 * 运营活动（管理端只读）。
 *
 * 事实来源：`AdminActivityController`
 * - `GET /admin/activities`：参数 `status` / `keyword` / `page` / `pageSize`；
 * - `GET /admin/activities/{id}`：详情（含报名清单与效果数据）；
 *
 * 未接入：新建 / 编辑 / 删除 / 状态流转 / 代报名 / 报名审核 / 效果回收（全部是写操作）。
 * 效果数据（GMV / 订单 / 买家）只能由后端回收接口产生，前端不计算、不估算。
 */

import { httpDelete, httpGet, httpPatch, httpPost } from '@/api/http'
import type {
  ActivityApplicationVO,
  ActivityPageVO,
  ActivityResultVO,
  ActivityVO,
  AdminActivityQuery,
} from '@/types/activity'

export function fetchAdminActivities(params: AdminActivityQuery): Promise<ActivityPageVO> {
  return httpGet<ActivityPageVO, AdminActivityQuery>('/admin/activities', params)
}

export function fetchAdminActivityDetail(id: number): Promise<ActivityVO> {
  return httpGet<ActivityVO>(`/admin/activities/${id}`)
}

/* ============================================================
 * 写操作（W6-1，共 8 条）
 * ============================================================ */

/** 新建/编辑请求体（后端 `ActivitySaveRequest`）。 */
export interface AdminActivitySavePayload {
  title: string
  activityType: 'discount' | 'new_arrival' | 'festival' | 'live'
  description?: string
  bannerKey?: string
  /** `yyyy-MM-dd HH:mm:ss` */
  startsAt: string
  endsAt: string
  slots?: number
  minDiscount?: number
}

/** `POST /admin/activities`：新建（draft）。 */
export function createAdminActivity(payload: AdminActivitySavePayload): Promise<ActivityVO> {
  return httpPost<ActivityVO, AdminActivitySavePayload>('/admin/activities', payload)
}

/** `PATCH /admin/activities/{id}`：编辑（不改 status）。 */
export function updateAdminActivity(
  id: number,
  payload: AdminActivitySavePayload,
): Promise<ActivityVO> {
  return httpPatch<ActivityVO, AdminActivitySavePayload>(`/admin/activities/${id}`, payload)
}

/** `DELETE /admin/activities/{id}`：仅 draft / ended 可删（物理删除）。 */
export function deleteAdminActivity(id: number): Promise<Record<string, unknown>> {
  return httpDelete<Record<string, unknown>>(`/admin/activities/${id}`)
}

/** `POST /admin/activities/{id}/status`：状态流转（draft→enrolling→online→ended）。 */
export function updateAdminActivityStatus(
  id: number,
  status: 'draft' | 'enrolling' | 'online' | 'ended',
): Promise<ActivityVO> {
  return httpPost<ActivityVO, { status: string }>(`/admin/activities/${id}/status`, { status })
}

/** 代报名请求体（后端 `ActivityApplicationCreateRequest`）。 */
export interface AdminActivityApplicationPayload {
  shopId: number
  worksCount?: number
  discount?: number
}

/** `POST /admin/activities/{id}/applications`：平台代店铺报名（仅 enrolling）。 */
export function createAdminActivityApplication(
  id: number,
  payload: AdminActivityApplicationPayload,
): Promise<ActivityApplicationVO> {
  return httpPost<ActivityApplicationVO, AdminActivityApplicationPayload>(
    `/admin/activities/${id}/applications`,
    payload,
  )
}

/** 报名审核请求体。 */
export interface AdminActivityReviewPayload {
  decision: 'approved' | 'rejected'
  note?: string
}

/** `POST /admin/activities/{id}/applications/{appId}/review`：单条报名审核。 */
export function reviewAdminActivityApplication(
  id: number,
  appId: number,
  payload: AdminActivityReviewPayload,
): Promise<ActivityApplicationVO> {
  return httpPost<ActivityApplicationVO, AdminActivityReviewPayload>(
    `/admin/activities/${id}/applications/${appId}/review`,
    payload,
  )
}

/** 批量报名审核请求体（后端 `ApplicationReviewRequest`：`ids` 为目标报名 id 列表）。 */
export interface AdminActivityBatchReviewPayload {
  decision: 'approved' | 'rejected'
  note?: string
  ids: number[]
}

/** `POST /admin/activities/{id}/applications/batch-review`：返回实际处理条数。 */
export function batchReviewAdminActivityApplications(
  id: number,
  payload: AdminActivityBatchReviewPayload,
): Promise<{ affected?: number }> {
  return httpPost<{ affected?: number }, AdminActivityBatchReviewPayload>(
    `/admin/activities/${id}/applications/batch-review`,
    payload,
  )
}

/** 效果回收请求体（后端 `ActivityResultRequest`）。 */
export interface AdminActivityResultPayload {
  gmv?: number
  orderCount?: number
  buyerCount?: number
  note?: string
}

/** `POST /admin/activities/{id}/result`：回收效果并结束活动（仅 online 可回收）。 */
export function collectAdminActivityResult(
  id: number,
  payload: AdminActivityResultPayload,
): Promise<ActivityResultVO> {
  return httpPost<ActivityResultVO, AdminActivityResultPayload>(`/admin/activities/${id}/result`, payload)
}
