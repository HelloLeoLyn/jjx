import { DieManagementModeEnum, DieMemberStatusEnum } from '@/enums/engineering/resource'
export interface DieMember {
  key: string
  name: string
  quantity: number
  status: string
  processId?: number
  processName?: string
  drawingNo?: string
  remark?: string
}
export function dieSetText(row: any): string {
  if (row.management_mode === DieManagementModeEnum.SET.value)
    return `1套 · 共${row.quantity ?? '待填'}把`
  if (row.management_mode === DieManagementModeEnum.SINGLE.value) return '1把'
  return row.quantity == null ? '数量/方式待确认' : `${row.quantity}把 · 方式待确认`
}
export function memberCounts(members: DieMember[] = []) {
  const count = (status?: string) =>
    members
      .filter((row) => !status || row.status === status)
      .reduce((sum, row) => sum + Number(row.quantity || 0), 0)
  return {
    recorded: count(),
    missing: count(DieMemberStatusEnum.MISSING.value),
    maintenance: count(DieMemberStatusEnum.MAINTENANCE.value),
  }
}
/** 仅汇总明确关联该项目的清单，未录清单不冒充可用，也不据此阻断其它工序。 */
export function projectMemberSummary(members: DieMember[] = []) {
  const groups = new Map<string, { name: string; available: number; total: number }>()
  for (const member of members) {
    const key = member.processId ? String(member.processId) : 'unassigned'
    const group = groups.get(key) || {
      name: member.processName || '未关联项目',
      available: 0,
      total: 0,
    }
    group.total += Number(member.quantity || 0)
    if (member.status === DieMemberStatusEnum.AVAILABLE.value)
      group.available += Number(member.quantity || 0)
    groups.set(key, group)
  }
  return [...groups.values()]
}
export function draftMember(): DieMember {
  return {
    key: `member_${Date.now()}_${Math.random().toString(36).slice(2)}`,
    name: '',
    quantity: 1,
    status: DieMemberStatusEnum.AVAILABLE.value,
  }
}
