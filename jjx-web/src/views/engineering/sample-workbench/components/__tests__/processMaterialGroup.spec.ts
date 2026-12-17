import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { reactive } from 'vue'
import DiePickerDialog from '@/components/engineering/DiePickerDialog.vue'
vi.mock('@/components/engineering/DiePickerDialog.vue', () => ({ default: { name: 'DiePickerDialog', template: '<div />' } }))
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/empty/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/popover/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/dropdown/style/css', () => ({}))
vi.mock('element-plus/es/components/dropdown-menu/style/css', () => ({}))
vi.mock('element-plus/es/components/dropdown-item/style/css', () => ({}))
import ProcessMaterialGroupEditor from '../ProcessMaterialGroupEditor.vue'
import ProcessMaterialEditor from '../ProcessMaterialEditor.vue'
import { assignMaterial, hydrateProcessItems } from '../../composables/sampleProcessGroups'
function fixture(readonly = false) {
  const items = hydrateProcessItems([
    { stdProcessId: 1, processName: '面板' },
    { stdProcessId: 2, processName: '下线' },
  ])
  const pc = reactive<any>({
    uid: 'card',
    editing: true,
    items,
    operationRemark: '',
    materialRows: items.map((item, index) =>
      assignMaterial({ name: '材料' + index, uid: String(index) }, item)
    ),
  })
  const wrapper = mount(ProcessMaterialGroupEditor, {
    props: { pc, readonly, parseMaterials: () => [] },
    global: { stubs: { IconStepBadge: true, ProcessMaterialEditor: true } },
  })
  return { pc, wrapper }
}
describe('独立工序材料组件', () => {
  it('每子工序独立引用材料行，新增带归属，删除过滤表首行不误删原数组首行', () => {
    const { pc, wrapper } = fixture(),
      editors = wrapper.findAllComponents(ProcessMaterialEditor)
    expect(editors).toHaveLength(2)
    expect(editors[0].props('rows')[0]).toBe(pc.materialRows[0])
    expect(editors[1].props('rows')[0]).toBe(pc.materialRows[1])
    editors[1].vm.$emit('add-material-row')
    expect(wrapper.emitted('add-material-row')?.[0]).toEqual([pc.items[1].itemKey])
    editors[1].vm.$emit('remove-material', 0)
    expect(pc.materialRows.map((row) => row.name)).toEqual(['材料0'])
    wrapper.unmount()
  })
  it('图标工序不再重复显示工序名称（图标已表达），无图标工序仍显示名称（dev-20261102-007）', async () => {
    const { pc, wrapper } = fixture()
    pc.items[0].icon = '面板冲孔'
    await wrapper.vm.$nextTick()
    const names = wrapper.findAll('.child-name')
    // 图标工序：不渲染可见的 <b> 名称，但名称仍保留在 DOM 里（visually-hidden，供读屏与检索）
    expect(names[0].find('b').exists()).toBe(false)
    expect(names[0].text()).toContain('面板')
    // 无图标工序：照旧显示名称
    expect(names[1].find('b').text()).toBe('下线')
    wrapper.unmount()
  })
  it('空子表仍显示，历史模糊归属保留在待分配区', async () => {
    const { pc, wrapper } = fixture()
    pc.materialRows = [{ name: '历史材料', uid: 'legacy' }] as any
    await wrapper.vm.$nextTick()
    expect(wrapper.text()).toContain('待分配材料（1）')
    expect(wrapper.findAllComponents(ProcessMaterialEditor)).toHaveLength(2)
    expect(
      wrapper
        .findAllComponents(ProcessMaterialEditor)
        .every((editor) => editor.props('rows').length === 0)
    ).toBe(true)
    wrapper.unmount()
  })
  it('只读即使editing=true也无输入、分配和增删入口', () => {
    const { wrapper } = fixture(true)
    expect(wrapper.findAll('input')).toHaveLength(0)
    expect(wrapper.findAll('button')).toHaveLength(0)
    expect(
      wrapper.findAllComponents(ProcessMaterialEditor).every((editor) => editor.props('readonly'))
    ).toBe(true)
    wrapper.unmount()
  })
})


it.each([1, 2])('组合卡片任一成员状态%s时即使editing=true也无法编制', async (status) => {
  const { pc, wrapper } = fixture()
  Object.assign(pc.items[1], { status })
  await wrapper.vm.$nextTick()
  expect(wrapper.findAll('input')).toHaveLength(0)
  expect(wrapper.findAll('button')).toHaveLength(0)
  expect(wrapper.findAllComponents(ProcessMaterialEditor).every(editor => editor.props('readonly'))).toBe(true)
  const handlers = (wrapper.vm as any).$.setupState
  handlers.removeMaterial(pc.materialRows[0]); handlers.assignTo(pc.materialRows[0], pc.items[1].itemKey)
  expect(pc.materialRows).toHaveLength(2)
  expect(pc.materialRows[0].processItemKey).toBe(pc.items[0].itemKey)
  wrapper.unmount()
})

it('计划刀模只写所属子工序，执行后与只读打开的选择器回调不能写入', async () => {
  const { pc, wrapper } = fixture()
  const choose = wrapper.findAll('button').find(button => button.text() === '选择刀模')!
  await choose.trigger('click')
  wrapper.findComponent(DiePickerDialog).vm.$emit('pick', { dieId:8,dieNo:'DM-8' })
  expect(JSON.parse(pc.items[0].dieBindingJson)).toMatchObject({ mode:'DIE',dieId:8 })
  expect(pc.items[1].dieBindingJson).toBeUndefined()
  pc.status = 1
  await wrapper.vm.$nextTick()
  wrapper.findComponent(DiePickerDialog).vm.$emit('pick', { dieId:9,dieNo:'DM-9' })
  expect(JSON.parse(pc.items[0].dieBindingJson).dieId).toBe(8)
  wrapper.unmount()
})
