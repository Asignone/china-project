import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { beforeEach, describe, expect, it } from 'vitest'

import { httpClient } from '@/api/http'
import { fetchAdminProductDetail, fetchAdminProductPage } from '@/api/modules/product'
import { fetchAdminShopApplicationPage } from '@/api/modules/shop-application'
import { fetchAdminShopPage, fetchAdminShopQualifications } from '@/api/modules/shop'

/**
 * W2 新增/扩展接口的**请求契约**测试。
 *
 * 这里守的是最容易回归的地方：参数命名。
 * 后端大量使用蛇形 `page_size` / `is_test`，一旦有人"顺手驼峰化"，页面会静默拿到第一页数据，
 * 看起来一切正常但筛选/分页失效——所以用断言把 URL 与 params 钉死。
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

describe('作品接口', () => {
  it('列表：GET /admin/products，分页参数为 page / page_size', async () => {
    payload = { list: [], total: 0, page: 2, pageSize: 50 }

    await fetchAdminProductPage({ page: 2, page_size: 50, status: 'pending' })

    const call = lastCall()
    expect(call.method).toBe('get')
    expect(call.url).toBe('/admin/products')
    expect(call.params).toEqual({ page: 2, page_size: 50, status: 'pending' })
    expect(call.params).not.toHaveProperty('pageSize')
  })

  it('详情：GET /admin/products/{id}，路径参数直接拼在 URL 上', async () => {
    payload = { id: 1001, title: '天青釉柴烧主人杯', auditLogs: [] }

    const detail = await fetchAdminProductDetail(1001)

    const call = lastCall()
    expect(call.method).toBe('get')
    expect(call.url).toBe('/admin/products/1001')
    expect(call.params).toBeUndefined()
    expect(detail.id).toBe(1001)
    expect(detail.auditLogs).toEqual([])
  })
})

describe('入驻申请接口', () => {
  it('列表：GET /admin/shops/applications，空串 status 原样透传（表示全部）', async () => {
    payload = { list: [], total: 22, page: 1, pageSize: 20 }

    await fetchAdminShopApplicationPage({ page: 1, page_size: 20, status: '' })

    const call = lastCall()
    expect(call.url).toBe('/admin/shops/applications')
    expect(call.params).toEqual({ page: 1, page_size: 20, status: '' })
  })

  it('列表：待审筛选与关键词一并透传', async () => {
    payload = { list: [], total: 1, page: 1, pageSize: 20 }

    await fetchAdminShopApplicationPage({ page: 1, page_size: 20, status: 'pending', keyword: '陶' })

    expect(lastCall().params).toEqual({
      page: 1,
      page_size: 20,
      status: 'pending',
      keyword: '陶',
    })
  })
})

describe('店铺接口', () => {
  it('列表：is_test 为蛇形布尔，不传时不出现在 params 中', async () => {
    payload = { list: [], total: 18, page: 1, pageSize: 20 }

    await fetchAdminShopPage({ page: 1, page_size: 20, status: 'active', is_test: true })

    const call = lastCall()
    expect(call.url).toBe('/admin/shops')
    expect(call.params).toEqual({ page: 1, page_size: 20, status: 'active', is_test: true })
    expect(call.params).not.toHaveProperty('isTest')
  })

  it('资质：GET /admin/shops/{id}/qualifications，返回裸数组', async () => {
    payload = [{ id: 1, shopId: 21, reviewStatus: 'pending' }]

    const list = await fetchAdminShopQualifications(21)

    const call = lastCall()
    expect(call.url).toBe('/admin/shops/21/qualifications')
    expect(call.params).toBeUndefined()
    expect(Array.isArray(list)).toBe(true)
    expect(list).toHaveLength(1)
  })
})
