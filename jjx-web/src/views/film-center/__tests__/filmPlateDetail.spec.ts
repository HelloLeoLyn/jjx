import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Plates from '../plates/index.vue'
import { FilmCenterPlateStateEnum as PlateState } from '../enums'
import { filmCenterStore, resetFilmDemoData } from '../mock'

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({ useRouter: () => ({ push }) }))

const global = {
  stubs: {
    ElDrawer: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" class="plate-drawer"><h3>{{ title }}</h3><slot /></section>',
    },
  },
}

function stateOf(wrapper: ReturnType<typeof mount>): any {
  return (wrapper.vm as any).$.setupState
}

async function mountPlates() {
  const wrapper = mount(Plates, { global })
  await flushPromises()
  return wrapper
}

function rowByText(wrapper: ReturnType<typeof mount>, text: string) {
  return wrapper.findAll('.el-table__body .el-table__row').find((row) => row.text().includes(text))
}

async function clickButton(wrapper: ReturnType<typeof mount>, text: string, label: string) {
  const row = rowByText(wrapper, text)
  expect(row).toBeTruthy()
  const button = row!.findAll('button').find((item) => item.text() === label)
  expect(button).toBeTruthy()
  await button!.trigger('click')
}

beforeEach(() => {
  resetFilmDemoData()
  push.mockClear()
})

describe('网版页定稿', () => {
  it('列表显示网版号、覆盖色版、来源底片、状态与放行时间', async () => {
    const wrapper = await mountPlates()
    const headers = wrapper.findAll('.el-table__header th').map((th) => th.text())
    for (const label of ['网版号', '覆盖色版', '来源底片', '状态', '放行时间']) {
      expect(headers).toContain(label)
    }
    const plate = filmCenterStore.plates.find((row) => row.no === 'PL-2612-0001')!
    expect(wrapper.text()).toContain(plate.no)
    expect(wrapper.text()).toContain(plate.copyId)
    expect(wrapper.text()).toContain(plate.releasedAt!)
    wrapper.unmount()
  })

  it('详情抽屉显示覆盖色版、来源底片与版本、网版到变更单追溯链', async () => {
    const wrapper = await mountPlates()
    await clickButton(wrapper, 'PL-2612-0003', '详情')
    await flushPromises()

    const drawer = wrapper.find('.plate-drawer')
    expect(drawer.exists()).toBe(true)
    const text = drawer.text()
    expect(text).toContain('网版详情')
    expect(text).toContain('PL-2612-0003')
    expect(text).toContain('覆盖色版')
    expect(text).toContain('ST-2612-0003')
    expect(text).toContain('深灰')
    expect(text).toContain('CP-2612-0002')
    expect(text).toContain('V2')
    expect(text).toContain('C-2612-001')
    expect(text).toContain('追溯链')
    expect(text).toContain('网版 → 底片 → 色版行 → 版本/变更单')
    wrapper.unmount()
  })

  it('详情可跳到整链追溯并预选产品与来源底片', async () => {
    const wrapper = await mountPlates()
    await clickButton(wrapper, 'PL-2612-0001', '详情')
    await flushPromises()
    await wrapper.find('.detail-trace-link').trigger('click')

    expect(push).toHaveBeenCalledWith('/film-center/trace')
    expect(filmCenterStore.ui.focusCopyId).toBe('CP-2612-0001')
    expect(wrapper.vm.$.setupState.detailVisible).toBe(false)
    wrapper.unmount()
  })

  it('勾选实际覆盖色版生成网版，超出来源底片范围的色版被拒绝', async () => {
    const wrapper = await mountPlates()
    const state = stateOf(wrapper)
    const copy = filmCenterStore.copies.find((row) => row.no === 'CP-2612-0001')!
    expect(state.selectedCopyId).toBe(copy.id)
    expect(wrapper.findAll('.actual-covers .el-checkbox')).toHaveLength(copy.covers.length)

    const before = filmCenterStore.plates.length
    state.actualStyleIds = ['ST-2612-0004']
    state.expose()
    await flushPromises()
    expect(filmCenterStore.plates).toHaveLength(before)

    state.actualStyleIds = ['ST-2612-0002']
    state.expose()
    await flushPromises()
    const created = filmCenterStore.plates[0]
    expect(created.covers.map((row) => row.styleId)).toEqual(['ST-2612-0002'])
    expect(filmCenterStore.plates).toHaveLength(before + 1)
    wrapper.unmount()
  })

  it('洗版与报废只改状态，来源底片、覆盖色版与放行时间保持不变', async () => {
    const wrapper = await mountPlates()
    const plate = filmCenterStore.plates.find((row) => row.no === 'PL-2612-0001')!
    const snapshot = JSON.stringify({
      covers: plate.covers,
      copyId: plate.copyId,
      createdAt: plate.createdAt,
      releasedAt: plate.releasedAt,
    })

    await clickButton(wrapper, plate.no, '洗版')
    await flushPromises()
    expect(plate.status).toBe(PlateState.WASHED.value)
    expect(rowByText(wrapper, plate.no)!.text()).toContain('已洗版')
    expect(
      JSON.stringify({
        covers: plate.covers,
        copyId: plate.copyId,
        createdAt: plate.createdAt,
        releasedAt: plate.releasedAt,
      })
    ).toBe(snapshot)

    await clickButton(wrapper, plate.no, '报废')
    await flushPromises()
    expect(plate.status).toBe(PlateState.SCRAPPED.value)
    expect(plate.history?.map((event) => event.to)).toEqual([PlateState.WASHED.value, PlateState.SCRAPPED.value])
    expect(plate.washedAt).toBeTruthy()
    expect(plate.scrappedAt).toBeTruthy()
    expect(
      JSON.stringify({
        covers: plate.covers,
        copyId: plate.copyId,
        createdAt: plate.createdAt,
        releasedAt: plate.releasedAt,
      })
    ).toBe(snapshot)
    wrapper.unmount()
  })

  it('洗版后详情仍显示原放行时间与来源底片，并记录状态变更', async () => {
    const wrapper = await mountPlates()
    const plate = filmCenterStore.plates.find((row) => row.no === 'PL-2612-0002')!
    await clickButton(wrapper, plate.no, '洗版')
    await flushPromises()
    await clickButton(wrapper, plate.no, '详情')
    await flushPromises()

    const text = wrapper.find('.plate-drawer').text()
    expect(text).toContain(plate.releasedAt!)
    expect(text).toContain(plate.copyId)
    expect(text).toContain('已洗版')
    expect(text).toContain('洗版时间')
    wrapper.unmount()
  })
})
