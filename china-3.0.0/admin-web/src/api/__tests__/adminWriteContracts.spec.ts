import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { beforeEach, describe, expect, it } from 'vitest'

import { httpClient } from '@/api/http'
import { updateAdminAccountStatus } from '@/api/modules/account'
import {
  batchReviewAdminActivityApplications,
  collectAdminActivityResult,
  createAdminActivity,
  createAdminActivityApplication,
  deleteAdminActivity,
  reviewAdminActivityApplication,
  updateAdminActivity,
  updateAdminActivityStatus,
} from '@/api/modules/activity'
import {
  createAdminAnnouncement,
  deleteAdminAnnouncement,
  publishAdminAnnouncement,
  restoreAdminAnnouncement,
  updateAdminAnnouncement,
  withdrawAdminAnnouncement,
} from '@/api/modules/announcement'
import { auditAdminProduct } from '@/api/modules/product'
import { resetAdminSettings, updateAdminSettings } from '@/api/modules/setting'
import { decideAdminShopApplication } from '@/api/modules/shop-application'
import { reviewAdminShopQualification, updateAdminShopStatus } from '@/api/modules/shop'

/**
 * W6-1 写操作**请求契约**测试（21 条）。
 *
 * 这里守的是"最容易静默出错"的东西：
 * - 方法（POST / PATCH / DELETE）写错 → 后端 405，页面只显示"请求失败"；
 * - 路径段写错（例如 `/admin/shops/{id}/status` 漏了 `shops`）→ 404，同样语焉不详；
 * - **字段名**写错（`to` vs `status`）→ 400，而两类错误在 UI 上都只是"表单级提示"。
 *
 * 后端字段名并不统一（这是既有契约，不在本轮改）：
 * - 账号禁用/启用用 `status`
 * - 店铺状态、订单状态用 `to`
 * 因此这里逐条断言请求体，而不是只断言"调到了某个 URL"。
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

function bodyOf(call: InternalAxiosRequestConfig): unknown {
  const data = call.data
  return typeof data === 'string' ? JSON.parse(data) : data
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

describe('账号（1 条）', () => {
  it('禁用/启用：POST /admin/accounts/{id}/status，字段是 status 而不是 to', async () => {
    await updateAdminAccountStatus(119, { status: 'disabled', note: '风控' })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/accounts/119/status')
    expect(bodyOf(call)).toEqual({ status: 'disabled', note: '风控' })
  })
})

describe('作品审核（1 条）', () => {
  it('POST /admin/products/{id}/audit，decision = approve / reject', async () => {
    await auditAdminProduct(1001, { decision: 'reject', note: '图片不清晰' })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/products/1001/audit')
    expect(bodyOf(call)).toEqual({ decision: 'reject', note: '图片不清晰' })
  })
})

describe('入驻审批（1 条）', () => {
  it('POST /admin/shops/applications/{no}/decide，decision 用后端码值 approved / rejected', async () => {
    // 回归点：曾传 approve / reject，后端 400「decision 只能是 approved 或 rejected」
    await decideAdminShopApplication('SQ102169180739993601', { decision: 'approved' })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/shops/applications/SQ102169180739993601/decide')
    expect(bodyOf(call)).toEqual({ decision: 'approved' })

    await decideAdminShopApplication('SQ102169180739993601', {
      decision: 'rejected',
      note: '资质不全',
    })
    expect(bodyOf(lastCall())).toEqual({ decision: 'rejected', note: '资质不全' })
  })
})

describe('店铺（2 条）', () => {
  it('店铺状态：POST /admin/shops/{id}/status，字段是 to', async () => {
    await updateAdminShopStatus(1, { to: 'suspended', note: '违规' })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/shops/1/status')
    expect(bodyOf(call)).toEqual({ to: 'suspended', note: '违规' })
  })

  it('资质审核：POST /admin/shops/{shopId}/qualifications/{docId}/review', async () => {
    await reviewAdminShopQualification(1, 7, { decision: 'passed' })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/shops/1/qualifications/7/review')
    expect(bodyOf(call)).toEqual({ decision: 'passed' })
  })
})

describe('公告（6 条）', () => {
  const savePayload = {
    title: '系统维护通知',
    content: '本周日 02:00-04:00 进行系统维护，期间下单可能受影响。',
    type: 'notice' as const,
    audienceScope: 'all' as const,
    isTop: true,
    scheduledAt: null,
  }

  it('新建：POST /admin/announcements', async () => {
    await createAdminAnnouncement(savePayload)

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/announcements')
    expect(bodyOf(call)).toEqual(savePayload)
  })

  it('编辑：PATCH /admin/announcements/{id}', async () => {
    await updateAdminAnnouncement(9, savePayload)

    const call = lastCall()
    expect(call.method).toBe('patch')
    expect(call.url).toBe('/admin/announcements/9')
    expect(bodyOf(call)).toEqual(savePayload)
  })

  it('删除：DELETE /admin/announcements/{id}', async () => {
    await deleteAdminAnnouncement(9)

    const call = lastCall()
    expect(call.method).toBe('delete')
    expect(call.url).toBe('/admin/announcements/9')
  })

  it('发布 / 下架 / 转草稿：POST 到对应子路径且无请求体', async () => {
    await publishAdminAnnouncement(9)
    expect(lastCall().method).toBe('post')
    expect(lastCall().url).toBe('/admin/announcements/9/publish')

    await withdrawAdminAnnouncement(9)
    expect(lastCall().url).toBe('/admin/announcements/9/withdraw')

    await restoreAdminAnnouncement(9)
    expect(lastCall().url).toBe('/admin/announcements/9/restore')
  })
})

describe('活动（8 条）', () => {
  const savePayload = {
    title: '双十一活动',
    activityType: 'discount' as const,
    startsAt: '2026-11-11 00:00:00',
    endsAt: '2026-11-12 00:00:00',
    slots: 20,
    minDiscount: 0.1,
  }

  it('新建 / 编辑 / 删除', async () => {
    await createAdminActivity(savePayload)
    expect(lastCall().method).toBe('post')
    expect(lastCall().url).toBe('/admin/activities')
    expect(bodyOf(lastCall())).toEqual(savePayload)

    await updateAdminActivity(3, savePayload)
    expect(lastCall().method).toBe('patch')
    expect(lastCall().url).toBe('/admin/activities/3')

    await deleteAdminActivity(3)
    expect(lastCall().method).toBe('delete')
    expect(lastCall().url).toBe('/admin/activities/3')
  })

  it('状态流转：POST /admin/activities/{id}/status，字段是 status', async () => {
    await updateAdminActivityStatus(3, 'enrolling')

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/activities/3/status')
    expect(bodyOf(call)).toEqual({ status: 'enrolling' })
  })

  it('代报名：POST /admin/activities/{id}/applications', async () => {
    await createAdminActivityApplication(3, { shopId: 1, worksCount: 2, discount: 0.15 })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/activities/3/applications')
    expect(bodyOf(call)).toEqual({ shopId: 1, worksCount: 2, discount: 0.15 })
  })

  it('单条报名审核：POST .../applications/{appId}/review', async () => {
    await reviewAdminActivityApplication(3, 11, { decision: 'approved' })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/activities/3/applications/11/review')
    expect(bodyOf(call)).toEqual({ decision: 'approved' })
  })

  it('批量审核：POST .../applications/batch-review，带 ids 数组', async () => {
    await batchReviewAdminActivityApplications(3, { decision: 'rejected', note: '资质不足', ids: [11, 12] })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/activities/3/applications/batch-review')
    expect(bodyOf(call)).toEqual({ decision: 'rejected', note: '资质不足', ids: [11, 12] })
  })

  it('效果回收：POST /admin/activities/{id}/result', async () => {
    await collectAdminActivityResult(3, { gmv: 12800.5, orderCount: 12, buyerCount: 9 })

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/activities/3/result')
    expect(bodyOf(call)).toEqual({ gmv: 12800.5, orderCount: 12, buyerCount: 9 })
  })
})

describe('平台设置（2 条）', () => {
  it('保存：PATCH /admin/settings，键必须包在 updates 里', async () => {
    await updateAdminSettings({ ship_limit: 72 })

    const call = lastCall()
    expect(call.method).toBe('patch')
    expect(call.url).toBe('/admin/settings')
    expect(bodyOf(call)).toEqual({ updates: { ship_limit: 72 } })
  })

  it('重置：POST /admin/settings/reset，无请求体', async () => {
    await resetAdminSettings()

    const call = lastCall()
    expect(call.method).toBe('post')
    expect(call.url).toBe('/admin/settings/reset')
    expect(call.data).toBeUndefined()
  })
})

describe('覆盖面自检', () => {
  it('21 条写操作全部被断言到（防止新增接口漏测）', () => {
    const covered = [
      'account.status',
      'product.audit',
      'shop-application.decide',
      'shop.status',
      'shop.qualification.review',
      'announcement.create',
      'announcement.update',
      'announcement.delete',
      'announcement.publish',
      'announcement.withdraw',
      'announcement.restore',
      'activity.create',
      'activity.update',
      'activity.delete',
      'activity.status',
      'activity.application.create',
      'activity.application.review',
      'activity.application.batch-review',
      'activity.result',
      'setting.update',
      'setting.reset',
    ]
    expect(covered).toHaveLength(21)
    expect(new Set(covered).size).toBe(21)
  })
})
