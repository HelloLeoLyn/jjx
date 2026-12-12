/**
 * 存放位置候选归一化（任务码 dev-20261212-008）。
 *
 * 四类存放位置（油墨罐位/网框/菲林片/刀模）仍是自由文本，不做库位主数据、不校验格式。
 * 这里只做候选展示用的轻量处理：trim、全角转半角、忽略大小写去重，保持后端给的
 * 「最近使用倒序」，最多 10 条。
 */

/** 全角字符（！-～）转半角，全角空格转普通空格；只用于比较与去重，不改用户原始输入。 */
export function normalizeLocation(value: unknown): string {
  return String(value ?? '')
    .replace(/[\uFF01-\uFF5E]/g, (char) => String.fromCharCode(char.charCodeAt(0) - 0xfee0))
    .replace(/\u3000/g, ' ')
    .trim()
    .toLowerCase()
}

/**
 * 候选去重：保留首次出现的原始写法（已 trim），按归一化值忽略大小写/全角差异去重。
 * 顺序沿用入参（后端按最近使用倒序），默认最多 10 条。
 */
export function recentLocationOptions(candidates: readonly unknown[] | null | undefined, limit = 10): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const candidate of candidates ?? []) {
    const text = String(candidate ?? '').trim()
    if (!text) continue
    const key = normalizeLocation(text)
    if (!key || seen.has(key)) continue
    seen.add(key)
    result.push(text)
    if (result.length >= Math.max(1, limit)) break
  }
  return result
}

/** 输入按包含匹配过滤；空输入回退到最近使用的全部候选。 */
export function filterLocations(
  candidates: readonly unknown[] | null | undefined,
  query: string,
  limit = 10,
): string[] {
  const options = recentLocationOptions(candidates, limit)
  const keyword = normalizeLocation(query)
  return keyword ? options.filter((value) => normalizeLocation(value).includes(keyword)) : options
}
