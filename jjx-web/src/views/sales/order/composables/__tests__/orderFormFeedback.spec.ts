import { describe, expect, it } from 'vitest'
import { firstFieldErrorMessage, toastOffset } from '../orderFormFeedback'

describe('订单表单校验提示（dev-20261211-014）', () => {
  it('取第一条字段错误文案', () => {
    expect(
      firstFieldErrorMessage({
        deliveryDate: [{ message: '请选择交货日期' }],
        customerId: [{ message: '请选择客户' }],
      })
    ).toBe('请选择交货日期')
  })

  it('无错误对象或空文案时返回空串', () => {
    expect(firstFieldErrorMessage(null)).toBe('')
    expect(firstFieldErrorMessage('x')).toBe('')
    expect(firstFieldErrorMessage({})).toBe('')
    expect(firstFieldErrorMessage({ a: [] })).toBe('')
    expect(firstFieldErrorMessage({ a: [{ message: '  ' }] })).toBe('')
  })

  it('弹窗偏移随视口高度靠近中部，且不小于 80', () => {
    const original = window.innerHeight
    try {
      Object.defineProperty(window, 'innerHeight', { value: 1000, configurable: true })
      expect(toastOffset()).toBe(350)
      Object.defineProperty(window, 'innerHeight', { value: 100, configurable: true })
      expect(toastOffset()).toBe(80)
    } finally {
      Object.defineProperty(window, 'innerHeight', { value: original, configurable: true })
    }
  })
})
