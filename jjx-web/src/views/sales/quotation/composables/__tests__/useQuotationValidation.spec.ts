import { describe, expect, it } from 'vitest'
import { reactive, ref } from 'vue'
import { useQuotationValidation } from '../useQuotationValidation'
const row = () => ({ productCode: 'P1', productName: '产品', quantity: 1, unitPrice: 10 })
function setup() {
  const form = reactive({ customerId: 1 as number | null, quotationDate: '2026-12-02', validUntil: '2027-01-01', currency: 'CNY', items: [row()] })
  const pending = ref<any[]>([])
  return { form, pending, ...useQuotationValidation(() => form, () => ({ pending }) as any) }
}
describe('报价全部错误及稳定定位身份', () => {
  it('同时收集表头、明细、重复编码及带文件名的附件错误', () => {
    const s = setup(); s.form.customerId = null
    s.form.items[0] = { productCode: '', productName: '', quantity: 0, unitPrice: 0 }
    s.form.items.push(row(), row()); s.pending.value = [{ attachmentId: 7, fileName: '图纸.pdf' }]
    expect(s.issues.value).toEqual([]); s.attempted.value = true
    expect(s.issues.value).toHaveLength(7)
    expect(s.issues.value[0].key).toBe('customerId')
    expect(s.issues.value.at(-1)).toMatchObject({ attachmentId: 7, message: expect.stringContaining('图纸.pdf') })
    expect(s.issues.value.some(i => i.message.includes('第2行重复'))).toBe(true)
  })
  it('删行后身份不串行；行号重算，修正和移除附件实时清除错误', () => {
    const s = setup(); s.form.items.push({ ...row(), quantity: 0 })
    const key = s.fieldKey(s.form.items[1], 'quantity'); s.attempted.value = true
    s.form.items.shift(); expect(s.errorFor(key)).toBe('第1行：数量必须大于0')
    s.form.items[0].quantity = 1; s.pending.value = [{ attachmentId: 7 }, { attachmentId: 8 }]
    expect(s.issues.value).toHaveLength(2); s.pending.value.shift()
    expect(s.issues.value[0].key).toBe('attachment-8'); s.pending.value[0].documentType = 'DRAWING'
    expect(s.issues.value).toEqual([]); s.form.items.splice(0)
    expect(s.issues.value[0].key).toBe('items'); s.form.items.push(row()); expect(s.issues.value).toEqual([])
  })
  it('不新增预计交期及汇率限制；处理中附件沿用原规则', () => {
    const s = setup(); s.attempted.value = true; s.pending.value = [{ attachmentId: 7, state: 'binding' }]
    expect(s.issues.value).toEqual([]); s.form.currency = ''; expect(s.errorFor('currency')).toBe('请选择币种')
    s.reset(); expect(s.issues.value).toEqual([])
  })
})
