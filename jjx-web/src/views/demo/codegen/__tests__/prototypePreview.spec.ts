import { describe, expect, it } from 'vitest'
import type { PageConfig } from '../types'
import { createDefaultOperations, createDefaultPages, createMockTables } from '../mockData'
import { buildPreviewFiles } from '../preview'

function buildBomFiles(pages: PageConfig[]) {
  const bom = createMockTables().find((table) => table.name === 'engineering_bom')
  if (!bom?.masterDetail) throw new Error('缺少 BOM 主子表示例')
  return buildPreviewFiles({
    module: 'engineering',
    object: 'bom',
    entity: 'EngineeringBom',
    variable: 'engineeringBom',
    tableName: bom.name,
    tableComment: bom.comment,
    permBase: 'engineering:bom',
    apiBase: '/engineering/bom',
    fields: bom.fields,
    operations: createDefaultOperations(),
    pages,
    masterDetail: bom.masterDetail,
    frontendEnabled: true,
    permissionConfig: true,
    backendEnabled: true,
    backendLayers: ['controller', 'service', 'mapper', 'query'],
  })
}

describe('代码生成原型：主子表 BOM 预览', () => {
  it('生成主子表、版本、汇总和明细相关文件', () => {
    const bom = createMockTables().find((table) => table.name === 'engineering_bom')
    expect(bom?.masterDetail).toBeTruthy()
    if (!bom?.masterDetail) return

    const files = buildBomFiles(
      createDefaultPages({
        module: 'engineering',
        object: 'bom',
        tableComment: bom.comment,
        masterDetail: true,
      }),
    )

    const paths = files.map((file) => file.path)
    expect(paths).toEqual(
      expect.arrayContaining([
        expect.stringContaining('/domain/entity/EngineeringBom.java'),
        expect.stringContaining('/domain/entity/EngineeringBomItem.java'),
        expect.stringContaining('/domain/dto/EngineeringBomDTO.java'),
        expect.stringContaining('/domain/vo/EngineeringBomListVO.java'),
        expect.stringContaining('/mapper/EngineeringBomItemMapper.java'),
        expect.stringContaining('/query/EngineeringBomQueryMapper.java'),
        expect.stringContaining('/views/engineering/bom/add.vue'),
        expect.stringContaining('/views/engineering/bom/edit.vue'),
      ]),
    )

    const controller = files.find((file) => file.tag === 'Controller')?.code ?? ''
    expect(controller).toContain('PageResult<EngineeringBomListVO>')
    expect(controller).toContain('EngineeringBomDTO dto')

    const serviceImpl = files.find((file) => file.tag === 'ServiceImpl')?.code ?? ''
    expect(serviceImpl).toContain('engineeringBomItemMapper')
    expect(serviceImpl).toContain('dto.getItems()')
    expect(serviceImpl).toContain('@Transactional(rollbackFor = Exception.class)')

    const queryMapper = files.find((file) => file.tag === 'QueryMapper')?.code ?? ''
    expect(queryMapper).toContain('LEFT JOIN engineering_bom_item')
    expect(queryMapper).toContain('COALESCE(SUM(i.quantity), 0) AS total_quantity')
    expect(queryMapper).toContain('GROUP BY b.bom_id')
    expect(queryMapper).toContain('多版本')

    const listPage = files.find((file) => file.path.endsWith('/index.vue'))?.code ?? ''
    expect(listPage).toContain("prop: 'version'")
    expect(listPage).toContain("prop: 'itemCount'")
    expect(listPage).toContain("prop: 'totalQuantity'")

    const addPage = files.find((file) => file.path.endsWith('/add.vue'))?.code ?? ''
    expect(addPage).toContain('form.items')
    expect(addPage).toContain('addItem')
    expect(addPage).toContain('MaterialSelector')
    expect(addPage).toContain('BOM 明细')
    expect(addPage).toContain('label-width="120px"')
    expect(addPage).toContain('<el-col :span="12">')
    expect(addPage).toContain('<el-col :span="24">')
    expect(addPage).toContain('placeholder="请输入BOM编码"')
    expect(addPage).toContain(':maxlength="64"')

    const types = files.find((file) => file.path.endsWith('/types/engineering/bom.ts'))?.code ?? ''
    expect(types).toContain('items: EngineeringBomItemDTO[]')
    expect(types).toContain('export interface EngineeringBomListVO')
    expect(types).toContain('totalQuantity: number')
  })

  it('单表模型不走主子表分支', () => {
    const table = createMockTables().find((item) => item.name === 'sales_order')
    expect(table?.masterDetail).toBeFalsy()
    if (!table) return
    const files = buildPreviewFiles({
      module: table.module,
      object: 'order',
      entity: table.entity,
      variable: 'salesOrder',
      tableName: table.name,
      tableComment: table.comment,
      permBase: 'sales:order',
      apiBase: '/sales/order',
      fields: table.fields,
      operations: createDefaultOperations(),
      pages: createDefaultPages({
        module: table.module,
        object: 'order',
        tableComment: table.comment,
      }),
      masterDetail: null,
      frontendEnabled: true,
      permissionConfig: true,
      backendEnabled: true,
      backendLayers: ['controller', 'service', 'mapper', 'query'],
    })
    const addPage = files.find((file) => file.path.endsWith('/add.vue'))?.code ?? ''
    expect(addPage).not.toContain('form.items')
    expect(files.find((file) => file.tag === 'Controller')?.code ?? '').toContain(
      'PageResult<SalesOrderVO>',
    )
  })

  it('区块对象停用会从预览代码消失，排序会改变区块顺序', () => {
    const pages = createDefaultPages({
      module: 'engineering',
      object: 'bom',
      tableComment: 'BOM',
      masterDetail: true,
    })
    const add = pages.find((page) => page.key === 'add')
    expect(add).toBeTruthy()
    if (!add) return
    expect(add.blocks[0]).toHaveProperty('type')
    expect(add.blocks[0]).toHaveProperty('enabled')

    add.blocks = add.blocks.map((block) =>
      block.type === 'detailTable' ? { ...block, enabled: false } : block,
    )
    const disabledAdd =
      buildBomFiles(pages).find((file) => file.path.endsWith('/add.vue'))?.code ?? ''
    expect(disabledAdd).not.toContain('BOM 明细')

    add.blocks = add.blocks.map((block) => ({ ...block, enabled: true }))
    const detailBlock = add.blocks.find((block) => block.type === 'detailTable')
    expect(detailBlock).toBeTruthy()
    if (!detailBlock) return
    add.blocks = [detailBlock, ...add.blocks.filter((block) => block.type !== 'detailTable')]
    const reorderedAdd =
      buildBomFiles(pages).find((file) => file.path.endsWith('/add.vue'))?.code ?? ''
    expect(reorderedAdd.indexOf('BOM 明细')).toBeGreaterThanOrEqual(0)
    expect(reorderedAdd.indexOf('BOM 明细')).toBeLessThan(reorderedAdd.indexOf('BOM编码'))
  })
})
