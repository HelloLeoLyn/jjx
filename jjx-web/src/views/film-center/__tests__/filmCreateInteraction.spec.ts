import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Products from '../products/index.vue'
import FilmImageUpload from '../components/FilmImageUpload.vue'
import { filmCenterStore, productStyles, resetFilmDemoData } from '../mock'

vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))

beforeEach(resetFilmDemoData)

function openCreate() {
  const wrapper = mount(Products, { global: { stubs: {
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

describe('新建菲林上传与色版表格', () => {
  it('色版行表格按弹性列宽铺满，表内不出现产品列，标签保留110px', async () => {
    const { wrapper } = openCreate()
    await nextTick()
    const dialog = wrapper.find('[aria-label="新建菲林"]')
    const table = dialog.find('.create-style-table')
    const columns = table.findAllComponents({ name: 'ElTableColumn' })
    expect(columns.map((column) => [column.props('label'), column.props('width') || column.props('minWidth')])).toEqual([
      ['名称', '165'], ['色号', '110'], ['历史油墨记录', '115'], ['印法', '110'],
      ['表面效果', '120'], ['目数', '120'], ['色版图片', '140'], ['操作', '130'],
    ])
    const tableComponent = dialog.findComponent({ name: 'ElTable' })
    expect(tableComponent.props('fit')).not.toBe(false)
    expect(tableComponent.props('scrollbarAlwaysOn')).toBe(false)
    expect(columns.filter((column) => column.props('minWidth')).map((column) => column.props('label')))
      .toEqual(['名称', '色号', '印法', '表面效果', '目数'])
    expect(table.attributes('scrollbar-always-on')).toBeUndefined()
    expect(dialog.text()).not.toContain('样式')
    expect(dialog.find('.el-form-item__label').attributes('style')).toContain('110px')
    wrapper.unmount()
  })

  it('母图和行图选完显示文件名；换图、移除、复制后按现有校验建档', async () => {
    const { wrapper, state } = openCreate()
    await nextTick()
    state.form.productCode = 'P-2612-003'
    state.onProductChange('P-2612-003')
    state.form.rows[0].name = '覆黑'
    await flushPromises()
    const uploads = wrapper.find('[aria-label="新建菲林"]').findAllComponents(FilmImageUpload)
    expect(uploads).toHaveLength(2)
    await selectImage(uploads[0].find('input[type="file"]'), '母图.png')
    await selectImage(uploads[1].find('input[type="file"]'), '覆黑.png')
    await vi.waitFor(() => expect(state.form.designImage && state.form.rows[0].image).toBeTruthy())
    expect(uploads[0].text()).toContain('已选：母图.png')
    expect(uploads[1].text()).toContain('已选：覆黑.png')

    await uploads[1].findAll('button').find((button) => button.text() === '移除')!.trigger('click')
    state.submitCreate()
    expect(filmCenterStore.products.some((product) => product.id === 'P-2612-003')).toBe(false)
    await selectImage(uploads[1].find('input[type="file"]'), '覆黑换图.png')
    await vi.waitFor(() => expect(state.form.rows[0].image).toBeTruthy())
    expect(uploads[1].text()).toContain('已选：覆黑换图.png')
    state.copyRow(state.form.rows[0])
    state.submitCreate()
    expect(productStyles('P-2612-003')).toHaveLength(2)
    expect(productStyles('P-2612-003').every((row) => row.image === state.form.rows[0].image)).toBe(true)
    expect(filmCenterStore.products.filter((product) => product.id === 'P-2612-003')).toHaveLength(1)
    state.submitCreate()
    expect(filmCenterStore.products.filter((product) => product.id === 'P-2612-003')).toHaveLength(1)
    wrapper.unmount()
  })
})
