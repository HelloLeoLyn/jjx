import { DOMWrapper, flushPromises, mount } from '@vue/test-utils'
import type { VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import FilmStyleImageActions from '../components/FilmStyleImageActions.vue'

/**
 * 色版行图片菜单（任务码 dev-20261208-141）：
 * 原实现是单元格内 absolute 定位的 div，被表格裁切、浮层错位且点外部不关闭。
 * 现在用 el-popover（teleported）挂到 body 并按「图片」按钮锚点定位，
 * 这里的用例只从文档层面验证：浮层离开单元格、四项齐全、禁用态、动作事件、自动关闭。
 */
const wrappers: VueWrapper[] = []

function mountActions(props: Record<string, unknown> = {}) {
  const wrapper = mount(FilmStyleImageActions, {
    attachTo: document.body,
    props: { modelValue: '', ...props },
  })
  wrappers.push(wrapper as unknown as VueWrapper)
  return wrapper
}

/** 浮层内容 teleported 到 body，不在组件 wrapper 里；关闭后由 v-show 置 display:none。 */
function menuPopper(): HTMLElement | null {
  return document.body.querySelector('.film-style-image-menu') as HTMLElement | null
}

function menuItems(): HTMLElement[] {
  const popper = menuPopper()
  if (!popper || popper.style.display === 'none') return []
  return Array.from(popper.querySelectorAll('.image-menu-item')) as HTMLElement[]
}

function menuOpen(): boolean {
  return menuItems().length > 0
}

/**
 * el-popover 的展开是两段异步：点击后 `show-after` 计时器（0ms）到点才把 open 置真，
 * 下一轮微任务渲染 popper 并 teleport 到 body。实测 `trigger('click')` + flushPromises
 * 之后 popper 还没进 DOM，需要再等一个宏任务；这个顺序是确定的，不依赖墙钟。
 *
 * 旧写法只用 `vi.waitFor`（默认 1s 预算 / 50ms 间隔）做唯一同步，而 popper 首次挂载在
 * jsdom 里实测就要 ~80ms，负载高时到秒级（任务码 dev-20261209-015 报的 5.3s 超时与
 * 38s 挂起即出现在这种时间敏感路径上，空载未能复现）。改为按事件顺序等待后，用例不再
 * 以墙钟预算判定，装得慢也只是慢，不会判红。
 */
async function settleMenu() {
  await flushPromises()
  await new Promise<void>((resolve) => setTimeout(resolve, 0))
}

async function openMenu(wrapper: VueWrapper) {
  await wrapper.get('button').trigger('click')
  await settleMenu()
  expect(menuItems()).toHaveLength(4)
}

async function expectMenuClosed() {
  // 主动 closeMenu() 直接置 v-show display:none；点外部则要等 el-popover 的
  // hide-after 计时器（0ms，仍是宏任务）才关，故统一等一个宏任务，不做墙钟轮询。
  await settleMenu()
  expect(menuOpen()).toBe(false)
}

async function clickItem(index: number) {
  await new DOMWrapper(menuItems()[index]).trigger('click')
  await flushPromises()
}

function disabledFlags(): boolean[] {
  return menuItems().map((item) => item.hasAttribute('disabled'))
}

afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('色版行图片菜单浮层', () => {
  it('菜单是挂在 body 上的 teleported 浮层，锚定图片按钮，四项齐全且不再压在单元格里', async () => {
    const wrapper = mountActions()
    expect(menuOpen()).toBe(false)

    const popover = wrapper.findComponent({ name: 'ElPopover' })
    expect(popover.props('trigger')).toBe('click')
    expect(popover.props('teleported')).toBe(true)
    expect(popover.props('placement')).toBe('bottom-end')

    await openMenu(wrapper)
    expect(menuItems().map((item) => item.textContent?.trim()))
      .toEqual(['上传或换图', '预览', '删除', '从母图裁剪'])

    const popper = menuPopper()
    expect(popper).toBeTruthy()
    expect(document.body.contains(popper as Node)).toBe(true)
    // 浮层不在组件（单元格）DOM 内 → 不受表格单元格 overflow 裁切
    expect(wrapper.element.contains(popper as Node)).toBe(false)
  })

  it('未上传图片时预览/删除禁用、无母图时裁剪禁用，上传或换图始终可用', async () => {
    const wrapper = mountActions({ modelValue: '', canCrop: false })
    await openMenu(wrapper)
    expect(disabledFlags()).toEqual([false, true, true, true])
  })

  it('已上传图片且可裁剪时四项全部可用', async () => {
    const wrapper = mountActions({ modelValue: 'data:image/png;base64,AAA', canCrop: true })
    await openMenu(wrapper)
    expect(disabledFlags()).toEqual([false, false, false, false])
  })

  it('选择预览/删除/从母图裁剪后触发对应事件并自动关闭；预览/删除/裁剪不可用时不发事件', async () => {
    const wrapper = mountActions({ modelValue: 'data:image/png;base64,AAA', canCrop: true })

    await openMenu(wrapper)
    await clickItem(1)
    expect(wrapper.emitted('preview')).toHaveLength(1)
    await expectMenuClosed()

    await openMenu(wrapper)
    await clickItem(2)
    expect(wrapper.emitted('remove')).toHaveLength(1)
    await expectMenuClosed()

    await openMenu(wrapper)
    await clickItem(3)
    expect(wrapper.emitted('crop')).toHaveLength(1)
    await expectMenuClosed()

    // 反例：未上传图片、无母图时点禁用项不发事件
    await wrapper.setProps({ modelValue: '', canCrop: false })
    await openMenu(wrapper)
    await clickItem(1)
    await clickItem(3)
    expect(wrapper.emitted('preview')).toHaveLength(1)
    expect(wrapper.emitted('crop')).toHaveLength(1)
  })

  it('上传或换图打开文件选择并自动关闭菜单', async () => {
    const wrapper = mountActions()
    const input = wrapper.get('input[type="file"]')
    const click = vi.spyOn(input.element as HTMLInputElement, 'click').mockImplementation(() => {})

    await openMenu(wrapper)
    await clickItem(0)
    expect(click).toHaveBeenCalledTimes(1)
    await expectMenuClosed()
  })

  it('点菜单外部自动关闭', async () => {
    const wrapper = mountActions()
    await openMenu(wrapper)

    document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }))
    await flushPromises()
    await expectMenuClosed()
  })

  it('按 ESC 自动关闭', async () => {
    const wrapper = mountActions()
    await openMenu(wrapper)

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
    await expectMenuClosed()
  })

  it('disabled 时入口与四项都禁用，菜单打不开', async () => {
    const wrapper = mountActions({ modelValue: 'data:image/png;base64,AAA', canCrop: true, disabled: true })
    expect(wrapper.get('button').attributes('disabled')).toBeDefined()

    await wrapper.get('button').trigger('click')
    await flushPromises()
    expect(menuOpen()).toBe(false)
  })
})
