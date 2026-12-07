import { beforeAll, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Index from '../index.vue'
import ChangeRequestForm from '../components/ChangeRequestForm.vue'
import { ChangeModuleEnum } from '../enums'
import { demoChangeRows, demoEngineering, demoRequirement, impactHints, rqSamples } from '../mock'

function stateOf(wrapper: ReturnType<typeof mount>) {
  return (wrapper.vm as unknown as { $: { setupState: Record<string, any> } }).$.setupState
}

/** jsdom 没有 ResizeObserver，el-table 的布局监听会抛错并导致表体不渲染。 */
beforeAll(() => {
  if (!('ResizeObserver' in globalThis)) {
    class ResizeObserverStub {
      observe() {}
      unobserve() {}
      disconnect() {}
    }
    Object.defineProperty(globalThis, 'ResizeObserver', { value: ResizeObserverStub, configurable: true })
  }
})

function mountForm() {
  return mount(ChangeRequestForm as never, {
    props: { requirement: demoRequirement, engineering: demoEngineering },
  })
}

describe('变更需求原型', () => {
  it('列表展示变更需求单与来源样品需求单', async () => {
    const wrapper = mount(Index as never)
    await nextTick()
    await nextTick()
    const text = wrapper.text()
    expect(text).toContain('变更需求')
    expect(text).toContain('发起变更需求')
    for (const sample of rqSamples) {
      expect(text).toContain(sample.code)
      expect(text).toContain(sample.sourceOrder)
    }
    expect(text).toContain('原型 · 演示数据')
  })

  it('发起后进入录入页并带出需求单与技术要', async () => {
    const wrapper = mount(Index as never)
    stateOf(wrapper).startCreate()
    await nextTick()
    expect(stateOf(wrapper).view).toBe('create')
    const text = wrapper.text()
    expect(text).toContain(demoRequirement.orderNo)
    expect(text).toContain(demoRequirement.customer)
    expect(text).toContain('技术要求')
    expect(text).toContain(demoRequirement.techRequirement)
    expect(text).toContain(`BOM ${demoEngineering.bomVersion}`)
    expect(text).toContain(`菲林 ${demoEngineering.filmVersion}`)
  })

  it('按 owner 例子预填三行，分属 BOM / 工艺路线 / 菲林', () => {
    const wrapper = mountForm()
    const state = stateOf(wrapper)
    expect(state.activeModules).toEqual(['BOM', 'ROUTING', 'FILM'])
    expect(state.rows).toHaveLength(3)
    expect(state.rows.map((row: { module: string }) => row.module)).toEqual(['BOM', 'ROUTING', 'FILM'])
    expect(state.rows[0].target).toContain('铝箔')
    expect(state.rows[2].value).toContain('SILVER')
  })

  it('只展开已勾选模块，取消勾选即收起', async () => {
    const wrapper = mountForm()
    const state = stateOf(wrapper)
    state.picked = ['BOM']
    await nextTick()
    expect(state.activeModules).toEqual(['BOM'])
    state.picked = ['BOM', 'DRAWING', 'SPEC']
    await nextTick()
    expect(state.activeModules).toEqual(['BOM', 'DRAWING', 'SPEC'])
    expect(state.picked.map((module: string) => ChangeModuleEnum.getLabel(module))).toContain('图纸')
  })

  it('加行与删行只影响对应模块', async () => {
    const wrapper = mountForm()
    const state = stateOf(wrapper)
    state.addRow('BOM')
    await nextTick()
    expect(state.rows).toHaveLength(4)
    const added = state.rows[3]
    expect(added.module).toBe('BOM')
    expect(added.action).toBe('ADD')
    state.removeRow(added.key)
    await nextTick()
    expect(state.rows).toHaveLength(3)
  })

  it('提交把模块与变更行一并带出', () => {
    const wrapper = mountForm()
    const state = stateOf(wrapper)
    state.save('submit')
    const events = wrapper.emitted('saved')
    expect(events).toBeTruthy()
    const payload = events?.[0]?.[0] as { action: string; modules: string[]; rows: unknown[] }
    expect(payload.action).toBe('submit')
    expect(payload.modules).toEqual(['BOM', 'ROUTING', 'FILM'])
    expect(payload.rows).toHaveLength(3)
  })

  it('影响提示随勾选与录入变化，网版归菲林不单列', () => {
    const rows = demoChangeRows()
    const bomOnly = impactHints(['BOM'], rows)
    expect(bomOnly.some((hint) => hint.key === 'bom')).toBe(true)
    const routingFilm = impactHints(['ROUTING', 'FILM'], rows)
    expect(routingFilm.some((hint) => hint.key === 'routing-film')).toBe(true)
    expect(impactHints([], [])).toHaveLength(0)
    const filmHint = routingFilm.find((hint) => hint.key === 'film')
    expect(filmHint?.text).toContain('网版不单独录变更')
  })
})
