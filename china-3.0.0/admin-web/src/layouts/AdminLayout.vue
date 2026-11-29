<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { buildMenuGroups } from '@/router/routes'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import type { StepUpStatus } from '@/types/auth'
import { formatServerDateTime } from '@/utils/format'
import { requestStepUp } from '@/utils/stepUpGate'

/**
 * 后台基础布局：侧边栏（分组）/ 顶部栏 / 面包屑 / 主内容区 / 退出 / step-up 状态提示。
 *
 * 状态提示是"服务端状态的镜像"：进入时查一次，验证后刷新一次，
 * 每次重新进页面都会重新查，不把结果当成长期有效的授权凭据。
 */
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const app = useAppStore()

const stepUpStatus = ref<StepUpStatus | null>(null)
const stepUpLoading = ref(false)

const menus = computed(() => buildMenuGroups(auth.account?.roles ?? []))
/** 详情页通过 meta.activeMenu 高亮所属列表，而不是让菜单失焦 */
const activeMenu = computed(() => route.meta.activeMenu ?? route.path)

interface Crumb {
  title: string
  to?: { name: string }
}

const breadcrumbs = computed<Crumb[]>(() => {
  const crumbs: Crumb[] = []
  for (const record of route.matched) {
    const parent = record.meta.parent
    if (parent) {
      crumbs.push({ title: parent.title, to: { name: parent.name } })
    }
    const title = record.meta.title
    if (title) {
      crumbs.push({ title })
    }
  }
  // 最后一项是当前页，不做链接
  return crumbs.map((crumb, index) =>
    index === crumbs.length - 1 ? { title: crumb.title } : crumb,
  )
})

const stepUpVerified = computed(() => stepUpStatus.value?.verified === true)
const stepUpText = computed(() => {
  const status = stepUpStatus.value
  if (!status) {
    return '验证状态未知'
  }
  if (!status.required) {
    return '免二次验证（服务端配置）'
  }
  if (!status.verified) {
    return '管理员未验证'
  }
  return `已验证至 ${formatServerDateTime(status.expiresAt)}`
})
const stepUpTagType = computed<'success' | 'warning' | 'info'>(() => {
  const status = stepUpStatus.value
  if (!status || !status.required) {
    return 'info'
  }
  return status.verified ? 'success' : 'warning'
})

async function refreshStepUp(): Promise<void> {
  stepUpLoading.value = true
  try {
    stepUpStatus.value = await auth.refreshStepUpStatus()
  } catch {
    stepUpStatus.value = null
  } finally {
    stepUpLoading.value = false
  }
}

async function handleStepUp(): Promise<void> {
  try {
    await requestStepUp()
  } catch {
    // 用户取消，不视为异常
  } finally {
    await refreshStepUp()
  }
}

async function handleLogout(): Promise<void> {
  try {
    await ElMessageBox.confirm(
      '退出后需要重新登录，并重新完成管理员二次验证。',
      '退出管理台',
      { type: 'warning', confirmButtonText: '退出', cancelButtonText: '取消' },
    )
  } catch {
    return
  }

  await auth.logout()
  ElMessage.success('已退出登录')
  await router.replace({ name: 'login' })
}

onMounted(refreshStepUp)
</script>

<template>
  <el-container class="admin-layout">
    <el-aside :width="app.sidebarCollapsed ? '64px' : '208px'" class="admin-layout__aside">
      <div class="admin-layout__brand">
        <span class="admin-layout__logo">执</span>
        <span v-if="!app.sidebarCollapsed" class="admin-layout__brand-text">执瓷管理后台</span>
      </div>
      <el-menu
        :default-active="activeMenu"
        :collapse="app.sidebarCollapsed"
        :collapse-transition="false"
        router
        class="admin-layout__menu"
      >
        <el-menu-item-group
          v-for="group in menus"
          :key="group.key"
          :title="app.sidebarCollapsed ? '' : group.title"
        >
          <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path">
            {{ item.title }}
          </el-menu-item>
        </el-menu-item-group>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="admin-layout__header">
        <div class="admin-layout__header-left">
          <el-button text size="small" @click="app.toggleSidebar()">
            {{ app.sidebarCollapsed ? '展开菜单' : '收起菜单' }}
          </el-button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item v-for="(crumb, index) in breadcrumbs" :key="`${crumb.title}-${index}`" :to="crumb.to">
              {{ crumb.title }}
            </el-breadcrumb-item>
          </el-breadcrumb>
        </div>

        <div class="admin-layout__header-right">
          <el-tag :type="stepUpTagType" size="small" effect="light">{{ stepUpText }}</el-tag>
          <el-button size="small" :loading="stepUpLoading" @click="handleStepUp">
            {{ stepUpVerified ? '重新验证' : '立即验证' }}
          </el-button>
          <el-divider direction="vertical" />
          <span class="admin-layout__user">{{ auth.displayName }}</span>
          <el-button size="small" @click="handleLogout">退出管理</el-button>
        </div>
      </el-header>

      <el-main class="admin-layout__main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.admin-layout {
  min-height: 100vh;
}

.admin-layout__aside {
  display: flex;
  flex-direction: column;
  border-right: 1px solid var(--el-border-color-light);
  background: var(--el-bg-color);
  transition: width 0.2s ease;
}

.admin-layout__brand {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 56px;
  padding: 0 16px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  overflow: hidden;
}

.admin-layout__logo {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 6px;
  background: var(--el-color-primary);
  color: #fff;
  font-size: 14px;
  flex: none;
}

.admin-layout__brand-text {
  font-weight: 600;
  white-space: nowrap;
}

.admin-layout__menu {
  border-right: none;
  flex: 1;
}

.admin-layout__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 56px;
  padding: 0 16px;
  border-bottom: 1px solid var(--el-border-color-light);
  background: var(--el-bg-color);
}

.admin-layout__header-left,
.admin-layout__header-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.admin-layout__user {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.admin-layout__main {
  padding: 16px;
  background: var(--el-fill-color-light);
}
</style>
