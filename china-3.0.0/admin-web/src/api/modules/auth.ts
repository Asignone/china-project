/**
 * 认证接口（严格对应 AuthController 当前实现）。
 *
 * | 方法 | 路径 | 说明 |
 * | --- | --- | --- |
 * | POST | /auth/sms-code | 登录验证码；dev 环境返回 devCode |
 * | POST | /auth/login/phone | 手机号 + 验证码换 JWT；无 refresh token |
 * | GET | /auth/session | 会话恢复；返回 account + admin_verified（服务端实时） |
 * | POST | /auth/admin-verify/sms-code | step-up 发码；**请求体被后端忽略** |
 * | POST | /auth/admin-verify | step-up 校验 |
 * | GET | /auth/admin-verify | step-up 实时状态 |
 * | DELETE | /auth/admin-verify | 撤销当前 jti 的 step-up 会话 |
 * | POST | /auth/logout | JWT 无状态登出；服务端同时撤销 step-up |
 */

import { httpDelete, httpGet, httpPost } from '@/api/http'
import type {
  LoginResult,
  SessionResult,
  SmsCodeResult,
  StepUpStatus,
  StepUpVerifyResult,
} from '@/types/auth'

/** 申请登录验证码。 */
export function sendLoginCode(phone: string): Promise<SmsCodeResult> {
  return httpPost<SmsCodeResult, { phone: string }>('/auth/sms-code', { phone })
}

/** 手机号 + 验证码登录。请求体只传 phone / code，后端不读取任何角色字段。 */
export function loginByPhone(phone: string, code: string): Promise<LoginResult> {
  return httpPost<LoginResult, { phone: string; code: string }>('/auth/login/phone', { phone, code })
}

/** 会话恢复；无 token 时后端返回 401/40101。 */
export function fetchSession(): Promise<SessionResult> {
  return httpGet<SessionResult>('/auth/session')
}

/** step-up 发码：验证码发往该管理员账号绑定的手机号，前端无法指定号码。 */
export function sendStepUpCode(): Promise<{ ttl: number }> {
  return httpPost<{ ttl: number }>('/auth/admin-verify/sms-code')
}

/** step-up 校验。 */
export function verifyStepUp(code: string): Promise<StepUpVerifyResult> {
  return httpPost<StepUpVerifyResult, { code: string }>('/auth/admin-verify', { code })
}

/** step-up 实时状态；每次都打服务端，前端不缓存。 */
export function fetchStepUpStatus(): Promise<StepUpStatus> {
  return httpGet<StepUpStatus>('/auth/admin-verify')
}

/** 撤销当前会话的 step-up（退出管理台前调用，幂等）。 */
export function revokeStepUp(): Promise<boolean> {
  return httpDelete<boolean>('/auth/admin-verify')
}

/** 退出登录（服务端不吊销 JWT，只撤销 step-up）。 */
export function logout(): Promise<boolean> {
  return httpPost<boolean>('/auth/logout')
}
