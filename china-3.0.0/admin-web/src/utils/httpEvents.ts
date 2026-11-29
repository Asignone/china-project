/**
 * HTTP 层 → UI 层的事件通道。
 *
 * 为什么不用 `http.ts` 直接 import router/store：
 * 那会形成 `http → router → guard → store → api module → http` 的循环依赖，
 * 初始化顺序一旦变化就会出现 undefined。这里让请求层只"广播事实"，
 * 由 `bootstrap/httpHandlers.ts` 在应用启动时接线到路由与提示组件。
 */

export interface HttpEventPayloads {
  /** 40101 / 40102 / 40103 / 40105：会话失效，需清会话并回登录页 */
  unauthorized: { message: string }
  /** 40301：角色不足，进无权限页（与 40302 严格区分） */
  forbidden: { message: string }
  /** 40901：状态冲突，提示并刷新数据 */
  conflict: { message: string }
  /** 普通提示（404 / 501 / 5xx 等） */
  notify: { message: string; type: 'error' | 'warning' | 'info' | 'success' }
}

type Payload<K extends keyof HttpEventPayloads> = HttpEventPayloads[K]
type Handler<K extends keyof HttpEventPayloads> = (payload: Payload<K>) => void
type AnyPayload = HttpEventPayloads[keyof HttpEventPayloads]
type AnyHandler = (payload: AnyPayload) => void

const listeners = new Map<keyof HttpEventPayloads, Set<AnyHandler>>()

export function onHttpEvent<K extends keyof HttpEventPayloads>(
  event: K,
  handler: Handler<K>,
): () => void {
  const bucket = listeners.get(event) ?? new Set<AnyHandler>()
  // 泛型只影响调用方签名，运行期都是同一条回调；此处收窄由 emit 侧保证
  bucket.add(handler as unknown as AnyHandler)
  listeners.set(event, bucket)
  return () => {
    bucket.delete(handler as unknown as AnyHandler)
  }
}

export function emitHttpEvent<K extends keyof HttpEventPayloads>(
  event: K,
  payload: Payload<K>,
): void {
  const bucket = listeners.get(event)
  if (!bucket) {
    return
  }
  for (const handler of bucket) {
    handler(payload)
  }
}
