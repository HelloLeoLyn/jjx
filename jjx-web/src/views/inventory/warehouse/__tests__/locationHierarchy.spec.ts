import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { nextTick } from 'vue'
import LocationPage from '../location.vue'
import ImportDialog from '@/components/inventory/LocationImportDialog.vue'
import { LocationStatusEnum, TEMP_LOCATION_TYPE } from '@/enums/inventory/LocationEnum'

const api = vi.hoisted(() => ({ tree: vi.fn(), children: vi.fn(), inventory: vi.fn(), subdivide: vi.fn(), add: vi.fn(), update: vi.fn(), updateStatus: vi.fn(), delete: vi.fn(), importLocation: vi.fn(), getOptions: vi.fn(), getItems: vi.fn(), generate: vi.fn(), naming: vi.fn() }))
const route = vi.hoisted(() => ({ query: {} as Record<string, string> }))
vi.mock('@/api/inventory/location', () => ({ locationApi: api }))
vi.mock('@/api/inventory/warehouse', () => ({ warehouseApi: api }))
vi.mock('@/api/system/dict', () => ({ dictApi: api }))
vi.mock('@/directives', () => ({ hasPermi: () => true }))
vi.mock('vue-router', () => ({ useRoute: () => route }))
const legacy = () => ({ locationId: 157, warehouseId: 2, locationCode: 'MIG-157', locationName: 'I区架二，顶层 格', path: 'I区架二，顶层 格', capacity: null, usedCapacity: null, capacityEnabled: false, status: LocationStatusEnum.NORMAL.value, leaf: true, children: [], balances: [{ unit: 'M', received: 200, issued: 6, quantity: 194, reserved: 0 }] })
const standard = () => ({ locationId: 160, warehouseId: 2, locationCode: 'RF-R01L03B02', locationName: 'F区-01架-03层-02格', path: 'F区 / F区-01架 / F区-01架-03层 / F区-01架-03层-02格', capacity: null, usedCapacity: null, capacityEnabled: false, status: LocationStatusEnum.NORMAL.value, leaf: true, children: [], balances: [] })
const batch = (id = 1) => ({ item_id: id, material_code: 'AUX001929', material_name: '原料', batch_no: `B-${id}`, quantity: 10, reserved_quantity: 0, unit: 'M' })
const wrappers: VueWrapper[] = []
function render(component: any, props = {}) {
  const wrapper = mount(component, { props, attachTo: document.body, global: { plugins: [ElementPlus], directives: { hasPermi: () => {} } } })
  wrappers.push(wrapper); return wrapper
}
async function settle() { await flushPromises(); await nextTick(); await new Promise(resolve => setTimeout(resolve, 20)) }
beforeEach(() => {
  vi.clearAllMocks(); route.query = {}
  api.getOptions.mockResolvedValue({ data: [{ warehouseId: '2', warehouseName: '原料仓' }] })
  api.getItems.mockResolvedValue({ data: [{ itemValue: 'M', label: '米' }] })
  api.children.mockResolvedValue({ data: [legacy(), standard()] }); api.inventory.mockResolvedValue({ data: [batch()] })
  api.subdivide.mockResolvedValue({ data: { transferNo: 'LS-001' } }); api.add.mockResolvedValue({}); api.update.mockResolvedValue({}); api.importLocation.mockResolvedValue({ data: '导入完成' })
  api.naming.mockResolvedValue({ data: { warehouseId: 2, warehouseCode: 'WH02', codePrefix: 'R', tempCodePrefix: 'RT-' } })
  api.generate.mockResolvedValue({ data: Array.from({ length: 20 }, (_, index) => 200 + index) })
})
afterEach(() => { wrappers.splice(0).forEach(wrapper => wrapper.unmount()); document.body.innerHTML = '' })

describe('库位标准建位真实组件回归（dev-20261213-016）', () => {
  it('从真实仓库选项加载，旧版非标位置原样显示，空容量不影响收发存渲染', async () => {
    const wrapper = render(LocationPage); await settle()
    expect(api.children).toHaveBeenCalledWith(2)
    expect(api.tree).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('I区架二，顶层 格')
    expect(wrapper.text()).toContain('200 / 6 / 194 M')
    expect(wrapper.text()).toContain('未启用')
    expect(wrapper.text()).not.toContain('NaN')
  })

  it('按 区/架/层/格 段新增：编码只读预览，提交不带自定义名称与编码', async () => {
    const wrapper = render(LocationPage); await settle()
    const vm = wrapper.vm as any
    vm.visible = true; await settle()
    vm.form.locationType = 'normal'
    vm.form.areaCode = 'F'; vm.form.shelfCode = '01'; vm.form.levelCode = '03'; vm.form.positionCode = '02'
    await settle()
    expect(vm.previewName).toBe('F区-01架-03层-02格')
    expect(vm.previewCode).toBe('RF-R01L03B02')
    await vm.save(); await settle()
    expect(api.add).toHaveBeenCalledWith(expect.objectContaining({
      warehouseId: 2, locationType: 'normal', areaCode: 'F', shelfCode: '01', levelCode: '03', positionCode: '02', tempName: '',
    }))
    expect(api.add.mock.calls[0][0]).not.toHaveProperty('locationName')
    expect(api.add.mock.calls[0][0]).not.toHaveProperty('locationCode')
  })

  it('临时位走独立通道：名称含 | 或超长时提示并不提交', async () => {
    const wrapper = render(LocationPage); await settle()
    const vm = wrapper.vm as any
    vm.visible = true; await settle()
    vm.form.locationType = TEMP_LOCATION_TYPE
    await settle()
    vm.form.tempName = '印刷|室'
    await vm.save(); await settle()
    expect(api.add).not.toHaveBeenCalled()
    vm.form.tempName = '印刷室'
    await settle()
    await vm.save(); await settle()
    expect(api.add).toHaveBeenCalledWith(expect.objectContaining({ locationType: TEMP_LOCATION_TYPE, tempName: '印刷室' }))
  })

  it('批量生成 F区/01架/03层 格 1-20：一次提交区间，父节点由服务端复用', async () => {
    const wrapper = render(LocationPage); await settle()
    const vm = wrapper.vm as any
    vm.openGenerate(); await settle()
    vm.gen.areaCode = 'F'; vm.gen.shelfCode = '01'; vm.gen.levelCode = '03'; vm.gen.cellFrom = 1; vm.gen.cellTo = 20
    await settle()
    expect(vm.genPreview).toContain('共 20 个')
    await vm.doGenerate(); await settle()
    expect(api.generate).toHaveBeenCalledWith({ warehouseId: 2, areaCode: 'F', shelfCode: '01', levelCode: '03', cellFrom: 1, cellTo: 20 })
    expect(api.children).toHaveBeenCalledTimes(2)
  })

  it('位置树逐层懒加载：首屏只取区，展开后再按 parentId 取下一层', async () => {
    const roots = ['A区', 'B区', 'C区', 'D区'].map((name, index) => ({
      locationId: 100 + index, warehouseId: 2, locationCode: `M${index}`, locationName: name, path: name,
      parentId: null, capacity: null, usedCapacity: null, capacityEnabled: false,
      status: LocationStatusEnum.NORMAL.value, leaf: false, hasChildren: true, children: [], balances: [],
    }))
    const next = [{ ...roots[0], locationId: 200, parentId: 100, locationName: 'A区-01架', locationCode: 'MA-R01', path: 'A区 / A区-01架', leaf: true, hasChildren: false }]
    api.children.mockReset()
    api.children.mockResolvedValueOnce({ data: roots }).mockResolvedValueOnce({ data: next })
    const wrapper = render(LocationPage); await settle()
    expect(api.children).toHaveBeenCalledTimes(1)
    expect(api.children).toHaveBeenLastCalledWith(2)
    expect(api.tree).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('A区')
    expect(wrapper.text()).not.toContain('A区-01架')
    const table = wrapper.findComponent({ name: 'ElTable' })
    expect(table.props('lazy')).toBe(true)
    expect(table.props('defaultExpandAll')).toBe(false)
    const resolved = await new Promise<any[]>((resolve) => {
      (wrapper.vm as any).loadChildren(roots[0], {}, resolve)
    })
    expect(api.children).toHaveBeenLastCalledWith(2, 100)
    expect(resolved.map((row: any) => row.locationName)).toEqual(['A区-01架'])
  })

  it('导入按段提交，区域/架/层/格不合规时整批不提交', async () => {
    const wrapper = render(ImportDialog, { visible: true, warehouseId: 2 }); await settle()
    const vm = wrapper.vm as any
    vm.rows.push({ areaCode: 'F', shelfCode: '01', levelCode: '03', positionCode: '02', tempName: '', remark: '' })
    vm.rows.push({ areaCode: 'R', shelfCode: '1', levelCode: '', positionCode: '', tempName: '', remark: '' })
    await vm.save(); await settle()
    expect(api.importLocation).not.toHaveBeenCalled()
    vm.rows.splice(1, 1)
    vm.rows.push({ areaCode: '', shelfCode: '', levelCode: '', positionCode: '', tempName: '印刷室', remark: '' })
    await vm.save(); await settle()
    expect(api.importLocation).toHaveBeenCalledWith(expect.arrayContaining([
      expect.objectContaining({ areaCode: 'F', shelfCode: '01', levelCode: '03', positionCode: '02', tempName: '' }),
      expect.objectContaining({ tempName: '印刷室', locationType: TEMP_LOCATION_TYPE }),
    ]), 2)
  })
})
