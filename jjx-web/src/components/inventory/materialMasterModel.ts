import type { MeasurementPolicy } from '@/types/inventory/measurement'
import type {
  AttributeValue,
  DictionaryOption,
  MaterialAttributeField,
  MaterialAttributeSchema,
  MaterialMasterConfiguration,
  MaterialMasterDetail,
  MaterialMasterForm,
  MaterialMasterCategory,
} from '@/types/inventory/materialMaster'
import { composeMaterialName } from './materialMasterFields'
import { parseMaterialColorItems, resolveMaterialColorLabels } from './materialColors'
import { normalizeMaterialSize } from './materialSize'
import { MaterialRootTypeEnum } from '@/enums/inventory/MaterialEnum'

/** 表单默认建议，按业务仓库编码匹配；油墨分支优先于原材料根类型。 */
export function materialWarehouseCode(categoryId: number | null | undefined, categories: MaterialMasterCategory[]): string | undefined {
  const seen = new Set<number>()
  let category = categories.find(item => item.categoryId === categoryId)
  let type = category?.materialType
  while (category && !seen.has(category.categoryId)) {
    seen.add(category.categoryId)
    if (category.categoryCode === 'RAW_INK') return 'WH-INK'
    type ||= category.materialType
    if (category.categoryCode === 'RAW') type = MaterialRootTypeEnum.RAW.value
    if (category.categoryCode === 'SEMI') type = MaterialRootTypeEnum.SEMI.value
    if (category.categoryCode === 'FINISHED') type = MaterialRootTypeEnum.FINISHED.value
    category = categories.find(item => item.categoryId === category?.parentId)
  }
  if (type === MaterialRootTypeEnum.RAW.value) return 'WH-RAW'
  if (type === MaterialRootTypeEnum.INK.value) return 'WH-INK'
  if (type === MaterialRootTypeEnum.SEMI.value) return 'WH-SEMI'
  if (type === MaterialRootTypeEnum.FINISHED.value) return 'WH-FG'
  return undefined
}

/** 属性分组口径：常用属性默认展开，其余放进「低频属性」折叠（dev-20261024-004）。 */
export const COMMON_ATTRIBUTE_KEYS = [
  'thickness_mm',
  'gram_weight_gsm',
  'surface_treatment',
  'adhesive_type',
  'adhesiveness',
  'release_force_class',
  'component_type',
  'foil_type',
  'optical_type',
  'ink_type',
]

export function isCommonAttribute(field: MaterialAttributeField): boolean {
  return field.common ?? COMMON_ATTRIBUTE_KEYS.includes(field.key)
}

const labelOf = (options: DictionaryOption[] | undefined, code?: string | null) =>
  code ? options?.find((o) => o.code === code)?.label || code : ''

export function emptyMasterForm(): MaterialMasterForm {
  return {
    categoryId: null,
    materialName: '',
    nameManual: false,
    materialMeta: '',
    materialForm: '',
    model: '',
    color: [],
    brand: '',
    size: '',
    unit: '',
    measurementPolicy: null,
    grammage: null,
    thicknessTolerance: null,
    attributeJson: {},
    isCustomerSupplied: false,
    isSample: false,
    searchKeywords: '',
    remark: '',
    supplierName: '',
    supplierMaterialName: '',
    batchControl: false,
    tagIds: [],
    safeStock: 0,
    maxStock: 0,
    reorderPoint: 0,
    expiryAlertDays: 30,
  }
}

export function attributeVisible(
  field: MaterialAttributeField,
  values: Record<string, AttributeValue>
): boolean {
  return (
    !field.visible_when ||
    Object.entries(field.visible_when).every(([key, value]) => String(values[key]) === value)
  )
}

export function attributeDefaults(schema: MaterialAttributeSchema): Record<string, AttributeValue> {
  return Object.fromEntries(
    schema.fields.filter((f) => f.default != null).map((f) => [f.key, f.default!])
  )
}

export function changeMasterCategory(
  form: MaterialMasterForm,
  config: MaterialMasterConfiguration
): void {
  form.categoryId = config.category.categoryId
  form.materialMeta =
    config.schema.default_meta ||
    (config.schema.meta_options.length === 1 ? config.schema.meta_options[0] : '')
  form.materialForm = config.schema.default_form || ''
  if (!form.materialId) {
    form.unit = config.schema.default_unit || ''
    form.measurementPolicy = config.schema.measurement_defaults ? { ...config.schema.measurement_defaults } : null
  }
  form.attributeJson = attributeDefaults(config.schema)
}

/**
 * 复制新增：带入可复用档案信息，清空编码/名称/型号，库存水位归零（dev-20261107-016）。
 * 尺寸保留待用户确认；属性与标签原样带入。
 */
export function applyCopySource(
  form: MaterialMasterForm,
  detail: MaterialMasterDetail
): void {
  const m = detail.material
  form.materialId = undefined
  form.materialCode = undefined
  form.materialName = ''
  form.nameManual = false
  form.categoryId = m.categoryId ?? null
  form.materialMeta = m.materialMeta || ''
  form.materialForm = m.materialForm || ''
  form.model = ''
  form.color = parseMaterialColorItems(m.color)
  form.brand = m.brand || ''
  form.unit = m.unit || ''
  form.measurementPolicy = readMeasurementPolicy(m.measurementPolicyJson)
  form.searchKeywords = m.searchKeywords || ''
  form.remark = m.remark || ''
  form.supplierId = m.supplierId ?? null
  form.defaultWarehouseId = m.defaultWarehouseId ?? undefined
  form.supplierName = m.supplierName || ''
  form.isCustomerSupplied = !!m.isCustomerSupplied
  form.isSample = !!m.isSample
  form.batchControl = !!m.batchControl
  form.standardPrice = m.standardPrice ?? null
  form.leadTime = m.leadTime ?? null
  form.shelfLife = m.shelfLife ?? null
  form.expiryAlertDays = m.expiryAlertDays ?? 30
  form.safeStock = 0
  form.maxStock = 0
  form.reorderPoint = 0
  form.widthMm = m.widthMm ?? null
  form.lengthMm = m.lengthMm ?? null
  form.thicknessMm = m.thicknessMm ?? null
  form.grammage = m.grammage ?? null
  form.attributeJson = { ...(detail.attributes || {}) }
  form.tagIds = (detail.tags || []).flatMap((tag) => (tag.tagId == null ? [] : [tag.tagId]))
}

export function pruneAttributes(
  schema: MaterialAttributeSchema,
  values: Record<string, AttributeValue>
): Record<string, AttributeValue> {
  return Object.fromEntries(
    schema.fields
      .filter((f) => attributeVisible(f, values) && values[f.key] != null && values[f.key] !== '')
      .map((f) => [f.key, values[f.key]])
  )
}

/**
 * 名称口径：材料 + 型号 + 颜色（品牌），无空格、缺项跳过、品牌全角括号。
 * 材料取材质字典的中文标签（PC/PET…），与前端 materialMasterFields.composeMaterialName 同源。
 */
export function previewMasterName(
  form: Pick<MaterialMasterForm, 'materialMeta' | 'model' | 'brand'> & {
    color?: string | string[] | null
  },
  dictionaries: Record<string, DictionaryOption[]>
): string {
  return composeMaterialName({
    materialGrade: labelOf(dictionaries.material_meta, form.materialMeta),
    model: form.model,
    color: resolveMaterialColorLabels(form.color, dictionaries.color).join('+'),
    brand: labelOf(dictionaries.brand, form.brand),
  })
}

/** 最终名称：人工改过就用人工值，否则用规则生成值。 */
export function effectiveMasterName(
  form: MaterialMasterForm,
  dictionaries: Record<string, DictionaryOption[]>
): string {
  const generated = previewMasterName(form, dictionaries)
  return form.nameManual ? form.materialName.trim() || generated : generated
}

/** 属性依据（重算时展示取自哪些属性）。 */
export function attributeEvidence(
  schema: MaterialAttributeSchema | undefined,
  values: Record<string, AttributeValue>
): string[] {
  return (schema?.fields || []).flatMap((field) => {
    const value = values[field.key]
    if (!attributeVisible(field, values) || value == null || value === '' || (Array.isArray(value) && !value.length)) {
      return []
    }
    const label = (code: string) => field.options?.find((o) => o.code === code)?.label || code
    const display = typeof value === 'boolean'
      ? value ? '是' : '否'
      : Array.isArray(value)
        ? value.map(label).join('、')
        : field.type === 'enum' ? label(String(value)) : String(value)
    return [`${field.label}：${display}${field.unit || ''}`]
  })
}

export function previewMasterSpecification(
  schema: MaterialAttributeSchema | undefined,
  values: Record<string, AttributeValue>,
  dimensions: { thickness?: string | null; widthSize?: string | null } | '' = {}
): string {
  if (!schema?.fields.length) return ''
  // 属性详情旧调用仅传空串；不再接受任意规格补充文本。
  if (dimensions === '') dimensions = {}
  values = { ...values }
  const thicknessField = schema.fields.find((f) => ['thickness_mm', 'gram_weight_gsm'].includes(f.key))
  if (thicknessField && values[thicknessField.key] == null && dimensions.thickness?.trim()) {
    values[thicknessField.key] = dimensions.thickness
  }
  const parts = (schema?.fields || []).flatMap((f) => {
    const value = values[f.key]
    if (
      !attributeVisible(f, values) ||
      value == null ||
      value === '' ||
      (Array.isArray(value) && !value.length)
    )
      return []
    const label = (code: string) => f.options?.find((o) => o.code === code)?.label || code
    const display =
      typeof value === 'boolean'
        ? value
          ? '是'
          : '否'
        : Array.isArray(value)
          ? value.map(label).join('、')
          : f.type === 'enum'
            ? label(String(value))
            : String(value)
    return [`${f.label}:${display}${f.unit || ''}`]
  })
  if (dimensions.widthSize?.trim()) {
    const size = normalizeMaterialSize(dimensions.widthSize)
    parts.push(`尺寸:${size}${/mm$/i.test(size) ? '' : 'mm'}`)
  }
  return parts.join('；')
}

export function downloadMaterialBlob(blob: Blob, name: string): void {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = name
  anchor.click()
  URL.revokeObjectURL(url)
}

/** 只读取已存策略，禁止根据规格/形态猜测实物单位。 */
export function readMeasurementPolicy(json?: string | null): MeasurementPolicy | null {
  if (!json?.trim()) return null
  const policy = JSON.parse(json) as MeasurementPolicy | null
  if (!policy?.physicalUnit || !policy.priceUnit || !policy.mode) throw new Error('计量策略格式无效，请检查档案配置')
  return { ...policy }
}
