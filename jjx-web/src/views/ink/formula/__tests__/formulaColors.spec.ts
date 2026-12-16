import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { colorArchiveApi } from '@/api/engineering/colorSample'
import { useFormulaColors } from '../composables/useFormulaColors'

vi.mock('@/api/engineering/colorSample', () => ({ colorArchiveApi: { list: vi.fn() } }))
const wrappers: ReturnType<typeof mount>[] = []
function render() {
  let colors!: ReturnType<typeof useFormulaColors>
  const w = mount(
    defineComponent({
      setup() {
        colors = useFormulaColors()
        return () => null
      },
    })
  )
  wrappers.push(w)
  return { w, colors }
}
function page(records: Record<string, unknown>[], total = records.length) {
  return { data: { records, total } } as never
}
beforeEach(() => {
  vi.resetAllMocks()
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
})

describe('配方库档案色样读取', () => {
  it('当前页去重与缓存复用，含停用档案；近似色号不能串色', async () => {
    vi.mocked(colorArchiveApi.list).mockResolvedValue(
      page([
        { code: 'RAL 10000', hex: '#FFFFFF', active: true },
        { code: 'RAL 1000', hex: '#CDBA88', active: false },
      ])
    )
    const { colors } = render()
    await colors.loadColors(['RAL 1000', ' ral 1000 '])
    await colors.loadColors(['RAL 1000'])
    expect(colorArchiveApi.list).toHaveBeenCalledTimes(1)
    expect(colorArchiveApi.list).toHaveBeenCalledWith({
      keyword: 'RAL 1000',
      pageNum: 1,
      pageSize: 100,
    })
    expect(colors.hexOf('RAL 1000')).toBe('#CDBA88')
  })
  it('C/U 空格写法归一，并检查后续页寻找精确档案', async () => {
    vi.mocked(colorArchiveApi.list)
      .mockResolvedValueOnce(page([{ code: '1032C', hex: '#000000' }], 101))
      .mockResolvedValueOnce(page([{ code: '032 C', hex: '#FF0000' }], 101))
    const { colors } = render()
    await colors.loadColors(['032c'])
    expect(colorArchiveApi.list).toHaveBeenLastCalledWith({
      keyword: '032',
      pageNum: 2,
      pageSize: 100,
    })
    expect(colors.hexOf('032 C')).toBe('#FF0000')
  })
  it('无色值与非法色值均保留空色样，查询失败后可以重试', async () => {
    vi.mocked(colorArchiveApi.list)
      .mockResolvedValueOnce(page([{ code: 'A', hex: '客户样卡' }]))
      .mockRejectedValueOnce(new Error('查询失败'))
      .mockResolvedValueOnce(page([{ code: 'B', hex: '#112233' }]))
    const { colors } = render()
    await colors.loadColors(['A'])
    expect(colors.hexOf('A')).toBeNull()
    await colors.loadColors(['B'])
    expect(colors.hexOf('B')).toBeUndefined()
    await colors.loadColors(['B'])
    expect(colors.hexOf('B')).toBe('#112233')
  })
  it('翻页并发响应各归对应色号，不能覆盖选择器刚带出的新色值', async () => {
    let resolve!: (value: never) => void
    vi.mocked(colorArchiveApi.list)
      .mockImplementationOnce(
        () =>
          new Promise((done) => {
            resolve = done
          })
      )
      .mockResolvedValueOnce(page([{ code: 'B', hex: '#BBBBBB' }]))
    const { colors } = render()
    const first = colors.loadColors(['A'])
    await flushPromises()
    await colors.loadColors(['B'])
    colors.remember('A', '#AABBCC')
    resolve(page([{ code: 'A', hex: '#AAAAAA' }]))
    await first
    expect(colors.hexOf('A')).toBe('#AABBCC')
    expect(colors.hexOf('B')).toBe('#BBBBBB')
  })
  it('最多四个色号并发查询，组件卸载后不再继续请求或回写', async () => {
    const resolves: ((value: never) => void)[] = []
    vi.mocked(colorArchiveApi.list).mockImplementation(
      () =>
        new Promise((done) => {
          resolves.push(done)
        })
    )
    const { w, colors } = render()
    const pending = colors.loadColors(['A', 'B', 'C', 'D', 'E', 'F'])
    const nextPage = colors.loadColors(['G', 'H'])
    await flushPromises()
    expect(colorArchiveApi.list).toHaveBeenCalledTimes(4)
    w.unmount()
    resolves.forEach((resolve) => resolve(page([{ code: 'A', hex: '#FFFFFF' }])))
    await Promise.all([pending, nextPage])
    expect(colorArchiveApi.list).toHaveBeenCalledTimes(4)
    expect(colors.hexOf('A')).toBeUndefined()
  })
})
