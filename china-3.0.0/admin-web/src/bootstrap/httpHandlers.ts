import { ElMessage } from 'element-plus'

import router from '@/router'
import { useAuthStore } from '@/stores/auth'
import { onHttpEvent } from '@/utils/httpEvents'

/**
 * 把请求层广播的事实接到路由与提示组件上。
 *
 * 放在独立的 bootstrap 模块里，是为了避免 `http.ts` 反向 import router/store
 * 造成循环依赖；请求层只负责"分类 + 广播"，跳转与提示属于 UI 职责。
 */
export function setupHttpHandlers(): void {
  onHttpEvent('unauthorized', ({ message }) => {
    const auth = useAuthStore()
    auth.clearLocal()
    ElMessage.warning(message)

    const current = router.currentRoute.value
    if (current.name !== 'login') {
      void router.replace({ name: 'login', query: { redirect: current.fullPath } })
    }
  })

  onHttpEvent('forbidden', ({ message }) => {
    ElMessage.error(message)
    const current = router.currentRoute.value
    if (current.name !== 'forbidden') {
      void router.replace({ name: 'forbidden' })
    }
  })

  onHttpEvent('conflict', ({ message }) => {
    ElMessage.warning(message)
  })

  onHttpEvent('notify', ({ message, type }) => {
    ElMessage({ message, type, duration: 3000, showClose: true })
  })
}
