import { describe, expect, it } from 'vitest'
import {
  materialColorText,
  normalizeMaterialColorSelection,
  parseMaterialColorItems,
  resolveMaterialColorLabels,
  serializeMaterialColors,
  sortMaterialColors,
} from '../materialColors'

const options = [
  { code: 'RED', label: '红' },
  { code: 'YELLOW_GREEN', label: '黄绿' },
  { code: 'TRANSPARENT', label: '透明' },
]

describe('物料颜色文本列表', () => {
  it('读取 JSON 列表与历史单值，旧组合标签不拆分', () => {
    expect(parseMaterialColorItems('["红","黄绿"]')).toEqual(['红', '黄绿'])
    expect(parseMaterialColorItems('透明')).toEqual(['透明'])
    expect(parseMaterialColorItems('红+黄绿')).toEqual(['红+黄绿'])
    expect(parseMaterialColorItems('')).toEqual([])
  })

  it('历史字典代码映射为标签，并按字典顺序固定排列', () => {
    expect(resolveMaterialColorLabels('["YELLOW_GREEN","RED"]', options)).toEqual(['红', '黄绿'])
    expect(sortMaterialColors(['黄绿', '红', '未知'], options)).toEqual(['红', '黄绿', '未知'])
  })

  it('保存为 JSON 文本列表，展示用加号连接', () => {
    expect(serializeMaterialColors(['黄绿', '红'], options)).toBe('["红","黄绿"]')
    expect(serializeMaterialColors([], options)).toBe('')
    expect(materialColorText('["红","黄绿"]', options)).toBe('红+黄绿')
  })

  it('多选上限生效，重复颜色去重', () => {
    expect(normalizeMaterialColorSelection(['红', '红', '黄绿', '透明'], options, 2)).toEqual([
      '红',
      '黄绿',
    ])
  })
})
