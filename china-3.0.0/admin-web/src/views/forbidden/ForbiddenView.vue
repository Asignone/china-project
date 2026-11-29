<script setup lang="ts">
import { useRouter } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

/** 403 无权限页：只在后端返回 403/40301 时进入，前端不伪造权限判断。 */
const router = useRouter()
const auth = useAuthStore()

async function backToLogin(): Promise<void> {
  await auth.logout()
  await router.replace({ name: 'login' })
}
</script>

<template>
  <div class="forbidden">
    <el-result
      icon="warning"
      title="403 · 无访问权限"
      sub-title="当前账号没有访问该功能的权限。后台权限由服务端判定，隐藏菜单不等于授权。"
    >
      <template #extra>
        <el-button @click="router.replace({ name: 'dashboard' })">返回工作台</el-button>
        <el-button type="primary" @click="backToLogin">重新登录</el-button>
      </template>
    </el-result>
  </div>
</template>

<style scoped>
.forbidden {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background: var(--el-fill-color-light);
}
</style>
