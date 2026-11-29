import { ElMessage } from 'element-plus'
import type { Router } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

/**
 * 路由守卫。
 *
 * 职责边界：**只负责用户体验**（该跳登录就跳、该弹验证就弹）；
 * 真正的权限判定在后端——`/api/v1/admin/**` 的角色门与 step-up 拦截器。
 * 因此这里不实现、也不假装实现"前端权限码"。
 */
export function setupGuards(router: Router): void {
  router.beforeEach(async (to) => {
    const auth = useAuthStore()

    if (to.meta.public === true) {
      return true
    }

    if (!auth.token) {
      return { name: 'login', query: { redirect: to.fullPath } }
    }

    if (!auth.sessionLoaded) {
      try {
        await auth.loadSession()
      } catch {
        auth.clearLocal()
        return { name: 'login', query: { redirect: to.fullPath } }
      }
    }

    // 非管理员：立即清会话回登录页（不做"隐藏菜单"式保护）
    if (!auth.isAdmin) {
      auth.clearLocal()
      ElMessage.error('该账号没有后台管理权限')
      return { name: 'login' }
    }

    if (to.meta.requiresStepUp === true) {
      try {
        await auth.ensureStepUp()
      } catch {
        ElMessage.warning('未完成管理员二次验证，已返回工作台')
        return { name: 'dashboard' }
      }
    }

    return true
  })

  router.afterEach((to) => {
    document.title = to.meta.title ? `${to.meta.title} · 执瓷管理后台` : '执瓷管理后台'
  })
}
