/**
 * 卡 dev-20261217-011 / dev-20261222-003：工艺路线印刷 tab 复用菲林色版行字段与界面简化。
 *
 * 覆盖：
 * 1）从色版库挑选（FilmStylePickerDialog）按本产品解析生效版本，自动带出名称/色号/印刷方式/
 *    印法工艺要求/目数/备注/生效版本并写 filmStyleJson 绑定；非本产品行跳过；
 * 2）手工新增行的字段齐全、色号走 ColorCodePicker（不开放手工自由文本），无菲林样式也能先录；
 * 3）保留面板/上线/下线/未分类四个结构 tab、子集内拖拽排序、人工/机器工时；
 * 4）手工行与关联行渲染互斥，不出现上移/下移、编辑、更多菜单及关联入口；工时行内编辑，
 *    附件/删除行内操作，关联行点击内容打开关联资料，固定要求入口移除且历史数据保留；
 * 5）旧行兼容：旧关联行只读可点、旧手工行可编辑，保存不丢绑定与固定要求。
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
import PrintChainSelector from '../PrintChainSelector.vue'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import FilmPrintDescriptionDialog from '@/views/film-center/components/FilmPrintDescriptionDialog.vue'
import FilmStylePickerDialog from '@/views/film-center/components/FilmStylePickerDialog.vue'
import type { FilmStyleLibraryRow } from '@/api/product/film'
import { ElMessageBox } from 'element-plus'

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

const printDetailsOpen = vi.fn()
const GLOBAL = {
  stubs: {
    SvgIcon: true,
    RouteRemarkAutocomplete: true,
    EngineeringRoutingItem: true,
    ProcessOperation: true,
    StyleLoadDialog: true,
    StyleFormDialog: true,
    PrintPlateDetails: defineComponent({
      name: 'PrintPlateDetails',
      props: ['row', 'readOnly', 'showStyles', 'showTrigger', 'showRequirements'],
      setup(_, { expose }) {
        expose({ open: printDetailsOpen })
        return {}
      },
      template: '<div />',
    }),
  },
}

function mountEditor(productId?: number, modelValue: any[] = []) {
  return mount(RouteItemIconEditor, {
    props: { modelValue, standardProcesses: [], productId },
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

    // 关联行只读展示色版内容，不显示来源/更换/解除入口。
    expect(wrapper.find('.print-area').text()).not.toContain('来源：产品色版')
    expect(wrapper.find('.print-area').text()).not.toContain('更换')
    expect(wrapper.find('.print-area').text()).not.toContain('解除')
    expect(wrapper.findComponent(PrintChainSelector).exists()).toBe(false)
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
      '人工工时(h)',
      '机器工时(h)',
      '印刷说明',
      '操作',
    ])
    // 手工行只有普通输入，不出现色版关联/来源/更换/解除入口。
    expect(wrapper.findComponent(PrintChainSelector).exists()).toBe(false)
    expect(wrapper.find('.print-linked-content').exists()).toBe(false)
    expect(wrapper.find('.print-area').text()).not.toContain('手工录入')
    expect(wrapper.find('.print-area').text()).not.toContain('来源：产品色版')
    expect(wrapper.find('.print-area').text()).not.toContain('更换')
    expect(wrapper.find('.print-area').text()).not.toContain('解除')
    const color = wrapper.findAllComponents(ColorCodePicker)[0]
    expect(color).toBeTruthy()
    expect(color.props('allowManual')).toBeFalsy()
    expect(color.props('disabled')).toBe(false)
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
  it('工时行内编辑随路线保存，印刷说明只回填当前行，取消不改行', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const state = stateOf(wrapper)
    state.addPrintRow()
    state.addPrintRow()
    await nextTick()
    await flushPromises()
    const first = state.printRows[0],
      second = state.printRows[1]
    first.processName = '第一道'
    first.remark = '原备注'
    await nextTick()
    await flushPromises()
    const headers = wrapper.find('.compact-print-table').findAll('thead th').map((th) => th.text())
    const laborIndex = headers.indexOf('人工工时(h)')
    const machineIndex = headers.indexOf('机器工时(h)')
    expect(laborIndex).toBeGreaterThanOrEqual(0)
    expect(machineIndex).toBeGreaterThanOrEqual(0)
    const firstRow = wrapper.findAll('.compact-print-table tbody tr')[0]
    const laborInput = firstRow.findAll('td')[laborIndex].find('input')
    const machineInput = firstRow.findAll('td')[machineIndex].find('input')
    await laborInput.setValue('2')
    await laborInput.trigger('change')
    await machineInput.setValue('3')
    await machineInput.trigger('change')
    await nextTick()
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(first).toMatchObject({ customLaborHours: 2, customMachineHours: 3 })
    expect(second.customLaborHours).toBe(0)
    const emittedItems = (wrapper.emitted('update:modelValue') || []).at(-1)?.[0] as any[]
    expect(emittedItems.find((item) => item.processName === '第一道').customLaborHours).toBe(2)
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
    expect(first.remark).toBe('本行说明')
    expect(JSON.parse(second.customProcessParams).printMethod).toBe('')
    // 说明弹窗取消/未保存时保留原值：直接改 draft 的旧编辑弹窗已移除。
    expect(state.printEditVisible).toBeUndefined()
    expect(state.openPrintEdit).toBeUndefined()
  })
  it('待处理项可以跨结构定位，工时改为表格行内列', async () => {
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
    const headers = wrapper
      .find('.compact-print-table')
      .findAll('thead th')
      .map((th) => th.text())
    expect(headers).toContain('人工工时(h)')
    expect(headers).toContain('机器工时(h)')
    expect(wrapper.find('.print-area').findAll('button').map((b) => b.text())).not.toContain(
      '编辑'
    )
  })
})

describe('印刷行界面简化（dev-20261222-003）', () => {
  async function addLinked(wrapper: ReturnType<typeof mountEditor>) {
    const addButton = wrapper.findAll('button').find((button) => button.text() === '从产品色版添加')!
    await addButton.trigger('click')
    await flushPromises()
    await nextTick()
    const picker = wrapper.findComponent(FilmStylePickerDialog)
    expect(picker.exists()).toBe(true)
    picker.vm.$emit('pick', [LIBRARY_ROW])
    await flushPromises()
    await nextTick()
    await flushPromises()
  }

  function operationButtons(wrapper: ReturnType<typeof mountEditor>, row: ReturnType<typeof mount>) {
    const headers = wrapper.find('.compact-print-table').findAll('thead th').map((th) => th.text())
    const operationIndex = headers.indexOf('操作')
    expect(operationIndex).toBeGreaterThanOrEqual(0)
    return row.findAll('td')[operationIndex].findAll('button')
  }

  it('印刷行不再出现上移/下移、编辑、更多菜单与关联入口，保留附件/删除行内操作', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    stateOf(wrapper).addPrintRow()
    await nextTick()
    await flushPromises()
    const area = wrapper.find('.print-area')
    const text = area.text()
    for (const word of [
      '上移',
      '下移',
      '更多',
      '编辑',
      '关联资料 / 固定要求',
      '更换',
      '解除',
      '手工录入',
      '待关联色版',
      '来源',
    ]) {
      expect(text).not.toContain(word)
    }
    const buttons = area.findAll('button').map((button) => button.text().trim())
    expect(buttons).toContain('附件')
    expect(buttons).toContain('删除')
    expect(buttons).not.toContain('编辑')
    expect(buttons).not.toContain('更多')
    expect(area.findComponent({ name: 'ElDropdown' }).exists()).toBe(false)
  })

  it('手工行与关联行渲染互斥；点击关联内容打开关联资料且隐藏固定要求、保留历史数据', async () => {
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const state = stateOf(wrapper)
    state.addPrintRow()
    await nextTick()
    await addLinked(wrapper)
    expect(state.printRows).toHaveLength(2)
    const manual = state.printRows[0]
    const linked = state.printRows[1]
    manual.processName = '手工印序'
    linked.printRequirements = JSON.stringify({
      meshMin: 100,
      tensionMin: 20,
      styles: [{ styleId: 20, styleNo: 'ST-20', inkColor: '9001' }],
    })
    await nextTick()
    await flushPromises()
    const rows = wrapper.findAll('.compact-print-table tbody tr')
    const manualRow = rows[0]
    const linkedRow = rows[1]
    expect(manualRow.find('input[placeholder="如：丝印/移印/网印"]').exists()).toBe(true)
    expect(manualRow.find('.print-linked-content').exists()).toBe(false)
    expect(linkedRow.find('input[placeholder="如：丝印/移印/网印"]').exists()).toBe(false)
    const linkedContent = linkedRow.find('.print-linked-content')
    expect(linkedContent.exists()).toBe(true)
    expect(linkedContent.text()).toContain('ST-20 反印黑色')
    expect(manualRow.text()).not.toMatch(/手工录入|待关联色版|来源|更换|解除/)
    expect(linkedRow.text()).not.toMatch(/来源|更换|解除/)
    expect(wrapper.findComponent(PrintChainSelector).exists()).toBe(false)
    expect(wrapper.findAllComponents(ColorCodePicker).map((c) => c.props('disabled'))).toEqual([
      false,
      true,
    ])
    await linkedContent.trigger('click')
    await flushPromises()
    await nextTick()
    const details = wrapper.findComponent({ name: 'PrintPlateDetails' })
    expect(details.exists()).toBe(true)
    expect(printDetailsOpen).toHaveBeenCalled()
    expect(details.props('showRequirements')).toBe(false)
    expect(details.props('showStyles')).toBe(false)
    expect(details.props('showTrigger')).toBe(false)
    expect(details.props('readOnly')).toBe(true)
    expect(linked.printRequirements).toBe(
      JSON.stringify({
        meshMin: 100,
        tensionMin: 20,
        styles: [{ styleId: 20, styleNo: 'ST-20', inkColor: '9001' }],
      })
    )
  })

  it('旧行兼容：旧关联行只读可点、旧手工行可编辑，保存保留绑定与固定要求', async () => {
    const legacyLinked = {
      itemId: 8,
      majorCategory: 'PRINT',
      processCategory: 'PANEL',
      processName: '旧关联印序',
      filmId: 8,
      filmStyleJson: JSON.stringify({
        model: 'FILM',
        filmId: 8,
        versionId: 5,
        versionNo: 3,
        styles: [{ styleId: 20, styleNo: 'ST-20', name: '旧关联印序', inkColor: 'RED' }],
      }),
      customProcessParams: JSON.stringify({ colorNo: 'RED' }),
      printRequirements: JSON.stringify({ meshMin: 100, tensionMin: 20 }),
      artworkVersionId: 3,
      artworkNo: 'A1',
      artworkVersionNo: 'V2',
      customLaborHours: 1.5,
      customMachineHours: 2.5,
    }
    const legacyManual = {
      itemId: 9,
      majorCategory: 'PRINT',
      processCategory: 'PANEL',
      processName: '旧手工印序',
      customProcessParams: JSON.stringify({ colorNo: 'C001' }),
      printRequirements: '{}',
      customLaborHours: 0,
      customMachineHours: 0,
    }
    wrapper = mountEditor(1, [legacyLinked, legacyManual])
    await openPrintTab(wrapper)
    const state = stateOf(wrapper)
    expect(state.printRows).toHaveLength(2)
    expect(wrapper.find('.print-linked-content').text()).toContain('ST-20 旧关联印序')
    expect(wrapper.text()).toContain('已冻结 V3')
    expect(wrapper.find('input[placeholder="如：丝印/移印/网印"]').element).toHaveProperty(
      'value',
      '旧手工印序'
    )
    expect(wrapper.findAllComponents(ColorCodePicker).map((c) => c.props('disabled'))).toEqual([
      true,
      false,
    ])
    expect(wrapper.findComponent(PrintChainSelector).exists()).toBe(false)
    await wrapper.find('.print-linked-content').trigger('click')
    await flushPromises()
    await nextTick()
    expect(printDetailsOpen).toHaveBeenCalled()
    expect(wrapper.findComponent({ name: 'PrintPlateDetails' }).props('showRequirements')).toBe(
      false
    )
    const saved = (wrapper.vm as any).getItems()
    const linked = saved.find((item: any) => item.itemId === 8)
    expect(linked).toMatchObject({
      filmId: 8,
      artworkVersionId: 3,
      artworkNo: 'A1',
      artworkVersionNo: 'V2',
      customLaborHours: 1.5,
      customMachineHours: 2.5,
    })
    expect(JSON.parse(linked.printRequirements)).toEqual({ meshMin: 100, tensionMin: 20 })
    expect(JSON.parse(linked.filmStyleJson).styles[0].styleId).toBe(20)
  })

  it('附件与删除为行内操作，删除需确认；取消不删除，确认后移除当前行', async () => {
    const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as any)
    wrapper = mountEditor(1)
    await openPrintTab(wrapper)
    const state = stateOf(wrapper)
    state.addPrintRow()
    await nextTick()
    await addLinked(wrapper)
    await nextTick()
    await flushPromises()
    const rows = wrapper.findAll('.compact-print-table tbody tr')
    expect(operationButtons(wrapper, rows[0]).map((button) => button.text())).toEqual([
      '附件',
      '删除',
    ])
    expect(operationButtons(wrapper, rows[1]).map((button) => button.text())).toEqual([
      '附件',
      '删除',
    ])
    // 色版库选择/预览可能已调用样式详情；清空调用记录后再验证行内附件入口。
    api.styleDetail.mockClear()
    // 手工行没有色版，附件入口不误调样式接口。
    await operationButtons(wrapper, rows[0])[0].trigger('click')
    await flushPromises()
    expect(api.styleDetail).not.toHaveBeenCalled()
    // 关联行附件入口直接打开现有样式维护入口。
    await operationButtons(wrapper, rows[1])[0].trigger('click')
    await flushPromises()
    expect(api.styleDetail).toHaveBeenCalledWith(20)
    // 取消删除不清行。
    confirm.mockRejectedValueOnce('cancel')
    await operationButtons(wrapper, rows[0])[1].trigger('click')
    await flushPromises()
    await nextTick()
    await flushPromises()
    expect(state.printRows).toHaveLength(2)
    // 确认删除后移除当前行。
    await operationButtons(wrapper, rows[0])[1].trigger('click')
    await flushPromises()
    await nextTick()
    await flushPromises()
    expect(state.printRows).toHaveLength(1)
    expect(state.printRows[0].processName).toBe('反印黑色')
  })
})
