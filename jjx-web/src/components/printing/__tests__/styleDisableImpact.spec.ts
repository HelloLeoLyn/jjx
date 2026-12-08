import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Dialog from '../StyleDisableImpactDialog.vue'

const api = vi.hoisted(() => ({ disableImpact: vi.fn(), applyDisableImpact: vi.fn(), disableCandidates: vi.fn() }))
const messages = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn() }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('element-plus', async (original) => ({ ...(await original<typeof import('element-plus')>()), ElMessage: messages }))

const preview = {
  style: { styleId: 5, styleNo: 'ST5', name: '正面', status: 'ACTIVE', revision: 2 },
  productId: 1,
  groups: [
    { type: 'FILM', label: '档案', writable: true, items: [{ id: 1, no: 'PF-1', filmId: 1, filmNo: 'PF-1', editable: true, name: '面板', styleCount: 1, onlyThisStyle: true, allowedActions: ['REBIND'], recommended: 'REBIND' }] },
    { type: 'FILM_COPY', label: '实体片', writable: false, items: [] },
    { type: 'SCREEN_PLATE', label: '网版', writable: false, items: [] },
    { type: 'SPEC_VERSION', label: '规范版本', writable: false, items: [] },
    { type: 'ROUTING_ITEM', label: '工艺路线', writable: false, items: [] },
  ],
  summary: { FILM: 1, FILM_COPY: 0, SCREEN_PLATE: 0, SPEC_VERSION: 0, ROUTING_ITEM: 0 },
}

/**
 * 真实 el-dialog 在「挂载时 modelValue 已是 true」时只在 onMounted 里把自己打开，
 * 不会 emit open（Element Plus use-dialog 的 emit 只发生在 modelValue 变化的 watcher 里）。
 * 台账页用 v-if + v-model 挂载，因此这里刻意不再伪造 open 事件，否则用例会掩盖
 * 任务码 dev-20261208-133 的空白弹窗缺陷。
 */
const globalConfig = {
  directives: { loading: {} },
  stubs: {
    ElDialog: { props: ['modelValue'], template: '<aside v-if="modelValue"><slot/><slot name="footer"/></aside>' },
  },
}

function mountDialog() {
  return mount(Dialog, { props: { modelValue: true, styleId: 5 }, global: globalConfig })
}

function buttonByText(wrapper: any, text: string) {
  return wrapper.findAll('button').find((button: any) => button.text().includes(text))
}

beforeEach(() => {
  vi.clearAllMocks()
  api.disableImpact.mockResolvedValue({ data: preview })
  api.disableCandidates.mockResolvedValue({ data: { records: [{ styleId: 9, styleNo: 'ST9', name: '目标', status: 'ACTIVE', productId: 1 }], total: 1 } })
  api.applyDisableImpact.mockResolvedValue({ data: {} })
})

describe('样式停用影响确认', () => {
  it('打开即拉预览并按五组渲染', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    expect(api.disableImpact).toHaveBeenCalledWith(5)
    expect(wrapper.text()).toContain('ST5')
    expect(wrapper.text()).toContain('档案（1）')
    expect(wrapper.text()).toContain('实体片（0）')
    wrapper.unmount()
  })

  it('真实数据渲染样式号与状态、影响分组和停用原因输入', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    expect(wrapper.text()).toContain('ST5 · 已启用')
    expect(wrapper.text()).toContain('共 1 项影响')
    expect(wrapper.text()).toContain('档案（1）')
    expect(wrapper.find('textarea').exists()).toBe(true)
    expect(buttonByText(wrapper, '确认停用')!.attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })

  it('0 项影响仍渲染分组、无影响项与原因输入', async () => {
    api.disableImpact.mockResolvedValue({ data: { ...preview, groups: preview.groups.map((group) => ({ ...group, items: [] })) } })
    const wrapper = mountDialog()
    await flushPromises()
    expect(wrapper.text()).toContain('共 0 项影响')
    expect(wrapper.text()).toContain('ST5 · 已启用')
    expect(wrapper.text()).toContain('档案（0）')
    expect(wrapper.text()).toContain('无影响项')
    expect(wrapper.find('textarea').exists()).toBe(true)
    expect(buttonByText(wrapper, '确认停用')!.attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })

  it('预览失败展示错误信息与重试按钮，重试后渲染内容', async () => {
    api.disableImpact.mockRejectedValueOnce(new Error('网络断开，请稍后重试'))
    const wrapper = mountDialog()
    await flushPromises()
    expect(wrapper.text()).toContain('网络断开，请稍后重试')
    expect(buttonByText(wrapper, '确认停用')!.attributes('disabled')).toBeDefined()
    api.disableImpact.mockResolvedValueOnce({ data: preview })
    await buttonByText(wrapper, '重试')!.trigger('click')
    await flushPromises()
    expect(api.disableImpact).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('ST5 · 已启用')
    expect(buttonByText(wrapper, '确认停用')!.attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })

  it('加载中显示加载态并禁用确认停用', async () => {
    let resolvePreview: any
    api.disableImpact.mockImplementationOnce(() => new Promise((resolve) => { resolvePreview = resolve }))
    const wrapper = mountDialog()
    await flushPromises()
    expect(wrapper.text()).toContain('正在加载停用影响')
    expect(buttonByText(wrapper, '确认停用')!.attributes('disabled')).toBeDefined()
    resolvePreview({ data: preview })
    await flushPromises()
    expect(wrapper.text()).toContain('ST5 · 已启用')
    expect(buttonByText(wrapper, '确认停用')!.attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })

  it('styleId 缺失（字段名不符）时给出明确提示且不请求预览', async () => {
    for (const styleId of [null, undefined]) {
      const wrapper = mount(Dialog, { props: { modelValue: true, styleId: styleId as any }, global: globalConfig })
      await flushPromises()
      expect(api.disableImpact).not.toHaveBeenCalled()
      expect(wrapper.text()).toContain('缺少色版行标识（styleId）')
      expect(buttonByText(wrapper, '重试')).toBeTruthy()
      // 重试也不能退回空白弹窗
      await buttonByText(wrapper, '重试')!.trigger('click')
      await flushPromises()
      expect(wrapper.text()).toContain('缺少色版行标识（styleId）')
      wrapper.unmount()
    }
  })

  it('关闭后再次打开会重新拉预览，不依赖 open 事件', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    await wrapper.setProps({ modelValue: false })
    await flushPromises()
    api.disableImpact.mockResolvedValueOnce({ data: { ...preview, style: { ...preview.style, styleNo: 'ST6' } } })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    expect(api.disableImpact).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('ST6')
    wrapper.unmount()
  })

  it('只剩该样式的档案未选换绑目标时拦截提交', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '色号录错'
    await state.submit()
    expect(messages.warning).toHaveBeenCalled()
    expect(api.applyDisableImpact).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('草稿路线行可换绑并按 ROUTING_ITEM 提交', async () => {
    api.disableImpact.mockResolvedValue({
      data: {
        style: { styleId: 5, styleNo: 'ST5', name: '正面', status: 'ACTIVE', revision: 2 },
        productId: 1,
        groups: [
          { type: 'ROUTING_ITEM', label: '工艺路线', writable: true, items: [{ id: 27, no: 'R-1 V1.0', itemId: 27, filmId: 1, processName: '反印小保护膜', routeCode: 'R-1', routeVersion: 'V1.0', approveStatus: 1, isCurrent: 0, editable: true, allowedActions: ['KEEP', 'REBIND'], recommended: 'KEEP' }] },
        ],
        summary: { FILM: 0, FILM_COPY: 0, SCREEN_PLATE: 0, SPEC_VERSION: 0, ROUTING_ITEM: 1 },
      },
    })
    const wrapper = mountDialog()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '换绑测试'
    state.setAction(state.data.groups[0].items[0], 'ROUTING_ITEM', 'REBIND')
    state.setRebind(state.data.groups[0].items[0], 'ROUTING_ITEM', 9)
    await state.submit()
    expect(api.applyDisableImpact).toHaveBeenCalledWith(
      5,
      expect.objectContaining({ items: [{ type: 'ROUTING_ITEM', id: 27, action: 'REBIND', rebindStyleId: 9 }] }),
    )
    wrapper.unmount()
  })

  it('选择换绑后按 requestId 提交并带原因', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '色号录错'
    state.setRebind(state.data.groups[0].items[0], 'FILM', 9)
    await state.submit()
    expect(api.applyDisableImpact).toHaveBeenCalledWith(
      5,
      expect.objectContaining({
        expectedRevision: 2,
        reason: '色号录错',
        items: [{ type: 'FILM', id: 1, action: 'REBIND', rebindStyleId: 9 }],
      }),
    )
    expect(messages.success).toHaveBeenCalled()
    wrapper.unmount()
  })

  it('已批准路线按行只读，即使同组存在可编辑路线也不提交只读行', async () => {
    api.disableImpact.mockResolvedValue({ data: { ...preview, groups: [
      { type: 'ROUTING_ITEM', label: '工艺路线', writable: true, items: [
        { id: 20, no: 'R20', editable: false, allowedActions: ['KEEP'], recommended: 'KEEP', detail: '请新建路线版本' },
        { id: 21, no: 'R21', editable: true, allowedActions: ['KEEP', 'REBIND'], recommended: 'KEEP' },
      ] },
    ] } })
    const wrapper = mountDialog(); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '停用'; await state.submit()
    expect(wrapper.text()).toContain('只读保留')
    expect(wrapper.text()).toContain('请新建路线版本')
    expect(api.applyDisableImpact.mock.calls[0][1].items).toEqual([{ type: 'ROUTING_ITEM', id: 21, action: 'KEEP', rebindStyleId: undefined }])
    wrapper.unmount()
  })

  it('失败后原内容重试复用请求号，内容变化才换号', async () => {
    api.applyDisableImpact.mockRejectedValue(new Error('响应丢失'))
    const wrapper = mountDialog(); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '原原因'; state.setRebind(state.data.groups[0].items[0], 'FILM', 9)
    await state.submit(); await state.submit()
    expect(api.applyDisableImpact.mock.calls[0][1].requestId).toBe(api.applyDisableImpact.mock.calls[1][1].requestId)
    state.reason = '新原因'; await state.submit()
    expect(api.applyDisableImpact.mock.calls[2][1].requestId).not.toBe(api.applyDisableImpact.mock.calls[0][1].requestId)
    wrapper.unmount()
  })

  it('候选按对象分页搜索，不从全样式第一页截取', async () => {
    const wrapper = mountDialog(); await flushPromises()
    const state = (wrapper.vm as any).$.setupState, row = state.data.groups[0].items[0]
    api.disableCandidates.mockResolvedValueOnce({ data: { records: [{ styleId: 130, styleNo: 'ST130' }], total: 150 } })
    await state.searchCandidates(row, 'FILM', 'ST', 6)
    expect(api.disableCandidates).toHaveBeenCalledWith(5, { type: 'FILM', objectId: 1, keyword: 'ST', pageNum: 6, pageSize: 20 })
    expect(state.candidateState(row, 'FILM').total).toBe(150)
    expect(state.candidateState(row, 'FILM').records[0].styleId).toBe(130)
    wrapper.unmount()
  })

  it('候选旧响应不能覆盖新搜索结果', async () => {
    const wrapper = mountDialog(); await flushPromises()
    const state = (wrapper.vm as any).$.setupState, row = state.data.groups[0].items[0]
    let resolveOld: any
    api.disableCandidates.mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
    const old = state.searchCandidates(row, 'FILM', 'old')
    api.disableCandidates.mockResolvedValueOnce({ data: { records: [{ styleId: 9 }], total: 1 } })
    await state.searchCandidates(row, 'FILM', 'new')
    resolveOld({ data: { records: [{ styleId: 8 }], total: 1 } }); await old
    expect(state.candidateState(row, 'FILM').records[0].styleId).toBe(9)
    wrapper.unmount()
  })

  it('展示默认未改；选择后更新标记；无产品时明确候选不限产品', async () => {
    api.disableImpact.mockResolvedValue({ data: { ...preview, productId: null } })
    const wrapper = mountDialog(); await flushPromises()
    expect(wrapper.text()).toContain('默认未改'); expect(wrapper.text()).toContain('不限制产品')
    const state = (wrapper.vm as any).$.setupState
    state.setRebind(state.data.groups[0].items[0], 'FILM', 9); await flushPromises()
    expect(wrapper.text()).toContain('已确认选择')
    wrapper.unmount()
  })

  it('预览失败禁止提交，关闭后旧预览响应不回填', async () => {
    api.disableImpact.mockRejectedValueOnce(new Error('预览失败'))
    const wrapper = mountDialog(); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.submit(); expect(api.applyDisableImpact).not.toHaveBeenCalled()
    let resolveOld: any
    api.disableImpact.mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
    const loading = state.load(); await wrapper.setProps({ modelValue: false })
    resolveOld({ data: preview }); await loading
    expect(state.data).toBeNull()
    wrapper.unmount()
  })

  it('adapter新增分组不需要改弹窗主流程', async () => {
    const adapter = { preview: vi.fn().mockResolvedValue({ data: { ...preview, groups: [{ type: 'OTHER', label: '其它对象', items: [{ id: 66, no: 'X66', editable: true, allowedActions: ['KEEP'], recommended: 'KEEP' }] }] } }), candidates: vi.fn(), apply: vi.fn().mockResolvedValue({ data: {} }) }
    const wrapper = mount(Dialog, { props: { modelValue: true, styleId: 5, adapter }, global: globalConfig }); await flushPromises()
    const state = (wrapper.vm as any).$.setupState; state.reason = '原因'; await state.submit()
    expect(adapter.apply.mock.calls[0][1].items).toEqual([{ type: 'OTHER', id: 66, action: 'KEEP', rebindStyleId: undefined }])
    wrapper.unmount()
  })
})
