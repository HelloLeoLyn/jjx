/**
 * 销售表单校验失败的公共提示口径（dev-20261211-014 / dev-20261215-008）。
 *
 * 背景：新增/编辑单据页很长，el-form 只在字段下方显示红字；提交按钮在页面底部，
 * 用户看不到上方字段的错误。这里统一取第一条字段错误文案，并用靠近视口中部的 offset 弹 ElMessage。
 */

/** 从 Element Plus validate() 的 reject 对象里取第一条字段错误文案；取不到返回空串。 */
export function firstFieldErrorMessage(error: unknown): string {
  if (!error || typeof error !== 'object') return ''
  for (const value of Object.values(error as Record<string, unknown>)) {
    if (!Array.isArray(value)) continue
    for (const item of value) {
      const message = (item as { message?: unknown } | null)?.message
      if (typeof message === 'string' && message.trim()) return message.trim()
    }
  }
  return ''
}

/** ElMessage 顶部偏移：随视口高度落在中部偏上，长页面/滚动位置下也能看见。 */
export function toastOffset(): number {
  const height = typeof window === 'undefined' ? 0 : window.innerHeight || 0
  if (!height) return 240
  return Math.max(80, Math.round(height * 0.35))
}
