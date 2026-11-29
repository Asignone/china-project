import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { beforeEach, describe, expect, it } from 'vitest'

import { httpClient } from '@/api/http'
import { fetchAdminAuditLogs } from '@/api/modules/audit'

/**
 * 审计日志接口契约。
 * 守两件事：蛇形参数（target_type / target_id / actor_user_id / page_size）+ 只有读。
 */

let calls: InternalAxiosRequestConfig[] = []
let payload: unknown = null

function lastCall(): InternalAxiosRequestConfig {
  const call = calls[calls.length - 1]
  if (!call) {
    throw new Error('没有发出请求')
  }
  return call
}

beforeEach(() => {
  calls = []
  payload = null
  httpClient.defaults.adapter = async (config): Promise<AxiosResponse> => {
    calls.push(config)
    return {
      data: { code: 0, message: 'ok', data: payload, timestamp: 0 },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    }
  }
})

describe('审计日志接口', () => {
  it('GET /admin/audit-logs，筛选与分页参数均为蛇形', async () => {
    payload = { list: [], total: 283, page: 1, pageSize: 20 }

    await fetchAdminAuditLogs({
      page: 1,
      page_size: 20,
      action: 'product.audit',
      target_type: 'product',
      target_id: 'P1001',
      actor_user_id: 119,
      from: '2026-11-01 00:00:00',
      to: '2026-11-14 23:59:59',
    })

    const call = lastCall()
    expect(call.method).toBe('get')
    expect(call.url).toBe('/admin/audit-logs')
    expect(call.params).toEqual({
      page: 1,
      page_size: 20,
      action: 'product.audit',
      target_type: 'product',
      target_id: 'P1001',
      actor_user_id: 119,
      from: '2026-11-01 00:00:00',
      to: '2026-11-14 23:59:59',
    })
    expect(call.params).not.toHaveProperty('targetType')
    expect(call.params).not.toHaveProperty('pageSize')
  })

  it('返回分页结构（list / total / pageSize）', async () => {
    payload = {
      list: [{ id: 284, action: 'admin.step_up', targetType: 'admin_step_up_session' }],
      total: 283,
      page: 1,
      pageSize: 20,
    }

    const result = await fetchAdminAuditLogs({ page: 1, page_size: 20 })

    expect(result.total).toBe(283)
    expect(result.list).toHaveLength(1)
    expect(result.pageSize).toBe(20)
  })

  it('只发 GET，没有写方法', async () => {
    payload = { list: [], total: 0, page: 1, pageSize: 20 }

    await fetchAdminAuditLogs({ page: 1, page_size: 20 })

    expect(calls).toHaveLength(1)
    expect(calls[0]?.method).toBe('get')
  })
})
