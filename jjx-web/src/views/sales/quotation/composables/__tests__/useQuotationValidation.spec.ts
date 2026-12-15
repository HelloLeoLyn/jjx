import { describe, expect, it } from 'vitest'
import { reactive, ref } from 'vue'
import { useQuotationValidation } from '../useQuotationValidation'
const row = () => ({ productCode: 'P1', productName: '产品', quantity: 1, unitPrice: 10 })
function setup() {
  const form = reactive({ customerId: 1 as number | null, quotationDate: '2026-12-02', validUntil: '2027-01-01', currency: 'CNY', discountAmount: 0, finalAmount: 10, items: [row()] })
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

it('纯空格编码和名称不通过；有效值两侧空格不影响必填判断及重复编码检查', () => {
  const s = setup()
  Object.assign(s.form.items[0], { productCode: ' \t ', productName: '　 ' })
  s.attempted.value = true
  expect(s.issues.value.map(issue => issue.message)).toEqual([
    '第1行：请选择或生成产品编码', '第1行：请填写产品名称',
  ])
  Object.assign(s.form.items[0], { productCode: ' P1 ', productName: ' 产品 ' })
  expect(s.issues.value).toEqual([])
  s.form.items.push(row())
  expect(s.issues.value).toHaveLength(1)
  expect(s.issues.value[0].message).toContain('与第1行重复')
})
it.each([0, -1])('折扣后最终金额%s提前提示，修正后实时清除', (finalAmount) => {
  const s = setup()
  s.form.discountAmount = 10
  s.form.finalAmount = finalAmount
  expect(s.issues.value).toEqual([])
  s.attempted.value = true
  expect(s.issues.value).toEqual([
    { key: 'discountAmount', message: '折扣后最终金额必须大于0，请减少折扣金额' },
  ])
  s.form.finalAmount = 0.01
  expect(s.issues.value).toEqual([])
})
it('仍禁止零单价；未填折扣不增加折扣错误', () => {
  const s = setup()
  s.form.items[0].unitPrice = 0
  s.form.finalAmount = 0
  s.attempted.value = true
  expect(s.issues.value).toHaveLength(1)
  expect(s.issues.value[0].message).toBe('第1行：单价必须大于0')
})
