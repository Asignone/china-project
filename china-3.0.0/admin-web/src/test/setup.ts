/**
 * jsdom 缺失的浏览器 API 补丁（Element Plus 表格/弹层/断点用）。
 *
 * 注意：这里**不能用 `vi.fn()`**——vitest 的 `restoreMocks/clearMocks` 会在每个用例前
 * 重置实现，导致 `matchMedia()` 返回 undefined，Element Plus 内部读 `.matches` 时崩溃。
 * 因此一律使用普通函数。
 */

class ResizeObserverStub {
  observe(): void {
    /* noop */
  }
  unobserve(): void {
    /* noop */
  }
  disconnect(): void {
    /* noop */
  }
}

function createMediaQueryList(query: string): MediaQueryList {
  return {
    matches: false,
    media: query,
    onchange: null,
    addListener: () => undefined,
    removeListener: () => undefined,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
    dispatchEvent: () => false,
  } as unknown as MediaQueryList
}

if (!('ResizeObserver' in globalThis)) {
  Object.defineProperty(globalThis, 'ResizeObserver', {
    value: ResizeObserverStub,
    writable: true,
  })
}

if (typeof window !== 'undefined' && typeof window.matchMedia !== 'function') {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: (query: string) => createMediaQueryList(query),
  })
}
