import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Products from '../products/index.vue'
import FilmStylePickerDialog from '../components/FilmStylePickerDialog.vue'
import FilmBatchImagesDialog from '../components/FilmBatchImagesDialog.vue'
import { FilmCenterStyleStateEnum as StyleState } from '../enums'
import {
  applyFilmBatchImages, copyFilmStyleInput, createDemoFilm, filmCenterStore,
  productStyles, resetFilmDemoData, searchFilmStyleLibrary,
} from '../mock'
import type { FilmBatchImage, FilmDraftStyle } from '../mock'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({ listProductPage: vi.fn(), createProductArchive: vi.fn(), archivedProductIds: vi.fn(), productFilmLedger: vi.fn() }))
vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, createProductArchive: api.createProductArchive, archivedProductIds: api.archivedProductIds, productFilmLedger: api.productFilmLedger, inkHistory: vi.fn().mockResolvedValue({ data: [] }) } }
})
beforeEach(() => {
  resetFilmDemoData()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' }] },
  })
  api.createProductArchive.mockReset().mockResolvedValue({
    data: { filmNo: 'FL-2612-003', versionNo: 1, status: 'PUBLISHED' },
  })
  api.archivedProductIds.mockReset().mockResolvedValue({ data: [] })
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
  const wrapper = mount(Products, { global })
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

describe('色版库复制到产品表单', () => {
  it('按色版号、名称、色号和产品查找，只复制主数据/图案，不带来源版本或改写库', () => {
    const source = filmCenterStore.styles[0]
    const snapshot = JSON.stringify(filmCenterStore)
    expect(searchFilmStyleLibrary(source.styleNo.toLowerCase()).map((item) => item.id)).toContain(source.id)
    expect(searchFilmStyleLibrary(source.name).map((item) => item.id)).toContain(source.id)
    expect(searchFilmStyleLibrary(source.colorNo).map((item) => item.id)).toContain(source.id)
    expect(searchFilmStyleLibrary(source.productId).map((item) => item.id)).toContain(source.id)
    expect(searchFilmStyleLibrary('没有这个色版')).toHaveLength(0)
    const copied = copyFilmStyleInput(source.id)
    expect(copied.image).toBe(source.image)
    expect(copied).not.toHaveProperty('effectiveVersion')
    expect(copied).not.toHaveProperty('productId')
    copied.name = '本产品改名'
    expect(JSON.stringify(filmCenterStore)).toBe(snapshot)
  })

  it('关键字搜索、状态标签、已加入标记与防重复挑选在弹窗中生效', async () => {
    const { wrapper, state } = await page()
    const source = filmCenterStore.styles[0]
    filmCenterStore.styles[1].status = StyleState.DISABLED.value
    const before = filmCenterStore.styles.length
    await button(wrapper, '从色版库挑选').trigger('click')
    await flushPromises()
    let picker = wrapper.findComponent(FilmStylePickerDialog)
    expect(picker.text()).toContain('已停用')
    const disabled = picker.findAll('tr').find((row) => row.text().includes(filmCenterStore.styles[1].styleNo))!
    expect(disabled.find('input[type="checkbox"]').attributes('disabled')).toBeDefined()
    await picker.find('input[placeholder="色版号 / 名称 / 色号 / 产品"]').setValue(source.styleNo)
    await flushPromises()
    expect(picker.findAll('.el-table__row')).toHaveLength(1)
    await picker.find('.el-table__body input[type="checkbox"]').setValue(true)
    await button(picker, '加入表格').trigger('click')
    expect(state.form.rows.filter((row: FilmDraftStyle) => row.styleId === source.id)).toHaveLength(1)
    expect(filmCenterStore.styles).toHaveLength(before)
    state.pickStyles([source.id, source.id])
    expect(state.form.rows.filter((row: FilmDraftStyle) => row.styleId === source.id)).toHaveLength(1)
    await button(wrapper, '从色版库挑选').trigger('click')
    await flushPromises()
    picker = wrapper.findComponent(FilmStylePickerDialog)
    const added = picker.findAll('tr').find((row) => row.text().includes(source.styleNo))!
    expect(added.text()).toContain('已加入')
    expect(added.find('input[type="checkbox"]').attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })

  it('提交只生成当前产品的独立色版行，来源保持不变；重复来源整单拒绝', () => {
    const source = filmCenterStore.styles[0]
    const sourceBefore = JSON.stringify(source)
    const copied = copyFilmStyleInput(source.id)
    const input = {
      productCode: 'P-2612-003', productName: '抽屉盒', category: '盒', filmName: '抽屉盒',
      designImage: 'mother', styleRows: [copied, copied],
    }
    const count = filmCenterStore.styles.length
    expect(() => createDemoFilm(input)).toThrow('同一来源色版不能重复加入')
    expect(filmCenterStore.styles).toHaveLength(count)
    createDemoFilm({ ...input, styleRows: [{ ...copied, name: '本产品色版' }] })
    const created = productStyles(input.productCode)
    expect(created).toHaveLength(1)
    expect(created[0].id).not.toBe(source.id)
    expect(created[0].image).toBe(source.image)
    expect(created[0].effectiveVersion).toBe(1)
    expect(JSON.stringify(source)).toBe(sourceBefore)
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
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushPromises()
    expect(stateOf(batch).items.every((item: FilmBatchImage) => item.image)).toBe(true)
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
