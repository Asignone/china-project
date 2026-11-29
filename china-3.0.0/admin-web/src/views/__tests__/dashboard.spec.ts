import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'

vi.mock('@/api/modules/admin-dashboard', () => ({ fetchDashboardStats: vi.fn() }))

import * as dashboardApi from '@/api/modules/admin-dashboard'
import { ApiError } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import type { DashboardStats } from '@/types/dashboard-admin'
import DashboardView from '@/views/dashboard/DashboardView.vue'

/**
 * 工作台（W7）。
 *
 * 数字来源改变：不再由页面逐模块拼 total，而是 `GET /admin/dashboard` 一条聚合查询。
 * 因此这里的断言重点变成：
 * - 每个格子显示的就是后端字段（不重复计算、不在前端推算）；
 * - 待办数字 > 0 时高亮，0 时不高亮；
 * - 整块失败时显示错误且不显示假数字。
 */
const fetchStats = vi.mocked(dashboardApi.fetchDashboardStats)

function fixture(overrides: Partial<DashboardStats> = {}): DashboardStats {
  const base: DashboardStats = {
    accounts: { total: 24, active: 23, today: 1, artisans: 17 },
    shops: { total: 17, active: 17 },
    todo: {
      applicationsPending: 1,
      qualificationsPending: 0,
      productsPending: 9,
      ordersUnpaid: 1,
      ordersOverdue: 0,
      aftersalesOpen: 2,
      disputesOpen: 0,
      riskFlagsOpen: 3,
    },
    trade: {
      ordersPaid: 2,
      ordersShipped: 1,
      ordersToday: 6,
      paidToday: 4900,
      productsOnSale: 23,
    },
  }
  return { ...base, ...overrides }
}

function mountDashboard() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuthStore()
  auth.account = {
    id: 119,
    userNo: 'T100003',
    nickname: '执瓷用户',
    avatarUrl: null,
    avatarText: '执',
    phoneMask: '138****0003',
    role: 'admin',
    roles: ['admin', 'customer'],
    isArtisan: false,
    isAdmin: true,
    level: '',
    levelText: '',
    city: null,
    artisanName: '',
    shopId: null,
    status: 'active',
    isTest: true,
  }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', component: { name: 'Blank', render: () => null } }],
  })
  return mount(DashboardView, { global: { plugins: [pinia, ElementPlus, router] } })
}

beforeEach(() => {
  fetchStats.mockReset()
  fetchStats.mockResolvedValue(fixture())
})

describe('工作台', () => {
  it('展示后端聚合返回的真实计数', async () => {
    const wrapper = mountDashboard()
    await flushPromises()

    const text = wrapper.text()
    expect(fetchStats).toHaveBeenCalledTimes(1)
    expect(text).toContain('待审入驻申请')
    expect(text).toContain('待审作品')
    expect(text).toContain('待处理售后')
    expect(text).toContain('未解除风控')

    const values = wrapper.findAll('.dashboard__cell-value').map((node) => node.text())
    // 待办 7 项 + 用户与商家 4 项 + 交易 4 项
    expect(values).toHaveLength(15)
    expect(values[0]).toBe('1') // 待审入驻申请
    expect(values[2]).toBe('9') // 待审作品
    expect(values[6]).toBe('3') // 未解除风控
    expect(values[7]).toBe('24') // 账号总数
    expect(values[8]).toBe('17') // 匠人
    expect(values[10]).toBe('23') // 在售作品
    wrapper.unmount()
  })

  it('待办大于 0 高亮，等于 0 不高亮', async () => {
    const wrapper = mountDashboard()
    await flushPromises()

    const warnCells = wrapper.findAll('.dashboard__cell--warn')
    // applicationsPending / productsPending / aftersalesOpen / riskFlagsOpen 均为 >0
    expect(warnCells).toHaveLength(4)
    wrapper.unmount()
  })

  it('文案明确说明"今日实付"口径，不称营收', async () => {
    const wrapper = mountDashboard()
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('今日实付')
    expect(text).not.toContain('营收')
    expect(text).not.toContain('增长')
    wrapper.unmount()
  })

  it('加载失败时显示错误，不显示假数字', async () => {
    fetchStats.mockRejectedValue(new ApiError('需要重新验证管理员身份', 40302, 403))

    const wrapper = mountDashboard()
    await flushPromises()

    expect(wrapper.text()).toContain('工作台数据加载失败')
    expect(wrapper.text()).toContain('二次验证')
    expect(wrapper.findAll('.dashboard__cell-value')).toHaveLength(0)
    wrapper.unmount()
  })
})
