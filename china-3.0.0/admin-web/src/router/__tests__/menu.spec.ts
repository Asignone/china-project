import { describe, expect, it } from 'vitest'

import { buildMenuGroups, routes } from '@/router/routes'

/**
 * 菜单分组（W7 扩充）。
 *
 * 这里守四件事：分组顺序固定、每个分组的菜单项与预期一致、
 * 详情页不进菜单、非管理员看不到任何后台菜单。
 */
describe('侧边栏分组', () => {
  it('按 工作概览 → 交易与服务 → 商家与商品 → 内容运营 → 平台与财务 归位', () => {
    const groups = buildMenuGroups(['admin'])

    expect(groups.map((group) => group.key)).toEqual([
      'overview',
      'trade',
      'business',
      'content',
      'platform',
    ])
    expect(groups.map((group) => group.title)).toEqual([
      '工作概览',
      '交易与服务',
      '商家与商品',
      '内容运营',
      '平台与财务',
    ])
  })

  it('每个分组下的菜单项与预期一致（无重复、无死链）', () => {
    const groups = buildMenuGroups(['admin'])
    const byKey = new Map(groups.map((group) => [group.key, group.items.map((item) => item.path)]))

    expect(byKey.get('overview')).toEqual(['/dashboard'])
    expect(byKey.get('trade')).toEqual(['/orders', '/aftersales', '/disputes'])
    expect(byKey.get('business')).toEqual([
      '/products/audit',
      '/shop-applications',
      '/shops',
      '/accounts',
      '/ops/categories',
    ])
    expect(byKey.get('content')).toEqual([
      '/ops/ads',
      '/ops/coupons',
      '/announcements',
      '/activities',
    ])
    expect(byKey.get('platform')).toEqual(['/finance', '/settings', '/audit-logs'])
  })

  it('每个菜单路径都能匹配到真实路由', () => {
    const paths = new Set<string>()
    const collect = (list: typeof routes): void => {
      for (const route of list) {
        if (route.path.startsWith('/')) {
          paths.add(route.path)
        } else {
          paths.add(`/${route.path}`)
        }
        if (route.children) {
          for (const child of route.children) {
            paths.add(child.path.startsWith('/') ? child.path : `/${child.path}`)
          }
        }
      }
    }
    collect(routes)

    for (const group of buildMenuGroups(['admin'])) {
      for (const item of group.items) {
        expect(paths.has(item.path)).toBe(true)
      }
    }
  })

  it('详情页不进菜单（由列表进入）', () => {
    const allPaths = buildMenuGroups(['admin']).flatMap((group) =>
      group.items.map((item) => item.path),
    )
    expect(allPaths).not.toContain('/products/audit/:id')
    expect(allPaths).not.toContain('/orders/:no')
  })

  it('非管理员看不到任何后台菜单', () => {
    expect(buildMenuGroups([])).toEqual([])
    expect(buildMenuGroups(['customer'])).toEqual([])
    expect(buildMenuGroups(['artisan'])).toEqual([])
  })
})
