import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'

vi.mock('element-plus', () => ({
  ElMessage: { error: vi.fn(), warning: vi.fn(), success: vi.fn() },
}))

vi.mock('@/api/modules/auth', () => ({
  sendLoginCode: vi.fn(),
  loginByPhone: vi.fn(),
  fetchSession: vi.fn(),
  fetchStepUpStatus: vi.fn(),
  verifyStepUp: vi.fn(),
  revokeStepUp: vi.fn(),
  logout: vi.fn(),
}))

import { ApiError } from '@/api/http'
import * as authApi from '@/api/modules/auth'
import { setupGuards } from '@/router/guard'
import { useAppStore } from '@/stores/app'
import type { SessionResult, StepUpStatus, UserVM } from '@/types/auth'
import { readToken, writeToken } from '@/utils/session'
import { cancelStepUp } from '@/utils/stepUpGate'

/**
 * 路由守卫：未登录、非管理员、step-up 缺失三种拦截。
 *
 * 守卫只负责"用户体验层"跳转，不承担真实授权；真实门禁在后端（403/40301、403/40302），
 * 因此这里验证的是"不该进来的时候别放进来"，而不是"前端拥有权限判定权"。
 */

const fetchSession = vi.mocked(authApi.fetchSession)
const fetchStepUpStatus = vi.mocked(authApi.fetchStepUpStatus)

const Blank = defineComponent({ name: 'Blank', render: () => h('div') })

function makeUser(overrides: Partial<UserVM> = {}): UserVM {
  return {
    id: 3,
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
    ...overrides,
  }
}

function makeSession(user: UserVM): SessionResult {
  return { account: user, admin_verified: false }
}

function createTestRouter(): Router {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', redirect: '/dashboard' },
      { path: '/login', name: 'login', component: Blank, meta: { public: true, title: '登录' } },
      { path: '/forbidden', name: 'forbidden', component: Blank, meta: { public: true } },
      { path: '/dashboard', name: 'dashboard', component: Blank, meta: { title: '工作台' } },
      {
        path: '/products/audit',
        name: 'product-audit',
        component: Blank,
        meta: { title: '作品管理与审核', requiresStepUp: true },
      },
    ],
  })
  setupGuards(router)
  return router
}

const stepUpVerified: StepUpStatus = {
  required: true,
  verified: true,
  expiresAt: '2026-11-14T16:30:00',
}

beforeEach(() => {
  setActivePinia(createPinia())
  window.localStorage.clear()

  fetchSession.mockResolvedValue(makeSession(makeUser()))
  fetchStepUpStatus.mockResolvedValue(stepUpVerified)
})

describe('路由守卫 · 未登录', () => {
  it('无 token 访问受保护页：跳登录并带 redirect', async () => {
    const router = createTestRouter()

    await router.push('/products/audit')

    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/products/audit')
  })

  it('无 token 访问登录页：正常放行（public 路由不拦）', async () => {
    const router = createTestRouter()

    await router.push('/login')

    expect(router.currentRoute.value.name).toBe('login')
    expect(fetchSession).not.toHaveBeenCalled()
  })
})

describe('路由守卫 · 身份与角色', () => {
  it('管理员：正常进入受保护页', async () => {
    writeToken('jwt-admin')
    const router = createTestRouter()

    await router.push('/dashboard')

    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(fetchSession).toHaveBeenCalledTimes(1)
  })

  it('会话失效（401）：清 token 并回登录页', async () => {
    writeToken('jwt-expired')
    fetchSession.mockRejectedValue(new ApiError('登录已过期，请重新登录', 40103, 401))
    const router = createTestRouter()

    await router.push('/dashboard')

    expect(router.currentRoute.value.name).toBe('login')
    expect(readToken()).toBeNull()
  })

  it('非管理员：清 token 并回登录页，不放行', async () => {
    writeToken('jwt-customer')
    const customer = makeUser({ isAdmin: false, role: 'customer', roles: ['customer'] })
    fetchSession.mockResolvedValue(makeSession(customer))
    const router = createTestRouter()

    await router.push('/dashboard')

    expect(router.currentRoute.value.name).toBe('login')
    expect(readToken()).toBeNull()
  })
})

describe('路由守卫 · step-up', () => {
  it('需要 step-up 且未验证：弹窗等待，取消后退回工作台（不进审核页）', async () => {
    writeToken('jwt-admin')
    fetchStepUpStatus.mockResolvedValue({ required: true, verified: false, expiresAt: '' })
    const router = createTestRouter()
    const app = useAppStore()

    const navigation = router.push('/products/audit')
    await vi.waitFor(() => {
      expect(app.stepUpVisible).toBe(true)
    })
    cancelStepUp()
    await navigation

    expect(router.currentRoute.value.name).toBe('dashboard')
  })

  it('需要 step-up 且已验证：直接进入审核页', async () => {
    writeToken('jwt-admin')
    fetchStepUpStatus.mockResolvedValue(stepUpVerified)
    const router = createTestRouter()

    await router.push('/products/audit')

    expect(router.currentRoute.value.name).toBe('product-audit')
    expect(fetchStepUpStatus).toHaveBeenCalledTimes(1)
  })
})
