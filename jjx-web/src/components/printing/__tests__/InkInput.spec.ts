import { describe, it, expect, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { ElAutocomplete } from 'element-plus'
import InkInput from '../InkInput.vue'
import VersionStylesEditor from '../VersionStylesEditor.vue'
import { materialApi } from '@/api/inventory/material'
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn() } }))

describe('默认油墨选择与手输', () => {
  it('只查询油墨材质，选择保留ID，手输和清空解除物料关联', async () => {
    vi.mocked(materialApi.search).mockResolvedValue({ data: { records: [{ materialId: 1982, materialCode: 'INK001971', materialName: '黑色油墨' }] } } as any)
    const w = mount(InkInput, { props: { inkNo: '原名', inkMaterialId: 1 } })
    const control = w.findComponent(ElAutocomplete)
    const done = vi.fn()
    await (control.props('fetchSuggestions') as Function)('黑', done)
    expect(materialApi.search).toHaveBeenCalledWith(expect.objectContaining({ keyword: '黑', materialMeta: 'INK', pageSize: 20 }))
    control.vm.$emit('select', done.mock.calls[0][0][0])
    expect(w.emitted('change')!.at(-1)).toEqual([{ inkNo: '黑色油墨（INK001971）', inkMaterialId: 1982 }])
    control.vm.$emit('input', '手输')
    expect(w.emitted('change')!.at(-1)).toEqual([{ inkNo: '手输', inkMaterialId: null }])
    control.vm.$emit('clear')
    expect(w.emitted('change')!.at(-1)).toEqual([{ inkNo: '', inkMaterialId: null }])
    w.unmount()
  })
  it('默认油墨编辑不丢失样式编号、名称及色号，不修改原数组', async () => {
    const rows = [{ styleNo: 'A', name: '正面', inkColor: 'C001' }]
    const w = mount(VersionStylesEditor, { props: { modelValue: rows } })
    await flushPromises()
    w.findComponent(InkInput).vm.$emit('change', { inkNo: '黑色油墨', inkMaterialId: 1982 })
    expect(w.emitted('update:modelValue')![0][0]).toEqual([{ ...rows[0], inkNo: '黑色油墨', inkMaterialId: 1982 }])
    expect(rows[0]).not.toHaveProperty('inkNo')
    w.unmount()
  })
})
