/** 转工单草稿只保存在当前浏览器会话；不写业务数据。 */
export interface PlanConversionDraft {
  plan: Record<string, any>
  rows: Record<string, any>[]
  createInk: boolean
}
const prefix = 'jjx:plan-conversion:'
const lifetime = 4 * 60 * 60 * 1000
export function savePlanConversionDraft(draft: PlanConversionDraft): string {
  const token = crypto.randomUUID()
  sessionStorage.setItem(prefix + token, JSON.stringify({ ...draft, expiresAt: Date.now() + lifetime }))
  return token
}
export function readPlanConversionDraft(token: string): PlanConversionDraft | null {
  if (!/^[a-zA-Z0-9-]{1,64}$/.test(token)) return null
  const raw = sessionStorage.getItem(prefix + token)
  if (!raw) return null
  try {
    const draft = JSON.parse(raw)
    if (draft.expiresAt > Date.now() && draft.plan?.orderId && Array.isArray(draft.rows)
        && draft.rows.length && draft.rows.every((row: unknown) => row && typeof row === 'object'))
      return { plan: draft.plan, rows: draft.rows, createInk: draft.createInk === true }
  } catch { /* 已过期或损坏的会话草稿不恢复。 */ }
  discardPlanConversionDraft(token)
  return null
}
export function discardPlanConversionDraft(token: string) {
  sessionStorage.removeItem(prefix + token)
}
