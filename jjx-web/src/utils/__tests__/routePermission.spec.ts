import { describe, expect, it } from 'vitest'
import { hasRoutePermission } from '../routePermission'
import { constantRoutes } from '@/router'

function checker(permissions: string[]) {
  return {
    hasPermission: (permission: string) => permissions.includes(permission),
    hasAnyPermission: (required: string[]) => required.some((permission) => permissions.includes(permission)),
  }
}

describe('工单用料计算入口权限（dev-20261218-004）', () => {
  it('数组权限任一命中即可访问：销售来源权限与生产权限均为 OR', () => {
    const required = ['production:order:view', 'sales:order:view']

    expect(hasRoutePermission(required, checker(['sales:order:view']))).toBe(true)
    expect(hasRoutePermission(required, checker(['production:order:view']))).toBe(true)
    expect(hasRoutePermission(required, checker(['sales:order:edit']))).toBe(false)
    expect(hasRoutePermission(required, checker([]))).toBe(false)
    expect(hasRoutePermission('production:order:view', checker(['production:order:view']))).toBe(true)
  })

  it('用料计算路由以 OR 权限放行销售与生产，不把销售用户扩大到生产权限', () => {
    const parent = constantRoutes.find((route) => route.path === '/production-material')
    const calculation = parent?.children?.find((route) => route.path === 'calculation')

    expect(calculation?.meta?.permission).toEqual([
      'production:order:view',
      'sales:order:view',
    ])
  })
})
