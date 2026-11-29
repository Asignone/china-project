/**
 * 运营活动（管理端）类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/content/vo/ActivityVO.java`
 * - `module/content/vo/ActivityPageVO.java`
 * - `module/content/vo/ActivityApplicationVO.java`
 * - `module/content/vo/ActivityResultVO.java`
 * - `module/content/controller/AdminActivityController.java`
 *
 * 注意：
 * - 查询参数是 **`pageSize`（驼峰）**；
 * - 列表只带报名计数，`applications` / `result` 只有详情接口返回；
 * - `minDiscount` 是库语义（0.90 = 9 折），前端不做"折"换算以外的推算；
 * - 效果数据（GMV / 订单数 / 买家数）完全由后端回收接口写入，前端只展示，不计算。
 */

/** 活动状态（后端唯一取值域）。 */
export type ActivityStatus = 'draft' | 'enrolling' | 'online' | 'ended'

/** 活动类型（后端唯一取值域）。 */
export type ActivityType = 'discount' | 'new_arrival' | 'festival' | 'live'

export interface ActivityApplicationVO {
  id: number
  shopId: number | null
  shopName: string | null
  shopNo: string | null
  /** pending / approved / rejected */
  status: string
  worksCount: number | null
  /** 库语义：0.85 = 8.5 折，0 = 无额外让利 */
  discount: number | null
  reviewNote: string | null
  appliedAt: string | null
  reviewedAt: string | null
}

export interface ActivityResultVO {
  gmv: number | null
  orderCount: number | null
  buyerCount: number | null
  note: string | null
  collectedAt: string | null
}

export interface ActivityVO {
  id: number
  /** 活动编号（AC 开头） */
  activityNo: string
  title: string
  activityType: ActivityType | string
  description: string | null
  bannerKey: string | null
  startsAt: string | null
  endsAt: string | null
  status: ActivityStatus | string
  slots: number | null
  /** 最低让利，库语义（0.90 = 9 折） */
  minDiscount: number | null
  createdAt: string | null
  applicationCount: number | null
  approvedCount: number | null
  pendingCount: number | null
  /** 仅详情返回 */
  applications: ActivityApplicationVO[] | null
  /** 仅详情返回；未回收为 null */
  result: ActivityResultVO | null
}

/** 活动分页体（后端自定义，非 PageResult）。 */
export interface ActivityPageVO {
  list: ActivityVO[]
  total: number
  page: number
  pageSize: number
  /** 后端聚合 KPI，口径由后端决定；本页不展示 */
  stats: Record<string, unknown> | null
}

/** GET /admin/activities 查询参数：`page` / **`pageSize`（驼峰）**。 */
export interface AdminActivityQuery {
  status?: string
  keyword?: string
  page: number
  pageSize: number
}
