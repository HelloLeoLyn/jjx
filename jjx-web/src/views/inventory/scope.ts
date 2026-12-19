/** 库存页面复用范围：INVENTORY=库存管理原入口（默认，无额外过滤）；INK=油墨原料入口（服务端强制 INK+WH-INK）。 */
export type InventoryPageScope = 'INK' | 'INVENTORY'

export function isInkPageScope(scope?: string): boolean {
  return scope === 'INK'
}

/** 按范围取按钮权限：油墨入口使用 ink:*，库存入口仍使用 inventory:*。 */
export function scopePermission(
  scope: InventoryPageScope | undefined,
  inkPermission: string,
  inventoryPermission: string
): string[] {
  return isInkPageScope(scope) ? [inkPermission] : [inventoryPermission]
}
