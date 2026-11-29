/**
 * 匠人入驻申请（管理端）。
 *
 * 事实来源：`AdminShopApplicationController`
 * - `GET  /admin/shops/applications`：审核队列，参数 `status / keyword / page / page_size`；
 * - `POST /admin/shops/applications/{no}/decide`：审批，`decision` 只接受 **approved / rejected**。
 *
 * `status` 语义：不传 = 后端默认 `pending`；传空串 = 全部。
 */

import { httpGet, httpPost } from '@/api/http'
import type { PageResult } from '@/types/api'
import type { AdminShopApplicationQuery, AdminShopApplicationVO } from '@/types/shop-application'

export function fetchAdminShopApplicationPage(
  params: AdminShopApplicationQuery,
): Promise<PageResult<AdminShopApplicationVO>> {
  return httpGet<PageResult<AdminShopApplicationVO>, AdminShopApplicationQuery>(
    '/admin/shops/applications',
    params,
  )
}

/* ============================================================
 * 写操作（W6-1）
 * ============================================================ */

/** 入驻审批请求体。 */
export interface AdminShopApplicationDecidePayload {
  /**
   * 通过 / 驳回。
   *
   * **取值必须是 `approved` / `rejected`**（后端 `ShopApplicationDecideRequest.isApprove()` 按
   * 这两个字符串判定，传 `approve` / `reject` 会被服务层拒绝：`decision 只能是 approved 或 rejected`）。
   * 这与页面上的按钮语义不同名，是本模块唯一容易写错的地方，因此类型上直接限定死。
   */
  decision: 'approved' | 'rejected'
  note?: string
}

/**
 * `POST /api/v1/admin/shops/applications/{no}/decide`
 *
 * 后端：`AdminShopApplicationController.decide` → `ShopApplicationDecideService`
 * 约束：只有 `pending` 可审；approve 在同一事务内建店、写 owner、授予 artisan 并写审计。
 */
export function decideAdminShopApplication(
  no: string,
  payload: AdminShopApplicationDecidePayload,
): Promise<AdminShopApplicationVO> {
  return httpPost<AdminShopApplicationVO, AdminShopApplicationDecidePayload>(
    `/admin/shops/applications/${encodeURIComponent(no)}/decide`,
    payload,
  )
}
