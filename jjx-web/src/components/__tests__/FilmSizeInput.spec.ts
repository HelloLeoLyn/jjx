import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import FilmSizeInput from '../FilmSizeInput.vue'
import {
  FILM_SIZE_LEGACY_MESSAGE,
  formatFilmSize,
  parseFilmSize,
  toFilmDimension,
} from '../filmSize'

function sizeFields(wrapper: any) {
  return wrapper.findAllComponents({ name: 'ElInputNumber' })
}

function values(wrapper: any) {
  return sizeFields(wrapper).map((field: any) => field.props('modelValue'))
}

describe('菲林尺寸解析（任务码 dev-20261212-011）', () => {
  it('兼容星号、x、×、✕、mm 后缀和空格的旧写法', () => {
    for (const raw of [
      '300*400',
      '300x400',
      '300X400',
      '300×400',
      '300 ✕ 400',
      '300 mm * 400 mm',
      '300mm×400mm',
      '  300 * 400  ',
    ]) {
      expect(parseFilmSize(raw), raw).toEqual({ width: 300, height: 400 })
    }
  })

  it('非两位整数、带小数、0 值和空值都算无法识别', () => {
    for (const raw of ['', '   ', 'A4', '300', '300*', '*400', '300.5*400', '300*0.5', '0*400', '300*0', '300*400*200', '300mm']) {
      expect(parseFilmSize(raw), raw).toBeNull()
    }
    expect(parseFilmSize(undefined)).toBeNull()
    expect(parseFilmSize(null)).toBeNull()
  })

  it('只输出规范 `宽*高`：星号、无空格、无单位', () => {
    expect(formatFilmSize({ width: 300, height: 400 })).toBe('300*400')
  })

  it('非正整数不当作尺寸', () => {
    expect(toFilmDimension(300)).toBe(300)
    expect(toFilmDimension(0)).toBeUndefined()
    expect(toFilmDimension(-5)).toBeUndefined()
    expect(toFilmDimension(300.5)).toBeUndefined()
    expect(toFilmDimension(undefined)).toBeUndefined()
  })
})

describe('FilmSizeInput 组件', () => {
  it('旧值回填宽高，并把 v-model 规范成 `宽*高`', async () => {
    const host = mount(
      defineComponent({
        components: { FilmSizeInput },
        setup() {
          const size = ref('300 × 200 mm')
          return { size }
        },
        template: '<FilmSizeInput v-model="size" />',
      })
    )
    await flushPromises()
    expect((host.vm as any).size).toBe('300*200')
    expect(values(host)).toEqual([300, 200])
    expect(host.text()).toContain('×')
    expect(host.text()).toContain('mm')
  })

  it('已是规范值时不再重复输出', async () => {
    const wrapper = mount(FilmSizeInput, { props: { modelValue: '300*400' } })
    await flushPromises()
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('旧串无法识别时清空宽高并提示，不静默保留旧串', async () => {
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation((() => undefined) as any)
    const host = mount(
      defineComponent({
        components: { FilmSizeInput },
        setup() {
          const size = ref('A4 幅面')
          return { size }
        },
        template: '<FilmSizeInput v-model="size" />',
      })
    )
    await flushPromises()
    expect(warning).toHaveBeenCalledWith(FILM_SIZE_LEGACY_MESSAGE)
    expect((host.vm as any).size).toBe('')
    expect(values(host)).toEqual([undefined, undefined])
    expect(host.text()).not.toContain('A4')
    warning.mockRestore()
  })

  it('宽高都填才输出 `宽*高`，清空一侧输出空串且不清掉另一侧', async () => {
    const wrapper = mount(FilmSizeInput, { props: { modelValue: '' } })
    await flushPromises()
    sizeFields(wrapper)[0].vm.$emit('update:modelValue', 300)
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    sizeFields(wrapper)[1].vm.$emit('update:modelValue', 400)
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['300*400'])

    await wrapper.setProps({ modelValue: '300*400' })
    sizeFields(wrapper)[0].vm.$emit('update:modelValue', undefined)
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([''])
    expect(sizeFields(wrapper)[1].props('modelValue')).toBe(400)
  })

  it('0 值按未填写处理，不会输出 `0*400`', async () => {
    const wrapper = mount(FilmSizeInput, { props: { modelValue: '300*400' } })
    await flushPromises()
    sizeFields(wrapper)[0].vm.$emit('update:modelValue', 0)
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([''])
  })

  it('外部清空（重置表单）时宽高一起清掉', async () => {
    const wrapper = mount(FilmSizeInput, { props: { modelValue: '300*400' } })
    await flushPromises()
    await wrapper.setProps({ modelValue: '' })
    expect(values(wrapper)).toEqual([undefined, undefined])
  })
})
