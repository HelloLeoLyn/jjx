import { beforeEach, describe, expect, it, vi } from 'vitest'
import request from '@/utils/request'
import { inkBatchApi } from '../inkBatch'
import { InkBatchStatusEnum, InkSourceTypeEnum } from '@/enums/product/inkBatch'

vi.mock('@/utils/request', () => ({ default: { post: vi.fn(), put: vi.fn() } }))

/** 模拟详情原样进入编辑/复制表单：包含后端计算值和未来新增的展示字段。 */
function detailForm() {
  return {
    batchId: 9,
    batchNo: 'INK-2612-0009',
    revision: 7,
    history: [{ by: 'admin' }],
    location: '旧位置',
    productName: '展示产品名',
    totalGrams: 4,
    futureDisplay: '只读',
    tankNo: 'A-1',
    locationId: 12,
    colorNo: '186 C',
    colorSample: '#C8102E',
    colorSampleNote: '签样说明',
    machineType: 'M1',
    productId: 3,
    sourceType: InkSourceTypeEnum.WORK_SPEC.value,
    sourceId: 15,
    sourceNo: 'SPEC-15',
    sourceProcess: '正面丝印',
    solvent: '溶剂说明',
    worker: '调墨员',
    mixedDate: '2026-12-12',
    remainingGrams: 1.125,
    status: InkBatchStatusEnum.AVAILABLE.value,
    expectedRevision: 7,
    reason: '订正重量',
    materials: [
      { materialId: 11, name: '红墨', weight: 1, percentage: 25, futureMaterialLabel: '只读' },
      { name: '手输白墨', weight: 3, percentage: 75 },
    ],
  }
}
function expectedCommand() {
  return {
    tankNo: 'A-1',
    locationId: 12,
    colorNo: '186 C',
    colorSample: '#C8102E',
    colorSampleNote: '签样说明',
    machineType: 'M1',
    productId: 3,
    sourceType: InkSourceTypeEnum.WORK_SPEC.value,
    sourceId: 15,
    sourceNo: 'SPEC-15',
    sourceProcess: '正面丝印',
    solvent: '溶剂说明',
    worker: '调墨员',
    mixedDate: '2026-12-12',
    remainingGrams: 1.125,
    status: InkBatchStatusEnum.AVAILABLE.value,
    expectedRevision: 7,
    reason: '订正重量',
    materials: [
      { materialId: 11, name: '红墨', weight: 1 },
      { name: '手输白墨', weight: 3 },
    ],
  }
}
beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(request.post).mockResolvedValue({ data: { batchId: 10 } })
  vi.mocked(request.put).mockResolvedValue({ data: { batchId: 9 } })
})
describe('油墨调配保存请求契约', () => {
  it.each(['create', 'update'] as const)(
    '%s只提交保存字段，过滤顶层及原料派生值且不修改表单',
    async (action) => {
      const input = detailForm()
      const before = JSON.stringify(input)
      if (action === 'create') await inkBatchApi.create(input)
      else await inkBatchApi.update(9, input)
      const call = vi.mocked(action === 'create' ? request.post : request.put).mock.calls[0]
      expect(call[0]).toBe(
        action === 'create'
          ? '/engineering/printing/ink-batches'
          : '/engineering/printing/ink-batches/9'
      )
      const payload = JSON.parse(JSON.stringify(call[1]))
      expect(payload).toEqual(expectedCommand())
      expect(JSON.stringify(input)).toBe(before)
      expect(call[1]).not.toBe(input)
      expect((call[1] as any).materials).not.toBe(input.materials)
    }
  )
  it('修改重量后不回传旧百分比，保留乐观锁版本与修改原因', async () => {
    const input = detailForm()
    input.materials[0].weight = 1.234
    await inkBatchApi.update(9, input)
    const payload = vi.mocked(request.put).mock.calls[0][1] as any
    expect(payload.materials[0]).toEqual({ materialId: 11, name: '红墨', weight: 1.234 })
    expect(payload).toMatchObject({ expectedRevision: 7, reason: '订正重量' })
    expect(input.materials[0].percentage).toBe(25)
  })
  it('复制配方新建允许无版本号、无来源和空色样，仍保留手输原料', async () => {
    const input = {
      ...detailForm(),
      expectedRevision: undefined,
      sourceType: null,
      sourceId: null,
      sourceNo: '',
      sourceProcess: '',
      productId: null,
      colorSample: '',
      colorSampleNote: '',
      reason: '',
    }
    await inkBatchApi.create(input)
    const payload = JSON.parse(JSON.stringify(vi.mocked(request.post).mock.calls[0][1]))
    expect(payload).not.toHaveProperty('expectedRevision')
    expect(payload).not.toHaveProperty('productName')
    expect(payload).toMatchObject({
      sourceType: null,
      sourceId: null,
      sourceNo: '',
      productId: null,
      colorSample: '',
      colorSampleNote: '',
      reason: '',
    })
    expect(payload.materials[1]).toEqual({ name: '手输白墨', weight: 3 })
  })

  it('位置选择器传入字符串 location_id 时在提交边界转成数字', async () => {
    await inkBatchApi.create({ ...detailForm(), locationId: '12' })
    const payload = vi.mocked(request.post).mock.calls[0][1] as any
    expect(payload).toMatchObject({ tankNo: 'A-1', locationId: 12 })
  })

  it('小格号原样提交；清空序号提交时缺省（后端按整格处理）', async () => {
    await inkBatchApi.create({ ...detailForm(), slotNo: 7 })
    expect(vi.mocked(request.post).mock.calls[0][1]).toMatchObject({ slotNo: 7 })
    await inkBatchApi.update(9, { ...detailForm(), slotNo: null })
    const payload = vi.mocked(request.put).mock.calls[0][1] as any
    expect(payload).not.toHaveProperty('slotNo')
  })
})
