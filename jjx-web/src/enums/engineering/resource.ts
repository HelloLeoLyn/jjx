import { createNamedEnum } from '@/enums/base'

/** 实体网版状态，与 ScreenService.PlateStatus 一致。 */
export const ScreenPlateStatusEnum = createNamedEnum(
  {
    PENDING: { value: 'PENDING', label: '待检验', tagProps: { type: 'warning' } },
    FAILED: { value: 'FAILED', label: '检验不合格', tagProps: { type: 'danger' } },
    RELEASED: { value: 'RELEASED', label: '已放行', tagProps: { type: 'success' } },
    WASHED: { value: 'WASHED', label: '已洗版', tagProps: { type: 'info' } },
    SCRAPPED: { value: 'SCRAPPED', label: '已报废', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)

/** 网版列表范围：当前=仍占框的 PENDING/FAILED/RELEASED；历史=WASHED/SCRAPPED。 */
export const ScreenPlateScopeEnum = createNamedEnum(
  {
    CURRENT: { value: 'CURRENT', label: '当前', tagProps: { type: 'primary' } },
    HISTORY: { value: 'HISTORY', label: '历史', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)

/** 网版真实占用状态；UNKNOWN 表示读取失败或资料不足，不能按空闲展示。 */
export const ScreenPlateUsageStateEnum = createNamedEnum(
  {
    IDLE: { value: 'IDLE', label: '空闲', tagProps: { type: 'info' } },
    IN_USE: { value: 'IN_USE', label: '使用中', tagProps: { type: 'warning' } },
    UNKNOWN: { value: 'UNKNOWN', label: '占用未知', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)

export const ScreenFrameStatusEnum = createNamedEnum(
  {
    READY: { value: 'READY', label: '可用', tagProps: { type: 'success' } },
    EMPTY: { value: 'EMPTY', label: '空框', tagProps: { type: 'info' } },
    PLATED: { value: 'PLATED', label: '已制版', tagProps: { type: 'success' } },
    MAINTENANCE: { value: 'MAINTENANCE', label: '维护中', tagProps: { type: 'warning' } },
    SCRAPPED: { value: 'SCRAPPED', label: '已报废', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)

export const DieStatusEnum = createNamedEnum(
  {
    AVAILABLE: { value: 'AVAILABLE', label: '可用', tagProps: { type: 'success' } },
    MAINTENANCE: { value: 'MAINTENANCE', label: '维护中', tagProps: { type: 'warning' } },
    STOPPED: { value: 'STOPPED', label: '停用', tagProps: { type: 'info' } },
    REPLACED: { value: 'REPLACED', label: '已重做', tagProps: { type: 'info' } },
    SCRAPPED: { value: 'SCRAPPED', label: '已报废', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)

export const DieUsageStatusEnum = createNamedEnum(
  {
    BORROWED: { value: 'BORROWED', label: '在借', tagProps: { type: 'warning' } },
    RETURNED: { value: 'RETURNED', label: '已归还', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)

export const DieActionEnum = createNamedEnum(
  {
    REPAIR: { value: 'REPAIR', label: '送修', tagProps: { type: 'warning' } },
    ENABLE: { value: 'ENABLE', label: '恢复可用', tagProps: { type: 'success' } },
    STOP: { value: 'STOP', label: '停用', tagProps: { type: 'info' } },
    REMAKE: { value: 'REMAKE', label: '重做', tagProps: { type: 'primary' } },
    SCRAP: { value: 'SCRAP', label: '报废', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)

/** 维护履历中的借还动作；不加入刀模维护弹窗的动作选项。 */
export const DieUsageActionEnum = createNamedEnum(
  {
    UPDATE_SET: { value: 'UPDATE_SET', label: '套装维护', tagProps: { type: 'info' } },
    BORROW: { value: 'BORROW', label: '领用', tagProps: { type: 'warning' } },
    RETURN: { value: 'RETURN', label: '归还', tagProps: { type: 'success' } },
  },
  { type: 'info' }
)

/** 印刷资源缺口台账状态（print_kit_shortage.status）。 */
export const PrintKitShortageStatusEnum = createNamedEnum(
  {
    OPEN: { value: 0, label: '待处理', tagProps: { type: 'warning' } },
    CLOSED: { value: 1, label: '已关闭', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)

export const DieManagementModeEnum = createNamedEnum(
  {
    SET: { value: 'SET', label: '整套', tagProps: { type: 'info' } },
    SINGLE: { value: 'SINGLE', label: '单把', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export const DieMemberStatusEnum = createNamedEnum(
  {
    AVAILABLE: { value: 'AVAILABLE', label: '可用', tagProps: { type: 'success' } },
    MAINTENANCE: { value: 'MAINTENANCE', label: '维修中', tagProps: { type: 'warning' } },
    MISSING: { value: 'MISSING', label: '缺件', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
