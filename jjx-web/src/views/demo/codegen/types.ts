/** 代码生成原型用的类型和枚举（全是前端演示数据，不对应真实后端表） */

export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'DELETE'
export type EventType = 'none' | 'notify' | 'task' | 'both'
export type FieldControl =
  | 'input'
  | 'textarea'
  | 'number'
  | 'select'
  | 'switch'
  | 'date'
  | 'datetime'
  | 'user'
  | 'product'
  | 'customer'
  | 'supplier'
  | 'material'
  | 'attachment'
export type QueryMode = 'eq' | 'like' | 'range'
export type BackendLayer = 'controller' | 'service' | 'mapper' | 'query'
export type PageTemplate =
  | 'list'
  | 'form'
  | 'masterDetail'
  | 'detail'
  | 'import'
  | 'stats'
  | 'component'
export type PageDisplay = 'route' | 'dialog' | 'component'
export type PageBlock =
  | 'search'
  | 'toolbar'
  | 'table'
  | 'rowActions'
  | 'pagination'
  | 'form'
  | 'masterForm'
  | 'detailTable'
  | 'detailActions'

export interface PageBlockConfig {
  type: PageBlock
  enabled: boolean
}

export function createPageBlocks(types: PageBlock[]): PageBlockConfig[] {
  return types.map((type) => ({ type, enabled: true }))
}

export function hasPageBlock(blocks: PageBlockConfig[], type: PageBlock): boolean {
  return blocks.some((block) => block.type === type && block.enabled)
}

export interface TableField {
  name: string
  type: string
  comment: string
  required: boolean
  inQuery: boolean
  inList: boolean
  inForm: boolean
  control: FieldControl
  dict: string
  queryMode: QueryMode
  unique: boolean
  defaultValue: string
  readonly: boolean
  hiddenWhen: string
  formSpan: number
  placeholder: string
  maxlength: number
}

export interface DetailModel {
  tableName: string
  comment: string
  foreignKey: string
  tree: boolean
  treeField: string
  fields: TableField[]
}

export interface MasterDetailConfig {
  detail: DetailModel
  versioned: boolean
  versionField: string
  summaryCount: boolean
  summaryQuantity: boolean
  quantityField: string
}

export interface MockTable {
  name: string
  comment: string
  module: string
  entity: string
  fields: TableField[]
  masterDetail?: MasterDetailConfig
}

export interface OperationRow {
  key: string
  label: string
  enabled: boolean
  method: HttpMethod
  pathSuffix: string
  permissionAction: string
  permissionEnabled: boolean
  logType: number
  transaction: boolean
  eventType: EventType
  eventCode: string
  eventParams: string
  frontendApi: boolean
  pageButton: boolean
}

export interface PageConfig {
  key: string
  title: string
  template: PageTemplate
  display: PageDisplay
  routePath: string
  menu: boolean
  permissionAction: string
  componentized: boolean
  boundOps: string[]
  blocks: PageBlockConfig[]
  formColumns: number
  labelWidth: number
}

export interface GenerationRecord {
  id: number
  tableName: string
  module: string
  options: string
  operator: string
  generatedAt: string
  status: string
  fileCount: number
}

export interface GeneratedFile {
  path: string
  name: string
  tag: string
  code: string
}

export interface OptionItem<T> {
  label: string
  value: T
}

export const METHODS: HttpMethod[] = ['GET', 'POST', 'PUT', 'DELETE']

export const MAPPING_ANNOTATION: Record<HttpMethod, string> = {
  GET: 'GetMapping',
  POST: 'PostMapping',
  PUT: 'PutMapping',
  DELETE: 'DeleteMapping',
}

/** 仅用于预览文本里把日志类型还原成后端 BusinessType 枚举名 */
export const BUSINESS_TYPE_NAMES: Record<number, string> = {
  1: 'INSERT',
  2: 'UPDATE',
  3: 'DELETE',
  4: 'EXPORT',
  5: 'IMPORT',
  6: 'APPROVE',
  7: 'LOGIN',
  8: 'LOGOUT',
  9: 'OTHER',
  10: 'RESET',
  11: 'CONVERT',
}

export const LOG_TYPE_VALUES = new Set([1, 2, 3, 4, 5, 6, 9])

export const CONTROL_OPTIONS: OptionItem<FieldControl>[] = [
  { label: '输入框', value: 'input' },
  { label: '多行文本', value: 'textarea' },
  { label: '数字', value: 'number' },
  { label: '下拉选择', value: 'select' },
  { label: '开关', value: 'switch' },
  { label: '日期', value: 'date' },
  { label: '日期时间', value: 'datetime' },
  { label: '用户选择（UserSelect）', value: 'user' },
  { label: '产品选择（ProductSelector）', value: 'product' },
  { label: '客户选择（CustomerSelector）', value: 'customer' },
  { label: '供应商选择（SupplierSelector）', value: 'supplier' },
  { label: '物料选择（MaterialSelector）', value: 'material' },
  { label: '附件（AttachmentUploader）', value: 'attachment' },
]

export const QUERY_MODE_OPTIONS: OptionItem<QueryMode>[] = [
  { label: '精确匹配', value: 'eq' },
  { label: '模糊匹配', value: 'like' },
  { label: '范围查询', value: 'range' },
]

export const EVENT_TYPE_OPTIONS: OptionItem<EventType>[] = [
  { label: '不触发', value: 'none' },
  { label: '通知', value: 'notify' },
  { label: '任务', value: 'task' },
  { label: '通知+任务', value: 'both' },
]

export const PAGE_TEMPLATE_OPTIONS: OptionItem<PageTemplate>[] = [
  { label: '列表页', value: 'list' },
  { label: '表单页', value: 'form' },
  { label: '主子表表单', value: 'masterDetail' },
  { label: '只读详情', value: 'detail' },
  { label: '导入页', value: 'import' },
  { label: '统计看板', value: 'stats' },
  { label: '纯组件', value: 'component' },
]

export const PAGE_DISPLAY_OPTIONS: OptionItem<PageDisplay>[] = [
  { label: '路由页面', value: 'route' },
  { label: '弹窗', value: 'dialog' },
  { label: '组件', value: 'component' },
]

export const PAGE_BLOCK_OPTIONS: OptionItem<PageBlock>[] = [
  { label: '查询条件', value: 'search' },
  { label: '功能按钮工具栏', value: 'toolbar' },
  { label: '主列表', value: 'table' },
  { label: '行操作', value: 'rowActions' },
  { label: '分页', value: 'pagination' },
  { label: '表单', value: 'form' },
  { label: '主表表单', value: 'masterForm' },
  { label: '明细表格', value: 'detailTable' },
  { label: '明细行操作', value: 'detailActions' },
]

export function optionLabel<T>(options: OptionItem<T>[], value: T): string {
  return options.find((item) => item.value === value)?.label ?? String(value)
}

/** 事件编码留空时按 module.object.key 自动生成 */
export function eventCodeFor(
  op: Pick<OperationRow, 'key' | 'eventCode'>,
  module: string,
  object: string,
): string {
  return op.eventCode.trim() || `${module}.${object}.${op.key}`
}
