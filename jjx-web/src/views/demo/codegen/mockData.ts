import type {
  FieldControl,
  MockTable,
  OperationRow,
  PageBlock,
  PageConfig,
  TableField,
} from './types'
import { createPageBlocks } from './types'

function controlOf(sqlType: string): FieldControl {
  const type = sqlType.toLowerCase()
  if (/^(bigint|tinyint|smallint|int|decimal|numeric)/.test(type)) return 'number'
  if (/^(datetime|timestamp)/.test(type)) return 'datetime'
  if (/^date/.test(type)) return 'date'
  return 'input'
}

function createField(
  name: string,
  type: string,
  comment: string,
  overrides: Partial<TableField> = {},
): TableField {
  return {
    name,
    type,
    comment,
    required: false,
    inQuery: false,
    inList: true,
    inForm: true,
    control: controlOf(type),
    dict: '',
    queryMode: 'like',
    unique: false,
    defaultValue: '',
    readonly: false,
    hiddenWhen: '',
    formSpan: 0,
    placeholder: '',
    maxlength: 0,
    ...overrides,
  }
}

/** 演示表结构；真实实现计划从 information_schema 读取 */
export function createMockTables(): MockTable[] {
  return [
    {
      name: 'sales_order',
      comment: '销售订单',
      module: 'sales',
      entity: 'SalesOrder',
      fields: [
        createField('id', 'bigint', '主键', {
          required: true,
          inList: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
        createField('order_no', 'varchar(32)', '订单号', {
          required: true,
          inQuery: true,
          queryMode: 'like',
          unique: true,
        }),
        createField('customer_name', 'varchar(128)', '客户名称', {
          required: true,
          inQuery: true,
          queryMode: 'like',
          control: 'customer',
        }),
        createField('order_status', 'varchar(32)', '订单状态', {
          required: true,
          inQuery: true,
          queryMode: 'eq',
          control: 'select',
          dict: 'sales_order_status',
        }),
        createField('delivery_date', 'date', '交货日期', {
          inList: true,
          control: 'date',
        }),
        createField('remark', 'varchar(255)', '备注', {
          inList: false,
          inForm: true,
          control: 'textarea',
        }),
        createField('create_time', 'datetime', '创建时间', {
          inList: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
      ],
    },
    {
      name: 'inventory_material',
      comment: '物料',
      module: 'inventory',
      entity: 'InventoryMaterial',
      fields: [
        createField('id', 'bigint', '主键', {
          required: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
        createField('material_code', 'varchar(64)', '物料编码', {
          required: true,
          inQuery: true,
          queryMode: 'like',
          unique: true,
        }),
        createField('material_name', 'varchar(128)', '物料名称', {
          required: true,
          inQuery: true,
          queryMode: 'like',
        }),
        createField('category_id', 'bigint', '物料分类', {
          inQuery: true,
          queryMode: 'eq',
          control: 'select',
          dict: 'material_category',
        }),
        createField('spec', 'varchar(255)', '规格', {
          inQuery: true,
          queryMode: 'like',
        }),
        createField('unit', 'varchar(16)', '单位', {
          inQuery: false,
          control: 'select',
          dict: 'unit',
        }),
        createField('status', 'tinyint', '状态', {
          required: true,
          inQuery: true,
          queryMode: 'eq',
          control: 'switch',
        }),
        createField('remark', 'varchar(255)', '备注', {
          inList: false,
          inForm: true,
          control: 'textarea',
        }),
        createField('create_time', 'datetime', '创建时间', {
          inList: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
      ],
    },
    {
      name: 'quality_inspection',
      comment: '检验单',
      module: 'quality',
      entity: 'QualityInspection',
      fields: [
        createField('id', 'bigint', '主键', {
          required: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
        createField('inspection_no', 'varchar(32)', '检验单号', {
          required: true,
          inQuery: true,
          queryMode: 'like',
          unique: true,
        }),
        createField('batch_no', 'varchar(64)', '批次号', {
          required: true,
          inQuery: true,
          queryMode: 'like',
        }),
        createField('inspect_result', 'varchar(16)', '检验结果', {
          required: true,
          inQuery: true,
          queryMode: 'eq',
          control: 'select',
          dict: 'quality_inspect_result',
        }),
        createField('inspector', 'varchar(64)', '检验员', {
          inQuery: true,
          queryMode: 'like',
          control: 'user',
        }),
        createField('inspected_at', 'datetime', '检验时间', {
          inQuery: true,
          queryMode: 'range',
          control: 'datetime',
        }),
        createField('remark', 'varchar(255)', '备注', {
          inList: false,
          inForm: true,
          control: 'textarea',
        }),
        createField('create_time', 'datetime', '创建时间', {
          inList: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
      ],
    },
    {
      name: 'engineering_bom',
      comment: 'BOM',
      module: 'engineering',
      entity: 'EngineeringBom',
      fields: [
        createField('bom_id', 'bigint', '主键', {
          required: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
        createField('bom_code', 'varchar(64)', 'BOM编码', {
          required: true,
          inQuery: true,
          queryMode: 'like',
          unique: true,
          placeholder: '请输入BOM编码',
          maxlength: 64,
        }),
        createField('bom_name', 'varchar(128)', 'BOM名称', {
          required: true,
          inQuery: true,
          queryMode: 'like',
          placeholder: '请输入BOM名称',
          maxlength: 128,
        }),
        createField('version', 'varchar(16)', '版本', {
          required: true,
          inQuery: false,
          inList: false,
          inForm: true,
          placeholder: '如 V1.0',
          maxlength: 16,
        }),
        createField('product_id', 'bigint', '产品', {
          required: true,
          inQuery: true,
          queryMode: 'eq',
          control: 'product',
        }),
        createField('bom_type', 'varchar(16)', 'BOM类型', {
          required: true,
          inQuery: true,
          queryMode: 'eq',
          control: 'select',
          dict: 'bom_type',
        }),
        createField('approve_status', 'tinyint', '审核状态', {
          required: true,
          inQuery: true,
          queryMode: 'eq',
          inForm: false,
          control: 'select',
          dict: 'bom_approve_status',
        }),
        createField('remark', 'varchar(255)', '备注', {
          inList: false,
          inForm: true,
          control: 'textarea',
          formSpan: 24,
          placeholder: '请输入备注',
          maxlength: 500,
        }),
        createField('create_time', 'datetime', '创建时间', {
          inList: true,
          inForm: false,
          inQuery: false,
          readonly: true,
        }),
      ],
      masterDetail: {
        detail: {
          tableName: 'engineering_bom_item',
          comment: 'BOM 明细',
          foreignKey: 'bom_id',
          tree: true,
          treeField: 'parent_material_id',
          fields: [
            createField('item_id', 'bigint', '主键', {
              required: true,
              inForm: false,
              inQuery: false,
              readonly: true,
            }),
            createField('bom_id', 'bigint', '所属BOM', {
              required: true,
              inForm: false,
              inList: false,
              inQuery: false,
              readonly: true,
            }),
            createField('material_id', 'bigint', '物料', {
              required: true,
              inQuery: false,
              control: 'material',
            }),
            createField('quantity', 'decimal(18,4)', '用量', {
              required: true,
              control: 'number',
            }),
            createField('unit', 'varchar(16)', '单位', {
              required: true,
              control: 'select',
              dict: 'unit',
            }),
            createField('loss_rate', 'decimal(8,4)', '损耗率(%)', {
              control: 'number',
            }),
            createField('parent_material_id', 'bigint', '上层明细', {
              inList: false,
              inForm: false,
              inQuery: false,
              control: 'number',
            }),
            createField('sort_order', 'int', '排序', {
              control: 'number',
            }),
            createField('remark', 'varchar(255)', '备注', {
              inList: false,
              inForm: true,
              control: 'textarea',
            }),
          ],
        },
        versioned: true,
        versionField: 'version',
        summaryCount: true,
        summaryQuantity: true,
        quantityField: 'quantity',
      },
    },
  ]
}

/** 默认接口：7 个基础接口，事件默认不触发；事件编码留空表示按 module.object.key 自动生成 */
export function createDefaultOperations(): OperationRow[] {
  const base = {
    permissionEnabled: true,
    eventType: 'none' as const,
    eventCode: '',
    eventParams: '',
    frontendApi: true,
  }
  return [
    {
      ...base,
      key: 'list',
      label: '查询',
      enabled: true,
      method: 'GET',
      pathSuffix: '/page',
      permissionAction: 'list',
      logType: 0,
      transaction: false,
      pageButton: false,
    },
    {
      ...base,
      key: 'detail',
      label: '详情',
      enabled: true,
      method: 'GET',
      pathSuffix: '/{id}',
      permissionAction: 'query',
      logType: 0,
      transaction: false,
      pageButton: false,
    },
    {
      ...base,
      key: 'create',
      label: '新增',
      enabled: true,
      method: 'POST',
      pathSuffix: '',
      permissionAction: 'add',
      logType: 1,
      transaction: true,
      pageButton: true,
    },
    {
      ...base,
      key: 'update',
      label: '修改',
      enabled: true,
      method: 'PUT',
      pathSuffix: '/{id}',
      permissionAction: 'edit',
      logType: 2,
      transaction: true,
      pageButton: true,
    },
    {
      ...base,
      key: 'delete',
      label: '删除',
      enabled: true,
      method: 'DELETE',
      pathSuffix: '/{id}',
      permissionAction: 'remove',
      logType: 3,
      transaction: true,
      pageButton: true,
    },
    {
      ...base,
      key: 'export',
      label: '导出',
      enabled: false,
      method: 'POST',
      pathSuffix: '/export',
      permissionAction: 'export',
      logType: 4,
      transaction: false,
      pageButton: true,
    },
    {
      ...base,
      key: 'import',
      label: '导入',
      enabled: false,
      method: 'POST',
      pathSuffix: '/import',
      permissionAction: 'import',
      logType: 5,
      transaction: true,
      pageButton: true,
    },
  ]
}

export interface DefaultPageContext {
  module: string
  object: string
  tableComment: string
  masterDetail?: boolean
}

/** 前端默认三页：index（列表）/ add（新增）/ edit（编辑）；主子表模型 add/edit 默认用主子表表单 */
export function createDefaultPages(ctx: DefaultPageContext): PageConfig[] {
  const base = `/${ctx.module}/${ctx.object}`
  const formTemplate = ctx.masterDetail ? 'masterDetail' : 'form'
  const formBlocks: PageBlock[] = ctx.masterDetail
    ? ['masterForm', 'detailTable', 'detailActions']
    : ['form']
  const formComponentized = !ctx.masterDetail
  const labelWidth = ctx.masterDetail ? 120 : 100
  return [
    {
      key: 'index',
      title: ctx.tableComment,
      template: 'list',
      display: 'route',
      routePath: base,
      menu: true,
      permissionAction: 'list',
      componentized: false,
      boundOps: ['list', 'detail', 'update', 'delete', 'export'],
      blocks: createPageBlocks(['search', 'toolbar', 'table', 'rowActions', 'pagination']),
      formColumns: 2,
      labelWidth,
    },
    {
      key: 'add',
      title: `新增${ctx.tableComment}`,
      template: formTemplate,
      display: 'route',
      routePath: `${base}/add`,
      menu: false,
      permissionAction: 'add',
      componentized: formComponentized,
      boundOps: ['create'],
      blocks: createPageBlocks(formBlocks),
      formColumns: 2,
      labelWidth,
    },
    {
      key: 'edit',
      title: `编辑${ctx.tableComment}`,
      template: formTemplate,
      display: 'route',
      routePath: `${base}/edit/:id`,
      menu: false,
      permissionAction: 'edit',
      componentized: formComponentized,
      boundOps: ['detail', 'update'],
      blocks: createPageBlocks(formBlocks),
      formColumns: 2,
      labelWidth,
    },
  ]
}
