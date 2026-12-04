// src/enums/system/AttachmentEnum.ts
import { createEnum, createNamedEnum } from '../base'

/** 附件列表的展示状态（区别于物理文件的上传生命周期）。 */
export const AttachmentDocumentStatusEnum = createNamedEnum({
  PENDING: { value: 'pending', label: '待保存', tagProps: { type: 'warning' } },
  FAILED: { value: 'failed', label: '绑定失败', tagProps: { type: 'danger' } },
  BOUND: { value: 'ref', label: '已绑定', tagProps: { type: 'success' } },
  TRACE: { value: 'trace', label: '同链路', tagProps: { type: 'info' } },
  LEGACY: { value: 'legacy', label: '历史', tagProps: { type: 'info' } },
}, { type: 'info' })

/**
 * 附件生命周期状态（与后端 AttachmentUploadState 一一对应）
 * LEGACY 历史行保持人工复核；TEMP 临时上传（7 天）；BOUND 已建立引用；ORPHAN 最后一条引用解除（30 天）
 */
export const AttachmentUploadStateEnum = createEnum({
  items: [
    { value: 'LEGACY', label: '历史附件', tagProps: { type: 'info' } },
    { value: 'TEMP', label: '待绑定', tagProps: { type: 'warning' } },
    { value: 'ASSET', label: '永久资产', tagProps: { type: 'success' } },
    { value: 'BOUND', label: '已绑定', tagProps: { type: 'success' } },
    { value: 'ORPHAN', label: '已解绑', tagProps: { type: 'danger' } },
  ],
  defaultTag: { type: 'info' },
})

/**
 * 附件来源类型（与后端 AttachmentSourcePolicy 白名单一致；含旧别名归一）
 */
export const AttachmentSourceTypeEnum = createEnum({
  items: [
    { value: 'work_spec', label: '产品作业规范', tagProps: { type: 'primary' } },
    { value: 'product', label: '产品', tagProps: { type: 'primary' } },
    { value: 'inquiry', label: '询价单', tagProps: { type: 'primary' } },
    { value: 'quotation', label: '报价单', tagProps: { type: 'primary' } },
    { value: 'sales_order', label: '销售订单', tagProps: { type: 'primary' } },
    { value: 'sample', label: '样品单', tagProps: { type: 'primary' } },
    { value: 'sales_delivery', label: '销售发货单', tagProps: { type: 'primary' } },
    { value: 'purchase_order', label: '采购订单', tagProps: { type: 'info' } },
    { value: 'purchase_payment', label: '付款凭证', tagProps: { type: 'info' } },
    { value: 'purchase_receipt', label: '收货票据', tagProps: { type: 'info' } },
    { value: 'purchase_invoice', label: '采购发票', tagProps: { type: 'info' } },
    { value: 'quality_archive', label: '质量档案回传件', tagProps: { type: 'info' } },
    { value: 'quality_template', label: '质量模板文件', tagProps: { type: 'info' } },
    { value: 'production_order', label: '生产工单', tagProps: { type: 'info' } },
    { value: 'material', label: '物料', tagProps: { type: 'info' } },
    { value: 'task', label: '任务', tagProps: { type: 'info' } },
    { value: 'engineering_die', label: '刀模图纸', tagProps: { type: 'info' } },
    { value: 'print_film', label: '印刷菲林', tagProps: { type: 'info' } },
    { value: 'film-style', label: '样式图片', tagProps: { type: 'info' } },
    { value: 'print_artwork_version', label: '旧版印前文件（历史）', tagProps: { type: 'info' } },
  ],
  defaultTag: { type: 'info' },
})

/**
 * 来源类型 → 后端权限码前缀映射（唯一真源是后端 AttachmentSourcePolicy；
 * 前端仅用于提前禁用按钮，后端始终是最终裁决方）
 */
export const ATTACHMENT_SOURCE_PERMISSION: Record<string, string> = {
  work_spec: 'product',
  product: 'product',
  inquiry: 'sales:inquiry',
  quotation: 'sales:quotation',
  sales_order: 'sales:order',
  sample: 'sales:sample',
  // 回签件上传权限为 :add，由业务入口显式传 editPerm。
  sales_delivery: 'sales:delivery:doc',
  purchase_order: 'purchase:order',
  purchase_payment: 'purchase:payment',
  // 收货上传权限为 :add，由业务入口显式传 editPerm。
  purchase_receipt: 'purchase:receipt:doc',
  // 发票文件上传权限为 :add，由业务入口显式传 editPerm。
  purchase_invoice: 'purchase:invoice:doc',
  // 质量档案回传件上传权限为 :add，由业务入口显式传 editPerm。
  quality_archive: 'production:quality-archive:doc',
  // 质量模板文件上传权限为 :add，由业务入口显式传 editPerm。
  quality_template: 'production:quality-template:doc',
  production_order: 'production:order',
  material: 'inventory:material',
}

/** 旧别名 → 规范来源（与后端 AttachmentSourcePolicy.canonical 同表） */
export const ATTACHMENT_SOURCE_ALIAS: Record<string, string> = {
  order: 'sales_order',
  sample_order: 'sample',
  purchase: 'purchase_order',
  production: 'production_order',
}

/**
 * 来源类型 → 单号前缀编码（用于附件展示名拼装）。
 * 真源：`jjx-docs/design/doc-no-rules-dev-20260922-023.md` §4「前缀登记表」——直接复用单号前缀，不另造码。
 * 注：非 status 值，故意不用 createEnum（避免状态魔法值门禁误伤）。
 */
export const ATTACHMENT_SOURCE_CODE: Record<string, string> = {
  work_spec: 'PROD',
  product: 'PROD',
  inquiry: 'INQ',
  quotation: 'QT',
  sales_order: 'SO',
  sample: 'SP',
  sales_delivery: 'DL',
  purchase_order: 'PO',
  purchase_payment: 'PAY',
  purchase_receipt: 'IN',
  purchase_invoice: 'INV',
  quality_archive: 'QA',
  quality_template: 'TMPL',
  production_order: 'WO',
  material: 'MTR',
}

/** 取来源类型编码；未知来源回退大写原值（不静默为空） */
export function attachmentSourceCode(source?: string | null): string {
  if (!source) return ''
  return ATTACHMENT_SOURCE_CODE[source] || source.toUpperCase()
}

/**
 * 一级资料分类编码 → 短码（仅供展示名拼装；**真源仍是字典** `attachment_category.item_key`，
 * 这里只是一张"编码 → 短码"对照表，用来把名字写短）。未知编码回退原键，不静默为空。
 */
export const ATTACHMENT_CATEGORY_CODE: Record<string, string> = {
  BUSINESS_DOC: 'BIZ',
  CUSTOMER_DOC: 'CUS',
  ENGINEERING_DOC: 'ENG',
  GENERAL: 'GEN',
  QUALITY_DOC: 'QUA',
}

/** 二级资料类型编码 → 短码（同上；真源是字典 attachment_document_type.item_key） */
export const ATTACHMENT_DOCUMENT_TYPE_CODE: Record<string, string> = {
  CONTRACT: 'CT',
  ORDER_CONFIRMATION: 'OC',
  SALES_INQUIRY_ATTACHMENT: 'IA',
  SALES_QUOTATION_ATTACHMENT: 'QA',
  /** 报价审核凭证（dev-20261018-006） */
  SALES_QUOTATION_REVIEW_EVIDENCE: 'RE',
  /** 客户反馈凭证（dev-20261018-006） */
  SALES_QUOTATION_CUSTOMER_EVIDENCE: 'CE',
  CUSTOMER_APPROVAL: 'CA',
  CUSTOMER_DRAWING: 'CD',
  CUSTOMER_REQUIREMENT: 'CR',
  CUSTOMER_SAMPLE: 'CS',
  PRODUCT_IMAGE: 'PI',
  PRODUCT_SPECIFICATION: 'PS',
  BOM: 'BOM',
  DIE_CUTTING_PARAMETER: 'DP',
  DIE_DRAWING: 'DD',
  ENGINEERING_DRAWING: 'ED',
  INK_MIXING_RECORD: 'IM',
  PRINTING_PROCESS: 'PP',
  PROCESS_ROUTE: 'PR',
  WORK_INSTRUCTION: 'WI',
  OTHER: 'OT',
  ABNORMAL_REPORT: 'AR',
  CERTIFICATE_OF_CONFORMITY: 'CC',
  DEFECT_PHOTO: 'DF',
  INSPECTION_REPORT: 'IR',
  TEST_RECORD: 'TR',
  // 2026-10-13 M1（dev-20261013-038）：工程技术资料下新增 8 个二级（对应原 19 类别的图种/生产资料）
  STRUCTURE_DRAWING: 'SD',
  OUTLINE_DRAWING: 'OD',
  PANEL_DRAWING: 'PD',
  CIRCUIT_DRAWING: 'CI',
  FILM: 'FL',
  CONFIRM_DRAWING: 'CF',
  PRINT_GUIDE: 'PG',
  COLOR_CHECK: 'CK',
}

/** 一级编码 → 短码；未知回退原键 */
export function attachmentCategoryCode(itemKey?: string | null): string {
  if (!itemKey) return ''
  return ATTACHMENT_CATEGORY_CODE[itemKey] || itemKey
}

/** 二级编码 → 短码；未知回退原键 */
export function attachmentDocumentTypeCode(itemKey?: string | null): string {
  if (!itemKey) return ''
  return ATTACHMENT_DOCUMENT_TYPE_CODE[itemKey] || itemKey
}

/** 归一来源类型；未知来源原样返回（由后端 fail-closed 拒绝） */
export function canonicalAttachmentSource(source?: string | null): string {
  if (!source) return ''
  return ATTACHMENT_SOURCE_ALIAS[source] || source
}
