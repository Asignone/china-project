import axios, {
  type AxiosError,
  type AxiosRequestConfig,
  type InternalAxiosRequestConfig,
} from 'axios'

import { BIZ_CODE, type ApiEnvelope } from '@/types/api'
import { emitHttpEvent } from '@/utils/httpEvents'
import { readToken } from '@/utils/session'
import { requestStepUp } from '@/utils/stepUpGate'

/**
 * 统一请求层（唯一 Axios 实例）。
 *
 * 约定：
 * 1. 所有业务接口必须经 {@link request} / {@link httpGet} 等方法发起，组件内禁止裸用 axios；
 * 2. 业务判定以响应体 `code` 为准，HTTP 状态仅用于兜底；
 * 3. **不做**任何字段名自动转换——请求分页参数是 `page_size`，响应分页字段是 `pageSize`，
 *    这是后端既有契约，前端按实际命名声明；
 * 4. `40301`（角色不足）与 `40302`（需 step-up）严格分开：前者进无权限页，后者唤起验证；
 * 5. step-up 成功后原请求**最多重放一次**，并发 40302 共用一个验证窗口。
 */

/** 业务/网络错误统一载体。页面据此区分"可重试"与"不可重试"。 */
export class ApiError extends Error {
  /** 业务码；0 表示没有拿到业务响应（网络/超时） */
  readonly code: number
  /** HTTP 状态码；0 表示请求未到达服务端 */
  readonly httpStatus: number
  readonly data: unknown

  constructor(message: string, code: number, httpStatus: number, data: unknown = null) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.httpStatus = httpStatus
    this.data = data
  }

  /** 接口尚未实现（501/50100），页面应显示"功能尚未上线"而不是"加载失败重试"。 */
  get isNotImplemented(): boolean {
    return this.code === BIZ_CODE.NOT_IMPLEMENTED || this.httpStatus === 501
  }

  /** 需重新完成管理员验证；此时不应提示"重试"而是"验证"。 */
  get isStepUpRequired(): boolean {
    return this.code === BIZ_CODE.STEP_UP_REQUIRED
  }

  /** 状态冲突（如作品已被他人审核）：提示后刷新列表即可，不是错误重试。 */
  get isConflict(): boolean {
    return this.code === BIZ_CODE.CONFLICT
  }
}

/** 参数级错误：由表单就地提示，不再弹全局消息，避免重复打扰。 */
const FORM_LEVEL_CODES = new Set<number>([
  BIZ_CODE.INVALID_PARAM,
  BIZ_CODE.CODE_WRONG,
  40004, // CODE_EXPIRED
  40005, // CODE_LOCKED
  40006, // CODE_TOO_FREQUENT
  40303, // PHONE_NOT_ALLOWED
  40304, // REAL_ACCOUNT_DENIED
  40310, // DEV_LOGIN_DISABLED
  50201, // SMS_SEND_FAILED（W5）：发码失败属表单级，就地提示"稍后重试"
  50202, // SMS_PROVIDER_UNAVAILABLE（W5）：同上，不弹全局遮罩
])

interface RetriableConfig extends InternalAxiosRequestConfig {
  /** step-up 重放标记：置位后不再第二次弹窗，杜绝无限重放 */
  _stepUpRetried?: boolean
}

const NETWORK_ERROR_MESSAGE = '网络异常：请确认本地后端已启动（默认 http://127.0.0.1:8080）'

export const httpClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  timeout: 20000,
  withCredentials: false,
  headers: { Accept: 'application/json' },
})

httpClient.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = readToken()
  if (token) {
    config.headers.set('Authorization', `Bearer ${token}`)
  }
  return config
})

httpClient.interceptors.response.use(
  (response) => {
    const body = response.data as ApiEnvelope<unknown> | undefined
    if (!body || typeof body.code !== 'number') {
      return Promise.reject(
        new ApiError('响应不符合接口约定（缺少 code 字段）', BIZ_CODE.INTERNAL_ERROR, response.status),
      )
    }
    if (body.code === BIZ_CODE.OK) {
      return response
    }
    // 后端目前不会用 HTTP 200 携带错误码，这里按契约兜底
    const apiError = new ApiError(
      body.message || '请求失败',
      body.code,
      response.status,
      body.data,
    )
    routeFailure(apiError)
    return Promise.reject(apiError)
  },
  async (error: AxiosError<ApiEnvelope<unknown>>) => {
    const config = error.config as RetriableConfig | undefined
    const response = error.response
    const body = response?.data
    const apiError =
      body && typeof body.code === 'number'
        ? new ApiError(body.message || '请求失败', body.code, response?.status ?? 0, body.data)
        : new ApiError(
            error.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : NETWORK_ERROR_MESSAGE,
            0,
            response?.status ?? 0,
          )

    // 40302：唤起全局验证，成功后**原请求重放一次**
    if (apiError.code === BIZ_CODE.STEP_UP_REQUIRED && config && !config._stepUpRetried) {
      config._stepUpRetried = true
      try {
        await requestStepUp()
      } catch {
        return Promise.reject(
          new ApiError('未完成管理员二次验证，操作已取消', apiError.code, apiError.httpStatus),
        )
      }
      return httpClient.request(config)
    }

    routeFailure(apiError)
    return Promise.reject(apiError)
  },
)

/** 按业务码/状态码分流：会话、无权限、冲突、其他提示。 */
function routeFailure(error: ApiError): void {
  const { code, httpStatus, message } = error

  if (
    code === BIZ_CODE.UNAUTHORIZED ||
    code === BIZ_CODE.TOKEN_INVALID ||
    code === BIZ_CODE.TOKEN_EXPIRED ||
    code === BIZ_CODE.ACCOUNT_DISABLED ||
    httpStatus === 401
  ) {
    emitHttpEvent('unauthorized', {
      message: code === BIZ_CODE.ACCOUNT_DISABLED ? '账号已被禁用或注销' : '登录已过期，请重新登录',
    })
    return
  }

  if (code === BIZ_CODE.FORBIDDEN) {
    emitHttpEvent('forbidden', { message: '当前账号无权访问该功能' })
    return
  }

  // 40302 正常已在拦截器内处理；此处是"重放过一次仍失败"的兜底
  if (code === BIZ_CODE.STEP_UP_REQUIRED) {
    emitHttpEvent('notify', { message: '管理员验证已失效，请重新验证', type: 'warning' })
    return
  }

  if (code === BIZ_CODE.NOT_FOUND) {
    emitHttpEvent('notify', { message: '请求的资源不存在', type: 'warning' })
    return
  }

  if (code === BIZ_CODE.CONFLICT) {
    emitHttpEvent('conflict', { message: message || '数据状态已变化，正在刷新' })
    return
  }

  if (code === BIZ_CODE.NOT_IMPLEMENTED) {
    emitHttpEvent('notify', { message: '该功能尚未上线', type: 'info' })
    return
  }

  // 业务码优先于"通用 5xx"：50201/50202 属于"表单动作失败"，必须把后端的具体文案
  // 就地显示（"短信发送失败，请稍后重试"），不能被通用"服务暂时不可用"覆盖。
  if (FORM_LEVEL_CODES.has(code)) {
    return
  }

  if (httpStatus >= 500) {
    emitHttpEvent('notify', { message: '服务暂时不可用，请稍后重试', type: 'error' })
    return
  }

  emitHttpEvent('notify', { message: message || '请求失败', type: 'error' })
}

/** 统一入口：成功时直接返回 `data`，失败抛 {@link ApiError}。 */
export async function request<T>(config: AxiosRequestConfig): Promise<T> {
  const response = await httpClient.request<ApiEnvelope<T>>(config)
  return response.data.data
}

export function httpGet<T, P = Record<string, unknown>>(url: string, params?: P): Promise<T> {
  return request<T>({ method: 'GET', url, params })
}

export function httpPost<T, B = unknown>(url: string, data?: B): Promise<T> {
  return request<T>({ method: 'POST', url, data })
}

/**
 * PATCH（W6-1 写操作接线）。
 *
 * 为什么单独暴露：后端部分写接口用 PATCH（公告/活动/平台设置的部分更新），
 * 语义是"只改传入字段"，不能图省事用 POST 覆盖——那会把未传字段清空。
 */
export function httpPatch<T, B = unknown>(url: string, data?: B): Promise<T> {
  return request<T>({ method: 'PATCH', url, data })
}

/** PUT（券适用范围用整单覆盖语义；W6-1 暂未接线，先提供统一入口）。 */
export function httpPut<T, B = unknown>(url: string, data?: B): Promise<T> {
  return request<T>({ method: 'PUT', url, data })
}

export function httpDelete<T>(url: string): Promise<T> {
  return request<T>({ method: 'DELETE', url })
}
