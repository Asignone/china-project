import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/api/modules/account', () => ({ fetchAdminAccounts: vi.fn() }))
vi.mock('@/api/modules/announcement', () => ({
  fetchAdminAnnouncements: vi.fn(),
  fetchAdminAnnouncementDetail: vi.fn(),
}))
vi.mock('@/api/modules/activity', () => ({
  fetchAdminActivities: vi.fn(),
  fetchAdminActivityDetail: vi.fn(),
}))
vi.mock('@/api/modules/setting', () => ({
  fetchAdminSettings: vi.fn(),
  fetchAdminSettingAudit: vi.fn(),
}))

import { ApiError } from '@/api/http'
import * as accountApi from '@/api/modules/account'
import * as activityApi from '@/api/modules/activity'
import * as announcementApi from '@/api/modules/announcement'
import * as settingApi from '@/api/modules/setting'
import AccountListView from '@/views/account/AccountListView.vue'
import ActivityListView from '@/views/activity/ActivityListView.vue'
import AnnouncementListView from '@/views/announcement/AnnouncementListView.vue'
import SettingView from '@/views/setting/SettingView.vue'
import type { AdminAccountVO } from '@/types/account'
import type { ActivityVO } from '@/types/activity'
import type { AnnouncementVO } from '@/types/announcement'
import type { SettingSnapshotVO } from '@/types/setting'

/**
 * 四个新页面的渲染测试（jsdom + Element Plus）。
 *
 * 覆盖：正常加载、空数据、请求失败、状态展示、请求参数、无写操作按钮。
 * 这些断言跑在真实组件 + 真实 DataTable 上，不是对 mock 的自我确认。
 */

const fetchAccounts = vi.mocked(accountApi.fetchAdminAccounts)
const fetchAnnouncements = vi.mocked(announcementApi.fetchAdminAnnouncements)
const fetchActivities = vi.mocked(activityApi.fetchAdminActivities)
const fetchSettings = vi.mocked(settingApi.fetchAdminSettings)

const mountOptions = { global: { plugins: [ElementPlus] } }

function accountFixture(): AdminAccountVO {
  return {
    id: 119,
    userNo: 'T100003',
    nickname: '执瓷用户',
    status: 'active',
    statusText: '正常',
    isTest: true,
    roles: ['admin', 'customer'],
    shopCount: 1,
    lastLoginAt: '2026-11-14T16:19:11',
    createdAt: '2026-11-01T09:00:00',
  }
}

function announcementFixture(): AnnouncementVO {
  return {
    id: 8,
    title: '春节发货安排',
    content: null,
    type: 'notice',
    audienceScope: 'all',
    isTop: true,
    status: 'published',
    scheduledAt: null,
    publishedAt: '2026-11-10T10:00:00',
    withdrawnAt: null,
    createdAt: '2026-11-09T10:00:00',
    readCount: 12,
  }
}

function activityFixture(): ActivityVO {
  return {
    id: 3,
    activityNo: 'AC003',
    title: '春季上新周',
    activityType: 'new_arrival',
    description: null,
    bannerKey: '',
    startsAt: '2026-11-20T00:00:00',
    endsAt: '2026-11-27T00:00:00',
    status: 'online',
    slots: 20,
    minDiscount: 0.9,
    createdAt: '2026-11-01T10:00:00',
    applicationCount: 5,
    approvedCount: 3,
    pendingCount: 0,
    applications: null,
    result: null,
  }
}

function settingFixture(): SettingSnapshotVO {
  return {
    values: { ship_limit: 48, platform_fee_rate: 0.06 },
    items: [
      {
        key: 'ship_limit',
        groupCode: 'trade',
        valueType: 'number',
        value: 48,
        source: 'default',
        label: '发货时限（小时）',
        updatedAt: null,
        updatedBy: null,
        min: 1,
        max: 720,
        options: null,
      },
      {
        key: 'platform_fee_rate',
        groupCode: 'settle',
        valueType: 'number',
        value: 0.06,
        source: 'db',
        label: '平台佣金比率（0–1）',
        updatedAt: '2026-11-01T10:00:00',
        updatedBy: 119,
        min: 0,
        max: 0.3,
        options: null,
      },
    ],
    total: 2,
    persisted: 1,
  }
}

beforeEach(() => {
  fetchAccounts.mockReset()
  fetchAnnouncements.mockReset()
  fetchActivities.mockReset()
  fetchSettings.mockReset()
})

describe('账号管理页', () => {
  it('渲染账号、按后端 roles 数组逐个显示角色，并用蛇形分页参数请求', async () => {
    fetchAccounts.mockResolvedValue({ list: [accountFixture()], total: 1, page: 1, pageSize: 20 })

    const wrapper = mount(AccountListView, mountOptions)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('T100003')
    expect(text).toContain('执瓷用户')
    expect(text).toContain('管理员')
    expect(text).toContain('顾客')
    expect(text).toContain('测试账号')
    expect(fetchAccounts).toHaveBeenCalledWith({ page: 1, page_size: 20 })
    wrapper.unmount()
  })

  it('空数据显示明确空态', async () => {
    fetchAccounts.mockResolvedValue({ list: [], total: 0, page: 1, pageSize: 20 })

    const wrapper = mount(AccountListView, mountOptions)
    await flushPromises()

    // 无筛选条件时是"暂无数据"，与"筛选无匹配"区分
    expect(wrapper.text()).toContain('暂无账号数据')
    wrapper.unmount()
  })

  it('请求失败显示后端文案与重试入口', async () => {
    fetchAccounts.mockRejectedValue(new ApiError('无权访问该资源', 40301, 403))

    const wrapper = mount(AccountListView, mountOptions)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('无权访问该资源')
    expect(text).toContain('重试')
    expect(text).not.toContain('T100003')
    wrapper.unmount()
  })

  it('W6-1：存在禁用 / 启用按钮（按当前状态二选一）', async () => {
    fetchAccounts.mockResolvedValue({ list: [accountFixture()], total: 1, page: 1, pageSize: 20 })

    const wrapper = mount(AccountListView, mountOptions)
    await flushPromises()

    // 只看 tbody：Element Plus 的 `.hidden-columns` 会为"有插槽的列"渲染一份隐藏副本，
    // 直接 findAll('button') 会把那份副本也算进来（不是真实可见按钮）。
    const labels = wrapper.findAll('tbody button').map((button) => button.text())
    // 夹具是 active 账号 → 只应出现"禁用"，不应同时出现"启用"
    expect(labels.some((label) => label.includes('禁用'))).toBe(true)
    expect(labels.some((label) => label.includes('启用'))).toBe(false)
    wrapper.unmount()
  })
})

describe('公告管理页', () => {
  it('渲染标题与状态标签，并用驼峰 pageSize 请求', async () => {
    fetchAnnouncements.mockResolvedValue({
      list: [announcementFixture()],
      total: 1,
      page: 1,
      pageSize: 20,
      stats: null,
    })

    const wrapper = mount(AnnouncementListView, mountOptions)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('春节发货安排')
    expect(text).toContain('已发布')
    expect(text).toContain('通知')
    expect(text).toContain('置顶')
    expect(fetchAnnouncements).toHaveBeenCalledWith({ page: 1, pageSize: 20 })
    wrapper.unmount()
  })

  it('W6-1：有新建公告，且按状态给出可用动作', async () => {
    fetchAnnouncements.mockResolvedValue({
      list: [announcementFixture()],
      total: 1,
      page: 1,
      pageSize: 20,
      stats: null,
    })

    const wrapper = mount(AnnouncementListView, mountOptions)
    await flushPromises()

    const rowLabels = wrapper.findAll('tbody button').map((button) => button.text())
    const allLabels = wrapper.findAll('button').map((button) => button.text())
    // 已发布的公告：可下架，不可编辑/发布/删除
    expect(allLabels.some((label) => label.includes('新建公告'))).toBe(true)
    expect(rowLabels.some((label) => label.includes('下架'))).toBe(true)
    expect(rowLabels.some((label) => label.includes('删除'))).toBe(false)
    wrapper.unmount()
  })
})

describe('运营活动页', () => {
  it('渲染活动编号、状态、按库语义展示让利值', async () => {
    fetchActivities.mockResolvedValue({
      list: [activityFixture()],
      total: 1,
      page: 1,
      pageSize: 20,
      stats: null,
    })

    const wrapper = mount(ActivityListView, mountOptions)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('AC003')
    expect(text).toContain('春季上新周')
    expect(text).toContain('进行中')
    expect(text).toContain('0.90')
    expect(fetchActivities).toHaveBeenCalledWith({ page: 1, pageSize: 20 })
    wrapper.unmount()
  })

  it('详情抽屉未打开时不发详情请求（列表只拉列表）', async () => {
    fetchActivities.mockResolvedValue({
      list: [activityFixture()],
      total: 1,
      page: 1,
      pageSize: 20,
      stats: null,
    })

    const wrapper = mount(ActivityListView, mountOptions)
    await flushPromises()

    expect(activityApi.fetchAdminActivityDetail).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})

describe('平台设置页', () => {
  it('区分「库中已配置」与「代码默认值（未落库）」', async () => {
    fetchSettings.mockResolvedValue(settingFixture())

    const wrapper = mount(SettingView, mountOptions)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('库中已配置')
    expect(text).toContain('代码默认值（未落库）')
    expect(text).toContain('48')
    expect(text).toContain('0.06')
    expect(text).toContain('共 2 项参数')
    wrapper.unmount()
  })

  it('W6-1：提供恢复默认与单键修改入口', async () => {
    fetchSettings.mockResolvedValue(settingFixture())

    const wrapper = mount(SettingView, mountOptions)
    await flushPromises()

    const allLabels = wrapper.findAll('button').map((button) => button.text())
    const rowLabels = wrapper.findAll('tbody button').map((button) => button.text())
    expect(allLabels.some((label) => label.includes('恢复默认'))).toBe(true)
    expect(rowLabels.some((label) => label.includes('修改'))).toBe(true)
    wrapper.unmount()
  })

  it('加载失败显示错误与重试', async () => {
    fetchSettings.mockRejectedValue(new ApiError('需要重新验证管理员身份', 40302, 403))

    const wrapper = mount(SettingView, mountOptions)
    await flushPromises()

    expect(wrapper.text()).toContain('管理员二次验证已失效')
    expect(wrapper.text()).toContain('重试')
    wrapper.unmount()
  })
})
