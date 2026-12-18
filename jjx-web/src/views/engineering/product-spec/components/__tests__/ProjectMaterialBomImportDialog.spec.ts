import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, nextTick } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'

vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/radio/style/css', () => ({}))
vi.mock('element-plus/es/components/radio-group/style/css', () => ({}))
vi.mock('element-plus/es/components/empty/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))
vi.mock('element-plus/es/components/popper/style/css', () => ({}))
vi.mock('element-plus/es/components/overlay/style/css', () => ({}))
vi.mock('element-plus/es/components/icon/style/css', () => ({}))
vi.mock('@/api/product/bom', () => ({
  productBomApi: {
    getBomVersions: vi.fn(),
    listEngineeringBomItem: vi.fn(),
  },
}))

import ProjectMaterialBomImportDialog from '../ProjectMaterialBomImportDialog.vue'
import { productBomApi } from '@/api/product/bom'
import { BomStatusEnum } from '@/enums/product'
import type { ProjectMaterial } from '@/api/product/workSpec'
import { projectMaterialFromBom } from '../docset'

const DialogStub = defineComponent({
  props: ['modelValue'],
  template: '<div v-if="modelValue" class="dialog-stub"><slot /><slot name="footer" /></div>',
})

const bomRow = (
  materialId: number,
  materialCode: string,
  materialName: string,
  extra: Record<string, any> = {}
) => ({
  itemId: materialId,
  materialId,
  materialCode,
  materialName,
  processId: 19,
  processName: '模切',
  specification: '100*200mm',
  quantity: 1,
  unit: 'PCS',
  moduleQty: 1,
  baseQty: 1,
  ...extra,
})

const panel = bomRow(1, 'RM000001', '面板')
const glue = bomRow(2, 'SFG000002', '面板背胶')
const pet = bomRow(6, 'RM000006', 'PET-250', { quantity: 0.3333 })

const currentMaterials = (): ProjectMaterial[] => [
  { ...projectMaterialFromBom(panel, 0), params: '人工规格', dieLocation: 'A架', sortOrder: 0 },
  { ...projectMaterialFromBom(glue, 1), params: '', dieLocation: 'B架', sortOrder: 1 },
]

const versions = [
  {
    bomId: 2,
    bomCode: 'BOM-P2',
    bomVersion: 'V1.0',
    version: 'V1.0',
    approveStatus: BomStatusEnum.APPROVED.value,
    isCurrent: false,
    createTime: '2026-01-01 10:00:00',
  },
  {
    bomId: 4,
    bomCode: 'BOM-P2',
    bomVersion: 'V1.2',
    version: 'V1.2',
    approveStatus: BomStatusEnum.DRAFT.value,
    isCurrent: false,
    createTime: '2026-03-01 10:00:00',
  },
  {
    bomId: 3,
    bomCode: 'BOM-P2',
    bomVersion: 'V1.1',
    version: 'V1.1',
    approveStatus: BomStatusEnum.APPROVED.value,
    isCurrent: true,
    createTime: '2026-02-01 10:00:00',
  },
]

const itemsByBom: Record<number, any[]> = {
  4: [panel, glue, pet],
  3: [panel, pet],
  2: [panel],
}

function configureApi() {
  vi.mocked(productBomApi.getBomVersions).mockResolvedValue({ data: versions } as any)
  vi.mocked(productBomApi.listEngineeringBomItem).mockImplementation(
    async (bomId: number) => ({ data: itemsByBom[bomId] || [] }) as any
  )
}

async function mountDialog(extra: Record<string, any> = {}) {
  const wrapper = mount(ProjectMaterialBomImportDialog, {
    props: {
      modelValue: true,
      bomCode: 'BOM-P2',
      currentMaterials: currentMaterials(),
      ...extra,
    },
    global: { stubs: { ElDialog: DialogStub } },
  })
  await flushPromises()
  return wrapper
}

const buttonByText = (wrapper: ReturnType<typeof mount>, text: string) =>
  wrapper.findAll('button').find((button) => button.text() === text)

beforeEach(() => {
  vi.mocked(productBomApi.getBomVersions).mockReset()
  vi.mocked(productBomApi.listEngineeringBomItem).mockReset()
})

describe('项目材料从 BOM 引入弹窗', () => {
  it('默认最新 BOM 版本，默认只勾选缺失材料行', async () => {
    configureApi()
    const wrapper = await mountDialog()
    const state = (wrapper.vm as any).$.setupState
    expect(productBomApi.getBomVersions).toHaveBeenCalledWith('BOM-P2')
    expect(state.versions.map((version: any) => version.bomId)).toEqual([4, 3, 2])
    expect(state.versionId).toBe(4)
    expect(productBomApi.listEngineeringBomItem).toHaveBeenCalledWith(4)
    expect(state.rows.map((row: any) => row.existingIndex)).toEqual([0, 1, null])
    expect([...state.selected]).toEqual([2])
    const confirm = buttonByText(wrapper, '确认引入')
    expect(confirm?.attributes('disabled')).toBeUndefined()
    expect(wrapper.text()).toContain('PET-250')
    expect(wrapper.text()).toContain('已存在')
    expect(wrapper.text()).toContain('新增')
    wrapper.unmount()
  })

  it('切换 BOM 版本重新加载材料行，默认勾选该版本缺失行并提示 BOM 移除项', async () => {
    configureApi()
    const wrapper = await mountDialog()
    const state = (wrapper.vm as any).$.setupState
    state.handleVersionChange(3)
    await flushPromises()
    await nextTick()
    expect(productBomApi.listEngineeringBomItem).toHaveBeenLastCalledWith(3)
    expect(state.versionId).toBe(3)
    expect(state.rows.map((row: any) => row.row.materialCode)).toEqual(['RM000001', 'RM000006'])
    expect([...state.selected]).toEqual([1])
    expect(state.overwriteExisting).toBe(false)
    expect(state.removedRows.map((row: any) => row.materialCode)).toEqual(['SFG000002'])
    expect(wrapper.text()).toContain('面板背胶')
    expect(wrapper.text()).toContain('引入不会自动删除这些行')
    wrapper.unmount()
  })

  it('默认跳过已有材料，确认只输出缺失的 PET-250 行', async () => {
    configureApi()
    const wrapper = await mountDialog()
    await buttonByText(wrapper, '确认引入')!.trigger('click')
    await flushPromises()
    const payload = wrapper.emitted('confirm')?.[0]?.[0] as any
    expect(payload.overwriteExisting).toBe(false)
    expect(payload.rows.map((row: any) => row.materialCode)).toEqual(['RM000006'])
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    wrapper.unmount()
  })

  it('明确选择用 BOM 覆盖后才输出已有行，可逐行取消', async () => {
    configureApi()
    const wrapper = await mountDialog()
    const state = (wrapper.vm as any).$.setupState
    state.handleOverwriteChange(true)
    await nextTick()
    expect([...state.selected].sort()).toEqual([0, 1, 2])
    state.toggleRow(state.rows[1], false)
    await nextTick()
    expect([...state.selected].sort()).toEqual([0, 2])
    await buttonByText(wrapper, '确认引入')!.trigger('click')
    await flushPromises()
    const payload = wrapper.emitted('confirm')?.[0]?.[0] as any
    expect(payload.overwriteExisting).toBe(true)
    expect(payload.rows.map((row: any) => row.materialCode)).toEqual(['RM000001', 'RM000006'])
    wrapper.unmount()
  })

  it('取消不触发确认，也不发起额外请求', async () => {
    configureApi()
    const wrapper = await mountDialog()
    await buttonByText(wrapper, '取消')!.trigger('click')
    await flushPromises()
    expect(wrapper.emitted('confirm')).toBeUndefined()
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    expect(productBomApi.getBomVersions).toHaveBeenCalledTimes(1)
    expect(productBomApi.listEngineeringBomItem).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('无版本时明确提示且不能确认', async () => {
    vi.mocked(productBomApi.getBomVersions).mockResolvedValue({ data: [] } as any)
    const wrapper = await mountDialog()
    const state = (wrapper.vm as any).$.setupState
    expect(state.error).toContain('未找到可用的 BOM 版本')
    expect(productBomApi.listEngineeringBomItem).not.toHaveBeenCalled()
    expect(buttonByText(wrapper, '确认引入')?.attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('未找到可用的 BOM 版本')
    wrapper.unmount()
  })

  it('版本接口失败时提示权限/网络，不造数据也不能确认', async () => {
    vi.mocked(productBomApi.getBomVersions).mockRejectedValue(new Error('403'))
    const wrapper = await mountDialog()
    const state = (wrapper.vm as any).$.setupState
    expect(state.error).toContain('BOM 版本加载失败')
    expect(state.rows).toHaveLength(0)
    expect(productBomApi.listEngineeringBomItem).not.toHaveBeenCalled()
    expect(buttonByText(wrapper, '确认引入')?.attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })

  it('空 BOM 或材料行接口失败都有明确提示且不能确认', async () => {
    configureApi()
    vi.mocked(productBomApi.listEngineeringBomItem).mockResolvedValueOnce({ data: [] } as any)
    let wrapper = await mountDialog()
    let state = (wrapper.vm as any).$.setupState
    expect(state.rows).toHaveLength(0)
    expect(state.selected.size).toBe(0)
    expect(buttonByText(wrapper, '确认引入')?.attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('该 BOM 版本没有材料行')
    wrapper.unmount()

    configureApi()
    vi.mocked(productBomApi.listEngineeringBomItem).mockRejectedValueOnce(new Error('403'))
    wrapper = await mountDialog()
    state = (wrapper.vm as any).$.setupState
    expect(state.itemError).toContain('BOM 材料行加载失败')
    expect(state.rows).toHaveLength(0)
    expect(buttonByText(wrapper, '确认引入')?.attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })
})
