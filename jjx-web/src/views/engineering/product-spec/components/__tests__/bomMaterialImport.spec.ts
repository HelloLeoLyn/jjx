import { describe, expect, it } from 'vitest'
import type { ProjectMaterial } from '@/api/product/workSpec'
import {
  buildBomImportRows,
  defaultBomImportSelection,
  mergeBomImportMaterials,
  projectMaterialsMissingFromBom,
  sameProjectMaterial,
  sortBomVersionsLatestFirst,
} from '../bomMaterialImport'
import { projectMaterialFromBom } from '../docset'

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
const pet = bomRow(6, 'RM000006', 'PET-250', {
  processId: 19,
  processName: '模切',
  quantity: 0.3333,
})

const currentProjectMaterials = (): ProjectMaterial[] => [
  {
    ...projectMaterialFromBom(panel, 0),
    params: '人工规格 1模',
    dieLocation: 'A架一层',
    sortOrder: 0,
  },
  {
    ...projectMaterialFromBom(glue, 1),
    params: '',
    dieLocation: 'B架二层',
    sortOrder: 1,
  },
]

describe('项目材料从 BOM 引入规则', () => {
  it('同名材料按编码/材料ID判定，与后端检查口径一致', () => {
    expect(sameProjectMaterial({ materialCode: 'RM000006', materialId: 6 }, pet)).toBe(true)
    expect(sameProjectMaterial({ materialCode: 'RM000006', materialId: 7 }, pet)).toBe(false)
    expect(sameProjectMaterial({ materialCode: '', materialId: 6 }, pet)).toBe(true)
    expect(sameProjectMaterial({ materialCode: 'RM000099', materialId: 6 }, pet)).toBe(false)
  })

  it('默认只勾选当前项目材料缺失的 BOM 行（PET-250 场景）', () => {
    const rows = buildBomImportRows([panel, glue, pet], currentProjectMaterials())
    expect(rows.map((row) => row.existingIndex)).toEqual([0, 1, null])
    expect(rows.map((row) => row.row.materialCode)).toEqual(['RM000001', 'SFG000002', 'RM000006'])
    expect([...defaultBomImportSelection(rows)]).toEqual([2])
  })

  it('只合并选中的新增行，已有材料不被默认覆盖，手工字段保留', () => {
    const current = currentProjectMaterials()
    const before = JSON.stringify(current)
    const merged = mergeBomImportMaterials(current, [pet], {
      overwriteExisting: false,
    })
    expect(merged.map((row) => row.materialCode)).toEqual([
      'RM000001',
      'SFG000002',
      'RM000006',
    ])
    expect(merged[0]).toEqual(current[0])
    expect(merged[1]).toEqual(current[1])
    expect(merged[2]).toMatchObject({
      materialCode: 'RM000006',
      materialName: 'PET-250',
      processName: '模切',
      quantity: 0.3333,
    })
    expect(JSON.stringify(current)).toBe(before)

    // 即使误传已存在的行，跳过模式也不覆盖。
    const skipped = mergeBomImportMaterials(current, [panel, pet], {
      overwriteExisting: false,
    })
    expect(skipped.map((row) => row.materialCode)).toEqual([
      'RM000001',
      'SFG000002',
      'RM000006',
    ])
    expect(skipped[0]).toEqual(current[0])
  })

  it('明确选择覆盖才更新 BOM 字段；params、刀模位置、项目分组和顺序保留', () => {
    const current = currentProjectMaterials()
    current[0].processName = '手工项目'
    current[0].processId = 88
    current[0].icon = 'manual-icon'
    const merged = mergeBomImportMaterials(
      current,
      [{ ...panel, specification: '120*240mm', quantity: 2, processName: '模切B' }, pet],
      { overwriteExisting: true }
    )
    expect(merged).toHaveLength(3)
    expect(merged[0]).toMatchObject({
      materialCode: 'RM000001',
      specification: '120*240mm',
      quantity: 2,
      params: '人工规格 1模',
      dieLocation: 'A架一层',
      processName: '手工项目',
      processId: 88,
      icon: 'manual-icon',
      sortOrder: 0,
    })
    expect(merged[1]).toEqual(current[1])
    expect(merged[2].materialCode).toBe('RM000006')
  })

  it('BOM 移除项只列出提示，不自动删除；版本按最新优先排序', () => {
    const current = currentProjectMaterials()
    const removed = projectMaterialsMissingFromBom(current, [panel, pet])
    expect(removed.map((row) => row.materialCode)).toEqual(['SFG000002'])
    const sorted = sortBomVersionsLatestFirst([
      { bomId: 2, createTime: '2026-01-01 10:00:00' },
      { bomId: 4, createTime: '2026-03-01 10:00:00' },
      { bomId: 3, createTime: '2026-02-01 10:00:00' },
    ])
    expect(sorted.map((version) => version.bomId)).toEqual([4, 3, 2])
  })
})
