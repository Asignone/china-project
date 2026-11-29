import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { beforeEach, describe, expect, it } from 'vitest'

import { httpClient } from '@/api/http'
import { fetchAdminAccounts } from '@/api/modules/account'
import { fetchAdminActivities, fetchAdminActivityDetail } from '@/api/modules/activity'
import {
  fetchAdminAnnouncementDetail,
  fetchAdminAnnouncements,
} from '@/api/modules/announcement'
import { fetchAdminSettingAudit, fetchAdminSettings } from '@/api/modules/setting'

/**
 * W3-A 四个模块的请求契约测试。
 *
 * 这里守两类最容易出错的点：
 * 1. **参数命名不统一**：账号是 `page_size` / `is_test`（蛇形），公告与活动是 `pageSize`（驼峰）
 *    ——把它们统一成一个写法，会静默退回第一页或直接 400；
 * 2. **只读**：这四个模块只允许出现 GET，任何写方法都不应存在。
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

describe('账号管理接口', () => {
  it('GET /admin/accounts，分页字段为蛇形 page_size，is_test 也是蛇形', async () => {
    payload = { list: [], total: 0, page: 1, pageSize: 20 }

    await fetchAdminAccounts({
      page: 1,
      page_size: 20,
      role: 'admin',
      status: 'active',
      is_test: false,
      keyword: 'T100',
    })

    const call = lastCall()
    expect(call.method).toBe('get')
    expect(call.url).toBe('/admin/accounts')
    expect(call.params).toEqual({
      page: 1,
      page_size: 20,
      role: 'admin',
      status: 'active',
      is_test: false,
      keyword: 'T100',
    })
    expect(call.params).not.toHaveProperty('pageSize')
    expect(call.params).not.toHaveProperty('isTest')
  })

  it('空筛选不传（undefined 字段不会序列化）', async () => {
    payload = { list: [], total: 0, page: 1, pageSize: 20 }

    await fetchAdminAccounts({ page: 1, page_size: 20 })

    const params = lastCall().params as Record<string, unknown>
    expect(params.status).toBeUndefined()
    expect(params.role).toBeUndefined()
  })
})

describe('公告管理接口', () => {
  it('GET /admin/announcements，分页字段为驼峰 pageSize', async () => {
    payload = { list: [], total: 0, page: 1, pageSize: 20, stats: null }

    await fetchAdminAnnouncements({
      page: 1,
      pageSize: 20,
      status: 'published',
      type: 'notice',
      audienceScope: 'all',
      keyword: '规则',
    })

    const call = lastCall()
    expect(call.method).toBe('get')
    expect(call.url).toBe('/admin/announcements')
    expect(call.params).toEqual({
      page: 1,
      pageSize: 20,
      status: 'published',
      type: 'notice',
      audienceScope: 'all',
      keyword: '规则',
    })
    expect(call.params).not.toHaveProperty('page_size')
  })

  it('详情：GET /admin/announcements/{id}', async () => {
    payload = { id: 8, title: '春节发货安排', content: '正文' }

    const detail = await fetchAdminAnnouncementDetail(8)

    const call = lastCall()
    expect(call.method).toBe('get')
    expect(call.url).toBe('/admin/announcements/8')
    expect(detail.title).toBe('春节发货安排')
  })
})

describe('运营活动接口', () => {
  it('GET /admin/activities，驼峰 pageSize', async () => {
    payload = { list: [], total: 0, page: 1, pageSize: 20, stats: null }

    await fetchAdminActivities({ page: 2, pageSize: 50, status: 'online', keyword: '春季' })

    const call = lastCall()
    expect(call.url).toBe('/admin/activities')
    expect(call.params).toEqual({ page: 2, pageSize: 50, status: 'online', keyword: '春季' })
  })

  it('详情：GET /admin/activities/{id}', async () => {
    payload = { id: 3, activityNo: 'AC003', applications: [], result: null }

    const detail = await fetchAdminActivityDetail(3)

    const call = lastCall()
    expect(call.url).toBe('/admin/activities/3')
    expect(detail.activityNo).toBe('AC003')
  })
})

describe('平台设置接口', () => {
  it('GET /admin/settings，无查询参数', async () => {
    payload = { values: {}, items: [], total: 0, persisted: 0 }

    await fetchAdminSettings()

    const call = lastCall()
    expect(call.method).toBe('get')
    expect(call.url).toBe('/admin/settings')
    expect(call.params).toBeUndefined()
  })

  it('变更记录：GET /admin/settings/{key}/audit?limit=20', async () => {
    payload = [{ id: 1, key: 'platform_fee_rate' }]

    await fetchAdminSettingAudit('platform_fee_rate', 20)

    const call = lastCall()
    expect(call.url).toBe('/admin/settings/platform_fee_rate/audit')
    expect(call.params).toEqual({ limit: 20 })
  })

  it('键名做 URL 编码，避免拼接出意外路径', async () => {
    payload = []

    await fetchAdminSettingAudit('a/b')

    expect(lastCall().url).toBe('/admin/settings/a%2Fb/audit')
  })
})

describe('只读约束', () => {
  it('四个模块的请求全部是 GET', async () => {
    payload = { list: [], total: 0, page: 1, pageSize: 20, stats: null }
    await fetchAdminAccounts({ page: 1, page_size: 20 })
    await fetchAdminAnnouncements({ page: 1, pageSize: 20 })
    await fetchAdminActivities({ page: 1, pageSize: 20 })

    expect(calls).toHaveLength(3)
    expect(calls.every((call) => call.method === 'get')).toBe(true)
  })
})
