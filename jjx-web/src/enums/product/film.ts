import { createNamedEnum } from '@/enums/base'

/**
 * 菲林审批状态枚举
 * 对应后端 com.jjx.common.enums.ApproveStatusEnum（engineering_film.approve_status）
 * 1=草稿 2=待审批 3=已批准 4=已驳回
 */
export const FilmApproveStatusEnum = createNamedEnum(
  {
    DRAFT: { value: 1, label: '草稿', tagProps: { type: 'info' } },
    PENDING: { value: 2, label: '待审批', tagProps: { type: 'warning' } },
    APPROVED: { value: 3, label: '已批准', tagProps: { type: 'success' } },
    REJECTED: { value: 4, label: '已驳回', tagProps: { type: 'danger' } },
  },
  { type: 'info' },
)

/**
 * 菲林类型枚举（字符串码）
 * 对应后端 com.jjx.product.enums.FilmTypeEnum
 */
export const FilmTypeCodeEnum = createNamedEnum(
  {
    OVERLAY: { value: 'OVERLAY', label: '面板菲林', tagProps: { type: 'primary' } },
    UPPER_CIRCUIT: { value: 'UPPER_CIRCUIT', label: '上层线路菲林', tagProps: { type: 'success' } },
    SPACER: { value: 'SPACER', label: '间隔菲林', tagProps: { type: 'warning' } },
    LOWER_CIRCUIT: { value: 'LOWER_CIRCUIT', label: '下层线路菲林', tagProps: { type: 'info' } },
    BACK_ADHESIVE: { value: 'BACK_ADHESIVE', label: '背胶菲林', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)

/**
 * 菲林下发生产状态枚举
 * 0=未下发 1=已下发
 */
export const FilmReleaseStatusEnum = createNamedEnum(
  {
    NOT_RELEASED: { value: 0, label: '未下发', tagProps: { type: 'info' } },
    RELEASED: { value: 1, label: '已下发', tagProps: { type: 'success' } },
  },
  { type: 'info' },
)

/** 菲林版本是否当前版本（0=否 1=是） */
export const FilmCurrentFlagEnum = createNamedEnum(
  {
    NOT_CURRENT: { value: 0, label: '历史版本', tagProps: { type: 'info' } },
    CURRENT: { value: 1, label: '当前版本', tagProps: { type: 'success' } },
  },
  { type: 'info' },
)


/**
 * 图案版本状态（print_artwork_version.status，P03 后端既定状态）
 * 仅做展示映射，不新增状态。
 */
export const ArtworkVersionStatusEnum = createNamedEnum(
  {
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'info' } },
    REVIEW: { value: 'REVIEW', label: '待审核', tagProps: { type: 'warning' } },
    APPROVED: { value: 'APPROVED', label: '已批准', tagProps: { type: 'primary' } },
    RELEASED: { value: 'RELEASED', label: '已发布', tagProps: { type: 'success' } },
    DISABLED: { value: 'DISABLED', label: '已停用', tagProps: { type: 'danger' } },
  },
  { type: 'info' },
)

/**
 * 产品菲林版本状态（film_version.status，后端 FilmVersionModels.Status）
 * 每个产品一个菲林主档，同一主档最多一个已发布版本；发新版本时旧版本自动置为「已被取代」。
 */
export const FilmVersionStatusEnum = createNamedEnum(
  {
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'info' } },
    PUBLISHED: { value: 'PUBLISHED', label: '已发布', tagProps: { type: 'success' } },
    SUPERSEDED: { value: 'SUPERSEDED', label: '已被取代', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)

/** 单条色版的可用底片来源，后端批量派生；共版关系本身不代表可用。 */
export const FilmStyleCopyAvailabilityEnum = createNamedEnum(
  {
    DIRECT: { value: 'DIRECT', label: '有可用片', tagProps: { type: 'success' } },
    SHARED: { value: 'SHARED', label: '共版可用', tagProps: { type: 'primary' } },
    MISSING: { value: 'MISSING', label: '无可用底片', tagProps: { type: 'warning' } },
  },
  { type: 'info' },
)

/** 出片申请底片齐备情况：由后端按当前有效色版覆盖派生，实体片数不代表覆盖齐全。 */
export const FilmIssueStateEnum = createNamedEnum(
  {
    READY: { value: 'READY', label: '齐全', tagProps: { type: 'success' } },
    PARTIAL: { value: 'PARTIAL', label: '部分缺片', tagProps: { type: 'warning' } },
    NONE: { value: 'NONE', label: '无可用底片', tagProps: { type: 'danger' } },
    NO_STYLES: { value: 'NO_STYLES', label: '待完善规范', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)

/** 出片申请产品筛选：缺片包括部分及全部缺片；无有效色版的产品只在全部中展示。 */
export const FilmIssueSpecFilterEnum = createNamedEnum(
  {
    ALL: { value: 'ALL', label: '全部', tagProps: { type: 'info' } },
    MISSING: { value: 'MISSING', label: '缺片产品菲林', tagProps: { type: 'warning' } },
  },
  { type: 'info' },
)

/**
 * 菲林片实物状态（film_copy.status，后端 FilmLifecycleEnums.CopyStatus）
 * 三段式（dev-20261209-013）：待出片（已申请）→ 待回片（出片已登记）→ 可用（回片已登记）；报废为终态。
 */
export const FilmCopyStatusEnum = createNamedEnum(
  {
    REQUESTED: { value: 'REQUESTED', label: '待出片', tagProps: { type: 'warning' } },
    ISSUED: { value: 'ISSUED', label: '待回片', tagProps: { type: 'warning' } },
    AVAILABLE: { value: 'AVAILABLE', label: '可用', tagProps: { type: 'success' } },
    ARCHIVED: { value: 'ARCHIVED', label: '已封存', tagProps: { type: 'info' } },
    DESTROYED: { value: 'DESTROYED', label: '报废', tagProps: { type: 'danger' } },
    REMAINING: { value: 'REMAINING', label: '剩余可用', tagProps: { type: 'warning' } },
    EXHAUSTED: { value: 'EXHAUSTED', label: '已拆尽', tagProps: { type: 'info' } },
    CANCELLED: { value: 'CANCELLED', label: '已取消', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)

/** 出片申请进度：后端从关联实物数量派生，申请量不随回片覆盖。 */
export const FilmRequestProgressEnum = createNamedEnum(
  {
    PENDING: { value: 'PENDING', label: '待回片', tagProps: { type: 'warning' } },
    PARTIAL: { value: 'PARTIAL', label: '部分回片', tagProps: { type: 'primary' } },
    RECEIVED: { value: 'RECEIVED', label: '已回齐', tagProps: { type: 'success' } },
  },
  { type: 'info' },
)

/**
 * 菲林号（拼版）状态：print_film.status（dev-20261201-005）
 * 一张拼版一个菲林号；DRAFT 未出片、ISSUED 已出片、DISABLED 已停用。
 */
export const FilmLayoutStatusEnum = createNamedEnum(
  {
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'info' } },
    ISSUED: { value: 'ISSUED', label: '已出片', tagProps: { type: 'success' } },
    DISABLED: { value: 'DISABLED', label: '已停用', tagProps: { type: 'danger' } },
  },
  { type: 'info' },
)

/** 印刷档案状态（film.status，dev-20261202-003） */
export const FilmRecordStatusEnum = createNamedEnum(
  {
    ACTIVE: { value: 'ACTIVE', label: '正常', tagProps: { type: 'success' } },
    EXHAUSTED: { value: 'EXHAUSTED', label: '已拆尽', tagProps: { type: 'info' } },
    DISABLED: { value: 'DISABLED', label: '已停用', tagProps: { type: 'danger' } },
  },
  { type: 'info' },
)

/**
 * 印刷样式（色版行）状态：新建默认草稿；启用后内容锁定；停用不可编辑，可填写原因后重新启用；
 * 作废（dev-20261208-122）是终态，不可启用、不可编辑，只保留历史记录。
 */
export const StyleStatusEnum = createNamedEnum(
  {
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'info' } },
    ACTIVE: { value: 'ACTIVE', label: '已启用', tagProps: { type: 'success' } },
    DISABLED: { value: 'DISABLED', label: '已停用', tagProps: { type: 'danger' } },
    VOID: { value: 'VOID', label: '已作废', tagProps: { type: 'danger' } },
  },
  { type: 'info' },
)

/** 拼版启停状态（film_imposition.status，dev-20261208-160）：停用后不能再出片，历史片保留。 */
export const FilmImpositionStatusEnum = createNamedEnum(
  {
    ACTIVE: { value: 'ACTIVE', label: '启用', tagProps: { type: 'success' } },
    DISABLED: { value: 'DISABLED', label: '停用', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)

/**
 * 拼版图状态（dev-20261209-001）：后端按 design_fingerprint 与当前版式重算比对派生。
 * NONE 无图；STALE 图已绑定但版式已变化（待更新）；OK 图与当前版式一致，可出片。
 */
export const FilmImpositionDesignStatusEnum = createNamedEnum(
  {
    NONE: { value: 'NONE', label: '无图', tagProps: { type: 'danger' } },
    STALE: { value: 'STALE', label: '待更新', tagProps: { type: 'warning' } },
    OK: { value: 'OK', label: '已就绪', tagProps: { type: 'success' } },
  },
  { type: 'info' },
)

/** 新建档案/路线绑定可选状态：草稿与启用；停用、作废不再进入新绑定（后端 FilmEngineeringQuery.bindable）。 */
export const FILM_STYLE_BINDABLE_STATUSES: readonly string[] = [
  StyleStatusEnum.DRAFT.value,
  StyleStatusEnum.ACTIVE.value,
]

export function isFilmStyleBindable(status: string): boolean {
  return FILM_STYLE_BINDABLE_STATUSES.includes(status)
}

/** 系统级申请单状态（biz_request.status） */
export const BizRequestStatusEnum = createNamedEnum(
  {
    PENDING: { value: 'PENDING', label: '待回片', tagProps: { type: 'warning' } },
    PARTIAL: { value: 'PARTIAL', label: '部分回片', tagProps: { type: 'primary' } },
    DONE: { value: 'DONE', label: '已回齐', tagProps: { type: 'success' } },
    CLOSED: { value: 'CLOSED', label: '已结束（含取消）', tagProps: { type: 'info' } },
    CANCELLED: { value: 'CANCELLED', label: '已取消', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)

/** 菲林片逐条履历动作；主表仅保存当前状态。 */
export const FilmCopyActionEnum = createNamedEnum(
  {
    REQUEST: { value: 'REQUEST', label: '申请建片', tagProps: { type: 'info' } },
    RECEIVE: { value: 'RECEIVE', label: '确认回片', tagProps: { type: 'success' } },
    UPDATE_INFO: { value: 'UPDATE_INFO', label: '资料维护', tagProps: { type: 'primary' } },
    CANCEL: { value: 'CANCEL', label: '取消申请', tagProps: { type: 'info' } },
    ARCHIVE: { value: 'ARCHIVE', label: '封存', tagProps: { type: 'info' } },
    DESTROY: { value: 'DESTROY', label: '销毁', tagProps: { type: 'danger' } },
    SPLIT: { value: 'SPLIT', label: '拆片', tagProps: { type: 'warning' } },
    SPLIT_IN: { value: 'SPLIT_IN', label: '由母片拆出', tagProps: { type: 'success' } },
    LEGACY_REGISTER: { value: 'LEGACY_REGISTER', label: '历史申请补登', tagProps: { type: 'info' } },
    LEGACY_SPLIT: { value: 'splitFilm', label: '拆片（历史记录）', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)

/** 档案类型（叶子/组合） */
export const FilmKindEnum = createNamedEnum(
  {
    LEAF: { value: 'LEAF', label: '单图案', tagProps: { type: 'primary' } },
    COMPOSITE: { value: 'COMPOSITE', label: '组合', tagProps: { type: 'success' } },
  },
  { type: 'info' },
)
