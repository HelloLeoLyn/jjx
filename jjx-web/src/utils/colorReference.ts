/** 三套独立参考色卡。只提供屏幕近似色，不写业务字典（dev-20261212-007）。 */
export type ColorReferenceBook = 'ral-classic' | 'pantone-c' | 'pantone-u'
export type ColorReferenceFilter = ColorReferenceBook | 'all'
export interface ColorReference {
  book: ColorReferenceBook
  code: string
  hex: string
  name?: string
}

let pendingCatalog: Promise<ColorReference[]> | undefined

/** 数据只在查色弹窗打开后加载；失败清除缓存，允许重试。 */
export function loadColorReferences(): Promise<ColorReference[]> {
  if (!pendingCatalog) {
    pendingCatalog = Promise.all([
      import('@/data/color-reference/ral-classic.json'),
      import('@/data/color-reference/pantone-c.json'),
      import('@/data/color-reference/pantone-u.json'),
    ])
      .then(([ral, coated, uncoated]) => [
        ...ral.default.map((row) => ({ ...row, book: 'ral-classic' as const })),
        ...coated.default.map((row) => ({ ...row, book: 'pantone-c' as const })),
        ...uncoated.default.map((row) => ({ ...row, book: 'pantone-u' as const })),
      ])
      .catch((error) => {
        pendingCatalog = undefined
        throw error
      })
  }
  return pendingCatalog
}

function normalize(value: string) {
  return value
    .trim()
    .toUpperCase()
    .replace(/^(?:PANTONE|PMS|RAL)\s*-?\s*/, '')
    .replace(/[\s_-]+/g, '')
}

export function inferColorReferenceBook(value: string): ColorReferenceBook | undefined {
  const text = value.trim().toUpperCase()
  if (/^RAL[\s-]*\d{4}$/.test(text)) return 'ral-classic'
  const normalized = normalize(text)
  if (/^(?:PANTONE|PMS)\b/.test(text) || /\d/.test(normalized)) {
    if (normalized.endsWith('C')) return 'pantone-c'
    if (normalized.endsWith('U')) return 'pantone-u'
  }
  return undefined
}

export function searchColorReferences(
  catalog: readonly ColorReference[],
  keyword: string,
  book: ColorReferenceFilter = 'all'
): ColorReference[] {
  const filter = book === 'all' ? inferColorReferenceBook(keyword) : book
  const available = catalog.filter((row) => !filter || row.book === filter)
  const query = normalize(keyword)
  if (!query) return available
  // 裸数字精确命中时同时返回 C/U，不把 186 误命中为 1865 等相近编号。
  const exact = available.filter((row) => {
    const code = normalize(row.code)
    return code === query || (row.book !== 'ral-classic' && code.slice(0, -1) === query)
  })
  if (exact.length) return exact
  return available.filter(
    (row) => normalize(row.code).includes(query) || normalize(row.name || '').includes(query)
  )
}

export function colorReferenceRgb(hex: string): string {
  if (!/^#[0-9a-f]{6}$/i.test(hex)) return ''
  return [1, 3, 5].map((offset) => parseInt(hex.slice(offset, offset + 2), 16)).join(', ')
}
