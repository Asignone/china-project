import { fileURLToPath, URL } from 'node:url'

import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vitest/config'

/**
 * 测试配置（与构建配置分开，避免测试专用设置混进产物配置）。
 *
 * 原则：
 * 1. 全部测试跑在 jsdom 里，**不发真实网络请求**——HTTP 层用自定义 adapter 注入响应；
 * 2. 不连接任何数据库、不使用真实手机号 / 真实短信 / 真实生产账号；
 * 3. 可重复执行：每个用例重置 Pinia、localStorage 与 httpClient 状态。
 */
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.spec.ts'],
    setupFiles: ['src/test/setup.ts'],
    restoreMocks: true,
    clearMocks: true,
    reporters: ['default'],
  },
})
