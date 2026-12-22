import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Products from '../products/index.vue'
import FilmSpecEditorDialog from '../components/FilmSpecEditorDialog.vue'
import FilmBatchImagesDialog from '../components/FilmBatchImagesDialog.vue'
import FilmStylePickerDialog from '../components/FilmStylePickerDialog.vue'
import { newFilmStyleRow } from '../components/filmSpecEditor'
import { resetFilmDemoData } from '../mock'
import type { FilmStyleLibraryRow } from '@/api/product/film'

vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: vi.fn().mockResolvedValue({ data: [] }) } }))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  archivedProductIds: vi.fn(),
  createProductArchive: vi.fn(),
  productFilmLedger: vi.fn(),
  ensureDraft: vi.fn(),
  saveDraft: vi.fn(),
  publishDraft: vi.fn(),
  discardDraft: vi.fn(),
  styleLibrary: vi.fn(),
  loadStyleImage: vi.fn(),
  inkHistory: vi.fn(),
  setCoPlate: vi.fn(),
}))
vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    loadStyleImage: api.loadStyleImage,
    filmModelApi: {
      ...actual.filmModelApi,
      createProductArchive: api.createProductArchive,
      productFilmLedger: api.productFilmLedger,
      ensureDraft: api.ensureDraft,
      saveDraft: api.saveDraft,
      publishDraft: api.publishDraft,
      discardDraft: api.discardDraft,
      styleLibrary: api.styleLibrary,
      archivedProductIds: api.archivedProductIds,
      inkHistory: api.inkHistory,
      setCoPlate: api.setCoPlate,
    },
    filmVersionApi: {
      ...actual.filmVersionApi,
      versions: vi.fn().mockResolvedValue({ data: { records: [] } }),
      detail: vi.fn().mockResolvedValue({ data: {} }),
    },
  }
})

const IMAGE = 'data:image/png;base64,AAAA'
const PATTERN = 'data:image/png;base64,UEFUVEVSTg=='
const LIBRARY: FilmStyleLibraryRow[] = [
  { styleId: 4, styleNo: 'ST-2612-0004', name: '反印黑色', colorNo: '9001', inkNo: 'INK-01',
    printSide: '反印', finish: '哑光', mesh: 300, status: 'ACTIVE', imageFileId: 8646,
    productId: 1, productCode: 'YL-001-MEOO', productName: 'YL001', draftChanged: false },
]

function ledgerData() {
  return {
    product: { productId: 1, productCode: 'P-1', productName: '抽屉盒' },
    hasArchive: true, filmNo: 'FL-1', master: { masterId: 1, revision: 4 },
    currentVersion: { versionId: 10, versionNo: 1, status: 'PUBLISHED' },
    draftVersion: null,
    styles: [],
    summary: { styleCount: 0, availableCopyCount: 0, availablePlateCount: 0 },
  }
}

function draftData(revision = 0) {
  return {
    versionId: 11, versionNo: 2, revision, status: 'DRAFT', filmName: '抽屉盒菲林', designFileId: null,
    styles: [
      { styleId: 1, styleNo: 'ST-1', name: '覆黑', colorNo: '9001', inkNo: null, printSide: '丝印', finish: '哑光', mesh: 300, imageFileId: null },
    ],
    styleCount: 1,
  }
}

const global = {
  stubs: {
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>',
    },
    ElDrawer: true,
  },
}

beforeEach(() => {
  vi.clearAllMocks()
  resetFilmDemoData()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-1', productName: '抽屉盒' }] },
  })
  api.archivedProductIds.mockReset().mockResolvedValue({ data: [] })
  api.createProductArchive.mockReset().mockResolvedValue({
    data: { productId: 1, filmNo: 'FL-1', versionNo: 1, status: 'PUBLISHED' },
  })
  api.productFilmLedger.mockReset().mockResolvedValue({ data: ledgerData() })
  api.ensureDraft.mockReset().mockResolvedValue({ data: draftData() })
  api.saveDraft.mockReset().mockResolvedValue({ data: draftData(1) })
  api.publishDraft.mockReset().mockResolvedValue({ data: { versionNo: 2, changedRowCount: 1 } })
  api.discardDraft.mockReset().mockResolvedValue({ data: {} })
  api.styleLibrary.mockReset().mockResolvedValue({ data: { records: LIBRARY, total: 1, pageNum: 1, pageSize: 10 } })
  api.loadStyleImage.mockReset().mockResolvedValue(PATTERN)
  api.inkHistory.mockReset().mockResolvedValue({ data: [] })
  api.setCoPlate.mockReset().mockImplementation(async (styleId: number, targetStyleId: number | null) => ({
    data: targetStyleId == null
      ? { styleId, coPlateGroupId: null, coPlateLabel: null }
      : { styleId, coPlateGroupId: 4, coPlateLabel: 'ST-2612-0004' },
  }))
})

async function page() {
  const wrapper = mount(Products as never, { global: { ...global, plugins: [createPinia()] } })
  await flushPromises()
  const state = (wrapper.vm as any).$.setupState
  return { wrapper, state }
}

function button(root: any, label: string) {
  return root.findAll('button').find((item: any) => item.text() === label)
}

function stateOf(wrapper: any): any {
  return (wrapper.vm as any).$.setupState
}

function columnLabels(dialog: any): string[] {
  return dialog.find('.create-style-table').findAllComponents({ name: 'ElTableColumn' })
    .map((column: any) => column.props('label'))
}

describe('新建 / 编辑菲林规范共用编辑器', () => {
  it('新建色版行不预选印刷方式', () => {
    expect(newFilmStyleRow(1).printMethod).toBe('')
  })

  it('两个入口共用 FilmSpecEditorDialog，列顺序固定且两边都有加行/挑选/批量图工具栏', async () => {
    const { wrapper, state } = await page()
    expect(wrapper.findAllComponents(FilmSpecEditorDialog)).toHaveLength(2)

    await state.openCreate()
    await flushPromises()
    const createDialog = wrapper.find('[aria-label="新建菲林规范"]')
    expect(createDialog.exists()).toBe(true)
    const expectedColumns = ['预览', '印刷方向', '名称', '色号', '目数', '印刷说明', '操作']
    expect(columnLabels(createDialog)).toEqual(expectedColumns)
    expect(columnLabels(createDialog)).not.toContain('印刷方式')
    expect(columnLabels(createDialog)).not.toContain('印法 / 工艺要求')
    expect(columnLabels(createDialog)).not.toContain('色版备注')
    expect(button(createDialog, '+ 加一行')).toBeTruthy()
    expect(button(createDialog, '从色版库挑选')).toBeTruthy()
    expect(button(createDialog, '批量上传图片')).toBeTruthy()

    state.createVisible = false
    await flushPromises()
    await state.openEditSpec()
    await flushPromises()
    const editDialog = wrapper.find('[aria-label="编辑菲林规范"]')
    expect(editDialog.exists()).toBe(true)
    expect(columnLabels(editDialog)).toEqual(expectedColumns)
    expect(button(editDialog, '+ 加一行')).toBeTruthy()
    expect(button(editDialog, '从色版库挑选')).toBeTruthy()
    expect(button(editDialog, '批量上传图片')).toBeTruthy()
    wrapper.unmount()
  })

  it('印刷方向写 printOptions.direction；印刷说明弹窗用单选/多选按钮/备注，取消不落、保存回行并随建档提交', async () => {
    const { wrapper, state } = await page()
    await state.openCreate()
    await flushPromises()
    state.form.productCode = 'P-1'
    state.onProductChange('P-1')
    state.form.designImage = IMAGE
    const row = state.form.rows[0]
    Object.assign(row, {
      name: '覆黑', colorNo: '9001', image: IMAGE, printMethod: '丝印',
      printOptions: '', surface: '',
    })
    await flushPromises()

    const createDialog = wrapper.find('[aria-label="新建菲林规范"]')
    const rowEl = createDialog.find('.create-style-table .el-table__row')
    const directionSelect = rowEl.findAllComponents({ name: 'ElSelect' })[0]
    directionSelect.vm.$emit('update:modelValue', '反印')
    await flushPromises()
    expect(row.printOptions).toBe('{"direction":"反印","tags":[]}')

    const trigger = () => wrapper.find('[aria-label="新建菲林规范"] .print-desc-trigger')
    await trigger().trigger('click')
    await flushPromises()
    let dialog = wrapper.find('[aria-label="印刷说明"]')
    expect(dialog.exists()).toBe(true)
    expect(dialog.findAllComponents({ name: 'ElRadio' })).toHaveLength(3)
    expect(dialog.findAllComponents({ name: 'ElCheckboxButton' })).toHaveLength(5)
    expect(dialog.find('textarea').exists()).toBe(true)

    dialog.findComponent({ name: 'ElRadioGroup' }).vm.$emit('update:modelValue', '柯印')
    dialog.findComponent({ name: 'ElCheckboxGroup' }).vm.$emit('update:modelValue', ['打底', '遮光'])
    await dialog.find('textarea').setValue('套位注意')
    await flushPromises()
    await button(dialog, '取消')!.trigger('click')
    await flushPromises()
    expect(row.printMethod).toBe('丝印')
    expect(row.printOptions).toBe('{"direction":"反印","tags":[]}')
    expect(row.surface).toBe('')

    await trigger().trigger('click')
    await flushPromises()
    dialog = wrapper.find('[aria-label="印刷说明"]')
    dialog.findComponent({ name: 'ElRadioGroup' }).vm.$emit('update:modelValue', '柯印')
    dialog.findComponent({ name: 'ElCheckboxGroup' }).vm.$emit('update:modelValue', ['打底', '遮光'])
    await dialog.find('textarea').setValue('套位注意')
    await flushPromises()
    await button(dialog, '保存')!.trigger('click')
    await flushPromises()
    expect(row.printMethod).toBe('柯印')
    expect(row.printOptions).toBe('{"direction":"反印","tags":["打底","遮光"]}')
    expect(row.surface).toBe('套位注意')
    expect(trigger().text()).toBe('柯印 · 打底、遮光')

    await state.submitCreate()
    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    const command = JSON.parse(String((api.createProductArchive.mock.calls[0][0] as FormData).get('command')))
    expect(command.styles[0]).toMatchObject({
      printSide: '柯印',
      printOptions: '{"direction":"反印","tags":["打底","遮光"]}',
      finish: '套位注意',
    })
    wrapper.unmount()
  })

  it('编辑菲林规范可手动选择已有色版共版并解除，共版不校验图案/颜色', async () => {
    const { wrapper, state } = await page()
    await state.openEditSpec()
    await flushPromises()
    const editDialog = wrapper.find('[aria-label="编辑菲林规范"]')
    const rowsEditor = editDialog.findComponent({ name: 'FilmStyleRowsEditor' })
    expect(rowsEditor.props('rows')[0].styleId).toBe('1')
    rowsEditor.vm.$emit('co-plate', state.editForm.rows[0])
    await flushPromises()
    expect(rowsEditor.emitted('co-plate')).toBeTruthy()
    const picker = wrapper.findAllComponents(FilmStylePickerDialog)
      .find((item: any) => item.props('purpose') === 'co-plate')
    expect(picker).toBeTruthy()
    expect(picker!.props('modelValue')).toBe(true)
    expect(api.styleLibrary).toHaveBeenLastCalledWith(expect.not.objectContaining({ productId: expect.anything() }))
    const pickerState = (picker!.vm as any).$.setupState
    pickerState.onSelection([pickerState.rows[0]])
    pickerState.confirm()
    await flushPromises()
    expect(api.setCoPlate).toHaveBeenCalledWith(1, 4)
    expect(state.editForm.rows[0].coPlateGroupId).toBe(4)
    expect(state.editForm.rows[0].coPlateLabel).toBe('ST-2612-0004')

    rowsEditor.vm.$emit('co-plate', state.editForm.rows[0])
    await flushPromises()
    const reopened = wrapper.findAllComponents(FilmStylePickerDialog)
      .find((item: any) => item.props('purpose') === 'co-plate')
    expect(reopened!.props('clearable')).toBe(true)
    expect(reopened!.props('coPlateNos')).toEqual(['ST-2612-0004'])
    const reopenedState = (reopened!.vm as any).$.setupState
    reopenedState.clearCoPlate()
    await flushPromises()
    expect(api.setCoPlate).toHaveBeenLastCalledWith(1, null)
    expect(state.editForm.rows[0].coPlateGroupId).toBeNull()
    wrapper.unmount()
  })

  it('新建弹窗未保存行可选已有色版或本弹窗其他行共版，随建档提交待定目标', async () => {
    const { wrapper, state } = await page()
    await state.openCreate()
    await flushPromises()
    state.form.productCode = 'P-1'
    state.onProductChange('P-1')
    state.form.designImage = IMAGE
    state.addStyleRow()
    const rows = state.form.rows
    Object.assign(rows[0], { name: '反印紫色', colorNo: 'PANTONE 234 C', image: IMAGE })
    Object.assign(rows[1], { name: '正印灰白', colorNo: 'PANTONE 601 C', image: IMAGE })
    await flushPromises()

    const createDialog = wrapper.find('[aria-label="新建菲林规范"]')
    const rowsEditor = createDialog.findComponent({ name: 'FilmStyleRowsEditor' })
    expect(rowsEditor.findAll('button').some((item: any) => item.text() === '共版' && item.attributes('disabled') === undefined)).toBe(true)
    rowsEditor.vm.$emit('co-plate', rows[0])
    await flushPromises()
    const picker = wrapper.findAllComponents(FilmStylePickerDialog).find((item: any) => item.props('purpose') === 'co-plate')
    expect(picker).toBeTruthy()
    const pickerState = (picker!.vm as any).$.setupState
    pickerState.onSelection([pickerState.rows[0]])
    pickerState.confirm()
    await flushPromises()
    expect(api.setCoPlate).not.toHaveBeenCalled()
    expect(rows[0].coPlateTargetStyleId).toBe(4)
    expect(rows[0].coPlateTargetLabel).toContain('ST-2612-0004')

    rowsEditor.vm.$emit('co-plate', rows[1])
    await flushPromises()
    const localPicker = wrapper.findAllComponents(FilmStylePickerDialog).find((item: any) => item.props('purpose') === 'co-plate')
    const localRows = localPicker!.props('localRows') as any[]
    expect(localRows.map((item) => item.key)).toContain(rows[0].key)
    ;(localPicker!.vm as any).$.setupState.pickLocal(localRows.find((item) => item.key === rows[0].key))
    await flushPromises()
    expect(rows[1].coPlateTargetRowKey).toBe(rows[0].key)

    await state.submitCreate()
    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    const command = JSON.parse(String((api.createProductArchive.mock.calls[0][0] as FormData).get('command')))
    expect(command.styles[0]).toMatchObject({ coPlateStyleId: 4 })
    expect(command.styles[1]).toMatchObject({ coPlateRowIndex: 0 })
    expect(command.styles[1].coPlateStyleId).toBeUndefined()
    wrapper.unmount()
  })

  it('编辑菲林规范可从色版库挑选、批量上传图片并只保存草稿', async () => {
    const { wrapper, state } = await page()
    await state.openEditSpec()
    await flushPromises()
    const editDialog = wrapper.find('[aria-label="编辑菲林规范"]')
    expect(editDialog.exists()).toBe(true)

    await button(editDialog, '从色版库挑选')!.trigger('click')
    await flushPromises()
    expect(api.styleLibrary).toHaveBeenLastCalledWith({ keyword: undefined, productId: 1, pageNum: 1, pageSize: 10 })
    const picker = wrapper.findComponent(FilmStylePickerDialog)
    await picker.find('.el-table__body input[type="checkbox"]').setValue(true)
    await button(picker, '加入表格')!.trigger('click')
    await flushPromises()
    expect(state.editForm.rows).toHaveLength(2)
    const added = state.editForm.rows.find((item: any) => item.name === '反印黑色')
    expect(added).toBeTruthy()
    expect(added.image).toBe(PATTERN)
    expect(added.styleId).toBeUndefined()

    const existing = state.editForm.rows.find((item: any) => item.name === '覆黑')
    await button(editDialog, '批量上传图片')!.trigger('click')
    await flushPromises()
    const batch = wrapper.findComponent(FilmBatchImagesDialog)
    const input = batch.find('input[type="file"]')
    Object.defineProperty(input.element, 'files', {
      value: [new File(['BATCH'], '批量.png', { type: 'image/png' })], configurable: true,
    })
    await input.trigger('change')
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushPromises()
    await vi.waitFor(() => expect(stateOf(batch).items.every((item: any) => item.image)).toBe(true))
    const select = batch.findAllComponents({ name: 'ElSelect' })[0]
    select.vm.$emit('update:modelValue', [existing.key])
    await flushPromises()
    expect(stateOf(batch).items[0].rowKeys).toEqual([existing.key])
    await button(batch, '应用到色版行')!.trigger('click')
    await flushPromises()
    expect(existing.image).toMatch(/^data:image\/png;base64,/)

    await button(editDialog, '保存草稿')!.trigger('click')
    await flushPromises()
    expect(api.saveDraft).toHaveBeenCalledTimes(1)
    expect(api.publishDraft).not.toHaveBeenCalled()
    const body = api.saveDraft.mock.calls[0][1] as FormData
    const command = JSON.parse(String(body.get('command')))
    expect(command.styles).toHaveLength(2)
    expect(command.styles[0]).toMatchObject({ styleId: 1, name: '覆黑', colorNo: '9001' })
    expect(command.styles[1]).not.toHaveProperty('styleId')
    expect(command.styles[1].name).toBe('反印黑色')
    expect(body.get('imageSlots')).toBe('[0,1]')
    wrapper.unmount()
  })
})
