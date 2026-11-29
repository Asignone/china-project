import { fileURLToPath, URL } from 'node:url'

import vue from '@vitejs/plugin-vue'
import { defineConfig, loadEnv } from 'vite'

/**
 * 构建期护栏：名字里带密钥语义的变量**不允许**出现在 VITE_ 前缀下。
 *
 * 原因：VITE_ 变量会被静态注入浏览器产物，任何人打开 devtools 都能读到。
 * 这条检查只挡"误把密钥写进前端配置"这一种错误，不替代后端密钥管理。
 */
const SENSITIVE_ENV_NAME = /(SECRET|PASSWORD|PASSWD|CREDENTIAL|PRIVATE|TOKEN|API_?KEY|ACCESS_?KEY)/i

function assertNoSensitiveViteEnv(env: Record<string, string>): void {
  const leaked = Object.keys(env).filter(
    (key) => key.startsWith('VITE_') && SENSITIVE_ENV_NAME.test(key),
  )
  if (leaked.length > 0) {
    throw new Error(
      `[admin-web] 检测到疑似密钥写进 VITE_ 变量：${leaked.join(', ')}。` +
        'VITE_ 变量会进入浏览器产物，密钥必须留在后端，请改名或移出前端配置。',
    )
  }
}

/**
 * 执瓷 PC 管理后台 · Vite 配置。
 *
 * 约定：
 * 1. 浏览器侧只认 VITE_API_BASE_URL（默认 /api/v1），不写死后端主机名；
 * 2. dev 用 Vite proxy 转发到本地 Spring Boot，避免本地联调被 CORS 干扰
 *    （后端 CORS 配置属禁止修改范围，前端不依赖它）；
 * 3. 生产构建关闭 sourcemap，避免把源码结构暴露到公网；
 * 4. 不与后端 Maven 构建产生任何耦合（本目录独立 pnpm 工程）。
 */
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  assertNoSensitiveViteEnv(env)
  const apiBaseUrl = env.VITE_API_BASE_URL || '/api/v1'
  const proxyTarget = env.VITE_DEV_PROXY_TARGET

  return {
    plugins: [vue()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: false,
      proxy: proxyTarget
        ? {
            [apiBaseUrl]: {
              target: proxyTarget,
              changeOrigin: true,
            },
          }
        : undefined,
    },
    build: {
      outDir: 'dist',
      sourcemap: false,
      chunkSizeWarningLimit: 1500,
      rollupOptions: {
        output: {
          // 把变化频率低的框架依赖拆出去，便于长期缓存（不影响按页懒加载）
          manualChunks: {
            vue: ['vue', 'vue-router', 'pinia'],
            'element-plus': ['element-plus'],
          },
        },
      },
    },
  }
})
