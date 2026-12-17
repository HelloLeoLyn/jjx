import type { DictionaryOption } from '@/types/inventory/materialMaster'

export const MAX_MATERIAL_COLORS = 5

/** 读取已存颜色：JSON 数组或历史单值；不拆旧组合标签。 */
export function parseMaterialColorItems(raw?: string | string[] | null): string[] {
  if (Array.isArray(raw)) {
    return raw
      .map((item) => String(item ?? '').trim())
      .filter(Boolean)
  }
  if (raw == null) return []
  const text = String(raw).trim()
  if (!text) return []
  if (text.startsWith('[')) {
    try {
      const parsed = JSON.parse(text)
      if (Array.isArray(parsed)) {
        return parsed
          .map((item) => String(item ?? '').trim())
          .filter(Boolean)
      }
    } catch {
      // 旧数据或坏 JSON 按单值处理
    }
  }
  return [text]
}

function colorLabel(value: string, options?: DictionaryOption[]): string {
  const code = String(value ?? '').trim()
  if (!code) return ''
  return (
    options?.find((option) => option.code === code)?.label ||
    options?.find((option) => option.label === code)?.label ||
    code
  )
}

/** 固定顺序：按字典顺序；字典里没有的旧值排在后面，保留原相对顺序。 */
export function sortMaterialColors(
  labels: string[],
  options?: DictionaryOption[]
): string[] {
  const unique = [...new Set(labels.map((label) => String(label ?? '').trim()).filter(Boolean))]
  if (!options?.length) return unique
  const order = new Map(options.map((option, index) => [option.label, index]))
  return unique
    .map((label, index) => ({ label, index }))
    .sort(
      (a, b) =>
        (order.get(a.label) ?? Number.MAX_SAFE_INTEGER) -
          (order.get(b.label) ?? Number.MAX_SAFE_INTEGER) || a.index - b.index
    )
    .map((item) => item.label)
}

/** 把存储值/表单值解析成展示标签列表（历史字典代码会映射为标签）。 */
export function resolveMaterialColorLabels(
  raw?: string | string[] | null,
  options?: DictionaryOption[]
): string[] {
  const items = Array.isArray(raw) ? raw : parseMaterialColorItems(raw)
  return sortMaterialColors(
    items.map((item) => colorLabel(String(item ?? ''), options)),
    options
  )
}

export function normalizeMaterialColorSelection(
  values: string[],
  options?: DictionaryOption[],
  max = MAX_MATERIAL_COLORS
): string[] {
  return sortMaterialColors(
    values.map((value) => colorLabel(value, options)),
    options
  ).slice(0, max)
}

/** 表单提交值：JSON 文本列表（如 ["红","黄绿"]），空列表提交空串。 */
export function serializeMaterialColors(
  raw?: string | string[] | null,
  options?: DictionaryOption[]
): string {
  const labels = resolveMaterialColorLabels(raw, options)
  return labels.length ? JSON.stringify(labels) : ''
}

export function materialColorText(
  raw?: string | string[] | null,
  options?: DictionaryOption[]
): string {
  return resolveMaterialColorLabels(raw, options).join('+')
}
