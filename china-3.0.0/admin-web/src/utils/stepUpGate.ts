/**
 * 全局 step-up（管理员二次验证）闸门。
 *
 * 语义（与后端 `AdminStepUpService` 一致，不得美化）：
 * - 验证码发往**当前管理员账号已绑定的同一个手机号**，请求体不参与手机号选择；
 * - 绑定维度是 `(user_id, jti)`，重新登录即新 jti，旧验证立即失效；
 * - 有效期由服务端 `ADMIN_STEP_UP_TTL` 决定，前端不延长、不缓存布尔值；
 * - 因此它只是"同一持有因素的限时会话"，**不是第二因素 / 2FA**。
 *
 * 并发控制：多个并发请求同时收到 40302 时，只弹一个窗口，其余请求共用同一个 Promise。
 */

import { useAppStore } from '@/stores/app'

let pending: Promise<void> | null = null
let settle: { resolve: () => void; reject: (reason: Error) => void } | null = null

/** 请求一次人工验证；同一时间只有一个窗口。 */
export function requestStepUp(): Promise<void> {
  if (pending) {
    return pending
  }
  const appStore = useAppStore()
  pending = new Promise<void>((resolve, reject) => {
    settle = { resolve, reject }
  })
  appStore.openStepUp()
  return pending
}

/** 验证成功：放行等待中的请求。 */
export function completeStepUp(): void {
  const current = settle
  settle = null
  pending = null
  useAppStore().closeStepUp()
  current?.resolve()
}

/** 用户取消：拒绝等待中的请求，调用方按失败处理，不重放。 */
export function cancelStepUp(reason = '未完成管理员二次验证'): void {
  const current = settle
  settle = null
  pending = null
  useAppStore().closeStepUp()
  current?.reject(new Error(reason))
}
