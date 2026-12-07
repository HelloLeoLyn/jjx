import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import FilmVersionDrawer from '../components/FilmVersionDrawer.vue'

const api = vi.hoisted(() => ({
  filmDetail: vi.fn(),
  films: vi.fn(),
  styleChains: vi.fn(),
  versions: vi.fn(),
  detail: vi.fn(),
  createMaster: vi.fn(),
  createDraft: vi.fn(),
  updateDraft: vi.fn(),
  publish: vi.fn(),
}))
const messages = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn(), warning: vi.fn() }))
const box = vi.hoisted(() => ({ confirm: vi.fn() }))

vi.mock('@/api/product/film', () => ({
  filmModelApi: {
    filmDetail: api.filmDetail,
    films: api.films,
    styleChains: api.styleChains,
  },
  filmVersionApi: {
    versions: api.versions,
    detail: api.detail,
    createMaster: api.createMaster,
    createDraft: api.createDraft,
    updateDraft: api.updateDraft,
    publish: api.publish,
  },
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
  ElMessageBox: box,
}))

const global = {
  directives: { loading: {}, hasPermi: {} },
  stubs: {
    ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
  },
}

const styles = [
  { styleId: 1, styleNo: 'ST-1', name: '反印黑色', productId: 1, productCode: 'P001', productName: '面板A', status: 'ACTIVE' },
  { styleId: 2, styleNo: 'ST-2', name: '反印覆黑', productId: 1, productCode: 'P001', productName: '面板A', status: 'ACTIVE' },
  { styleId: 3, styleNo: 'ST-3', name: '反印红色', productId: 1, productCode: 'P001', productName: '面板A', status: 'ACTIVE' },
]
const filmDetail = { data: { filmId: 1, filmNo: 'PF-2612-001', styles } }
const master = { masterId: 11, productId: 1, revision: 0 }
const draft = { versionId: 2, versionNo: 2, status: 'DRAFT', revision: 1, createBy: '甲' }
const published = { versionId: 1, versionNo: 1, status: 'PUBLISHED', revision: 2 }
const versionResponse = (records: any[], masterValue: any = master) => ({ data: { master: masterValue, records, total: records.length } })

function businessError(message: string, code: number) {
  return Object.assign(new Error(message), { bizCode: code })
}

function mountDrawer() {
  return mount(FilmVersionDrawer, {
    props: { modelValue: true, filmId: 1, filmNo: 'PF-2612-001' },
    global,
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  api.filmDetail.mockResolvedValue(filmDetail)
  api.films.mockResolvedValue({ data: { records: [{ filmId: 1, filmNo: 'PF-2612-001', name: '', kind: 'LEAF', status: 'ACTIVE' }], total: 1 } })
  api.styleChains.mockResolvedValue({ data: { records: styles.map((style) => ({ ...style })), total: styles.length } })
  api.versions.mockResolvedValue(versionResponse([]))
  api.detail.mockResolvedValue({ data: { content: { styles, sourceFilm: { filmId: 1, filmNo: 'PF-2612-001' } } } })
  api.createMaster.mockResolvedValue({ data: master })
  api.createDraft.mockResolvedValue({ data: { versionId: 9, versionNo: 1, status: 'DRAFT', revision: 0 } })
  box.confirm.mockResolvedValue('confirm')
})

describe('菲林版本维护抽屉', () => {
  it('未建主档时提示「尚未建立菲林主档」，可一键建主档且不白屏', async () => {
    api.versions.mockRejectedValueOnce(businessError('产品尚未建立菲林主档', 404))
    const wrapper = mountDrawer()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.noMaster).toBe(true)
    expect(wrapper.text()).toContain('产品尚未建立菲林主档')
    const button = wrapper.findAll('button').find((item) => item.text() === '建立菲林主档')
    expect(button).toBeTruthy()
    await button!.trigger('click')
    await flushPromises()
    expect(api.createMaster).toHaveBeenCalledWith(1)
    expect(state.noMaster).toBe(false)
    expect(wrapper.text()).not.toContain('产品尚未建立菲林主档')
    wrapper.unmount()
  })

  it('新建草稿默认带出当前档案的启用样式，按主档 revision 提交', async () => {
    const wrapper = mountDrawer()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.styleOptions).toHaveLength(3)
    state.startCreate()
    expect(state.editing).toBe(true)
    expect(state.form.sourceFilmId).toBe(1)
    expect(state.selectedStyleIds).toEqual([1, 2, 3])
    await state.saveDraft()
    expect(api.createDraft).toHaveBeenCalledWith(1, {
      sourceFilmId: 1,
      styleIds: [1, 2, 3],
      expectedRevision: 0,
    })
    expect(messages.success).toHaveBeenCalled()
    expect(state.editing).toBe(false)
    wrapper.unmount()
  })

  it('发布二次确认后刷新列表，旧版本显示「已被取代」', async () => {
    api.versions
      .mockResolvedValueOnce(versionResponse([draft, published], { ...master, revision: 3 }))
      .mockResolvedValueOnce(
        versionResponse(
          [
            { ...draft, status: 'PUBLISHED', revision: 2 },
            { ...published, status: 'SUPERSEDED', revision: 3 },
          ],
          { ...master, revision: 4 },
        ),
      )
    const wrapper = mountDrawer()
    await flushPromises()
    expect(wrapper.text()).toContain('已发布')
    expect(wrapper.text()).toContain('草稿')
    const state = (wrapper.vm as any).$.setupState
    await state.publishVersion(draft)
    await flushPromises()
    expect(box.confirm.mock.calls[0][0]).toContain('样式或设计资料变化后需重新保存再发布')
    expect(api.publish).toHaveBeenCalledWith(1, 2, { expectedRevision: 1 })
    expect(api.versions).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('已被取代')
    wrapper.unmount()
  })

  it('发布被后端拒绝时透出后端消息并提示重新保存', async () => {
    api.versions.mockResolvedValue(versionResponse([draft]))
    api.publish.mockRejectedValue(businessError('版本草稿的样式或设计资料已变化，请重新保存后发布', 422))
    const wrapper = mountDrawer()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.publishVersion(draft)
    await flushPromises()
    expect(state.actionError).toContain('版本草稿的样式或设计资料已变化')
    expect(state.actionError).toContain('重新保存')
    expect(wrapper.text()).toContain('版本草稿的样式或设计资料已变化')
    expect(state.publishingId).toBeNull()
    wrapper.unmount()
  })

  it('草稿保存遇到 409 版本冲突时提示刷新后重试', async () => {
    api.versions.mockResolvedValue(versionResponse([]))
    api.createDraft.mockRejectedValue(businessError('菲林版本已变化，请刷新后重试', 409))
    const wrapper = mountDrawer()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.startCreate()
    await state.saveDraft()
    expect(state.formError).toContain('菲林版本已变化')
    expect(state.formError).toContain('刷新')
    expect(state.editing).toBe(true)
    wrapper.unmount()
  })

  it('已发布与历史版本只读：列表不出现编辑/发布按钮', async () => {
    const superseded = { versionId: 3, versionNo: 1, status: 'SUPERSEDED', revision: 4 }
    api.versions.mockResolvedValue(versionResponse([draft, { ...published, versionNo: 3 }, superseded]))
    const wrapper = mountDrawer()
    await flushPromises()
    const rows = wrapper.findAll('.el-table__body tbody tr')
    expect(rows).toHaveLength(3)
    const labels = (row: any) => row.findAll('button').map((button: any) => button.text())
    expect(labels(rows[0])).toEqual(['查看', '编辑', '发布'])
    expect(rows[1].text()).toContain('已发布')
    expect(labels(rows[1])).toEqual(['查看'])
    expect(rows[2].text()).toContain('已被取代')
    expect(labels(rows[2])).toEqual(['查看'])
    wrapper.unmount()
  })

  it('档案样式分属多个产品时明确提示，不抛未捕获异常', async () => {
    api.filmDetail.mockResolvedValue({
      data: {
        filmId: 1,
        filmNo: 'PF-2612-001',
        styles: [
          { styleId: 1, styleNo: 'ST-1', name: '甲', productId: 1, status: 'ACTIVE' },
          { styleId: 2, styleNo: 'ST-2', name: '乙', productId: 2, status: 'ACTIVE' },
        ],
      },
    })
    const wrapper = mountDrawer()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.error).toContain('分属多个产品')
    expect(wrapper.text()).toContain('分属多个产品')
    expect(api.versions).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
