import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import Products from '../products/index.vue'
import FilmStylePickerDialog from '../components/FilmStylePickerDialog.vue'
import FilmBatchImagesDialog from '../components/FilmBatchImagesDialog.vue'
import { applyFilmBatchImages, resetFilmDemoData } from '../mock'
import type { FilmBatchImage, FilmDraftStyle } from '../mock'
import type { FilmStyleLibraryRow } from '@/api/product/film'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(), createProductArchive: vi.fn(), archivedProductIds: vi.fn(),
  productFilmLedger: vi.fn(), styleLibrary: vi.fn(), loadStyleImage: vi.fn(),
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
      archivedProductIds: api.archivedProductIds,
      productFilmLedger: api.productFilmLedger,
      styleLibrary: api.styleLibrary,
      inkHistory: vi.fn().mockResolvedValue({ data: [] }),
    },
  }
})

/** 真实色版库分页返回：色号/名称/图案/来源产品/真实状态/草稿改动，均来自后端读模型。 */
const LIBRARY: FilmStyleLibraryRow[] = [
  { styleId: 4, styleNo: 'ST-2612-0004', name: '反印黑色', colorNo: '9001', inkNo: 'INK-01',
    printSide: '反印', finish: '哑光', mesh: 300, status: 'ACTIVE', imageFileId: 8646,
    productId: 1, productCode: 'YL-001-MEOO', productName: 'YL001', draftChanged: false },
  { styleId: 5, styleNo: 'ST-2612-0005', name: '反印银色', colorNo: '9011', inkNo: '',
    printSide: '反印', finish: '亮光', mesh: 350, status: 'DISABLED', imageFileId: 8647,
    productId: 1, productCode: 'YL-001-MEOO', productName: 'YL001', draftChanged: true },
]
const PATTERN = 'data:image/png;base64,UEFUVEVSTg=='

beforeEach(() => {
  resetFilmDemoData()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' }] },
  })
  api.createProductArchive.mockReset().mockResolvedValue({
    data: { productId: 1, filmNo: 'FL-2612-003', versionNo: 1, status: 'PUBLISHED' },
  })
  api.archivedProductIds.mockReset().mockResolvedValue({ data: [] })
  api.styleLibrary.mockReset().mockResolvedValue({ data: { records: LIBRARY, total: 2, pageNum: 1, pageSize: 10 } })
  api.loadStyleImage.mockReset().mockResolvedValue(PATTERN)
  api.productFilmLedger.mockReset().mockResolvedValue({ data: {
    product: { productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' },
    hasArchive: false, master: null, currentVersion: null, draftVersion: null, styles: [],
    summary: { styleCount: 0, availableCopyCount: 0, availablePlateCount: 0 },
  } })
})
const global = { stubs: {
  AppDialog: {
    props: ['modelValue', 'title'],
    template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>',
  },
  ElDrawer: true,
} }
function stateOf(wrapper: any): any { return wrapper.vm.$.setupState }
async function page() {
  const wrapper = mount(Products, { global: { ...global, plugins: [createPinia()] } })
  const state = stateOf(wrapper)
  state.openCreate()
  await flushPromises()
  return { wrapper, state }
}
function button(wrapper: any, label: string) {
  const found = wrapper.findAll('button').find((item: any) => item.text() === label)
  expect(found).toBeTruthy()
  return found!
}
async function selectFiles(wrapper: any, names: string[]) {
  const input = wrapper.find('input[type="file"]')
  Object.defineProperty(input.element, 'files', {
    value: names.map((name) => new File([name], name, { type: 'image/png' })), configurable: true,
  })
  await input.trigger('change')
  await flushPromises()
}
function draft(key: number, image = ''): FilmDraftStyle {
  return { key, name: `色版${key}`, colorNo: '', printMethod: '丝印', surface: '', mesh: 300, image }
}
function image(key: number, rowKeys: number[], value = `image-${key}`): FilmBatchImage {
  return { key, name: `${key}.png`, image: value, rowKeys }
}

describe('色版库挑选读真实数据', () => {
  it('弹窗按关键字查跨产品接口，展示来源产品、真实状态、变更标记与已加入', async () => {
    const { wrapper, state } = await page()
    await button(wrapper, '从色版库挑选').trigger('click')
    await flushPromises()
    const picker = wrapper.findComponent(FilmStylePickerDialog)
    expect(api.styleLibrary).toHaveBeenCalledTimes(1)
    expect(api.styleLibrary).toHaveBeenLastCalledWith({ keyword: undefined, pageNum: 1, pageSize: 10 })
    // 来源产品、真实状态（启用/停用）与草稿改动派生（已生效/变更中）都来自接口字段
    expect(picker.text()).toContain('YL-001-MEOO')
    expect(picker.text()).toContain('已启用')
    expect(picker.text()).toContain('已停用')
    expect(picker.text()).toContain('已生效')
    expect(picker.text()).toContain('变更中')

    const rows = picker.findAll('tr')
    const disabled = rows.find((row) => row.text().includes('ST-2612-0005'))!
    expect(disabled.find('input[type="checkbox"]').attributes('disabled')).toBeDefined()
    const active = rows.find((row) => row.text().includes('ST-2612-0004'))!
    expect(active.find('input[type="checkbox"]').attributes('disabled')).toBeUndefined()

    await picker.find('input[placeholder="色版号 / 名称 / 色号 / 产品"]').setValue('反印银')
    await flushPromises()
    await button(picker, '搜索').trigger('click')
    await flushPromises()
    expect(api.styleLibrary).toHaveBeenLastCalledWith({ keyword: '反印银', pageNum: 1, pageSize: 10 })

    // 勾选后加入：行内是复制的主数据与图案，来源 styleId 不写进表单
    await picker.find('.el-table__body input[type="checkbox"]').setValue(true)
    await button(picker, '加入表格').trigger('click')
    await flushPromises()
    const added = state.form.rows.find((row: FilmDraftStyle) => row.name === '反印黑色')
    expect(added).toBeTruthy()
    expect(added.colorNo).toBe('9001')
    expect(added.inkNo).toBe('INK-01')
    expect(added.printMethod).toBe('反印')
    expect(added.surface).toBe('哑光')
    expect(added.mesh).toBe(300)
    expect(added.image).toBe(PATTERN)
    expect(added.styleId).toBeUndefined()
    expect(state.pickedStyleIds).toEqual([4])
    wrapper.unmount()
  })

  it('同一条不能重复挑：重复加入被忽略，已加入的行在弹窗里不能再勾选', async () => {
    const { wrapper, state } = await page()
    await state.pickStyles([LIBRARY[0], LIBRARY[0]])
    await flushPromises()
    expect(state.form.rows.filter((row: FilmDraftStyle) => row.name === '反印黑色')).toHaveLength(1)
    expect(state.pickedStyleIds).toEqual([4])

    await button(wrapper, '从色版库挑选').trigger('click')
    await flushPromises()
    const picker = wrapper.findComponent(FilmStylePickerDialog)
    const added = picker.findAll('tr').find((row) => row.text().includes('ST-2612-0004'))!
    expect(added.text()).toContain('已加入')
    expect(added.find('input[type="checkbox"]').attributes('disabled')).toBeDefined()

    await state.pickStyles([LIBRARY[0]])
    await flushPromises()
    expect(state.form.rows.filter((row: FilmDraftStyle) => row.name === '反印黑色')).toHaveLength(1)
    wrapper.unmount()
  })

  it('复制行按新建行提交：command 不带来源 styleId，图案走现有上传链路', async () => {
    const { wrapper, state } = await page()
    state.form.productCode = 'P-2612-003'
    state.onProductChange('P-2612-003')
    state.form.designImage = 'data:image/png;base64,AAAA'
    state.form.rows[0].name = '黑'
    state.form.rows[0].colorNo = '9001'
    state.form.rows[0].image = 'data:image/png;base64,AAAA'
    await state.pickStyles([LIBRARY[0]])
    await flushPromises()

    await state.submitCreate()
    await flushPromises()
    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    const body = api.createProductArchive.mock.calls[0][0] as FormData
    const command = JSON.parse(String(body.get('command')))
    expect(command.styles).toHaveLength(2)
    expect(command.styles.every((row: any) => !('styleId' in row) && !('sourceStyleId' in row))).toBe(true)
    expect(command.styles[1]).toMatchObject({
      name: '反印黑色', colorNo: '9001', inkNo: 'INK-01', printSide: '反印', finish: '哑光', mesh: 300,
    })
    expect(body.getAll('images')).toHaveLength(2)
    expect(body.get('imageSlots')).toBe('[0,1]')
    wrapper.unmount()
  })
})

describe('批量图片逐张按稳定行标识分配', () => {
  it('一图多行；移除前一行不偏移；改错归属恢复原图，保留手动换图', () => {
    const rows = [draft(10, '原图A'), draft(20, '原图B'), draft(30, '原图C')]
    let applied = applyFilmBatchImages(rows, [image(1, [20, 30])])
    expect(rows.map((row) => row.image)).toEqual(['原图A', 'image-1', 'image-1'])
    rows.splice(0, 1)
    rows[1].image = '手动换图C'
    applied = applyFilmBatchImages(rows, [image(1, [30])], applied)
    expect(rows.map((row) => row.image)).toEqual(['原图B', 'image-1'])
    applyFilmBatchImages(rows, [], applied)
    expect(rows.map((row) => row.image)).toEqual(['原图B', '手动换图C'])
  })

  it('重复归属、行已删除、图片未读完均整次拒绝，不留下部分绑定', () => {
    const rows = [draft(10, '原图A'), draft(20, '原图B')]
    expect(() => applyFilmBatchImages(rows, [image(1, [10]), image(2, [10])])).toThrow('只能分配一张')
    expect(() => applyFilmBatchImages(rows, [image(1, [10]), image(2, [99])])).toThrow('已删除')
    expect(() => applyFilmBatchImages(rows, [image(1, [10]), image(2, [20], '')])).toThrow('读取完成')
    expect(rows.map((row) => row.image)).toEqual(['原图A', '原图B'])
  })

  it('多选图片后逐张指定行；取消不写回，应用后可重开改错并正确建档', async () => {
    const { wrapper, state } = await page()
    state.form.productCode = 'P-2612-003'
    state.onProductChange('P-2612-003')
    state.form.designImage = 'data:image/png;base64,AAAA'
    state.form.rows[0].name = '黑'
    state.form.rows[0].colorNo = '9001'
    state.addStyleRow()
    state.form.rows[1].name = '红'
    state.form.rows[1].colorNo = '9002'
    const [keyA, keyB] = state.form.rows.map((row: FilmDraftStyle) => row.key)
    await button(wrapper, '批量上传图片').trigger('click')
    await flushPromises()
    let batch = wrapper.findComponent(FilmBatchImagesDialog)
    await selectFiles(batch, ['黑.png', '红.png'])
    await vi.waitFor(() => expect(stateOf(batch).items.every((item: FilmBatchImage) => item.image)).toBe(true))
    await flushPromises()
    expect(stateOf(batch).items).toHaveLength(2)
    expect(batch.text()).toContain('黑.png')
    let selects = batch.findAllComponents({ name: 'ElSelect' })
    selects[0].vm.$emit('update:modelValue', [keyB])
    selects[1].vm.$emit('update:modelValue', [keyA])
    await flushPromises()
    const [black, red] = stateOf(batch).items.map((item: FilmBatchImage) => item.image)
    await button(batch, '应用到色版行').trigger('click')
    expect(state.form.rows.map((row: FilmDraftStyle) => row.image)).toEqual([red, black])

    await button(wrapper, '批量上传图片').trigger('click')
    await flushPromises()
    batch = wrapper.findComponent(FilmBatchImagesDialog)
    selects = batch.findAllComponents({ name: 'ElSelect' })
    selects[0].vm.$emit('update:modelValue', [])
    selects[1].vm.$emit('update:modelValue', [])
    await button(batch, '取消').trigger('click')
    expect(state.form.rows.map((row: FilmDraftStyle) => row.image)).toEqual([red, black])

    await button(wrapper, '批量上传图片').trigger('click')
    await flushPromises()
    batch = wrapper.findComponent(FilmBatchImagesDialog)
    selects = batch.findAllComponents({ name: 'ElSelect' })
    selects[0].vm.$emit('update:modelValue', [])
    selects[1].vm.$emit('update:modelValue', [])
    await flushPromises()
    selects[0].vm.$emit('update:modelValue', [keyA])
    selects[1].vm.$emit('update:modelValue', [keyB])
    await button(batch, '应用到色版行').trigger('click')
    expect(state.form.rows.map((row: FilmDraftStyle) => row.image)).toEqual([black, red])
    await state.submitCreate()
    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    const body = api.createProductArchive.mock.calls[0][0] as FormData
    expect(JSON.parse(String(body.get('command'))).styles).toHaveLength(2)
    expect(body.getAll('images')).toHaveLength(2)
    expect(body.get('imageSlots')).toBe('[0,1]')
    wrapper.unmount()
  })
})
