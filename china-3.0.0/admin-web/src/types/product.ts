/**
 * 平台作品审核类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/product/vo/ProductManageVO.java`
 * - `module/admin/controller/AdminProductAuditController.java`
 * - `module/admin/dto/ProductAuditQuery.java`
 *
 * 只声明 W0 只读列表实际消费的字段；未使用的字段不臆造。
 * 金额字段为 BigDecimal，Jackson 序列化为 JSON number，这里用 number | null 承接。
 */

/** 作品状态码（后端 ALL_STATUS 全集）。 */
export type ProductStatus = 'draft' | 'pending' | 'on_sale' | 'off_shelf' | 'rejected'

/** 库存模式：现货 / 定制。 */
export type StockMode = 'spot' | 'custom'

/** 管理端作品视图（ProductManageVO 的列表相关子集）。 */
export interface ProductManageVO {
  id: number
  productNo: string
  shopId: number | null
  /** 店铺对外编号 */
  sid: string | null
  shopName: string | null
  title: string
  price: number | null
  originalPrice: number | null
  stockMode: StockMode | string | null
  inventory: number | null
  salesCount: number | null
  status: ProductStatus | string
  /** 后端已给中文文案，前端不自行翻译状态 */
  statusText: string | null
  /** 驳回原因，未驳回过为空串 */
  rejectReason: string | null
  /** yyyy-MM-dd HH:mm，从未提审为 null */
  submittedAt: string | null
  /** yyyy-MM-dd HH:mm */
  updatedAt: string | null
  createdAt: string | null
  /** 封面渲染地址 */
  cover: string | null
}

/**
 * GET /admin/products 查询参数。
 *
 * 命名严格按后端 `@RequestParam`：
 * - `page` / `page_size`（蛇形）；
 * - `shopId`（驼峰）；
 * - `status` / `keyword`。
 * 空值不传（后端把空串当"不限"，但传 undefined 更清晰）。
 */
export interface AdminProductQuery {
  status?: string
  keyword?: string
  shopId?: number
  page: number
  page_size: number
}

/** 视频媒体（ProductManageVO.Video）。 */
export interface ProductVideo {
  key: string | null
  url: string | null
  posterKey: string | null
  posterUrl: string | null
  durationSeconds: number | null
  /** mm:ss */
  duration: string | null
}

/** 材质属性（ProductManageVO.Material）。 */
export interface ProductMaterial {
  body: string | null
  firing: string | null
  surface: string | null
  pigment: string | null
}

/** 一条审核流水（ProductManageVO.AuditLog）。 */
export interface ProductAuditLog {
  /** 操作人账号 id（字符串，后端已转 String） */
  actorUserId: string | null
  fromStatus: string | null
  toStatus: string | null
  /** 流转文案：提交平台审核 / 审核通过 / 审核驳回 … */
  note: string | null
  /** yyyy-MM-dd HH:mm */
  createdAt: string | null
}

/**
 * 作品详情（`GET /admin/products/{id}`，仅平台审核详情填充 auditLogs）。
 *
 * 媒体字段成对返回：`cover/coverKey`、`gallery/galleryKeys`、`introImgs/introKeys`，
 * 前端只读展示用 url，key 不展示（写回属下一阶段写操作的范围）。
 */
export interface ProductManageDetail extends ProductManageVO {
  description: string | null
  scene: string | null
  sceneName: string | null
  craft: string | null
  craftName: string | null
  craftSub: string | null
  region: string | null
  regionName: string | null
  sizeNote: string | null
  coverKey: string | null
  gallery: string[] | null
  introImgs: string[] | null
  video: ProductVideo | null
  vessels: string[] | null
  tags: string[] | null
  /** 属性键值（后端 key 为中文名，前端原样展示） */
  spec: Record<string, string> | null
  material: ProductMaterial | null
  publishedAt: string | null
  /** 审核流转历史；列表接口不返回该字段 */
  auditLogs: ProductAuditLog[] | null
}
