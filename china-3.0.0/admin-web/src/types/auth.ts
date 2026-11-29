/**
 * 认证与会话类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/auth/vo/LoginVO.java` / `UserVM.java` / `SmsCodeVO.java` / `SessionVO.java`
 * - `module/auth/controller/AuthController.java`
 *
 * 关键约束：
 * - `GET /auth/session` 的 `admin_verified` 是**服务端实时状态**（Jackson 注解固定蛇形），
 *   不是前端可缓存的授权事实；前端只把它当作"要不要弹验证框"的提示。
 * - JWT 无 refresh token，`expiresIn` 只是提示值，前端不做续期。
 */

/** 登录用户视图（UserVM）。字段可能为 null 的一律显式声明，避免把 null 当字符串用。 */
export interface UserVM {
  id: number
  userNo: string
  nickname: string
  avatarUrl: string | null
  avatarText: string | null
  /** 138****0001，服务端已脱敏 */
  phoneMask: string
  /** 主角色：admin > artisan > customer */
  role: string
  roles: string[]
  isArtisan: boolean
  isAdmin: boolean
  /** 匠人等级码，非匠人为空串 */
  level: string
  levelText: string
  city: string | null
  artisanName: string
  shopId: string | null
  status: string
  isTest: boolean
}

/** POST /auth/sms-code 响应。devCode 仅在该环境开启开发登录时返回。 */
export interface SmsCodeResult {
  devCode: string | null
  ttl: number
}

/** POST /auth/login/phone 响应。 */
export interface LoginResult {
  token: string
  tokenType: string
  expiresIn: number
  isNew: boolean
  user: UserVM
  account: UserVM
}

/** GET /auth/session 响应；字段名按后端 Jackson 输出（蛇形）。 */
export interface SessionResult {
  account: UserVM
  admin_verified: boolean
}

/** GET /auth/admin-verify 响应：服务端实时状态。 */
export interface StepUpStatus {
  /** 是否启用了强制二次验证（dev 可关闭） */
  required: boolean
  /** 当前 (user_id, jti) 是否存在有效 step-up 会话 */
  verified: boolean
  /** 空串表示无会话 */
  expiresAt: string
}

/** POST /auth/admin-verify 响应。 */
export interface StepUpVerifyResult {
  verified: boolean
  expiresAt: string
}
