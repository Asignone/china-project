/**
 * 售后与仲裁 API。
 *
 * 事实来源：`AdminAftersaleController` / `AdminDisputeController`（均在 `/api/v1/admin/**`）。
 *
 * 边界：售后状态流转只允许非退款边（`pending→agreed|rejected`、`agreed→rejected`），
 * 仲裁**没有**裁决接口（裁决必然产生退款，退款能力被阻塞）。
 * 前端因此不提供"退款""裁决"按钮，也不伪造成功提示。
 */

import { httpGet, httpPost } from '@/api/http'
import type { PageResult } from '@/types/api'
import type {
  AdminAftersaleListItem,
  AdminAftersaleQuery,
  AdminDispute,
  AdminDisputeQuery,
  AftersaleDetail,
  DisputeNote,
} from '@/types/service-desk'

export function fetchAdminAftersales(
  params: AdminAftersaleQuery,
): Promise<PageResult<AdminAftersaleListItem>> {
  return httpGet<PageResult<AdminAftersaleListItem>, AdminAftersaleQuery>(
    '/admin/aftersales',
    params,
  )
}

/** 状态计数（7 状态全量，缺省 0）。 */
export function fetchAdminAftersaleStats(): Promise<Record<string, number>> {
  return httpGet<Record<string, number>>('/admin/aftersales/stats')
}

export function fetchAdminAftersaleDetail(no: string): Promise<AftersaleDetail> {
  return httpGet<AftersaleDetail>(`/admin/aftersales/${encodeURIComponent(no)}`)
}

export interface AftersaleDecidePayload {
  /** 目标状态：只有 agreed / rejected 会被后端接受 */
  to: 'agreed' | 'rejected'
  note?: string
  /** 核定金额，仅 to=agreed 时可传；不传则按申请金额 */
  approved_amount?: number
}

export function decideAdminAftersale(
  no: string,
  payload: AftersaleDecidePayload,
): Promise<AftersaleDetail> {
  return httpPost<AftersaleDetail, AftersaleDecidePayload>(
    `/admin/aftersales/${encodeURIComponent(no)}/status`,
    payload,
  )
}

/* ---------------- 仲裁 ---------------- */

export function fetchAdminDisputes(
  params: AdminDisputeQuery,
): Promise<PageResult<AdminDispute>> {
  return httpGet<PageResult<AdminDispute>, AdminDisputeQuery>('/admin/disputes', params)
}

export function fetchAdminDisputeStats(): Promise<Record<string, number>> {
  return httpGet<Record<string, number>>('/admin/disputes/stats')
}

export function fetchAdminDisputeDetail(no: string): Promise<AdminDispute> {
  return httpGet<AdminDispute>(`/admin/disputes/${encodeURIComponent(no)}`)
}

export interface DisputeNotePayload {
  content: string
  tag?: 'note' | 'intervention' | 'request_evidence'
}

export function addAdminDisputeNote(
  no: string,
  payload: DisputeNotePayload,
): Promise<DisputeNote> {
  return httpPost<DisputeNote, DisputeNotePayload>(
    `/admin/disputes/${encodeURIComponent(no)}/notes`,
    payload,
  )
}
