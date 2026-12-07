import type { ChangeAction, ChangeModule } from './enums'

/** 一条变更明细：一行只表达一个对象的变更（与 biz_requirement_item 对应） */
export interface ChangeRow {
  key: string
  module: ChangeModule
  action: ChangeAction
  targetType?: string
  targetId?: number | null
  targetLabel: string
  field: string
  newValue: string
  remark: string
}

/** 带出的样品需求单（change-request/context 的 sampleOrder 节点） */
export interface SampleOrderHead {
  order_no?: string
  customer_name?: string
  product_code?: string
  product_name?: string
  sample_qty?: number
  engineering_note?: string
  dispatch_to_name?: string
  dispatch_by?: string
  dispatch_time?: string
}

export interface CustomerDoc {
  id: number
  category?: string
  file_name?: string
  version?: string
  drawing_no?: string
  display_name?: string
}

export interface BomItem {
  item_id: number
  material_id?: number
  material_code?: string
  material_name?: string
  quantity?: number
  unit?: string
}

export interface RoutingStep {
  detail_id: number
  process_name?: string
  major_category?: string
  process_order?: number
}

export interface FilmStyle {
  styleId: number
  styleNo?: string
  name?: string
  colorNo?: string
  mesh?: number
}

export interface DrawingItem {
  id: number
  drawing_no?: string
  drawing_name?: string
  version?: string
  file_name?: string
  is_current?: number
}

/** 现行工程资料（只读带出） */
export interface ChangeContext {
  sampleOrder: SampleOrderHead
  customerDocs: CustomerDoc[]
  bom: { version?: string; items?: BomItem[] }
  routing: { version?: string; steps?: RoutingStep[] }
  film: { version?: string; versionId?: number; styles?: FilmStyle[] }
  drawings: DrawingItem[]
  spec: { version_no?: string; status?: string }
}

/** 提交给后端的明细 */
export interface ChangeRowPayload {
  module: ChangeModule
  action: ChangeAction
  targetType?: string
  targetId?: number | null
  targetLabel: string
  field: string
  newValue: string
  remark: string
}
