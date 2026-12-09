import { createNamedEnum } from '@/enums/base'

/**
 * 产品作业规范发布版本状态（对应后端 product_work_spec_version.status；dev-20261011-033）
 * 停用 = RETIRED（不再被「最新已发布版本」选中）；恢复 = 回到 PUBLISHED。
 */
export const WorkSpecVersionStatus = createNamedEnum(
  {
    PUBLISHED: { value: 'PUBLISHED', label: '已发布', tagProps: { type: 'success' } },
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'primary' } },
    RETIRED: { value: 'RETIRED', label: '已停用', tagProps: { type: 'info' } },
    PENDING: { value: 'PENDING', label: '待审核', tagProps: { type: 'warning' } },
    REJECTED: { value: 'REJECTED', label: '已驳回', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)

/**
 * 产品作业规范制定状态（任务码 dev-20261205-013）
 * 由工作态 JSON 的 preparedById/finalizedVersionId 派生，不是 product_work_spec_version.status。
 * UNKNOWN 仅用于状态接口读取失败时灰显，不参与后端筛选。
 */
export const WorkSpecDraftState = createNamedEnum(
  {
    UNPREPARED: { value: 'UNPREPARED', label: '待制定', tagProps: { type: 'info' } },
    PREPARING: { value: 'PREPARING', label: '制定中', tagProps: { type: 'warning' } },
    FINALIZED: { value: 'FINALIZED', label: '已定版', tagProps: { type: 'success' } },
    PENDING_REVIEW: { value: 'PENDING_REVIEW', label: '待审核', tagProps: { type: 'warning' } },
    BASIS_CHANGED: { value: 'BASIS_CHANGED', label: '依据已变', tagProps: { type: 'danger' } },
    UNKNOWN: { value: 'UNKNOWN', label: '状态未知', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
