import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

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
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import type { LoginResult, SessionResult, StepUpStatus, UserVM } from '@/types/auth'
import { readToken, writeToken } from '@/utils/session'
import { completeStepUp } from '@/utils/stepUpGate'

/**
 * 认证 store：登录分流、step-up 触发、登出顺序与清理。
 *
 * 后端接口全部 mock，不触网、不使用真实手机号/短信；覆盖的是 store 自身的状态机。
 */

const loginByPhone = vi.mocked(authApi.loginByPhone)
const fetchSession = vi.mocked(authApi.fetchSession)
const fetchStepUpStatus = vi.mocked(authApi.fetchStepUpStatus)
const revokeStepUp = vi.mocked(authApi.revokeStepUp)
const logoutApi = vi.mocked(authApi.logout)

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

function makeLoginResult(user: UserVM): LoginResult {
  return {
    token: 'jwt-test',
    tokenType: 'Bearer',
    expiresIn: 7200,
    isNew: false,
    user,
    account: user,
  }
}

function makeSession(user: UserVM): SessionResult {
  return { account: user, admin_verified: false }
}

const stepUpDisabled: StepUpStatus = { required: false, verified: false, expiresAt: '' }
const stepUpPending: StepUpStatus = { required: true, verified: false, expiresAt: '' }
const stepUpVerified: StepUpStatus = {
  required: true,
  verified: true,
  expiresAt: '2026-11-14T16:30:00',
}

beforeEach(() => {
  setActivePinia(createPinia())
  window.localStorage.clear()

  loginByPhone.mockResolvedValue(makeLoginResult(makeUser()))
  fetchSession.mockResolvedValue(makeSession(makeUser()))
  fetchStepUpStatus.mockResolvedValue(stepUpDisabled)
  revokeStepUp.mockResolvedValue(true)
  logoutApi.mockResolvedValue(true)
})

describe('认证 store · 登录', () => {
  it('管理员登录成功：token 落盘、账户载入、可判定管理员', async () => {
    const auth = useAuthStore()

    await auth.login('13800000003', '123456')

    expect(loginByPhone).toHaveBeenCalledWith('13800000003', '123456')
    expect(auth.token).toBe('jwt-test')
    expect(readToken()).toBe('jwt-test')
    expect(auth.account?.userNo).toBe('T100003')
    expect(auth.isAdmin).toBe(true)
    expect(auth.sessionLoaded).toBe(true)
  })

  it('非管理员：立即清会话并抛错，且不再请求 step-up', async () => {
    const customer = makeUser({ isAdmin: false, role: 'customer', roles: ['customer'] })
    loginByPhone.mockResolvedValue(makeLoginResult(customer))
    fetchSession.mockResolvedValue(makeSession(customer))
    const auth = useAuthStore()

    await expect(auth.login('13800000004', '123456')).rejects.toThrow('没有后台管理权限')

    expect(auth.token).toBeNull()
    expect(auth.account).toBeNull()
    expect(readToken()).toBeNull()
    expect(fetchStepUpStatus).not.toHaveBeenCalled()
  })

  it('登录后会话恢复失败：清会话并抛出原错误', async () => {
    fetchSession.mockRejectedValue(new ApiError('登录已过期，请重新登录', 40101, 401))
    const auth = useAuthStore()

    await expect(auth.login('13800000003', '123456')).rejects.toThrow('登录已过期')

    expect(auth.token).toBeNull()
    expect(readToken()).toBeNull()
  })

  it('角色判断只认 roles 或 isAdmin，不认前端传入的任何标记', () => {
    const auth = useAuthStore()
    auth.account = makeUser({ isAdmin: false, roles: ['admin'] })
    expect(auth.isAdmin).toBe(true)

    auth.account = makeUser({ isAdmin: true, roles: ['customer'] })
    expect(auth.isAdmin).toBe(true)

    auth.account = makeUser({ isAdmin: false, roles: ['customer'] })
    expect(auth.isAdmin).toBe(false)
  })
})

describe('认证 store · step-up 触发', () => {
  it('服务端未强制二次验证：不弹窗', async () => {
    fetchStepUpStatus.mockResolvedValue(stepUpDisabled)
    const auth = useAuthStore()
    const app = useAppStore()

    const status = await auth.ensureStepUp()

    expect(status.required).toBe(false)
    expect(app.stepUpVisible).toBe(false)
  })

  it('已验证：不重复弹窗', async () => {
    fetchStepUpStatus.mockResolvedValue(stepUpVerified)
    const auth = useAuthStore()
    const app = useAppStore()

    await auth.ensureStepUp()

    expect(app.stepUpVisible).toBe(false)
  })

  it('未验证：弹窗等待，完成后以服务端最新状态返回', async () => {
    fetchStepUpStatus.mockResolvedValueOnce(stepUpPending).mockResolvedValueOnce(stepUpVerified)
    const auth = useAuthStore()
    const app = useAppStore()

    const pending = auth.ensureStepUp()
    await vi.waitFor(() => {
      expect(app.stepUpVisible).toBe(true)
    })
    completeStepUp()

    const status = await pending
    expect(status.verified).toBe(true)
    expect(fetchStepUpStatus).toHaveBeenCalledTimes(2)
  })
})

describe('认证 store · 登出', () => {
  it('先撤销 step-up，再登出，最后清本地', async () => {
    const order: string[] = []
    revokeStepUp.mockImplementation(async () => {
      order.push('revoke-step-up')
      return true
    })
    logoutApi.mockImplementation(async () => {
      order.push('logout')
      return true
    })

    writeToken('jwt-existing')
    const auth = useAuthStore()
    await auth.logout()

    expect(order).toEqual(['revoke-step-up', 'logout'])
    expect(auth.token).toBeNull()
    expect(readToken()).toBeNull()
    expect(auth.sessionLoaded).toBe(false)
  })

  it('撤销 step-up 失败（如网络不通）仍然清理本地会话', async () => {
    revokeStepUp.mockRejectedValue(new Error('network down'))

    writeToken('jwt-existing')
    const auth = useAuthStore()
    await auth.logout()

    expect(auth.token).toBeNull()
    expect(readToken()).toBeNull()
  })

  it('本地无 token 时不调用后端，避免无意义 401', async () => {
    const auth = useAuthStore()
    await auth.logout()

    expect(revokeStepUp).not.toHaveBeenCalled()
    expect(logoutApi).not.toHaveBeenCalled()
  })
})
