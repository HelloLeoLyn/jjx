import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import EngineeringImages from '../index.vue'
import EngineeringImageTypeSelect from '@/components/engineering/EngineeringImageTypeSelect.vue'

/**
 * 工程图片页「图片记录」行内改类型 / 是否打印（任务码 dev-20261211-022）。
 * 数据口径：类型列来自作业规范草稿清单的 documentType，打印列来自同清单的 print；
 * 台账来源（刀模/菲林/色版）不可就地改，显示「—」或置灰。
 */
const auth = vi.hoisted(() => ({ perms: ['engineering:drawing:edit'] as string[] }))
const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  saveMeta: vi.fn(),
  documentTypes: vi.fn(),
  getFullProduct: vi.fn(),
}))

vi.mock('vue-router', async (importOriginal) => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRoute: () => ({ query: {} }),
}))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    userId: 7,
    permissions: auth.perms,
    roles: [],
    hasPermission: (permission: string) =>
      auth.perms.includes('*') || auth.perms.includes(permission),
  }),
}))
vi.mock('@/api/product', () => ({
  getFullProduct: mocks.getFullProduct,
  listProductPage: vi.fn(),
}))
vi.mock('@/api/engineering/images', () => ({
  engineeringImageApi: { list: mocks.list, saveAttachmentMeta: mocks.saveMeta },
}))
vi.mock('@/api/system/attachmentRef', () => ({
  attachmentRefApi: { documentTypes: mocks.documentTypes },
}))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/download/${id}`, list: vi.fn() },
}))
vi.mock('@/composables/useImageThumbnails', () => ({
  useImageThumbnails: () => ({ urlOf: () => '' }),
}))

const wrappers: ReturnType<typeof mount>[] = []

function imageRow(overrides: Record<string, unknown>) {
  return {
    attachmentId: 11,
    name: '结构图.png',
    documentType: 'ENG_STR',
    documentTypeLabel: '结构图',
    sourceType: 'work_spec',
    sourceLabel: '作业规范',
    assocNo: '',
    fileSize: 2048,
    width: 100,
    height: 100,
    fileType: 'image/png',
    image: true,
    createdAt: '2026-12-11 10:00',
    print: true,
    ...overrides,
  }
}

function listResponse(rows = [
  imageRow({}),
  imageRow({
    attachmentId: 12,
    name: '刀模图.png',
    documentType: 'ENG_DIE',
    documentTypeLabel: '刀模图',
    sourceType: 'die',
    sourceLabel: '刀模',
    assocNo: 'D01',
    print: null,
  }),
]) {
  return {
    data: {
      productId: 2,
      productCode: 'P2',
      machineModel: 'M1',
      types: [
        { value: 'ENG_STR', label: '结构图' },
        { value: 'ENG_PNL_PM', label: '印刷主图·面板' },
      ],
      imageTypes: ['ENG_STR'],
      missingRequired: [],
      missingOptional: [],
      total: rows.length,
      pageNum: 1,
      pageSize: 12,
      rows,
    },
  }
}

async function mountPage() {
  const wrapper = mount(EngineeringImages, {
    props: { fixedProductId: 2 },
    global: {
      directives: { loading: () => {} },
      stubs: { ElDialog: true },
    },
  })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  vi.clearAllMocks()
  auth.perms = ['engineering:drawing:edit']
  mocks.getFullProduct.mockResolvedValue({
    data: { product: { productId: 2, productCode: 'P2', productName: '产品', machineModel: 'M1' } },
  })
  mocks.list.mockResolvedValue(listResponse())
  mocks.saveMeta.mockResolvedValue({ data: { revision: 'r2' } })
  mocks.documentTypes.mockResolvedValue({
    data: [
      { code: 'ENGINEERING_DOC', name: '工程技术资料' },
      { code: 'ENG_STR', name: '结构图', parentCode: 'ENGINEERING_DOC', isActive: 1 },
      { code: 'ENG_DIE', name: '刀模图', parentCode: 'ENGINEERING_DOC', isActive: 1, sources: ['engineering_die'] },
      {
        code: 'ENG_PNL_PM',
        name: '印刷主图·面板',
        parentCode: 'ENGINEERING_DOC',
        categoryName: '面板',
        subTypeName: '印刷主图',
        isActive: 1,
        sources: ['work_spec'],
      },
    ],
  } as any)
})

afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  vi.restoreAllMocks()
})

describe('工程图片记录行内维护', () => {
  it('成对刀模图只显示预览一行，预览和原图下载使用各自附件 ID', async () => {
    mocks.list.mockResolvedValue(listResponse([imageRow({
      attachmentId: 8707,
      name: '刀模_预览.png',
      sourceType: 'die',
      sourceLabel: '刀模',
      documentType: 'ENG_DIE',
      documentTypeLabel: '刀模图',
      assocNo: 'DM-000001',
      print: null,
      originalAttachmentId: 8706,
      originalName: '刀模_原图.emf',
    })]))
    const open = vi.spyOn(window, 'open').mockImplementation(() => null)
    const wrapper = await mountPage()
    const rows = wrapper.findAll('.el-table__row')
    expect(rows).toHaveLength(1)
    expect(rows[0].text()).toContain('刀模_预览.png')
    const buttons = rows[0].findAll('button')
    const preview = buttons.find((button) => button.text() === '下载预览')!
    const original = buttons.find((button) => button.text() === '下载原图')!
    expect(original.attributes('title')).toBe('刀模_原图.emf')
    await preview.trigger('click')
    expect(open).toHaveBeenLastCalledWith('/download/8707', '_blank')
    await original.trigger('click')
    expect(open).toHaveBeenLastCalledWith('/download/8706', '_blank')
  })

  it('没有配对的附件保留普通下载，不显示原图下载按钮', async () => {
    const open = vi.spyOn(window, 'open').mockImplementation(() => null)
    const wrapper = await mountPage()
    const row = wrapper.findAll('.el-table__row')[1]
    expect(row.text()).not.toContain('下载原图')
    expect(row.text()).not.toContain('下载预览')
    await row.findAll('button').find((button) => button.text() === '下载')!.trigger('click')
    expect(open).toHaveBeenLastCalledWith('/download/12', '_blank')
  })

  it('作业规范行类型可改、可勾打印；刀模台账行类型置灰且打印显示—', async () => {
    const wrapper = await mountPage()
    const rows = wrapper.findAll('.el-table__row')
    expect(rows).toHaveLength(2)
    // ElTableColumn 会额外渲染一份隐式列模板，按行取组件避免误判。
    expect(rows[0].findComponent(EngineeringImageTypeSelect).exists()).toBe(true)
    expect(rows[0].findComponent(EngineeringImageTypeSelect).props('disabled')).toBe(false)
    // 刀模台账行不在 work_spec 可编辑集合：显示中文类型名，不再置灰下拉显示 ENG_DIE 编码。
    expect(rows[1].findComponent(EngineeringImageTypeSelect).exists()).toBe(false)
    expect(rows[1].text()).toContain('刀模图')
    // 只有作业规范行有打印勾选；刀模行是「—」。
    expect(wrapper.findAll('input[type="checkbox"]')).toHaveLength(1)
    expect(wrapper.findAll('.print-state').map((cell) => cell.text())).toEqual(['—'])
  })

  it('选中类型后立即保存该行并回传页签检查项，不触发全量刷新', async () => {
    const wrapper = await mountPage()
    const atlasChecks = [{ key: 'atlas.optional', severity: 'warning', message: '面板·印刷主图' }]
    mocks.saveMeta.mockResolvedValueOnce({ data: { revision: 'r2', atlasChecks } })
    const selector = wrapper
      .findAll('.el-table__row')[0]
      .findComponent(EngineeringImageTypeSelect)
    selector.vm.$emit('update:modelValue', 'ENG_PNL_PM')
    await flushPromises()
    expect(mocks.saveMeta).toHaveBeenCalledWith(2, {
      attachmentId: 11,
      documentType: 'ENG_PNL_PM',
    })
    expect(mocks.list).toHaveBeenCalledTimes(2)
    expect(wrapper.emitted('checks')?.[0]?.[0]).toEqual(atlasChecks)
    expect(wrapper.emitted('updated')).toBeFalsy()
  })

  it('切换打印立即保存该附件并刷新列表', async () => {
    const wrapper = await mountPage()
    const checkbox = wrapper.find('input[type="checkbox"]')
    await checkbox.setValue(false)
    await flushPromises()
    expect(mocks.saveMeta).toHaveBeenCalledWith(2, { attachmentId: 11, print: false })
    expect(mocks.list).toHaveBeenCalledTimes(2)
    expect(wrapper.emitted('checks')).toBeTruthy()
    expect(wrapper.emitted('updated')).toBeFalsy()
  })

  it('无维护权限时不渲染可编辑控件，打印只读显示是/否', async () => {
    auth.perms = ['engineering:drawing:view']
    const wrapper = await mountPage()
    expect(wrapper.findAllComponents(EngineeringImageTypeSelect)).toHaveLength(0)
    expect(wrapper.findAll('input[type="checkbox"]')).toHaveLength(0)
    expect(wrapper.findAll('.print-state').map((cell) => cell.text())).toEqual(['是', '—'])
    expect(mocks.saveMeta).not.toHaveBeenCalled()
    // 无编辑权限不加载类型字典。
    expect(mocks.documentTypes).not.toHaveBeenCalled()
    await nextTick()
  })
})
