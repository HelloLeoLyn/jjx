import {
  InkBatchPurposeEnum,
  InkBatchStatusEnum,
  InkSourceTypeEnum,
} from '@/enums/product/inkBatch'

export function formatGrams(value: unknown): string {
  const number = Number(value)
  return value == null || value === '' || !Number.isFinite(number)
    ? '—'
    : number.toLocaleString('zh-CN', { maximumFractionDigits: 3 })
}

export function isHexColor(value: unknown): value is string {
  return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value)
}

export function colorSwatchStyle(value: unknown) {
  return isHexColor(value)
    ? { backgroundColor: value, border: '1px solid var(--el-border-color)' }
    : { backgroundColor: 'transparent', border: '1px dashed var(--el-border-color)' }
}

const fieldLabels: Record<string, string> = {
  tankNo: '存放位置',
  locationId: '位置档案编号',
  slotNo: '小格号',
  colorNo: '色号',
  colorSample: '屏幕色值',
  colorSampleNote: '色样说明',
  machineType: '机种',
  productId: '产品档案编号',
  productName: '产品名称',
  sourceType: '来源类型',
  sourceId: '来源档案编号',
  sourceNo: '来源单号',
  sourceProcess: '来源工序',
  solvent: '溶剂说明',
  worker: '调墨员',
  mixedDate: '调墨日期',
  remainingGrams: '剩余量',
  totalGrams: '原料合计',
  plannedGrams: '计划调墨量',
  status: '状态',
  purpose: '用途',
  materials: '原料配方',
  materialId: '物料编号',
  name: '原料名称',
  weight: '重量',
  percentage: '配比',
  batchNo: '调配单号',
  batchId: '调配档案编号',
  revision: '修订号',
  location: '历史存放位置',
}

/** 只格式化接口返回的历史快照，不反算库存或产生保存参数。 */
function historyValue(key: string, value: unknown): string {
  if (value == null || value === '') return '未设置'
  if (key === 'status') return InkBatchStatusEnum.getLabel(String(value))
  if (key === 'purpose') return InkBatchPurposeEnum.getLabel(String(value))
  if (key === 'sourceType') return InkSourceTypeEnum.getLabel(String(value))
  if (['remainingGrams', 'totalGrams', 'plannedGrams', 'weight'].includes(key))
    return `${formatGrams(value)} g`
  if (key === 'percentage') return `${value}%`
  if (Array.isArray(value)) {
    if (!value.length) return '无'
    return value.map((item) => historyValue('', item)).join('\n')
  }
  if (typeof value === 'object') {
    return Object.entries(value)
      .map(([field, item]) => `${fieldLabels[field] || field}：${historyValue(field, item)}`)
      .join('，')
  }
  return String(value)
}

export interface HistoryChange {
  field: string
  before: string
  after: string
}

export function batchHistoryChanges(
  before?: Record<string, unknown>,
  after?: Record<string, unknown>
): HistoryChange[] {
  const keys = new Set([...Object.keys(before || {}), ...Object.keys(after || {})])
  return [...keys]
    .filter((key) => {
      if (key === 'history') return false
      const oldValue = before?.[key]
      const newValue = after?.[key]
      const empty = (value: unknown) => value == null || value === ''
      return (
        !(empty(oldValue) && empty(newValue)) &&
        JSON.stringify(oldValue) !== JSON.stringify(newValue)
      )
    })
    .map((key) => ({
      field: fieldLabels[key] || `其他信息（${key}）`,
      before: historyValue(key, before?.[key]),
      after: historyValue(key, after?.[key]),
    }))
}
