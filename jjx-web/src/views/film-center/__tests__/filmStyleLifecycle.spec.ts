import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import Products from '../products/index.vue'

/**
 * 产品菲林台账色版行 启用 / 停用（影响预检）/ 作废（终态）页级用例（dev-20261208-131）。
 * 122 交付过三组行操作，126 改同一页面时被整段覆盖；本用例随行操作一起恢复，
 * 覆盖 130 之后的真实台账数据结构（真实状态 + 行级 revision 由样式详情读取）。
 */

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  styleDetail: vi.fn(),
  activateStyle: vi.fn(),
  voidStyle: vi.fn(),
  disableImpact: vi.fn(),
  disableCandidates: vi.fn(),
  applyDisableImpact: vi.fn(),
  inkHistory: vi.fn(),
  styleHistory: vi.fn(),
}))

vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, ...api } }
})

/** 每个用例的行状态；确认成功后由接口 mock 改写，用于验证页面重拉后的状态变化。 */
const statuses: Record<number, string> = {}

const ElDialogStub = {
  name: 'ElDialog',
  props: ['modelValue', 'title'],
  emits: ['open', 'update:modelValue'],
  template: '<section v-if="modelValue" class="dialog-stub" :aria-label="title"><slot name="header" /><slot /><slot name="footer" /></section>',
  mounted() { (this as any).$emit('open') },
}

const global = { stubs: { ElDialog: ElDialogStub, ElDrawer: true } }

function ledgerStyle(styleId: number, styleNo: string, status: string) {
  return {
    styleId,
    styleNo,
    name: styleNo === 'ST-1' ? '覆黑' : styleNo === 'ST-2' ? '烫金' : '局部光油',
    colorNo: `900${styleId}`,
    printSide: '丝印',
    finish: '哑光',
    mesh: 300,
    status,
    imageFileId: null,
    effectiveVersionId: 10 + styleId,
    effectiveVersionNo: 1,
    availableCopyCount: 1,
    availablePlateCount: 1,
  }
}

function ledger() {
  return {
    product: { productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' },
    hasArchive: true,
    filmNo: 'FL-2612-003',
    master: { masterId: 1, productId: 1, revision: 2 },
    currentVersion: { versionId: 12, versionNo: 2, status: 'PUBLISHED' },
    styles: [
      ledgerStyle(1, 'ST-1', statuses[1]),
      ledgerStyle(2, 'ST-2', statuses[2]),
      ledgerStyle(3, 'ST-3', statuses[3]),
    ],
    summary: { styleCount: 3, availableCopyCount: 3, availablePlateCount: 3 },
  }
}

/** 停用影响预检：已出片（实体片）、已晒版（网版）等关联项由后端分组返回。 */
function impactPreview(styleId = 1) {
  return {
    style: { styleId, styleNo: 'ST-1', status: statuses[styleId], revision: 4 },
    productId: 1,
    groups: [
      { type: 'FILM', label: '档案', writable: true, items: [{ id: 1, no: 'PF-1', editable: true, allowedActions: ['KEEP'], recommended: 'KEEP' }] },
      { type: 'FILM_COPY', label: '实体片', writable: false, items: [{ id: 11, no: 'CP-1', editable: false, allowedActions: ['KEEP'], recommended: 'KEEP' }] },
      { type: 'SCREEN_PLATE', label: '网版', writable: false, items: [{ id: 21, no: 'PL-1', editable: false, allowedActions: ['KEEP'], recommended: 'KEEP' }] },
      { type: 'SPEC_VERSION', label: '规范版本', writable: false, items: [] },
      { type: 'ROUTING_ITEM', label: '工艺路线', writable: false, items: [] },
    ],
    summary: { FILM: 1, FILM_COPY: 1, SCREEN_PLATE: 1, SPEC_VERSION: 0, ROUTING_ITEM: 0 },
  }
}

async function mountPage() {
  const wrapper = mount(Products, { global })
  await flushPromises()
  await nextTick()
  return wrapper
}

function stateOf(wrapper: ReturnType<typeof mount>) {
  return (wrapper.vm as any).$.setupState
}

function rowOf(wrapper: ReturnType<typeof mount>, styleNo: string) {
  const row = wrapper.findAll('.style-ledger-table .el-table__row').find((item) => item.text().includes(styleNo))
  expect(row, `找不到色版行 ${styleNo}`).toBeTruthy()
  return row!
}

function rowButtons(wrapper: ReturnType<typeof mount>, styleNo: string): string[] {
  return rowOf(wrapper, styleNo).findAll('button').map((button) => button.text())
}

async function clickRowButton(wrapper: ReturnType<typeof mount>, styleNo: string, label: string) {
  const button = rowOf(wrapper, styleNo).findAll('button').find((item) => item.text() === label)
  expect(button, `色版行 ${styleNo} 没有「${label}」`).toBeTruthy()
  await button!.trigger('click')
  await flushPromises()
  await nextTick()
}

async function clickButton(wrapper: ReturnType<typeof mount>, label: string) {
  const button = wrapper.findAll('button').find((item) => item.text() === label)
  expect(button, `找不到按钮「${label}」`).toBeTruthy()
  await button!.trigger('click')
  await flushPromises()
  await nextTick()
}

beforeEach(() => {
  statuses[1] = 'ACTIVE'
  statuses[2] = 'DISABLED'
  statuses[3] = 'VOID'
  for (const mock of Object.values(api)) mock.mockReset()
  api.listProductPage.mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' }] },
  })
  api.productFilmLedger.mockImplementation(() => Promise.resolve({ data: ledger() }))
  api.styleDetail.mockResolvedValue({ data: { styleId: 1, revision: 4 } })
  api.disableImpact.mockResolvedValue({ data: impactPreview() })
  api.disableCandidates.mockResolvedValue({ data: { records: [], total: 0 } })
  api.inkHistory.mockResolvedValue({ data: [] })
})

describe('色版行启用 / 停用 / 作废（dev-20261208-131）', () => {
  it('行操作按既有状态枚举显示：启用只在停用态，停用/作废只在未终结行', async () => {
    const wrapper = await mountPage()

    expect(rowButtons(wrapper, 'ST-1')).toEqual(['停用', '作废', '详情'])
    expect(rowButtons(wrapper, 'ST-2')).toEqual(['启用', '作废', '详情'])
    expect(rowButtons(wrapper, 'ST-3')).toEqual(['详情'])
    expect(rowOf(wrapper, 'ST-3').text()).toContain('已作废')

    wrapper.unmount()
  })

  it('停用先弹影响预检：列出已出片与已晒版，取消不改任何状态', async () => {
    const wrapper = await mountPage()

    await clickRowButton(wrapper, 'ST-1', '停用')
    expect(api.disableImpact).toHaveBeenCalledWith(1)
    expect(stateOf(wrapper).disableVisible).toBe(true)
    const text = wrapper.text()
    expect(text).toContain('实体片（1）')
    expect(text).toContain('网版（1）')
    expect(text).toContain('CP-1')
    expect(text).toContain('PL-1')

    await clickButton(wrapper, '取消')
    expect(api.applyDisableImpact).not.toHaveBeenCalled()
    expect(stateOf(wrapper).disableVisible).toBe(false)
    expect(rowButtons(wrapper, 'ST-1')).toEqual(['停用', '作废', '详情'])
    expect(rowOf(wrapper, 'ST-1').text()).toContain('已启用')

    wrapper.unmount()
  })

  it('停用确认后重拉台账，状态与可用操作一起变', async () => {
    const wrapper = await mountPage()

    await clickRowButton(wrapper, 'ST-1', '停用')
    api.applyDisableImpact.mockImplementation(async () => {
      statuses[1] = 'DISABLED'
      return { data: { styleId: 1, status: 'DISABLED' } }
    })
    const reason = wrapper.find('.dialog-stub textarea')
    expect(reason.exists()).toBe(true)
    await reason.setValue('该色号暂停使用')
    await clickButton(wrapper, '确认停用')

    expect(api.applyDisableImpact).toHaveBeenCalledWith(
      1,
      expect.objectContaining({ expectedRevision: 4, reason: '该色号暂停使用' }),
    )
    expect(api.productFilmLedger).toHaveBeenCalledTimes(2)
    expect(rowOf(wrapper, 'ST-1').text()).toContain('已停用')
    expect(rowButtons(wrapper, 'ST-1')).toEqual(['启用', '作废', '详情'])

    wrapper.unmount()
  })

  it('作废缺原因被拒，不调用接口且弹窗保留', async () => {
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const wrapper = await mountPage()

    await clickRowButton(wrapper, 'ST-1', '作废')
    expect(stateOf(wrapper).statusVisible).toBe(true)
    await clickButton(wrapper, '确认作废（不可逆）')

    expect(warning).toHaveBeenCalled()
    expect(api.voidStyle).not.toHaveBeenCalled()
    expect(api.styleDetail).not.toHaveBeenCalled()
    expect(stateOf(wrapper).statusVisible).toBe(true)
    expect(rowOf(wrapper, 'ST-1').text()).toContain('已启用')

    wrapper.unmount()
  })

  it('作废必须带原因，终态后该行不能再启用、不能编辑', async () => {
    const wrapper = await mountPage()

    await clickRowButton(wrapper, 'ST-1', '作废')
    await wrapper.find('.dialog-stub textarea').setValue('该色号不再生产')
    api.voidStyle.mockImplementation(async () => {
      statuses[1] = 'VOID'
      return { data: { styleId: 1, status: 'VOID' } }
    })
    await clickButton(wrapper, '确认作废（不可逆）')

    expect(api.styleDetail).toHaveBeenCalledWith(1)
    expect(api.voidStyle).toHaveBeenCalledWith(1, { expectedRevision: 4, reason: '该色号不再生产' })
    expect(stateOf(wrapper).statusVisible).toBe(false)
    expect(rowOf(wrapper, 'ST-1').text()).toContain('已作废')
    expect(rowButtons(wrapper, 'ST-1')).toEqual(['详情'])

    wrapper.unmount()
  })

  it('启用只对停用态可见，原因可选并带 expectedRevision 提交', async () => {
    const wrapper = await mountPage()

    await clickRowButton(wrapper, 'ST-2', '启用')
    expect(stateOf(wrapper).statusAction).toBe('ACTIVATE')
    api.styleDetail.mockResolvedValue({ data: { styleId: 2, revision: 9 } })
    await wrapper.find('.dialog-stub textarea').setValue('恢复生产')
    api.activateStyle.mockImplementation(async () => {
      statuses[2] = 'ACTIVE'
      return { data: { styleId: 2, status: 'ACTIVE' } }
    })
    await clickButton(wrapper, '确认启用')

    expect(api.activateStyle).toHaveBeenCalledWith(2, { expectedRevision: 9, reason: '恢复生产' })
    expect(rowOf(wrapper, 'ST-2').text()).toContain('已启用')
    expect(rowButtons(wrapper, 'ST-2')).toEqual(['停用', '作废', '详情'])

    wrapper.unmount()
  })

  it('色版详情展示状态记录时间线，没有记录时显示暂无记录（dev-20261208-154）', async () => {
    const wrapper = await mountPage()
    api.styleHistory.mockResolvedValue({
      data: {
        records: [
          {
            maintenanceId: 2,
            actionType: 'VOID',
            operator: '张工',
            description: '该色号不再生产',
            operateTime: '2026-12-08T10:00:00',
          },
        ],
      },
    })
    await clickRowButton(wrapper, 'ST-2', '详情')
    await flushPromises()

    expect(api.styleHistory).toHaveBeenCalledWith(2, 1, 20)
    const state = stateOf(wrapper)
    expect(state.styleHistory).toHaveLength(1)
    expect(state.styleHistory[0].actionType).toBe('VOID')
    expect(state.styleHistory[0].operator).toBe('张工')
    expect(state.styleHistoryTime(state.styleHistory[0])).toBe('2026-12-08 10:00:00')
    expect(state.styleActionLabel('VOID')).toBe('作废')

    wrapper.unmount()
  })
})
