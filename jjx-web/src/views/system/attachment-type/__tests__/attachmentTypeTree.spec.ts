import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import AttachmentTypePage from '../index.vue'

const api = vi.hoisted(() => ({
  tree: vi.fn(),
  sources: vi.fn(),
  create: vi.fn(),
  update: vi.fn(),
  changeStatus: vi.fn(),
  remove: vi.fn(),
}))
vi.mock('@/api/system/attachmentType', () => ({ attachmentTypeApi: api }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: { success: () => {}, error: () => {} },
  ElMessageBox: { confirm: async () => true },
}))

const leaf = (over: Record<string, unknown>) => ({
  hidden: false,
  isActive: 1,
  sortOrder: 0,
  sources: [],
  children: [],
  ...over,
})

const tree = [
  leaf({
    typeId: 3,
    code: 'ENGINEERING_DOC',
    name: '工程技术资料',
    parentCode: null,
    sortOrder: 2,
    children: [
      leaf({
        typeId: 169,
        code: 'ENG_STR',
        name: '结构图',
        parentCode: 'ENGINEERING_DOC',
        sortOrder: 32,
        sources: ['product', 'work_spec'],
      }),
      leaf({
        typeId: 190,
        code: 'ENG_PNL',
        name: '面板',
        parentCode: 'ENGINEERING_DOC',
        sortOrder: 20,
        sources: ['product', 'work_spec'],
        children: [
          leaf({
            typeId: 170,
            code: 'ENG_PNL_PM',
            name: '印刷主图·面板',
            parentCode: 'ENG_PNL',
            sortOrder: 1,
            categoryName: '面板',
            subTypeName: '印刷主图',
            sources: ['work_spec'],
          }),
        ],
      }),
    ],
  }),
]

beforeEach(() => {
  vi.clearAllMocks()
  api.tree.mockResolvedValue({ data: JSON.parse(JSON.stringify(tree)) })
  api.sources.mockResolvedValue({ data: ['product', 'work_spec'] })
})

async function render() {
  const wrapper = mount(AttachmentTypePage, {
    global: { directives: { hasPermi: () => {}, loading: () => {} } },
  })
  await flushPromises()
  return wrapper
}

describe('附件类型管理页三级树（dev-20261211-019）', () => {
  it('展示一级→二级分组→三级类型，统计含三级', async () => {
    const wrapper = await render()
    const state = (wrapper.vm as any).$.setupState
    expect(state.categoryCount).toBe(1)
    expect(state.secondLevelCount).toBe(2)
    expect(state.thirdLevelCount).toBe(1)
    expect(wrapper.text()).toContain('三级类型 1 个')
    expect(wrapper.text()).toContain('图片大类/子图类型')
    expect(wrapper.text()).toContain('面板 / 印刷主图')
    const rows = wrapper.findAll('.el-table__row').map((row) => row.text())
    expect(rows.join('|')).toContain('印刷主图·面板')
    wrapper.unmount()
  })

  it('二级分组行也能新增三级，标题/上级按层级显示', async () => {
    const wrapper = await render()
    const state = (wrapper.vm as any).$.setupState
    const group = tree[0].children[1]
    state.openCreate(group)
    expect(state.dialogTitle).toBe('新增三级类型（面板）')
    expect(state.form.parentCode).toBe('ENG_PNL')
    state.openCreate(tree[0])
    expect(state.dialogTitle).toBe('新增二级类型（工程技术资料）')
    state.openCreate(null)
    expect(state.dialogTitle).toBe('新增一级分类')
    state.openEdit(group.children[0])
    expect(state.dialogTitle).toBe('修改三级类型（印刷主图·面板）')
    expect(state.parentName).toBe('面板')
    wrapper.unmount()
  })
})
