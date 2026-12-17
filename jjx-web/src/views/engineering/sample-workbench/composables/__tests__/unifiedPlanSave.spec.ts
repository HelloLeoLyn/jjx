import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import { usePlanPersistence } from '../usePlanPersistence'
import { workbenchProcessItems } from '../sampleProcessGroups'
import { SampleProcessStatusEnum } from '@/enums/sales'

const api = vi.hoisted(() => ({ getRounds: vi.fn().mockResolvedValue({ data: [] }), saveScheme: vi.fn(), listProcesses: vi.fn(), startEngineering: vi.fn() }))
vi.mock('@/api/sales/sampleOrder', () => ({ sampleOrderApi: api }))
vi.mock('element-plus', () => ({ ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn() } }))

function fixture() {
  const pc = { uid: 'card-1', items: [{ processId: 41, processName: '冲型' }], category: 'PANEL',
    status: 0, materials: '[]', editing: false, operationRemark: '', saveState: 'synced' }
  const context = {
    readonlyMode: ref(false), orderId: ref(10), card: ref({ sampleRound: 1, engineeringNote: '旧备注' }),
    note: ref('旧备注'), planList: ref<any[]>([pc]), printList: ref<any[]>([]), standaloneMaterials: ref<any[]>([]),
    allProcesses: ref<any[]>([]), makeCard: vi.fn(), makePrintRow: vi.fn(), loadBom: vi.fn().mockResolvedValue(undefined),
    refreshCard: vi.fn().mockResolvedValue(undefined), loadSummary: vi.fn().mockResolvedValue(undefined), canSave: vi.fn(() => true),
  }
  const persistence = usePlanPersistence(context)
  persistence.markSaved()
  return { context, persistence, pc }
}
beforeEach(() => { vi.clearAllMocks(); api.saveScheme.mockResolvedValue({}); api.listProcesses.mockResolvedValue({ data: [] }) })

describe('统一保存打样方案', () => {
  it('仅改备注只提交备注和当前轮次，保留工序对象、执行ID及BOM', async () => {
    const { context: c, persistence: p, pc } = fixture()
    c.note.value = '新备注'
    expect(p.hasUnsavedChanges.value).toBe(true)
    const before = c.planList.value
    expect(await p.savePlan()).toBe(true)
    const [id, body] = api.saveScheme.mock.calls[0]
    expect(id).toBe(10)
    expect(body.engineeringNote).toBe('新备注')
    expect(body.roundNo).toBe(1)
    expect(body.items).toBeUndefined()
    expect(body.standaloneMaterials).toBeUndefined()
    expect(c.planList.value).toBe(before)
    expect(c.planList.value[0].items[0].processId).toBe(pc.items[0].processId)
    expect(api.listProcesses).not.toHaveBeenCalled()
    expect(c.loadBom).not.toHaveBeenCalled()
    expect(api.startEngineering).not.toHaveBeenCalled()
    expect(p.hasUnsavedChanges.value).toBe(false)
  })
  it('备注未修改时省略该字段，不让历史null备注阻断原有工序保存', async () => {
    const { context: c, persistence: p } = fixture()
    c.card.value.engineeringNote = null as any
    c.note.value = ''
    p.markSaved()
    c.planList.value[0].operationRemark = '只改工艺'
    expect(await p.savePlan()).toBe(true)
    expect(api.saveScheme.mock.calls[0][1].engineeringNote).toBeUndefined()
    expect(api.saveScheme.mock.calls[0][1].items).toHaveLength(1)
  })
  it('工序、印刷、BOM和工程备注一次请求一起提交', async () => {
    const { context: c, persistence: p } = fixture()
    c.note.value = '整份备注'
    c.planList.value[0].operationRemark = '新工艺'
    c.planList.value[0].materials = JSON.stringify([{ name: '工序材料', qty: 1, split: '60mm' }])
    c.printList.value.push({ printName: '印刷', materials: '[]', category: 'PANEL', status: 0 })
    c.standaloneMaterials.value.push({ name: '独立材料', qty: 1, baseQty: 1, moduleQty: 1, unit: 'PCS', split: '50mm' })
    expect(await p.savePlan()).toBe(true)
    expect(api.saveScheme).toHaveBeenCalledTimes(1)
    const body = api.saveScheme.mock.calls[0][1]
    expect(body.engineeringNote).toBe('整份备注')
    expect(body.items).toHaveLength(2)
    expect(body.items[0].processId).toBe(41)
    expect(JSON.parse(body.items[0].materials)[0].split).toBe('60mm')
    expect(body.items[1].majorCategory).toBe('PRINT')
    expect(body.standaloneMaterials[0].materialName).toBe('独立材料')
    expect(body.standaloneMaterials[0].split).toBe('50mm')
    expect(api.startEngineering).not.toHaveBeenCalled()
  })
  it('保存失败保留工序、印刷、BOM、备注草稿且保持未保存', async () => {
    const { context: c, persistence: p } = fixture()
    c.note.value = '未保存备注'
    c.planList.value[0].operationRemark = '未保存工艺'
    c.printList.value.push({ printName: '印刷草稿', materials: '[]', status: 0 })
    c.standaloneMaterials.value.push({ name: '未保存材料', qty: 1, baseQty: 1, moduleQty: 1, unit: 'PCS' })
    api.saveScheme.mockRejectedValueOnce(new Error('保存失败'))
    expect(await p.savePlan()).toBe(false)
    expect(c.note.value).toBe('未保存备注')
    expect(c.planList.value[0].operationRemark).toBe('未保存工艺')
    expect(c.printList.value[0].printName).toBe('印刷草稿')
    expect(c.standaloneMaterials.value[0].name).toBe('未保存材料')
    expect(c.card.value.engineeringNote).toBe('旧备注')
    expect(p.hasUnsavedChanges.value).toBe(true)
    expect(api.listProcesses).not.toHaveBeenCalled()
    expect(c.refreshCard).not.toHaveBeenCalled()
  })
  it('只读及历史轮不能发保存请求', async () => {
    const { context: c, persistence: p } = fixture()
    c.note.value = '新备注'; c.readonlyMode.value = true
    expect(await p.savePlan()).toBe(false)
    c.readonlyMode.value = false; c.canSave.mockReturnValue(false)
    expect(await p.savePlan()).toBe(false)
    expect(api.saveScheme).not.toHaveBeenCalled()
  })
  it('备注可以明确清空，保存期间的新修改不被标成已保存', async () => {
    const { context: c, persistence: p } = fixture()
    c.note.value = ''
    let done!: (value: unknown) => void
    api.saveScheme.mockImplementationOnce(() => new Promise(resolve => { done = resolve }))
    const pending = p.savePlan()
    expect(api.saveScheme.mock.calls[0][1].engineeringNote).toBe('')
    c.note.value = '稍后的草稿'; done({})
    expect(await pending).toBe(true)
    expect(c.note.value).toBe('稍后的草稿')
    expect(p.hasUnsavedChanges.value).toBe(true)
  })
})


describe('执行后整单保存保护 dev-20261217-001', () => {
  it('保存其他待做行时原样提交锁定行的历史JSON，不补默认值改写历史', async () => {
    const { context: c, persistence: p } = fixture()
    const original = { processId: 41, processName: '旧冲型', status: 1, majorCategory: 'ASSEMBLY', processOrder: 1,
      customProcessParams: '{"historicalKey":"保留"}', materials: '[{"name":"旧片","qty":1}]', processNote: '旧说明', remark: null }
    c.makeCard.mockImplementation((rows, extra) => ({ ...extra, items: workbenchProcessItems(rows), editing: false }))
    api.listProcesses.mockResolvedValue({ data: [original] })
    await p.loadPlan(); p.markSaved()
    c.printList.value.push({ printName: '新印刷', status: 0, materials: null })
    expect(await p.savePlan()).toBe(true)
    const sent = api.saveScheme.mock.calls[0][1].items[0]
    expect(sent).toMatchObject(original)
    expect(sent.customProcessParams).not.toContain('sampleUic')
    expect(sent.materials).toBe(original.materials)
  })
  it('锁定卡片遭直接修改时保存被拒，不掩盖变更、不发请求', async () => {
    const { context: c, persistence: p } = fixture()
    c.planList.value[0].status = SampleProcessStatusEnum.DOING.value
    p.markSaved(); c.planList.value[0].items[0].processName = '篡改名称'
    c.note.value = '也不能部分保存'
    expect(await p.savePlan()).toBe(false)
    expect(api.saveScheme).not.toHaveBeenCalled()
    expect(p.hasUnsavedChanges.value).toBe(true)
  })
})


it('非连续顺序号的执行行原样保存，待做行不会被重排到执行行之前', async () => {
  const { context: c, persistence: p } = fixture()
  const old = { processId: 41, processName: '旧冲型', status: 1, majorCategory: 'ASSEMBLY', processOrder: 10 }
  const todo = { processId: 42, processName: '待做', status: 0, majorCategory: 'ASSEMBLY', processOrder: 20 }
  c.makeCard.mockImplementation((rows, extra) => ({ ...extra, items: workbenchProcessItems(rows), editing: false }))
  api.listProcesses.mockResolvedValue({ data: [old, todo] })
  await p.loadPlan(); p.markSaved()
  c.planList.value[1].operationRemark = '仅改待做'
  expect(await p.savePlan()).toBe(true)
  const items = api.saveScheme.mock.calls[0][1].items
  expect(items.map((row: any) => row.processOrder)).toEqual([10, 20])
})

it('来源与计划/独立材料刀模一并保存，按轮次回读来源', async () => {
  const { context: c, persistence: p } = fixture()
  c.planList.value[0].items[0].dieBindingJson = JSON.stringify({ mode:'DIE',dieId:8,dieNo:'DM-8' })
  c.standaloneMaterials.value.push({ name:'片',baseQty:1,moduleQty:1,unit:'PCS',dieBinding:{mode:'DIE',dieId:9,dieNo:'DM-9'} })
  expect(await p.savePlan()).toBe(true)
  const body = api.saveScheme.mock.calls[0][1]
  expect(JSON.parse(body.items[0].dieBindingJson).dieId).toBe(8)
  expect(JSON.parse(body.standaloneDieBindings[0]).dieId).toBe(9)
  expect(body.sources).toEqual([])
})
