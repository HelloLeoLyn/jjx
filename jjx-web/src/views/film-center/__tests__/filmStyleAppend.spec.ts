import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import Products from '../products/index.vue'
import FilmStyleImageActions from '../components/FilmStyleImageActions.vue'

/**
 * 已有菲林规范「新建色版行」页级用例（任务码 dev-20261208-135）。
 * 场景：YL-001 这类产品所有色版行已作废，台账仍要有入口；提交后基于当前已发布版本发布新版本，
 * 只有新行换版，旧行（含作废行）状态与指针不变；重复提交给明确提示。
 */

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  appendStyleRow: vi.fn(),
  inkHistory: vi.fn(),
  archivedProductIds: vi.fn(),
}))

vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, ...api } }
})

const ElDialogStub = {
  name: 'ElDialog',
  props: ['modelValue', 'title'],
  emits: ['open', 'update:modelValue'],
  template: '<section v-if="modelValue" class="dialog-stub" :aria-label="title"><slot name="header" /><slot /><slot name="footer" /></section>',
  mounted() { (this as any).$emit('open') },
}

const global = { stubs: { ElDialog: ElDialogStub, ElDrawer: true } }

interface LedgerRow {
  styleId: number
  styleNo: string
  name: string
  colorNo: string
  printSide: string
  finish: string | null
  mesh: number
  status: string
  imageFileId: number | null
  effectiveVersionId: number
  effectiveVersionNo: number
  availableCopyCount: number
  availablePlateCount: number
}

/** 初始只有一行且已作废：产品被「废死」的现场。追加成功后台账要能读到新行。 */
let ledgerRows: LedgerRow[] = []

function style(styleId: number, styleNo: string, status: string, effectiveVersionNo = 1): LedgerRow {
  return {
    styleId,
    styleNo,
    name: `色版${styleId}`,
    colorNo: `900${styleId}`,
    printSide: '丝印',
    finish: '哑光',
    mesh: 300,
    status,
    imageFileId: null,
    effectiveVersionId: 10 + styleId,
    effectiveVersionNo,
    availableCopyCount: 0,
    availablePlateCount: 0,
  }
}

function ledger(hasArchive = true) {
  return {
    product: { productId: 1, productCode: 'YL-001-MEOO', productName: '彩盒' },
    hasArchive,
    filmNo: hasArchive ? 'PF-2612-001' : null,
    master: hasArchive ? { masterId: 1, productId: 1, revision: 5 } : null,
    currentVersion: hasArchive ? { versionId: 10, versionNo: 1, status: 'PUBLISHED' } : null,
    styles: hasArchive ? ledgerRows : [],
    summary: { styleCount: hasArchive ? ledgerRows.length : 0, availableCopyCount: 0, availablePlateCount: 0 },
  }
}

async function mountPage() {
  const wrapper = mount(Products, { global })
  await flushPromises()
  await nextTick()
  return wrapper
}

function stateOf(wrapper: ReturnType<typeof mount>) {
  return (wrapper.vm as any).$.setupState
}

function buttonByLabel(wrapper: ReturnType<typeof mount>, label: string) {
  return wrapper.findAll('button').find((item) => item.text() === label)
}

async function clickButton(wrapper: ReturnType<typeof mount>, label: string) {
  const button = buttonByLabel(wrapper, label)
  expect(button, `找不到按钮「${label}」`).toBeTruthy()
  await button!.trigger('click')
  await flushPromises()
  await nextTick()
}

async function selectImage(input: any, name: string) {
  Object.defineProperty(input.element, 'files', {
    value: [new File([name], name, { type: 'image/png' })], configurable: true,
  })
  await input.trigger('change')
  await flushPromises()
}

beforeEach(() => {
  ledgerRows = [style(1, 'ST-2612-0001', 'VOID')]
  for (const mock of Object.values(api)) mock.mockReset()
  api.listProductPage.mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'YL-001-MEOO', productName: '彩盒' }] },
  })
  api.productFilmLedger.mockImplementation(() => Promise.resolve({ data: ledger() }))
  api.inkHistory.mockResolvedValue({ data: [] })
  api.archivedProductIds.mockReset().mockResolvedValue({ data: [] })
})

describe('台账新建色版行（dev-20261208-135）', () => {
  it('全部色版行已作废时台账仍显示入口，弹窗复用行编辑表格且只允许一行', async () => {
    const wrapper = await mountPage()

    expect(wrapper.text()).toContain('已作废')
    const entry = buttonByLabel(wrapper, '新建色版行')
    expect(entry, '已作废行场景必须保留新建色版行入口').toBeTruthy()
    await clickButton(wrapper, '新建色版行')

    expect(stateOf(wrapper).appendVisible).toBe(true)
    const dialog = wrapper.find('[aria-label="新建色版行"]')
    expect(dialog.exists()).toBe(true)
    expect(dialog.text()).toContain('YL-001-MEOO')
    expect(stateOf(wrapper).appendForm.rows).toHaveLength(1)
    // 复用的是新建菲林的行编辑表格：名称/色号/图片都在，单行场景不给复制删除。
    const table = dialog.find('.create-style-table')
    expect(table.exists()).toBe(true)
    expect(table.text()).toContain('色号')
    expect(table.text()).toContain('图片预览')
    expect(dialog.findAllComponents(FilmStyleImageActions)).toHaveLength(1)
    expect(table.text()).not.toContain('复制')
    expect(table.text()).not.toContain('从母图裁剪')

    wrapper.unmount()
  })

  it('缺名称/色号/图案不发请求；齐备后按聚合接口提交一次并重拉台账', async () => {
    const wrapper = await mountPage()
    await clickButton(wrapper, '新建色版行')
    const dialog = wrapper.find('[aria-label="新建色版行"]')
    const row = stateOf(wrapper).appendForm.rows[0]

    await stateOf(wrapper).submitAppend()
    expect(api.appendStyleRow).not.toHaveBeenCalled()

    row.name = '局部光油'
    await stateOf(wrapper).submitAppend()
    expect(api.appendStyleRow).not.toHaveBeenCalled()

    row.colorNo = '9011'
    await stateOf(wrapper).submitAppend()
    expect(api.appendStyleRow).not.toHaveBeenCalled()

    await selectImage(dialog.find('input[type="file"]'), '新色版.png')
    await vi.waitFor(() => expect(row.image).toBeTruthy())
    row.inkNo = '黑墨'

    api.appendStyleRow.mockImplementation(async () => {
      ledgerRows = [style(1, 'ST-2612-0001', 'VOID'), style(4, 'ST-2612-0002', 'ACTIVE', 2)]
      return { data: { styleId: 4, styleNo: 'ST-2612-0002', versionId: 20, versionNo: 2, status: 'PUBLISHED' } }
    })
    await stateOf(wrapper).submitAppend()

    expect(api.appendStyleRow).toHaveBeenCalledTimes(1)
    const body = api.appendStyleRow.mock.calls[0][0] as FormData
    expect(JSON.parse(String(body.get('command')))).toMatchObject({
      productId: 1,
      name: '局部光油',
      colorNo: '9011',
      inkNo: '黑墨',
      printSide: '丝印',
      mesh: 300,
      expectedRevision: 5,
      expectedVersionId: 10,
    })
    expect(body.get('image')).toBeInstanceOf(File)
    expect(api.productFilmLedger).toHaveBeenCalledTimes(2)
    expect(stateOf(wrapper).appendVisible).toBe(false)
    // 刷新后新行出现且生效版本为 V2，作废行还在且仍是 V1。
    expect(wrapper.text()).toContain('ST-2612-0002')
    expect(wrapper.text()).toContain('V2')
    expect(wrapper.text()).toContain('已作废')
    expect(wrapper.text()).toContain('V1')

    wrapper.unmount()
  })

  it('重复提交返回 409 时提示明确信息且弹窗与输入保留', async () => {
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const wrapper = await mountPage()
    await clickButton(wrapper, '新建色版行')
    const dialog = wrapper.find('[aria-label="新建色版行"]')
    const row = stateOf(wrapper).appendForm.rows[0]
    row.name = '局部光油'
    row.colorNo = '9011'
    await selectImage(dialog.find('input[type="file"]'), '新色版.png')
    await vi.waitFor(() => expect(row.image).toBeTruthy())

    api.appendStyleRow.mockRejectedValue(new Error('当前已发布版本已变化（可能已提交过），请刷新后重试'))
    await stateOf(wrapper).submitAppend()

    expect(warning).toHaveBeenCalledWith('当前已发布版本已变化（可能已提交过），请刷新后重试')
    expect(stateOf(wrapper).appendVisible).toBe(true)
    expect(row.name).toBe('局部光油')
    expect(api.productFilmLedger).toHaveBeenCalledTimes(1)

    wrapper.unmount()
  })

  it('没有菲林规范的空态不显示新建色版行入口', async () => {
    api.productFilmLedger.mockImplementation(() => Promise.resolve({ data: ledger(false) }))
    const wrapper = await mountPage()

    expect(buttonByLabel(wrapper, '新建色版行')).toBeUndefined()
    expect(wrapper.text()).toContain('该产品还没有菲林规范')

    wrapper.unmount()
  })
})
