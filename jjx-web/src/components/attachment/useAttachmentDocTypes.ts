import { computed, type ComputedRef, type Ref } from 'vue'
import type { AttachmentDocumentTypeItem } from '@/api/system/attachmentRef'

/**
 * 附件类型（一级分类 + 二级类型）的派生逻辑。
 *
 * 存储是后端 sys_attachment_type 树，读接口把树平铺成 [{code,name,parentCode,sources,hidden}]：
 * 一级分类 parentCode 为空，二级类型带 parentCode / sources。这里只做派生，不写任何数据。
 */
export type SecondaryGroup = { key: string; label: string; options: AttachmentDocumentTypeItem[] }

/**
 * 沿 parentCode 上溯，判断类型是否属于给定一级分类（三级树：ENGINEERING_DOC → 分组 → 叶子）。
 * leafOnly=true 时排除仍有下级的中间分组节点，只认真正可上传的叶子。
 */
export function typeBelongsToCategory(
  documentTypes: AttachmentDocumentTypeItem[],
  code: string | null | undefined,
  categoryCode: string,
  options: { leafOnly?: boolean } = {},
): boolean {
  if (!code) return false
  const byCode = new Map(
    documentTypes.filter((t) => !!t.parentCode).map((t) => [t.code, t]),
  )
  const current = byCode.get(code)
  if (!current) return false
  if (options.leafOnly && documentTypes.some((t) => t.parentCode === code)) return false
  let node: AttachmentDocumentTypeItem | undefined = current
  for (let depth = 0; node && depth < 10; depth += 1) {
    if (node.parentCode === categoryCode) return true
    node = node.parentCode ? byCode.get(node.parentCode) : undefined
  }
  return false
}

/**
 * 限定某来源可选择的一级分类，同时保留完整类型清单供历史引用显示名称。
 * 不在白名单分类下的节点只移除目标来源，不影响它在其它业务来源中的配置。
 */
export function restrictDocumentTypeCategoriesForSource(
  documentTypes: AttachmentDocumentTypeItem[],
  sourceType: string,
  categoryCodes: string[],
): AttachmentDocumentTypeItem[] {
  const allowed = new Set(categoryCodes)
  return documentTypes.map((type) => {
    const selectable =
      allowed.has(type.code) ||
      categoryCodes.some((categoryCode) =>
        typeBelongsToCategory(documentTypes, type.code, categoryCode),
      )
    if (selectable) return type
    return {
      ...type,
      sources: Array.isArray(type.sources)
        ? type.sources.filter((source) => source !== sourceType)
        : [],
    }
  })
}

export function useAttachmentDocTypes(
  documentTypes: Ref<AttachmentDocumentTypeItem[]> | ComputedRef<AttachmentDocumentTypeItem[]>,
  sourceType: Ref<string> | (() => string),
) {
  const source = typeof sourceType === 'function' ? sourceType : () => sourceType.value

  const categories = computed(() => documentTypes.value.filter((t) => !t.parentCode))

  function findType(code?: string | null): AttachmentDocumentTypeItem | null {
    if (!code) return null
    return documentTypes.value.find((t) => !!t.parentCode && t.code === code) || null
  }

  /** 二级 → 一级：用 parentCode，未知/悬空返回 null */
  function parentCategoryOf(t: AttachmentDocumentTypeItem): AttachmentDocumentTypeItem | null {
    if (!t.parentCode) return null
    return categories.value.find((c) => c.code === t.parentCode) || null
  }

  /** 二级编码 → 一级编码（未知返回空串） */
  function categoryKeyOfType(code?: string | null): string {
    const t = findType(code)
    return t?.parentCode || ''
  }

  /** 二级编码 → 一级名（无/未知返回 '—'） */
  function categoryLabelOf(code?: string | null): string {
    const key = categoryKeyOfType(code)
    if (!key) return '—'
    const category = categories.value.find((c) => c.code === key)
    return category ? category.name : key
  }

  /** 二级编码 → 二级名（空='未分类'；未知回退原编码） */
  function secondLabelOf(code?: string | null): string {
    if (!code) return '未分类'
    const t = findType(code)
    return t ? t.name : code
  }

  /** 有下级的节点是分组（三级树的中间层），只能用于展示层级，不能作为上传/选择类型。 */
  const groupCodes = computed(
    () =>
      new Set(
        documentTypes.value.map((t) => t.parentCode).filter((code): code is string => !!code),
      ),
  )

  /** 本来源可选的二级（叶子）：启用 + 未 hidden + 非历史 + 非分组 + sources 含本来源 */
  const selectableTypes = computed(() =>
    documentTypes.value.filter((t) => {
      if (!t.parentCode || t.isActive !== 1 || t.hidden || t.legacy === 1) return false
      if (groupCodes.value.has(t.code)) return false
      const sources = t.sources
      if (!Array.isArray(sources)) return true
      return sources.includes(source())
    }),
  )

  /** 两级形态：按一级分组，组内为可选二级 */
  const groupedSelectableTypes = computed<SecondaryGroup[]>(() => {
    const groups = new Map<string, SecondaryGroup>()
    for (const t of selectableTypes.value) {
      const parent = parentCategoryOf(t)
      const key = parent?.code || t.parentCode || '__unknown__'
      let group = groups.get(key)
      if (!group) {
        group = { key, label: parent?.name || '未分类', options: [] }
        groups.set(key, group)
      }
      group.options.push(t)
    }
    return Array.from(groups.values())
  })

  /** 一级选项（= 本来源可选二级所属的一级） */
  const selectableCategories = computed(() =>
    groupedSelectableTypes.value
      .filter((g) => g.key !== '__unknown__')
      .map((g) => ({ key: g.key, label: g.label })),
  )

  /** 二级下拉的组选项：选了某一级则只给该组，否则给全部 */
  function secondaryGroupsFor(categoryKey: string): SecondaryGroup[] {
    return categoryKey ? groupedSelectableTypes.value.filter((g) => g.key === categoryKey) : groupedSelectableTypes.value
  }

  return {
    parentCategoryOf,
    categoryKeyOfType,
    categoryLabelOf,
    secondLabelOf,
    selectableTypes,
    groupedSelectableTypes,
    selectableCategories,
    secondaryGroupsFor,
  }
}
