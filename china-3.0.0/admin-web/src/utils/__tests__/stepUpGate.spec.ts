import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it } from 'vitest'

import { useAppStore } from '@/stores/app'
import { cancelStepUp, completeStepUp, requestStepUp } from '@/utils/stepUpGate'

/**
 * step-up 闸门：并发去重与状态清理。
 *
 * 这是"不出重复弹窗"的唯一实现点，因此单独覆盖：
 * 并发请求必须复用同一个 Promise，取消必须拒绝所有等待者，完成后必须能再次发起。
 */
describe('step-up 闸门', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('并发请求复用同一个 Promise，弹窗只打开一次', async () => {
    const app = useAppStore()

    const first = requestStepUp()
    const second = requestStepUp()

    expect(second).toBe(first)
    expect(app.stepUpVisible).toBe(true)

    completeStepUp()

    await expect(first).resolves.toBeUndefined()
    await expect(second).resolves.toBeUndefined()
    expect(app.stepUpVisible).toBe(false)
  })

  it('用户取消：拒绝全部等待者并关闭弹窗', async () => {
    const app = useAppStore()

    const pending = requestStepUp()
    cancelStepUp()

    await expect(pending).rejects.toThrow('未完成管理员二次验证')
    expect(app.stepUpVisible).toBe(false)
  })

  it('完成后可再次发起新的验证（不残留旧 Promise）', async () => {
    const first = requestStepUp()
    completeStepUp()
    await first

    const second = requestStepUp()
    expect(second).not.toBe(first)

    completeStepUp()
    await expect(second).resolves.toBeUndefined()
  })

  it('无等待者时取消不抛错', () => {
    expect(() => cancelStepUp()).not.toThrow()
  })
})
