import type { DieRef } from '@/api/product/workSpec'

/** 刀模选择结果：结构与规范 dieRefs/dieRowRefs 的快照一致（编号/名称/位置随规范保存）。 */
export interface DieOption extends DieRef {
  status?: string
}

/**
 * 刀模台账列表返回的是下划线字段（die_no/die_name），规范里存驼峰；
 * 这里统一归一，缺编号或 ID 的行不参与选择（避免再把空编号写进规范）。
 */
export function normalizeDieOption(row: Record<string, any> | null | undefined): DieOption | null {
  if (!row) return null
  const dieId = Number(row.dieId ?? row.die_id)
  const dieNo = String(row.dieNo ?? row.die_no ?? '').trim()
  if (!Number.isFinite(dieId) || !dieNo) return null
  return {
    dieId,
    dieNo,
    dieName: String(row.dieName ?? row.die_name ?? ''),
    location: String(row.location ?? ''),
    status: String(row.status ?? ''),
  }
}
