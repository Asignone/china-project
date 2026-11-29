import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import {
  fetchSession,
  fetchStepUpStatus,
  loginByPhone,
  logout as logoutApi,
  revokeStepUp,
  sendLoginCode,
} from '@/api/modules/auth'
import type { SessionResult, SmsCodeResult, StepUpStatus, UserVM } from '@/types/auth'
import { clearToken, readToken, writeToken } from '@/utils/session'
import { requestStepUp } from '@/utils/stepUpGate'

/**
 * 认证状态。
 *
 * 安全取向：
 * - 内存里只保留 token 与 `account`（服务端返回的脱敏视图）；
 * - **不**缓存 `admin_verified` / step-up 到期时间作为授权事实：每次进门与每次
 *   `40302` 都以服务端响应为准，前端无法延长有效期；
 * - 非管理员登录成功后立刻清会话，不把"隐藏菜单"当权限控制——后端 `/admin/**`
 *   的角色门与 step-up 拦截器才是唯一真实门禁。
 */
export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(readToken())
  const account = ref<UserVM | null>(null)
  /** 是否已成功拉过 /auth/session（路由守卫据此判断是否需要恢复会话） */
  const sessionLoaded = ref(false)

  const isAdmin = computed<boolean>(() => {
    const current = account.value
    if (!current) {
      return false
    }
    if (current.isAdmin === true) {
      return true
    }
    return Array.isArray(current.roles) && current.roles.includes('admin')
  })

  const displayName = computed<string>(() => account.value?.nickname ?? '管理员')

  function clearLocal(): void {
    clearToken()
    token.value = null
    account.value = null
    sessionLoaded.value = false
  }

  /** 申请登录验证码；dev 环境会返回 devCode（生产不存在该字段）。 */
  function sendCode(phone: string): Promise<SmsCodeResult> {
    return sendLoginCode(phone)
  }

  /** 会话恢复；失败上抛由调用方决定是否清会话。 */
  async function loadSession(): Promise<SessionResult> {
    const session = await fetchSession()
    account.value = session.account
    sessionLoaded.value = true
    return session
  }

  /** step-up 实时状态（不缓存）。 */
  function refreshStepUpStatus(): Promise<StepUpStatus> {
    return fetchStepUpStatus()
  }

  /**
   * 确保已完成 step-up；需要时唤起全局验证弹窗并等待结果。
   * required=false（仅 dev 可关闭）时直接返回。
   */
  async function ensureStepUp(): Promise<StepUpStatus> {
    const status = await fetchStepUpStatus()
    if (!status.required || status.verified) {
      return status
    }
    await requestStepUp()
    return fetchStepUpStatus()
  }

  /**
   * 登录：手机号 + 验证码 → JWT → /auth/session → 角色检查 → step-up。
   *
   * 非管理员：立即清会话并抛错（服务端 JWT 无状态、无法吊销，这一限制在 README 说明）。
   */
  async function login(phone: string, code: string): Promise<void> {
    const result = await loginByPhone(phone, code)
    writeToken(result.token)
    token.value = result.token

    try {
      await loadSession()
    } catch (error) {
      clearLocal()
      throw error
    }

    if (!isAdmin.value) {
      clearLocal()
      throw new Error('该账号没有后台管理权限')
    }

    try {
      await ensureStepUp()
    } catch {
      // 用户取消验证：不阻断进入后台（工作台无 /admin/** 调用），
      // 但进审核页会被守卫或 40302 再次拦下，不会越权
    }
  }

  /** 退出：撤销 step-up → 登出 → 清本地。任一步失败都不阻断清理。 */
  async function logout(): Promise<void> {
    if (token.value) {
      await revokeStepUp().catch(() => undefined)
      await logoutApi().catch(() => undefined)
    }
    clearLocal()
  }

  return {
    token,
    account,
    sessionLoaded,
    isAdmin,
    displayName,
    clearLocal,
    sendCode,
    loadSession,
    refreshStepUpStatus,
    ensureStepUp,
    login,
    logout,
  }
})
