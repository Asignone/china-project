import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h, ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'

import { ApiError } from '@/api/http'
import { usePagedList, type UsePagedListResult } from '@/composables/usePagedList'

/**
 * 列表状态机：四个新页面共用的加载/错误/分页逻辑。
 * 通过宿主组件挂载来测，保证 onMounted 里的首次加载与 409 监听也真实执行。
 */

interface Row {
  id: number
}

interface TestQuery {
  page: number
  pageSize: number
  keyword?: string
}

function mountHost(fetcher: (query: TestQuery) => Promise<{ list: Row[]; total: number }>) {
  const keyword = ref('')
  let api: UsePagedListResult<Row> | undefined

  const Host = defineComponent({
    setup() {
      api = usePagedList<Row, TestQuery>({
        fetcher,
        buildQuery: (page, pageSize) => {
          const query: TestQuery = { page, pageSize }
          if (keyword.value) {
            query.keyword = keyword.value
          }
          return query
        },
      })
      return () => h('div')
    },
  })

  const wrapper = mount(Host)
  if (!api) {
    throw new Error('composable 未初始化')
  }
  return { wrapper, api, keyword }
}

describe('usePagedList', () => {
  it('挂载即加载，写入 rows / total 并复位 loading', async () => {
    const fetcher = vi.fn().mockResolvedValue({ list: [{ id: 1 }], total: 12 })
    const { wrapper, api } = mountHost(fetcher)

    await flushPromises()

    expect(fetcher).toHaveBeenCalledTimes(1)
    expect(fetcher).toHaveBeenCalledWith({ page: 1, pageSize: 20 })
    expect(api.rows.value).toEqual([{ id: 1 }])
    expect(api.total.value).toBe(12)
    expect(api.loading.value).toBe(false)
    expect(api.error.value).toBeNull()
    wrapper.unmount()
  })

  it('搜索：页码回到 1 并把筛选条件带进查询', async () => {
    const fetcher = vi.fn().mockResolvedValue({ list: [{ id: 1 }], total: 1 })
    const { wrapper, api, keyword } = mountHost(fetcher)
    await flushPromises()

    api.page.value = 3
    keyword.value = '陶'
    api.search()
    await flushPromises()

    expect(api.page.value).toBe(1)
    expect(fetcher).toHaveBeenLastCalledWith({ page: 1, pageSize: 20, keyword: '陶' })
    wrapper.unmount()
  })

  it('空结果：rows 清空但不算错误', async () => {
    const fetcher = vi.fn().mockResolvedValue({ list: [], total: 0 })
    const { wrapper, api } = mountHost(fetcher)
    await flushPromises()

    expect(api.rows.value).toEqual([])
    expect(api.total.value).toBe(0)
    expect(api.error.value).toBeNull()
    wrapper.unmount()
  })

  it('请求失败：写入错误文案并清空数据', async () => {
    const fetcher = vi.fn().mockRejectedValue(new ApiError('无权访问该资源', 40301, 403))
    const { wrapper, api } = mountHost(fetcher)
    await flushPromises()

    expect(api.error.value).toBe('无权访问该资源')
    expect(api.rows.value).toEqual([])
    expect(api.total.value).toBe(0)
    expect(api.loading.value).toBe(false)
    wrapper.unmount()
  })

  it('40302 使用专门文案（引导去验证，而不是笼统失败）', async () => {
    const fetcher = vi
      .fn()
      .mockRejectedValue(new ApiError('需要重新验证管理员身份', 40302, 403))
    const { wrapper, api } = mountHost(fetcher)
    await flushPromises()

    expect(api.error.value).toContain('管理员二次验证已失效')
    wrapper.unmount()
  })

  it('页码越界：回第一页再取一次，最多两次请求', async () => {
    const fetcher = vi
      .fn()
      // 首次加载（第 1 页）正常
      .mockResolvedValueOnce({ list: [{ id: 1 }], total: 30 })
      // 跳到第 5 页：越界，返回空但 total>0
      .mockResolvedValueOnce({ list: [], total: 30 })
      // 回退到第 1 页
      .mockResolvedValueOnce({ list: [{ id: 2 }], total: 30 })
    const { wrapper, api } = mountHost(fetcher)
    await flushPromises()

    api.setPage(5)
    await flushPromises()

    expect(fetcher).toHaveBeenCalledTimes(3)
    expect(api.page.value).toBe(1)
    expect(api.rows.value).toEqual([{ id: 2 }])
    wrapper.unmount()
  })

  it('改每页条数：页码重置为 1 并按新条数取数', async () => {
    const fetcher = vi.fn().mockResolvedValue({ list: [], total: 0 })
    const { wrapper, api } = mountHost(fetcher)
    await flushPromises()

    api.page.value = 2
    api.setPageSize(50)
    await flushPromises()

    expect(api.page.value).toBe(1)
    expect(fetcher).toHaveBeenLastCalledWith({ page: 1, pageSize: 50 })
    wrapper.unmount()
  })
})
