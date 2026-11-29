/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 浏览器侧请求基址，开发环境默认 /api/v1 */
  readonly VITE_API_BASE_URL: string
  /** 仅 dev server：/api 反代目标 */
  readonly VITE_DEV_PROXY_TARGET?: string
  readonly VITE_APP_ENV: 'development' | 'production'
  readonly VITE_APP_TITLE: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
