/**
 * 工作台统计 API。
 *
 * 事实来源：`AdminDashboardController`（`GET /api/v1/admin/dashboard`）。
 * 一条聚合查询返回四组计数，前端不做任何拼装。
 */

import { httpGet } from '@/api/http'
import type { DashboardStats } from '@/types/dashboard-admin'

export function fetchDashboardStats(): Promise<DashboardStats> {
  return httpGet<DashboardStats>('/admin/dashboard')
}
