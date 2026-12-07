import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Films from '../index.vue'

const api = vi.hoisted(() => ({ films: vi.fn(), filmDetail: vi.fn() }))
const messages = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn(), warning: vi.fn() }))
const navigation = vi.hoisted(() => ({ push: vi.fn(), route: { path: '/engineering/film-model-records', query: {} as Record<string, string> } }))

vi.mock('vue-router', () => ({ useRoute: () => navigation.route, useRouter: () => navigation }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
  ElMessageBox: { confirm: vi.fn(), prompt: vi.fn() },
}))
vi.mock('@/views/product/film/model/films/components/FilmFormDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/views/product/film/model/films/components/FilmVersionDrawer.vue', () => ({
  default: {
    name: 'FilmVersionDrawerStub',
    props: ['modelValue', 'filmId', 'filmNo'],
    template: '<div v-if="modelValue" class="version-drawer-stub" />',
  },
}))
vi.mock('@/views/product/film/model/films/components/FilmColorChangeWizard.vue', () => ({
  default: {
    name: 'FilmColorChangeWizardStub',
    props: ['modelValue', 'film'],
    template: '<div v-if="modelValue" class="color-wizard-stub" />',
  },
}))

const global = {
  directives: { loading: {}, hasPermi: {} },
  stubs: { ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' } },
}
const film = { filmId: 1, filmNo: 'PF-2612-001', name: '反印黑色', kind: 'LEAF', status: 'ACTIVE', styleCount: 3 }

beforeEach(() => {
  vi.clearAllMocks()
  api.films.mockResolvedValue({ data: { records: [film], total: 1 } })
  api.filmDetail.mockResolvedValue({ data: { ...film, styles: [] } })
})

describe('菲林管理页版本入口', () => {
  it('档案行提供「版本」入口，点击后以该档案打开版本抽屉', async () => {
    const wrapper = mount(Films, { global })
    await flushPromises()
    const labels = wrapper.findAll('button').map((button) => button.text())
    expect(labels).toContain('版本')
    const state = (wrapper.vm as any).$.setupState
    state.openVersions(film)
    await nextTick()
    expect(state.versionVisible).toBe(true)
    expect(state.versionFilm.filmId).toBe(1)
    const drawer = wrapper.findComponent({ name: 'FilmVersionDrawerStub' })
    expect(drawer.exists()).toBe(true)
    expect(drawer.props('filmId')).toBe(1)
    expect(drawer.props('filmNo')).toBe('PF-2612-001')
    wrapper.unmount()
  })

  it('档案行提供「改色」入口，点击后以该档案打开改色向导', async () => {
    const wrapper = mount(Films, { global })
    await flushPromises()
    const button = wrapper.findAll('button').find((item) => item.text() === '改色')
    expect(button).toBeTruthy()
    expect(button!.attributes('disabled')).toBeUndefined()
    const state = (wrapper.vm as any).$.setupState
    state.openColorWizard(film)
    await nextTick()
    expect(state.colorWizardVisible).toBe(true)
    expect(state.colorWizardFilm.filmId).toBe(1)
    const wizard = wrapper.findComponent({ name: 'FilmColorChangeWizardStub' })
    expect(wizard.exists()).toBe(true)
    expect(wizard.props('film').filmId).toBe(1)
    wrapper.unmount()
  })
})
