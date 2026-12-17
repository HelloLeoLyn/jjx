vi.mock('element-plus/theme-chalk/base.css', () => ({}))
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/message-box/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/card/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/descriptions/style/css', () => ({}))
vi.mock('element-plus/es/components/descriptions-item/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/date-picker/style/css', () => ({}))
vi.mock('element-plus/es/components/empty/style/css', () => ({}))
vi.mock('element-plus/es/components/link/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))
vi.mock('element-plus/es/components/switch/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox-group/style/css', () => ({}))
vi.mock('element-plus/es/components/radio/style/css', () => ({}))
vi.mock('element-plus/es/components/radio-group/style/css', () => ({}))
vi.mock('element-plus/es/components/form/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { readFileSync } from 'node:fs'
import VersionPanel from '../ProductWorkSpecVersionPanel.vue'
import { normalizeWorkSpec } from '@/api/product/workSpec'

const api = vi.hoisted(() => ({
  get: vi.fn(),
  getVersion: vi.fn(),
  saveDraft: vi.fn(),
  upgradeDraft: vi.fn(),
  listVersions: vi.fn(),
  publishVersion: vi.fn(),
  precheckSubmit: vi.fn(),
  submitVersion: vi.fn(),
  approveVersion: vi.fn(),
  rejectVersion: vi.fn(),
  batchStatus: vi.fn(),
  versionDiff: vi.fn(),
  compareVersions: vi.fn(),
  listRefs: vi.fn(),
  documentTypes: vi.fn(),
  removeRef: vi.fn(),
  responsibleUsers: vi.fn(),
  post: vi.fn(),
}))
const messages = vi.hoisted(() => ({
  success: vi.fn(),
  error: vi.fn(),
  warning: vi.fn(),
  prompt: vi.fn(),
  confirm: vi.fn(),
}))
const clipboard = vi.hoisted(() => ({ copyText: vi.fn() }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
  ElMessageBox: { prompt: messages.prompt, confirm: messages.confirm },
}))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    userId: 7,
    permissions: ['*'],
    roles: [],
    hasPermission: () => true,
  }),
}))
vi.mock('@/api/product/workSpec', async (original) => ({
  ...(await original<typeof import('@/api/product/workSpec')>()),
  productWorkSpecApi: api,
}))
vi.mock('@/utils/request', () => ({ default: { post: api.post } }))
vi.mock('@/api/system/attachmentRef', () => ({ attachmentRefApi: api }))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { list: vi.fn().mockResolvedValue({ data: [] }) },
}))
vi.mock('@/utils/clipboard', () => ({ copyText: clipboard.copyText }))
vi.mock('../WorkSpecIssuesPanel.vue', () => ({ default: { template: '<div />' } }))

const longJsonBefore = JSON.stringify([
  {
    processName: '丝印',
    colorNo: 'PANTONE-123C-UNIQUE-RAW',
    remark: '长文本'.repeat(60),
  },
])
const longJsonAfter = JSON.stringify({
  items: [{ processName: '胶印', colorNo: 'PANTONE-456D-UNIQUE-RAW' }],
  remark: '长文本'.repeat(60),
})
const fields = [
  { label: '印刷版本与工艺要求', before: longJsonBefore, after: longJsonAfter },
  {
    label: '项目材料（新增/移除/修改/排序）',
    before: '[{"materialCode":"MAT-A-UNIQUE-RAW"}]',
    after: '{"groups":[{"name":"GROUP-B-UNIQUE-RAW"}]}',
  },
  { label: '加工要求', before: '旧加工要求', after: '新加工要求' },
]
const wrappers: ReturnType<typeof mount>[] = []

beforeEach(() => {
  vi.clearAllMocks()
  localStorage.clear()
  clipboard.copyText.mockResolvedValue(true)
  api.get.mockResolvedValue({
    data: normalizeWorkSpec({
      revision: 'r1',
      draftManaged: true,
      preparedById: 7,
      preparedByName: '工程甲',
      engineeringRequirements: '原规范',
    }),
  })
  api.documentTypes.mockResolvedValue({
    data: [
      { code: 'ENGINEERING_DOC', name: '工程技术资料' },
      { code: 'STRUCTURE_DRAWING', name: '结构图', isActive: 1, parentCode: 'ENGINEERING_DOC' },
    ],
  })
  api.listRefs.mockResolvedValue({ data: [] })
  api.listVersions.mockResolvedValue({
    data: [
      { id: 1, versionNo: 'V1.0', status: 'PUBLISHED' },
      { id: 2, versionNo: 'V2.0', status: 'PUBLISHED' },
    ],
  })
  api.batchStatus.mockResolvedValue({ data: [] })
  api.versionDiff.mockResolvedValue({
    code: 200,
    data: { changed: false, fields: [], basis: { changed: false, items: [] }, notIncluded: [] },
  })
  api.compareVersions.mockResolvedValue({
    code: 200,
    data: { changed: true, fields, basis: [], notIncluded: [] },
  })
})
afterEach(() => wrappers.splice(0).forEach((wrapper) => wrapper.unmount()))

async function openComparePanel() {
  const wrapper = mount(VersionPanel, {
    props: { productId: 42 },
    global: {
      directives: { hasPermi: () => {}, loading: () => {} },
      stubs: {
        ElDialog: {
          props: ['modelValue'],
          template:
            '<div v-if="modelValue" class="dialog-stub"><slot /><slot name="footer" /></div>',
        },
      },
    },
  })
  wrappers.push(wrapper)
  await flushPromises()
  const compareButton = wrapper.findAll('button').find((button) => button.text() === '版本比较')
  expect(compareButton).toBeTruthy()
  await compareButton!.trigger('click')
  await flushPromises()
  const compareAction = wrapper.findAll('button').find((button) => button.text() === '比较')
  expect(compareAction).toBeTruthy()
  await compareAction!.trigger('click')
  await flushPromises()
  await nextTick()
  return wrapper
}

function dialogRows(wrapper: any) {
  return wrapper.find('.dialog-stub').findAll('.el-table__body-wrapper tbody tr')
}

describe('作业规范版本比较结构化字段折叠（dev-20261217-009）', () => {
  it('长 JSON 默认只显示摘要行与技术详情入口，不铺开原文', async () => {
    const wrapper = await openComparePanel()
    const rows = dialogRows(wrapper)
    expect(rows).toHaveLength(3)

    const printingRow = rows[0]
    expect(printingRow.text()).toContain('印刷版本与工艺要求')
    expect(printingRow.text()).toContain('结构化内容')
    expect(printingRow.text()).toContain('技术详情（JSON）')
    expect(printingRow.text()).not.toContain('PANTONE-123C-UNIQUE-RAW')
    expect(printingRow.text()).not.toContain('PANTONE-456D-UNIQUE-RAW')
    expect(printingRow.findAll('.wsv-compare-json')).toHaveLength(2)
    expect(printingRow.findAll('.wsv-compare-toggle')).toHaveLength(2)
    expect(
      printingRow
        .findAll('.wsv-compare-toggle')
        .every((button) => button.attributes('aria-expanded') === 'false')
    ).toBe(true)
    expect(printingRow.findAll('pre.wsv-compare-raw')).toHaveLength(0)

    // 标签不是「印刷版本与工艺要求」，但值以 [ / { 开头，同样默认折叠。
    const materialRow = rows[1]
    expect(materialRow.text()).toContain('结构化内容')
    expect(materialRow.text()).not.toContain('MAT-A-UNIQUE-RAW')
    expect(materialRow.text()).not.toContain('GROUP-B-UNIQUE-RAW')
    expect(materialRow.findAll('.wsv-compare-json')).toHaveLength(2)
    expect(materialRow.findAll('pre.wsv-compare-raw')).toHaveLength(0)
  })

  it('展开后可见完整原文并可复制；两侧独立展开、收起不丢信息', async () => {
    const wrapper = await openComparePanel()
    const row = dialogRows(wrapper)[0]
    await row.findAll('.wsv-compare-toggle')[0].trigger('click')
    await flushPromises()

    expect(row.findAll('pre.wsv-compare-raw')).toHaveLength(1)
    expect(row.get('pre.wsv-compare-raw').text()).toBe(longJsonBefore)
    expect(row.text()).not.toContain('PANTONE-456D-UNIQUE-RAW')
    expect(row.find('[data-test="compare-json-detail"]').exists()).toBe(true)
    expect(row.findAll('.wsv-compare-toggle')[0].attributes('aria-expanded')).toBe('true')

    const copyButton = row.findAll('button').find((button) => button.text() === '复制原文')
    expect(copyButton).toBeTruthy()
    await copyButton!.trigger('click')
    await flushPromises()
    expect(clipboard.copyText).toHaveBeenCalledWith(longJsonBefore)
    expect(messages.success).toHaveBeenCalledWith('已复制原文')

    await row.findAll('.wsv-compare-toggle')[1].trigger('click')
    await flushPromises()
    const raws = row.findAll('pre.wsv-compare-raw')
    expect(raws).toHaveLength(2)
    expect(raws[1].text()).toBe(longJsonAfter)

    await row.findAll('.wsv-compare-toggle')[0].trigger('click')
    await flushPromises()
    expect(row.findAll('pre.wsv-compare-raw')).toHaveLength(1)
    expect(row.text()).not.toContain('PANTONE-123C-UNIQUE-RAW')
  })

  it('非 JSON 字段仍按版本A/版本B两列对比，不出现折叠入口', async () => {
    const wrapper = await openComparePanel()
    const dialog = wrapper.find('.dialog-stub')
    const normalRow = dialogRows(wrapper)[2]
    const cells = normalRow.findAll('.wsv-compare-cell')
    expect(cells).toHaveLength(2)
    expect(cells[0].text()).toBe('旧加工要求')
    expect(cells[1].text()).toBe('新加工要求')
    expect(normalRow.findAll('.wsv-compare-toggle')).toHaveLength(0)
    expect(normalRow.findAll('.wsv-compare-json')).toHaveLength(0)
    expect(dialog.text()).toContain('版本A')
    expect(dialog.text()).toContain('版本B')
  })

  it('比较单元格带限高类，组件样式限高并可换行', async () => {
    const wrapper = await openComparePanel()
    const cells = wrapper.find('.dialog-stub').findAll('.wsv-compare-cell')
    expect(cells).toHaveLength(6)
    const source = readFileSync(
      'src/views/engineering/product-spec/components/ProductWorkSpecVersionPanel.vue',
      'utf8'
    )
    const cellRule = source.match(/\.wsv-compare-cell\s*\{[^}]*\}/)?.[0] ?? ''
    expect(cellRule).toContain('max-height: 120px')
    expect(cellRule).toContain('overflow: auto')
    expect(cellRule).toContain('white-space: pre-wrap')
    expect(cellRule).toContain('word-break: break-all')
    const rawRule = source.match(/\.wsv-compare-raw\s*\{[^}]*\}/)?.[0] ?? ''
    expect(rawRule).toContain('white-space: pre-wrap')
    expect(rawRule).toContain('word-break: break-all')
  })
})
