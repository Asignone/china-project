import { defineStore } from 'pinia'
import { ref } from 'vue'

/**
 * 全局 UI 状态。
 *
 * 只放"界面外观"，不放任何授权事实：
 * `stepUpVisible` 只是弹窗可见性，真正的 step-up 有效性始终由服务端
 * `GET /auth/admin-verify` 与 `403/40302` 决定。
 */
export const useAppStore = defineStore('app', () => {
  const sidebarCollapsed = ref(false)
  const stepUpVisible = ref(false)

  function toggleSidebar(): void {
    sidebarCollapsed.value = !sidebarCollapsed.value
  }

  function openStepUp(): void {
    stepUpVisible.value = true
  }

  function closeStepUp(): void {
    stepUpVisible.value = false
  }

  return { sidebarCollapsed, stepUpVisible, toggleSidebar, openStepUp, closeStepUp }
})
