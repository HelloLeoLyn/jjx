import type { MeasurementPolicy } from './measurement'
import type { InventoryMaterial } from './material'
import type { SysTag } from '@/types/system/tag'

export type MaterialRequiredFieldKey = 'material_grade' | 'model' | 'color' | 'specification' | 'brand'
export type MaterialRequiredFields = Record<MaterialRequiredFieldKey, boolean>

export type AttributeValue = string | number | boolean | string[] | null
export interface DictionaryOption {
  code: string
  label: string
}
export interface MaterialAttributeField {
  key: string
  label: string
  type: 'enum' | 'multienum' | 'string' | 'integer' | 'decimal' | 'boolean'
  required: boolean
  unit?: string | null
  options?: DictionaryOption[] | null
  min?: number | null
  max?: number | null
  precision?: number | null
  default?: AttributeValue
  visible_when?: Record<string, string> | null
  common?: boolean | null
  in_spec?: boolean | null
  spec_order?: number | null
  true_label?: string | null
  false_label?: string | null
}
export interface MaterialAttributeSchema {
  version: number
  meta_options: string[]
  meta_required?: boolean
  default_meta?: string | null
  default_form?: string | null
  default_unit?: string | null
  measurement_defaults?: MeasurementPolicy | null
  fields: MaterialAttributeField[]
  /** 命名规则：勾选参与命名的字段与顺序（品类维度配置，dev-20261028-005） */
  name_pattern?: MaterialNamingPattern | null
  /** 内部型号规则：仅新建生效，禁止 model 自引用。 */
  model_pattern?: MaterialNamingPattern | null
  /** 规格模板：生成规格的字段顺序与分隔符（dev-20261029-027） */
  spec_pattern?: MaterialSpecPattern | null
}
export interface MaterialNamingPattern {
  /** 字段编码：公共字段 brand/model/color/meta/form/unit + 本品类属性字段 */
  fields: string[]
  /** 全局分隔符（字段未单配时使用） */
  separator: string
  /** 每个字段自己的分隔符：1 个字符，空串=紧贴上一个字段（dev-20261029-024） */
  separators?: Record<string, string>
  prefixes?: Record<string, string>
  suffixes?: Record<string, string>
  /** 尺寸输出单位；由后端模板引擎换算。 */
  units?: Record<string, MaterialDimensionUnit>
  /** 缺值处理：skip 跳过 / placeholder 占位 — */
  empty: 'skip' | 'placeholder'
}
export type MaterialPatternBlock = 'name_pattern' | 'model_pattern' | 'spec_pattern'
export type MaterialPatternSave = { categoryId: number } & (
  | { block: 'name_pattern' | 'model_pattern'; pattern: MaterialNamingPattern }
  | { block: 'spec_pattern'; pattern: MaterialSpecPattern }
)
export interface MaterialTemplateDetail {
  template: MaterialMasterConfiguration['template']
  schema: MaterialAttributeSchema
}
export type MaterialDimensionUnit = 'mm' | 'cm' | 'm' | 'μm'
export interface MaterialSpecField {
  key: string
  sep: string
  prefix?: string
  suffix?: string
  /** 仅 width / length / thickness_mm；未配置沿用原单位和原数值 */
  unit?: MaterialDimensionUnit | null
  scale?: number | null
}
export interface MaterialSpecPattern {
  fields: MaterialSpecField[]
  show_label: boolean
  with_unit: boolean
  /** each=每项带单位 / end=只在末尾带一次（默认）/ none=不带 */
  unit_position?: 'each' | 'end' | 'none'
}
export interface MaterialNamingPreview {
  samples: { materialId: number; materialCode: string; oldName: string; newName: string | null }[]
  message: string
}
export interface MaterialRenameChange {
  materialId: number
  materialCode: string
  oldName: string
  newName: string | null
  /** null 表示会改名；blank=规则生成空名、same=与当前名称一致 */
  skipReason: string | null
}
export interface MaterialRenameReport {
  total: number
  changeable: number
  samples: MaterialRenameChange[]
  message: string
}
export interface MaterialMasterCategory {
  modelPrefix?: string
  /** 颜色是否允许多选；关闭时单选（品类配置） */
  colorMulti?: boolean
  categoryId: number
  categoryCode: string
  categoryName: string
  parentId: number | null
  categoryLevel: number
  materialType: string
  pathName: string
  selectable: boolean
  sortOrder?: number
  status?: number
}
export interface MaterialMasterConfiguration {
  category: MaterialMasterCategory
  path: MaterialMasterCategory[]
  template: { templateId: number; templateCode: string; templateName: string; status: number }
  schema: MaterialAttributeSchema
}
export interface MaterialMasterForm {
  readonly templateId?: number | null
  widthMm?: number | null
  lengthMm?: number | null
  thicknessMm?: number | null
  readonly specBasis?: string | null
  /** 克重 g/m²：与厚度二选一，填了即克重口径 */
  grammage?: number | null
  /** 厚度公差 ±mm */
  thicknessTolerance?: number | null
  materialId?: number
  materialCode?: string
  /** BOM 快速建档入口：后端放宽颜色必填（dev-20261029-016） */
  fromBom?: boolean
  categoryId: number | null
  /** 正式名称：默认按 材料+型号+颜色（品牌）生成，可人工改（dev-20261024-004） */
  materialName: string
  /** 前端标记：用户手改过名称后停止自动同步，不提交给后端 */
  nameManual?: boolean
  materialMeta: string
  materialForm: string
  model: string
  /** 表单用颜色标签列表；提交时序列化成 JSON 文本 */
  color: string[]
  brand: string
  /** 后端拼装的只读展示值；不提交。 */
  readonly size?: string
  unit: string
  measurementPolicy?: MeasurementPolicy | null
  attributeJson: Record<string, AttributeValue>
  isCustomerSupplied: boolean
  isSample: boolean
  searchKeywords: string
  remark: string
  supplierId?: number | null
  supplierName: string
  /** 供应商侧品名/叫法 */
  supplierMaterialName?: string
  defaultWarehouseId?: number | null
  defaultLocationId?: number | null
  safeStock?: number | null
  maxStock?: number | null
  reorderPoint?: number | null
  standardPrice?: number | null
  leadTime?: number | null
  batchControl: boolean
  shelfLife?: number | null
  expiryAlertDays?: number | null
  tagIds: number[]
}
export type MaterialMasterRecord = InventoryMaterial & {
  materialMeta?: string | null
  materialForm?: string | null
  attributeJson?: string | null
  isCustomerSupplied?: boolean
  isSample?: boolean
}
export interface MaterialMasterDetail {
  specificationGeneration?: { specification: string | null; generated: boolean; message: string }
  material: MaterialMasterRecord
  attributes: Record<string, AttributeValue>
  configuration: MaterialMasterConfiguration | null
  tags: SysTag[]
  source: { originalName: string | null; originalSpecification: string | null }
}
export type MaterialDictionaries = Record<string, DictionaryOption[]>
export interface MaterialImportResult {
  successCount: number
  errors: string[]
}

export interface MaterialRuleOptions {
  categoryId: number
  applyName: boolean
  applySpecification: boolean
  applyModel: boolean
}
export interface MaterialRuleChange {
  materialId: number
  materialCode: string
  oldName: string | null
  newName: string | null
  oldModel: string | null
  newModel: string | null
  oldSpecification: string | null
  newSpecification: string | null
  selectable: boolean
  message: string
  previewToken: string | null
}
export interface MaterialRulePreview {
  total: number
  pageNum: number
  pageSize: number
  records: MaterialRuleChange[]
}
export interface MaterialRuleSelection { materialId: number; previewToken: string }
export interface MaterialRuleApplied {
  success: number
  skipped: number
  failed: number
  records: { materialId: number; materialCode: string | null; success: boolean; skipped: boolean; message: string }[]
}
