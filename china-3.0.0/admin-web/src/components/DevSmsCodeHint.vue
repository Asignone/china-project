<script setup lang="ts">
/**
 * 开发环境验证码回显（**仅本地开发加载**）。
 *
 * 单独拆成组件并配合 `import.meta.env.DEV` 的条件异步导入，
 * 使生产构建里既没有这个组件、也没有"开发环境固定验证码"这段文案。
 * 后端生产环境本就不会返回 devCode，这里是前端的第二道冗余。
 */
defineProps<{ code: string }>()
</script>

<template>
  <el-alert
    type="success"
    :closable="false"
    :title="`开发环境固定验证码：${code}`"
    description="仅本地开发（vite dev + 后端开发登录开启）可见；生产构建不含该组件。"
  />
</template>
