/**
 * 审计日志（管理端只读）。
 *
 * 事实来源：`AdminAuditLogController`
 * - `GET /admin/audit-logs`：参数 `action` / `target_type` / `target_id` / `actor_user_id` /
 *   `from` / `to` / `page` / `page_size`；
 *
 * 后端只有这一条读路由，没有写、删、清空、导出接口；本模块也只做查询。
 */

import { httpGet } from '@/api/http'
import type { PageResult } from '@/types/api'
import type { AdminAuditLogQuery, AdminAuditLogVO } from '@/types/audit'

export function fetchAdminAuditLogs(
  params: AdminAuditLogQuery,
): Promise<PageResult<AdminAuditLogVO>> {
  return httpGet<PageResult<AdminAuditLogVO>, AdminAuditLogQuery>('/admin/audit-logs', params)
}
