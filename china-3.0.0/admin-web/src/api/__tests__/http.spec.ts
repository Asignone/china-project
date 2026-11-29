import { AxiosError, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { ApiError, httpClient, httpGet } from '@/api/http'
import { useAppStore } from '@/stores/app'
import { onHttpEvent, type HttpEventPayloads } from '@/utils/httpEvents'
import { clearToken, writeToken } from '@/utils/session'
import { cancelStepUp, completeStepUp } from '@/utils/stepUpGate'

/**
 * 统一请求层的错误分流与 step-up 重放行为。
 *
 * 这里不连任何服务：通过替换 axios adapter 注入响应，覆盖的是**真实拦截器代码**，
 * 包括 401 清理、40301/40302 分离、单次重放、并发去重、409/501/5xx 分流。
 * 真实联调结果不在此处伪造——此处只证明"给定响应时前端行为正确"。
 */

type Adapter = (config: InternalAxiosRequestConfig) => Promise<AxiosResponse>

let calls: InternalAxiosRequestConfig[] = []
let adapter: Adapter = () => Promise.reject(new Error('测试未设置 adapter'))

let recorded: Array<{ name: keyof HttpEventPayloads; payload: unknown }> = []
let offs: Array<() => void> = []

/** 成功响应体（ApiResponse 结构）。 */
const ok =
  (data: unknown): Adapter =>
  async (config) => ({
    data: { code: 0, message: 'ok', data, timestamp: 0 },
    status: 200,
    statusText: 'OK',
    headers: {},
    config,
  })

/** 失败响应体：抛 AxiosError，模拟真实 HTTP 非 2xx。 */
const fail =
  (httpStatus: number, code: number, message: string): Adapter =>
  async (config) => {
    throw new AxiosError('Request failed', 'ERR_BAD_RESPONSE', config, null, {
      data: { code, message, data: null, timestamp: 0 },
      status: httpStatus,
      statusText: '',
      headers: {},
      config,
    })
  }

/** 按顺序返回多个响应；用尽后重复最后一个。 */
function sequence(...steps: Adapter[]): Adapter {
  let index = 0
  return async (config) => {
    const step = steps[index] ?? steps[steps.length - 1]
    index += 1
    if (!step) {
      throw new Error('响应序列为空')
    }
    return step(config)
  }
}

function firstCall(): InternalAxiosRequestConfig {
  const call = calls[0]
  if (!call) {
    throw new Error('没有发出请求')
  }
  return call
}

function eventNames(): string[] {
  return recorded.map((item) => item.name)
}

async function expectApiError(promise: Promise<unknown>): Promise<ApiError> {
  const caught = await promise.then(
    () => null,
    (error: unknown) => error,
  )
  if (!(caught instanceof ApiError)) {
    throw new Error(`应抛出 ApiError，实际：${String(caught)}`)
  }
  return caught
}

beforeEach(() => {
  setActivePinia(createPinia())
  clearToken()
  calls = []
  adapter = () => Promise.reject(new Error('测试未设置 adapter'))
  httpClient.defaults.adapter = (config) => {
    calls.push(config)
    return adapter(config)
  }

  recorded = []
  offs = []
  const names: Array<keyof HttpEventPayloads> = [
    'unauthorized',
    'forbidden',
    'conflict',
    'notify',
  ]
  for (const name of names) {
    offs.push(
      onHttpEvent(name, (payload) => {
        recorded.push({ name, payload })
      }),
    )
  }
})

afterEach(() => {
  for (const off of offs) {
    off()
  }
  offs = []
})

describe('请求层 · 基础行为', () => {
  it('成功响应直接返回 data，并带上 Bearer token', async () => {
    writeToken('jwt-test')
    adapter = ok({ list: [] })

    await expect(httpGet('/admin/products')).resolves.toEqual({ list: [] })
    expect(firstCall().headers.get('Authorization')).toBe('Bearer jwt-test')
  })

  it('无 token 时不发送 Authorization 头', async () => {
    adapter = ok({ ok: true })

    await httpGet('/auth/session')
    expect(firstCall().headers.get('Authorization')).toBeUndefined()
  })

  it('HTTP 200 但业务码非 0：按业务错误处理，不误判为成功', async () => {
    adapter = async (config) => ({
      data: { code: 40301, message: '无权访问该资源', data: null, timestamp: 0 },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    })

    const error = await expectApiError(httpGet('/admin/products'))
    expect(error.code).toBe(40301)
    expect(eventNames()).toEqual(['forbidden'])
  })
})

describe('请求层 · 401 会话失效', () => {
  it('40101：广播 unauthorized，且不重放请求', async () => {
    adapter = fail(401, 40101, '未认证或登录已过期')

    const error = await expectApiError(httpGet('/admin/products'))

    expect(error.code).toBe(40101)
    expect(error.httpStatus).toBe(401)
    expect(eventNames()).toEqual(['unauthorized'])
    expect(calls).toHaveLength(1)
  })

  it('40105 账号禁用：同样清会话，文案区分', async () => {
    adapter = fail(401, 40105, '账号已被禁用或注销')

    await expectApiError(httpGet('/x'))

    const notify = recorded.find((item) => item.name === 'unauthorized')
    expect(notify).toBeDefined()
    expect(notify?.payload).toMatchObject({ message: '账号已被禁用或注销' })
  })
})

describe('请求层 · 40301 与 40302 必须分开', () => {
  it('40301 只进无权限分支，不触发 step-up', async () => {
    const app = useAppStore()
    const openSpy = vi.spyOn(app, 'openStepUp')
    adapter = fail(403, 40301, '无权访问该资源')

    const error = await expectApiError(httpGet('/admin/products'))

    expect(error.code).toBe(40301)
    expect(eventNames()).toEqual(['forbidden'])
    expect(openSpy).not.toHaveBeenCalled()
    expect(calls).toHaveLength(1)
  })

  it('40302 唤起验证，成功后原请求重放一次', async () => {
    const app = useAppStore()
    adapter = sequence(fail(403, 40302, '需要重新验证管理员身份'), ok({ total: 22 }))

    const promise = httpGet('/admin/products')
    await vi.waitFor(() => {
      expect(app.stepUpVisible).toBe(true)
    })
    completeStepUp()

    await expect(promise).resolves.toEqual({ total: 22 })
    expect(calls).toHaveLength(2)
  })

  it('重放后仍是 40302：不再弹窗、不再重放，按失败返回', async () => {
    const app = useAppStore()
    const openSpy = vi.spyOn(app, 'openStepUp')
    adapter = sequence(
      fail(403, 40302, '需要重新验证管理员身份'),
      fail(403, 40302, '需要重新验证管理员身份'),
    )

    const promise = httpGet('/admin/products')
    await vi.waitFor(() => {
      expect(app.stepUpVisible).toBe(true)
    })
    completeStepUp()

    const error = await expectApiError(promise)
    expect(error.code).toBe(40302)
    expect(calls).toHaveLength(2)
    expect(openSpy).toHaveBeenCalledTimes(1)
  })

  it('并发 40302：只弹一次验证窗，全部请求各自重放一次', async () => {
    const app = useAppStore()
    const openSpy = vi.spyOn(app, 'openStepUp')
    adapter = sequence(
      fail(403, 40302, '需要重新验证管理员身份'),
      fail(403, 40302, '需要重新验证管理员身份'),
      ok({ id: 'a' }),
      ok({ id: 'b' }),
    )

    const first = httpGet('/a')
    const second = httpGet('/b')

    await vi.waitFor(() => {
      expect(app.stepUpVisible).toBe(true)
    })
    completeStepUp()

    const [a, b] = await Promise.all([first, second])
    expect(a).toEqual({ id: 'a' })
    expect(b).toEqual({ id: 'b' })
    expect(openSpy).toHaveBeenCalledTimes(1)
    expect(calls).toHaveLength(4)
  })

  it('用户取消验证：原请求按失败返回，且不重放', async () => {
    const app = useAppStore()
    adapter = fail(403, 40302, '需要重新验证管理员身份')

    const promise = httpGet('/admin/products')
    await vi.waitFor(() => {
      expect(app.stepUpVisible).toBe(true)
    })
    cancelStepUp()

    const error = await expectApiError(promise)
    expect(error.message).toContain('未完成管理员二次验证')
    expect(calls).toHaveLength(1)
  })
})

describe('请求层 · 409 / 501 / 5xx / 网络错误', () => {
  it('40901：广播 conflict，不按成功处理', async () => {
    adapter = fail(409, 40901, '当前状态不允许该操作')

    const error = await expectApiError(httpGet('/admin/products/1/audit'))

    expect(error.isConflict).toBe(true)
    expect(eventNames()).toEqual(['conflict'])
    const conflict = recorded.find((item) => item.name === 'conflict')
    expect(conflict?.payload).toMatchObject({ message: '当前状态不允许该操作' })
  })

  it('50100：标记为未实现，提示"尚未上线"而非"加载失败"', async () => {
    adapter = fail(501, 50100, '接口尚未实现')

    const error = await expectApiError(httpGet('/admin/accounts'))

    expect(error.isNotImplemented).toBe(true)
    expect(eventNames()).toEqual(['notify'])
    const notify = recorded.find((item) => item.name === 'notify')
    expect(notify?.payload).toMatchObject({ type: 'info' })
  })

  it('5xx：统一提示，可重试语义由页面保留', async () => {
    adapter = fail(500, 50000, '服务暂时不可用，请稍后重试')

    const error = await expectApiError(httpGet('/admin/products'))

    expect(error.httpStatus).toBe(500)
    expect(eventNames()).toEqual(['notify'])
    const notify = recorded.find((item) => item.name === 'notify')
    expect(notify?.payload).toMatchObject({ message: '服务暂时不可用，请稍后重试', type: 'error' })
  })

  it('网络不通：code=0 且提示网络异常，不冒充后端业务错误', async () => {
    adapter = (config) => Promise.reject(new AxiosError('Network Error', 'ERR_NETWORK', config))

    const error = await expectApiError(httpGet('/admin/products'))

    expect(error.code).toBe(0)
    expect(error.message).toContain('网络异常')
    expect(eventNames()).toEqual(['notify'])
  })

  it('参数错误（40001）：保留后端文案，不弹全局提示', async () => {
    adapter = fail(400, 40001, '不支持的状态筛选：unknown')

    const error = await expectApiError(httpGet('/admin/products'))

    expect(error.message).toBe('不支持的状态筛选：unknown')
    expect(eventNames()).toEqual([])
  })

  it('短信发送失败（50201）：表单就地提示，不弹全局遮罩', async () => {
    // W5 Stage 1：发码失败是"用户当场能重试"的错误，全局弹窗反而挡住表单
    adapter = fail(502, 50201, '短信发送失败，请稍后重试')

    const error = await expectApiError(httpGet('/admin/products'))

    expect(error.code).toBe(50201)
    expect(error.httpStatus).toBe(502)
    expect(error.message).toBe('短信发送失败，请稍后重试')
    expect(eventNames()).toEqual([])
  })

  it('短信通道不可用（50202）：同样按表单级处理', async () => {
    adapter = fail(503, 50202, '短信服务暂不可用，请稍后重试')

    const error = await expectApiError(httpGet('/admin/products'))

    expect(error.code).toBe(50202)
    expect(eventNames()).toEqual([])
  })
})
