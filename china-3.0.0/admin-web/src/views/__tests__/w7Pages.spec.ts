import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'

vi.mock('@/api/modules/admin-order', () => ({
  fetchAdminOrders: vi.fn(),
  fetchAdminOrderStats: vi.fn(),
  fetchAdminOrderDetail: vi.fn(),
  addAdminOrderFlag: vi.fn(),
  clearAdminOrderFlag: vi.fn(),
  updateAdminOrderRisk: vi.fn(),
}))
vi.mock('@/api/modules/admin-service-desk', () => ({
  fetchAdminAftersales: vi.fn(),
  fetchAdminAftersaleStats: vi.fn(),
  fetchAdminAftersaleDetail: vi.fn(),
  decideAdminAftersale: vi.fn(),
  fetchAdminDisputes: vi.fn(),
  fetchAdminDisputeStats: vi.fn(),
  fetchAdminDisputeDetail: vi.fn(),
  addAdminDisputeNote: vi.fn(),
}))
vi.mock('@/api/modules/admin-ops', () => ({
  fetchAdPositions: vi.fn(),
  fetchAdminCampaigns: vi.fn(),
  createAdminCampaign: vi.fn(),
  updateAdminCampaign: vi.fn(),
  setAdminCampaignStatus: vi.fn(),
  fetchAdminBids: vi.fn(),
  createAdminBid: vi.fn(),
  updateAdminBid: vi.fn(),
  setAdminBidStatus: vi.fn(),
  fetchAdminCategories: vi.fn(),
  createAdminCategory: vi.fn(),
  updateAdminCategory: vi.fn(),
  setAdminCategoryEnabled: vi.fn(),
  deleteAdminCategory: vi.fn(),
  fetchCouponTemplates: vi.fn(),
  createCouponTemplate: vi.fn(),
  toggleCouponTemplate: vi.fn(),
  deleteCouponTemplate: vi.fn(),
}))
vi.mock('@/api/modules/admin-finance', () => ({
  fetchFinanceOverview: vi.fn(),
  fetchSettlements: vi.fn(),
  fetchSettlementDetail: vi.fn(),
  fetchLedger: vi.fn(),
}))

import * as orderApi from '@/api/modules/admin-order'
import * as opsApi from '@/api/modules/admin-ops'
import * as deskApi from '@/api/modules/admin-service-desk'
import * as financeApi from '@/api/modules/admin-finance'
import type { AdminOrderDetail, AdminOrderListItem, AdminOrderStats } from '@/types/order-admin'
import type { AdminAftersaleListItem, AdminDispute } from '@/types/service-desk'
import type { AdminAdCampaign, AdminCategory, AdminCouponTemplate } from '@/types/ops'
import type { FinanceOverview } from '@/types/finance'
import OrderListView from '@/views/order/OrderListView.vue'
import OrderDetailView from '@/views/order/OrderDetailView.vue'
import AftersaleListView from '@/views/aftersale/AftersaleListView.vue'
import DisputeListView from '@/views/dispute/DisputeListView.vue'
import CategoryListView from '@/views/ops/CategoryListView.vue'
import AdManagementView from '@/views/ops/AdManagementView.vue'
import CouponTemplateListView from '@/views/coupon/CouponTemplateListView.vue'
import FinanceView from '@/views/finance/FinanceView.vue'

/**
 * W7 新增页面的渲染测试（jsdom + Element Plus + 真实 DataTable）。
 *
 * 目的不是"好看"，而是确认三件事：
 * 1. 页面能在真实组件树里挂载（模板无运行期错误）；
 * 2. 展示的是接口数据，不是静态常量；
 * 3. 不该给的按钮确实不给/禁用（退款、裁决、删除被引用的数据）。
 */

const fetchOrders = vi.mocked(orderApi.fetchAdminOrders)
const fetchOrderStats = vi.mocked(orderApi.fetchAdminOrderStats)
const fetchOrderDetail = vi.mocked(orderApi.fetchAdminOrderDetail)
const fetchAftersales = vi.mocked(deskApi.fetchAdminAftersales)
const fetchAftersaleStats = vi.mocked(deskApi.fetchAdminAftersaleStats)
const fetchDisputes = vi.mocked(deskApi.fetchAdminDisputes)
const fetchDisputeStats = vi.mocked(deskApi.fetchAdminDisputeStats)
const fetchPositions = vi.mocked(opsApi.fetchAdPositions)
const fetchCampaigns = vi.mocked(opsApi.fetchAdminCampaigns)
const fetchBids = vi.mocked(opsApi.fetchAdminBids)
const fetchCategories = vi.mocked(opsApi.fetchAdminCategories)
const fetchCoupons = vi.mocked(opsApi.fetchCouponTemplates)
const fetchOverview = vi.mocked(financeApi.fetchFinanceOverview)
const fetchSettlements = vi.mocked(financeApi.fetchSettlements)
const fetchLedger = vi.mocked(financeApi.fetchLedger)

const mountOptions = () => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: { name: 'Blank', render: () => null } },
      { path: '/orders/:no', name: 'order-detail', component: { name: 'Blank2', render: () => null } },
    ],
  })
  return { global: { plugins: [pinia, ElementPlus, router] }, router }
}

function orderFixture(): AdminOrderListItem {
  return {
    orderNo: 'ZC2611170916364238',
    status: 'completed',
    statusText: '已完成',
    buyerUserId: 117,
    buyerUserNo: 'T100001',
    buyerNickname: '人工验收用户',
    shopNames: '执瓷测试店',
    itemCount: 1,
    goodsAmount: 980,
    couponDiscountAmount: 0,
    shippingFee: 0,
    payableAmount: 980,
    paidAmount: 980,
    refundedAmount: 0,
    payExpireAt: '2026-11-17T09:46:36',
    createdAt: '2026-11-17T09:16:36',
    paidAt: '2026-11-17T09:16:36',
    completedAt: '2026-11-17T09:16:36',
    cancelledAt: null,
    openFlagCount: 2,
    openAftersaleCount: 1,
    overdue: false,
  }
}

function orderStatsFixture(): AdminOrderStats {
  return {
    total: 12,
    byStatus: {
      unpaid: 1,
      paid: 2,
      shipped: 1,
      completed: 7,
      cancelled: 1,
      refunding: 0,
      closed: 0,
    },
    todayCreated: 6,
    todayPaidAmount: 4900,
    overdueUnpaid: 3,
    openAftersale: 2,
    openFlags: 5,
  }
}

function orderDetailFixture(): AdminOrderDetail {
  return {
    ...orderFixture(),
    buyerNote: 'E2E 验收下单',
    receiverName: '王三',
    receiverProvince: '北京市',
    receiverCity: '北京市',
    receiverDistrict: '东城区',
    receiverDetail: '东城一号',
    items: [
      {
        id: 14,
        shopOrderId: 12,
        productId: 1023,
        productNo: 'T-P0001',
        title: '测试作品 · 天青盖碗',
        cover: 'https://example.com/a.jpg',
        shopName: '执瓷测试店',
        unitPrice: 980,
        quantity: 1,
        lineAmount: 980,
      },
    ],
    shopOrders: [],
    logs: [
      {
        id: 35,
        fromStatus: '',
        toStatus: 'unpaid',
        actorType: 'buyer',
        actorId: 117,
        note: '',
        createdAt: '2026-11-17T09:16:36',
      },
    ],
    flags: [
      {
        id: 1,
        flagCode: 'manual_review',
        source: 'manual',
        createdAt: '2026-11-17T13:41:41',
        clearedAt: null,
      },
    ],
    risk: {
      riskLevel: 'medium',
      manualNote: '核实为正常订单',
      handledBy: 119,
      handledAt: '2026-11-17T13:41:42',
      updatedAt: '2026-11-17T13:41:42',
    },
    aftersales: [],
    payments: [],
    refunds: [],
  }
}

function aftersaleFixture(): AdminAftersaleListItem {
  return {
    no: 'AS2611170928051825',
    orderNo: 'ZC2611170848441897',
    shopId: 19,
    shopName: '执瓷测试店',
    buyerNickname: '人工验收用户',
    type: 'refundOnly',
    typeText: '仅退款',
    reason: '其他',
    desc: '不想要了',
    requestedAmount: 980,
    approvedAmount: null,
    status: 'pending',
    statusText: '待商家处理',
    agingHours: 4,
    createdAt: '2026-11-17T09:28:05',
    resolvedAt: null,
  }
}

function disputeFixture(): AdminDispute {
  return {
    no: 'DP2611170001',
    status: 'reviewing',
    reasonCode: 'quality',
    buyerClaim: '釉面有瑕疵',
    sellerReply: '属于手工特征',
    verdictCode: '',
    refundAmount: 200,
    verdictNote: '',
    orderNo: 'ZC2611170848441897',
    aftersaleNo: 'AS2611170928051825',
    shopId: 19,
    shopName: '执瓷测试店',
    buyerNickname: '人工验收用户',
    agingHours: 30,
    escalatedAt: null,
    createdAt: '2026-11-16T10:00:00',
    resolvedAt: null,
    closedAt: null,
    verdictAvailable: false,
    verdictBlockedReason: '裁决需同时产生退款，退款执行待支付接入与双人复核设计，当前不可用',
    notes: null,
    timeline: null,
    evidence: null,
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  fetchOrders.mockResolvedValue({ list: [orderFixture()], total: 1, page: 1, pageSize: 20 })
  fetchOrderStats.mockResolvedValue(orderStatsFixture())
  fetchOrderDetail.mockResolvedValue(orderDetailFixture())
  fetchAftersales.mockResolvedValue({ list: [aftersaleFixture()], total: 1, page: 1, pageSize: 20 })
  fetchAftersaleStats.mockResolvedValue({
    pending: 2,
    agreed: 0,
    inspecting: 0,
    refunding: 0,
    done: 0,
    rejected: 0,
    closed: 0,
  })
  fetchDisputes.mockResolvedValue({ list: [disputeFixture()], total: 1, page: 1, pageSize: 20 })
  fetchDisputeStats.mockResolvedValue({ reviewing: 1, resolved: 0, closed: 0 })
  fetchPositions.mockResolvedValue([
    {
      id: 1,
      positionCode: 'home_hero',
      name: '首页首屏 Hero',
      slotCount: 3,
      pricingModel: 'cpt',
      enabled: true,
      campaignCount: 0,
    },
  ])
  fetchCampaigns.mockResolvedValue({
    list: [
      {
        campaignNo: 'AD2611170001',
        shopId: null,
        shopName: null,
        positionCode: 'home_hero',
        positionName: '首页首屏 Hero',
        title: '双十一大促',
        subtitle: '',
        mediaKey: '',
        linkType: 'none',
        linkId: '',
        scheduleType: 'period',
        startsAt: null,
        endsAt: null,
        budget: 0,
        dailyBudget: 0,
        bidAmount: 0,
        weight: 0,
        status: 'draft',
        createdAt: '2026-11-17T10:00:00',
        updatedAt: '2026-11-17T10:00:00',
      } satisfies AdminAdCampaign,
    ],
    total: 1,
    page: 1,
    pageSize: 20,
  })
  fetchBids.mockResolvedValue({ list: [], total: 0, page: 1, pageSize: 20 })
  fetchCategories.mockResolvedValue([
    {
      id: 201,
      categoryCode: 'underglaze',
      parentId: null,
      categoryType: 'craft',
      name: '釉下彩绘',
      sortNo: 1,
      enabled: true,
      description: '',
      icon: '',
      createdAt: null,
      updatedAt: null,
      childCount: 3,
      refCount: 7,
    } satisfies AdminCategory,
  ])
  fetchCoupons.mockResolvedValue([
    {
      id: '1',
      couponCode: 'CP001',
      name: '新人立减',
      couponType: 'full',
      thresholdAmount: 100,
      discountValue: 10,
      discountUnit: 'yuan',
      maxDiscountAmount: null,
      totalQuantity: 100,
      perUserLimit: 1,
      claimedCount: 10,
      usedCount: 2,
      note: '',
      startsAt: null,
      endsAt: null,
      enabled: true,
      createdAt: null,
      updatedAt: null,
      scopes: null,
    } satisfies AdminCouponTemplate,
  ])
  fetchOverview.mockResolvedValue({
    trade: {
      totalOrderCount: 12,
      paidOrderCount: 10,
      completedOrderCount: 7,
      paidAmount: 9800,
      refundedAmount: 0,
    },
    settlements: {
      pending: { count: 0, payableAmount: 0 },
      paid: { count: 0, payableAmount: 0 },
      closed: { count: 0, payableAmount: 0 },
    },
    pendingSettleAmount: 6086,
    ledger: { inCount: 0, inAmount: 0, outCount: 0, outAmount: 0 },
    payoutsAvailable: false,
    payoutsBlockedReason: '资金动作未授权',
  } satisfies FinanceOverview)
  fetchSettlements.mockResolvedValue({ list: [], total: 0, page: 1, pageSize: 20 })
  fetchLedger.mockResolvedValue({ list: [], total: 0, page: 1, pageSize: 20 })
})

describe('订单管理页', () => {
  it('展示订单与概览数字，并标出风控/售后/超时', async () => {
    const wrapper = mount(OrderListView, mountOptions())
    await flushPromises()

    const text = wrapper.text()
    expect(fetchOrders).toHaveBeenCalledTimes(1)
    expect(text).toContain('ZC2611170916364238')
    expect(text).toContain('人工验收用户')
    expect(text).toContain('风控 2')
    expect(text).toContain('售后 1')
    expect(text).toContain('超时未付')

    const metrics = wrapper.findAll('.order-list__metric-value').map((node) => node.text())
    expect(metrics[0]).toBe('1') // 待付款
    expect(metrics[2]).toBe('1') // 待收货
    expect(metrics[5]).toBe('3') // 超时未付
    wrapper.unmount()
  })

  it('不提供改状态/改金额/退款入口', async () => {
    const wrapper = mount(OrderListView, mountOptions())
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('后台不提供改状态、改金额、退款入口')

    const actionTexts = wrapper.findAll('button').map((button) => button.text())
    expect(actionTexts.some((label) => label.includes('退款'))).toBe(false)
    expect(actionTexts.some((label) => label.includes('改价'))).toBe(false)
    wrapper.unmount()
  })
})

describe('订单详情页', () => {
  it('按接口数据渲染明细、流水与风控', async () => {
    const { global, router } = mountOptions()
    await router.push('/orders/ZC2611170916364238')
    await router.isReady()

    const wrapper = mount(OrderDetailView, { global })
    await flushPromises()

    const text = wrapper.text()
    expect(fetchOrderDetail).toHaveBeenCalledWith('ZC2611170916364238')
    expect(text).toContain('测试作品 · 天青盖碗')
    expect(text).toContain('人工复核')
    expect(text).toContain('收件电话为密文存储')

    // 风险备注落在 textarea 的 value 上（不是文本节点），按表单值断言
    const textareas = wrapper.findAll('textarea')
    expect(textareas.some((node) => (node.element as HTMLTextAreaElement).value === '核实为正常订单')).toBe(
      true,
    )
    wrapper.unmount()
  })
})

describe('售后管理页', () => {
  it('展示售后单与状态计数', async () => {
    const wrapper = mount(AftersaleListView, mountOptions())
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('AS2611170928051825')
    expect(text).toContain('待商家处理')
    expect(text).toContain('4 小时')
    expect(text).toContain('退款执行未开放')

    const metrics = wrapper.findAll('.aftersale__metric-value').map((node) => node.text())
    expect(metrics[0]).toBe('2') // pending
    wrapper.unmount()
  })
})

describe('争议仲裁页', () => {
  it('展示争议单，并明确裁决不可用', async () => {
    const wrapper = mount(DisputeListView, mountOptions())
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('DP2611170001')
    expect(text).toContain('仲裁中')
    expect(text).toContain('裁决结论需同时退款')
    wrapper.unmount()
  })
})

describe('类目管理页', () => {
  it('渲染类目并禁用被引用类目的删除按钮', async () => {
    const wrapper = mount(CategoryListView, mountOptions())
    await flushPromises()

    expect(wrapper.text()).toContain('釉下彩绘')
    const deleteButtons = wrapper
      .findAll('button')
      .filter((button) => button.text().includes('删除'))
    expect(deleteButtons.length).toBeGreaterThan(0)
    expect(deleteButtons[0]?.attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })
})

describe('广告与竞价页', () => {
  it('展示广告位与投放计划（草稿态给出"上线"入口）', async () => {
    const wrapper = mount(AdManagementView, mountOptions())
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('首页首屏 Hero')
    expect(text).toContain('AD2611170001')
    expect(text).toContain('草稿')
    expect(text).toContain('上线')
    wrapper.unmount()
  })
})

describe('优惠券页', () => {
  it('已发放的券模板禁用删除', async () => {
    const wrapper = mount(CouponTemplateListView, mountOptions())
    await flushPromises()

    expect(wrapper.text()).toContain('新人立减')
    const deleteButtons = wrapper
      .findAll('button')
      .filter((button) => button.text().includes('删除'))
    expect(deleteButtons[0]?.attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })
})

describe('财务页', () => {
  it('三段口径分开展示，且不提供打款按钮', async () => {
    const wrapper = mount(FinanceView, mountOptions())
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('¥9,800.00')
    expect(text).toContain('¥6,086.00')
    expect(text).toContain('本模块为只读')
    expect(text).toContain('不做加总')

    const enabledPayout = wrapper
      .findAll('button')
      .filter((button) => button.text().includes('标记已结算') && !button.attributes('disabled'))
    expect(enabledPayout).toHaveLength(0)
    wrapper.unmount()
  })
})
