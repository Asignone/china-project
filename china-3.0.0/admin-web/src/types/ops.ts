/**
 * 平台运营类型：广告位/投放、关键词竞价、商品类目、优惠券模板。
 *
 * 事实来源：
 * - 投放：`AdminAdMapper.PositionRow` / `AdminAdVO`
 * - 竞价：`AdminBidMapper.Row`
 * - 类目：`AdminCategoryMapper.Row`
 * - 券模板：`module/coupon/vo/CouponTemplateVO`（既有接口，非本轮新增）
 *
 * 状态一律用码值（draft/online/paused/offline、enabled/disabled），
 * 中文只在 `utils/labels.ts` 映射，不在类型层硬编码。
 */

/* ---------------- 广告 ---------------- */

export type AdStatus = 'draft' | 'online' | 'paused' | 'offline'

export interface AdPosition {
  id: number
  positionCode: string
  name: string
  slotCount: number
  pricingModel: string
  enabled: boolean
  campaignCount: number
}

export interface AdminAdCampaign {
  campaignNo: string
  shopId: number | null
  shopName: string | null
  positionCode: string
  positionName: string
  title: string
  subtitle: string
  mediaKey: string
  linkType: string
  linkId: string
  scheduleType: string
  startsAt: string | null
  endsAt: string | null
  budget: number
  dailyBudget: number
  bidAmount: number
  weight: number
  status: AdStatus
  createdAt: string | null
  updatedAt: string | null
}

export interface AdminAdQuery {
  page: number
  page_size: number
  position_code?: string
  status?: string
  keyword?: string
  shop_id?: number
}

export interface AdCampaignCreatePayload {
  position_code: string
  title: string
  subtitle?: string
  media_key?: string
  link_type?: 'none' | 'work' | 'shop' | 'page'
  link_id?: string
  starts_at?: string
  ends_at?: string
  weight?: number
}

export type AdCampaignUpdatePayload = Partial<Omit<AdCampaignCreatePayload, 'position_code'>> & {
  position_code?: string
}

/* ---------------- 关键词竞价 ---------------- */

export interface AdminKeywordBid {
  id: number
  shopId: number
  shopName: string
  keyword: string
  matchType: string
  bidAmount: number
  qualityScore: number
  regionCode: string
  dailyBudget: number
  landingType: string
  landingId: number | null
  status: 'enabled' | 'disabled'
  startsAt: string | null
  endsAt: string | null
  createdAt: string | null
}

export interface AdminBidQuery {
  page: number
  page_size: number
  status?: string
  keyword?: string
  shop_id?: number
}

export interface BidCreatePayload {
  shop_id: number
  keyword: string
  match_type?: string
  bid_amount: number
  daily_budget?: number
  region_code?: string
  landing_type?: string
  landing_id?: number
  starts_at?: string
  ends_at?: string
}

export type BidUpdatePayload = Partial<Omit<BidCreatePayload, 'shop_id'>>

/* ---------------- 类目 ---------------- */

export type CategoryType = 'scene' | 'craft' | 'craft_sub' | 'region' | 'vessel'

export interface AdminCategory {
  id: number
  categoryCode: string
  parentId: number | null
  categoryType: CategoryType
  name: string
  sortNo: number
  enabled: boolean
  description: string
  icon: string
  createdAt: string | null
  updatedAt: string | null
  childCount: number
  refCount: number
}

export interface CategoryCreatePayload {
  category_code: string
  category_type: CategoryType
  name: string
  parent_id?: number
  sort_no?: number
  enabled?: boolean
  description?: string
  icon?: string
}

export interface CategoryUpdatePayload {
  name?: string
  sort_no?: number
  enabled?: boolean
  description?: string
  icon?: string
}

/* ---------------- 优惠券模板 ---------------- */

export interface CouponScope {
  scopeType: string
  scopeRefId: string
  scopeCode: string
  scopeName: string
}

export interface AdminCouponTemplate {
  id: string
  couponCode: string
  name: string
  couponType: 'full' | 'discount' | 'free'
  thresholdAmount: number
  discountValue: number
  discountUnit: string
  maxDiscountAmount: number | null
  totalQuantity: number
  perUserLimit: number
  claimedCount: number
  usedCount: number
  note: string
  startsAt: string | null
  endsAt: string | null
  enabled: boolean
  createdAt: string | null
  updatedAt: string | null
  scopes: CouponScope[] | null
}

export interface CouponTemplateCreatePayload {
  couponType: 'full' | 'discount' | 'free'
  name: string
  thresholdAmount?: number
  discountValue?: number
  discountUnit?: string
  maxDiscountAmount?: number
  totalQuantity: number
  perUserLimit: number
  note?: string
  startsAt?: string
  endsAt?: string
}
