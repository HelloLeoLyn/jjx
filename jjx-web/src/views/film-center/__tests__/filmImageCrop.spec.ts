import { DOMWrapper, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import CropDialog from '../components/FilmImageCropDialog.vue'
import Products from '../products/index.vue'
import FilmStyleImageActions from '../components/FilmStyleImageActions.vue'
import type { FilmCropResult } from '../components/filmImageCrop'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))
const api = vi.hoisted(() => ({ createProductArchive: vi.fn(), listProductPage: vi.fn(), inkHistory: vi.fn(), productFilmLedger: vi.fn(), archivedProductIds: vi.fn() }))
vi.mock('@/api/product', () => ({ listProductPage: api.listProductPage }))
vi.mock('@/api/product/film', () => ({ filmModelApi: { createProductArchive: api.createProductArchive, inkHistory: api.inkHistory, productFilmLedger: api.productFilmLedger, archivedProductIds: api.archivedProductIds } }))

const MOTHER = 'data:image/png;base64,TU9USEVS'
const loads: { source: string; complete: () => void; fail: () => void }[] = []
const drawImage = vi.fn()
const context = { drawImage, clearRect: vi.fn(), fillRect: vi.fn(), strokeRect: vi.fn(), fillStyle: '', strokeStyle: '', lineWidth: 0 }
const global = { stubs: {
  AppDialog: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
  ElDrawer: true,
} }

beforeEach(() => {
  vi.clearAllMocks()
  api.listProductPage.mockResolvedValue({ data: { records: [{ productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' }] } })
  api.inkHistory.mockResolvedValue({ data: [] })
  api.productFilmLedger.mockResolvedValue({ data: { product: { productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' }, hasArchive: false, styles: [], summary: { styleCount: 0, availableCopyCount: 0, availablePlateCount: 0 } } })
  api.archivedProductIds.mockResolvedValue({ data: [] })
  api.createProductArchive.mockResolvedValue({ data: { filmNo: 'FL-1', styleIds: [501, 502], imageFileIds: [601, 602] } })
  loads.length = 0
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(context as never)
  vi.spyOn(HTMLCanvasElement.prototype, 'toDataURL').mockImplementation(function (this: HTMLCanvasElement) {
    return `data:image/png;base64,${btoa(`CROP-${this.width}x${this.height}`)}`
  })
  vi.stubGlobal('Image', function () {
    const img = document.createElement('img')
    Object.defineProperty(img, 'naturalWidth', { value: 1000 })
    Object.defineProperty(img, 'naturalHeight', { value: 800 })
    let source = ''
    Object.defineProperty(img, 'src', {
      get: () => source,
      set: (value: string) => {
        source = value
        loads.push({ source: value, complete: () => img.dispatchEvent(new Event('load')), fail: () => img.dispatchEvent(new Event('error')) })
      },
    })
    return img
  })
})
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })

async function openCrop() {
  const wrapper = mount(CropDialog, { props: { modelValue: true, source: MOTHER, rowKey: 11, rowLabel: '覆黑' }, global })
  await flushPromises()
  loads.at(-1)!.complete()
  await flushPromises()
  return wrapper
}
function pointer(wrapper: any, type: string, x: number, y: number) {
  const canvas = wrapper.find('canvas').element as HTMLCanvasElement
  canvas.getBoundingClientRect = () => ({ left: 100, top: 50, width: 400, height: 320, right: 500, bottom: 370, x: 100, y: 50, toJSON: () => ({}) })
  canvas.dispatchEvent(new MouseEvent(type, { clientX: x, clientY: y, button: 0, bubbles: true, cancelable: true }))
}
async function select(wrapper: any) {
  pointer(wrapper, 'pointerdown', 140, 90)
  pointer(wrapper, 'pointermove', 300, 170)
  pointer(wrapper, 'pointerup', 300, 170)
  await flushPromises()
}
function button(wrapper: any, label: string) { return wrapper.findAll('button').find((item: any) => item.text() === label)! }
/** 图片菜单现在是 teleported 浮层：先点「图片」打开，再从 body 上取菜单项。 */
async function imageMenuItem(wrapper: any, label: string) {
  await button(wrapper, '图片').trigger('click')
  await vi.waitFor(() => expect(document.body.querySelectorAll('.image-menu-item')).toHaveLength(4))
  const items = Array.from(document.body.querySelectorAll('.image-menu-item')) as HTMLElement[]
  const target = items.find((item) => item.textContent?.trim() === label)
  expect(target).toBeTruthy()
  return new DOMWrapper(target as HTMLElement)
}

describe('母图canvas裁剪', () => {
  it('缩放画布的框选映射到原图像素，显示预览；确认携带固定行标识与新PNG数据', async () => {
    const wrapper = await openCrop()
    expect(button(wrapper, '确认裁剪到当前行').attributes('disabled')).toBeDefined()
    await select(wrapper)
    expect(wrapper.find('img[alt="当前裁剪区域预览"]').exists()).toBe(true)
    expect(wrapper.text()).toContain('400 × 200 像素')
    expect(wrapper.emitted('confirm')).toBeUndefined()
    await button(wrapper, '确认裁剪到当前行').trigger('click')
    const result = wrapper.emitted('confirm')![0][0] as FilmCropResult
    expect(result).toMatchObject({ rowKey: 11, source: MOTHER, rect: { x: 100, y: 100, width: 400, height: 200 } })
    expect(result.image).not.toBe(MOTHER)
    expect(atob(result.image.split(',')[1])).toBe('CROP-400x200')
    expect(drawImage.mock.calls.some((args) => args.length === 9 && args.slice(1).join(',') === '100,100,400,200,0,0,400,200')).toBe(true)
    expect(wrapper.props('source')).toBe(MOTHER)
    wrapper.unmount()
  })

  it('框内拖动可移动，四角可调整，超出画布时限制到母图边界', async () => {
    const wrapper = await openCrop()
    await select(wrapper)
    // 从选区中心向右下移动100原图像素。
    pointer(wrapper, 'pointerdown', 220, 130)
    pointer(wrapper, 'pointermove', 260, 170)
    pointer(wrapper, 'pointerup', 260, 170)
    // 拖动右下角到画布外，选区不能超出1000x800母图。
    pointer(wrapper, 'pointerdown', 340, 210)
    pointer(wrapper, 'pointermove', 800, 600)
    pointer(wrapper, 'pointerup', 800, 600)
    await button(wrapper, '确认裁剪到当前行').trigger('click')
    const result = wrapper.emitted('confirm')![0][0] as FilmCropResult
    expect(result.rect).toEqual({ x: 200, y: 200, width: 800, height: 600 })
    expect(wrapper.props('source')).toBe(MOTHER)
    wrapper.unmount()
  })

  it('取消不提交裁剪结果；关闭后迟到的母图读取不会恢复编辑会话', async () => {
    const wrapper = mount(CropDialog, { props: { modelValue: true, source: MOTHER, rowKey: 11, rowLabel: '覆黑' }, global })
    await flushPromises()
    await button(wrapper, '取消').trigger('click')
    loads[0].complete()
    await flushPromises()
    expect(wrapper.emitted('confirm')).toBeUndefined()
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    expect(wrapper.find('canvas').exists()).toBe(false)
    wrapper.unmount()
  })

  it('切换行或母图会丢弃旧选区与预览，迟到的旧图不会串入新行', async () => {
    const wrapper = mount(CropDialog, { props: { modelValue: true, source: MOTHER, rowKey: 11, rowLabel: '覆黑' }, global })
    await flushPromises()
    const old = loads[0]
    await wrapper.setProps({ rowKey: 22, rowLabel: '覆红', source: 'data:image/png;base64,TkVX' })
    old.complete()
    await flushPromises()
    expect(wrapper.find('canvas').exists()).toBe(false)
    loads[1].complete()
    await flushPromises()
    await select(wrapper)
    await wrapper.setProps({ rowKey: 33, rowLabel: '覆银' })
    expect(wrapper.find('.crop-preview').exists()).toBe(false)
    expect(wrapper.emitted('confirm')).toBeUndefined()
    loads[2].complete()
    await flushPromises()
    await select(wrapper)
    await button(wrapper, '确认裁剪到当前行').trigger('click')
    expect(wrapper.emitted('confirm')![0][0]).toMatchObject({ rowKey: 33, source: 'data:image/png;base64,TkVX' })
    wrapper.unmount()
  })

  it('母图为空或读取失败时不可确认，裁剪导出失败也不产生结果', async () => {
    const empty = mount(CropDialog, { props: { modelValue: true, source: '', rowKey: 11, rowLabel: '覆黑' }, global })
    expect(empty.text()).toContain('请先上传母图')
    expect(loads).toHaveLength(0)
    expect(button(empty, '确认裁剪到当前行').attributes('disabled')).toBeDefined()
    empty.unmount()
    const failed = mount(CropDialog, { props: { modelValue: true, source: MOTHER, rowKey: 11, rowLabel: '覆黑' }, global })
    await flushPromises()
    loads[0].fail()
    await flushPromises()
    expect(failed.text()).toContain('母图读取失败')
    expect(failed.emitted('confirm')).toBeUndefined()
    failed.unmount()
    const wrapper = await openCrop()
    vi.mocked(HTMLCanvasElement.prototype.toDataURL).mockImplementation(() => { throw new Error('无法读取图片像素') })
    await select(wrapper)
    expect(wrapper.text()).toContain('无法读取图片像素')
    expect(wrapper.emitted('confirm')).toBeUndefined()
    wrapper.unmount()
  })
})

async function createPage() {
  const wrapper = mount(Products, { global: { ...global, plugins: [createPinia()] } })
  const state = (wrapper.vm as any).$.setupState
  state.openCreate()
  await flushPromises()
  return { wrapper, state }
}
async function loadCurrentCrop(wrapper: any) {
  await flushPromises()
  loads.filter((item) => item.source === MOTHER).at(-1)!.complete()
  await flushPromises()
  return wrapper.findComponent(CropDialog)
}
async function fileText(file: File): Promise<string> {
  return new Promise((resolve) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result))
    reader.readAsText(file)
  })
}

describe('新建菲林裁剪接线与随单上传', () => {
  it('无母图禁用；取消、切换目标后旧结果、换母图后旧结果均不改行图或发建档请求', async () => {
    const { wrapper, state } = await createPage()
    expect((await imageMenuItem(wrapper, '从母图裁剪')).attributes('disabled')).toBeDefined()
    // 关掉浮层，避免影响本用例后续对表格的操作
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
    const first = state.form.rows[0]
    first.image = '原行图'
    state.openCrop(first)
    expect(state.cropVisible).toBe(false)
    state.form.designImage = MOTHER
    state.addStyleRow()
    const second = state.form.rows[1]
    second.image = '第二行原图'
    await flushPromises()
    state.openCrop(first)
    const crop = await loadCurrentCrop(wrapper)
    await select(crop)
    expect(first.image).toBe('原行图')
    await button(crop, '取消').trigger('click')
    expect(first.image).toBe('原行图')
    expect(state.cropImageKeys[first.key]).toBeUndefined()
    state.openCrop(second)
    await flushPromises()
    state.applyCrop({ rowKey: first.key, source: MOTHER, image: 'data:image/png;base64,T0xE', rect: { x: 0, y: 0, width: 1, height: 1 } })
    expect(first.image).toBe('原行图')
    expect(second.image).toBe('第二行原图')
    expect(state.cropVisible).toBe(true)
    expect(state.cropRowKey).toBe(second.key)
    state.form.designImage = 'data:image/png;base64,TkVX'
    await flushPromises()
    state.applyCrop({ rowKey: second.key, source: MOTHER, image: 'data:image/png;base64,T0xE', rect: { x: 0, y: 0, width: 1, height: 1 } })
    expect(second.image).toBe('第二行原图')
    expect(state.cropVisible).toBe(false)
    expect(api.createProductArchive).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('两行各自裁剪、重裁和行重排后，PNG按最终imageSlots随单提交；不向复制来源styleId上传', async () => {
    const { wrapper, state } = await createPage()
    state.form.productCode = 'P-2612-003'
    state.form.designImage = MOTHER
    const first = state.form.rows[0]
    Object.assign(first, { name: '黑', colorNo: '9001', styleId: 'ST-2612-0001' })
    state.addStyleRow()
    const second = state.form.rows[1]
    Object.assign(second, { name: '红', colorNo: '9002' })
    await flushPromises()
    state.openCrop(first)
    let crop = await loadCurrentCrop(wrapper)
    await select(crop)
    await button(crop, '确认裁剪到当前行').trigger('click')
    const firstCrop = first.image
    expect(second.image).toBe('')
    expect(state.form.designImage).toBe(MOTHER)
    expect(api.createProductArchive).not.toHaveBeenCalled()
    state.openCrop(second)
    crop = await loadCurrentCrop(wrapper)
    pointer(crop, 'pointerdown', 100, 50)
    pointer(crop, 'pointermove', 180, 114)
    pointer(crop, 'pointerup', 180, 114)
    await flushPromises()
    expect(state.cropVisible).toBe(true)
    expect(state.cropRowKey).toBe(second.key)
    expect(crop.props('rowKey')).toBe(second.key)
    expect((crop.vm as any).$.setupState.rect).toMatchObject({ x: 0, y: 0, width: 200, height: 160 })
    await button(crop, '确认裁剪到当前行').trigger('click')
    expect(crop.emitted('confirm')?.at(-1)?.[0]).toMatchObject({ rowKey: second.key })
    const secondCrop = second.image
    expect(secondCrop).toMatch(/^data:image\/png;base64,/)
    expect(secondCrop).not.toBe(firstCrop)
    expect(first.image).toBe(firstCrop)
    state.openCrop(first)
    crop = await loadCurrentCrop(wrapper)
    expect(state.cropVisible).toBe(true)
    expect(crop.props('rowKey')).toBe(first.key)
    expect((crop.vm as any).$.setupState.ready).toBe(true)
    pointer(crop, 'pointerdown', 100, 50)
    pointer(crop, 'pointermove', 220, 130)
    pointer(crop, 'pointerup', 220, 130)
    await flushPromises()
    await button(crop, '确认裁剪到当前行').trigger('click')
    expect(first.image).not.toBe(firstCrop)
    expect(second.image).toBe(secondCrop)
    state.form.rows.reverse()
    await state.submitCreate()
    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    const body = api.createProductArchive.mock.calls[0][0] as FormData
    const command = JSON.parse(String(body.get('command')))
    expect(command.styles.map((row: any) => row.name)).toEqual(['红', '黑'])
    expect(command.styles[1]).not.toHaveProperty('styleId')
    expect(body.get('imageSlots')).toBe('[0,1]')
    expect(await fileText(body.get('design') as File)).toBe('MOTHER')
    const files = body.getAll('images') as File[]
    expect(await fileText(files[0])).toBe('CROP-200x160')
    expect(await fileText(files[1])).toBe('CROP-300x200')
    expect(files.every((file) => file.type === 'image/png')).toBe(true)
    expect(state.form.designImage).toBe(MOTHER)
    wrapper.unmount()
  })

  it('删除裁剪目标后不能回填，裁剪确认后迟到的手动选图读取不能覆盖新图', async () => {
    const { wrapper, state } = await createPage()
    state.form.designImage = MOTHER
    await flushPromises()
    const removed = state.form.rows[0]
    state.openCrop(removed)
    await loadCurrentCrop(wrapper)
    state.removeStyleRow(0)
    await flushPromises()
    state.applyCrop({ rowKey: removed.key, source: MOTHER, image: 'data:image/png;base64,T0xE', rect: { x: 0, y: 0, width: 1, height: 1 } })
    expect(state.form.rows).toHaveLength(0)
    expect(state.cropVisible).toBe(false)
    state.addStyleRow()
    const row = state.form.rows[0]
    await flushPromises()
    const NativeReader = FileReader
    let pending: any
    vi.stubGlobal('FileReader', class {
      result = 'data:image/png;base64,T0xE'
      onload: (() => void) | null = null
      readAsDataURL() { pending = this }
    })
    const input = wrapper.findAllComponents(FilmStyleImageActions).at(-1)!.find('input[type="file"]')
    Object.defineProperty(input.element, 'files', { value: [new File(['old'], '旧图.png', { type: 'image/png' })], configurable: true })
    await input.trigger('change')
    vi.stubGlobal('FileReader', NativeReader)
    expect(pending).toBeTruthy()
    state.openCrop(row)
    const crop = await loadCurrentCrop(wrapper)
    await select(crop)
    await button(crop, '确认裁剪到当前行').trigger('click')
    const confirmed = row.image
    pending.onload()
    await flushPromises()
    expect(row.image).toBe(confirmed)
    expect(atob(confirmed.split(',')[1])).toBe('CROP-400x200')
    expect(wrapper.text()).not.toContain('已选：旧图.png')
    expect(api.createProductArchive).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})


describe('裁剪会话退出与保存边界', () => {
  it('关闭新建弹窗或更换母图后，迟到的裁剪结果不能改动原行图', async () => {
    const { wrapper, state } = await createPage()
    const row = state.form.rows[0]
    row.image = '原图'
    state.form.designImage = MOTHER
    await flushPromises()
    state.openCrop(row)
    await flushPromises()
    const stale = { rowKey: row.key, source: MOTHER, image: 'data:image/png;base64,TkVX', rect: { x: 0, y: 0, width: 1, height: 1 } }
    state.createVisible = false
    await flushPromises()
    state.applyCrop(stale)
    expect(row.image).toBe('原图')
    expect(state.cropVisible).toBe(false)
    expect(state.cropRowKey).toBeNull()
    state.createVisible = true
    await flushPromises()
    state.openCrop(row)
    await flushPromises()
    state.form.designImage = 'data:image/png;base64,TkVX'
    await flushPromises()
    expect(state.cropVisible).toBe(false)
    expect(state.cropRowKey).toBeNull()
    state.applyCrop(stale)
    expect(row.image).toBe('原图')
    expect(api.createProductArchive).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('建档请求一旦发出就关闭裁剪会话，迟到结果与再次打开不能改写已提交图案', async () => {
    const { wrapper, state } = await createPage()
    state.form.productCode = 'P-2612-003'
    state.form.designImage = MOTHER
    const row = state.form.rows[0]
    Object.assign(row, { name: '覆黑', colorNo: '9001', image: 'data:image/png;base64,T0xE' })
    await flushPromises()
    state.openCrop(row)
    await flushPromises()
    let release!: (value: unknown) => void
    api.createProductArchive.mockImplementationOnce(() => new Promise((resolve) => { release = resolve }))
    const pending = state.submitCreate()
    expect(state.saving).toBe(true)
    state.applyCrop({ rowKey: row.key, source: MOTHER, image: 'data:image/png;base64,TkVX', rect: { x: 0, y: 0, width: 1, height: 1 } })
    state.openCrop(row)
    expect(row.image).toBe('data:image/png;base64,T0xE')
    expect(state.cropVisible).toBe(false)
    release({ data: { productId: 1, filmNo: 'FL-1' } })
    await pending
    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })
})
