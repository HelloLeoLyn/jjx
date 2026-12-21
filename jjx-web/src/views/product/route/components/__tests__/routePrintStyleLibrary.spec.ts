/**
 * 卡 dev-20261217-011：工艺路线印刷 tab 复用菲林色版行字段。
 *
 * 覆盖：
 * 1）从色版库挑选（FilmStylePickerDialog）按本产品解析生效版本，自动带出名称/色号/印刷方式/
 *    印法工艺要求/目数/备注/生效版本并写 filmStyleJson 绑定；非本产品行跳过；
 * 2）手工新增行的字段齐全、色号走 ColorCodePicker（不开放手工自由文本），无菲林样式也能先录；
 * 3）保留面板/上线/下线/未分类四个结构 tab、子集内拖拽排序、人工/机器工时。
 *
 * 运行（带内存笼子，禁止裸跑）：
 *   cd /home/administrator/jjx/jjx-web
 *   flock /tmp/jjx-build.lock systemd-run --user --scope -p MemoryMax=1G -p MemorySwapMax=0 -- timeout 180 \
 *     npx vitest run src/views/product/route/components/__tests__/routePrintStyleLibrary.spec.ts --maxWorkers=1
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick, defineComponent } from 'vue'
import RouteItemIconEditor from '../RouteItemIconEditor.vue'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import FilmPrintDescriptionDialog from '@/views/film-center/components/FilmPrintDescriptionDialog.vue'
import FilmStylePickerDialog from '@/views/film-center/components/FilmStylePickerDialog.vue'
import type { FilmStyleLibraryRow } from '@/api/product/film'

const api = vi.hoisted(() => ({
  routeFilmStyles: vi.fn(),
  styleLibrary: vi.fn(),
  styleDetail: vi.fn(),
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmModelApi: {
      ...actual.filmModelApi,
      routeFilmStyles: api.routeFilmStyles,
      styleLibrary: api.styleLibrary,
      styleDetail: api.styleDetail,
    },
  }
})
vi.mock('@/api/engineering/colorSample', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/engineering/colorSample')>()
  return {
    ...actual,
    colorSampleApi: { list: vi.fn().mockResolvedValue({ data: [] }) },
  }
})
const productApiMock = vi.hoisted(() => ({
  info: vi.fn(),
  search: vi.fn(),
}))
vi.mock('@/api/product', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product')>()
  return {
    ...actual,
    productApi: { ...actual.productApi, info: productApiMock.info, search: productApiMock.search },
  }
})

const sortable = vi.hoisted(() => ({ options: null as any }))
vi.mock('sortablejs', () => ({
  default: {
    create: vi.fn((_el: HTMLElement, options: any) => {
      sortable.options = options
      return { destroy: vi.fn() }
    }),
  },
}))

const STYLE_RECORD = {
  styleId: 20,
  styleNo: 'ST-20',
  name: '反印黑色',
  colorNo: '9001',
  printSide: '丝印',
  printOptions: '{"direction":"反印","tags":["遮光"]}',
  finish: '哑光',
  mesh: 300,
  status: 'ACTIVE',
  filmId: 10,
  filmNo: 'FL10',
  filmName: '设计档案',
  designFileId: 5,
  effectiveVersionId: 101,
  effectiveVersionNo: 2,
}

const LIBRARY_ROW: FilmStyleLibraryRow = {
  styleId: 20,
  styleNo: 'ST-20',
  name: '反印黑色',
  colorNo: '9001',
  printSide: '丝印',
  printOptions: '{"direction":"反印","tags":["遮光"]}',
  finish: '哑光',
  mesh: 300,
  status: 'ACTIVE',
  productId: 1,
  productCode: 'P1',
  productName: '产品1',
  effectiveVersionId: 101,
  effectiveVersionNo: 2,
  filmId: 10,
  filmNo: 'FL10',
}

const GLOBAL = {
  stubs: {
    SvgIcon: true,
    RouteRemarkAutocomplete: true,
    EngineeringRoutingItem: true,
    ProcessOperation: true,
    StyleLoadDialog: true,
    StyleFormDialog: true,
    PrintPlateDetails: defineComponent({
      setup(_, { expose }) {
        expose({ open: vi.fn() })
        return {}
      },
      template: '<div />',
    }),
  },
}

function mountEditor(productId?: number) {
  return mount(RouteItemIconEditor, {
    props: { modelValue: [], standardProcesses: [], productId },
    global: { ...GLOBAL, plugins: [createPinia()] },
  })
}

function stateOf(wrapper: ReturnType<typeof mountEditor>): any {
  return (wrapper.vm as any).$.setupState
}

async function openPrintTab(wrapper: ReturnType<typeof mountEditor>) {
  const printTab = wrapper.findAll('.el-tabs__item').find((tab) => tab.text().includes('印刷'))
  expect(printTab).toBeTruthy()
  await printTab!.trigger('click')
  await nextTick()
  await flushPromises()
}

let wrapper: ReturnType<typeof mountEditor> | null = null
beforeEach(() => {
  vi.clearAllMocks()
  sortable.options = null
  productApiMock.info.mockResolvedValue({
    code: 200,
    data: { productId: 1, productCode: 'P1', productName: '产品1' },
  })
  productApiMock.search.mockResolvedValue({ code: 200, data: [] })
  api.styleDetail.mockResolvedValue({ data: { imageFileId: null } })
  api.routeFilmStyles.mockResolvedValue({ data: { records: [STYLE_RECORD] } })
  api.styleLibrary.mockResolvedValue({
    data: { records: [LIBRARY_ROW], total: 1, pageNum: 1, pageSize: 10 },
  })
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
})

describe('印刷行色版库挑选与手工字段（dev-20261217-011）', () => {
  it('从色版库挑选自动带出菲林字段/生效版本并绑定，非本产品行跳过', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const button = wrapper.findAll('button').find((item) => item.text() === '从产品色版添加')
    expect(button).toBeTruthy()
    await button!.trigger('click')
    await flushPromises()
    await nextTick()
    const picker = wrapper.findComponent(FilmStylePickerDialog)
    expect(picker.exists()).toBe(true)
    expect(picker.props('modelValue')).toBe(true)
    // 工艺路线入口默认按当前机种查询，不再先跨产品列出再跳过。
    expect(picker.props('productId')).toBe(1)
    expect(api.styleLibrary).toHaveBeenCalledWith(
      expect.objectContaining({ productId: 1, pageNum: 1, pageSize: 10 })
    )

    const otherProduct: FilmStyleLibraryRow = {
      ...LIBRARY_ROW,
      styleId: 21,
      styleNo: 'ST-21',
      productId: 2,
    }
    picker.vm.$emit('pick', [LIBRARY_ROW, otherProduct])
    await flushPromises()
    await nextTick()
    await flushPromises()

    expect(api.routeFilmStyles).toHaveBeenCalledWith(
      expect.objectContaining({ productId: 1, pageNum: 1, pageSize: 200 })
    )
    const state = stateOf(wrapper)
    expect(state.printRows).toHaveLength(1)
    const row = state.printRows[0]
    expect(row.processName).toBe('反印黑色')
    expect(row.filmId).toBe(10)
    expect(row.remark).toBe('哑光')
    expect(JSON.parse(row.filmStyleJson)).toMatchObject({
      model: 'FILM',
      filmId: 10,
      styles: [{ styleId: 20, styleNo: 'ST-20', colorNo: '9001' }],
    })
    const requirements = JSON.parse(row.printRequirements)
    expect(requirements.styles).toEqual([{ styleId: 20, styleNo: 'ST-20', inkColor: '9001' }])
    expect(requirements).toMatchObject({ meshMin: 300, meshMax: 300 })
    expect(JSON.parse(row.customProcessParams)).toMatchObject({
      printName: '反印黑色',
      colorNo: '9001',
      printMethod: '丝印',
      printOptions: '{"direction":"反印","tags":["遮光"]}',
      mesh: 300,
      effectiveVersionNo: 2,
      styleSource: 'STYLE_LIBRARY',
    })

    // 来源标记与只读：带出字段不再允许在路线侧改写。
    expect(wrapper.text()).toContain('来源：产品色版')
    expect(wrapper.text()).toContain('生效 V2')
    const color = wrapper.findAllComponents(ColorCodePicker)[0]
    expect(color.props('disabled')).toBe(true)
    state.openPrintDescription(state.printRows[0])
    await nextTick()
    expect(wrapper.findComponent(FilmPrintDescriptionDialog).props('disabled')).toBe(true)
  })

  it('手工新增行字段与菲林一致，色号用 ColorCodePicker 且不开放自由文本', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const add = wrapper.findAll('button').find((item) => item.text().includes('新增印刷工序'))!
    await add.trigger('click')
    await nextTick()
    await flushPromises()

    const state = stateOf(wrapper)
    expect(state.printRows).toHaveLength(1)
    const row = state.printRows[0]
    expect(row.filmId ?? null).toBeNull()
    expect(row.filmStyleJson ?? null).toBeNull()

    const labels = wrapper
      .findAllComponents({ name: 'ElTableColumn' })
      .map((column) => column.props('label'))
      .filter(Boolean)
    const printTable = wrapper.find('.compact-print-table')
    expect(printTable.findAll('thead th').map((th) => th.text())).toEqual([
      '顺序',
      '预览',
      '工序 / 色版',
      '印刷方向',
      '色号',
      '目数',
      '印刷说明',
      '操作',
    ])
    const color = wrapper.findAllComponents(ColorCodePicker)[0]
    expect(color).toBeTruthy()
    expect(color.props('allowManual')).toBeFalsy()
    expect(wrapper.find('input[placeholder="可手工录入"]').exists()).toBe(false)
    color.vm.$emit('update:modelValue', 'PANTONE 185C')
    await nextTick()
    expect(JSON.parse(row.customProcessParams).colorNo).toBe('PANTONE 185C')

    state.setPrintDirection(state.printRows[0], '正印')
    state.openPrintDescription(state.printRows[0])
    await nextTick()
    wrapper
      .findComponent(FilmPrintDescriptionDialog)
      .vm.$emit('save', {
        printMethod: '丝印',
        printOptions: JSON.stringify({ direction: '正印', tags: ['打底', '遮光'] }),
        note: '手工备注',
      })
    await nextTick()
    await flushPromises()
    const nameInput = wrapper.find('input[placeholder="如：丝印/移印/网印"]')
    await nameInput.setValue('手工丝印')
    await nameInput.trigger('change')
    await nextTick()
    expect(row.processName).toBe('手工丝印')
    expect(JSON.parse(row.customProcessParams).printName).toBe('手工丝印')

    const saved = (wrapper.vm as any).getItems()[0]
    expect(saved.majorCategory).toBe('PRINT')
    expect(saved.filmId ?? null).toBeNull()
    expect(JSON.parse(saved.customProcessParams)).toMatchObject({
      colorNo: 'PANTONE 185C',
      printName: '手工丝印',
    })
    expect(saved.remark).toBe('手工备注')
  })

  it('保留四个结构 tab、子集内拖拽排序与人工/机器工时', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const state = stateOf(wrapper)
    state.printActiveTab = 'PANEL'
    state.addPrintRow()
    state.addPrintRow()
    state.addPrintRow()
    state.printActiveTab = 'UP_LINE'
    state.addPrintRow()
    state.printRows[0].processName = 'A'
    state.printRows[1].processName = 'B'
    state.printRows[2].processName = 'C'
    state.printRows[3].processName = 'D'
    state.printRows[0].customLaborHours = 1.25
    state.printRows[0].customMachineHours = 2.5
    state.printActiveTab = 'PANEL'
    await nextTick()
    await flushPromises()

    const innerTabs = wrapper.findAll('.print-area .el-tabs__item').map((tab) => tab.text())
    expect(innerTabs.some((label) => label.startsWith('面板（'))).toBe(true)
    expect(innerTabs.some((label) => label.startsWith('上线（'))).toBe(true)
    expect(innerTabs.some((label) => label.startsWith('下线（'))).toBe(true)
    expect(innerTabs.some((label) => label.startsWith('未分类（'))).toBe(true)
    expect(wrapper.findAll('.print-drag-handle').length).toBeGreaterThan(0)

    // 印刷表格初始化后，拖拽只改当前结构子集，其它分类的槽位不变。
    if (!sortable.options) state.initPrintSortable('PANEL')
    expect(sortable.options).toBeTruthy()
    sortable.options.onEnd({ oldIndex: 2, newIndex: 0 })
    await nextTick()
    expect(state.printRows.map((row: any) => row.processName)).toEqual(['C', 'A', 'B', 'D'])
    expect(state.printRows.map((row: any) => row.processCategory)).toEqual([
      'PANEL',
      'PANEL',
      'PANEL',
      'UP_LINE',
    ])

    const saved = (wrapper.vm as any).getItems()
    const row = saved.find((item: any) => item.processName === 'A')
    expect(row.customLaborHours).toBe(1.25)
    expect(row.customMachineHours).toBe(2.5)
  })
  it('说明和工时编辑取消不改行，确定只回填当前行，原有固定要求入口保留', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const state = stateOf(wrapper)
    state.addPrintRow()
    state.addPrintRow()
    await nextTick()
    const first = state.printRows[0],
      second = state.printRows[1]
    first.processName = '第一道'
    first.remark = '原备注'
    first.customLaborHours = 1
    state.openPrintEdit(first)
    state.printEditDraft.customLaborHours = 9
    state.printEditDraft.remark = '取消的修改'
    state.printEditVisible = false
    expect(first.customLaborHours).toBe(1)
    expect(first.remark).toBe('原备注')
    state.openPrintEdit(first)
    state.printEditDraft.customLaborHours = 2
    state.printEditDraft.customMachineHours = 3
    state.printEditDraft.remark = '新备注'
    state.savePrintEdit()
    expect(first).toMatchObject({ customLaborHours: 2, customMachineHours: 3, remark: '新备注' })
    expect(second.customLaborHours).toBe(0)
    state.openPrintDescription(first)
    await nextTick()
    const description = wrapper.findComponent(FilmPrintDescriptionDialog)
    expect(description.props('title')).toContain('第一道')
    description.vm.$emit('save', {
      printMethod: '丝印',
      printOptions: '{"direction":"反印","tags":["遮光"]}',
      note: '本行说明',
    })
    await nextTick()
    expect(JSON.parse(first.customProcessParams)).toMatchObject({
      printMethod: '丝印',
      printOptions: '{"direction":"反印","tags":["遮光"]}',
    })
    expect(JSON.parse(second.customProcessParams).printMethod).toBe('')
    await state.openPrintDetails(first)
    expect(state.detailRow).toBe(first)
  })
  it('待处理项可以跨结构定位，工时只在编辑窗口内承接', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const state = stateOf(wrapper)
    state.printActiveTab = 'UP_LINE'
    state.addPrintRow()
    state.printRows[0].processName = '上线手工'
    state.printActiveTab = 'PANEL'
    await nextTick()
    expect(wrapper.text()).toContain('上线 · 第1道 上线手工')
    await state.focusPrintRow(state.printRows[0])
    await nextTick()
    expect(state.printActiveTab).toBe('UP_LINE')
    expect(wrapper.find('.print-focused-row').exists()).toBe(true)
    expect(
      wrapper
        .find('.compact-print-table')
        .findAll('thead th')
        .map((th) => th.text())
    ).not.toContain('人工工时(h)')
  })
})
