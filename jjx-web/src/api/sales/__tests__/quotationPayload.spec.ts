import { describe, expect, it, vi } from 'vitest'

const http = vi.hoisted(() => vi.fn(() => Promise.resolve({})))

vi.mock('@/utils/request', () => ({ default: http }))

import { quotationApi } from '../quotation'

describe('报价单保存 payload', () => {
  it('去掉报价行顶层 customerMaterialNo/specification，保留 productDraft 中的产品资料', async () => {
    http.mockClear()
    await quotationApi.add({
      quotationNo: 'Q-TEST-001',
      customerId: 1,
      customerName: '客户',
      quotationDate: '2026-12-19',
      items: [
        {
          productCode: 'P-001',
          productName: '产品',
          quantity: 1,
          unitPrice: 10,
          amount: 10,
          customerMaterialNo: 'CM-TOP',
          specification: 'TOP-SPEC',
          __rowKey: 'row-1',
          productDraft: {
            productCode: 'P-001',
            customerMaterialNo: 'CM-DRAFT',
            specJson: '{"w":1}',
          },
        } as any,
      ],
    })

    expect(http).toHaveBeenCalledTimes(1)
    const item = http.mock.calls[0][0].data.items[0]
    expect(item).not.toHaveProperty('customerMaterialNo')
    expect(item).not.toHaveProperty('specification')
    expect(item).not.toHaveProperty('__rowKey')
    expect(item.productDraft).toMatchObject({
      productCode: 'P-001',
      customerMaterialNo: 'CM-DRAFT',
      specJson: '{"w":1}',
    })
  })

  it('修改报价单同样去掉顶层产品资料字段，其余报价字段保留', async () => {
    http.mockClear()
    await quotationApi.edit({
      quotationId: 9,
      quotationNo: 'Q-TEST-002',
      customerId: 1,
      customerName: '客户',
      quotationDate: '2026-12-19',
      items: [
        {
          itemId: 9,
          productCode: 'P-002',
          productName: '产品二',
          quantity: 2,
          unitPrice: 12,
          amount: 24,
          customerMaterialNo: 'CM-TOP',
          specification: 'TOP-SPEC',
        } as any,
      ],
    })

    const item = http.mock.calls[0][0].data.items[0]
    expect(item).not.toHaveProperty('customerMaterialNo')
    expect(item).not.toHaveProperty('specification')
    expect(item).toMatchObject({ itemId: 9, productCode: 'P-002', quantity: 2, unitPrice: 12 })
  })
})
