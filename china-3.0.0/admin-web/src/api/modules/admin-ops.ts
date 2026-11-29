/**
 * 平台运营 API：广告投放、关键词竞价、类目字典、优惠券模板。
 *
 * 事实来源：
 * - `AdminAdController`（`/admin/ads/**`）
 * - `AdminBidController`（`/admin/bids/**`）
 * - `AdminCategoryController`（`/admin/categories/**`）
 * - `CouponController`（`/coupons/templates`，写路由 ADMIN + step-up，读路由管理员看全量）
 *
 * 全部写操作都真实落库；没有 localStorage、没有本地草稿。
 */

import { httpDelete, httpGet, httpPatch, httpPost } from '@/api/http'
import type { PageResult } from '@/types/api'
import type {
  AdCampaignCreatePayload,
  AdCampaignUpdatePayload,
  AdPosition,
  AdminAdCampaign,
  AdminAdQuery,
  AdminBidQuery,
  AdminCategory,
  AdminCouponTemplate,
  AdminKeywordBid,
  BidCreatePayload,
  BidUpdatePayload,
  CategoryCreatePayload,
  CategoryUpdatePayload,
  CouponTemplateCreatePayload,
} from '@/types/ops'

/* ---------------- 广告 ---------------- */

export function fetchAdPositions(): Promise<AdPosition[]> {
  return httpGet<AdPosition[]>('/admin/ads/positions')
}

export function fetchAdminCampaigns(
  params: AdminAdQuery,
): Promise<PageResult<AdminAdCampaign>> {
  return httpGet<PageResult<AdminAdCampaign>, AdminAdQuery>('/admin/ads/campaigns', params)
}

export function createAdminCampaign(
  payload: AdCampaignCreatePayload,
): Promise<AdminAdCampaign> {
  return httpPost<AdminAdCampaign, AdCampaignCreatePayload>('/admin/ads/campaigns', payload)
}

export function updateAdminCampaign(
  campaignNo: string,
  payload: AdCampaignUpdatePayload,
): Promise<AdminAdCampaign> {
  return httpPatch<AdminAdCampaign, AdCampaignUpdatePayload>(
    `/admin/ads/campaigns/${encodeURIComponent(campaignNo)}`,
    payload,
  )
}

/** 状态流转：draft→online、online→paused|offline、paused→online|offline、offline→online。 */
export function setAdminCampaignStatus(
  campaignNo: string,
  status: 'online' | 'paused' | 'offline',
  note?: string,
): Promise<AdminAdCampaign> {
  return httpPost<AdminAdCampaign, { status: string; note?: string }>(
    `/admin/ads/campaigns/${encodeURIComponent(campaignNo)}/status`,
    { status, note },
  )
}

/* ---------------- 关键词竞价 ---------------- */

export function fetchAdminBids(params: AdminBidQuery): Promise<PageResult<AdminKeywordBid>> {
  return httpGet<PageResult<AdminKeywordBid>, AdminBidQuery>('/admin/bids', params)
}

export function createAdminBid(payload: BidCreatePayload): Promise<AdminKeywordBid> {
  return httpPost<AdminKeywordBid, BidCreatePayload>('/admin/bids', payload)
}

export function updateAdminBid(
  id: number,
  payload: BidUpdatePayload,
): Promise<AdminKeywordBid> {
  return httpPatch<AdminKeywordBid, BidUpdatePayload>(`/admin/bids/${id}`, payload)
}

/** 启用 / 停用（"删除"落为停用，避免 CASCADE 带走历史统计）。 */
export function setAdminBidStatus(
  id: number,
  status: 'enabled' | 'disabled',
  note?: string,
): Promise<AdminKeywordBid> {
  return httpPost<AdminKeywordBid, { status: string; note?: string }>(
    `/admin/bids/${id}/status`,
    { status, note },
  )
}

/* ---------------- 类目 ---------------- */

export function fetchAdminCategories(): Promise<AdminCategory[]> {
  return httpGet<AdminCategory[]>('/admin/categories')
}

export function createAdminCategory(payload: CategoryCreatePayload): Promise<AdminCategory> {
  return httpPost<AdminCategory, CategoryCreatePayload>('/admin/categories', payload)
}

export function updateAdminCategory(
  id: number,
  payload: CategoryUpdatePayload,
): Promise<AdminCategory> {
  return httpPatch<AdminCategory, CategoryUpdatePayload>(`/admin/categories/${id}`, payload)
}

export function setAdminCategoryEnabled(
  id: number,
  enabled: boolean,
): Promise<AdminCategory> {
  return httpPost<AdminCategory, { enabled: boolean }>(`/admin/categories/${id}/enabled`, {
    enabled,
  })
}

export function deleteAdminCategory(id: number): Promise<boolean> {
  return httpDelete<boolean>(`/admin/categories/${id}`)
}

/* ---------------- 优惠券模板 ---------------- */

export function fetchCouponTemplates(): Promise<AdminCouponTemplate[]> {
  return httpGet<AdminCouponTemplate[]>('/coupons/templates')
}

export function createCouponTemplate(
  payload: CouponTemplateCreatePayload,
): Promise<AdminCouponTemplate> {
  return httpPost<AdminCouponTemplate, CouponTemplateCreatePayload>(
    '/coupons/templates',
    payload,
  )
}

export function toggleCouponTemplate(
  id: string,
  enabled: boolean,
): Promise<AdminCouponTemplate> {
  return httpPost<AdminCouponTemplate, { enabled: boolean }>(
    `/coupons/templates/${encodeURIComponent(id)}/toggle`,
    { enabled },
  )
}

export function deleteCouponTemplate(id: string): Promise<boolean> {
  return httpDelete<boolean>(`/coupons/templates/${encodeURIComponent(id)}`)
}
