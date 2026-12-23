vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: vi.fn().mockResolvedValue({ data: [] }) } }))
import { flushPromises, mount } from '@vue/test-utils'
import { ElMessage } from 'element-plus'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Products from '../products/index.vue'
import { ElMessageBox } from 'element-plus'
import { createPinia } from 'pinia'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  ensureDraft: vi.fn(),
  saveDraft: vi.fn(),
  publishDraft: vi.fn(),
  discardDraft: vi.fn(),
  versions: vi.fn(),
  versionDetail: vi.fn(),
  publishPrecheck: vi.fn(),
}))
vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmVersionApi: { ...actual.filmVersionApi, versions: api.versions, detail: api.versionDetail, publishPrecheck: api.publishPrecheck },
    filmModelApi: {
      ...actual.filmModelApi,
      productFilmLedger: api.productFilmLedger,
      ensureDraft: api.ensureDraft,
      saveDraft: api.saveDraft,
      publishDraft: api.publishDraft,
      discardDraft: api.discardDraft,
      inkHistory: vi.fn().mockResolvedValue({ data: [] }),
      archivedProductIds: vi.fn().mockResolvedValue({ data: [] }),
    },
  }
})

const global = {
  stubs: {
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>',
    },
    ElDrawer: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /></section>' },
    ElDialog: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /></section>' },
  },
}

function styleRow(styleId: number, styleNo: string, versionNo: number, status = 'ACTIVE') {
  return {
    styleId, styleNo, name: styleNo === 'ST-1' ? '覆黑' : '烫金', colorNo: styleNo === 'ST-1' ? '9001' : '9002',
    printSide: '丝印', finish: '哑光', mesh: 300, status, imageFileId: null,
    effectiveVersionId: 10 + versionNo, effectiveVersionNo: versionNo, availableCopyCount: 0, availablePlateCount: 0,
  }
}

function ledger(hasDraft = false) {
  return {
    product: { productId: 1, productCode: 'P-1', productName: '抽屉盒' },
    hasArchive: true, filmNo: 'FL-1', master: { masterId: 1, revision: 4 },
    currentVersion: { versionId: 10, versionNo: 1, status: 'PUBLISHED' },
    draftVersion: hasDraft ? { versionId: 11, versionNo: 2, revision: 0, styleCount: 2 } : null,
    styles: [styleRow(1, 'ST-1', 1), styleRow(2, 'ST-2', 1)],
    summary: { styleCount: 2, availableCopyCount: 0, availablePlateCount: 0 },
  }
}

function draftData(revision = 0) {
  return {
    versionId: 11, versionNo: 2, revision, status: 'DRAFT', filmName: '抽屉盒菲林', designFileId: null,
    styles: [
      { styleId: 1, styleNo: 'ST-1', name: '覆黑', colorNo: '9001', inkNo: null, printSide: '丝印', finish: '哑光', mesh: 300, imageFileId: null },
      { styleId: 3, styleNo: 'ST-3', name: '压纹', colorNo: '9010', inkNo: null, printSide: '丝印', finish: '哑光', mesh: 300, imageFileId: 9001 },
    ],
    styleCount: 2,
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  api.listProductPage.mockResolvedValue({ data: { records: [{ productId: 1, productCode: 'P-1', productName: '抽屉盒' }] } })
  api.productFilmLedger.mockResolvedValue({ data: ledger(false) })
  api.ensureDraft.mockResolvedValue({ data: draftData() })
  api.saveDraft.mockResolvedValue({ data: draftData(1) })
  api.publishDraft.mockResolvedValue({ data: { versionNo: 2, changedRowCount: 2, styleCount: 2 } })
  api.discardDraft.mockResolvedValue({ data: { versionId: 11 } })
  api.publishPrecheck.mockReset().mockResolvedValue({ data: { publishable: false, blockers: ['测试未启用'], revision: 0, summary: {} } })
  api.versions.mockResolvedValue({ data: { records: [
    { versionId: 10, versionNo: 1, status: 'PUBLISHED', styleCount: 2, publishedTime: '2026-12-08 10:00:00' },
    { versionId: 11, versionNo: 2, status: 'DRAFT', styleCount: 2, publishedTime: null, updateTime: '2026-12-08 11:00:00' },
  ] } })
  api.versionDetail.mockResolvedValue({ data: { versionId: 10, versionNo: 1, status: 'PUBLISHED', content: { styles: [
    { styleNo: 'ST-1', name: '覆黑', colorNo: '9001' }, { styleNo: 'ST-2', name: '烫金', colorNo: '9002' },
  ] } } })
})

async function page() {
  const wrapper = mount(Products as never, { global: { ...global, plugins: [createPinia()] } })
  await flushPromises()
  const state = (wrapper.vm as any).$.setupState
  return { wrapper, state }
}

function button(wrapper: any, label: string) {
  return wrapper.findAll('button').find((item: any) => item.text() === label)
}

describe('规范编辑：攒着改，定版才发版（dev-20261208-137）', () => {
  it('行上不再出现发起变更，头卡显示当前生效版本时间', async () => {
    const { wrapper } = await page()
    expect(wrapper.text()).toContain('发布时间 2026-12-08 10:00:00')
    expect(wrapper.text()).not.toContain('菲林规范草稿（未发布）')
    expect(wrapper.findAll('.style-ledger-table button').map((item: any) => item.text())).not.toContain('发起变更')
    expect(button(wrapper, '编辑菲林规范')).toBeTruthy()
    expect(wrapper.find('.version-select').exists()).toBe(true)
    wrapper.unmount()
  })

  it('编辑规范打开草稿，保存只写草稿，定版才发版', async () => {
    const { wrapper, state } = await page()
    await button(wrapper, '编辑菲林规范').trigger('click')
    await flushPromises()

    expect(api.ensureDraft).toHaveBeenCalledWith(1)
    expect(state.editVisible).toBe(true)
    expect(state.editForm.rows).toHaveLength(2)
    expect(wrapper.text()).toContain('所有修改只写入菲林规范草稿')

    state.addEditRow()
    const added = state.editForm.rows[2]
    added.name = '局部光油'
    added.colorNo = '9011'
    added.image = 'data:image/png;base64,AAAA'
    await flushPromises()
    await button(wrapper, '保存草稿').trigger('click')
    await flushPromises()

    expect(api.saveDraft).toHaveBeenCalledTimes(1)
    const body = api.saveDraft.mock.calls[0][1] as FormData
    const command = JSON.parse(String(body.get('command')))
    expect(command.styles).toHaveLength(3)
    expect(command.expectedRevision).toBe(0)
    expect(body.get('imageSlots')).toBe('[2]')
    expect(api.publishDraft).not.toHaveBeenCalled()

    await button(wrapper, '定版发布').trigger('click')
    await flushPromises()
    expect(api.saveDraft).toHaveBeenCalledTimes(2)
    expect(api.publishDraft).toHaveBeenCalledWith(1, { expectedRevision: 1 })
    expect(state.editVisible).toBe(false)
    wrapper.unmount()
  })

  it('发布失败不重复弹提示；跳过作废行在成功文案中说明', async () => {
    const warning = vi.spyOn(ElMessage, 'warning')
    const success = vi.spyOn(ElMessage, 'success')
    const { wrapper, state } = await page()
    await button(wrapper, '编辑菲林规范').trigger('click')
    await flushPromises()

    api.publishDraft.mockRejectedValueOnce(Object.assign(new Error('已作废色版行不能发布：1'), { bizCode: 422 }))
    await button(wrapper, '定版发布').trigger('click')
    await flushPromises()
    expect(warning).not.toHaveBeenCalled()
    expect(state.editVisible).toBe(true)

    api.publishDraft.mockResolvedValueOnce({ data: { versionNo: 2, changedRowCount: 1, skippedVoidCount: 2 } })
    await button(wrapper, '定版发布').trigger('click')
    await flushPromises()
    expect(success).toHaveBeenCalledWith(expect.stringContaining('已跳过 2 行已作废色版'))
    expect(state.editVisible).toBe(false)

    warning.mockRestore()
    success.mockRestore()
    wrapper.unmount()
  })

  it('定版后提示受影响路线清单，不自动改历史路线', async () => {
    const alert = vi.spyOn(ElMessageBox, 'alert').mockResolvedValue('confirm' as any)
    api.publishDraft.mockResolvedValue({ data: {
      versionNo: 2, changedRowCount: 1, affectedRoutes: [
        { routingId: 100, routingCode: 'RT100', routingName: '待审路线', approveStatus: 2 },
      ],
    } })
    const { wrapper } = await page()
    await button(wrapper, '编辑菲林规范').trigger('click')
    await flushPromises()
    await button(wrapper, '定版发布').trigger('click')
    await flushPromises()

    expect(alert).toHaveBeenCalledTimes(1)
    expect(String(alert.mock.calls[0][0])).toContain('RT100')
    expect(String(alert.mock.calls[0][0])).toContain('历史快照不变')
    wrapper.unmount()
  })

  it('有草稿时版本选择器列出草稿，选择后只读展示与最近保存时间', async () => {
    api.productFilmLedger.mockResolvedValue({ data: ledger(true) })
    api.versionDetail.mockImplementation((_productId: number, versionId: number) => Promise.resolve({ data: {
      version: { versionId, versionNo: versionId === 11 ? 2 : 1, status: versionId === 11 ? 'DRAFT' : 'PUBLISHED' },
      content: { styles: [{ styleId: 1, styleNo: 'ST-1', name: '覆黑', colorNo: '9001' }] },
    } }))
    const { wrapper, state } = await page()
    expect(api.versions).toHaveBeenCalledWith(1, { pageNum: 1, pageSize: 100 })
    expect(state.versionOptions.map((option: any) => option.label)).toEqual(['V1（当前生效）', '草稿（未发布）'])

    state.selectedVersionId = 11
    await state.onVersionChange()
    await flushPromises()
    expect(api.versionDetail).toHaveBeenCalledWith(1, 11)
    expect(wrapper.text()).toContain('菲林规范草稿（只读）')
    expect(wrapper.text()).toContain('未发布 · 最近保存 2026-12-08 11:00:00')
    expect(wrapper.text()).toContain('覆黑')
    expect(wrapper.findAll('.style-ledger-table button').length).toBe(0)
    wrapper.unmount()
  })
})

function freeDraftRow(styleId = 9) {
  return {
    styleId, styleNo: 'ST-9', name: '路线草稿', colorNo: 'C9', inkNo: null,
    printSide: '丝印', printOptions: '{"direction":"反印","tags":["遮光"]}', finish: '路线备注', mesh: 250,
    status: 'DRAFT', imageFileId: null,
    effectiveVersionId: null, effectiveVersionNo: null, availableCopyCount: 0, availablePlateCount: 0,
  }
}

it('游离草稿色版在色版明细显示草稿状态，编辑规范时带入可保存列表', async () => {
  const data = ledger(false)
  data.styles.push(freeDraftRow())
  api.productFilmLedger.mockResolvedValue({ data })
  const { wrapper, state } = await page()

  expect(wrapper.text()).toContain('ST-9')
  expect(wrapper.text()).not.toContain('未入版本')
  expect(wrapper.text()).toContain('路线备注')
  const rows = wrapper.findAll('.style-ledger-table .el-table__row')
  expect(rows).toHaveLength(3)

  await button(wrapper, '编辑菲林规范')!.trigger('click')
  await flushPromises()
  expect(state.editForm.rows).toHaveLength(3)
  const added = state.editForm.rows.find((row: any) => String(row.styleId) === '9')
  expect(added).toBeTruthy()
  expect(added.name).toBe('路线草稿')
  expect(added.printOptions).toBe('{"direction":"反印","tags":["遮光"]}')
  expect(added.surface).toBe('路线备注')
  expect(added.mesh).toBe(250)

  added.image = 'data:image/png;base64,AAAA'
  await state.persistDraft()
  const body = api.saveDraft.mock.calls.at(-1)![1] as FormData
  const command = JSON.parse(String(body.get('command')))
  const sent = command.styles.find((row: any) => Number(row.styleId) === 9)
  expect(sent).toMatchObject({ styleId: 9, name: '路线草稿', colorNo: 'C9', printSide: '丝印' })
  wrapper.unmount()
})

it('无菲林档案的产品也显示游离草稿行并提示先建档', async () => {
  api.productFilmLedger.mockResolvedValue({
    data: {
      product: { productId: 1, productCode: 'P-1', productName: '抽屉盒' },
      hasArchive: false, filmNo: null, master: null, currentVersion: null, draftVersion: null,
      styles: [freeDraftRow()],
      summary: { styleCount: 1, availableCopyCount: 0, availablePlateCount: 0 },
    },
  })
  const { wrapper } = await page()
  expect(wrapper.text()).toContain('还没有菲林规范')
  expect(wrapper.text()).toContain('以下草稿色版行尚未入版本')
  expect(wrapper.text()).toContain('未建档')
  expect(wrapper.text()).toContain('ST-9')
  expect(wrapper.findAll('.style-ledger-table .el-table__row')).toHaveLength(1)
  expect(button(wrapper, '新建菲林规范')).toBeTruthy()
  expect(button(wrapper, '编辑菲林规范')).toBeFalsy()
  wrapper.unmount()
})

it('编辑草稿的独立印刷要求回显并随保存提交，复制行保留要求和备注', async () => {
  const options = '{"direction":"反印","tags":["打底","遮光"]}'
  const data = draftData()
  Object.assign(data.styles[0], { printOptions: options, finish: '特殊套位' })
  api.ensureDraft.mockResolvedValue({ data })
  const { wrapper, state } = await page()
  await state.openEditSpec()
  expect(state.editForm.rows[0].printOptions).toBe(options)
  state.copyEditRow(state.editForm.rows[0])
  expect(state.editForm.rows.at(-1).printOptions).toBe(options)
  expect(state.editForm.rows.at(-1).surface).toBe('特殊套位')
  state.editForm.rows.pop()
  await state.persistDraft()
  const body = api.saveDraft.mock.calls.at(-1)![1] as FormData
  const command = JSON.parse(body.get('command') as string)
  expect(command.styles[0]).toMatchObject({ printSide: '丝印', printOptions: options, finish: '特殊套位' })
  wrapper.unmount()
})
