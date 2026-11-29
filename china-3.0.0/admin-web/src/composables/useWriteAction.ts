import { ElMessage, ElMessageBox } from 'element-plus'
import { ref } from 'vue'

import { ApiError } from '@/api/http'

/**
 * 写操作统一封装（W6-1）。
 *
 * 存在的理由：21 条管理端写操作的交互骨架完全一样——二次确认 → loading → 成功提示 → 刷新列表，
 * 失败时的提示已经有统一去处（`bootstrap/httpHandlers.ts` 按业务码分流）。
 * 如果每个页面各写一遍，最容易漂移的是"哪些错误该就地显示、哪些该全局提示"。
 *
 * 两类错误的分工（与 `http.ts` 的 `routeFailure` 对齐）：
 * - **全局提示**：401/403/404/409/5xx 由 http 层 emit 事件统一弹，本组合式不再重复弹；
 * - **就地显示**：40001/40002… 这类"表单级"错误，http 层刻意**不弹**（避免全局遮罩打断填写），
 *   由本组合式把 `message` 放进 `error`，交给表单就地展示。
 */
export interface WriteActionOptions {
  /** 二次确认文案；不传则不弹确认框（低风险动作） */
  confirm?: string
  /** 确认框标题 */
  title?: string
  /** 成功提示；不传则不提示 */
  success?: string
  /** 危险动作（删除/重置）：确认框用 warning 图标 */
  danger?: boolean
}

export function useWriteAction() {
  const submitting = ref(false)
  /** 表单级错误文案（400xx）；由页面就地展示，不用全局 toast */
  const error = ref<string | null>(null)

  /**
   * 执行一次写操作。
   *
   * @returns 成功返回结果；用户取消或失败返回 `null`（失败原因见 `error` 或全局提示）
   */
  async function run<T>(action: () => Promise<T>, options: WriteActionOptions = {}): Promise<T | null> {
    error.value = null

    if (options.confirm) {
      try {
        await ElMessageBox.confirm(options.confirm, options.title ?? '确认操作', {
          type: options.danger ? 'warning' : 'info',
          confirmButtonText: '确认',
          cancelButtonText: '取消',
          distinguishCancelAndClose: true,
        })
      } catch {
        // 用户取消：不是错误，不提示
        return null
      }
    }

    submitting.value = true
    try {
      const result = await action()
      if (options.success) {
        ElMessage.success(options.success)
      }
      return result
    } catch (cause) {
      // 表单级错误就地显示；其余错误已由 http 层统一提示，这里只兜底文案
      if (cause instanceof ApiError && cause.code > 0 && cause.code < 50000) {
        error.value = cause.message
      } else if (cause instanceof ApiError) {
        error.value = cause.message
      } else {
        error.value = '操作失败，请稍后重试'
      }
      return null
    } finally {
      submitting.value = false
    }
  }

  return { submitting, error, run }
}
