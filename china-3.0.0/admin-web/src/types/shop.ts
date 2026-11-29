/**
 * 店铺与资质（管理端）类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/admin/vo/AdminShopVO.java`
 * - `module/admin/dto/ShopAuditQuery.java`
 * - `module/admin/vo/AdminQualificationVO.java`
 * - `module/admin/controller/AdminShopAuditController.java`
 *
 * 说明：
 * - 店铺**没有单条详情接口**，只有列表 `GET /admin/shops` 与资质 `GET /admin/shops/{id}/qualifications`；
 *   因此「店铺详情」在本阶段只展示列表行已有字段 + 资质文件，不伪造基本信息接口。
 * - `statusText / documentTypeText / reviewStatusText` 均由后端给出，前端不自行翻译。
 */

/** 店铺状态（后端唯一取值域）。 */
export type ShopStatus = 'pending' | 'active' | 'suspended' | 'closed'

/** 店铺审核台列表项。 */
export interface AdminShopVO {
  id: number
  shopNo: string
  name: string
  /** personal / company */
  entityType: string | null
  status: ShopStatus | string
  statusText: string | null
  levelCode: string | null
  city: string | null
  foundedYear: number | null
  /** true = 开发测试店（不进 C 端展示与统计） */
  isTest: boolean | null
  ownerUserId: number | null
  ownerUserNo: string | null
  ownerNickname: string | null
  /** 未软删作品数 */
  productCount: number | null
  /** 待审资质文件数 */
  pendingQualifications: number | null
  createdAt: string | null
}

/**
 * GET /admin/shops 查询参数。
 *
 * - `page` / `page_size` 蛇形；
 * - `is_test` 蛇形布尔：true 只看测试店，false 只看正式店，不传 = 不限。
 */
export interface ShopAuditQuery {
  status?: string
  keyword?: string
  is_test?: boolean
  page: number
  page_size: number
}

/** 资质审核结论（后端唯一取值域）。 */
export type QualificationReviewStatus = 'pending' | 'passed' | 'rejected'

/** 店铺资质文件（`GET /admin/shops/{shopId}/qualifications`，不分页）。 */
export interface AdminQualificationVO {
  id: number
  shopId: number
  /** license / artisan_cert / trademark / other */
  documentType: string
  documentTypeText: string | null
  objectKey: string | null
  /** 后端已解析为可访问地址；脏数据为空串 */
  documentUrl: string | null
  documentNo: string | null
  /** LocalDate，yyyy-MM-dd */
  validUntil: string | null
  expired: boolean | null
  /** 90 天内到期（用于高亮，不改变审核结论） */
  expiringSoon: boolean | null
  reviewStatus: QualificationReviewStatus | string
  reviewStatusText: string | null
  reviewedBy: number | null
  reviewedAt: string | null
  reviewNote: string | null
  createdAt: string | null
}
