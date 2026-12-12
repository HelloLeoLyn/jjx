/**
 * 菲林尺寸解析与格式化（任务码 dev-20261212-011）
 *
 * 存储统一为 `宽*高`：星号分隔、无空格、无单位，例如 `300*400`。
 * 旧自由文本可能有 `300*400`、`300x400`、`300×400`、`300 ✕ 400`、`300 mm * 400 mm` 等写法，
 * 编辑时解析成宽高回填；解析不出来返回 null，由调用方清空并提示，不静默保留旧串。
 */

export interface FilmSizeValue {
  width: number
  height: number
}

/** 宽/高任一为空或 ≤0 时页面统一提示这句。 */
export const FILM_SIZE_REQUIRED_MESSAGE = '请填写尺寸（宽×高，单位 mm）'
/** 旧串解析失败时统一提示这句，并清空回填。 */
export const FILM_SIZE_LEGACY_MESSAGE = '原尺寸格式无法识别，请重新填写'

/** 乘号的各种写法（×、✕、✖、╳、x、X、*、＊、·）。 */
const MULTIPLY_SIGN = /[×✕✖╳xX*＊·]/
/** 单位后缀 mm（大小写均可），解析前去掉。 */
const MILLIMETRE = /mm/gi

export function parseFilmSize(raw?: string | null): FilmSizeValue | null {
  const text = String(raw ?? '').trim()
  if (!text) return null
  const normalized = text
    .replace(/\s+/g, '')
    .replace(MILLIMETRE, '')
    .replace(MULTIPLY_SIGN, '*')
  const matched = /^(\d+)\*(\d+)$/.exec(normalized)
  if (!matched) return null
  const width = Number(matched[1])
  const height = Number(matched[2])
  if (!Number.isSafeInteger(width) || !Number.isSafeInteger(height) || width <= 0 || height <= 0) {
    return null
  }
  return { width, height }
}

export function formatFilmSize(size: FilmSizeValue): string {
  return `${size.width}*${size.height}`
}

/** 非正整数一律视为未填写，保证 v-model 只会出现规范且合法的 `宽*高`。 */
export function toFilmDimension(value?: number | null): number | undefined {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0 ? value : undefined
}
