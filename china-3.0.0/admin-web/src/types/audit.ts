/**
 * 审计日志（管理端只读）类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/admin/vo/AdminAuditLogVO.java`
 * - `module/admin/dto/AuditLogQuery.java`
 * - `module/admin/controller/AdminAuditLogController.java`
 *
 * 注意：
 * - 只有一条 GET 读路由，**没有**改、删、导出接口；
 * - `beforeJson/afterJson` 是写入时已脱敏的文本，读侧原样返回，前端不再二次处理；
 * - `ip/ua` 当前写入方一律写空串（后端既有口径），页面按空值展示，不补造。
 */

export interface AdminAuditLogVO {
  id: number
  actorUserId: number | null
  /** 操作人对外编号；账号被物理删除时为 null */
  actorUserNo: string | null
  actorNickname: string | null
  /** 动作码，如 product.audit / user.disable */
  action: string
  /** 对象类型，如 product / shop / user_account */
  targetType: string | null
  /** 对象标识，如 P1001 / S000021 */
  targetId: string | null
  beforeJson: string | null
  afterJson: string | null
  ip: string | null
  ua: string | null
  createdAt: string | null
}

/**
 * GET /admin/audit-logs 查询参数。
 *
 * 命名按后端 `@RequestParam`：`target_type` / `target_id` / `actor_user_id` / `page_size` 均为蛇形；
 * `from` / `to` 接受 `yyyy-MM-dd`、`yyyy-MM-dd HH:mm[:ss]`、ISO 同形。
 */
export interface AdminAuditLogQuery {
  action?: string
  target_type?: string
  target_id?: string
  actor_user_id?: number
  from?: string
  to?: string
  page: number
  page_size: number
}
