/**
 * 领料预览公共行模型：打样领料与生产领料各自保留业务字段与计算，
 * 这里只约定两侧共用的物料标识、规格与模数/基数展示字段。
 */
export interface PickPreviewMaterialRow {
  materialId?: number | null
  materialCode?: string | null
  materialName?: string | null
  specification?: string | null
  unit?: string | null
  moduleQty?: number | string | null
  baseQty?: number | string | null
}
