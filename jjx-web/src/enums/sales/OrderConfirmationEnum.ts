// src/enums/sales/OrderConfirmationEnum.ts
import { createEnum } from '../base'

/**
 * 订单确认子流程枚举（对应后端 OrderConfirmation，dev-20261212-015）。
 * 建议/结论/流程都由后端判定，前端只用这里的名称与展示色，不自行推导。
 */
export const ConfirmationSuggestionEnum = createEnum<string>({
  items: [
    { value: 'FIRST_CONFIRMATION', label: '首次确认', tagProps: { type: 'warning' } },
    { value: 'ENGINEERING_CHANGED', label: '发生变化', tagProps: { type: 'danger' } },
    { value: 'REUSABLE', label: '可沿用历史', tagProps: { type: 'success' } },
    { value: 'MANUAL_REVIEW', label: '待人工判断', tagProps: { type: 'info' } },
  ],
  defaultTag: { type: 'info' },
})

export const ConfirmationConclusionEnum = createEnum<string>({
  items: [
    { value: 'REUSE_HISTORY', label: '沿用历史', tagProps: { type: 'success' } },
    { value: 'NEW_DRAWING', label: '新出图', tagProps: { type: 'warning' } },
    { value: 'NO_CONFIRMATION', label: '无需确认', tagProps: { type: 'info' } },
  ],
  defaultTag: { type: 'info' },
})

export const ConfirmationFlowEnum = createEnum<string>({
  items: [
    { value: 'UNDECIDED', label: '未决', tagProps: { type: 'info' } },
    { value: 'WAITING_DRAWING', label: '待出图', tagProps: { type: 'warning' } },
    { value: 'WAITING_APPROVAL', label: '待特批', tagProps: { type: 'warning' } },
    { value: 'READY', label: '已齐套', tagProps: { type: 'success' } },
    { value: 'CUSTOMER_CONFIRMED', label: '客户已确认', tagProps: { type: 'success' } },
  ],
  defaultTag: { type: 'info' },
})
