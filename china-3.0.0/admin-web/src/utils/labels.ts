/**
 * 前端展示用文案映射。
 *
 * 为什么需要它：后端这几个模块只返回**码值**（如 `enrolling` / `notice` / `settle`），
 * 没有随包返回中文；而 `statusText` 只有账号与店铺这类 VO 才给。
 * 这里的映射只做"码值 → 中文"，**不含任何业务判断**：
 * - 未命中的码值一律回退原码，绝不猜测；
 * - 不据此推断权限、生效状态或业务含义；
 * - 码值集合全部来自后端 VO 注释与 `SettingSchema`，不自行扩充。
 */

/** 账号角色码 → 中文（取自 user_role.role_code 三值）。 */
const ACCOUNT_ROLE_LABELS: Record<string, string> = {
  admin: '管理员',
  artisan: '匠人',
  customer: '顾客',
}

/** 公告类型（AnnouncementVO，4 值）。 */
const ANNOUNCEMENT_TYPE_LABELS: Record<string, string> = {
  notice: '通知',
  rule: '规则',
  activity: '活动',
  maintenance: '维护',
}

/** 公告投放定向（AnnouncementVO，3 值）。 */
const ANNOUNCEMENT_SCOPE_LABELS: Record<string, string> = {
  all: '全部用户',
  customer: '顾客',
  artisan: '匠人',
}

/** 公告状态（AnnouncementVO，4 值）。 */
const ANNOUNCEMENT_STATUS_LABELS: Record<string, string> = {
  draft: '草稿',
  scheduled: '定时发布',
  published: '已发布',
  withdrawn: '已撤回',
}

/** 活动类型（ActivityVO，4 值）。 */
const ACTIVITY_TYPE_LABELS: Record<string, string> = {
  discount: '折扣',
  new_arrival: '上新',
  festival: '节日',
  live: '直播',
}

/** 活动状态（ActivityVO，4 值）。 */
const ACTIVITY_STATUS_LABELS: Record<string, string> = {
  draft: '草稿',
  enrolling: '报名中',
  online: '进行中',
  ended: '已结束',
}

/** 活动报名状态（ActivityApplicationVO，3 值）。 */
const ACTIVITY_APPLICATION_STATUS_LABELS: Record<string, string> = {
  pending: '待审核',
  approved: '已通过',
  rejected: '已驳回',
}

/** 平台参数分组（SettingSchema.GROUP_ORDER，6 组）。 */
const SETTING_GROUP_LABELS: Record<string, string> = {
  trade: '交易',
  settle: '结算',
  audit: '审核',
  risk: '风控',
  notice: '通知',
  ops: '运营',
}

/** 作品状态（ProductManageService.STATUS_TEXT，5 值；审核流水里只有码值）。 */
const PRODUCT_STATUS_LABELS: Record<string, string> = {
  draft: '草稿',
  pending: '待审核',
  on_sale: '在售',
  off_shelf: '已下架',
  rejected: '已驳回',
}

/** 入驻申请状态（ApplicationAuditQuery 的 4 值；后端列表 VO 只给码值）。 */
const SHOP_APPLICATION_STATUS_LABELS: Record<string, string> = {
  pending: '待审核',
  approved: '已通过',
  rejected: '已驳回',
  withdrawn: '已撤回',
}

/** 平台参数分组顺序（与后端 GROUP_ORDER 一致，仅用于兜底排序）。 */
export const SETTING_GROUP_ORDER = ['trade', 'settle', 'audit', 'risk', 'notice', 'ops'] as const

/** 订单状态（`OrderStatuses.ALL` 的 7 个库值）。 */
const ORDER_STATUS_LABELS: Record<string, string> = {
  unpaid: '待付款',
  paid: '待发货',
  shipped: '待收货',
  completed: '已完成',
  cancelled: '已取消',
  refunding: '退款中',
  closed: '已关闭',
}

/** 售后状态（`AftersaleService.STATUS_TEXT`，7 值）。 */
const AFTERSALE_STATUS_LABELS: Record<string, string> = {
  pending: '待商家处理',
  agreed: '商家已同意 · 待寄回',
  inspecting: '平台验货中',
  refunding: '退款中',
  done: '售后完成',
  rejected: '商家已驳回',
  closed: '已关闭',
}

/** 售后类型（3 值）。 */
const AFTERSALE_TYPE_LABELS: Record<string, string> = {
  refundOnly: '仅退款',
  returnRefund: '退货退款',
  exchange: '换货',
}

/** 争议状态（`dispute_case.status` 3 值）。 */
const DISPUTE_STATUS_LABELS: Record<string, string> = {
  reviewing: '仲裁中',
  resolved: '已裁决',
  closed: '已关闭',
}

/** 订单风控标签（`order_risk_flag.flag_code`）。 */
const ORDER_FLAG_LABELS: Record<string, string> = {
  big_amount: '大额订单',
  repeat_addr: '地址重复',
  abnormal_logistics: '物流异常',
  manual_review: '人工复核',
}

/** 订单风控等级（`order_risk_record.risk_level`）。 */
const RISK_LEVEL_LABELS: Record<string, string> = {
  low: '低',
  medium: '中',
  high: '高',
}

/** 投放计划状态（`ad_campaign.status` 4 值）。 */
const AD_STATUS_LABELS: Record<string, string> = {
  draft: '草稿',
  online: '投放中',
  paused: '已暂停',
  offline: '已下线',
}

/** 广告跳转类型（与 C 端 `AdService.ctaOf` 支持的 4 值一致）。 */
const AD_LINK_TYPE_LABELS: Record<string, string> = {
  none: '无跳转',
  work: '作品详情',
  shop: '店铺主页',
  page: '指定页面',
}

/** 关键词匹配方式（`keyword_bid.match_type` 3 值）。 */
const BID_MATCH_TYPE_LABELS: Record<string, string> = {
  exact: '精确',
  phrase: '短语',
  broad: '广泛',
}

/** 竞价落地类型（3 值）。 */
const BID_LANDING_TYPE_LABELS: Record<string, string> = {
  product: '作品',
  shop: '店铺',
  page: '页面',
}

/** 类目类型（`catalog_category.category_type` 5 值）。 */
const CATEGORY_TYPE_LABELS: Record<string, string> = {
  scene: '场景',
  craft: '工艺',
  craft_sub: '工艺细分',
  region: '产区',
  vessel: '器形',
}

/** 结算单状态（3 值）。 */
const SETTLEMENT_STATUS_LABELS: Record<string, string> = {
  pending: '待结算',
  paid: '已打款',
  closed: '已关闭',
}

/** 资金流水方向（2 值）。 */
const LEDGER_DIRECTION_LABELS: Record<string, string> = {
  in: '收入',
  out: '支出',
}

/** 资金流水来源类型（5 值）。 */
const LEDGER_SOURCE_LABELS: Record<string, string> = {
  order: '订单',
  refund: '退款',
  settlement: '结算',
  ad: '广告',
  cert: '认证',
}

/** 券类型（3 值）。 */
const COUPON_TYPE_LABELS: Record<string, string> = {
  full: '满减',
  discount: '折扣',
  free: '免邮',
}


function pick(map: Record<string, string>, code: string | null | undefined): string {
  if (!code) {
    return '—'
  }
  return map[code] ?? code
}

export const accountRoleLabel = (code: string | null | undefined): string =>
  pick(ACCOUNT_ROLE_LABELS, code)

export const announcementTypeLabel = (code: string | null | undefined): string =>
  pick(ANNOUNCEMENT_TYPE_LABELS, code)

export const announcementScopeLabel = (code: string | null | undefined): string =>
  pick(ANNOUNCEMENT_SCOPE_LABELS, code)

export const announcementStatusLabel = (code: string | null | undefined): string =>
  pick(ANNOUNCEMENT_STATUS_LABELS, code)

export const activityTypeLabel = (code: string | null | undefined): string =>
  pick(ACTIVITY_TYPE_LABELS, code)

export const activityStatusLabel = (code: string | null | undefined): string =>
  pick(ACTIVITY_STATUS_LABELS, code)

export const activityApplicationStatusLabel = (code: string | null | undefined): string =>
  pick(ACTIVITY_APPLICATION_STATUS_LABELS, code)

export const settingGroupLabel = (code: string | null | undefined): string =>
  pick(SETTING_GROUP_LABELS, code)

export const productStatusLabel = (code: string | null | undefined): string =>
  pick(PRODUCT_STATUS_LABELS, code)

export const shopApplicationStatusLabel = (code: string | null | undefined): string =>
  pick(SHOP_APPLICATION_STATUS_LABELS, code)

/** 作品状态标签颜色（纯展示）。 */
export function productStatusTagType(code: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'on_sale':
      return 'success'
    case 'pending':
      return 'warning'
    case 'rejected':
      return 'danger'
    default:
      return 'info'
  }
}

/** 入驻申请状态标签颜色（纯展示）。 */
export function shopApplicationStatusTagType(
  code: string,
): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'approved':
      return 'success'
    case 'pending':
      return 'warning'
    case 'rejected':
      return 'danger'
    default:
      return 'info'
  }
}

/** 店铺状态标签颜色（纯展示；文案用后端 statusText）。 */
export function shopStatusTagType(code: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'active':
      return 'success'
    case 'pending':
      return 'warning'
    case 'suspended':
      return 'danger'
    default:
      return 'info'
  }
}

/** 角色标签颜色（纯展示）。 */
export function accountRoleTagType(code: string): 'danger' | 'warning' | 'info' {
  if (code === 'admin') {
    return 'danger'
  }
  if (code === 'artisan') {
    return 'warning'
  }
  return 'info'
}

/** 公告状态标签颜色（纯展示）。 */
export function announcementStatusTagType(code: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'published':
      return 'success'
    case 'scheduled':
      return 'warning'
    case 'withdrawn':
      return 'danger'
    default:
      return 'info'
  }
}

/** 活动状态标签颜色（纯展示）。 */
export function activityStatusTagType(code: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'online':
      return 'success'
    case 'enrolling':
      return 'warning'
    case 'ended':
      return 'info'
    default:
      return 'info'
  }
}

/* ============================================================
 * W7 新增模块的码值映射（订单 / 售后 / 仲裁 / 运营 / 财务）
 * ============================================================ */

export const orderStatusLabel = (code: string | null | undefined): string =>
  pick(ORDER_STATUS_LABELS, code)

export const aftersaleStatusLabel = (code: string | null | undefined): string =>
  pick(AFTERSALE_STATUS_LABELS, code)

export const aftersaleTypeLabel = (code: string | null | undefined): string =>
  pick(AFTERSALE_TYPE_LABELS, code)

export const disputeStatusLabel = (code: string | null | undefined): string =>
  pick(DISPUTE_STATUS_LABELS, code)

export const orderFlagLabel = (code: string | null | undefined): string =>
  pick(ORDER_FLAG_LABELS, code)

export const riskLevelLabel = (code: string | null | undefined): string =>
  pick(RISK_LEVEL_LABELS, code)

export const adStatusLabel = (code: string | null | undefined): string =>
  pick(AD_STATUS_LABELS, code)

export const adLinkTypeLabel = (code: string | null | undefined): string =>
  pick(AD_LINK_TYPE_LABELS, code)

export const bidMatchTypeLabel = (code: string | null | undefined): string =>
  pick(BID_MATCH_TYPE_LABELS, code)

export const bidLandingTypeLabel = (code: string | null | undefined): string =>
  pick(BID_LANDING_TYPE_LABELS, code)

export const categoryTypeLabel = (code: string | null | undefined): string =>
  pick(CATEGORY_TYPE_LABELS, code)

export const settlementStatusLabel = (code: string | null | undefined): string =>
  pick(SETTLEMENT_STATUS_LABELS, code)

export const ledgerDirectionLabel = (code: string | null | undefined): string =>
  pick(LEDGER_DIRECTION_LABELS, code)

export const ledgerSourceLabel = (code: string | null | undefined): string =>
  pick(LEDGER_SOURCE_LABELS, code)

export const couponTypeLabel = (code: string | null | undefined): string =>
  pick(COUPON_TYPE_LABELS, code)

/** 订单状态标签颜色（纯展示）：待付款/退款中为警示色，取消/关闭为灰。 */
export function orderStatusTagType(
  code: string,
): 'success' | 'warning' | 'info' | 'danger' | 'primary' {
  switch (code) {
    case 'unpaid':
      return 'warning'
    case 'paid':
      return 'primary'
    case 'shipped':
      return 'primary'
    case 'completed':
      return 'success'
    case 'refunding':
      return 'danger'
    case 'cancelled':
    case 'closed':
      return 'info'
    default:
      return 'info'
  }
}

/** 售后状态标签颜色（纯展示）。 */
export function aftersaleStatusTagType(
  code: string,
): 'success' | 'warning' | 'info' | 'danger' | 'primary' {
  switch (code) {
    case 'pending':
      return 'warning'
    case 'agreed':
      return 'primary'
    case 'done':
      return 'success'
    case 'rejected':
      return 'danger'
    default:
      return 'info'
  }
}

/** 争议状态标签颜色（纯展示）。 */
export function disputeStatusTagType(code: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'reviewing':
      return 'warning'
    case 'resolved':
      return 'success'
    default:
      return 'info'
  }
}

/** 投放状态标签颜色（纯展示）。 */
export function adStatusTagType(code: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'online':
      return 'success'
    case 'draft':
      return 'info'
    case 'paused':
      return 'warning'
    case 'offline':
      return 'danger'
    default:
      return 'info'
  }
}

/** 结算状态标签颜色（纯展示）。 */
export function settlementStatusTagType(
  code: string,
): 'success' | 'warning' | 'info' | 'danger' {
  switch (code) {
    case 'paid':
      return 'success'
    case 'pending':
      return 'warning'
    default:
      return 'info'
  }
}

