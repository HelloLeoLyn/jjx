import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElMessageBox } from 'element-plus'
import FormulaPage from '../index.vue'
import { inkFormulaApi } from '@/api/engineering/inkFormula'
import { colorArchiveApi } from '@/api/engineering/colorSample'

const permissions = vi.hoisted(() => ({ allowEdit: true }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    hasPermission: (permission: string) => permission === 'ink:edit' ? permissions.allowEdit : true,
    nickName: '张三',
    userName: 'zhangsan',
  }),
}))
vi.mock('@/api/engineering/inkFormula', () => ({
  inkFormulaApi: {
    list: vi.fn(), detail: vi.fn(), enabled: vi.fn(), lastBatch: vi.fn(),
    create: vi.fn(), update: vi.fn(), updateStatus: vi.fn(), remove: vi.fn(),
  },
}))

vi.mock('@/api/engineering/colorSample', () => ({ colorArchiveApi: { list: vi.fn() } }))

const wrap = {
  formulaId: 1, colorNo: 'RAL 2005', name: '标准RAL2005', status: 1, remark: '备注',
  lineCount: 2, totalGrams: 100, updateTime: '2026-12-16 10:00:00', updateBy: '张三',
}
const detail = {
  ...wrap,
  lines: [
    { lineId: 1, materialId: 11, materialName: '黄基墨', grams: 60, sortOrder: 1 },
    { lineId: 2, materialId: 12, materialName: '白基墨', grams: 40, sortOrder: 2 },
  ],
}
const wrappers: ReturnType<typeof mount>[] = []
function render() {
  const w = mount(FormulaPage, {
    global: {
      plugins: [ElementPlus],
      stubs: {
        ElDialog: {
          props: ['modelValue'],
          emits: ['closed'],
          template: '<div v-if="modelValue" data-dialog><slot/><slot name="footer"/></div>',
        },
        ElDropdown: { template: '<div class="test-row-menu"><slot/><slot name="dropdown"/></div>' },
        ElDropdownMenu: { template: '<div><slot/></div>' },
        ElDropdownItem: { emits: ['click'], template: '<button @click="$emit(\'click\')"><slot/></button>' },
        ColorCodePicker: {
          name: 'ColorCodePicker',
          props: ['modelValue'],
          emits: ['update:modelValue'],
          template: '<input class="color-code-stub" :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />',
        },
        MaterialSelector: { name: 'MaterialSelector', template: '<div class="material-selector-stub" />' },
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof mount>) => (w.vm as any).$.setupState
beforeEach(() => {
  vi.clearAllMocks()
  permissions.allowEdit = true
  vi.mocked(colorArchiveApi.list).mockResolvedValue({ data: { records: [{ id: 1, code: 'RAL 2005', label: 'RAL 2005', active: true, hex: '#FE5000' }], total: 1 } } as never)
  vi.mocked(inkFormulaApi.list).mockResolvedValue({ data: { records: [wrap], total: 1 } } as never)
  vi.mocked(inkFormulaApi.detail).mockResolvedValue({ data: detail } as never)
  vi.mocked(inkFormulaApi.create).mockResolvedValue({ data: detail } as never)
  vi.mocked(inkFormulaApi.update).mockResolvedValue({ data: detail } as never)
  vi.mocked(inkFormulaApi.updateStatus).mockResolvedValue({ data: { ...wrap, status: 0 } } as never)
  vi.mocked(inkFormulaApi.remove).mockResolvedValue({ data: null } as never)
})
afterEach(() => {
  wrappers.splice(0).forEach(w => w.unmount())
  vi.restoreAllMocks()
})

describe('油墨配方库页面', () => {
  it('列表加载并按色号/关键字/状态查询', async () => {
    const w = render()
    await flushPromises()
    expect(inkFormulaApi.list).toHaveBeenCalledWith(expect.objectContaining({ pageNum: 1, pageSize: 20 }))
    expect(w.text()).toContain('RAL 2005')
    expect(w.text()).toContain('标准RAL2005')
    expect(w.text()).toContain('正常')
    const s = state(w)
    s.colorNoFilter = 'RAL 2005'
    s.keyword = '标准'
    s.statusFilter = 0
    await s.load(1)
    await flushPromises()
    expect(inkFormulaApi.list).toHaveBeenLastCalledWith({
      colorNo: 'RAL 2005', keyword: '标准', status: 0, pageNum: 1, pageSize: 20,
    })
  })

  it('新建配方：弹窗、原料行选择与克数、校验重复后保存', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    s.form.name = '标准配方'
    s.form.remark = '试调备注'
    s.form.lines[0].materialId = 11
    s.form.lines[0].name = '黄基墨'
    s.form.lines[0].grams = 60
    s.addLine()
    s.form.lines[1].materialId = 11
    s.form.lines[1].name = '黄基墨'
    s.form.lines[1].grams = 40
    await s.save()
    expect(inkFormulaApi.create).not.toHaveBeenCalled()
    s.form.lines[1].materialId = 12
    s.form.lines[1].name = '白基墨'
    await s.save()
    await flushPromises()
    expect(inkFormulaApi.create).toHaveBeenCalledWith({
      colorNo: 'RAL 2005', name: '标准配方', status: 1, remark: '试调备注',
      lines: [{ materialId: 11, grams: 60 }, { materialId: 12, grams: 40 }],
    })
    expect(inkFormulaApi.list).toHaveBeenCalledTimes(2)
  })

  it('编辑弹窗回填详情并更新配方', async () => {
    const w = render()
    await flushPromises()
    await w.findAll('.el-table__row button').find(button => button.text() === '编辑')!.trigger('click')
    await flushPromises()
    const s = state(w)
    expect(inkFormulaApi.detail).toHaveBeenCalledWith(1)
    expect(s.form.colorNo).toBe('RAL 2005')
    expect(s.form.name).toBe('标准RAL2005')
    expect(s.form.lines.map((line: any) => line.grams)).toEqual([60, 40])
    s.form.name = '标准RAL2005V2'
    s.form.lines[0].grams = 70
    await w.findAll('button').find(button => button.text() === '保存')!.trigger('click')
    await flushPromises()
    expect(inkFormulaApi.update).toHaveBeenCalledWith(1, {
      colorNo: 'RAL 2005', name: '标准RAL2005V2', status: 1, remark: '备注',
      lines: [{ materialId: 11, grams: 70 }, { materialId: 12, grams: 40 }],
    })
  })

  it('停用/启用配方需确认并刷新；删除配方需确认', async () => {
    vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm')
    const w = render()
    await flushPromises()
    await w.findAll('.el-table__row button').find(button => button.text() === '停用')!.trigger('click')
    await flushPromises()
    expect(inkFormulaApi.updateStatus).toHaveBeenCalledWith(1, false)
    expect(inkFormulaApi.list).toHaveBeenCalledTimes(2)

    await w.findAll('.el-table__row button').find(button => button.text() === '删除')!.trigger('click')
    await flushPromises()
    expect(inkFormulaApi.remove).toHaveBeenCalledWith(1)
    expect(inkFormulaApi.list).toHaveBeenCalledTimes(3)
  })

  it('仅 ink:view 时隐藏写按钮且不能保存配方', async () => {
    permissions.allowEdit = false
    const w = render()
    await flushPromises()
    const filterLabels = w.find('.formula-filter').findAll('button').map(button => button.text())
    expect(filterLabels).toContain('查询')
    expect(filterLabels).not.toContain('新建配方')
    const rowLabels = w.findAll('.el-table__row button').map(button => button.text())
    expect(rowLabels).toContain('查看')
    expect(rowLabels).not.toContain('编辑')
    expect(rowLabels).not.toContain('停用')
    expect(rowLabels).not.toContain('启用')
    expect(rowLabels).not.toContain('删除')
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    s.form.lines[0].materialId = 11
    s.form.lines[0].name = '黄基墨'
    s.form.lines[0].grams = 60
    await s.save()
    expect(inkFormulaApi.create).not.toHaveBeenCalled()
    expect(inkFormulaApi.update).not.toHaveBeenCalled()
  })
})


describe('配方库布局与只读展示（dev-20261216-028）', () => {
  it('档案色样和维护人展示，重置清除全部筛选并回到第一页', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    expect(w.find('.formula-table .color-chip').attributes('style')).toContain('background-color: rgb(254, 80, 0)')
    expect(w.text()).toContain('张三')
    s.colorNoFilter = 'RAL 2005'; s.keyword = '标准'; s.statusFilter = 0
    await s.load(3); await flushPromises()
    expect(w.find('.selection-tip').text()).toContain('最近更新的一条')
    const reset = w.findAll('button').find(button => button.text() === '重置')!
    await reset.trigger('click'); await flushPromises()
    expect(inkFormulaApi.list).toHaveBeenLastCalledWith({ colorNo: undefined, keyword: undefined, status: undefined, pageNum: 1, pageSize: 20 })
    expect(w.find('.selection-tip').exists()).toBe(false)
  })

  it('原料配比随克数实时变化，底部合计可见，百分比不进入保存参数', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    await s.open(wrap); await flushPromises()
    expect(w.find('.ingredient-table').text()).toContain('60.00%')
    expect(w.find('.ingredient-table').text()).toContain('40.00%')
    expect(w.find('.total-summary').text()).toContain('100')
    s.form.lines[0].grams = 70
    await flushPromises()
    expect(w.find('.ingredient-table').text()).toContain('63.64%')
    expect(w.find('.total-summary').text()).toContain('110')
    await s.save()
    expect(inkFormulaApi.update).toHaveBeenLastCalledWith(1, {
      colorNo: 'RAL 2005', name: '标准RAL2005', status: 1, remark: '备注',
      lines: [{ materialId: 11, grams: 70 }, { materialId: 12, grams: 40 }],
    })
  })

  it('空行和零重量不出现 NaN/Infinity 或伪造百分比', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    expect(w.find('.ingredient-table').text()).not.toMatch(/NaN|Infinity/)
    expect(s.percentageText(undefined)).toBe('—')
    expect(s.totalGrams).toBe(0)
    s.form.lines[0].grams = 0
    expect(s.percentageText(0)).toBe('—')
    await s.save()
    expect(inkFormulaApi.create).not.toHaveBeenCalled()
  })

  it('配方详情以文字展示，不渲染输入框或修改入口，也不能直接调用保存', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    await s.open(wrap, true); await flushPromises()
    const dialog = w.find('[data-dialog]')
    expect(dialog.text()).toContain('黄基墨')
    expect(dialog.text()).toContain('白基墨')
    expect(dialog.text()).toContain('60.00%')
    expect(dialog.text()).toContain('备注')
    expect(dialog.findAll('input,textarea,select')).toHaveLength(0)
    expect(dialog.findAll('button').map(button => button.text())).toEqual(['关闭'])
    await s.save()
    expect(inkFormulaApi.create).not.toHaveBeenCalled()
    expect(inkFormulaApi.update).not.toHaveBeenCalled()
  })

  it('停用和删除的确认取消后不发写请求', async () => {
    vi.spyOn(ElMessageBox, 'confirm').mockRejectedValue('cancel')
    const w = render(); await flushPromises()
    const menu = w.find('.test-row-menu')
    await menu.findAll('button').find(button => button.text() === '停用')!.trigger('click')
    await flushPromises()
    await menu.findAll('button').find(button => button.text() === '删除')!.trigger('click')
    await flushPromises()
    expect(inkFormulaApi.updateStatus).not.toHaveBeenCalled()
    expect(inkFormulaApi.remove).not.toHaveBeenCalled()
  })
})
