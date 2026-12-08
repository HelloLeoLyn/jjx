import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Products from '../products/index.vue'
import {
  activateDemoStyle,
  disableDemoStyle,
  filmCenterStore,
  newRouteStyles,
  resetFilmDemoData,
  styleById,
  styleDisableImpact,
  styleLifecycleOf,
  voidDemoStyle,
} from '../mock'
import { FilmCenterStyleStateEnum } from '../enums'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))
vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: vi.fn(),
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, createProductArchive: vi.fn(), inkHistory: vi.fn().mockResolvedValue({ data: [] }) } }
})

const global = {
  stubs: {
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" class="dialog-stub" :aria-label="title"><slot /><slot name="footer" /></section>',
    },
    ElDrawer: {
      props: ['modelValue'],
      template: '<div v-if="modelValue" class="style-detail-drawer"><slot /><slot name="footer" /></div>',
    },
  },
}

function mountPage() {
  return mount(Products as never, { global })
}

function stateOf(wrapper: ReturnType<typeof mountPage>) {
  return (wrapper.vm as unknown as { $: { setupState: Record<string, any> } }).$.setupState
}

function rowOf(wrapper: ReturnType<typeof mountPage>, styleNo: string) {
  return wrapper.findAll('.style-ledger-table .el-table__row').find((row) => row.text().includes(styleNo))!
}

beforeEach(() => {
  resetFilmDemoData()
})

describe('色版行状态与生命周期（dev-20261208-122）', () => {
  it('已出片/已晒版的色版行停用前给出影响提示，取消不改状态', async () => {
    const wrapper = mountPage()
    const state = stateOf(wrapper)
    state.openDisableImpact(styleById('ST-2612-0001'))
    await nextTick()

    const dialog = wrapper.find('[aria-label="停用色版行"]')
    expect(dialog.exists()).toBe(true)
    expect(dialog.text()).toContain('已出片底片')
    expect(dialog.text()).toContain('已晒版网版')
    expect(dialog.text()).toContain('CP-2612-0001')
    expect(dialog.text()).toContain('PL-2612-0001')
    expect(dialog.text()).toContain('不自动换绑')
    expect(dialog.findAll('button').map((button) => button.text())).toEqual(
      expect.arrayContaining(['取消', '继续停用'])
    )

    await dialog.findAll('button').find((button) => button.text() === '取消')!.trigger('click')
    await nextTick()
    expect(styleById('ST-2612-0001')!.status).toBe(FilmCenterStyleStateEnum.CHANGING.value)
    wrapper.unmount()
  })

  it('停用后从新建路线候选移除，历史路线与历史网版仍可解释', async () => {
    const wrapper = mountPage()
    const state = stateOf(wrapper)
    const style = styleById('ST-2612-0001')!
    state.openDisableImpact(style)
    await nextTick()
    state.statusReason = '订单结束'
    state.submitStyleStatus()
    await nextTick()

    expect(styleById('ST-2612-0001')!.status).toBe(FilmCenterStyleStateEnum.DISABLED.value)
    expect(newRouteStyles('P-2612-001').some((row) => row.id === 'ST-2612-0001')).toBe(false)
    // 历史路线仍保留该行引用；历史底片/网版仍能解释。
    expect(filmCenterStore.routes.some((route) => route.styleIds.includes('ST-2612-0001'))).toBe(true)
    const impact = styleDisableImpact('ST-2612-0001')
    expect(impact.copies.map((copy) => copy.no)).toContain('CP-2612-0001')
    expect(impact.plates.map((plate) => plate.no)).toContain('PL-2612-0001')
    expect(styleLifecycleOf('ST-2612-0001')[0]).toMatchObject({
      action: 'DISABLE',
      fromStatus: FilmCenterStyleStateEnum.CHANGING.value,
      toStatus: FilmCenterStyleStateEnum.DISABLED.value,
      reason: '订单结束',
    })
    expect(rowOf(wrapper, 'ST-2612-0001').text()).toContain('已停用')
    wrapper.unmount()
  })

  it('作废必须填原因，作废后不可启用且状态记录可查', async () => {
    const wrapper = mountPage()
    const state = stateOf(wrapper)
    state.openVoidStyle(styleById('ST-2612-0004'))
    await nextTick()
    const dialog = wrapper.find('[aria-label="作废色版行"]')
    expect(dialog.text()).toContain('作废不可逆')
    expect(dialog.text()).toContain('确认作废（不可逆）')

    state.submitStyleStatus()
    await nextTick()
    expect(styleById('ST-2612-0004')!.status).toBe(FilmCenterStyleStateEnum.EFFECTIVE.value)

    state.statusReason = '客户取消该色'
    state.submitStyleStatus()
    await nextTick()
    expect(styleById('ST-2612-0004')!.status).toBe(FilmCenterStyleStateEnum.VOID.value)
    expect(styleLifecycleOf('ST-2612-0004')[0]).toMatchObject({
      action: 'VOID',
      toStatus: FilmCenterStyleStateEnum.VOID.value,
      reason: '客户取消该色',
    })
    expect(styleLifecycleOf('ST-2612-0004')[0].operator).toBeTruthy()
    expect(styleLifecycleOf('ST-2612-0004')[0].at).toBeTruthy()
    expect(() => activateDemoStyle('ST-2612-0004')).toThrow('已作废')

    state.openDetail(styleById('ST-2612-0004')!)
    await nextTick()
    const drawer = wrapper.find('.style-detail-drawer')
    expect(drawer.text()).toContain('状态记录')
    expect(drawer.text()).toContain('客户取消该色')
    expect(drawer.text()).toContain('已作废')
    wrapper.unmount()
  })

  it('已停用行只给启用入口，启用后恢复新建路线可选', async () => {
    disableDemoStyle('ST-2612-0002', '暂停投料')
    const wrapper = mountPage()
    const state = stateOf(wrapper)
    await nextTick()
    await nextTick()

    let labels = rowOf(wrapper, 'ST-2612-0002').findAll('button').map((button) => button.text())
    expect(labels).toContain('启用')
    expect(labels).not.toContain('停用')
    expect(labels).not.toContain('出片')
    expect(newRouteStyles('P-2612-001').some((row) => row.id === 'ST-2612-0002')).toBe(false)

    state.openActivate(styleById('ST-2612-0002'))
    await nextTick()
    expect(wrapper.find('[aria-label="启用色版行"]').exists()).toBe(true)
    state.submitStyleStatus()
    await nextTick()

    expect(styleById('ST-2612-0002')!.status).toBe(FilmCenterStyleStateEnum.EFFECTIVE.value)
    expect(newRouteStyles('P-2612-001').some((row) => row.id === 'ST-2612-0002')).toBe(true)
    labels = rowOf(wrapper, 'ST-2612-0002').findAll('button').map((button) => button.text())
    expect(labels).not.toContain('启用')
    expect(labels).toContain('停用')
    wrapper.unmount()
  })

  it('作废是终态：空原因拒绝、不可重复作废、不可再停用', () => {
    expect(() => voidDemoStyle('ST-2612-0003', '')).toThrow('请填写作废原因')
    voidDemoStyle('ST-2612-0003', '该色不再使用')
    expect(() => voidDemoStyle('ST-2612-0003', '再次作废')).toThrow('不可重复作废')
    expect(() => disableDemoStyle('ST-2612-0003', '停用')).toThrow('已作废')
    expect(() => activateDemoStyle('ST-2612-0003')).toThrow('已作废')
  })
})
