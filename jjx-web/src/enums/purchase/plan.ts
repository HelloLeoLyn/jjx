import { createNamedEnum } from '@/enums/base'

/** 方案校核结果，与后端 PurchasePlanSchemeStatus 同口径；不表示到货。 */
export const PurchasePlanSchemeStatusEnum = createNamedEnum(
  {
    UNARRANGED: { value: 'UNARRANGED', label: '未安排', tagProps: { type: 'info' } },
    NEEDS_CONFIRMATION: {
      value: 'NEEDS_CONFIRMATION',
      label: '待技术确认',
      tagProps: { type: 'warning' },
    },
    READY: { value: 'READY', label: '已安排', tagProps: { type: 'success' } },
  },
  { type: 'info' }
)

/** 需求物料 ← 制造 BOM ← 可采购物料的展开状态；异常时保持待确认。 */
export const PlanMaterialRelationStatusEnum = createNamedEnum(
  {
    OK: { value: 'OK', label: '已按 BOM 展开', tagProps: { type: 'success' } },
    MISSING_BOM: { value: 'MISSING_BOM', label: '缺 BOM', tagProps: { type: 'warning' } },
    AMBIGUOUS: { value: 'AMBIGUOUS', label: '多来源待确认', tagProps: { type: 'warning' } },
  },
  { type: 'info' }
)
