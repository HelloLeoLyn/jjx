import type { ProductFormData } from '@/types/product'
import type { ProductCodeResult } from '@/composables/useProductCode'

export type ProductDraftPayload = Partial<ProductFormData> & Partial<ProductCodeResult>

/**
 * 单据行内新建产品确认后回填明细行（dev-20261216-035）。
 * 产品名称留空或等于预览编码时按编码显示，保存时后端按真实编码落档案；
 * 完整草稿随行提交，由后端复用产品管理新增入口建档。
 */
export function fillProductDraftRow(row: any, params: ProductDraftPayload) {
  const code = params.productCode || ''
  Object.assign(row, {
    productCode: code,
    productName: params.productName?.trim() || code,
    customerMaterialNo: params.customerMaterialNo || '',
    specification: params.specJson || '',
    serialNo: params.serialNo,
    panelType: params.panelType,
    panelFeature: params.panelFeature,
    circuitType: params.circuitType,
    circuitFeature: params.circuitFeature,
    productDraft: { ...params },
  })
  if (!row.unit) row.unit = 'PCS'
}

/** 切回已有产品或清空产品时，清掉行上的新建草稿与编码参数，避免沿用上一个产品。 */
export function clearProductRow(row: any) {
  Object.assign(row, {
    productId: undefined,
    productCode: '',
    productName: '',
    customerMaterialNo: '',
    specification: '',
    serialNo: undefined,
    panelType: undefined,
    panelFeature: undefined,
    circuitType: undefined,
    circuitFeature: undefined,
    productDraft: undefined,
  })
}
