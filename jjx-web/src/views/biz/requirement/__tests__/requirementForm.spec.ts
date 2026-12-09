import { beforeAll, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { computed, nextTick } from 'vue'
import RequirementForm from '../components/RequirementForm.vue'

const createMock = vi.hoisted(() => vi.fn())
const updateMock = vi.hoisted(() => vi.fn())
const submitMock = vi.hoisted(() => vi.fn())
const itemsMock = vi.hoisted(() => vi.fn())
const saveItemsMock = vi.hoisted(() => vi.fn())
const typesMock = vi.hoisted(() => vi.fn())
const usersMock = vi.hoisted(() => vi.fn())
const productInfoMock = vi.hoisted(() => vi.fn())

vi.mock('@/api/biz/requirement', () => ({
  createRequirement: createMock,
  updateRequirement: updateMock,
  submitRequirement: submitMock,
  listRequirementItems: itemsMock,
  saveRequirementItems: saveItemsMock,
  listRequirementTypes: typesMock,
  searchRequirementSource: vi.fn().mockResolvedValue({ data: [] }),
}))

vi.mock('@/api/system/user', () => ({ userApi: { list: usersMock } }))

vi.mock('@/api/product', () => ({ productApi: { info: productInfoMock, search: vi.fn() } }))

vi.mock('@/composables/useDict', () => ({
  useDict: () => ({
    options: computed(() => [
      { itemKey: 'product', itemValue: 'product', label: '产品' },
      { itemKey: 'sales_order', itemValue: 'sales_order', label: '销售订单' },
    ]),
    loading: false,
  }),
}))

beforeAll(() => {
  if (!('ResizeObserver' in globalThis)) {
    class ResizeObserverStub {
      observe() {}
      unobserve() {}
      disconnect() {}
    }
    Object.defineProperty(globalThis, 'ResizeObserver', { value: ResizeObserverStub, configurable: true })
  }
  typesMock.mockResolvedValue({
    data: [
      { value: 'CHANGE', label: '变更' },
      { value: 'ADD', label: '新增' },
    ],
  })
  usersMock.mockResolvedValue({ data: { records: [{ userId: 3, realName: '王工', username: 'wang' }] } })
  itemsMock.mockResolvedValue({ data: [] })
})

function mountForm(scene: 'biz' | 'engineering' = 'biz', initial: Record<string, any> | null = null) {
  return mount(RequirementForm as never, { props: { scene, initial } })
}

describe('需求单表单（业务/工程两态）', () => {
  it('业务态只显示需求字段，不出现工程处理区', async () => {
    const wrapper = mountForm('biz')
    await flushPromises()
    expect(wrapper.text()).toContain('需求信息')
    expect(wrapper.text()).not.toContain('工程处理')
  })

  it('工程态显示工程处理区与五个模块', async () => {
    const wrapper = mountForm('engineering')
    await flushPromises()
    expect(wrapper.text()).toContain('工程处理')
    for (const label of ['BOM', '工艺路线', '菲林', '图纸', '作业规范']) {
      expect(wrapper.text()).toContain(label)
    }
  })

  it('没有来源和指派时提交不落库', async () => {
    const wrapper = mountForm('biz')
    await flushPromises()
    await (wrapper.vm as unknown as { save: (m: string) => Promise<void> }).save('submit')
    await flushPromises()
    expect(createMock).not.toHaveBeenCalled()
  })

  it('产品随保存落到 productId', async () => {
    productInfoMock.mockResolvedValue({
      code: 200,
      data: { productId: 55, productCode: 'P-55', productName: '测试产品' },
    })
    createMock.mockResolvedValue({ data: 99 })
    const wrapper = mountForm('biz')
    await flushPromises()
    const state = wrapper.vm as unknown as {
      form: Record<string, any>
      save: (m: string) => Promise<void>
    }
    state.form.requirementType = 'CHANGE'
    state.form.sourceType = 'product'
    await nextTick()
    Object.assign(state.form, {
      bizId: 7,
      bizNo: 'PCB-1234',
      bizCategory: 'SPEC',
      assigneeId: 3,
      description: '色号从 SILVER-1 改成 SILVER-2',
      productId: 55,
    })
    await state.save('draft')
    await flushPromises()

    expect(createMock).toHaveBeenCalledTimes(1)
    expect(createMock.mock.calls[0][0].productId).toBe(55)
  })

  it('处理页回显产品编码与名称', async () => {
    productInfoMock.mockResolvedValue({
      code: 200,
      data: { productId: 55, productCode: 'P-2612-001', productName: '覆膜盒' },
    })
    const wrapper = mountForm('engineering', { productId: 55 })
    await flushPromises()
    await nextTick()

    expect(wrapper.text()).toContain('P-2612-001')
    expect(wrapper.text()).toContain('覆膜盒')
  })

  it('填好来源与指派后保存草稿，按来源单据落库', async () => {
    createMock.mockResolvedValue({ data: 88 })
    const wrapper = mountForm('biz')
    await flushPromises()
    const state = wrapper.vm as unknown as {
      form: Record<string, any>
      save: (m: string) => Promise<void>
    }
    state.form.requirementType = 'CHANGE'
    state.form.sourceType = 'product'
    await nextTick()
    Object.assign(state.form, {
      bizId: 7,
      bizNo: 'PCB-1234',
      bizCategory: 'SPEC',
      assigneeId: 3,
      description: '色号从 SILVER-1 改成 SILVER-2',
    })
    expect(state.form.bizId).toBe(7)
    await nextTick()
    await state.save('draft')
    await flushPromises()
    expect(createMock).toHaveBeenCalledTimes(1)
    const payload = createMock.mock.calls[0][0]
    expect(payload.bizType).toBe('product')
    expect(payload.bizId).toBe(7)
    expect(payload.assigneeId).toBe(3)
    expect(payload.bizCategory).toBe('SPEC')
    expect(payload.title).toContain('PCB-1234')
  })
})
