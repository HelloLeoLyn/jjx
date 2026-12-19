import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, shallowRef } from 'vue'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn() } }))
vi.mock('@/api/inventory/materialMaster', () => ({ materialMasterApi: { detail: vi.fn() } }))
vi.mock('@/components/inventory/MaterialFormDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/Selector/StandardProcessSelector.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/composables/useEnabledProcesses', () => ({ useEnabledProcesses: () => ({ processes: [] }) }))
vi.mock('sortablejs', () => ({ default: { create: vi.fn(() => ({ destroy: vi.fn(), option: vi.fn() })) } }))
vi.mock('@/directives', () => ({ hasPermi: vi.fn(() => true) }))
import Sortable from 'sortablejs'
import { hasPermi } from '@/directives'
import { ElMessage, ElMessageBox } from 'element-plus'
import { BomItemReviewStatusEnum } from '@/enums/product'
import { materialApi } from '@/api/inventory/material'
import { materialMasterApi } from '@/api/inventory/materialMaster'
import BomItemEditor from '../BomItemEditor.vue'
const original = { itemId: 1, materialId: 5, materialCode: 'RM000105', materialName: '材料', specification: '450*225mm', materialSpecification: '450*225mm', quantity: 1, unit: 'M', lossRate: 0, sortOrder: 1 }
const replacement = { materialId: 9, materialCode: 'NEW', materialName: '新材料', specification: '195mm*80mm', unit: 'PCS' }
const detail = (specification = original.specification) => ({ data: { material: { specification, categoryId: 7 }, attributes: { coating: '单面加硬' } } })
const wrappers: any[] = []
// Render the real specification slot with the reactive row, without mounting the full table.
function editor(row: any = original, props: Record<string, unknown> = {}, slotProp = 'specification', realMaterialSelector = false, realTable = false) {
  const renderedState = shallowRef<any>()
  const wrapper = (realTable ? mount : shallowMount)(BomItemEditor, {
    props: { modelValue: [{ ...row }], ...props },
    global: { stubs: {
      Check: true, InfoFilled: true,
      BomEntryTools: defineComponent({
        setup(_, { slots }) { return () => h('div', slots.default?.({
          resultFor: () => undefined, showConversions: false, showAdvanced: false,
          openPitch: () => {}, canPitch: () => false, loading: false,
        })) },
      }),
      ElTable: { template: '<div class="el-table__body-wrapper"><table><tbody /></table><slot /></div>' },
      ElTableColumn: defineComponent({
        props: ['prop'],
        setup(props, { slots }) {
          return () => props.prop === slotProp && renderedState.value?.items[0]
            ? h('div', { class: 'spec-cell' }, slots.default?.({ row: renderedState.value.items[0] })) : null
        },
      }),
      ElInput: defineComponent({
        props: ['modelValue'], emits: ['update:modelValue'],
        setup(props, { emit }) {
          return () => h('input', { value: props.modelValue, onInput: (event: Event) => emit('update:modelValue', (event.target as HTMLInputElement).value) })
        },
      }),
      ...(realMaterialSelector ? {
        MaterialSelector: false, EditableSearchSelect: false, ElInput: false, ElButton: false,
      } : {}),
      ...(realTable ? { ElTable: false, ElTableColumn: false } : {}),
    } },
  })
  wrappers.push(wrapper)
  const state = (wrapper.vm as any).$.setupState
  renderedState.value = state
  return { wrapper, state, row: renderedState.value.items[0], exposed: wrapper.vm as any }
}
beforeEach(() => {
  vi.mocked(materialMasterApi.detail).mockReset().mockImplementation(async (id: any) => detail(id === 9 ? replacement.specification : original.specification) as any)
  vi.mocked(materialApi.search).mockReset()
})
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.restoreAllMocks() })
describe('BOM规格只读，换料走物料名称列', () => {
  it('已选物料显示档案规格，无输入框、标记、候选弹窗或属性拼写', async () => {
    const { wrapper, state } = editor({ ...original, specification: '历史规格', materialSpecificationSource: { specification: original.specification, attributes: { coating: '单面加硬' } } })
    await flushPromises()
    const cell = wrapper.get('.spec-cell')
    expect(cell.text()).toBe('450*225mm')
    expect(cell.find('input').exists()).toBe(false)
    expect(cell.find('[tabindex], button, a').exists()).toBe(false)
    expect(wrapper.text()).not.toMatch(/已改写|恢复系统生成|单面加硬|按规格选择物料/)
    expect(wrapper.find('el-dialog-stub').exists()).toBe(false)
    expect(state.materialFormVisible).toBe(false)
    expect(materialApi.search).not.toHaveBeenCalled()
  })
  it('统一录入下已选物料仍只读', async () => {
    const { wrapper, state } = editor()
    await flushPromises()
    expect(wrapper.get('.spec-cell').text()).toBe(original.specification)
    expect(wrapper.get('.spec-cell').find('input').exists()).toBe(false)
  })
  it('物料名称列选择后立即带出规格、单位等，刷新后可提交', async () => {
    const { wrapper, state, row, exposed } = editor()
    state.handleMaterialSelect(replacement, row)
    expect(row).toMatchObject(replacement)
    await flushPromises()
    expect(wrapper.get('.spec-cell').text()).toBe(replacement.specification)
    expect(await exposed.prepareSpecifications()).toBe(true)
    Object.assign(row, { baseQty: 1, moduleQty: 1 })
    expect(exposed.validateItems()).toBe(true)
    expect(exposed.getItems()[0]).toMatchObject(replacement)
    expect(materialApi.search).not.toHaveBeenCalled()
  })
  it('未建档行可以手填规格并存草稿，不查询、不自动建料', async () => {
    const { wrapper, state, row, exposed } = editor({ ...original, materialId: 0, specification: '' })
    await flushPromises()
    await wrapper.get('.spec-cell input').setValue('手填规格')
    expect(row.specification).toBe('手填规格')
    expect(exposed.validateItems()).toBe(true)
    expect(exposed.getItems()[0].specification).toBe('手填规格')
    expect(materialApi.search).not.toHaveBeenCalled()
    expect(materialMasterApi.detail).not.toHaveBeenCalled()
    expect(state.materialFormVisible).toBe(false)
  })
  it('名称搜索的新建物料仍预填规格和单位，建成后回填', async () => {
    const { state, row } = editor({ ...original, materialId: 0, specification: '手填规格' })
    state.handleCreateMaterial(row, '新材料')
    expect(state.materialFormVisible).toBe(true)
    expect(state.materialPreset).toEqual({ materialName: '新材料', specification: '手填规格', unit: 'M' })
    state.handleMaterialCreated(replacement)
    expect(row).toMatchObject(replacement)
    await flushPromises()
  })
  it('程序改出不一致规格时仍阻断提交，提示名称列重新选料', () => {
    const notice = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { row, exposed } = editor()
    row.specification = '别的规格'
    expect(exposed.validateItems()).toBe(false)
    expect(notice).toHaveBeenCalledWith('规格与物料档案不一致，请在物料名称列重新选料')
  })
  it('名称列连续换料时，旧详情响应不覆盖新物料的档案规格', async () => {
    let resolve!: (value: any) => void
    vi.mocked(materialMasterApi.detail).mockReturnValueOnce(new Promise(done => { resolve = done }))
    const { state, row } = editor()
    state.handleMaterialSelect({ ...replacement, materialId: 8, specification: '旧选择' }, row)
    state.handleMaterialSelect(replacement, row)
    await flushPromises()
    resolve(detail('迟到规格'))
    await flushPromises()
    expect(row).toMatchObject(replacement)
    expect(row.materialSpecification).toBe(replacement.specification)
  })
})

describe('制造BOM入口（dev-20261111-005）：只对已建档行开放，不改分组/物料', () => {
  it('已建档、未待移除的行可以打开制造BOM，只发出该行', () => {
    const { wrapper, state, row } = editor()
    expect(state.showManufacturing(row)).toBe(true)
    state.handleManufacturing(row)
    const payload = wrapper.emitted('manufacturing')?.[0]?.[0] as any
    expect(payload).toBe(row)
    expect(payload.materialId).toBe(original.materialId)
    expect(payload.parentMaterialId).toBeUndefined()
  })
  it('未建档行、待移除行、无权限或只读场景不显示入口、不发事件', () => {
    const unbuilt = editor({ ...original, materialId: 0 })
    expect(unbuilt.state.showManufacturing(unbuilt.row)).toBe(false)
    unbuilt.state.handleManufacturing(unbuilt.row)
    expect(unbuilt.wrapper.emitted('manufacturing')).toBeUndefined()

    const pendingRemove = editor({ ...original, reviewStatus: 5 })
    expect(pendingRemove.state.showManufacturing(pendingRemove.row)).toBe(false)

    const denied = editor(original, { canManufacturing: false })
    expect(denied.state.showManufacturing(denied.row)).toBe(false)
    denied.state.handleManufacturing(denied.row)
    expect(denied.wrapper.emitted('manufacturing')).toBeUndefined()

    // 只读用户可查看但不能新建下层：入口整体不显示
    const readonly = editor(original, { readonly: true })
    expect(readonly.state.showManufacturing(readonly.row)).toBe(false)
    readonly.state.handleManufacturing(readonly.row)
    expect(readonly.wrapper.emitted('manufacturing')).toBeUndefined()
  })
  it('采用制造方案后按 itemId 回填该行，其他行与派生值不受影响', () => {
    const { state, exposed } = editor()
    expect(exposed.updateItem(1, { subBomId: 124, sourceType: 'make' })).toBe(true)
    const submitted = exposed.getItems()[0]
    expect(submitted.subBomId).toBe(124)
    expect(submitted.sourceType).toBe('make')
    expect(submitted.materialId).toBe(original.materialId)
    expect(exposed.updateItem(999, { subBomId: 1 })).toBe(false)
    expect(state.showManufacturing(submitted)).toBe(true)
  })
})

describe('生产BOM入口文案（dev-20261114-009）：有方案才显示编辑', () => {
  it('未挂下层方案显示新建；已挂按编辑权显示编辑或查看', () => {
    const { state } = editor()
    expect(state.manufacturingLabel({ ...original })).toBe('新建生产BOM')
    expect(state.manufacturingLabel({ ...original, subBomId: 0 })).toBe('新建生产BOM')
    expect(state.manufacturingLabel({ ...original, subBomId: 12 })).toBe('编辑生产BOM')
    vi.mocked(hasPermi).mockReturnValueOnce(false)
    expect(state.manufacturingLabel({ ...original, subBomId: 12 })).toBe('查看生产BOM')
  })
})

describe('父BOM行模数/基数允许正小数（dev-20261111-005）', () => {
  it('0.5/2.5 合法（用量0.2）；0 与空值以外的非法值被拦，历史空值行不误拦', async () => {
    const notice = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { state, row, exposed } = editor()
    state.handleMaterialSelect(replacement, row)
    await flushPromises()
    expect(await exposed.prepareSpecifications()).toBe(true)

    row.moduleQty = 2.5
    row.baseQty = 0.5
    state.recalcAppliedIssue(row)
    expect(row.quantity).toBe(0) // 派生量不在前端重写；保存按原始比例，显示由接口返回
    expect(row.quantityStale).toBe(true)
    expect(exposed.validateItems()).toBe(true)

    row.moduleQty = 0
    expect(exposed.validateItems()).toBe(false)
    expect(notice).toHaveBeenCalledWith(expect.stringContaining('模数必须大于0'))

    row.moduleQty = 6
    row.baseQty = 0
    expect(exposed.validateItems()).toBe(false)
    expect(notice).toHaveBeenCalledWith(expect.stringContaining('基数必须大于0'))
  })

  it('来源方式为空按历史片材口径，仍校验模数/基数（dev-20261112-008 回归）', async () => {
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { state, row, exposed } = editor()
    state.handleMaterialSelect(replacement, row)
    await flushPromises()
    // 片材/直接不自动写 consumptionMode，空值即历史口径
    expect((row as any).consumptionMode).toBeUndefined()
    expect(await exposed.prepareSpecifications()).toBe(true)

    row.moduleQty = 0
    expect(exposed.validateItems()).toBe(false)
    row.moduleQty = 6
    row.baseQty = 0
    expect(exposed.validateItems()).toBe(false)
  })
})

describe('编辑权只读时禁用物料选择与拖拽', () => {
  it('编辑权失效后卸载物料选择器，键盘和原弹层不能再改料', async () => {
    const { wrapper, state } = editor(original, {}, 'materialName')
    await flushPromises()
    expect(wrapper.find('material-selector-stub').exists()).toBe(true)
    await wrapper.setProps({ readonly: true })
    expect(wrapper.find('material-selector-stub').exists()).toBe(false)
    expect(wrapper.get('.spec-cell').text()).toContain(original.materialName)
  })

  it('只读初始化禁拖拽，编辑权失效后关闭已有拖拽实例且不改顺序', async () => {
    const rows = [{ ...original }, { ...original, itemId: 2 }]
    const { wrapper, exposed } = editor(original, { modelValue: rows })
    await flushPromises()
    const create = vi.mocked(Sortable.create)
    const options = create.mock.calls.at(-1)?.[1] as any
    const instance = create.mock.results.at(-1)?.value as any
    await wrapper.setProps({ readonly: true })
    expect(instance.option).toHaveBeenCalledWith('disabled', true)
    options.onEnd({ oldIndex: 0, newIndex: 1 })
    expect(exposed.getItems().map((row: any) => row.itemId)).toEqual([1, 2])
    editor(original, { readonly: true })
    await flushPromises()
    expect(create.mock.calls.at(-1)?.[1]?.disabled).toBe(true)
  })
})

describe('精简录入保留计量语义', () => {
  it.each([
    [0, 'PCS'],
    [undefined, 'PCS'],
    [0, 'M'],
  ])('未关联行首次选料（原ID=%s，档案单位=%s）保留模数基数和最低投料', async (materialId, unit) => {
    const { state, row, exposed } = editor({
      ...original, materialId, materialCode: '', unit: 'PCS',
      moduleQty: 6, baseQty: 1, minIssueQty: 3, lossRate: 2,
    })
    state.handleMaterialSelect({ ...replacement, unit }, row)
    await flushPromises()
    expect(await exposed.prepareSpecifications()).toBe(true)
    expect(exposed.validateItems()).toBe(true)
    expect(exposed.getItems()[0]).toMatchObject({
      materialId: replacement.materialId, materialCode: replacement.materialCode, unit,
      moduleQty: 6, baseQty: 1, minIssueQty: 3, lossRate: 2,
    })
    expect(row.quantityStale).toBe(true)
  })

  it('未关联行新建物料回填保留跳距、每跳片数及最低投料', async () => {
    const { state, row, exposed } = editor({
      ...original, materialId: 0, materialCode: '', unit: 'M',
      pitchMm: 80, pcsPerPitch: 2, minIssueQty: 5, lossRate: 2,
    })
    state.handleCreateMaterial(row, replacement.materialName)
    state.handleMaterialCreated({ ...replacement, unit: 'M' })
    await flushPromises()
    expect(await exposed.prepareSpecifications()).toBe(true)
    expect(exposed.validateItems()).toBe(true)
    expect(exposed.getItems()[0]).toMatchObject({
      materialId: replacement.materialId, pitchMm: 80, pcsPerPitch: 2,
      minIssueQty: 5, lossRate: 2,
    })
    expect(row.quantityStale).toBe(true)
  })

  it('已有物料真正换料时仍清理旧定额和下层制造关系，即使单位相同', async () => {
    const { state, row, exposed } = editor({
      ...original, moduleQty: 6, baseQty: 1, minIssueQty: 3,
      subBomId: 124, sourceType: 'make', split: '80mm',
    })
    state.handleMaterialSelect({ ...replacement, unit: original.unit }, row)
    await flushPromises()
    expect(exposed.getItems()[0]).toMatchObject({
      materialId: replacement.materialId, unit: original.unit,
      quantity: 0, minIssueQty: 0, subBomId: null, split: '',
    })
    expect(row.moduleQty).toBeUndefined()
    expect(row.baseQty).toBeUndefined()
    expect(row.sourceType).toBeUndefined()
  })

  it.each(['损耗率', '最低投料', '同物料同单位重新选择'])('历史仅用量行修改%s仍可保存原用量', async (change) => {
    const { state, row, exposed } = editor()
    await flushPromises()
    if (change === '损耗率') {
      row.lossRate = 2
      state.handleLossRateChange(row)
    } else if (change === '最低投料') {
      // 高级设置在原行回填最低投料并标记快照过期。
      row.minIssueQty = 2
      row.quantityStale = true
    } else {
      state.handleMaterialSelect({ ...original }, row)
      await flushPromises()
    }
    expect(row.moduleQty).toBeUndefined()
    expect(row.baseQty).toBeUndefined()
    expect(row.quantityStale).toBe(true)
    expect(exposed.validateItems()).toBe(true)
    expect(exposed.getItems()[0]).toMatchObject({ quantity: 1, lossRate: row.lossRate })
    expect(exposed.getItems()[0].minIssueQty).toBe(row.minIssueQty)
  })

  it('两组都空允许保存草稿', async () => {
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { row, exposed } = editor({ ...original, quantity: 0, quantityStale: true })
    await flushPromises()
    expect(exposed.validateItems()).toBe(true)
    expect(row.quantity).toBe(0)
  })

  it('同料号改为档案单位清空旧比例，两组空可存草稿，不把PCS比例直接当米数', async () => {
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { state, row, exposed } = editor({ ...original, unit: 'PCS', baseQty: 1, moduleQty: 6 })
    state.handleMaterialSelect({ ...original, unit: 'M' }, row)
    expect(row.unit).toBe('M')
    expect(row.baseQty).toBeUndefined()
    expect(row.moduleQty).toBeUndefined()
    expect(row.quantity).toBe(0)
    expect(row.quantityStale).toBe(true)
    await flushPromises()
    expect(await exposed.prepareSpecifications()).toBe(true)
    expect(exposed.validateItems()).toBe(true)
  })
})

describe('BOM编辑原始参数与档案单位护栏', () => {
  it('跳距组保存、两组空保存；冲突与单位不一致拦截并标红', async () => {
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { row, state, exposed } = editor({ ...original, pitchMm: 80, pcsPerPitch: 1 })
    await flushPromises()
    expect(exposed.validateItems()).toBe(true)
    expect(exposed.getItems()[0].pitchMm).toBe(80)
    row.baseQty = 1; row.moduleQty = 6
    expect(exposed.validateItems()).toBe(false)
    row.baseQty = undefined; row.moduleQty = undefined; row.pitchMm = null
    expect(exposed.validateItems()).toBe(true)
    row.archiveUnit = 'PCS'
    expect(state.rowClassName({ row })).toBe('bom-row-error')
    expect(exposed.validateItems()).toBe(false)
    expect(row.unit).toBe('M')
  })
})

describe('040返工：物料名称输入即搜索', () => {
  const inputEditor = async (row: any = original) => {
    const result = editor(row, {}, 'materialName', true)
    await flushPromises()
    return result
  }
  it('输入名称直接搜索，未选择候选按原文保存，选中后回填档案且保留首次关联比例', async () => {
    vi.mocked(materialApi.search).mockResolvedValue({ data: { records: [replacement], total: 1 } } as any)
    const { wrapper, row, exposed } = await inputEditor({ ...original, materialId: 0, materialName: '', moduleQty: 6, baseQty: 1 })
    expect(wrapper.text()).not.toContain('选择档案物料')
    await wrapper.get('.spec-cell input').setValue('新材料')
    await vi.waitFor(() => expect(materialApi.search).toHaveBeenCalledWith({ keyword: '新材料', pageNum: 1, pageSize: 10 }))
    expect(row.materialName).toBe('新材料')
    expect(row.materialId).toBe(0)
    expect(exposed.validateItems()).toBe(true)
    await wrapper.get('.spec-cell input').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(row).toMatchObject({ ...replacement, moduleQty: 6, baseQty: 1 })
    expect(exposed.validateItems()).toBe(true)
  })
  it('未选档案原文可保存，已关联名称改写立即解除旧物料和制造引用', async () => {
    const { wrapper, row, exposed } = await inputEditor({ ...original, archiveUnit: 'M', subBomId: 124, sourceType: 'make', baseQty: 1, moduleQty: 6 })
    await wrapper.get('.spec-cell input').setValue('改写后的原文')
    expect(row).toMatchObject({ materialId: 0, materialCode: '', materialName: '改写后的原文', subBomId: null })
    expect(row.archiveUnit).toBeUndefined()
    expect(row.baseQty).toBeUndefined()
    expect(row.moduleQty).toBeUndefined()
    expect(exposed.validateItems()).toBe(true)
  })
  it('统一录入允许空名称草稿，已填规格保留且无需切换模式', async () => {
    const { wrapper, state, row, exposed } = await inputEditor({ ...original, materialId: 0, materialName: '' })
    expect(wrapper.find('el-switch-stub').exists()).toBe(false)
    expect(exposed.validateItems()).toBe(true)
    expect(exposed.getItems()[0].specification).toBe(original.specification)
    expect(state.incompleteRows).toHaveLength(1)
    await wrapper.get('.spec-cell input').setValue('材料原文')
    expect(row.materialName).toBe('材料原文')
    expect(exposed.validateItems()).toBe(true)
  })
  it('搜索失败或没有候选时仍保留原文，允许快速草稿保存', async () => {
    const log = vi.spyOn(console, 'error').mockImplementation(() => {})
    vi.mocked(materialApi.search).mockRejectedValueOnce(new Error('查询失败'))
    const { wrapper, row, exposed } = await inputEditor({ ...original, materialId: 0, materialName: '' })
    await wrapper.get('.spec-cell input').setValue('未建档材料原文')
    await vi.waitFor(() => expect(materialApi.search).toHaveBeenCalled())
    await flushPromises()
    expect(row).toMatchObject({ materialId: 0, materialName: '未建档材料原文' })
    expect(exposed.validateItems()).toBe(true)
    log.mockRestore()
  })
  it('只读名称显示文本，旧输入、清空和候选回调均不得改料', async () => {
    const { wrapper, row, state } = await inputEditor()
    await wrapper.setProps({ readonly: true })
    expect(wrapper.find('.spec-cell input').exists()).toBe(false)
    state.handleMaterialNameInput(row, '越权改名')
    state.handleMaterialSelect(replacement, row)
    state.handleMaterialClear(row)
    expect(row).toMatchObject(original)
  })
  it('迟到档案详情不覆盖正在输入的原文或重新关联旧ID', async () => {
    let resolve!: (value: any) => void
    vi.mocked(materialMasterApi.detail).mockReturnValueOnce(new Promise(done => { resolve = done }))
    const { wrapper, state, row, exposed } = await inputEditor({ ...original, materialId: 0 })
    state.handleMaterialSelect(replacement, row)
    await flushPromises()
    await wrapper.get('.spec-cell input').setValue('新的原文')
    resolve(detail('迟到的旧档案规格')); await flushPromises()
    expect(row.materialId).toBe(0)
    expect(row.materialName).toBe('新的原文')
    expect(row.materialSpecification).toBeUndefined()
    expect(exposed.validateItems()).toBe(true)
  })
})

describe('040返工：制造BOM投入明细按行展开', () => {
  it('真实混合表格仅带跳草稿行显示可用箭头，普通行不能展开空白内容', async () => {
    const rows = [
      { ...original, itemId: 1, materialId: 0, materialName: '板材', specification: '450*225mm' },
      { ...original, itemId: 2, materialId: 0, materialName: '带跳材料', specification: '205mm*440mm' },
      { ...original, itemId: 3, materialId: 0, materialName: '计件材料', specification: '' },
    ]
    const drafts = { '2': [{ materialName: '原材料卷', widthMm: 205, pitchMm: 440, pcsPerPitch: 1 }] }
    const { wrapper, exposed } = editor(rows[0], { modelValue: rows, layoutMaterialDrafts: drafts }, 'materialName', true, true)
    await flushPromises()
    const arrows = wrapper.findAll('.el-table__expand-icon')
    expect(arrows).toHaveLength(3)
    expect(arrows.map((arrow) => arrow.isVisible())).toEqual([false, true, false])
    await arrows[1].trigger('click'); await flushPromises()
    expect(wrapper.findAll('.el-table__expanded-cell')).toHaveLength(1)
    expect(wrapper.text()).toContain('制造BOM投入明细')
    await arrows[0].trigger('click'); await flushPromises()
    expect(wrapper.findAll('.el-table__expanded-cell')).toHaveLength(1)
    expect(exposed.getItems()).toHaveLength(3)
    expect(exposed.getItems().every((row: any) => !row.children && !row.materials)).toBe(true)
    await wrapper.setProps({ layoutMaterialDrafts: {} }); await flushPromises()
    expect(wrapper.findAll('.el-table__expand-icon')).toHaveLength(0)
  })
})

describe('BOM明细一键清空（dev-20261121-002）', () => {
  const clearButton = (wrapper: any) => wrapper.findAll('button').find((entry: any) => entry.text() === '清空明细')!
  const pendingConfirm = () => {
    let resolve!: (value: any) => void
    const confirm = vi.spyOn(ElMessageBox, 'confirm').mockImplementation(() => new Promise(done => { resolve = done }) as any)
    return { confirm, resolve: (value: any = 'confirm') => resolve(value) }
  }
  it('点击后先确认数量，确认前不变；确认清空明细、选择和临时状态并同步父级', async () => {
    const pending = pendingConfirm()
    const rows = [
      { ...original, reviewStatus: BomItemReviewStatusEnum.APPROVED.value },
      { ...original, itemId: 2, materialId: 0 },
    ]
    const { wrapper, state, exposed } = editor(original, {
      modelValue: rows, layoutMaterialDrafts: { '2': [{ materialName: '原料卷', pitchMm: 440, pcsPerPitch: 1 }] },
    }, 'materialName', true)
    const oldApproved = state.items[0]
    state.selectedItems = [oldApproved]
    state.errorRowKey = 1
    state.specErrors = { '1': true }
    state.syncFlags = { '1': 'AMBIGUOUS' }
    await flushPromises()
    await clearButton(wrapper).trigger('click')
    expect(pending.confirm).toHaveBeenCalledWith(expect.stringContaining('2 条明细'), '清空BOM明细', expect.any(Object))
    expect(pending.confirm.mock.calls[0][0]).toContain('1 条已审核明细')
    expect(pending.confirm.mock.calls[0][0]).toContain('1 条尚未另存')
    expect(exposed.getItems()).toHaveLength(2)
    pending.resolve(); await flushPromises()
    expect(exposed.getItems()).toEqual([])
    expect(wrapper.emitted('cleared')).toHaveLength(1)
    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual([[]])
    expect(state.selectedItems).toEqual([])
    expect(state.specErrors).toEqual({})
    expect(state.syncFlags).toEqual({})
    expect(oldApproved.reviewStatus).toBe(BomItemReviewStatusEnum.APPROVED.value)
    expect(clearButton(wrapper).element.disabled).toBe(true)
    expect(materialApi.search).not.toHaveBeenCalled()
    expect(materialMasterApi.detail).not.toHaveBeenCalled()
  })
  it.each(['cancel', 'close'])('确认框%s不清空、不通知父级', async (action) => {
    vi.spyOn(ElMessageBox, 'confirm').mockRejectedValueOnce(action)
    const { state, exposed, wrapper } = editor()
    await state.handleClearAllItems()
    expect(exposed.getItems()).toHaveLength(1)
    expect(wrapper.emitted('cleared')).toBeUndefined()
  })
  it('空明细、只读、刷新或同步期间禁用清空，不弹确认框', async () => {
    const confirm = vi.spyOn(ElMessageBox, 'confirm')
    const empty = editor(original, { modelValue: [] }, 'materialName', true)
    await flushPromises()
    expect(clearButton(empty.wrapper).element.disabled).toBe(true)
    await empty.state.handleClearAllItems()
    const locked = editor(original, { readonly: true }, 'materialName', true)
    await flushPromises()
    expect(clearButton(locked.wrapper).element.disabled).toBe(true)
    await locked.state.handleClearAllItems()
    const busy = editor(original, {}, 'materialName', true)
    busy.state.syncLoading = true; await flushPromises()
    expect(clearButton(busy.wrapper).element.disabled).toBe(true)
    await busy.state.handleClearAllItems()
    busy.state.syncLoading = false; busy.state.refreshLoading = true
    await busy.state.handleClearAllItems()
    expect(confirm).not.toHaveBeenCalled()
  })
  it('确认期间编辑权变只读，确认后仍保留原明细', async () => {
    const pending = pendingConfirm()
    const { wrapper, state, exposed } = editor()
    const cleared = state.handleClearAllItems()
    await wrapper.setProps({ readonly: true })
    pending.resolve(); await cleared
    expect(exposed.getItems()).toHaveLength(1)
    expect(wrapper.emitted('cleared')).toBeUndefined()
  })
  it('确认期间增加了明细则要求重新确认，防止清掉未确认的新行', async () => {
    const pending = pendingConfirm()
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { state, exposed, wrapper } = editor()
    const cleared = state.handleClearAllItems()
    state.handleAddItem()
    pending.resolve(); await cleared
    expect(state.items).toHaveLength(2)
    expect(wrapper.emitted('cleared')).toBeUndefined()
    expect(warning).toHaveBeenCalledWith('明细已变化或正在更新，请重新确认清空')
  })
  it('重复触发只弹一次确认，清空后仍可重新添加；空数组保存仍被拦截', async () => {
    const pending = pendingConfirm()
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { state, exposed, wrapper } = editor()
    const first = state.handleClearAllItems()
    await state.handleClearAllItems()
    expect(pending.confirm).toHaveBeenCalledTimes(1)
    pending.resolve(); await first
    expect(wrapper.emitted('cleared')).toHaveLength(1)
    expect(exposed.validateItems()).toBe(false)
    state.handleAddItem()
    await flushPromises()
    expect(state.items).toHaveLength(1)
    expect(exposed.getItems()).toHaveLength(0)
    expect(exposed.validateItems()).toBe(false)
  })
  it('清空后迟到的档案详情不复活旧行或污染新行', async () => {
    vi.spyOn(ElMessageBox, 'confirm').mockResolvedValueOnce('confirm' as any)
    let resolve!: (value: any) => void
    vi.mocked(materialMasterApi.detail).mockReturnValueOnce(new Promise(done => { resolve = done }))
    const { state, exposed, row } = editor()
    state.handleMaterialSelect(replacement, row)
    await state.handleClearAllItems()
    expect(exposed.getItems()).toEqual([])
    state.handleAddItem()
    resolve(detail('迟到的档案')); await flushPromises()
    expect(state.items[0]).toMatchObject({ materialId: 0, materialName: '', specification: '' })
    expect(exposed.getItems()).toEqual([])
    expect(state.specErrors).toEqual({})
    expect(await exposed.prepareSpecifications()).toBe(true)
  })
})

describe('导入子料草稿的生产BOM入口', () => {
  it('未关联显示保存方案，关联后改为编辑入口且保留原草稿', async () => {
    const drafts = { '1': [{ materialName: '原料卷', widthMm: 100, pitchMm: 50, pcsPerPitch: 1 }] }
    const { wrapper, row, state } = editor(original, { canManufacturing: true, layoutMaterialDrafts: drafts }, 'materialName', true, true)
    await flushPromises()
    expect(wrapper.findAll('button').some(b => b.text() === '保存BOM方案')).toBe(true)
    row.subBomId = 124
    await flushPromises()
    expect(wrapper.findAll('button').some(b => b.text() === '保存BOM方案')).toBe(false)
    const edit = wrapper.findAll('button').find(b => b.text() === '编辑生产BOM')!
    expect(edit).toBeTruthy()
    await edit.trigger('click')
    expect(wrapper.emitted('manufacturing')?.at(-1)?.[0]).toMatchObject({ subBomId: 124 })
    expect(wrapper.props('layoutMaterialDrafts')).toEqual(drafts)
    expect(state.items[0].subBomId).toBe(124)
  })
})

describe('未关联物料整行标红（dev-20261205-004）', () => {
  it('未关联行（快速导入原文、新增空行）整行红，关联档案后恢复', () => {
    const { state, row } = editor({ ...original, materialId: 0, materialCode: '', materialName: '' })
    expect(state.rowClassName({ row })).toBe('bom-row-unlinked')
    state.handleMaterialSelect(replacement, row)
    expect(state.rowClassName({ row: state.items[0] })).toBe('')
    state.handleMaterialClear(state.items[0])
    expect(state.rowClassName({ row: state.items[0] })).toBe('bom-row-unlinked')
  })

  it('待移除行仍按待移除样式，不叠加未关联标红', () => {
    const { state } = editor({ ...original, materialId: 0, materialCode: '' })
    const pending = { ...state.items[0], reviewStatus: BomItemReviewStatusEnum.PENDING_REMOVE.value }
    expect(state.rowClassName({ row: pending })).toBe('bom-row-pending-remove')
  })

  it('制造BOM投入草稿行未关联也整行红，关联档案后恢复', () => {
    const draft = { materialName: '原料卷', pitchMm: 440, pcsPerPitch: 1 }
    const { state } = editor({ ...original }, { layoutMaterialDrafts: { '1': [draft] } }, 'materialName', true)
    expect(state.draftRowClassName({ row: draft })).toBe('bom-row-unlinked')
    draft.materialId = 12
    draft.materialCode = 'RM0012'
    expect(state.draftRowClassName({ row: draft })).toBe('')
  })

  it('真实表格把未关联行渲染为红行，已关联行不染红', async () => {
    const rows = [
      { ...original, itemId: 1, materialId: 0, materialCode: '', materialName: '导入原文' },
      { ...original, itemId: 2 },
    ]
    const { wrapper } = editor(rows[0], { modelValue: rows }, 'materialName', true, true)
    await flushPromises()
    expect(wrapper.findAll('tr.bom-row-unlinked')).toHaveLength(1)
  })
})

describe('统一BOM草稿与待补行定位', () => {
  it('跳过全空新行，保留已保存空行与只填规格或项目的草稿', async () => {
    const { state, exposed, wrapper } = editor()
    state.handleAddItem()
    expect(state.items).toHaveLength(2)
    expect(exposed.getItems()).toHaveLength(1)
    const blank = state.items[1]
    blank.specification = '300mm*200mm'
    expect(exposed.getItems()).toHaveLength(2)
    expect(exposed.getItems()[1].specification).toBe('300mm*200mm')
    expect(state.unlinkedRows).toHaveLength(1)
    expect(state.incompleteRows).toHaveLength(2)
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    state.locatePending(state.unlinkedRows, '待关联物料档案')
    await flushPromises()
    expect(state.currentRowKey).toBe(blank.itemId)
    expect(warning).toHaveBeenCalledWith(expect.stringContaining('第 2 行'))
    blank.specification = ''
    blank.processId = 7
    expect(exposed.getItems()).toHaveLength(2)
  })
  it('草稿过滤后连续顺序与项目组合父引用仍正确', () => {
    const { state, exposed } = editor({ ...original, processId: 7, processName: '贴膜' })
    state.handleAddItem()
    state.handleAddItem()
    Object.assign(state.items[2], { processId: 7, processName: '贴膜', materialName: '子料' })
    const rows = exposed.getItems()
    expect(rows.map((row: any) => row.sortOrder)).toEqual([1, 2])
    expect(rows[0].itemId).toBe(1)
    expect(rows[1].materialName).toBe('子料')
  })
})

describe('新行内容识别避免误丢输入', () => {
  it.each([{ minIssueQty: 2 }, { remark: '待补材料' }, { widthMm: 300 }, { unit: 'KG' }])('仅录入 %j 仍保留草稿', (patch) => {
    const { state, exposed } = editor()
    state.handleAddItem()
    Object.assign(state.items[1], patch)
    expect(exposed.getItems()).toHaveLength(2)
    expect(exposed.getItems()[1]).toMatchObject(patch)
  })
})
