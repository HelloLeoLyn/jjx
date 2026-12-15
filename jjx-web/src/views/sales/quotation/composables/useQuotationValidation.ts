import { computed, ref } from 'vue'
import type { FormRules } from 'element-plus'
import type { AttachmentSession } from '@/composables/useAttachmentSession'

export interface QuotationValidationIssue {
  key: string
  message: string
  attachmentId?: number
}

/** 汇总报价保存预检及定位身份；金额沿用已有最终金额，不重复计算。 */
export function useQuotationValidation(form: () => any, session: () => AttachmentSession) {
  const attempted = ref(false)
  const rules: FormRules = {
    customerId: [{ required: true, message: '请选择客户', trigger: 'change' }],
    quotationDate: [{ required: true, message: '请选择报价日期', trigger: 'change' }],
    validUntil: [{ required: true, message: '请选择有效期至', trigger: 'change' }],
    currency: [{ required: true, message: '请选择币种', trigger: 'change' }],
  }
  const identities = new WeakMap<object, string>()
  let sequence = 0
  function rowKey(row: object) {
    if (!identities.has(row)) identities.set(row, `item-${++sequence}`)
    return identities.get(row)!
  }
  function fieldKey(row: object, field: string) { return `${rowKey(row)}-${field}` }

  const issues = computed<QuotationValidationIssue[]>(() => {
    if (!attempted.value) return []
    const data = form()
    const result: QuotationValidationIssue[] = []
    for (const [field, fieldRules] of Object.entries(rules)) {
      const rule = (fieldRules as Array<{ message: string }>)[0]
      const value = data[field]
      if (value === undefined || value === null || value === '' || (Array.isArray(value) && !value.length)) {
        result.push({ key: field, message: rule.message })
      }
    }
    const items = data.items || []
    if (!items.length) result.push({ key: 'items', message: '请至少添加一条报价明细' })
    const seen = new Map<string, number>()
    items.forEach((item: any, index: number) => {
      const add = (field: string, message: string) => result.push({
        key: fieldKey(item, field), message: `第${index + 1}行：${message}`,
      })
      if (!item.productCode?.trim()) add('productCode', '请选择或生成产品编码')
      if (!item.productName?.trim()) add('productName', '请填写产品名称')
      if (item.quantity <= 0) add('quantity', '数量必须大于0')
      if (item.unitPrice <= 0) add('unitPrice', '单价必须大于0')
      const code = (item.productCode || '').trim()
      if (code) {
        if (seen.has(code)) add('productCode', `产品编码 ${code} 与第${seen.get(code)}行重复，请重新生成`)
        else seen.set(code, index + 1)
      }
    })
    // 提前提示已有审核/发送门禁：折扣后最终金额必须大于0。
    if (data.discountAmount > 0 && data.finalAmount <= 0) {
      result.push({ key: 'discountAmount', message: '折扣后最终金额必须大于0，请减少折扣金额' })
    }
    // 与原容器的待保存附件校验一致，不引入新的锁定/上传限制。
    for (const entry of session().pending?.value || []) {
      if (entry.state !== 'binding' && !entry.documentType) result.push({
        key: `attachment-${entry.attachmentId}`, attachmentId: entry.attachmentId,
        message: `待保存附件「${entry.fileName || entry.attachmentId}」未选择资料类型（二级）`,
      })
    }
    return result
  })
  function errorFor(key: string) { return issues.value.find(issue => issue.key === key)?.message || '' }
  function reset() { attempted.value = false }
  return { attempted, rules, issues, rowKey, fieldKey, errorFor, reset }
}
