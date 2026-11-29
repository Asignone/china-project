/**
 * 公告管理（管理端只读）。
 *
 * 事实来源：`AdminAnnouncementController`
 * - `GET /admin/announcements`：参数 `status` / `type` / `audienceScope` / `keyword` / `page` / `pageSize`；
 * - `GET /admin/announcements/{id}`：详情（含正文）；
 *
 * 未接入：新建 / 编辑 / 删除 / 发布 / 下架 / 转草稿（全部是写操作，本阶段禁止）。
 * 注意：本模块分页参数是 **`pageSize` 驼峰**，与账号模块的 `page_size` 不同，不能统一。
 */

import { httpDelete, httpGet, httpPatch, httpPost } from '@/api/http'
import type {
  AdminAnnouncementQuery,
  AnnouncementPageVO,
  AnnouncementVO,
} from '@/types/announcement'

export function fetchAdminAnnouncements(
  params: AdminAnnouncementQuery,
): Promise<AnnouncementPageVO> {
  return httpGet<AnnouncementPageVO, AdminAnnouncementQuery>('/admin/announcements', params)
}

export function fetchAdminAnnouncementDetail(id: number): Promise<AnnouncementVO> {
  return httpGet<AnnouncementVO>(`/admin/announcements/${id}`)
}

/* ============================================================
 * 写操作（W6-1，共 6 条）
 * ============================================================ */

/** 新建/编辑请求体（后端 `AnnouncementSaveRequest`）。 */
export interface AdminAnnouncementSavePayload {
  title: string
  content: string
  type: 'notice' | 'rule' | 'activity' | 'maintenance'
  audienceScope: 'all' | 'customer' | 'artisan'
  isTop?: boolean
  /** 定时发布时间（`yyyy-MM-dd HH:mm:ss`）；不传 = 立即按状态处理 */
  scheduledAt?: string | null
}

/** `POST /admin/announcements`：新建（draft 或 scheduled）。 */
export function createAdminAnnouncement(payload: AdminAnnouncementSavePayload): Promise<AnnouncementVO> {
  return httpPost<AnnouncementVO, AdminAnnouncementSavePayload>('/admin/announcements', payload)
}

/** `PATCH /admin/announcements/{id}`：编辑（published 不可直接改，需先下架）。 */
export function updateAdminAnnouncement(
  id: number,
  payload: AdminAnnouncementSavePayload,
): Promise<AnnouncementVO> {
  return httpPatch<AnnouncementVO, AdminAnnouncementSavePayload>(`/admin/announcements/${id}`, payload)
}

/** `DELETE /admin/announcements/{id}`：仅 draft / withdrawn 可删（物理删除）。 */
export function deleteAdminAnnouncement(id: number): Promise<Record<string, unknown>> {
  return httpDelete<Record<string, unknown>>(`/admin/announcements/${id}`)
}

/** `POST /admin/announcements/{id}/publish`：发布（draft/scheduled → published）。 */
export function publishAdminAnnouncement(id: number): Promise<AnnouncementVO> {
  return httpPost<AnnouncementVO>(`/admin/announcements/${id}/publish`)
}

/** `POST /admin/announcements/{id}/withdraw`：下架（published/scheduled → withdrawn）。 */
export function withdrawAdminAnnouncement(id: number): Promise<AnnouncementVO> {
  return httpPost<AnnouncementVO>(`/admin/announcements/${id}/withdraw`)
}

/** `POST /admin/announcements/{id}/restore`：转回草稿（withdrawn → draft）。 */
export function restoreAdminAnnouncement(id: number): Promise<AnnouncementVO> {
  return httpPost<AnnouncementVO>(`/admin/announcements/${id}/restore`)
}
