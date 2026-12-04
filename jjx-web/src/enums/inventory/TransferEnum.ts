// src/enums/inventory/TransferEnum.ts
import { createEnum, createNamedEnum } from '../base'

/**
 * 调拨类型枚举
 */
export const TransferTypeEnum = createEnum({
  items: [
    { value: 'normal', label: '普通调拨', tagProps: { type: 'primary' } },
    { value: 'urgent', label: '紧急调拨', tagProps: { type: 'danger' } },
  ],
  defaultTag: { type: 'info' },
})

/**
 * 调拨单状态枚举
 */
export const TransferOrderStatusEnum = createNamedEnum({
  DRAFT: { value: 0, label: '草稿', tagProps: { type: 'info' } },
  PENDING: { value: 1, label: '待审批', tagProps: { type: 'warning' } },
  APPROVED: { value: 2, label: '已批准', tagProps: { type: 'success' } },
  REJECTED: { value: 3, label: '已驳回', tagProps: { type: 'danger' } },
  PROCESSING: { value: 4, label: '处理中', tagProps: { type: 'warning' } },
  CONFIRMED: { value: 5, label: '已确认', tagProps: { type: 'success' } },
  OUT_CONFIRM: { value: 6, label: '已出库', tagProps: { type: 'warning' } },
  IN_CONFIRM: { value: 7, label: '已入库', tagProps: { type: 'success' } },
  CLOSED: { value: 8, label: '已关闭', tagProps: { type: 'success' } },
  CANCELLED: { value: 9, label: '已取消', tagProps: { type: 'danger' } },
  COMPLETED: { value: 10, label: '已完成', tagProps: { type: 'success' } },
  PROCESSED: { value: 11, label: '已处理', tagProps: { type: 'success' } },
  IN_PROGRESS: { value: 12, label: '调拨中', tagProps: { type: 'warning' } },
}, { type: 'info' })

/**
 * 调拨明细状态枚举
 */
export const TransferItemStatusEnum = createEnum({
  items: [
    { value: 0, label: '待处理', tagProps: { type: 'warning' } },
    { value: 1, label: '已完成', tagProps: { type: 'success' } },
  ],
  defaultTag: { type: 'info' },
})

/**
 * 调拨相关枚举统一导出
 */
export const TransferEnum = {
  type: TransferTypeEnum,
  orderStatus: TransferOrderStatusEnum,
  approveStatus: TransferOrderStatusEnum,
  itemStatus: TransferItemStatusEnum,
}
