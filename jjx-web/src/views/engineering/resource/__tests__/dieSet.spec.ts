import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, ref } from 'vue'
import { shallowMount, flushPromises } from '@vue/test-utils'
import { ElInputNumber, ElSelect } from 'element-plus'
import ResourcePage from '../index.vue'
import DieSetEditor from '../components/DieSetEditor.vue'
import { dieSetText, memberCounts, projectMemberSummary } from '../dieSet'
import {
  DieManagementModeEnum,
  DieMemberStatusEnum,
  DieStatusEnum,
} from '@/enums/engineering/resource'
const mocks = vi.hoisted(() => ({
  api: {
    dies: vi.fn(),
    products: vi.fn(),
    saveDie: vi.fn(),
    dieUsages: vi.fn(),
    returnDie: vi.fn(),
    borrowDie: vi.fn(),
  },
  warning: vi.fn(),
  error: vi.fn(),
  success: vi.fn(),
  list: vi.fn(),
}))
vi.mock('vue-router', () => ({ useRoute: () => ({ name: 'EngineeringDieResource' }) }))
vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: mocks.api }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: { list: mocks.list } }))
vi.mock('@/api/product', () => ({ searchProduct: vi.fn() }))
vi.mock('@/composables/useEnabledProcesses', () => ({
  useEnabledProcesses: () => ({ processes: ref([{ processId: 7, processName: '外形' }]) }),
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: { warning: mocks.warning, error: mocks.error, success: mocks.success },
}))
const mounted: ReturnType<typeof shallowMount>[] = []
const die = {
  die_id: 1,
  die_no: 'DM1',
  die_name: 'A套',
  quantity: 5,
  management_mode: DieManagementModeEnum.SET.value,
  set_label: 'A套',
  status: DieStatusEnum.AVAILABLE.value,
  location_id: 2,
  members: [],
}
function page(withEditor = false) {
  const wrapper = shallowMount(ResourcePage, {
    global: {
      renderStubDefaultSlot: true,
      directives: { hasPermi: () => {}, loading: () => {} },
      stubs: {
        ElDialog: {
          props: ['modelValue'],
          template: '<div v-if="modelValue"><slot/><slot name="footer"/></div>',
        },
        ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot/></div>' },
        ElTableColumn: { template: '<span />' },
        TableActionColumn: true,
        ...(withEditor
          ? {
              DieSetEditor: false,
              ElInputNumber: false,
              ElInput: false,
              ElSelect: defineComponent({
                name: 'ElSelect',
                props: ['modelValue'],
                emits: ['update:modelValue', 'change'],
                template: `<select :value="modelValue" @change="$emit('update:modelValue', $event.target.value); $emit('change', $event.target.value)"><slot/></select>`,
              }),
              ElOption: {
                props: ['value', 'label'],
                template: '<option :value="value">{{ label }}</option>',
              },
            }
          : {}),
      },
    },
  })
  mounted.push(wrapper)
  return (wrapper.vm as any).$.setupState
}
beforeEach(() => {
  vi.clearAllMocks()
  mocks.api.dies.mockResolvedValue({ data: { records: [die], total: 1 } })
  mocks.api.products.mockResolvedValue({ data: [{ machine_model: 'P1' }] })
  mocks.list.mockResolvedValue({ data: [] })
  mocks.api.saveDie.mockResolvedValue({ data: 1 })
  mocks.api.returnDie.mockResolvedValue({})
  mocks.api.dieUsages.mockResolvedValue({ data: [] })
  mocks.api.borrowDie.mockResolvedValue({ data: 1 })
})
afterEach(() => mounted.splice(0).forEach((w) => w.unmount()))
describe('实体套装档案与数量语义', () => {
  it('整套、单把和历史未确认分开显示，不把5把显示成5套', () => {
    expect(dieSetText(die)).toBe('1套 · 共5把')
    expect(dieSetText({ quantity: 5 })).toBe('5把 · 方式待确认')
    expect(dieSetText({ management_mode: DieManagementModeEnum.SINGLE.value, quantity: 1 })).toBe(
      '1把'
    )
  })
  it('新建默认整套且必须填总把数；编辑回显原模式/数量/清单，空值不会沿用上次档案', async () => {
    const s = page()
    await flushPromises()
    await s.openDie()
    expect(s.dieForm.managementMode).toBe(DieManagementModeEnum.SET.value)
    expect(s.dieForm.quantity).toBeUndefined()
    Object.assign(s.dieForm, { machineModels: ['P1'], locationId: 2 })
    await s.saveDie()
    expect(mocks.api.saveDie).not.toHaveBeenCalled()
    expect(mocks.warning).toHaveBeenCalledWith(expect.stringContaining('总把数'))
    await s.openDie(die)
    expect(s.dieForm.quantity).toBe(5)
    expect(s.dieForm.setLabel).toBe('A套')
    await s.saveDie()
    expect(mocks.api.saveDie).toHaveBeenCalledWith(
      expect.objectContaining({
        managementMode: DieManagementModeEnum.SET.value,
        quantity: 5,
        setLabel: 'A套',
      })
    )
    await s.openDie({ ...die, management_mode: null, quantity: null })
    expect(s.dieForm.quantity).toBeUndefined()
    expect(s.dieForm.managementMode).toBeUndefined()
  })
  it('新增弹窗挂载整套编辑器，从数量控件填写后由弹窗保存提交', async () => {
    const s = page(true)
    const wrapper = mounted.at(-1)!
    await flushPromises()
    await s.openDie()
    Object.assign(s.dieForm, { machineModels: ['P1'], locationId: 2, dieName: '新套装' })
    await flushPromises()
    const editor = wrapper.findComponent(DieSetEditor)
    expect(editor.exists()).toBe(true)
    const quantity = editor.findComponent(ElInputNumber)
    expect(quantity.props('modelValue')).toBeUndefined()
    await wrapper
      .findAll('el-button-stub')
      .find((b) => b.text() === '保存')!
      .trigger('click')
    expect(mocks.api.saveDie).not.toHaveBeenCalled()
    await quantity.find('input').setValue('6')
    await quantity.find('input').trigger('change')
    await wrapper
      .findAll('el-button-stub')
      .find((b) => b.text() === '保存')!
      .trigger('click')
    await flushPromises()
    expect(mocks.api.saveDie).toHaveBeenCalledWith(
      expect.objectContaining({
        managementMode: DieManagementModeEnum.SET.value,
        quantity: 6,
        members: [],
      })
    )
  })
  it('编辑弹窗回显总数，控件修改后保存；切单把控件自动锁定1把', async () => {
    const s = page(true)
    const wrapper = mounted.at(-1)!
    await flushPromises()
    await s.openDie(die)
    await flushPromises()
    const editor = wrapper.findComponent(DieSetEditor)
    expect(editor.exists()).toBe(true)
    const quantity = editor.findComponent(ElInputNumber)
    expect(quantity.props('modelValue')).toBe(5)
    await quantity.find('input').setValue('8')
    await quantity.find('input').trigger('change')
    await wrapper
      .findAll('el-button-stub')
      .find((b) => b.text() === '保存')!
      .trigger('click')
    await flushPromises()
    expect(mocks.api.saveDie).toHaveBeenLastCalledWith(
      expect.objectContaining({ dieId: 1, quantity: 8 })
    )
    await s.openDie(die)
    await flushPromises()
    const reopened = wrapper.findComponent(DieSetEditor)
    const mode = reopened.findComponent(ElSelect)
    await mode.find('select').setValue(DieManagementModeEnum.SINGLE.value)
    await flushPromises()
    expect(reopened.findComponent(ElInputNumber).props()).toMatchObject({
      modelValue: 1,
      disabled: true,
    })
    await wrapper
      .findAll('el-button-stub')
      .find((b) => b.text() === '保存')!
      .trigger('click')
    await flushPromises()
    expect(mocks.api.saveDie).toHaveBeenLastCalledWith(
      expect.objectContaining({ managementMode: DieManagementModeEnum.SINGLE.value, quantity: 1 })
    )
    await s.openDie({ ...die, management_mode: null, quantity: null })
    await flushPromises()
    const legacy = wrapper.findComponent(DieSetEditor)
    expect(legacy.findComponent(ElSelect).props('modelValue')).toBeUndefined()
    expect(legacy.findComponent(ElInputNumber).props('modelValue')).toBeUndefined()
    expect(legacy.text()).toContain('待确认')
  })
  it('切单把自动变1，清单项目用公共选择器关联，清单可不填完整', async () => {
    const form = {
      managementMode: DieManagementModeEnum.SET.value as string,
      quantity: 5,
      members: [] as any[],
    }
    const wrapper = shallowMount(DieSetEditor, {
      props: { form },
      global: { renderStubDefaultSlot: true, stubs: { ElTableColumn: { template: '<span />' } } },
    })
    mounted.push(wrapper)
    const state = (wrapper.vm as any).$.setupState
    form.managementMode = DieManagementModeEnum.SINGLE.value
    state.changeMode(form.managementMode)
    expect(form.quantity).toBe(1)
    const row: any = { name: '外形刀', quantity: 1, status: DieMemberStatusEnum.AVAILABLE.value }
    state.selectProject(row, 7)
    expect(row).toMatchObject({ processId: 7, processName: '外形' })
  })
  it('未录清单不当缺件；分项目清单里维修不扩大到另一项目', () => {
    expect(memberCounts([])).toEqual({ recorded: 0, missing: 0, maintenance: 0 })
    const members: any[] = [
      {
        name: '外形刀',
        processId: 7,
        processName: '外形',
        quantity: 1,
        status: DieMemberStatusEnum.AVAILABLE.value,
      },
      {
        name: '背胶刀',
        processId: 8,
        processName: '背胶',
        quantity: 1,
        status: DieMemberStatusEnum.MAINTENANCE.value,
      },
    ]
    expect(projectMemberSummary(members)).toEqual([
      { name: '外形', available: 1, total: 1 },
      { name: '背胶', available: 0, total: 1 },
    ])
    expect(memberCounts(members)).toEqual({ recorded: 2, missing: 0, maintenance: 1 })
  })
})
describe('整套领用与分次归还', () => {
  it('整套默认按5把领用，单把默认1，旧档案保留原领用输入规则', async () => {
    const s = page()
    await flushPromises()
    s.openBorrow(die)
    expect(s.borrowForm.quantity).toBe(5)
    s.borrowForm.borrower = '张三'
    await s.saveBorrow()
    expect(mocks.api.borrowDie).toHaveBeenCalledWith(1, expect.objectContaining({ quantity: 5 }))
    s.openBorrow({ ...die, management_mode: null })
    expect(s.borrowForm.quantity).toBe(1)
  })
  it('归还先核数，5借出/已还4只允许补还1，重复点击复用请求号', async () => {
    const s = page()
    await flushPromises()
    s.usageDie = die
    s.doReturn({ usage_id: 3, quantity: 5, returned_quantity: 4, outstanding_quantity: 1 })
    expect(mocks.api.returnDie).not.toHaveBeenCalled()
    expect(s.returnVisible).toBe(true)
    expect(s.returnMaximum).toBe(1)
    s.returnForm.quantity = 2
    await s.saveReturn()
    expect(mocks.api.returnDie).not.toHaveBeenCalled()
    s.returnForm.quantity = 1
    const key = s.returnForm.requestId
    mocks.api.returnDie.mockRejectedValueOnce(new Error('网络中断'))
    await s.saveReturn()
    expect(s.returnVisible).toBe(true)
    await s.saveReturn()
    expect(mocks.api.returnDie.mock.calls[0][1].requestId).toBe(key)
    expect(mocks.api.returnDie.mock.calls[1][1].requestId).toBe(key)
    expect(s.returnVisible).toBe(false)
  })
})
