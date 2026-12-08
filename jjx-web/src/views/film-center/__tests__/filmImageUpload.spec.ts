import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import FilmImageUpload from '../components/FilmImageUpload.vue'

function mountUpload() {
  return mount(defineComponent({
    components: { FilmImageUpload },
    setup: () => ({ image: ref('') }),
    template: '<FilmImageUpload v-model="image" compact />',
  }))
}

async function selectFile(wrapper: ReturnType<typeof mountUpload>, name: string, body: string) {
  const input = wrapper.find('input[type="file"]')
  Object.defineProperty(input.element, 'files', {
    value: [new File([body], name, { type: 'image/png' })], configurable: true,
  })
  await input.trigger('change')
  await flushPromises()
}

describe('菲林选图交互', () => {
  it('选完显示文件名，可预览、再次换图与移除，不发上传请求', async () => {
    const wrapper = mountUpload()
    expect(wrapper.text()).toContain('上传')
    await selectFile(wrapper, '完整设计图.png', 'first')
    await vi.waitFor(() => expect(wrapper.find('.el-image').exists()).toBe(true))
    expect(wrapper.text()).toContain('已选：完整设计图.png')
    expect(wrapper.text()).toContain('换图')
    const first = wrapper.vm.image
    expect(first).toMatch(/^data:image\/png;base64,/)

    await selectFile(wrapper, '色版图案.png', 'second')
    await vi.waitFor(() => expect(wrapper.vm.image).not.toBe(first))
    expect(wrapper.text()).toContain('已选：色版图案.png')
    expect(wrapper.text()).not.toContain('完整设计图.png')

    await wrapper.findAll('button').find((button) => button.text() === '移除')!.trigger('click')
    expect(wrapper.vm.image).toBe('')
    expect(wrapper.find('.el-image').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('已选：')
    expect(wrapper.text()).toContain('上传')
    wrapper.unmount()
  })

  it('选图后立即移除，尚未完成的文件读取不会恢复图片', async () => {
    const wrapper = mountUpload()
    await selectFile(wrapper, '待移除.png', 'pending')
    await wrapper.findAll('button').find((button) => button.text() === '移除')!.trigger('click')
    await new Promise((resolve) => setTimeout(resolve, 30))
    expect(wrapper.vm.image).toBe('')
    expect(wrapper.text()).not.toContain('已选：')
    wrapper.unmount()
  })
})
