import { describe, expect, it, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import ts from 'typescript'
import { ref } from 'vue'
// Exercise the actual page handlers with injected request/router boundaries; the panel DOM is tested separately.
const pageSource = readFileSync(resolve(process.cwd(), 'src/views/production/order/index.vue'), 'utf8')
const source = pageSource.split('<script setup lang="ts">')[1].split('</script>')[0]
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
    refreshData: vi.fn(),
    convertPlanToWorkOrders: vi.fn(),
    ElMessage: { error: vi.fn(), success: vi.fn() },
    console: { error: vi.fn() },
    router: { push: vi.fn() },
    inkDemandApi: { createForOrder: vi.fn() },
  }
  return { context, submit: handler('submitConvert', context) }
}
describe('计划转工单不再发起油墨需求', () => {
  it('转工单弹窗、结果流程与草稿都不再包含油墨发起入口', () => {
    expect(pageSource).not.toContain('转工单后发起油墨需求')
    expect(pageSource).not.toContain('工单已生成 · 油墨准备')
    expect(pageSource).not.toContain('convertCreateInk')
    expect(pageSource).not.toContain('convertResultVisible')
    expect(pageSource).not.toContain('openConvertedInk')
    expect(pageSource).not.toContain('fromPlan')
    expect(pageSource).not.toContain('createForOrder')
  })

  it('转换失败或阻断时保持原状，不打开油墨需求也不创建', async () => {
    const { context: c, submit } = fixture()
    c.convertBlocked.value = true
    await submit()
    expect(c.convertPlanToWorkOrders).not.toHaveBeenCalled()
    expect(c.convertDialogVisible.value).toBe(true)
    c.convertBlocked.value = false
    c.convertPlanToWorkOrders.mockRejectedValue(new Error('失败'))
    await submit()
    expect(c.convertDialogVisible.value).toBe(true)
    expect(c.router.push).not.toHaveBeenCalled()
    expect(c.inkDemandApi.createForOrder).not.toHaveBeenCalled()
  })

  it('单工单或多工单转换成功后只关闭弹窗并刷新，不跳油墨需求也不创建', async () => {
    const { context: c, submit } = fixture()
    c.convertPlanToWorkOrders.mockResolvedValue({ code: 200, data: [11] })
    await submit()
    expect(c.convertDialogVisible.value).toBe(false)
    expect(c.refreshData).toHaveBeenCalled()
    expect(c.router.push).not.toHaveBeenCalled()
    expect(c.inkDemandApi.createForOrder).not.toHaveBeenCalled()
    c.convertDialogVisible.value = true
    c.refreshData.mockClear()
    c.convertPlanToWorkOrders.mockResolvedValue({ code: 200, data: [12, 13] })
    await submit()
    expect(c.convertDialogVisible.value).toBe(false)
    expect(c.refreshData).toHaveBeenCalled()
    expect(c.router.push).not.toHaveBeenCalled()
    expect(c.inkDemandApi.createForOrder).not.toHaveBeenCalled()
  })

  it('较晚返回的旧计划校验不能覆盖新计划，只读油墨校验结果仍保留', async () => {
    let finish!: (value: any) => void
    const c: any = {
      convertPrecheck: ref(null),
      convertCheckError: ref(''),
      convertPlan: ref({ orderId: 1 }),
      convertChecking: ref(false),
      getPlanConvertPrecheck: vi
        .fn()
        .mockReturnValueOnce(
          new Promise((resolve) => {
            finish = resolve
          })
        )
        .mockResolvedValueOnce({
          data: {
            planId: 2,
            ink: { verified: true, required: true, rows: [{ colorNo: 'C1', availableGrams: 0 }] },
          },
        }),
    }
    const load = handler('loadConvertPrecheck', c),
      old = load(1)
    c.convertPlan.value = { orderId: 2 }
    await load(2)
    finish({ data: { planId: 1 } })
    await old
    expect(c.convertPrecheck.value.planId).toBe(2)
    expect(c.convertPrecheck.value.ink.required).toBe(true)
    expect(c.convertPrecheck.value.ink.rows[0].colorNo).toBe('C1')
  })

  it('用料入口按拆分合计跳转，草稿不再带油墨发起字段；无效数量不跳转', async () => {
    const c: any = { openingMaterialCalculation: ref(false), converting: ref(false), hasPermi: () => true,
      convertPlan: ref({ orderId: 7 }), convertRows: ref([{ plannedQuantity: 100, planEndDate: '2026-12-20' },
        { plannedQuantity: 200, planEndDate: '2026-12-21' }]), convertTotalQty: ref(300), convertRemaining: ref(800),
      convertDialogVisible: ref(true),
      savePlanConversionDraft: vi.fn().mockReturnValue('draft-123'), discardPlanConversionDraft: vi.fn(),
      route: { path: '/production/order', query: {} },
      router: { replace: vi.fn().mockResolvedValue(undefined), push: vi.fn().mockResolvedValue(undefined) }, ElMessage: { warning: vi.fn(), error: vi.fn() } }
    const open = handler('openPlanMaterialCalculation', c)
    await open()
    expect(c.savePlanConversionDraft).toHaveBeenCalledWith(expect.objectContaining({ rows: c.convertRows.value }))
    expect(c.savePlanConversionDraft.mock.calls[0][0]).not.toHaveProperty('createInk')
    expect(c.router.replace).toHaveBeenCalledWith({ path: '/production/order', query: { conversionDraft: 'draft-123' } })
    expect(c.router.push).toHaveBeenCalledWith({ path: '/production-material/calculation', query: {
      sourceType: 'productionPlan', orderId: '7', requestedQuantity: '300', demandDate: '2026-12-21', conversionDraft: 'draft-123' } })
    c.router.push.mockClear()
    c.convertRows.value[0].plannedQuantity = 0
    await open()
    expect(c.router.push).not.toHaveBeenCalled()
  })

  it('返回恢复原拆分草稿，刷新计划剩余额度并重新读取校验', async () => {
    const rows = [{ plannedQuantity: 100, planStartDate: '2026-12-19', planEndDate: '2026-12-20', priority: 'high', remark: '先做' },
      { plannedQuantity: 200, planStartDate: '2026-12-20', planEndDate: '2026-12-21', priority: 'medium', remark: '后做' }]
    const c: any = { readPlanConversionDraft: vi.fn().mockReturnValue({ plan: { orderId: 7 }, rows }),
      discardPlanConversionDraft: vi.fn(), convertPlan: ref(null), convertRows: ref([]),
      convertDialogVisible: ref(false), convertChecking: ref(false), convertPrecheck: ref(null), convertCheckError: ref(''),
      getProductionOrderDetail: vi.fn().mockResolvedValue({ data: { orderId: 7, remainingQuantity: 350 } }),
      loadConvertPrecheck: vi.fn(), ElMessage: { warning: vi.fn() } }
    await handler('restorePlanConversionDraft', c)('draft-123')
    expect(c.convertRows.value).toEqual(rows)
    expect(c.convertPlan.value.remainingQuantity).toBe(350)
    expect(c.loadConvertPrecheck).toHaveBeenCalledWith(7)
    expect(c.convertDialogVisible.value).toBe(true)
    expect(c.discardPlanConversionDraft).toHaveBeenCalledWith('draft-123')
  })

  it('工单更多菜单的油墨需求入口带当前工单，不带计划语义', async () => {
    const c: any = { hasPermi: () => true, ElMessage: { warning: vi.fn() }, router: { push: vi.fn() } }
    handler('handleMoreAction', c)({ orderId: 11, orderNo: 'WO11' }, 'ink-demand')
    expect(c.router.push).toHaveBeenCalledWith({
      path: '/ink/demand',
      query: { create: '1', orderId: '11' },
    })
  })

  it('没有 ink:edit 权限时不从工单入口打开油墨需求', async () => {
    const c: any = { hasPermi: () => false, ElMessage: { warning: vi.fn() }, router: { push: vi.fn() } }
    handler('handleMoreAction', c)({ orderId: 11 }, 'ink-demand')
    expect(c.router.push).not.toHaveBeenCalled()
    expect(c.ElMessage.warning).toHaveBeenCalledWith('没有创建油墨需求权限')
  })
})
