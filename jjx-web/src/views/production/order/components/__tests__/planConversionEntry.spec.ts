import { describe, expect, it, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import ts from 'typescript'
import { ref } from 'vue'
// Exercise the actual page handlers with injected request/router boundaries; the panel DOM is tested separately.
const source = readFileSync(resolve(process.cwd(), 'src/views/production/order/index.vue'), 'utf8')
  .split('<script setup lang="ts">')[1]
  .split('</script>')[0]
const tree = ts.createSourceFile('page.ts', source, ts.ScriptTarget.Latest, true, ts.ScriptKind.TS)
function handler(name: string, context: Record<string, any>) {
  let text = ''
  for (const node of tree.statements) {
    if (ts.isFunctionDeclaration(node) && node.name?.text === name) text = node.getText(tree)
    if (ts.isVariableStatement(node))
      for (const declaration of node.declarationList.declarations)
        if (declaration.name.getText(tree) === name)
          text = `const ${name}=${declaration.initializer!.getText(tree)}`
  }
  if (!text) throw new Error(`Missing page handler ${name}`)
  const output = ts.transpile(`let convertCheckGeneration=0;${text};return ${name}`, {
    target: ts.ScriptTarget.ES2022,
  })
  return new Function(...Object.keys(context), output)(...Object.values(context))
}
function fixture() {
  const context: any = {
    convertBlocked: ref(false),
    converting: ref(false),
    convertPlan: ref({ orderId: 5 }),
    convertRows: ref([{ productId: 2, plannedQuantity: 30 }]),
    convertDialogVisible: ref(true),
    convertCreateInk: ref(true),
    convertedIds: ref([]),
    convertResultVisible: ref(false),
    refreshData: vi.fn(),
    openConvertedInk: vi.fn(),
    convertPlanToWorkOrders: vi.fn(),
    ElMessage: { error: vi.fn(), success: vi.fn() },
    console: { error: vi.fn() },
  }
  return { context, submit: handler('submitConvert', context) }
}
describe('计划转工单真实工单衔接', () => {
  it('转换失败或阻断时不打开油墨需求，不保留伪造工单', async () => {
    const { context: c, submit } = fixture()
    c.convertBlocked.value = true
    await submit()
    expect(c.convertPlanToWorkOrders).not.toHaveBeenCalled()
    c.convertBlocked.value = false
    c.convertPlanToWorkOrders.mockRejectedValue(new Error('失败'))
    await submit()
    expect(c.openConvertedInk).not.toHaveBeenCalled()
    expect(c.convertResultVisible.value).toBe(false)
  })
  it('单工单只用服务端ID进入需求，多工单先选择且不按计划ID建单', async () => {
    const { context: c, submit } = fixture()
    c.convertPlanToWorkOrders.mockResolvedValue({ code: 200, data: [11] })
    await submit()
    expect(c.openConvertedInk).toHaveBeenCalledWith(11)
    expect(c.openConvertedInk).not.toHaveBeenCalledWith(5)
    c.openConvertedInk.mockClear()
    c.convertPlanToWorkOrders.mockResolvedValue({ code: 200, data: [12, 13] })
    await submit()
    expect(c.convertedIds.value).toEqual([12, 13])
    expect(c.convertResultVisible.value).toBe(true)
    expect(c.openConvertedInk).not.toHaveBeenCalled()
  })
  it('较晚返回的旧计划校验不能覆盖新计划', async () => {
    let finish!: (value: any) => void
    const c: any = {
      convertPrecheck: ref(null),
      convertCheckError: ref(''),
      convertPlan: ref({ orderId: 1 }),
      convertChecking: ref(false),
      convertCreateInk: ref(false),
      hasPermi: () => true,
      getPlanConvertPrecheck: vi
        .fn()
        .mockReturnValueOnce(
          new Promise((resolve) => {
            finish = resolve
          })
        )
        .mockResolvedValueOnce({
          data: { planId: 2, ink: { verified: true, required: false, rows: [] } },
        }),
    }
    const load = handler('loadConvertPrecheck', c),
      old = load(1)
    c.convertPlan.value = { orderId: 2 }
    await load(2)
    finish({ data: { planId: 1 } })
    await old
    expect(c.convertPrecheck.value.planId).toBe(2)
    expect(c.convertCreateInk.value).toBe(false)
  })
  it('用料入口按拆分合计跳转，保存草稿；无效数量不跳转', async () => {
    const c: any = { openingMaterialCalculation: ref(false), converting: ref(false), hasPermi: () => true,
      convertPlan: ref({ orderId: 7 }), convertRows: ref([{ plannedQuantity: 100, planEndDate: '2026-12-20' },
        { plannedQuantity: 200, planEndDate: '2026-12-21' }]), convertTotalQty: ref(300), convertRemaining: ref(800),
      convertCreateInk: ref(false), convertDialogVisible: ref(true),
      savePlanConversionDraft: vi.fn().mockReturnValue('draft-123'), discardPlanConversionDraft: vi.fn(),
      route: { path: '/production/order', query: {} },
      router: { replace: vi.fn().mockResolvedValue(undefined), push: vi.fn().mockResolvedValue(undefined) }, ElMessage: { warning: vi.fn(), error: vi.fn() } }
    const open = handler('openPlanMaterialCalculation', c)
    await open()
    expect(c.savePlanConversionDraft).toHaveBeenCalledWith(expect.objectContaining({ rows: c.convertRows.value, createInk: false }))
    expect(c.router.replace).toHaveBeenCalledWith({ path: '/production/order', query: { conversionDraft: 'draft-123' } })
    expect(c.router.push).toHaveBeenCalledWith({ path: '/production-material/calculation', query: {
      sourceType: 'productionPlan', orderId: '7', requestedQuantity: '300', demandDate: '2026-12-21', conversionDraft: 'draft-123' } })
    c.router.push.mockClear()
    c.convertRows.value[0].plannedQuantity = 0
    await open()
    expect(c.router.push).not.toHaveBeenCalled()
  })
  it('返回恢复原拆分草稿，刷新计划剩余额度并保留未勾选油墨选项', async () => {
    const rows = [{ plannedQuantity: 100, planStartDate: '2026-12-19', planEndDate: '2026-12-20', priority: 'high', remark: '先做' },
      { plannedQuantity: 200, planStartDate: '2026-12-20', planEndDate: '2026-12-21', priority: 'medium', remark: '后做' }]
    const c: any = { readPlanConversionDraft: vi.fn().mockReturnValue({ plan: { orderId: 7 }, rows, createInk: false }),
      discardPlanConversionDraft: vi.fn(), convertPlan: ref(null), convertRows: ref([]), convertCreateInk: ref(true),
      convertedIds: ref([11]), convertDialogVisible: ref(false), convertChecking: ref(false), convertPrecheck: ref(null), convertCheckError: ref(''),
      getProductionOrderDetail: vi.fn().mockResolvedValue({ data: { orderId: 7, remainingQuantity: 350 } }),
      loadConvertPrecheck: vi.fn(), ElMessage: { warning: vi.fn() } }
    await handler('restorePlanConversionDraft', c)('draft-123')
    expect(c.convertRows.value).toEqual(rows)
    expect(c.convertPlan.value.remainingQuantity).toBe(350)
    expect(c.convertCreateInk.value).toBe(false)
    expect(c.loadConvertPrecheck).toHaveBeenCalledWith(7, true)
    expect(c.convertDialogVisible.value).toBe(true)
    expect(c.discardPlanConversionDraft).toHaveBeenCalledWith('draft-123')
  })
  it('重读校验时保留已取消勾选的油墨选项', async () => {
    const c: any = { convertPrecheck: ref(null), convertCheckError: ref(''), convertPlan: ref({ orderId: 7 }),
      convertChecking: ref(false), convertCreateInk: ref(false), hasPermi: () => true,
      getPlanConvertPrecheck: vi.fn().mockResolvedValue({ data: { ink: { verified: true, required: true, rows: [{ availableGrams: 0 }] } } }) }
    await handler('loadConvertPrecheck', c)(7, true)
    expect(c.convertCreateInk.value).toBe(false)
  })

})
