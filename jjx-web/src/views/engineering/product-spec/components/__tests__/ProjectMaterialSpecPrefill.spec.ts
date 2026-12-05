import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

// 仓库 vitest 未把 element-plus 加入 server.deps.inline，样式副作用入口会走 Node 加载器
// 报 Unknown file extension ".css"；这里只 mock 样式入口，组件仍真实挂载（同其它既有用例）。
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/message-box/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/descriptions/style/css', () => ({}))
vi.mock('element-plus/es/components/descriptions-item/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/date-picker/style/css', () => ({}))
vi.mock('element-plus/es/components/empty/style/css', () => ({}))
vi.mock('element-plus/es/components/link/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))
vi.mock('element-plus/es/components/switch/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox-group/style/css', () => ({}))
vi.mock('element-plus/es/components/radio/style/css', () => ({}))
vi.mock('element-plus/es/components/radio-group/style/css', () => ({}))
vi.mock('element-plus/es/components/form/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
vi.mock('element-plus/es/components/upload/style/css', () => ({}))
vi.mock('element-plus/es/components/popover/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))
vi.mock('element-plus/es/components/progress/style/css', () => ({}))
vi.mock('element-plus/es/components/divider/style/css', () => ({}))
vi.mock('element-plus/es/components/icon/style/css', () => ({}))
vi.mock('element-plus/es/components/popper/style/css', () => ({}))
vi.mock('element-plus/es/components/overlay/style/css', () => ({}))

vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    userId: 7,
    permissions: ['*'],
    roles: [],
    hasPermission: () => true,
  }),
}))
vi.mock('@/api/product', () => ({ getFullProduct: vi.fn() }))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/api/system/attachmentRef', () => ({
  attachmentRefApi: {
    documentTypes: vi.fn().mockResolvedValue({ data: [] }),
    listRefs: vi.fn().mockResolvedValue({ data: [] }),
    tempUpload: vi.fn(),
    createRef: vi.fn(),
  },
}))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { list: vi.fn().mockResolvedValue({ data: [] }) },
}))
vi.mock('@/api/product/workSpec', async (original) => ({
  ...(await original<typeof import('@/api/product/workSpec')>()),
  productWorkSpecApi: {
    get: vi.fn(),
    getVersion: vi.fn(),
    saveDraft: vi.fn(),
    listVersions: vi.fn().mockResolvedValue({ data: [] }),
    publishVersion: vi.fn(),
  },
}))
vi.mock('../docset', async (original) => ({
  ...(await original<typeof import('../docset')>()),
  loadDocset: vi.fn(),
  renderFile: vi.fn().mockResolvedValue([]),
}))
vi.mock('@/api/product/standardProcess', () => ({
  loadCommonStandardProcesses: vi.fn().mockResolvedValue([]),
  searchStandardProcesses: vi.fn().mockResolvedValue([]),
}))
vi.mock('@/components/Selector/StandardProcessSelector.vue', () => ({
  default: { template: '<div class="process-stub" />' },
}))
vi.mock('../StructureDrawingUpload.vue', () => ({
  default: { template: '<div class="structure-stub" />' },
}))
vi.mock('../WorkSpecWorkflow.vue', () => ({
  default: { template: '<div class="route-stub" />' },
}))
vi.mock('../ProductPrintSpecPanel.vue', () => ({
  default: { template: '<div class="print-stub" />' },
}))
vi.mock('../ProductSpecPreview.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/views/product/bom/components/BomFormDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/views/product/route/components/RouteFormDialog.vue', () => ({
  default: { template: '<div />' },
}))

import Panel from '../ProductWorkSpecPanel.vue'
import { normalizeWorkSpec, productWorkSpecApi } from '@/api/product/workSpec'
import { attachmentRefApi } from '@/api/system/attachmentRef'
import { loadDocset } from '../docset'

const bomRow = {
  materialId: 1,
  materialCode: '01.JB.CAS206B65N10',
  materialName: '01.JB.CAS206B65N10',
  processName: '组装',
  quantity: 1,
  unit: 'PCS',
  baseQty: 1,
  moduleQty: 1,
  specification: '0.6T 020 蓝灯',
}

async function mountEditing(withScheme = false) {
  let spec = normalizeWorkSpec({
    revision: 'r1',
    draftManaged: true,
    preparedById: 7,
    preparedByName: '工程甲',
    projectMaterials: [{ ...bomRow, params: '', sortOrder: 0, dieLocation: '' }],
  })
  vi.mocked(productWorkSpecApi.get).mockImplementation(async () => ({ data: { ...spec } }) as any)
  vi.mocked(loadDocset).mockImplementation(async () => ({
    product: {},
    workSpec: normalizeWorkSpec(spec),
    files: [],
    bom: { bomId: 9, items: [bomRow] },
    routing: { routingId: 11, items: [] },
    warnings: [],
    materialSchemes: withScheme ? { byItem: {}, byMaterial: { 1: { bomId: 10, items: [{ materialId: 112, materialName: 'PET原料', specification: '205mm*440mm', moduleQty: 6, baseQty: 1 }] } } } : undefined,
  }))
  const wrapper = mount(Panel, {
    props: { productId: 2, productCode: 'P2', productName: '产品', viewOnly: false },
    global: {
      directives: { loading: () => {} },
      stubs: {
        ElDialog: { template: '<div><slot /></div>' },
        StructureDrawingUpload: { template: '<div class="structure-stub" />' },
        WorkSpecWorkflow: { template: '<div class="route-stub" />' },
        ProductPrintSpecPanel: { template: '<div class="print-stub" />' },
        BomFormDialog: { template: '<div />' },
        RouteFormDialog: { template: '<div />' },
      },
    },
  })
  await flushPromises()
  return wrapper
}

const materialSection = (wrapper: any) =>
  wrapper.findAll('.data-section').find((node: any) => node.find('h3').text() === '项目材料')!

const rowCells = (wrapper: any) =>
  materialSection(wrapper).find('.el-table__body-wrapper tbody tr').findAll('td')
const specInput = (wrapper: any) => rowCells(wrapper)[3].find('input')
const cellText = (wrapper: any, index: number) => rowCells(wrapper)[index].text()
/** 方案模式只读（dev-20261205-016）：手工维护项目材料前先切到原模式。 */
async function switchToOriginal(wrapper: any) {
  const mode = wrapper
    .findAllComponents({ name: 'ElSelect' })
    .find((node: any) => node.props('ariaLabel') === '项目材料模式')!
  await mode.vm.$emit('update:modelValue', 'original')
  await flushPromises()
}

describe('项目材料规格/模数/基数三列（dev-20261102-001）', () => {
  it('B版缺少明确裁片尺寸时保留原材料和比例，切模式不写库，编辑保持原始内容', async () => {
    const wrapper = await mountEditing(true)
    expect(cellText(wrapper, 2)).toContain(bomRow.materialName)
    expect(cellText(wrapper, 3)).toContain(bomRow.specification)
    expect(cellText(wrapper, 4)).toBe('1')
    expect(cellText(wrapper, 5)).toBe('1')
    expect(materialSection(wrapper).text()).not.toContain('BOM 已移除')
    const mode = wrapper.findAllComponents({ name: 'ElSelect' }).find(node => node.props('ariaLabel') === '项目材料模式')!
    await mode.vm.$emit('update:modelValue', 'original'); await flushPromises()
    expect(cellText(wrapper, 2)).toContain(bomRow.materialName)
    expect(cellText(wrapper, 4)).toBe('1')
    await mode.vm.$emit('update:modelValue', 'scheme'); await flushPromises()
    expect(cellText(wrapper, 2)).toContain(bomRow.materialName)
    // 方案模式只读（任务码 dev-20261205-016）：编辑入口只在原模式出现，方案模式无此按钮。
    expect(
      materialSection(wrapper).findAll('.section-heading button').some((node: any) => node.text() === '编辑')
    ).toBe(false)
    await mode.vm.$emit('update:modelValue', 'original'); await flushPromises()
    await materialSection(wrapper).findAll('.section-heading button').find((node: any) => node.text() === '编辑')!.trigger('click')
    await flushPromises()
    expect(mode.props('modelValue')).toBe('original')
    expect(mode.props('disabled')).toBe(true)
    expect((specInput(wrapper).element as HTMLInputElement).value).toBe(bomRow.specification)
    expect(productWorkSpecApi.saveDraft).not.toHaveBeenCalled()
    wrapper.unmount()
  })
  it('规格/模数/基数分三列，规格点编辑后直接写在输入框里，不是只有灰色提示', async () => {
    const wrapper = await mountEditing()
    // 无宽长时规格回落到规格文本；模数/基数取 BOM 的 moduleQty/baseQty
    const expected = bomRow.specification
    await switchToOriginal(wrapper)
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '编辑')!
      .trigger('click')
    await flushPromises()
    const input = specInput(wrapper)
    expect((input.element as HTMLInputElement).value).toBe(expected)
    expect(cellText(wrapper, 4)).toBe('1')
    expect(cellText(wrapper, 5)).toBe('1')
    expect(materialSection(wrapper).text()).not.toContain('规格及模数')
    wrapper.unmount()
  })

  it('改动后按人工文本保存；清空回到自动规格', async () => {
    const wrapper = await mountEditing()
    await switchToOriginal(wrapper)
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '编辑')!
      .trigger('click')
    await flushPromises()
    await specInput(wrapper).setValue('人工规格 2模')
    expect((specInput(wrapper).element as HTMLInputElement).value).toBe('人工规格 2模')
    await specInput(wrapper).setValue('')
    expect((specInput(wrapper).element as HTMLInputElement).value).toBe(bomRow.specification)
    wrapper.unmount()
  })
})

describe('项目材料刀模关联（dev-20261205-019）', () => {
  async function mountDieEditing() {
    const spec = normalizeWorkSpec({
      revision: 'r1',
      draftManaged: true,
      preparedById: 7,
      preparedByName: '工程甲',
      projectMaterials: [
        { ...bomRow, params: '', sortOrder: 0, dieLocation: '' },
        { ...bomRow, materialCode: '01.JB.3M9080', materialName: '3M9080', params: '', sortOrder: 1, dieLocation: '' },
      ],
    })
    vi.mocked(productWorkSpecApi.get).mockImplementation(async () => ({ data: { ...spec } }) as any)
    vi.mocked(loadDocset).mockImplementation(async () => ({
      product: {},
      workSpec: normalizeWorkSpec(spec),
      files: [],
      bom: { bomId: 9, items: [bomRow, { ...bomRow, materialCode: '01.JB.3M9080', materialName: '3M9080' }] },
      routing: { routingId: 11, items: [] },
      warnings: [],
    }))
    const wrapper = mount(Panel, {
      props: { productId: 2, productCode: 'P2', productName: '产品', viewOnly: false },
      global: {
        directives: { loading: () => {} },
        stubs: {
          ElDialog: { template: '<div><slot /></div>' },
          StructureDrawingUpload: { template: '<div class="structure-stub" />' },
          WorkSpecWorkflow: { template: '<div class="route-stub" />' },
          ProductPrintSpecPanel: { template: '<div class="print-stub" />' },
          BomFormDialog: { template: '<div />' },
          RouteFormDialog: { template: '<div />' },
        },
      },
    })
    await flushPromises()
    return wrapper
  }
  it('组内默认共用一把，行级可单独指定并改回共用', async () => {
    const wrapper = await mountDieEditing()
    await switchToOriginal(wrapper)
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '编辑')!
      .trigger('click')
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.diePickerIndex = 0
    state.diePickerScope = 'group'
    state.applyDie({ dieId: 5, dieNo: 'DM-001', dieName: '面板刀', location: 'A架一层' })
    await flushPromises()
    expect(state.dieRefAt(0)?.dieNo).toBe('DM-001')
    expect(state.dieRefAt(1)?.dieNo).toBe('DM-001')
    state.diePickerIndex = 1
    state.diePickerScope = 'row'
    state.applyDie({ dieId: 6, dieNo: 'DM-002', dieName: '背胶刀', location: 'B架二层' })
    await flushPromises()
    expect(state.dieRefAt(0)?.dieNo).toBe('DM-001')
    expect(state.dieRefAt(1)?.dieNo).toBe('DM-002')
    state.resetRowDie(1)
    await flushPromises()
    expect(state.dieRefAt(1)?.dieNo).toBe('DM-001')
    wrapper.unmount()
  })

  it('保存时把刀模引用与位置写进规范，打印取位置不依赖台账', async () => {
    vi.mocked(attachmentRefApi.documentTypes).mockResolvedValue({
      data: [
        { code: 'ENGINEERING_DOC', name: '工程技术资料' },
        { code: 'STRUCTURE_DRAWING', name: '结构图', isActive: 1, parentCode: 'ENGINEERING_DOC' },
      ],
    } as any)
    vi.mocked(productWorkSpecApi.saveDraft).mockResolvedValue({ data: normalizeWorkSpec({ revision: 'r2' }) } as any)
    const wrapper = await mountDieEditing()
    await switchToOriginal(wrapper)
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '编辑')!
      .trigger('click')
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.diePickerIndex = 0
    state.diePickerScope = 'group'
    state.applyDie({ dieId: 5, dieNo: 'DM-001', dieName: '面板刀', location: 'A架一层' })
    await flushPromises()
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '保存')!
      .trigger('click')
    await flushPromises()
    const payload: any = vi.mocked(productWorkSpecApi.saveDraft).mock.calls.at(-1)![1]
    expect(Object.values(payload.spec.dieRefs || {})).toHaveLength(1)
    expect((payload.spec.dieRefs[Object.keys(payload.spec.dieRefs)[0]] as any).dieNo).toBe('DM-001')
    expect(Object.values(payload.spec.dieLocation || {})).toContain('A架一层')
    wrapper.unmount()
  })
})
