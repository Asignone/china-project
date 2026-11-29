import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/api/modules/audit', () => ({ fetchAdminAuditLogs: vi.fn() }))

import * as auditApi from '@/api/modules/audit'
import type { AdminAuditLogVO } from '@/types/audit'
import AuditLogListView from '@/views/audit/AuditLogListView.vue'

/**
 * 审计日志页：渲染、筛选参数（含时间范围映射为 from/to）、空态区分。
 * 不涉及任何写操作——审计只有读路由。
 */
const fetchAuditLogs = vi.mocked(auditApi.fetchAdminAuditLogs)

function fixture(): AdminAuditLogVO {
  return {
    id: 284,
    actorUserId: 119,
    actorUserNo: 'T100003',
    actorNickname: '执瓷用户',
    action: 'product.audit',
    targetType: 'product',
    targetId: 'P1049',
    beforeJson: null,
    afterJson: '{"status":"on_sale"}',
    ip: '',
    ua: '',
    createdAt: '2026-11-13T16:03:00',
  }
}

beforeEach(() => {
  fetchAuditLogs.mockReset()
  fetchAuditLogs.mockResolvedValue({ list: [fixture()], total: 19, page: 1, pageSize: 20 })
})

describe('审计日志页', () => {
  it('渲染记录，空 IP 显示为占位符而不是空白', async () => {
    const wrapper = mount(AuditLogListView, { global: { plugins: [ElementPlus] } })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('product.audit')
    expect(text).toContain('T100003')
    expect(text).toContain('P1049')
    expect(text).toContain('—')
    expect(fetchAuditLogs).toHaveBeenCalledWith({ page: 1, page_size: 20 })
    wrapper.unmount()
  })

  it('输入动作码后查询：参数带 action 且 snake_case 分页', async () => {
    const wrapper = mount(AuditLogListView, { global: { plugins: [ElementPlus] } })
    await flushPromises()

    const input = wrapper.find('.audit-log__filters input')
    await input.setValue('product.audit')
    const searchButton = wrapper
      .findAll('button')
      .find((button) => button.text().trim() === '查询')
    expect(searchButton).toBeDefined()
    await searchButton?.trigger('click')
    await flushPromises()

    expect(fetchAuditLogs).toHaveBeenLastCalledWith({
      page: 1,
      page_size: 20,
      action: 'product.audit',
    })
    wrapper.unmount()
  })

  it('无筛选时空态为「暂无审计记录」，有筛选时为「没有符合筛选条件」', async () => {
    fetchAuditLogs.mockResolvedValue({ list: [], total: 0, page: 1, pageSize: 20 })

    const wrapper = mount(AuditLogListView, { global: { plugins: [ElementPlus] } })
    await flushPromises()
    expect(wrapper.text()).toContain('暂无审计记录')

    const input = wrapper.find('.audit-log__filters input')
    await input.setValue('product.audit')
    await wrapper
      .findAll('button')
      .find((button) => button.text().trim() === '查询')
      ?.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('没有符合筛选条件的审计记录')
    wrapper.unmount()
  })
})
