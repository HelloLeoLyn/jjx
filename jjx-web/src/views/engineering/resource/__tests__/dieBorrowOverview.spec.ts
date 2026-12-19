import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { computed, defineComponent, h, inject, provide } from 'vue'
import ResourcePage from '../index.vue'
vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))
import { DieStatusEnum } from '@/enums/engineering/resource'

const mocks = vi.hoisted(() => ({
  api: { dies: vi.fn(), frames: vi.fn(), exportDies: vi.fn(), borrowDie: vi.fn(), returnDie: vi.fn(), dieUsages: vi.fn() },
  download: vi.fn(), requestGet: vi.fn(),
}))
vi.mock('vue-router', async original => ({ ...(await original<typeof import('vue-router')>()), useRoute: () => ({ name: 'EngineeringDieResource' }) }))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: mocks.api }))
vi.mock('@/api/product', () => ({ searchProduct: vi.fn() }))
vi.mock('@/utils/request', () => ({ default: { get: mocks.requestGet } }))
vi.mock('@/utils/format', () => ({ download: mocks.download }))
const Table = defineComponent({ props: ['data'], setup(props, { slots }) {
  provide('die-test-rows', computed(() => props.data || []))
  return () => h('section', slots.default?.())
} })
const Column = defineComponent({ props: ['label', 'prop'], setup(props, { slots }) {
  const rows = inject<any>('die-test-rows')
  return () => h('div', { 'data-label': props.label }, rows.value.map((row: any) => h('span', { class: 'cell' }, slots.default ? slots.default({ row }) : String(row[props.prop] ?? ''))))
} })
const wrappers: ReturnType<typeof shallowMount>[] = []
const die = { die_id: 1, die_no: 'D01', status: DieStatusEnum.AVAILABLE.value, quantity: 3, is_borrowed: false, current_borrower: null, current_due_date: null }
function render() {
  const wrapper = shallowMount(ResourcePage, { global: {
    renderStubDefaultSlot: true, directives: { hasPermi: () => {}, loading: () => {} },
    stubs: {
      ElCard: { template: '<section><slot name="header"/><slot/></section>' },
      ElTable: Table, ElTableColumn: Column,
      ElButton: { emits: ['click'], template: '<button @click="$emit(\'click\')"><slot/></button>' },
      ElCheckbox: { props: ['modelValue'], emits: ['update:modelValue', 'change'], template: '<label><input type="checkbox" :checked="modelValue" @change="$emit(\'update:modelValue\', $event.target.checked); $emit(\'change\', $event.target.checked)"/><slot/></label>' },
      ElDialog: { template: '<aside/>' }, ElDrawer: { template: '<aside/>' }, Pagination: true, TableActionColumn: true,
    },
  } })
  wrappers.push(wrapper); return wrapper
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
beforeEach(() => {
  vi.clearAllMocks()
  mocks.api.dies.mockResolvedValue({ data: { records: [die], total: 1 } })
  mocks.api.dieUsages.mockResolvedValue({ data: [] })
  mocks.api.exportDies.mockResolvedValue({ data: new Uint8Array([1]) })
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))

describe('刀模列表在借总览', () => {
  it('在借显示借用人与日期，无记录/已归还行显示横线，刀模原状态仍可用', async () => {
    mocks.api.dies.mockResolvedValue({ data: { records: [
      { ...die, is_borrowed: true, current_borrower: '借用甲', current_due_date: '2026-12-08' },
      { ...die, die_id: 2, is_borrowed: false, current_borrower: '旧借用人', current_due_date: '2026-12-01' },
      { ...die, die_id: 3 },
    ], total: 3 } })
    const w = render(); await flushPromises()
    expect(w.find('[data-label="借用状态"]').text()).toBe('在借--')
    expect(w.find('[data-label="借用人"]').text()).toBe('借用甲--')
    expect(w.find('[data-label="预计归还"]').text()).toBe('2026-12-08--')
    expect(w.text()).not.toContain('旧借用人')
    expect(w.find('[data-label="状态"]').text()).toBe('可用可用可用')
  })
  it('勾选在借重置页码，查询和导出同条件，取消勾选恢复全部', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    s.diePage.pageNum = 4; s.keyword = 'D01'; s.dieStatus = DieStatusEnum.AVAILABLE.value
    await w.find('input[type="checkbox"]').setValue(true); await flushPromises()
    expect(mocks.api.dies).toHaveBeenLastCalledWith({ keyword: 'D01', status: DieStatusEnum.AVAILABLE.value, onlyBorrowed: true, pageNum: 1, pageSize: 20 })
    const button = w.findAll('button').find(b => b.text() === '导出台账')!
    await button.trigger('click'); await flushPromises()
    expect(mocks.api.exportDies).toHaveBeenLastCalledWith({ keyword: 'D01', status: DieStatusEnum.AVAILABLE.value, onlyBorrowed: true })
    expect(mocks.download).toHaveBeenCalled()
    await w.find('input[type="checkbox"]').setValue(false); await flushPromises()
    expect(mocks.api.dies).toHaveBeenLastCalledWith(expect.objectContaining({ onlyBorrowed: false, pageNum: 1 }))
  })
  it('领用和归还后沿用既有刷新列表行为更新派生列', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    s.borrowDieRow = die; s.borrowForm.borrower = '借用甲'; s.borrowForm.dueDate = '2026-12-08'
    mocks.api.dies.mockResolvedValueOnce({ data: { records: [{ ...die, is_borrowed: true, current_borrower: '借用甲', current_due_date: '2026-12-08' }], total: 1 } })
    await s.saveBorrow(); await flushPromises()
    expect(mocks.api.borrowDie).toHaveBeenCalledWith(1, expect.objectContaining({ borrower: '借用甲' }))
    expect(w.find('[data-label="借用状态"]').text()).toBe('在借')
    s.usageDie = die
    s.doReturn({ usage_id: 1, quantity: 1, outstanding_quantity: 1 }); await s.saveReturn(); await flushPromises()
    expect(mocks.api.returnDie).toHaveBeenCalledWith(1, expect.objectContaining({ quantity: 1, requestId: expect.any(String) }))
    expect(w.find('[data-label="借用状态"]').text()).toBe('-')
    expect(w.find('[data-label="借用人"]').text()).toBe('-')
  })
  it('位置列优先显示标准库位名+小格号，空序号显示到格，旧文本仅作历史兜底', async () => {
    mocks.api.dies.mockResolvedValue({ data: { records: [
      { ...die, die_id: 11, location_id: 121, location_name: 'A区-01架-01层-01格', slot_no: 2, location: 'A区-01架-01层-01格-2' },
      { ...die, die_id: 12, location_id: 121, location_name: 'A区-01架-01层-01格', slot_no: null, location: 'A区-01架-01层-01格' },
      { ...die, die_id: 13, location: 'DMTEST' },
    ], total: 3 } })
    const w = render(); await flushPromises()
    expect(w.find('[data-label="位置"]').text()).toBe('A区-01架-01层-01格-2A区-01架-01层-01格DMTEST')
  })
  it('实际API封装将onlyBorrowed同时传给列表与导出', async () => {
    const { engineeringResourceApi: api } = await vi.importActual<typeof import('@/api/engineering/resource')>('@/api/engineering/resource')
    const filter = { keyword: 'D', onlyBorrowed: true }
    api.dies({ ...filter, pageNum: 2 }); api.exportDies(filter)
    expect(mocks.requestGet).toHaveBeenCalledWith('/engineering/resources/dies', { params: { ...filter, pageNum: 2 } })
    expect(mocks.requestGet).toHaveBeenCalledWith('/engineering/resources/dies/export', { params: filter, responseType: 'blob' })
  })
})
