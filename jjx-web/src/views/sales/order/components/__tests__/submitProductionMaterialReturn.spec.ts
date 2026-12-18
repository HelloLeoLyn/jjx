import { describe, expect, it, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import ts from 'typescript'
import { ref } from 'vue'

// Exercise the actual sales-page return handler with route and dialog boundaries.
const source = readFileSync(resolve(process.cwd(), 'src/views/sales/order/index.vue'), 'utf8')
  .split('<script setup lang="ts">')[1].split('</script>')[0]
const tree = ts.createSourceFile('page.ts', source, ts.ScriptTarget.Latest, true, ts.ScriptKind.TS)
const node = tree.statements.find(statement => ts.isFunctionDeclaration(statement) && statement.name?.text === 'restoreProductionSubmit')!
function fixture() {
  const context = { route: { path: '/sales/order', query: { resumeSubmitProduction: '9', keep: 'yes' } as Record<string, string> },
    submitProductionVisible: ref(false), submitProductionOrderId: ref<number | null>(null), router: { replace: vi.fn() } }
  const output = ts.transpile(`${node.getText(tree)};return restoreProductionSubmit`, { target: ts.ScriptTarget.ES2022 })
  const restore = new Function(...Object.keys(context), output)(...Object.values(context))
  return { context, restore }
}
describe('提交生产计算返回入口', () => {
  it('返回正确销售订单并重开弹窗，消费返回标记且保留其它参数', () => {
    const { context: c, restore } = fixture()
    restore()
    expect(c.submitProductionOrderId.value).toBe(9)
    expect(c.submitProductionVisible.value).toBe(true)
    expect(c.router.replace).toHaveBeenCalledWith({ path: '/sales/order', query: { keep: 'yes' } })
  })
  it('离开前不消费来源标记；计算页和非法ID不会重开', () => {
    const { context: c, restore } = fixture()
    c.submitProductionVisible.value = true
    restore()
    expect(c.router.replace).not.toHaveBeenCalled()
    c.submitProductionVisible.value = false
    c.route.path = '/production-material/calculation'
    restore()
    expect(c.submitProductionVisible.value).toBe(false)
    c.route.path = '/sales/order'
    c.route.query.resumeSubmitProduction = '-1'
    restore()
    expect(c.submitProductionVisible.value).toBe(false)
  })
})
