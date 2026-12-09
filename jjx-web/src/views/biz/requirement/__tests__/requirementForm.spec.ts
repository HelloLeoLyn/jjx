import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { computed, nextTick } from 'vue'
import RequirementForm from '../components/RequirementForm.vue'
import { RequirementStatusEnum } from '@/enums/biz/RequirementEnum'

const userMock = vi.hoisted(() => ({ userId: 3 as number | undefined }))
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

vi.mock('@/store/modules/user', () => ({ useUserStore: () => userMock }))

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

const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.clearAllMocks()
  userMock.userId = 3
  itemsMock.mockResolvedValue({ data: [] })
  saveItemsMock.mockResolvedValue({ code: 200 })
})
afterEach(() => wrappers.splice(0).forEach((wrapper) => wrapper.unmount()))

function mountForm(scene: 'biz' | 'engineering' = 'biz', initial: Record<string, any> | null = null) {
  const wrapper = mount(RequirementForm as never, { props: { scene, initial, requirementId: initial?.requirementId } })
  wrappers.push(wrapper)
  return wrapper
}

describe('需求单表单（业务/工程两态）', () => {
  it('业务态只显示需求字段，不出现工程处理区', async () => {
    const wrapper = mountForm('biz')
    await flushPromises()
    expect(wrapper.text()).toContain('需求信息')
    expect(wrapper.findAll('.req-title').map((title) => title.text())).not.toContain('工程处理')
  })

  it('工程自提新建时不显示工程处理区，提交按钮不出现', async () => {
    const wrapper = mountForm('engineering')
    await flushPromises()
    expect(wrapper.text()).not.toContain('工程处理')
    expect(wrapper.findAll('button').some((button) => button.text() === '提交')).toBe(false)
    expect(wrapper.text()).toContain('先保存草稿，再到「待我处理」录入工程明细后提交')
  })

  it('工程态显示工程处理区与五个模块', async () => {
    const wrapper = mountForm('engineering', existingRequirement())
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


function existingRequirement(status = RequirementStatusEnum.DRAFT.value) {
  return {
    requirementId: 7,
    requirementType: 'CHANGE',
    requirementStatus: status,
    bizType: 'product',
    bizId: 100,
    bizNo: 'P-100',
    bizCategory: 'SPEC',
    assigneeId: 3,
    description: '整单要求不能代替明细',
  }
}
const existingItem = { itemId: 11, module: 'BOM', action: 'ADD', newValue: '原有材料', createBy: '原创建人' }

function formState(wrapper: VueWrapper) {
  return wrapper.vm as unknown as {
    rows: { persisted: boolean; newValue: string }[]
    save: (mode: 'draft' | 'submit') => Promise<void>
  }
}

describe('变更单先录明细和评审补录', () => {
  it.each(['biz', 'engineering'] as const)('%s 场景只有要求没有明细时禁用提交，直接调用也不落库', async (scene) => {
    const wrapper = mountForm(scene, existingRequirement())
    await flushPromises()
    expect(wrapper.text()).toContain('请先录明细再提交')
    expect(wrapper.text()).toContain('“要求”不算变更明细')
    const button = wrapper.findAll('button').find((item) => item.text() === '提交')!
    expect(button.attributes('disabled')).toBeDefined()
    await formState(wrapper).save('submit')
    expect(updateMock).not.toHaveBeenCalled()
    expect(saveItemsMock).not.toHaveBeenCalled()
    expect(submitMock).not.toHaveBeenCalled()
  })

  it('已驳回的空明细需求同样禁用提交', async () => {
    const wrapper = mountForm('engineering', existingRequirement(RequirementStatusEnum.REJECTED.value))
    await flushPromises()
    await formState(wrapper).save('submit')
    expect(wrapper.text()).toContain('请先录明细再提交')
    expect(updateMock).not.toHaveBeenCalled()
    expect(submitMock).not.toHaveBeenCalled()
  })

  it('无明细仍可保存业务草稿', async () => {
    const wrapper = mountForm('biz', existingRequirement())
    await flushPromises()
    await formState(wrapper).save('draft')
    expect(updateMock).toHaveBeenCalledOnce()
    expect(submitMock).not.toHaveBeenCalled()
  })

  it('工程录入明细后先保存明细再提交', async () => {
    const wrapper = mountForm('engineering', existingRequirement())
    await flushPromises()
    await wrapper.findAll('button').find((button) => button.text().includes('添加一行'))!.trigger('click')
    formState(wrapper).rows[0].newValue = '新增材料'
    await nextTick()
    expect(wrapper.findAll('button').find((button) => button.text() === '提交')!.attributes('disabled')).toBeUndefined()
    await formState(wrapper).save('submit')
    expect(saveItemsMock).toHaveBeenCalledWith(7, [expect.objectContaining({ module: 'BOM', newValue: '新增材料' })])
    expect(submitMock).toHaveBeenCalledWith(7)
    expect(saveItemsMock.mock.invocationCallOrder[0]).toBeLessThan(submitMock.mock.invocationCallOrder[0])
  })

  it('业务端已有明细时可以提交，不覆盖工程明细', async () => {
    itemsMock.mockResolvedValue({ data: [existingItem] })
    const wrapper = mountForm('biz', existingRequirement())
    await flushPromises()
    await formState(wrapper).save('submit')
    expect(submitMock).toHaveBeenCalledWith(7)
    expect(saveItemsMock).not.toHaveBeenCalled()
  })

  it('评审中的指派人只能追加新行，保存只调用明细接口', async () => {
    itemsMock.mockResolvedValue({ data: [existingItem] })
    const wrapper = mountForm('engineering', existingRequirement(RequirementStatusEnum.REVIEWING.value))
    await flushPromises()
    const saveButton = wrapper.findAll('button').find((button) => button.text() === '保存补录')!
    expect(saveButton.attributes('disabled')).toBeDefined()
    expect(wrapper.findAll('button').some((button) => button.text() === '提交')).toBe(false)
    expect(wrapper.findAll('button').some((button) => button.text() === '保存草稿')).toBe(false)
    expect(wrapper.findAll('button').some((button) => button.text() === '删除')).toBe(false)
    expect(wrapper.find('input[placeholder="写清楚改成什么"]').attributes('disabled')).toBeDefined()

    await wrapper.findAll('button').find((button) => button.text().includes('添加一行'))!.trigger('click')
    formState(wrapper).rows[1].newValue = '补录材料'
    await nextTick()
    expect(wrapper.findAll('button').filter((button) => button.text() === '删除')).toHaveLength(1)
    await saveButton.trigger('click')
    await flushPromises()

    expect(saveItemsMock).toHaveBeenCalledExactlyOnceWith(7, [expect.objectContaining({ newValue: '补录材料' })])
    expect(saveItemsMock.mock.calls[0][1]).toHaveLength(1)
    expect(updateMock).not.toHaveBeenCalled()
    expect(submitMock).not.toHaveBeenCalled()
    expect(wrapper.emitted('saved')).toEqual([[{ requirementId: 7, mode: 'draft' }]])
    expect(formState(wrapper).rows.every((item) => item.persisted)).toBe(true)
  })

  it('补录保存等待期间新加的行仍保留未保存状态', async () => {
    let finish!: (value: unknown) => void
    saveItemsMock.mockImplementationOnce(() => new Promise((resolve) => { finish = resolve }))
    const wrapper = mountForm('engineering', existingRequirement(RequirementStatusEnum.REVIEWING.value))
    await flushPromises()
    const add = () => wrapper.findAll('button').find((button) => button.text().includes('添加一行'))!.trigger('click')
    await add()
    const saving = formState(wrapper).save('draft')
    await add()
    finish({ code: 200 })
    await saving
    expect(saveItemsMock.mock.calls[0][1]).toHaveLength(1)
    expect(formState(wrapper).rows.map((item) => item.persisted)).toEqual([true, false])
  })

  it('审批人不是指派人时看不到补录按钮，直接保存也不请求接口', async () => {
    userMock.userId = 8
    itemsMock.mockResolvedValue({ data: [existingItem] })
    const wrapper = mountForm('engineering', existingRequirement(RequirementStatusEnum.REVIEWING.value))
    await flushPromises()
    expect(wrapper.findAll('button').some((button) => button.text().includes('补录'))).toBe(false)
    expect(wrapper.findAll('button').some((button) => button.text().includes('添加一行'))).toBe(false)
    await formState(wrapper).save('draft')
    expect(saveItemsMock).not.toHaveBeenCalled()
    expect(updateMock).not.toHaveBeenCalled()
  })

  it.each([RequirementStatusEnum.APPROVED.value, RequirementStatusEnum.EXECUTING.value])(
    '状态 %s 不显示编辑操作，也不能直接保存明细',
    async (status) => {
      const wrapper = mountForm('engineering', existingRequirement(status))
      await flushPromises()
      expect(wrapper.findAll('button').some((button) => ['保存草稿', '提交', '保存补录'].includes(button.text()))).toBe(false)
      await formState(wrapper).save('draft')
      expect(saveItemsMock).not.toHaveBeenCalled()
      expect(updateMock).not.toHaveBeenCalled()
    },
  )

  it('评审中不能从补录入口重新提交', async () => {
    const wrapper = mountForm('engineering', existingRequirement(RequirementStatusEnum.REVIEWING.value))
    await flushPromises()
    await wrapper.findAll('button').find((button) => button.text().includes('添加一行'))!.trigger('click')
    await formState(wrapper).save('submit')
    expect(saveItemsMock).not.toHaveBeenCalled()
    expect(submitMock).not.toHaveBeenCalled()
  })

  it('明细加载期间提交禁用', async () => {
    let finish!: (value: unknown) => void
    itemsMock.mockImplementationOnce(() => new Promise((resolve) => { finish = resolve }))
    const wrapper = mountForm('engineering', existingRequirement())
    await flushPromises()
    expect(wrapper.text()).toContain('正在加载变更明细')
    await formState(wrapper).save('submit')
    expect(submitMock).not.toHaveBeenCalled()
    finish({ data: [existingItem] })
    await flushPromises()
    expect(wrapper.findAll('button').find((button) => button.text() === '提交')!.attributes('disabled')).toBeUndefined()
  })
})

describe('产品按来源带出', () => {
  it('来源返回唯一产品时自动填入并提示，多产品时提示手选', async () => {
    const wrapper = mountForm('biz')
    await flushPromises()
    const state = wrapper.vm as unknown as { form: Record<string, any> }
    const picker = wrapper.findComponent({ name: 'RequirementSourcePicker' })
    state.form.sourceType = 'quotation'
    await nextTick()
    picker.vm.$emit('update:modelValue', 7)
    picker.vm.$emit('selected', { id: 7, no: 'QT1', label: '友隆', product_id: 88 })
    await nextTick()
    expect(state.form.productId).toBe(88)
    expect(wrapper.text()).toContain('已按来源单带出产品')

    picker.vm.$emit('update:modelValue', 8)
    picker.vm.$emit('selected', { id: 8, no: 'QT2', label: '友隆', product_id: null })
    await nextTick()
    expect(state.form.productId).toBeNull()
    expect(wrapper.text()).toContain('来源单含多个产品')
  })
})
