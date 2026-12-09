import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount, type VueWrapper } from '@vue/test-utils'
import { computed, defineComponent, h, inject, provide, ref, type Ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import RequirementList from '../index.vue'
import ChangeRequest from '@/views/engineering/change-request/index.vue'
import { RequirementStatusEnum } from '@/enums/biz/RequirementEnum'

const mocks = vi.hoisted(() => ({
  page: vi.fn(),
  get: vi.fn(),
  error: vi.fn(),
  user: { userId: 42 as number | undefined },
}))

vi.mock('@/api/biz/requirement', () => ({
  pageRequirement: mocks.page,
  getRequirement: mocks.get,
  listRequirementTypes: vi.fn().mockResolvedValue({ data: [] }),
  listRequirementStatuses: vi.fn().mockResolvedValue({ data: [] }),
  removeRequirement: vi.fn(),
  submitRequirement: vi.fn(),
  executeRequirement: vi.fn(),
  closeRequirement: vi.fn(),
  upgradeRequirement: vi.fn(),
  markRequirementEffective: vi.fn(),
  listRequirementItems: vi.fn(),
}))
vi.mock('@/store/modules/user', () => ({ useUserStore: () => mocks.user }))
vi.mock('@/composables/useDict', () => ({
  useDict: () => ({ options: ref([]) }),
}))
vi.mock('element-plus', async (importOriginal) => ({
  ...await importOriginal<typeof import('element-plus')>(),
  ElMessage: { error: mocks.error },
}))
vi.mock('../components/RequirementForm.vue', () => ({
  default: defineComponent({
    name: 'RequirementForm',
    props: ['scene', 'requirementId', 'initial'],
    emits: ['saved', 'cancel'],
    template: '<div class="process-form">工程处理 {{ requirementId }}</div>',
  }),
}))
vi.mock('../components/ApprovalDialog.vue', () => ({
  default: defineComponent({ template: '<div />' }),
}))

// Render the real operation slots against API rows without Element table layout.
const TableStub = defineComponent({
  props: ['data'],
  setup(props, { slots }) {
    provide('tableRows', computed(() => props.data || []))
    return () => h('div', slots.default?.())
  },
})
const ColumnStub = defineComponent({
  setup(_props, { slots }) {
    const rows = inject<Ref<Record<string, any>[]>>('tableRows', ref([]))
    return () => h('div', rows.value.map((row) => slots.default?.({ row })))
  },
})

const wrappers: VueWrapper[] = []
const path = '/engineering/change-request'
const row = (overrides: Record<string, unknown> = {}) => ({
  requirementId: 88,
  requirementNo: 'RQ-88',
  requirementType: 'CHANGE',
  title: '修改工程资料',
  requirementStatus: RequirementStatusEnum.DRAFT.value,
  assigneeId: 42,
  ...overrides,
})

async function setupPage(component: typeof RequirementList | typeof ChangeRequest, url: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/:pathMatch(.*)*', component: { template: '<div />' } }],
  })
  await router.push(url)
  await router.isReady()
  const wrapper = shallowMount(component, {
    global: {
      plugins: [router],
      renderStubDefaultSlot: true,
      directives: { hasPermi: {}, loading: {} },
      stubs: { ElTable: TableStub, ElTableColumn: ColumnStub, Pagination: true },
    },
  })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

function processForm(wrapper: VueWrapper) {
  return wrapper.findComponent({ name: 'RequirementForm' })
}
function processButtons(wrapper: VueWrapper) {
  return wrapper.findAll('el-button-stub').filter((button) => button.text() === '处理')
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.user.userId = 42
  mocks.page.mockResolvedValue({ code: 200, data: { records: [row()], total: 1 } })
  mocks.get.mockResolvedValue({ code: 200, data: row() })
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
})

describe('需求管理处理入口', () => {
  it.each(RequirementStatusEnum.items.map((item) => item.value))('状态 %s 仅草稿或驳回显示处理', async (status) => {
    mocks.page.mockResolvedValue({ code: 200, data: { records: [row({ requirementStatus: status })], total: 1 } })
    const { wrapper } = await setupPage(RequirementList, '/biz/requirement')
    const expected = status === RequirementStatusEnum.DRAFT.value || status === RequirementStatusEnum.REJECTED.value
    expect(processButtons(wrapper)).toHaveLength(expected ? 1 : 0)
  })

  it.each([RequirementStatusEnum.DRAFT.value, RequirementStatusEnum.REJECTED.value])(
    '状态 %s 的非指派人看不到处理',
    async (status) => {
      mocks.page.mockResolvedValue({ data: { records: [row({ requirementStatus: status, assigneeId: 7 })] }, code: 200 })
      const { wrapper } = await setupPage(RequirementList, '/biz/requirement')
      expect(processButtons(wrapper)).toHaveLength(0)
    },
  )

  it.each([null, undefined])('未指派 %s 不显示处理', async (assigneeId) => {
    mocks.page.mockResolvedValue({ code: 200, data: { records: [row({ assigneeId })] } })
    const { wrapper } = await setupPage(RequirementList, '/biz/requirement')
    expect(processButtons(wrapper)).toHaveLength(0)
  })

  it('当前用户尚未加载时不显示处理', async () => {
    mocks.user.userId = undefined
    const { wrapper } = await setupPage(RequirementList, '/biz/requirement')
    expect(processButtons(wrapper)).toHaveLength(0)
  })

  it('兼容字符串指派人 ID，点击后携带 requirementId 跳转', async () => {
    mocks.page.mockResolvedValue({ code: 200, data: { records: [row({ assigneeId: '42' })] } })
    const { wrapper, router } = await setupPage(RequirementList, '/biz/requirement')
    await processButtons(wrapper)[0].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(path + '?requirementId=88')
  })
})

describe('工程处理页 query 打开需求', () => {
  it('手动带 query 首次加载时按 ID 获取完整单据并直接显示处理表单', async () => {
    const { wrapper } = await setupPage(ChangeRequest, path + '?requirementId=88')
    expect(mocks.get).toHaveBeenCalledExactlyOnceWith(88)
    expect(processForm(wrapper).props()).toMatchObject({ scene: 'engineering', requirementId: 88, initial: row() })
    expect(wrapper.text()).toContain('返回列表')
    expect(mocks.page).not.toHaveBeenCalled()
  })

  it('不带 query 保持列表入口', async () => {
    const { wrapper } = await setupPage(ChangeRequest, path)
    expect(mocks.get).not.toHaveBeenCalled()
    expect(processForm(wrapper).exists()).toBe(false)
    expect(wrapper.text()).toContain('待我处理')
  })

  it('已有页面收到新 query 会重新加载对应单据', async () => {
    const { wrapper, router } = await setupPage(ChangeRequest, path)
    mocks.get.mockResolvedValue({ code: 200, data: row({ requirementId: 99 }) })
    await router.push(path + '?requirementId=99')
    await flushPromises()
    expect(mocks.get).toHaveBeenCalledExactlyOnceWith(99)
    expect(processForm(wrapper).props('requirementId')).toBe(99)
  })

  it.each(['返回列表', 'saved', 'cancel'])('%s 清除 query 和上一单，刷新仍停留列表', async (action) => {
    const { wrapper, router } = await setupPage(ChangeRequest, path + '?requirementId=88&tab=all#top')
    if (action === '返回列表') {
      await wrapper.find('el-button-stub').trigger('click')
    } else {
      processForm(wrapper).vm.$emit(action)
    }
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(path + '?tab=all#top')
    expect(processForm(wrapper).exists()).toBe(false)
    expect(wrapper.text()).not.toContain('RQ-88')
    expect(mocks.page).toHaveBeenCalledTimes(1)
    const refreshed = await setupPage(ChangeRequest, router.currentRoute.value.fullPath)
    expect(processForm(refreshed.wrapper).exists()).toBe(false)
    expect(mocks.get).toHaveBeenCalledTimes(1)
  })

  it.each([
    { name: '请求拒绝', result: () => Promise.reject(new Error('无权访问需求')) },
    { name: '业务失败', result: () => Promise.resolve({ code: 500, msg: '需求已删除' }) },
    { name: '单据缺失', result: () => Promise.resolve({ code: 200, data: null }) },
  ])('$name 时提示并回列表，清除失效 query', async ({ result }) => {
    mocks.get.mockImplementationOnce(result)
    const { wrapper, router } = await setupPage(ChangeRequest, path + '?requirementId=88')
    expect(mocks.error).toHaveBeenCalledOnce()
    expect(router.currentRoute.value.query.requirementId).toBeUndefined()
    expect(processForm(wrapper).exists()).toBe(false)
    expect(wrapper.text()).toContain('待我处理')
    expect(mocks.page).toHaveBeenCalledTimes(1)
  })

  it.each(['abc', '0', '-1', '1.5', '', '9007199254740992', '88&requirementId=99'])(
    '无效 query %s 不请求接口，提示并回列表',
    async (query) => {
      const { wrapper, router } = await setupPage(ChangeRequest, path + '?requirementId=' + query)
      expect(mocks.get).not.toHaveBeenCalled()
      expect(mocks.error).toHaveBeenCalledOnce()
      expect(router.currentRoute.value.query.requirementId).toBeUndefined()
      expect(processForm(wrapper).exists()).toBe(false)
      expect(wrapper.text()).toContain('待我处理')
    },
  )

  it('切换单据时较早的慢请求不能覆盖新单', async () => {
    let resolveOld!: (value: unknown) => void
    mocks.get.mockImplementationOnce(() => new Promise((resolve) => { resolveOld = resolve }))
    const { wrapper, router } = await setupPage(ChangeRequest, path + '?requirementId=88')
    mocks.get.mockResolvedValueOnce({ code: 200, data: row({ requirementId: 99 }) })
    await router.push(path + '?requirementId=99')
    await flushPromises()
    resolveOld({ code: 200, data: row() })
    await flushPromises()
    expect(processForm(wrapper).props('requirementId')).toBe(99)
  })

  it('加载期间移除 query，旧请求结束后不会重开上一单', async () => {
    let resolveOld!: (value: unknown) => void
    mocks.get.mockImplementationOnce(() => new Promise((resolve) => { resolveOld = resolve }))
    const { wrapper, router } = await setupPage(ChangeRequest, path + '?requirementId=88')
    await router.replace(path)
    await flushPromises()
    resolveOld({ code: 200, data: row() })
    await flushPromises()
    expect(processForm(wrapper).exists()).toBe(false)
    expect(wrapper.text()).toContain('待我处理')
  })
})

describe('变更需求页新增入口', () => {
  it('点新增变更打开空表单：工程态、无单号、不请求详情', async () => {
    const { wrapper } = await setupPage(ChangeRequest, path)
    const button = wrapper.findAll('el-button-stub').find((item) => item.text().includes('新增变更'))
    expect(button).toBeTruthy()
    await button!.trigger('click')
    await flushPromises()
    const form = processForm(wrapper)
    expect(form.exists()).toBe(true)
    expect(form.props('scene')).toBe('engineering')
    expect(form.props('requirementId')).toBeUndefined()
    expect(mocks.get).not.toHaveBeenCalled()
  })
})
