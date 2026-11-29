/**
 * 账号管理（管理端）类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/admin/vo/AdminAccountVO.java`
 * - `module/admin/dto/AccountQuery.java`
 * - `module/admin/controller/AdminController.java`
 *
 * 注意：
 * - 后端**不返回手机号/证件**（PII 不出列表），前端也不展示、不请求；
 * - `roles` 是角色码数组（admin / artisan / customer），一个账号可同时有多个角色，
 *   不能只取第一个当"主角色"；
 * - **只有列表接口，没有单条详情接口**，因此本页不做详情抽屉。
 */

/** 账号状态：active / disabled（注销账号不进列表）。 */
export type AccountStatus = 'active' | 'disabled'

/** 角色码（后端 user_role.role_code 的三值）。 */
export type AccountRole = 'admin' | 'artisan' | 'customer'

export interface AdminAccountVO {
  id: number
  /** 对外用户编号（U / T 开头） */
  userNo: string
  nickname: string | null
  status: AccountStatus | string
  /** 后端已给文案 */
  statusText: string | null
  /** true = 开发测试账号 */
  isTest: boolean | null
  /** 该账号拥有的全部角色码 */
  roles: string[] | null
  /** 作为店主的店铺数（未软删） */
  shopCount: number | null
  lastLoginAt: string | null
  createdAt: string | null
}

/**
 * GET /admin/accounts 查询参数。
 *
 * 命名严格按后端 `@RequestParam`：`page` / **`page_size`（蛇形）** / **`is_test`（蛇形）**，
 * `role` / `status` / `keyword` 为普通参数。与公告/活动接口的 `pageSize` 驼峰**不一致**，
 * 两边都必须照实传，不能统一。
 */
export interface AdminAccountQuery {
  role?: string
  status?: string
  keyword?: string
  is_test?: boolean
  page: number
  page_size: number
}

/** 该账号作为店主的店铺（`AdminAccountDetailVO.ShopVO`）。 */
export interface AdminAccountShop {
  id: number
  shopNo: string
  name: string
  status: string
  levelCode: string
}

/**
 * GET /admin/accounts/{id} 响应（用户详情）。
 *
 * 业务计数全部来自真实表（orders / aftersale_request / product_review / user_address），
 * 地址只给条数、不给明细——后台做账号治理，不查人。
 */
export interface AdminAccountDetail {
  id: number
  userNo: string
  nickname: string
  status: string
  statusText: string
  isTest: boolean
  roles: string[]
  lastLoginAt: string | null
  createdAt: string | null
  shops: AdminAccountShop[]
  shopCount: number
  orderCount: number
  aftersaleCount: number
  reviewCount: number
  addressCount: number
}
