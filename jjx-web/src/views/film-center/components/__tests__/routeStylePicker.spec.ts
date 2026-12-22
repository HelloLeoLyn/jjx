import { mount, flushPromises } from '@vue/test-utils'
import { defineComponent } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import Picker from '../FilmStylePickerDialog.vue'
const api = vi.hoisted(() => ({ library: vi.fn(), route: vi.fn() }))
vi.mock('@/api/product/film', () => ({
  filmModelApi: { styleLibrary: api.library, routeFilmStyles: api.route },
}))
const slot = defineComponent({ template: '<section><slot /><slot name="footer" /></section>' })
const wrappers: any[] = []
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.clearAllMocks()
})
async function open(single = false) {
  const w = mount(Picker, {
    props: { modelValue: false, selectedIds: [3], productId: 1, purpose: 'route', single },
    global: {
      stubs: { AppDialog: slot, ProductPicker: true, FilmStylePreview: true },
      directives: { loading: {} },
    },
  })
  wrappers.push(w)
  await w.setProps({ modelValue: true })
  await flushPromises()
  return w
}
const rows = [
  { styleId: 1, styleNo: 'S1', name: '可用', status: 'ACTIVE', productId: 1, imageFileId: 5 },
  { styleId: 2, styleNo: 'S2', name: '停用', status: 'DISABLED', productId: 1 },
  { styleId: 3, styleNo: 'S3', name: '已加入', status: 'ACTIVE', productId: 1 },
  { styleId: 4, styleNo: 'S4', name: '无版本', status: 'ACTIVE', productId: 1 },
]
it('当前产品限定、不可选原因和生效版本明确；选择携带同一套完整资料', async () => {
  api.library.mockResolvedValue({ data: { records: rows, total: 4 } })
  api.route.mockResolvedValue({
    data: {
      records: [
        {
          ...rows[0],
          effectiveVersionId: 11,
          effectiveVersionNo: 2,
          printSide: '丝印',
          mesh: 300,
          colorNo: 'RAL 1000',
          printOptions: '{"direction":"反印"}',
        },
      ],
    },
  })
  const w = await open()
  const state = (w.vm as any).$.setupState
  expect(api.library).toHaveBeenCalledWith(expect.objectContaining({ productId: 1 }))
  expect(w.findComponent({ name: 'ProductPicker' }).exists()).toBe(false)
  expect(state.canPick(state.rows[0])).toBe(true)
  expect(state.canPick(state.rows[1])).toBe(false)
  expect(state.canPick(state.rows[2])).toBe(false)
  expect(state.canPick(state.rows[3])).toBe(false)
  expect(w.text()).toContain('无生效版本')
  expect(w.text()).toContain('已加入')
  expect(w.text()).toContain('V2')
  state.onSelection(state.rows)
  state.confirm()
  expect(w.emitted('pick')![0][0]).toMatchObject([
    { styleId: 1, productId: 1, effectiveVersionId: 11, mesh: 300, imageFileId: 5 },
  ])
})
it('单选用于行内关联，关闭后迟到查询不覆盖重新打开的内容', async () => {
  let done!: (value: any) => void
  api.library
    .mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          done = resolve
        })
    )
    .mockResolvedValue({ data: { records: [rows[0]], total: 1 } })
  api.route.mockResolvedValue({
    data: { records: [{ ...rows[0], effectiveVersionId: 11, effectiveVersionNo: 2 }] },
  })
  const w = await open(true)
  await w.setProps({ modelValue: false })
  await w.setProps({ modelValue: true })
  await flushPromises()
  done({ data: { records: [rows[1]], total: 1 } })
  await flushPromises()
  const state = (w.vm as any).$.setupState
  expect(state.rows[0].styleId).toBe(1)
  state.onSelection([state.rows[0]])
  state.confirm()
  expect(w.emitted('pick')![0][0]).toHaveLength(1)
})
it('路线资格查询失败不放行选择，原菲林复制入口仍使用原查询口径', async () => {
  api.library.mockResolvedValue({ data: { records: rows, total: 4 } })
  api.route.mockRejectedValue(new Error('路线色版查询失败'))
  const w = await open()
  expect(w.text()).toContain('路线色版查询失败')
  expect((w.vm as any).$.setupState.rows).toHaveLength(0)
})
it('手动共版显示当前共版组、标记已共版并支持解除，不校验图案/颜色/状态', async () => {
  api.library.mockResolvedValue({ data: { records: rows, total: 4 } })
  const w = mount(Picker, {
    props: { modelValue: false, selectedIds: [3], purpose: 'co-plate', single: true, clearable: true, coPlateNos: ['S1'] },
    global: {
      stubs: { AppDialog: slot, ProductPicker: true, FilmStylePreview: true },
      directives: { loading: {} },
    },
  })
  wrappers.push(w)
  await w.setProps({ modelValue: true })
  await flushPromises()
  const state = (w.vm as any).$.setupState
  expect(api.library).toHaveBeenCalledWith(expect.objectContaining({ pageNum: 1, pageSize: 10 }))
  expect(api.library).toHaveBeenCalledWith(expect.not.objectContaining({ productId: expect.anything() }))
  expect(w.text()).toContain('系统不校验图案、颜色、产品、版本或状态')
  expect(w.text()).toContain('当前共版：S1')
  expect(w.text()).toContain('已共版')
  expect(state.canPick(state.rows[0])).toBe(false)
  expect(state.canPick(state.rows[1])).toBe(true)
  expect(state.canPick(state.rows[2])).toBe(false)
  expect(state.canPick(state.rows[3])).toBe(true)
  state.onSelection([state.rows[1]])
  state.confirm()
  expect(w.emitted('pick')![0][0][0].styleId).toBe(2)
  state.clearCoPlate()
  expect(w.emitted('clear')).toHaveLength(1)
})
