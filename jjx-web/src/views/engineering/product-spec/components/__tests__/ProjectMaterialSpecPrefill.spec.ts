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
vi.mock('@/api/engineering/resource', () => ({
  engineeringResourceApi: {
    dies: vi.fn().mockResolvedValue({
      data: {
        total: 2,
        records: [
          { die_id: 5, die_no: 'DM-001', die_name: '面板刀', location: 'A架一层', status: 'AVAILABLE' },
          { die_id: 6, die_no: 'DM-002', die_name: '背胶刀', location: 'B架二层', status: 'AVAILABLE' },
        ],
      },
    }),
  },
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
vi.mock('@/api/product/bom', () => ({
  productBomApi: { getBomVersions: vi.fn(), listEngineeringBomItem: vi.fn() },
}))

import Panel from '../ProductWorkSpecPanel.vue'
import ProjectMaterialBomImportDialog from '../ProjectMaterialBomImportDialog.vue'
import { normalizeWorkSpec, productWorkSpecApi } from '@/api/product/workSpec'
import { productBomApi } from '@/api/product/bom'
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

async function mountEditing(withScheme = false, withMaterials = true) {
  let spec = normalizeWorkSpec({
    revision: 'r1',
    draftManaged: true,
    preparedById: 7,
    preparedByName: '工程甲',
    ...(withMaterials
      ? { projectMaterials: [{ ...bomRow, params: '', sortOrder: 0, dieLocation: '' }] }
      : {}),
  })
  vi.mocked(productWorkSpecApi.get).mockImplementation(async () => ({ data: { ...spec } }) as any)
  vi.mocked(loadDocset).mockImplementation(async () => ({
    product: {},
    workSpec: normalizeWorkSpec(spec),
    files: [],
    bom: { bomId: 9, bomCode: 'BOM-P2', items: [bomRow] },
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
/** 编辑态第 0 列是勾选框，规格列顺延到第 4 列。 */
const specInput = (wrapper: any) => rowCells(wrapper)[4].find('input')
const cellText = (wrapper: any, index: number) => rowCells(wrapper)[index].text()
/** 项目材料固定原模式（任务 dev-20261209-036）：编辑入口常显，不再需要切模式。 */
async function switchToOriginal(_wrapper: any) {
  await flushPromises()
}

describe('项目材料规格/模数/基数三列（dev-20261102-001）', () => {
  it('B版缺少明确裁片尺寸时保留原材料和比例，编辑保持原始内容且不写库', async () => {
    const wrapper = await mountEditing(true)
    expect(cellText(wrapper, 2)).toContain(bomRow.materialName)
    expect(cellText(wrapper, 3)).toContain(bomRow.specification)
    expect(cellText(wrapper, 4)).toBe('1')
    expect(cellText(wrapper, 5)).toBe('1')
    expect(materialSection(wrapper).text()).not.toContain('BOM 已移除')
    // 双模式下拉已删除（任务 dev-20261209-036）：编辑入口常显，方案/原模式不再切换。
    expect(
      wrapper.findAllComponents({ name: 'ElSelect' }).some((node: any) => node.props('ariaLabel') === '项目材料模式')
    ).toBe(false)
    await materialSection(wrapper).findAll('.section-heading button').find((node: any) => node.text() === '编辑')!.trigger('click')
    await flushPromises()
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
    // 编辑态多一列勾选框：模数/基数整体后移一位。
    expect(cellText(wrapper, 5)).toBe('1')
    expect(cellText(wrapper, 6)).toBe('1')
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

describe('项目材料刀模关联（dev-20261210-009）', () => {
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
  it('勾选多行批量关联一把刀，单行可改选并可清除', async () => {
    const wrapper = await mountDieEditing()
    await switchToOriginal(wrapper)
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '编辑')!
      .trigger('click')
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    // 多选 → 顶部「关联刀模」→ 一次应用到所选行。
    state.toggleAllRows(true)
    state.openBatchDiePicker()
    state.applyDie({ dieId: 5, dieNo: 'DM-001', dieName: '面板刀', location: 'A架一层' })
    await flushPromises()
    expect((state.selectedRowIndexes as Set<number>).size).toBe(0)
    expect(state.dieRefAt(0)?.dieNo).toBe('DM-001')
    expect(state.dieRefAt(1)?.dieNo).toBe('DM-001')
    // 行内改选只影响这一行。
    state.openDiePicker(1, 'row')
    state.applyDie({ dieId: 6, dieNo: 'DM-002', dieName: '背胶刀', location: 'B架二层' })
    await flushPromises()
    expect(state.dieRefAt(0)?.dieNo).toBe('DM-001')
    expect(state.dieRefAt(1)?.dieNo).toBe('DM-002')
    // × 清除后回到未关联。
    state.clearRowDie(1)
    await flushPromises()
    expect(state.dieRefAt(1)).toBeFalsy()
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
    state.toggleAllRows(true)
    state.openBatchDiePicker()
    state.applyDie({ dieId: 5, dieNo: 'DM-001', dieName: '面板刀', location: 'A架一层' })
    await flushPromises()
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '保存')!
      .trigger('click')
    await flushPromises()
    const payload: any = vi.mocked(productWorkSpecApi.saveDraft).mock.calls.at(-1)![1]
    const refs = Object.values(payload.spec.dieRowRefs || {}) as any[]
    expect(refs).toHaveLength(2)
    expect(refs.every((ref) => ref.dieNo === 'DM-001')).toBe(true)
    expect(payload.spec.dieRefs || {}).toEqual({})
    expect(Object.values(payload.spec.dieLocation || {})).toContain('A架一层')
    wrapper.unmount()
  })

  it('已选刀模可再次点击选择，弹窗顶部带入当前已选值', async () => {
    const wrapper = await mountDieEditing()
    await switchToOriginal(wrapper)
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '编辑')!
      .trigger('click')
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.openDiePicker(0, 'row')
    state.applyDie({ dieId: 5, dieNo: 'DM-001', dieName: '面板刀', location: 'A架一层' })
    await flushPromises()
    // 已选刀模是主链接：可点、无 disabled。
    const dieCell = rowCells(wrapper).at(7)!
    const dieLink = dieCell.findAll('button').find((node: any) => node.text() === 'DM-001')
    expect(dieLink).toBeTruthy()
    expect(dieLink!.attributes('disabled')).toBeUndefined()
    expect(dieLink!.classes()).toContain('el-button--primary')
    await dieLink!.trigger('click')
    expect(state.diePickerVisible).toBe(true)
    expect(state.diePickerCurrent?.dieNo).toBe('DM-001')
    // 弹窗顶部「已选刀模」显示当前值，点击可重新选择。
    const current = wrapper.find('.die-picker-current')
    expect(current.exists()).toBe(true)
    expect(current.text()).toContain('DM-001')
    expect(current.text()).toContain('已选刀模')
    // 列表带单选按钮：点选另一把，顶部已选区同步。
    await flushPromises()
    const radios = wrapper.findAll('.die-picker-radio input')
    expect(radios).toHaveLength(2)
    await radios[1].trigger('change')
    await flushPromises()
    expect(wrapper.find('.die-picker-current').text()).toContain('DM-002')
    wrapper.unmount()
  })

  it('编辑态刀模入口可点，不被项目材料编辑锁禁用', async () => {
    const wrapper = await mountDieEditing()
    await switchToOriginal(wrapper)
    await materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '编辑')!
      .trigger('click')
    await flushPromises()
    // 编辑态列序：勾选框(0) 序号(1) 项目(2) 材料(3) 规格(4) 模数(5) 基数(6) 刀模(7)。
    const dieCell = rowCells(wrapper).at(7)!
    const associate = dieCell.findAll('button').find((node: any) => node.text() === '关联')
    expect(associate).toBeTruthy()
    expect(associate!.attributes('disabled')).toBeUndefined()
    await associate!.trigger('click')
    expect((wrapper.vm as any).$.setupState.diePickerVisible).toBe(true)
    wrapper.unmount()
  })
})

describe('项目材料从 BOM 引入入口与草稿保存（dev-20261218-008）', () => {
  const versions = [
    {
      bomId: 4,
      bomCode: 'BOM-P2',
      bomVersion: 'V1.2',
      version: 'V1.2',
      approveStatus: 2,
      isCurrent: false,
      createTime: '2026-03-01 10:00:00',
    },
  ]
  const pet = {
    itemId: 6,
    materialId: 6,
    materialCode: 'RM000006',
    materialName: 'PET-250',
    processId: 19,
    processName: '模切',
    specification: '',
    quantity: 0.3333,
    unit: 'PCS',
    moduleQty: 1,
    baseQty: 1,
  }
  const findImportButton = (wrapper: any) =>
    materialSection(wrapper)
      .findAll('.section-heading button')
      .find((node: any) => node.text() === '从 BOM 引入')

  it('有/无项目材料都始终显示「从 BOM 引入」', async () => {
    for (const withMaterials of [true, false]) {
      const wrapper = await mountEditing(false, withMaterials)
      const button = findImportButton(wrapper)
      expect(button).toBeTruthy()
      expect(button!.attributes('disabled')).toBeUndefined()
      wrapper.unmount()
    }
  })

  it('打开/取消弹窗不改变项目材料，也不自动保存', async () => {
    vi.mocked(productBomApi.getBomVersions).mockResolvedValue({ data: versions } as any)
    vi.mocked(productBomApi.listEngineeringBomItem).mockResolvedValue({ data: [bomRow, pet] } as any)
    vi.mocked(productWorkSpecApi.saveDraft).mockClear()
    const wrapper = await mountEditing()
    const state = (wrapper.vm as any).$.setupState
    await findImportButton(wrapper)!.trigger('click')
    await flushPromises()
    expect(state.projectMaterialDraft).toBeNull()
    const dialog = wrapper.findComponent(ProjectMaterialBomImportDialog)
    expect(dialog.exists()).toBe(true)
    ;(dialog.vm as any).$.setupState.cancel()
    await flushPromises()
    expect(state.projectMaterialDraft).toBeNull()
    expect(wrapper.findComponent(ProjectMaterialBomImportDialog).exists()).toBe(false)
    expect(productWorkSpecApi.saveDraft).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('确认引入只写项目材料草稿（新增 PET-250），不保存正文', async () => {
    vi.mocked(productBomApi.getBomVersions).mockResolvedValue({ data: versions } as any)
    vi.mocked(productBomApi.listEngineeringBomItem).mockResolvedValue({ data: [bomRow, pet] } as any)
    vi.mocked(productWorkSpecApi.saveDraft).mockClear()
    const wrapper = await mountEditing()
    const state = (wrapper.vm as any).$.setupState
    await findImportButton(wrapper)!.trigger('click')
    await flushPromises()
    const dialog = wrapper.findComponent(ProjectMaterialBomImportDialog)
    expect(dialog.exists()).toBe(true)
    ;(dialog.vm as any).$.setupState.confirmImport()
    await flushPromises()
    expect(state.projectMaterialDraft).not.toBeNull()
    expect(state.projectMaterialDraft.map((row: any) => row.materialCode)).toEqual([
      bomRow.materialCode,
      'RM000006',
    ])
    expect(state.projectMaterialDraft[0].params).toBe('')
    expect(productWorkSpecApi.saveDraft).not.toHaveBeenCalled()
    expect(wrapper.findComponent(ProjectMaterialBomImportDialog).exists()).toBe(false)
    wrapper.unmount()
  })
})
