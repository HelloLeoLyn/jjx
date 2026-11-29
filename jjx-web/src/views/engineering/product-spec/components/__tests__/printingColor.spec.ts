import { describe, expect, it } from 'vitest'
import { printingColor } from '../workSpecProcessRows'

describe('印刷色号展示口径', () => {
  it('优先显示工序手改值，显式清空不恢复旧色号', () => {
    const row = { customProcessParams: '{"colorNo":"C001"}', printRequirements: '{"styles":[{"inkColor":"C099"}]}' }
    expect(printingColor(row)).toBe('C099')
    expect(printingColor({ ...row, printRequirements: '{"styles":[{"inkColor":""}]}' })).toBe('')
  })
  it('旧记录与未填写新色号可以兜底，缺失与空值有区别', () => {
    expect(printingColor({ customProcessParams: '{"colorNo":"C001"}' })).toBe('C001')
    expect(printingColor({ customProcessParams: { colorNo: 'C001' }, printRequirements: { styles: [{}] } })).toBe('C001')
    expect(printingColor({ customProcessParams: '{"colorNo":""}' })).toBe('')
    expect(printingColor({})).toBeUndefined()
  })
  it('多样式按原顺序汇总去重，不改变传入资料', () => {
    const row = { printRequirements: { styles: [{ inkColor: 'C002' }, { inkColor: 'C001' }, { inkColor: 'C002' }] } }
    const before = JSON.stringify(row)
    expect(printingColor(row)).toBe('C002 / C001')
    expect(JSON.stringify(row)).toBe(before)
  })
  it('快照自成来源，空快照和缺色号快照不借用当前工序', () => {
    const row = { printRequirements: '{"styles":[{"inkColor":"当前色"}]}', customProcessParams: '{"colorNo":"当前旧色"}' }
    expect(printingColor({ ...row, printingSnapshot: { requirements: { styles: [{ inkColor: '历史色' }] } } })).toBe('历史色')
    expect(printingColor({ ...row, printingSnapshot: { requirements: { styles: [{ inkColor: '' }] } } })).toBe('')
    expect(printingColor({ ...row, printingSnapshot: { customProcessParams: '{"colorNo":"历史旧色"}' } })).toBe('历史旧色')
    expect(printingColor({ ...row, printingSnapshot: {} })).toBeUndefined()
  })
  it.each(['{bad', '[]', '{"styles":{}}', '{"styles":[null]}', '{"styles":[{"inkColor":{}}]}'])('异常要求%s明确显示未核验', printRequirements => {
    expect(printingColor({ printRequirements, customProcessParams: '{"colorNo":"不能掩盖异常"}' })).toBe('色号未核验')
  })
  it('合法新色号不受无须读取的旧参数损坏影响', () => {
    expect(printingColor({ printRequirements: '{"styles":[{"inkColor":"C099"}]}', customProcessParams: '{bad' })).toBe('C099')
    expect(printingColor({ customProcessParams: '{bad' })).toBe('色号未核验')
  })
})
