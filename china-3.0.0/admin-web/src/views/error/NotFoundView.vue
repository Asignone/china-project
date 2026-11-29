<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()
</script>

<template>
  <div class="not-found">
    <el-result icon="info" title="404 · 页面不存在" sub-title="请检查地址，或返回工作台继续操作。">
      <template #extra>
        <el-button type="primary" @click="router.replace({ name: 'dashboard' })">返回工作台</el-button>
      </template>
    </el-result>
  </div>
</template>

<style scoped>
.not-found {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background: var(--el-fill-color-light);
}
</style>
