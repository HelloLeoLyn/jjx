import type { AttachmentDocumentTypeItem } from '@/api/system/attachmentRef'

/**
 * 工程图片资料类型 → 部位分组的唯一派生入口（任务码 dev-20261211-015）。
 *
 * 背景：工程技术资料已改为三级树（ENGINEERING_DOC → 部位分组 → 叶子），
 * 但工程图片维护的「资料类型」下拉仍是全部叶子平铺。这里只做展示层派生：
 * 1）按「面板 / 上线 / 下线 / 刀模设计 / 其他」分组；
 * 2）按产品工艺路线里实际存在的部位过滤，刀模设计与其他始终保留；
 * 3）分组优先用字典 categoryName，缺省时按 ENG_ 编码前缀，最后落到「其他」。
 * 选中的编码仍原样写回 row.documentType，不改保存链路。
 */
export type EngineeringImageDocType = Pick<
  AttachmentDocumentTypeItem,
  'code' | 'name' | 'parentCode' | 'categoryName' | 'subTypeName'
>

export type EngineeringImageGroupKey = 'PANEL' | 'UP_LINE' | 'DOWN_LINE' | 'DIE' | 'OTHER'

export interface EngineeringImageTypeOption {
  code: string
  label: string
}

export interface EngineeringImageTypeGroup {
  key: EngineeringImageGroupKey
  label: string
  /** 产品工艺路线里的工序类别；null 表示不受部位过滤（刀模设计/其他）。 */
  processCategory: 'PANEL' | 'UP_LINE' | 'DOWN_LINE' | null
  types: EngineeringImageTypeOption[]
}

/** 工艺路线里能决定图片部位的三类工序类别；其他类别不参与过滤。 */
const PART_PROCESS_CATEGORIES = ['PANEL', 'UP_LINE', 'DOWN_LINE'] as const

/** 展示顺序固定，不随字典 sortOrder 漂移。 */
const GROUP_DEFS: Array<{
  key: EngineeringImageGroupKey
  label: string
  processCategory: 'PANEL' | 'UP_LINE' | 'DOWN_LINE' | null
}> = [
  { key: 'PANEL', label: '面板', processCategory: 'PANEL' },
  { key: 'UP_LINE', label: '上线', processCategory: 'UP_LINE' },
  { key: 'DOWN_LINE', label: '下线', processCategory: 'DOWN_LINE' },
  { key: 'DIE', label: '刀模设计', processCategory: null },
  { key: 'OTHER', label: '其他', processCategory: null },
]

const CATEGORY_GROUPS: Record<string, EngineeringImageGroupKey> = {
  面板: 'PANEL',
  上线: 'UP_LINE',
  下线: 'DOWN_LINE',
  刀模设计: 'DIE',
}

const CODE_PREFIX_GROUPS: Array<[string, EngineeringImageGroupKey]> = [
  ['ENG_PNL_', 'PANEL'],
  ['ENG_UPR_', 'UP_LINE'],
  ['ENG_LWR_', 'DOWN_LINE'],
  ['ENG_DD_', 'DIE'],
]

/** 字典 categoryName 优先；没有可用 categoryName 时按编码前缀；都不命中归「其他」。 */
export function engineeringImageGroupOf(type: EngineeringImageDocType): EngineeringImageGroupKey {
  const category = (type.categoryName || '').trim()
  if (CATEGORY_GROUPS[category]) return CATEGORY_GROUPS[category]
  const code = (type.code || '').trim().toUpperCase()
  const matched = CODE_PREFIX_GROUPS.find(([prefix]) => code.startsWith(prefix))
  return matched ? matched[1] : 'OTHER'
}

/** 下拉选项短名：subTypeName 优先（组内不重复部位），无则用类型名。 */
export function engineeringImageTypeLabel(type: EngineeringImageDocType): string {
  return (type.subTypeName || '').trim() || (type.name || '').trim() || type.code
}

/**
 * 生成分组后的可选类型。
 * availableGroups 为空数组表示不按产品过滤（独立工程图片页保持全量）；
 * 非空时只保留产品实际存在的部位组，刀模设计与其他不参与过滤。
 */
export function buildEngineeringImageTypeGroups(
  types: EngineeringImageDocType[],
  availableGroups: string[] = []
): EngineeringImageTypeGroup[] {
  const allowed = new Set(availableGroups.filter(Boolean))
  const buckets = new Map<EngineeringImageGroupKey, EngineeringImageTypeOption[]>(
    GROUP_DEFS.map((group) => [group.key, []])
  )
  for (const type of types || []) {
    if (!type?.code) continue
    buckets.get(engineeringImageGroupOf(type))!.push({
      code: type.code,
      label: engineeringImageTypeLabel(type),
    })
  }
  return GROUP_DEFS.map((group) => ({ ...group, types: buckets.get(group.key) || [] })).filter(
    (group) =>
      group.types.length > 0 &&
      (group.processCategory === null ||
        allowed.size === 0 ||
        allowed.has(group.processCategory))
  )
}

/** 产品工艺路线 → 现有部位组（去重，固定 面板/上线/下线 顺序）；空数组表示没有可判定部位。 */
export function availableImageGroupsFromRouting(
  items: Array<{ processCategory?: string | null }> | null | undefined
): string[] {
  const found = new Set<string>()
  for (const item of items || []) {
    const category = item?.processCategory
    if (category && (PART_PROCESS_CATEGORIES as readonly string[]).includes(category))
      found.add(category)
  }
  return PART_PROCESS_CATEGORIES.filter((category) => found.has(category))
}
