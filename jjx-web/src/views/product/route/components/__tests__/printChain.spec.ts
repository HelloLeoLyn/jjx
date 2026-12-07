import { describe, expect, it } from 'vitest'
import {
  boundStyleId,
  buildChainFields,
  chainStyleName,
  clearChainFields,
  pickChainPerStyle,
  snapshotVersion,
  sortChainsByStyleNo,
  structureTabForPosition,
  type PrintChainRow,
} from '../printChain'

const row = (overrides: Partial<PrintChainRow> = {}): PrintChainRow => ({
  styleId: 20,
  styleNo: 'ST20',
  name: '反印黑色',
  colorNo: 'PANTONE 185C',
  mesh: 200,
  filmId: 10,
  filmNo: 'FL10',
  plateId: 40,
  plateNo: 'PL40',
  plateStatus: 'RELEASED',
  plateUsable: true,
  ...overrides,
})

describe('印刷链共用规则', () => {
  it('按样式归组，优先已放行可用版，其次任意版，最后无版', () => {
    const picked = pickChainPerStyle([
      row({ styleId: 20, plateId: null, plateUsable: null }),
      row({ styleId: 20, plateId: 41, plateStatus: 'PENDING', plateUsable: false }),
      row({ styleId: 20, plateId: 42, plateStatus: 'RELEASED', plateUsable: true }),
      row({ styleId: 21, styleNo: 'ST21', name: '反印白色', plateId: null }),
    ])
    expect(picked).toHaveLength(2)
    expect(picked.find((item) => item.styleId === 20)?.plateId).toBe(42)
    expect(picked.find((item) => item.styleId === 21)?.plateId).toBeNull()
  })

  it('批量加载按样式号升序（自然排序）', () => {
    const sorted = sortChainsByStyleNo([
      row({ styleNo: 'ST-2612-0010', styleId: 30 }),
      row({ styleNo: 'ST-2612-0002', styleId: 20 }),
      row({ styleNo: 'ST-2612-0001', styleId: 21 }),
    ])
    expect(sorted.map((item) => item.styleNo)).toEqual(['ST-2612-0001', 'ST-2612-0002', 'ST-2612-0010'])
  })

  it('印序为空或仍是上一个样式名时带出样式名称，手填名不覆盖', () => {
    expect(buildChainFields(row(), '{}', '', '')?.processName).toBe('反印黑色')
    expect(buildChainFields(row(), '{}', '反印黑色', '反印黑色')?.processName).toBe('反印黑色')
    expect(buildChainFields(row(), '{}', '第一道丝印', '反印黑色')?.processName).toBeUndefined()
  })

  it('生成字段只含一个样式，目数默认带出且不覆盖既有上下限', () => {
    const fields = buildChainFields(row(), '{"meshMin":100,"meshMax":120}', '', '')!
    const binding = JSON.parse(fields.filmStyleJson)
    expect(binding.styles).toHaveLength(1)
    expect(binding.styles[0].styleId).toBe(20)
    expect(JSON.parse(fields.printRequirements)).toMatchObject({ meshMin: 100, meshMax: 120 })
    expect(fields.defaultPlateId).toBe(40)
    expect(fields.artworkVersionId).toBeNull()
    const fresh = JSON.parse(buildChainFields(row(), null, '', '')!.printRequirements)
    expect(fresh).toMatchObject({ meshMin: 200, meshMax: 200 })
  })

  it('清空链时只在印序仍是样式名时清空', () => {
    expect(clearChainFields('反印黑色', '反印黑色').processName).toBe('')
    expect(clearChainFields('反印黑色', '第一道丝印')).not.toHaveProperty('processName')
    expect(clearChainFields('反印黑色', '')?.processName).toBeUndefined()
  })

  it('版位映射结构页签，未知版位回落空串', () => {
    const tabs = [
      { value: 'PANEL', label: '面板' },
      { value: 'UPLINE', label: '上线' },
      { value: 'DOWNLINE', label: '下线' },
    ]
    expect(structureTabForPosition('面板', tabs)).toBe('PANEL')
    expect(structureTabForPosition('上线印刷', tabs)).toBe('UPLINE')
    expect(structureTabForPosition('其它', tabs)).toBe('')
    expect(structureTabForPosition(null, tabs)).toBe('')
  })

  it('无档案样式也生成单样式快照（提交时按样式冻结版本）', () => {
    const fields = buildChainFields(row({ filmId: null, filmNo: null, plateId: null, plateNo: null }), '{}', '', '')!
    const binding = JSON.parse(fields.filmStyleJson)
    expect(binding.model).toBe('STYLE')
    expect(binding.filmId).toBeUndefined()
    expect(binding.styles).toHaveLength(1)
    expect(fields.filmId).toBeNull()
    expect(fields.defaultPlateId).toBeNull()
    expect(buildChainFields(row({ styleId: 0 }), '{}', '', '')).toBeNull()
  })

  it('从行快照读取已冻结的版本号，草稿/旧快照返回 null', () => {
    expect(snapshotVersion('{"model":"FILM_VERSION","versionId":5,"versionNo":2}')).toEqual({
      versionId: 5,
      versionNo: 2,
    })
    expect(snapshotVersion('{"model":"FILM","filmId":10,"styles":[]}')).toBeNull()
    expect(snapshotVersion(null)).toBeNull()
  })

  it('绑定样式 ID 只认单一样式，多样式或空快照返回 0', () => {
    expect(boundStyleId('{"styles":[{"styleId":20}]}')).toBe(20)
    expect(boundStyleId('{"styles":[{"styleId":20},{"styleId":21}]}')).toBe(0)
    expect(boundStyleId(null)).toBe(0)
    expect(chainStyleName(row({ name: '' }))).toBe('ST20')
  })
})
