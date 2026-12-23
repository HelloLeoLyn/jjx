import dayjs from 'dayjs'
import type { FilmPlateUsage } from '@/api/product/film'
import { ScreenPlateUsageStateEnum } from '@/enums/engineering/resource'

/** 色版行的可信版本号：逐行来源版本优先，单版本来源才回退来源头部，混合/缺失不共用头部版本。 */
export function plateStyleVersionNo(source: any, style: any): number | null {
  const rowVersion = positiveVersion(style?.versionNo)
  if (rowVersion != null) return rowVersion
  const rows = Array.isArray(source?.styles) ? source.styles : []
  if (rows.some((item: any) => positiveVersion(item?.versionNo) != null)) return null
  return positiveVersion(source?.filmVersionNo)
}

export function plateStyleVersionLabel(source: any, style: any): string {
  const version = plateStyleVersionNo(source, style)
  return version == null ? '版本未记录' : `V${version}`
}

function positiveVersion(value: unknown): number | null {
  if (value == null || value === '') return null
  const version = Number(value)
  return Number.isFinite(version) && version > 0 ? version : null
}

/** 网版/占用时间统一显示到分钟；SQL 字符串、ISO 字符串都兼容。 */
export function plateTime(value?: string | null): string {
  if (value == null || value === '') return '—'
  const normalized = String(value).trim().replace('T', ' ').replace(/\.\d+$/, '')
  const parsed = dayjs(normalized)
  return parsed.isValid() ? parsed.format('YYYY-MM-DD HH:mm') : String(value)
}

/** 产品编码和名称相同时只显示一次。 */
export function plateProductText(product?: { productCode?: string | null; productName?: string | null } | null): string {
  const code = String(product?.productCode || '').trim()
  const name = String(product?.productName || '').trim()
  if (!code) return name
  if (!name || name === code) return code
  return `${code} ${name}`
}

export function plateUsageStateLabel(usage?: FilmPlateUsage | null): string {
  if (!usage) return '占用未记录'
  return ScreenPlateUsageStateEnum.getLabel(usage.state) || usage.state || '占用未知'
}

/** 列表摘要：使用中时必须带出真实工单/打样单及工序。 */
export function plateUsageSummary(usage?: FilmPlateUsage | null): string {
  if (!usage) return '占用未记录'
  const lines = plateUsageCompactLines(usage)
  const state = plateUsageStateLabel(usage)
  return lines.length ? `${state}：${lines.join('；')}` : state
}

/** 详情用完整占用明细；生产与打样分别标注单据和工序。 */
export function plateUsageDetailLines(usage?: FilmPlateUsage | null): string[] {
  if (!usage) return []
  const lines: string[] = []
  for (const row of usage.production || []) {
    const time = row.startTime ? `（开始 ${plateTime(row.startTime)}）` : ''
    lines.push(`生产占用：${row.orderNo || '工单未记录'} · ${row.processName || '工序未记录'}${time}`)
  }
  for (const row of usage.samples || []) {
    const round = row.roundNo ? `第${row.roundNo}轮 · ` : ''
    const time = row.startTime ? `（开始 ${plateTime(row.startTime)}）` : ''
    lines.push(`打样占用：${row.orderNo || '打样单未记录'} · ${round}${row.processName || '工序未记录'}${time}`)
  }
  return lines
}

/** 异常原因独立展示；读取失败/资料缺失不伪装空闲。 */
export function plateUsageAnomalyText(usage?: FilmPlateUsage | null): string {
  if (!usage) return '占用资料未记录'
  const anomalies = (usage.anomalies || []).filter(Boolean)
  return anomalies.length ? anomalies.join('；') : '—'
}

function plateUsageCompactLines(usage: FilmPlateUsage): string[] {
  const lines: string[] = []
  for (const row of usage.production || []) {
    lines.push(`生产：${row.orderNo || '工单未记录'} · ${row.processName || '工序未记录'}`)
  }
  for (const row of usage.samples || []) {
    lines.push(`打样：${row.orderNo || '打样单未记录'} · ${row.processName || '工序未记录'}`)
  }
  return lines
}
