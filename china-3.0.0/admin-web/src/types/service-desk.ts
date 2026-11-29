/**
 * 售后与仲裁类型。
 *
 * 事实来源：
 * - 列表：`module/admin/vo/AdminAftersaleVO`
 * - 详情：`module/aftersale/vo/AftersaleVO`（后台详情直接复用 C 端结构，不另建一套）
 * - 仲裁：`module/admin/vo/AdminDisputeVO`
 */

export type AftersaleStatus =
  | 'pending'
  | 'agreed'
  | 'inspecting'
  | 'refunding'
  | 'done'
  | 'rejected'
  | 'closed'

export interface AdminAftersaleListItem {
  no: string
  orderNo: string
  shopId: number
  shopName: string
  buyerNickname: string | null
  type: string
  typeText: string
  reason: string
  desc: string
  requestedAmount: number
  approvedAmount: number | null
  status: AftersaleStatus
  statusText: string
  agingHours: number | null
  createdAt: string | null
  resolvedAt: string | null
}

export interface AftersaleItem {
  orderItemId: string
  productId: string
  title: string
  quantity: number
  amount: number
}

export interface AftersaleLog {
  fromStatus: string
  toStatus: string
  note: string
  at: string
}

/** 售后详情（与 C 端同一结构）。 */
export interface AftersaleDetail {
  no: string
  orderNo: string
  shopName: string
  type: string
  typeText: string
  reason: string
  desc: string
  amount: number
  approvedAmount: number | null
  status: AftersaleStatus
  statusText: string
  imgs: string[]
  items: AftersaleItem[]
  logs: AftersaleLog[]
  createdAt: string
}

export interface AdminAftersaleQuery {
  page: number
  page_size: number
  status?: string
  type?: string
  keyword?: string
  shop_id?: number
  from?: string
  to?: string
}

/* ---------------- 仲裁 ---------------- */

export type DisputeStatus = 'reviewing' | 'resolved' | 'closed'

export interface DisputeNote {
  id: number
  actorUserId: number | null
  actorNickname: string | null
  tag: string
  content: string
  createdAt: string | null
}

export interface DisputeTimeline {
  id: number
  actorUserId: number | null
  eventCode: string
  content: string
  createdAt: string | null
}

export interface DisputeEvidence {
  id: number
  submitterUserId: number | null
  objectKey: string
  evidenceType: string
  note: string
  createdAt: string | null
}

export interface AdminDispute {
  no: string
  status: DisputeStatus
  reasonCode: string
  buyerClaim: string
  sellerReply: string
  verdictCode: string
  refundAmount: number
  verdictNote: string
  orderNo: string
  aftersaleNo: string | null
  shopId: number
  shopName: string
  buyerNickname: string | null
  agingHours: number | null
  escalatedAt: string | null
  createdAt: string | null
  resolvedAt: string | null
  closedAt: string | null
  /** 裁决能力是否可用；当前恒 false，原因见 verdictBlockedReason */
  verdictAvailable: boolean
  verdictBlockedReason: string
  notes: DisputeNote[] | null
  timeline: DisputeTimeline[] | null
  evidence: DisputeEvidence[] | null
}

export interface AdminDisputeQuery {
  page: number
  page_size: number
  status?: string
  keyword?: string
  from?: string
  to?: string
}
