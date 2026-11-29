/**
 * token 本地存储（唯一持久化项）。
 *
 * 设计取舍：
 * - 只存 JWT 本身，**不**存 `admin_verified`、step-up 到期时间、角色快照等"授权事实"；
 *   这些一律以服务端响应（`/auth/session`、`/auth/admin-verify`）为准。
 * - 后端 JWT 无状态、无 refresh token，前端不做续期，也不会延长 step-up 有效期。
 * - 不使用 sessionStorage + localStorage 双写，避免出现两份不一致的凭证。
 */

const TOKEN_KEY = 'zhichi.admin.token'

export function readToken(): string | null {
  try {
    return window.localStorage.getItem(TOKEN_KEY)
  } catch {
    // 隐私模式 / 存储被禁用：视为未登录，登录后本轮刷新仍可用
    return null
  }
}

export function writeToken(token: string): void {
  try {
    window.localStorage.setItem(TOKEN_KEY, token)
  } catch {
    // 写入失败不抛出：token 仍在内存态（Pinia）中，当轮可用
  }
}

export function clearToken(): void {
  try {
    window.localStorage.removeItem(TOKEN_KEY)
  } catch {
    // 同上，忽略
  }
}
