import { DOMWrapper, flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import { createPinia } from 'pinia'
import Products from '../products/index.vue'
import FilmImageUpload from '../components/FilmImageUpload.vue'
import FilmStyleImageActions from '../components/FilmStyleImageActions.vue'
import { resetFilmDemoData } from '../mock'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  createProductArchive: vi.fn(),
  listProductPage: vi.fn(),
  inkHistory: vi.fn(),
  archivedProductIds: vi.fn(),
}))
vi.mock('@/api/product/film', () => ({
  filmModelApi: { createProductArchive: api.createProductArchive, inkHistory: api.inkHistory, archivedProductIds: api.archivedProductIds },
}))
vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: vi.fn().mockResolvedValue({ data: [] }) } }))
vi.mock('@/api/product', () => ({ listProductPage: api.listProductPage }))

beforeEach(() => {
  resetFilmDemoData()
  api.listProductPage.mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' }] },
  })
  api.createProductArchive.mockResolvedValue({
    data: { filmId: 10, filmNo: 'FL-2612-0001', versionNo: 1, status: 'PUBLISHED' },
  })
  api.inkHistory.mockReset().mockResolvedValue({ data: [] })
  api.archivedProductIds.mockReset().mockResolvedValue({ data: [] })
})

function openCreate() {
  const wrapper = mount(Products, { global: { plugins: [createPinia()], stubs: {
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>',
    },
    ElDrawer: true,
  } } })
  const state = (wrapper.vm as any).$.setupState
  state.openCreate()
  return { wrapper, state }
}

async function selectImage(input: any, name: string) {
  Object.defineProperty(input.element, 'files', {
    value: [new File([name], name, { type: 'image/png' })], configurable: true,
  })
  await input.trigger('change')
  await flushPromises()
}

/** 图片菜单是 teleported 浮层，内容挂在 body 上；关闭后 popper 由 v-show 置 display:none。 */
function imageMenuPopper(): HTMLElement | null {
  return document.body.querySelector('.film-style-image-menu') as HTMLElement | null
}

function menuItems(): HTMLElement[] {
  const popper = imageMenuPopper()
  if (!popper || popper.style.display === 'none') return []
  return Array.from(popper.querySelectorAll('.image-menu-item')) as HTMLElement[]
}

function menuOpen(): boolean {
  return menuItems().length > 0
}

/**
 * el-popover 的展开走 show-after 计时器 + 下一轮渲染，flushPromises 之后再等一个宏任务
 * 才是确定的可见状态；不再用 vi.waitFor 的 1s 墙钟轮询做唯一同步（同
 * filmImageMenu.spec.ts，任务码 dev-20261209-015）。
 */
async function settleMenu() {
  await flushPromises()
  await new Promise<void>((resolve) => setTimeout(resolve, 0))
}

describe('新建菲林规范上传与色版表格', () => {
  it('色版行表格按弹性列宽铺满，表内不出现产品列，标签保留110px', async () => {
    const { wrapper } = openCreate()
    await nextTick()
    await flushPromises()
    const dialog = wrapper.find('[aria-label="新建菲林规范"]')
    const table = dialog.find('.create-style-table')
    const columns = table.findAllComponents({ name: 'ElTableColumn' })
    expect(columns.map((column) => [column.props('label'), column.props('width') || column.props('minWidth')])).toEqual([
      ['预览', '76'], ['印刷方向', '110'], ['名称', '165'], ['色号', '190'], ['目数', '120'],
      ['印刷说明', '160'], ['操作', '200'],
    ])
    const tableComponent = dialog.findComponent({ name: 'ElTable' })
    expect(tableComponent.props('fit')).not.toBe(false)
    expect(tableComponent.props('scrollbarAlwaysOn')).toBe(false)
    expect(columns.filter((column) => column.props('minWidth')).map((column) => column.props('label')))
      .toEqual(['名称', '色号', '目数', '印刷说明'])
    expect(table.attributes('scrollbar-always-on')).toBeUndefined()
    expect(dialog.text()).not.toContain('样式')
    expect(dialog.find('.el-form-item__label').attributes('style')).toContain('110px')
    wrapper.unmount()
  })

  it('缺色号或缺图案不发请求；齐备后按真实聚合接口提交一次', async () => {
    const { wrapper, state } = openCreate()
    await nextTick()
    await flushPromises()
    expect(state.candidates).toHaveLength(1)
    state.form.productCode = 'P-2612-003'
    state.onProductChange('P-2612-003')
    state.form.rows[0].name = '覆黑'
    await flushPromises()
    const dialog = wrapper.find('[aria-label="新建菲林规范"]')
    const designUpload = dialog.findAllComponents(FilmImageUpload)
    expect(designUpload).toHaveLength(1)
    const rowUploads = dialog.findAllComponents(FilmStyleImageActions)
    expect(rowUploads).toHaveLength(1)
    await selectImage(designUpload[0].find('input[type="file"]'), '母图.png')
    await vi.waitFor(() => expect(state.form.designImage).toBeTruthy())

    await state.submitCreate()
    expect(api.createProductArchive).not.toHaveBeenCalled()

    state.form.rows[0].colorNo = '9001'
    await state.submitCreate()
    expect(api.createProductArchive).not.toHaveBeenCalled()

    await selectImage(rowUploads[0].find('input[type="file"]'), '覆黑.png')
    await vi.waitFor(() => expect(state.form.rows[0].image).toBeTruthy())
    expect(dialog.find('.style-thumb').exists()).toBe(true)
    state.form.rows[0].inkNo = '黑墨'
    state.form.rows[0].printOptions = '{"direction":"反印","tags":["遮光"]}'
    state.form.rows[0].surface = '注意套位'
    await state.submitCreate()

    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    const body = api.createProductArchive.mock.calls[0][0] as FormData
    expect(JSON.parse(String(body.get('command')))).toMatchObject({
      productId: 1,
      filmName: '抽屉盒',
      styles: [{ name: '覆黑', colorNo: '9001', inkNo: '黑墨', printSide: '丝印', printOptions: '{"direction":"反印","tags":["遮光"]}', finish: '注意套位', mesh: 300 }],
    })
    expect(body.get('design')).toBeInstanceOf(File)
    expect(body.getAll('images')).toHaveLength(1)
    expect(body.get('imageSlots')).toBe('[0]')
    wrapper.unmount()
  })

  it('操作列只保留图片/复制/删行；图片菜单浮层四项按状态禁用，删除清空图片并提示', async () => {
    const success = vi.spyOn(ElMessage, 'success').mockImplementation(() => ({} as any))
    const { wrapper, state } = openCreate()
    await nextTick()
    await flushPromises()
    const dialog = wrapper.find('[aria-label="新建菲林规范"]')
    const table = dialog.find('.create-style-table')
    const cells = table.find('.el-table__row').findAll('td')
    expect(cells[0].text()).toContain('未上传')
    expect(cells[0].findAll('input[type="file"]')).toHaveLength(0)
    expect(cells[0].findAll('button')).toHaveLength(0)

    const operationCell = cells[cells.length - 1]
    expect(operationCell.findAll('button').filter((item) => item.isVisible()).map((item) => item.text()))
      .toEqual(['图片', '复制', '删行'])
    expect(menuOpen()).toBe(false)

    const imageButton = () => operationCell.findAll('button').find((item) => item.text() === '图片')!
    await imageButton().trigger('click')
    await flushPromises()
    await settleMenu()
    expect(menuItems()).toHaveLength(4)
    expect(menuItems().map((item) => item.textContent?.trim()))
      .toEqual(['上传或换图', '预览', '删除', '从母图裁剪'])
    expect(menuItems()[1].hasAttribute('disabled')).toBe(true)
    expect(menuItems()[2].hasAttribute('disabled')).toBe(true)
    expect(menuItems()[3].hasAttribute('disabled')).toBe(true)
    // 浮层挂在 body 上、不在表格单元格内 → 不会被单元格裁切
    expect(operationCell.element.contains(menuItems()[0])).toBe(false)

    const actions = dialog.findAllComponents(FilmStyleImageActions)
    await selectImage(actions[0].find('input[type="file"]'), '覆黑.png')
    await vi.waitFor(() => expect(state.form.rows[0].image).toBeTruthy())
    expect(table.find('.style-thumb').exists()).toBe(true)

    // 上传后行内换 key 可能重挂载组件、菜单随之关闭，按需重新打开
    if (!menuOpen()) {
      await imageButton().trigger('click')
      await flushPromises()
    }
    await settleMenu()
    expect(menuItems()).toHaveLength(4)
    expect(menuItems()[1].hasAttribute('disabled')).toBe(false)
    expect(menuItems()[2].hasAttribute('disabled')).toBe(false)
    state.form.rows[0].imageFileId = 601
    await new DOMWrapper(menuItems()[2]).trigger('click')
    await flushPromises()
    expect(state.form.rows[0].image).toBe('')
    expect(state.form.rows[0].imageFileId).toBeNull()
    expect(success).toHaveBeenCalledWith('已删除该行色版图片，可重新上传')
    expect(table.find('.style-thumb').exists()).toBe(false)
    await flushPromises()
    expect(menuOpen()).toBe(false)
    wrapper.unmount()
  })

  it('按色号查历史用墨只读参考；改色号刷新，空色号不发请求', async () => {
    const { wrapper, state } = openCreate()
    await nextTick()
    await flushPromises()
    const row = state.form.rows[0]
    api.inkHistory.mockResolvedValueOnce({
      data: [{ batchId: 7, tankNo: 'T-07', inkNo: '黑墨、调墨油', usedAt: '2026-12-08 09:00' }],
    })
    row.colorNo = '9001'
    await state.loadInkHistory(row)
    expect(api.inkHistory).toHaveBeenLastCalledWith('9001')
    expect(row.inkHistory).toHaveLength(1)

    expect(row.inkNo).toBe('')
    expect(wrapper.text()).not.toContain('历史油墨记录')
    expect(state.applyInk).toBeUndefined()

    api.inkHistory.mockResolvedValueOnce({ data: [] })
    row.colorNo = '9002'
    await state.loadInkHistory(row)
    expect(row.inkHistory).toEqual([])
    expect(row.inkLoading).toBe(false)

    const calls = api.inkHistory.mock.calls.length
    row.colorNo = '   '
    await state.loadInkHistory(row)
    expect(api.inkHistory.mock.calls.length).toBe(calls)
    wrapper.unmount()
  })
})
