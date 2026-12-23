import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { defineComponent } from 'vue'
import CurrentPlateInfo from '../CurrentPlateInfo.vue'
import { useCurrentPlates } from '../useCurrentPlates'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'

const api = vi.hoisted(() => ({ getPrintPlate: vi.fn(), getPrintFrame: vi.fn() }))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: api }))
const sources = [{ filmId: 31, filmNo: 'FL-001', versionId: 21, artworkNo: 'PW-001', versionNo: 'V1', styles: [{ styleNo: 'A', name: '正面', inkColor: 'RED' }] },
  { filmId: 32, filmNo: 'FL-002', versionId: 22, styles: [{ styleNo: 'B', name: '背面', inkColor: 'BLUE' }] }]
const plate = { plateId: 41, frameId: 5, plateNo: 'PL-001', status: ScreenPlateStatusEnum.PENDING.value, sourcesJson: JSON.stringify(sources), history: [{ actionType: 'create', afterStatus: ScreenPlateStatusEnum.PENDING.value, operator: 'maker' }] }
const frame = { frameId: 5, stretchId: 7, stretches: [{ stretchId: 7, tensionNcm: 20 }] }
const row = { frameId: 5, plateId: 41, stretchId: 7 }
function render(data = plate, compact = false) {
  return shallowMount(CurrentPlateInfo, { props: { plate: data, compact }, global: { renderStubDefaultSlot: true, stubs: { ElTable: { name: 'ElTable', props: ['data'], template: '<div/>' } } } })
}
beforeEach(() => {
  vi.clearAllMocks()
  api.getPrintPlate.mockImplementation(async (id: number) => ({ data: { ...plate, plateId: id, frameId: id - 36 } }))
  api.getPrintFrame.mockResolvedValue({ data: frame })
})

describe('当前网版展示', () => {
  it('明确待检验不可选，多张菲林的名称色号真实显示，保留网版检验记录', () => {
    const w = render()
    expect(w.text()).toContain('待检验')
    expect(w.text()).toContain('框体正常不代表网版已放行')
    for (const value of ['FL-001', 'FL-002', '正面', '背面', 'RED', 'BLUE']) expect(w.text()).toContain(value)
    expect(w.findComponent({ name: 'ElTable' }).props('data')).toEqual(plate.history)
    w.unmount()
  })
  it('已放行展示实际操作人和时间，来源异常不能伪装成正常样式', async () => {
    const w = render({ ...plate, status: ScreenPlateStatusEnum.RELEASED.value, releasedBy: 'inspector', releasedTime: '2026-11-28 12:00' } as any)
    expect(w.text()).toContain('inspector'); expect(w.text()).toContain('2026-11-28 12:00')
    expect(w.text()).not.toContain('暂不可用于工艺路线')
    await w.setProps({ plate: { ...plate, sourcesJson: '[{"styles":[null]}]' } })
    expect(w.find('el-alert-stub').attributes('title')).toBe('菲林样式资料格式异常')
    w.unmount()
  })
  it('展示真实生产/打样占用、逐行版本与异常，不把缺失伪装空闲', () => {
    const usage = {
      state: 'IN_USE',
      production: [{ orderNo: 'WO-301', processName: '印刷', startTime: '2026-12-23 09:30:45' }],
      samples: [{ orderNo: 'SO-501', roundNo: 2, processName: '打样印刷' }],
      anomalies: ['同时存在生产占用与打样占用'],
    }
    const sourcesWithVersions = [
      { model: 'FILM', copyId: 31, filmNo: 'FL-001', filmVersionNo: 6, styles: [{ styleId: 1, styleNo: 'A', name: '正面', inkColor: 'RED' }] },
      { model: 'FILM', copyId: 32, impositionNo: 'IM-1', styles: [{ styleId: 2, styleNo: 'B', name: '背面', inkColor: 'BLUE', versionNo: 2 }] },
    ]
    const w = render({ ...plate, sourcesJson: JSON.stringify(sourcesWithVersions), usage })
    for (const value of ['WO-301', '印刷', 'SO-501', '打样印刷', 'V6', 'V2']) expect(w.text()).toContain(value)
    expect(w.find('el-alert-stub').attributes('title')).toBe('异常原因：同时存在生产占用与打样占用')
    expect(w.findComponent({ name: 'ElTable' }).props('data')).toEqual(plate.history)
    w.unmount()
  })
  it('占用缺失明确提示，不显示为空闲', () => {
    const w = render({ ...plate, usage: null })
    expect(w.text()).toContain('占用未记录')
    expect(w.text()).toContain('占用资料未记录')
    expect(w.text()).not.toContain('空闲')
    w.unmount()
  })
  it('列表摘要与详情区分，旧网版没有来源时明确未记录', async () => {
    const w = render(plate, true)
    expect(w.text()).toContain('FL-001'); expect(w.text()).toContain('背面')
    expect(w.text()).not.toContain('检验记录')
    await w.setProps({ plate: { ...plate, sourcesJson: null } })
    expect(w.text()).toContain('未记录菲林样式'); w.unmount()
  })
})

describe('当前页资料补读', () => {
  function host() {
    let data!: ReturnType<typeof useCurrentPlates>
    const w = shallowMount(defineComponent({ setup() { data = useCurrentPlates(); return () => null } }))
    return { w, data }
  }
  it('新列表整页摘要不逐行发请求，仍校验身份且手动重试读取新鲜详情', async () => {
    const { w, data } = host()
    await data.load(Array.from({ length: 20 }, (_, index) => ({ frameId: 5 + index, plateId: 41 + index, stretchId: 7 + index,
      currentPlate: { ...plate, plateId: 41 + index, frameId: 5 + index }, currentStretch: { stretchId: 7 + index, tensionNcm: 20 } })))
    expect(api.getPrintPlate).not.toHaveBeenCalled(); expect(api.getPrintFrame).not.toHaveBeenCalled()
    expect(Object.keys(data.states.value)).toHaveLength(20)
    expect(data.stretches.value[5].stretch.tensionNcm).toBe(20)
    await data.retry(row); expect(api.getPrintPlate).toHaveBeenCalledOnce()
    await data.load([{ ...row, currentPlate: { ...plate, frameId: 999 }, currentStretch: null }])
    expect(data.states.value[41].error).toContain('不一致')
    expect(data.stretches.value[5].error).toContain('已变化')
    expect(api.getPrintFrame).not.toHaveBeenCalled()
    w.unmount()
  })
  it('只读当前页关联资料，框版对应检查，失败可单独重试', async () => {
    const { w, data } = host()
    api.getPrintPlate.mockRejectedValueOnce(new Error('offline'))
    await data.load([row, { frameId: 6 }])
    expect(api.getPrintPlate).toHaveBeenCalledOnce(); expect(api.getPrintFrame).toHaveBeenCalledOnce()
    expect(data.states.value[41].error).toBe('offline'); expect(data.stretches.value[5].stretch.tensionNcm).toBe(20)
    await data.retry(row); expect(data.states.value[41].plate.plateNo).toBe('PL-001')
    api.getPrintPlate.mockResolvedValueOnce({ data: { ...plate, frameId: 999 } })
    await data.retry(row); expect(data.states.value[41].plate).toBeUndefined(); expect(data.states.value[41].error).toContain('不一致')
    api.getPrintFrame.mockRejectedValueOnce(new Error('stretch offline')); await data.retryStretch(row)
    expect(data.stretches.value[5].error).toBe('stretch offline')
    await data.retryStretch(row); expect(data.stretches.value[5].stretch.tensionNcm).toBe(20); w.unmount()
  })
  it('分页和卸载立即丢弃旧结果，空页不继续补读', async () => {
    const { w, data } = host()
    let finish!: (value: any) => void
    api.getPrintPlate.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const first = data.load([{ frameId: 5, plateId: 41 }])
    await data.load([]); finish({ data: plate }); await first
    expect(data.states.value).toEqual({})
    api.getPrintPlate.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const second = data.load([{ frameId: 5, plateId: 41 }]); w.unmount()
    finish({ data: plate }); await second; expect(data.states.value).toEqual({})
  })
  it('整页关联请求并发最多四个，切页后不继续旧页队列', async () => {
    const { w, data } = host()
    const finishes: ((value: any) => void)[] = []
    api.getPrintPlate.mockImplementation(() => new Promise(resolve => finishes.push(resolve)))
    const first = data.load(Array.from({ length: 12 }, (_, index) => ({ plateId: 41 + index, frameId: 5 + index })))
    await flushPromises(); expect(api.getPrintPlate).toHaveBeenCalledTimes(4)
    await data.load([]); finishes.forEach((finish, index) => finish({ data: { ...plate, plateId: 41 + index, frameId: 5 + index } }))
    await first; expect(api.getPrintPlate).toHaveBeenCalledTimes(4); w.unmount()
  })
})
