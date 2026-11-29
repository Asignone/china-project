/**
 * 平台设置（管理端只读）。
 *
 * 事实来源：`AdminSettingController`
 * - `GET /admin/settings`：快照（`values` 扁平 map + `items` 明细）；
 * - `GET /admin/settings/{key}/audit?limit=20`：单键变更历史（只读）；
 *
 * 未接入：`PATCH /admin/settings`（批量保存）、`POST /admin/settings/reset`（恢复默认）。
 * 参数键是后端 `SettingSchema` 的白名单，前端不能新增键、不能推断"某项已生效"。
 */

import { httpGet, httpPatch, httpPost } from '@/api/http'
import type { SettingAuditVO, SettingSnapshotVO } from '@/types/setting'

export function fetchAdminSettings(): Promise<SettingSnapshotVO> {
  return httpGet<SettingSnapshotVO>('/admin/settings')
}

/** 单键变更记录；`limit` 由后端夹取，默认 20。 */
export function fetchAdminSettingAudit(key: string, limit = 20): Promise<SettingAuditVO[]> {
  return httpGet<SettingAuditVO[], { limit: number }>(
    `/admin/settings/${encodeURIComponent(key)}/audit`,
    { limit },
  )
}

/* ============================================================
 * 写操作（W6-1，共 2 条）
 * ============================================================ */

/**
 * `PATCH /admin/settings`：批量保存。
 *
 * 后端：`AdminSettingController.update` → `PlatformSettingService`
 * 约束：键必须是 `SettingSchema` 白名单（28 键）；全量校验通过后同事务写入；
 * 越界值整体拒绝（400），不会"部分生效"。返回最新快照。
 */
export function updateAdminSettings(updates: Record<string, unknown>): Promise<SettingSnapshotVO> {
  return httpPatch<SettingSnapshotVO, { updates: Record<string, unknown> }>('/admin/settings', {
    updates,
  })
}

/**
 * `POST /admin/settings/reset`：恢复出厂默认（**高危**：一次性重置全部已落库键）。
 *
 * 审计级别 `best-effort`；前端必须二次确认。
 */
export function resetAdminSettings(): Promise<SettingSnapshotVO> {
  return httpPost<SettingSnapshotVO>('/admin/settings/reset')
}
