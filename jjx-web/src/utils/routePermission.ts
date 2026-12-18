/** 路由 meta.permission 判定：字符串=单权限；数组=任一命中（OR）。 */
export type RoutePermission = string | string[] | null | undefined

export interface RoutePermissionChecker {
  hasPermission: (permission: string) => boolean
  hasAnyPermission: (permissions: string[]) => boolean
}

export function hasRoutePermission(
  required: RoutePermission,
  checker: RoutePermissionChecker
): boolean {
  if (!required) return true
  if (Array.isArray(required)) return required.length === 0 || checker.hasAnyPermission(required)
  return checker.hasPermission(required)
}
