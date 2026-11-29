/**
 * 公告管理（管理端）类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/content/vo/AnnouncementVO.java`
 * - `module/content/vo/AnnouncementPageVO.java`
 * - `module/content/controller/AdminAnnouncementController.java`
 *
 * 关键差异：公告列表的查询参数是 **`pageSize`（驼峰）**，返回体是
 * `AnnouncementPageVO`（含 `stats`），**不是**通用 `PageResult`。两边不能想当然互换。
 */

/** 公告状态（后端唯一取值域）。 */
export type AnnouncementStatus = 'draft' | 'scheduled' | 'published' | 'withdrawn'

/** 公告类型（后端唯一取值域）。 */
export type AnnouncementType = 'notice' | 'rule' | 'activity' | 'maintenance'

/** 投放定向（后端唯一取值域）。 */
export type AnnouncementScope = 'all' | 'customer' | 'artisan'

export interface AnnouncementVO {
  id: number
  title: string
  /** 正文；详情接口才有值 */
  content: string | null
  type: AnnouncementType | string
  audienceScope: AnnouncementScope | string
  isTop: boolean | null
  status: AnnouncementStatus | string
  scheduledAt: string | null
  publishedAt: string | null
  withdrawnAt: string | null
  createdAt: string | null
  /** 已读数（来自 announcement_read 聚合） */
  readCount: number | null
}

/** 公告分页体（后端自定义，非 PageResult）。 */
export interface AnnouncementPageVO {
  list: AnnouncementVO[]
  total: number
  page: number
  pageSize: number
  /** 后端聚合的 KPI（口径由后端决定，本页不展示，避免与筛选后的 total 混淆） */
  stats: Record<string, unknown> | null
}

/** GET /admin/announcements 查询参数：`page` / **`pageSize`（驼峰）**。 */
export interface AdminAnnouncementQuery {
  status?: string
  type?: string
  audienceScope?: string
  keyword?: string
  page: number
  pageSize: number
}
