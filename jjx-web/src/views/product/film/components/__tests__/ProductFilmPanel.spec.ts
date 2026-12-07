import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ProductFilmPanel from '../ProductFilmPanel.vue'

const api = vi.hoisted(() => ({ versions: vi.fn() }))
vi.mock('@/api/product/film', () => ({
  filmVersionApi: { versions: api.versions },
}))

const films = [
  {
    filmId: 1,
    filmCode: 'PF-2612-001',
    filmName: '面板菲林',
    filmType: 'OVERLAY',
    filmTypeName: '面板菲林',
    productId: 9,
    productCode: 'P009',
    productName: '面板产品',
    version: '1',
    isCurrent: 1,
    isCurrentName: '当前版本',
    isReleased: 1,
    approveStatus: 3,
    approveStatusName: '已批准',
  },
]

beforeEach(() => {
  vi.clearAllMocks()
})

describe('产品详情菲林面板当前版本', () => {
  it('「当前版本」列显示产品已发布菲林版本号', async () => {
    api.versions.mockResolvedValue({
      data: {
        master: { masterId: 3, productId: 9, revision: 1 },
        records: [
          { versionId: 12, versionNo: 3, status: 'PUBLISHED', revision: 0 },
          { versionId: 11, versionNo: 2, status: 'SUPERSEDED', revision: 1 },
        ],
        total: 2,
      },
    })
    const wrapper = mount(ProductFilmPanel, { props: { films } })
    await flushPromises()
    expect(api.versions).toHaveBeenCalledWith(9, { pageNum: 1, pageSize: 50 })
    expect(wrapper.text()).toContain('已发布 V3')
    wrapper.unmount()
  })

  it('未建主档或读取失败时显示未发布，不抛异常', async () => {
    api.versions.mockRejectedValue(Object.assign(new Error('产品尚未建立菲林主档'), { bizCode: 404 }))
    const wrapper = mount(ProductFilmPanel, { props: { films } })
    await flushPromises()
    expect(wrapper.text()).toContain('未发布')
    expect(wrapper.text()).not.toContain('已发布 V')
    wrapper.unmount()
  })
})
