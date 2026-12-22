/**
 * 卡 dev-20261218-012：色版库挑选按机种（产品）过滤。
 *
 * 覆盖：
 * 1）入口传 productId 时弹窗默认按当前机种查询，结果只含该机种；
 * 2）机种控件可切换机种，清空机种后不传 productId，恢复跨产品查询；
 * 3）不传 productId 时保持原跨产品查询（菲林中心入口行为不变）。
 */
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import FilmStylePickerDialog from '../FilmStylePickerDialog.vue'
import ProductPicker from '@/components/Selector/ProductPicker.vue'
import type { FilmStyleLibraryRow } from '@/api/product/film'

const api = vi.hoisted(() => ({
  styleLibrary: vi.fn(),
  info: vi.fn(),
  search: vi.fn(),
  styleProducts: vi.fn(),
}))
vi.mock('@/api/product/filmStyleProducts', () => ({ searchFilmStyleProducts: api.styleProducts }))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmModelApi: {
      ...actual.filmModelApi,
      styleLibrary: api.styleLibrary,
    },
  }
})
vi.mock('@/api/product', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product')>()
  return {
    ...actual,
    productApi: { ...actual.productApi, info: api.info, search: api.search },
  }
})

const ROWS: FilmStyleLibraryRow[] = [
  {
    styleId: 20, styleNo: 'ST-20', name: '反印黑色', colorNo: '9001', status: 'ACTIVE',
    productId: 1, productCode: 'P1', productName: '产品1',
  },
]

const GLOBAL = {
  stubs: {
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>',
    },
  },
}

function mountDialog(productId?: number | null) {
  return mount(FilmStylePickerDialog, {
    props: { modelValue: false, selectedIds: [], productId },
    global: GLOBAL,
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  api.styleLibrary.mockResolvedValue({
    data: { records: ROWS, total: ROWS.length, pageNum: 1, pageSize: 10 },
  })
  api.info.mockResolvedValue({ code: 200, data: { productId: 1, productCode: 'P1', productName: '产品1' } })
  api.search.mockResolvedValue({ code: 200, data: [] })
  api.styleProducts.mockResolvedValue({ code: 200, data: [{ productId: 2, productCode: 'GF-002-MEOO', productName: '开发中产品' }] })
})

describe('色版库挑选机种过滤（dev-20261218-012）', () => {
  it('默认按传入机种查询；可切换机种，清空机种恢复跨产品', async () => {
    const wrapper = mountDialog(1)
    await wrapper.setProps({ modelValue: true })
    await flushPromises()

    expect(api.styleLibrary).toHaveBeenLastCalledWith({
      keyword: undefined,
      productId: 1,
      pageNum: 1,
      pageSize: 10,
    })
    const productPicker = wrapper.findComponent(ProductPicker)
    expect(productPicker.exists()).toBe(true)
    expect(productPicker.props('modelValue')).toBe(1)

    productPicker.vm.$emit('update:modelValue', 2)
    productPicker.vm.$emit('change', 2, { productId: 2, productCode: 'P2', productName: '产品2' })
    await nextTick()
    await flushPromises()
    expect(api.styleLibrary).toHaveBeenLastCalledWith({
      keyword: undefined,
      productId: 2,
      pageNum: 1,
      pageSize: 10,
    })

    productPicker.vm.$emit('update:modelValue', null)
    productPicker.vm.$emit('change', null, null)
    await nextTick()
    await flushPromises()
    expect(api.styleLibrary).toHaveBeenLastCalledWith({
      keyword: undefined,
      pageNum: 1,
      pageSize: 10,
    })
    wrapper.unmount()
  })

  it('未传 productId 时保持跨产品查询且不限制机种', async () => {
    const wrapper = mountDialog()
    await wrapper.setProps({ modelValue: true })
    await flushPromises()

    expect(api.styleLibrary).toHaveBeenLastCalledWith({
      keyword: undefined,
      pageNum: 1,
      pageSize: 10,
    })
    expect(wrapper.findComponent(ProductPicker).props('modelValue')).toBeNull()
    wrapper.unmount()
  })
})

it('共版入口使用来源产品搜索并按选择机种过滤，清空恢复跨产品', async () => {
 const wrapper=mount(FilmStylePickerDialog,{props:{modelValue:true,selectedIds:[],purpose:'co-plate',single:true},global:GLOBAL})
 await flushPromises()
 const picker=wrapper.findComponent(ProductPicker)
 expect(picker.props('searchMethod')).toBe(api.styleProducts)
 picker.findComponent({name:'ElSelect'}).vm.$emit('focus');await flushPromises()
 expect(api.styleProducts).toHaveBeenCalledWith('',undefined);expect(api.search).not.toHaveBeenCalled()
 picker.vm.$emit('update:modelValue',2);picker.vm.$emit('change',2,{productId:2});await flushPromises()
 expect(api.styleLibrary).toHaveBeenLastCalledWith(expect.objectContaining({productId:2,pageNum:1}))
 picker.vm.$emit('update:modelValue',null);picker.vm.$emit('change',null,null);await flushPromises()
 expect(api.styleLibrary).toHaveBeenLastCalledWith({keyword:undefined,pageNum:1,pageSize:10})
 wrapper.unmount()
})
