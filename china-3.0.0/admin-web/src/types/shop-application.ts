/**
 * 匠人入驻申请（管理端）类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/admin/vo/AdminShopApplicationVO.java`
 * - `module/admin/dto/ApplicationAuditQuery.java`
 * - `module/admin/controller/AdminShopApplicationController.java`
 *
 * 注意：
 * - `contactPhone` 只出掩码，前端不做也无法做还原；
 * - 后端 `status` 缺省为 `pending`（审核台默认只看待办），显式传空串才表示"全部"；
 * - **没有单条详情接口**，本页展示的字段全部来自列表 VO，不额外造假接口。
 */

/** 申请状态（后端唯一取值域）。 */
export type ShopApplicationStatus = 'pending' | 'approved' | 'rejected' | 'withdrawn'

/** 入驻申请 · 审核台列表项。 */
export interface AdminShopApplicationVO {
  applyNo: string
  applicantUserId: number | null
  /** 申请人对外编号（U / T 开头） */
  applicantUserNo: string | null
  applicantNickname: string | null
  /** personal / company */
  entityType: string | null
  shopName: string
  contactName: string | null
  /** 已脱敏，如 138****0001 */
  contactPhone: string | null
  /** 企业主体才有；个人主体为空串 */
  licenseNo: string | null
  intro: string | null
  status: ShopApplicationStatus | string
  /** LocalDateTime 序列化为 ISO 字符串 */
  submittedAt: string | null
  decidedAt: string | null
  reviewNote: string | null
  /** 审批人账号 id；未审批为 null */
  reviewerUserId: number | null
}

/**
 * GET /admin/shops/applications 查询参数。
 *
 * - `page` / `page_size` 蛇形；
 * - `status`：传 `undefined` 由后端默认 pending；传 `''` 表示全部。
 */
export interface AdminShopApplicationQuery {
  status?: string
  keyword?: string
  page: number
  page_size: number
}
