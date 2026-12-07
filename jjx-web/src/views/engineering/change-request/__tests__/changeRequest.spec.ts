import { beforeAll, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Index from '../index.vue'
import ChangeRequestForm from '../components/ChangeRequestForm.vue'
import { ChangeModuleEnum } from '../enums'
import { impactHints } from '../impact'
import { demoContext, demoRows } from './fixtures'

const pageMock = vi.hoisted(() => vi.fn())
const contextMock = vi.hoisted(() => vi.fn())

vi.mock('vue-router', () => ({ useRoute: () => ({ query: {} }) }))
vi.mock('@/api/engineering/changeRequest', () => ({
  changeRequestApi: {
    page: pageMock,
    context: contextMock,
    detail: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    submit: vi.fn(),
  },
}))

function stateOf(wrapper: ReturnType<typeof mount>) {
  return (wrapper.vm as unknown as { $: { setupState: Record<string, any> } }).$.setupState
}

function mountForm(initialRows = demoRows()) {
  return mount(ChangeRequestForm as never, {
    props: { context: demoContext, initialRows },
  })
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

describe('变更需求（接真接口）', () => {
  it('列表展示需求单号、来源样品单与状态', async () => {
    pageMock.mockResolvedValue({
      data: {
        records: [
          {
            requirementId: 1,
            requirementNo: 'RQ-261207-001',
            sourceOrderNo: 'SM-20261207-0001',
            status: 1,
            modules: ['BOM', 'ROUTING', 'FILM'],
            itemCount: 3,
            applicantName: '张工',
            createTime: '2026-12-07 21:10:00',
          },
        ],
        total: 1,
      },
    })
    const wrapper = mount(Index as never)
    await flushPromises()
    await nextTick()
    const text = wrapper.text()
    expect(text).toContain('RQ-261207-001')
    expect(text).toContain('SM-20261207-0001')
    expect(text).toContain('草稿')
    expect(text).toContain('3 行')
  })

  it('抬头带出需求单信息与现行工程资料版本', () => {
    const wrapper = mountForm([])
    const text = wrapper.text()
    expect(text).toContain('SM-20261207-0001')
    expect(text).toContain('宁波华翔电子')
    expect(text).toContain('按键区哑黑')
    expect(text).toContain('BOM V1.0')
    expect(text).toContain('菲林 V2')
    expect(text).toContain('作业规范 V1')
  })

  it('已录入的明细按模块分组展开，模块勾选来自明细', () => {
    const wrapper = mountForm()
    const state = stateOf(wrapper)
    expect(state.activeModules).toEqual(['BOM', 'ROUTING', 'FILM'])
    expect(state.rows).toHaveLength(3)
    expect(state.rows[0].targetLabel).toContain('铝箔')
  })

  it('行内不再要求填变更对象', async () => {
    const wrapper = mountForm([])
    const state = stateOf(wrapper)
    state.addRow('BOM')
    await nextTick()
    expect(wrapper.html()).not.toContain('变更对象')
    state.rows[state.rows.length - 1].newValue = '加 M1 屏蔽层'
    state.save('draft')
    const payload = wrapper.emitted('save')?.[0]?.[0] as { rows: Array<{ targetLabel: string }> }
    expect(payload.rows).toHaveLength(1)
    expect(payload.rows[0].targetLabel).toBe('')
  })

  it('加行、删行与模块收起', async () => {
    const wrapper = mountForm()
    const state = stateOf(wrapper)
    state.addRow('BOM')
    await nextTick()
    expect(state.rows).toHaveLength(4)
    state.removeRow(state.rows[3].key)
    await nextTick()
    expect(state.rows).toHaveLength(3)
    state.picked = ['BOM']
    await nextTick()
    expect(state.activeModules).toEqual(['BOM'])
    expect(state.picked.map((module: string) => ChangeModuleEnum.getLabel(module))).toEqual(['BOM'])
  })

  it('保存时只带出有内容的行，整单说明一并带出', () => {
    const wrapper = mountForm([])
    const state = stateOf(wrapper)
    state.remark = '按客户 V3 改色号，BOM 加 M1'
    state.save('draft')
    let events = wrapper.emitted('save')
    let payload = events?.[0]?.[0] as { mode: string; rows: unknown[]; remark: string }
    expect(payload.mode).toBe('draft')
    expect(payload.rows).toHaveLength(0)
    expect(payload.remark).toContain('M1')

    state.addRow('BOM')
    state.rows[state.rows.length - 1].newValue = '加 M1 屏蔽层，位置 P2'
    state.save('submit')
    events = wrapper.emitted('save')
    payload = events?.[1]?.[0] as { mode: string; rows: unknown[] }
    expect(payload.mode).toBe('submit')
    expect(payload.rows).toHaveLength(1)
  })

  it('影响提示随勾选变化，网版归菲林不单列', () => {
    const rows = demoRows()
    expect(impactHints(['BOM'], rows).some((hint) => hint.key === 'bom')).toBe(true)
    const routingFilm = impactHints(['ROUTING', 'FILM'], rows)
    expect(routingFilm.some((hint) => hint.key === 'routing-film')).toBe(true)
    expect(routingFilm.find((hint) => hint.key === 'film')?.text).toContain('网版不单独录变更')
    expect(impactHints([], [])).toHaveLength(0)
  })
})
