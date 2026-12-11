import { afterEach, describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { ElOption, ElOptionGroup, ElSelect } from 'element-plus'
import EngineeringImageTypeSelect from '../EngineeringImageTypeSelect.vue'
import {
  availableImageGroupsFromRouting,
  buildEngineeringImageTypeGroups,
  engineeringImageGroupOf,
  engineeringImageTypeLabel,
  type EngineeringImageDocType,
} from '../engineeringImageTypeGroups'

/** 与 sys_attachment_type 三级树一致的最小样本（ENGINEERING_DOC → 部位分组 → 叶子）。 */
const types: EngineeringImageDocType[] = [
  {
    code: 'ENG_PNL_PM',
    name: '印刷主图·面板',
    parentCode: 'ENG_PNL',
    categoryName: '面板',
    subTypeName: '印刷主图',
  },
  {
    code: 'ENG_PNL_FV',
    name: '正视图·面板',
    parentCode: 'ENG_PNL',
    categoryName: '面板',
    subTypeName: '正视图',
  },
  {
    code: 'ENG_UPR_FV',
    name: '正视图·上线',
    parentCode: 'ENG_UPR',
    categoryName: '上线',
    subTypeName: '正视图',
  },
  {
    code: 'ENG_LWR_PM',
    name: '印刷主图·下线',
    parentCode: 'ENG_LWR',
    categoryName: '下线',
    subTypeName: '印刷主图',
  },
  {
    code: 'ENG_DD_FE',
    name: '刀模设计·正面刀锋图',
    parentCode: 'ENG_DD',
    categoryName: '刀模设计',
    subTypeName: '正面刀锋图',
  },
  {
    code: 'ENG_DD_FB',
    name: '刀模设计·正面刀背图',
    parentCode: 'ENG_DD',
    categoryName: '刀模设计',
    subTypeName: '正面刀背图',
  },
  { code: 'ENG_STR', name: '结构图', parentCode: 'ENGINEERING_DOC', categoryName: '结构图' },
  { code: 'ENG_EXP', name: '爆炸图', parentCode: 'ENGINEERING_DOC', categoryName: '爆炸图' },
  { code: 'ENG_PC', name: '产品彩图', parentCode: 'ENGINEERING_DOC', categoryName: '产品彩图' },
  { code: 'ENG_DIE', name: '刀模图', parentCode: 'ENGINEERING_DOC', categoryName: '刀模图' },
  { code: 'ENG_FLM', name: '菲林', parentCode: 'ENGINEERING_DOC', categoryName: '菲林' },
]

const wrappers: ReturnType<typeof mount>[] = []
function mountSelect(props: Record<string, unknown>) {
  const wrapper = mount(EngineeringImageTypeSelect, { props, attachTo: document.body })
  wrappers.push(wrapper)
  return wrapper
}

afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('工程图片类型分组（dev-20261211-015）', () => {
  it('分组判定 categoryName 优先，缺省按 ENG_ 编码前缀，最后落到其他', () => {
    // categoryName 命中时压过编码前缀。
    expect(
      engineeringImageGroupOf({
        code: 'ENG_PNL_PM',
        name: '印刷主图·面板',
        categoryName: '上线',
        subTypeName: '印刷主图',
      })
    ).toBe('UP_LINE')
    expect(
      engineeringImageGroupOf({ code: 'ENG_UPR_FV', name: '正视图·上线', subTypeName: '正视图' })
    ).toBe('UP_LINE')
    expect(engineeringImageGroupOf({ code: 'ENG_LWR_PM', name: '印刷主图·下线' })).toBe('DOWN_LINE')
    expect(engineeringImageGroupOf({ code: 'ENG_DD_FB', name: '刀模设计·正面刀背图' })).toBe(
      'DIE'
    )
    // ENG_DIE 是「刀模图」而不是刀模设计组，不能误归到 ENG_DD_ 前缀。
    expect(engineeringImageGroupOf({ code: 'ENG_DIE', name: '刀模图' })).toBe('OTHER')
    expect(engineeringImageGroupOf({ code: 'ENG_STR', name: '结构图' })).toBe('OTHER')
  })

  it('与字典一致的 label 优先取 subTypeName，没有则回退 name', () => {
    expect(engineeringImageTypeLabel(types[0])).toBe('印刷主图')
    expect(engineeringImageTypeLabel(types[6])).toBe('结构图')
  })

  it('按 面板/上线/下线/刀模设计/其他 顺序分组，其他收纳 7 个通用类型', () => {
    const groups = buildEngineeringImageTypeGroups(types)
    expect(groups.map((group) => group.label)).toEqual([
      '面板',
      '上线',
      '下线',
      '刀模设计',
      '其他',
    ])
    expect(groups[0].types).toEqual([
      { code: 'ENG_PNL_PM', label: '印刷主图' },
      { code: 'ENG_PNL_FV', label: '正视图' },
    ])
    expect(groups[3].types.map((option) => option.code)).toEqual(['ENG_DD_FE', 'ENG_DD_FB'])
    expect(groups[4].types.map((option) => option.label)).toEqual([
      '结构图',
      '爆炸图',
      '产品彩图',
      '刀模图',
      '菲林',
    ])
  })

  it('产品只有面板组时隐藏上线/下线，刀模设计与其他始终保留', () => {
    const groups = buildEngineeringImageTypeGroups(types, ['PANEL'])
    expect(groups.map((group) => group.label)).toEqual(['面板', '刀模设计', '其他'])
    const codes = groups.flatMap((group) => group.types.map((option) => option.code))
    expect(codes).not.toContain('ENG_UPR_FV')
    expect(codes).not.toContain('ENG_LWR_PM')
    expect(codes).toContain('ENG_PNL_PM')
    expect(codes).toContain('ENG_DD_FE')
    expect(codes).toContain('ENG_STR')
  })

  it('availableGroups 为空数组表示不过滤，独立工程图片页保持全量', () => {
    expect(buildEngineeringImageTypeGroups(types, []).map((group) => group.key)).toEqual([
      'PANEL',
      'UP_LINE',
      'DOWN_LINE',
      'DIE',
      'OTHER',
    ])
  })

  it('工艺路线只取 PANEL/UP_LINE/DOWN_LINE 去重，其他类别不参与过滤', () => {
    expect(
      availableImageGroupsFromRouting([
        { processCategory: 'DOWN_LINE' },
        { processCategory: 'PANEL' },
        { processCategory: 'PANEL' },
        { processCategory: 'OTHER' },
        { processCategory: null },
      ])
    ).toEqual(['PANEL', 'DOWN_LINE'])
    expect(availableImageGroupsFromRouting([])).toEqual([])
    expect(availableImageGroupsFromRouting(null)).toEqual([])
  })
})

describe('工程图片类型选择组件', () => {
  it('回显：modelValue 交给 el-select 并显示对应短名', async () => {
    const wrapper = mountSelect({ modelValue: 'ENG_PNL_FV', types })
    await flushPromises()
    expect(wrapper.findComponent(ElSelect).props('modelValue')).toBe('ENG_PNL_FV')
    expect(wrapper.find('.el-select__placeholder').text()).toContain('正视图')
  })

  it('分组标题与选项按过滤结果渲染，label 用 subTypeName', () => {
    const wrapper = mountSelect({ types, availableGroups: ['PANEL'] })
    const groupLabels = wrapper
      .findAllComponents(ElOptionGroup)
      .map((group) => group.props('label'))
    expect(groupLabels).toEqual(['面板', '刀模设计', '其他'])
    const optionLabels = wrapper.findAllComponents(ElOption).map((option) => option.props('label'))
    expect(optionLabels).toContain('印刷主图')
    expect(optionLabels).not.toContain('正视图·上线')
  })

  it('选择与清空原样抛出 update:modelValue，清空归一为 null', () => {
    const wrapper = mountSelect({ modelValue: 'ENG_PNL_PM', types })
    const select = wrapper.findComponent(ElSelect)
    select.vm.$emit('update:modelValue', 'ENG_DD_FE')
    select.vm.$emit('update:modelValue', '')
    expect(wrapper.emitted('update:modelValue')).toEqual([['ENG_DD_FE'], [null]])
  })
})
