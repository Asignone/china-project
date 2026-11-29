import { onBeforeUnmount, onMounted, ref, type Ref } from 'vue'

import { ApiError } from '@/api/http'
import { onHttpEvent } from '@/utils/httpEvents'

/**
 * 列表页通用状态机（W3-A 四个新页面共用）。
 *
 * 只封装"加载 / 错误 / 分页 / 页码越界回退 / 409 后重取"这一层，
 * **不碰** DataTable、HTTP 请求层与筛选 UI——W2 已稳定页面保持原样，不因本文件而重构。
 */

export interface PagedPayload<T> {
  list: T[]
  total: number
}

export interface UsePagedListOptions<T, Q> {
  fetcher: (query: Q) => Promise<PagedPayload<T>>
  /** 由页面把筛选条件 + 分页拼成后端要的参数（大小写由各页面照实决定） */
  buildQuery: (page: number, pageSize: number) => Q
  initialPageSize?: number
}

export interface UsePagedListResult<T> {
  rows: Ref<T[]>
  total: Ref<number>
  page: Ref<number>
  pageSize: Ref<number>
  loading: Ref<boolean>
  error: Ref<string | null>
  load: () => Promise<void>
  search: () => void
  setPage: (page: number) => void
  setPageSize: (pageSize: number) => void
}

/** 统一的错误文案映射：40302 提示去验证，50100 提示未上线，其余用后端原文。 */
export function describeApiError(cause: unknown): string {
  if (cause instanceof ApiError) {
    if (cause.isStepUpRequired) {
      return '管理员二次验证已失效，请先在右上角完成验证再重试'
    }
    if (cause.isNotImplemented) {
      return '该接口尚未上线（HTTP 501 / code 50100）'
    }
    return cause.message
  }
  if (cause instanceof Error) {
    return cause.message
  }
  return '加载失败：请确认本地后端已启动（默认 http://127.0.0.1:8080）'
}

export function usePagedList<T, Q>(options: UsePagedListOptions<T, Q>): UsePagedListResult<T> {
  const rows = ref([]) as Ref<T[]>
  const total = ref(0)
  const page = ref(1)
  const pageSize = ref(options.initialPageSize ?? 20)
  const loading = ref(false)
  const error = ref<string | null>(null)

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      const result = await options.fetcher(options.buildQuery(page.value, pageSize.value))
      rows.value = result.list
      total.value = result.total
      // 页码越界（数据被他人改动后总数变少）：回第一页再取一次，最多一次
      if (result.list.length === 0 && result.total > 0 && page.value > 1) {
        page.value = 1
        const retried = await options.fetcher(options.buildQuery(1, pageSize.value))
        rows.value = retried.list
        total.value = retried.total
      }
    } catch (cause) {
      rows.value = []
      total.value = 0
      error.value = describeApiError(cause)
    } finally {
      loading.value = false
    }
  }

  function search(): void {
    page.value = 1
    void load()
  }

  function setPage(next: number): void {
    page.value = next
    void load()
  }

  function setPageSize(size: number): void {
    pageSize.value = size
    page.value = 1
    void load()
  }

  let offConflict: (() => void) | undefined
  onMounted(() => {
    // 409/40901：数据已被他人改动，直接重取当前页
    offConflict = onHttpEvent('conflict', () => {
      void load()
    })
    void load()
  })
  onBeforeUnmount(() => {
    offConflict?.()
  })

  return {
    rows,
    total,
    page,
    pageSize,
    loading,
    error,
    load,
    search,
    setPage,
    setPageSize,
  }
}
