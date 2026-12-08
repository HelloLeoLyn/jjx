import { createNamedEnum } from '@/enums/base'

/**
 * 菲林中心原型专用状态枚举（dev-20261207-015）。
 *
 * 说明：原型演示「色版行 → 版本 → 变更 → 实体片 → 网版」整链，
 * 其中变更状态、生效方式、实体片状态、网版状态、齐套判定等均为原型
 * 口径，后端尚无一一对应的正式枚举，因此集中放在本模块内，
 * 页面只允许引用具名成员，禁止裸数字 / 裸字符串判断。
 */

/** 色版行状态 */
export const FilmCenterStyleStateEnum = createNamedEnum(
  {
    EFFECTIVE: { value: 'EFFECTIVE', label: '已生效', tagProps: { type: 'success' } },
    CHANGING: { value: 'CHANGING', label: '变更中', tagProps: { type: 'warning' } },
    DISABLED: { value: 'DISABLED', label: '已停用', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export type FilmCenterStyleState = 'EFFECTIVE' | 'CHANGING' | 'DISABLED'

/** 菲林产品版本状态 */
export const FilmCenterVersionStateEnum = createNamedEnum(
  {
    PUBLISHED: { value: 'PUBLISHED', label: '已发布', tagProps: { type: 'success' } },
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export type FilmCenterVersionState = 'PUBLISHED' | 'DRAFT'

/** 变更单状态 */
export const FilmCenterChangeStatusEnum = createNamedEnum(
  {
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'info' } },
    PENDING: { value: 'PENDING', label: '待审', tagProps: { type: 'warning' } },
    APPROVED: { value: 'APPROVED', label: '已批', tagProps: { type: 'primary' } },
    EFFECTIVE: { value: 'EFFECTIVE', label: '已生效', tagProps: { type: 'success' } },
  },
  { type: 'info' }
)
export type FilmCenterChangeStatus = 'DRAFT' | 'PENDING' | 'APPROVED' | 'EFFECTIVE'

/** 变更生效方式 */
export const FilmCenterEffectiveModeEnum = createNamedEnum(
  {
    IMMEDIATE: { value: 'IMMEDIATE', label: '立即切换', tagProps: { type: 'danger' } },
    USE_UP: { value: 'USE_UP', label: '旧料用完', tagProps: { type: 'warning' } },
  },
  { type: 'info' }
)
export type FilmCenterEffectiveMode = 'IMMEDIATE' | 'USE_UP'

/** 实体片状态 */
export const FilmCenterCopyStateEnum = createNamedEnum(
  {
    AVAILABLE: { value: 'AVAILABLE', label: '可用', tagProps: { type: 'success' } },
    IN_USE: { value: 'IN_USE', label: '在用', tagProps: { type: 'warning' } },
    SCRAPPED: { value: 'SCRAPPED', label: '报废', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
export type FilmCenterCopyState = 'AVAILABLE' | 'IN_USE' | 'SCRAPPED'

/** 网版状态 */
export const FilmCenterPlateStateEnum = createNamedEnum(
  {
    RELEASED: { value: 'RELEASED', label: '已放行', tagProps: { type: 'success' } },
    WASHED: { value: 'WASHED', label: '已洗版', tagProps: { type: 'info' } },
    SCRAPPED: { value: 'SCRAPPED', label: '报废', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
export type FilmCenterPlateState = 'RELEASED' | 'WASHED' | 'SCRAPPED'

/** 齐套匹配结果 */
export const FilmCenterKitMatchEnum = createNamedEnum(
  {
    UNIQUE: { value: 'UNIQUE', label: 'UNIQUE · 唯一', tagProps: { type: 'success' } },
    RULE: { value: 'RULE', label: 'RULE · 多候选择优', tagProps: { type: 'primary' } },
    CARRY_OVER: { value: 'CARRY_OVER', label: '旧片沿用', tagProps: { type: 'warning' } },
    GAP: { value: 'GAP', label: '缺口', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
export type FilmCenterKitMatch = 'UNIQUE' | 'RULE' | 'CARRY_OVER' | 'GAP'

/** 变更影响面判定 */
export const FilmCenterImpactJudgmentEnum = createNamedEnum(
  {
    REUSABLE: { value: 'REUSABLE', label: '旧片可用', tagProps: { type: 'success' } },
    REMAKE: { value: 'REMAKE', label: '需重制', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
export type FilmCenterImpactJudgment = 'REUSABLE' | 'REMAKE'

/** 在制工单状态 */
export const FilmCenterWorkOrderStateEnum = createNamedEnum(
  {
    IN_PROGRESS: { value: 'IN_PROGRESS', label: '在制', tagProps: { type: 'warning' } },
    PLANNED: { value: 'PLANNED', label: '待产', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export type FilmCenterWorkOrderState = 'IN_PROGRESS' | 'PLANNED'

/** 印刷规范色版行分组（文档层，对齐纸质规范单：反印 / 导光片印序 / △ 印序） */
export const FilmCenterSpecGroupEnum = createNamedEnum(
  {
    REVERSE: { value: 'REVERSE', label: '反印', tagProps: { type: 'primary' } },
    LIGHT_GUIDE: { value: 'LIGHT_GUIDE', label: '导光片印序', tagProps: { type: 'success' } },
    TRIANGLE: { value: 'TRIANGLE', label: '△ 印序', tagProps: { type: 'warning' } },
  },
  { type: 'info' }
)
export type FilmCenterSpecGroup = 'REVERSE' | 'LIGHT_GUIDE' | 'TRIANGLE'

/** 色版行工艺标记（可多选，纸质规范单上的贴版/共版/隐藏式等） */
export const FilmCenterPlateMarkEnum = createNamedEnum(
  {
    PASTE: { value: 'PASTE', label: '贴版', tagProps: { type: 'primary' } },
    SHARED: { value: 'SHARED', label: '共版', tagProps: { type: 'success' } },
    HIDDEN: { value: 'HIDDEN', label: '隐藏式', tagProps: { type: 'info' } },
    LIGHT_GUIDE: { value: 'LIGHT_GUIDE', label: '导光', tagProps: { type: 'warning' } },
    TRIAL: { value: 'TRIAL', label: '试效果', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
export type FilmCenterPlateMark = 'PASTE' | 'SHARED' | 'HIDDEN' | 'LIGHT_GUIDE' | 'TRIAL'
