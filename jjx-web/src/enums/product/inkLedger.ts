import { createNamedEnum } from '@/enums/base'
export const InkLedgerTypeEnum = createNamedEnum(
  {
    IN: { value: 'IN', label: '入库', tagProps: { type: 'success' } },
    OUT: { value: 'OUT', label: '领用出库', tagProps: { type: 'warning' } },
    WRITE_OFF: { value: 'WRITE_OFF', label: '作废出库', tagProps: { type: 'danger' } },
    ADJUST: { value: 'ADJUST', label: '盘点调整', tagProps: { type: 'info' } },
    REVERSE: { value: 'REVERSE', label: '红冲', tagProps: { type: 'info' } },
    RETURN: { value: 'RETURN', label: '退回入库', tagProps: { type: 'success' } },
  },
  { type: 'info' }
)
