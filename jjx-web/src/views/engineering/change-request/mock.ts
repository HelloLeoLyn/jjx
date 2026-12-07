import type { ChangeAction, ChangeModule, ChangeRequestStatus, ImpactLevel } from './enums'

/**
 * 变更需求原型演示数据（dev-20261207-019）。
 * 全部为本地 mock：不请求后端、不写库；页面标注「原型 · 演示数据」。
 */

/** 样品需求单（来源）：字段对齐 sales_sample_order 的可见信息 */
export interface SampleRequirement {
  orderNo: string
  customer: string
  productCode: string
  productName: string
  quantity: number
  dueDate: string
  techRequirement: string
  customerDocs: { id: string; name: string; typeLabel: string; version: string }[]
}

export const demoRequirement: SampleRequirement = {
  orderNo: 'SM-20261207-0001',
  customer: '宁波华翔电子',
  productCode: 'YL-002-MEOO',
  productName: '黑色按键膜',
  quantity: 200,
  dueDate: '2026-12-12',
  techRequirement:
    '按键区哑黑，按键数 5 个；面板加印银色 logo；背面贴 3M 胶；冲形按客户图纸 V3 一次冲断。',
  customerDocs: [
    { id: 'DOC-1', name: '客户图纸-YL002-V3.pdf', typeLabel: '客户图纸', version: 'V3' },
    { id: 'DOC-2', name: '客户技术要求-20261205.docx', typeLabel: '客户技术要求', version: '—' },
    { id: 'DOC-3', name: '实物样品照片.jpg', typeLabel: '客户样品资料', version: '—' },
  ],
}

/** 现行工程资料（系统带出的只读上下文） */
export interface CurrentEngineering {
  bomVersion: string
  bomItems: { itemId: string; name: string; spec: string; qty: number; position: string }[]
  routingVersion: string
  routingSteps: { stepId: string; name: string; seq: number; parameter: string }[]
  filmVersion: string
  filmStyles: { styleId: string; styleNo: string; name: string; colorNo: string; mesh: number }[]
  drawingVersion: string
  drawings: { drawingNo: string; name: string; version: string }[]
  specVersion: string
}

export const demoEngineering: CurrentEngineering = {
  bomVersion: 'V3',
  bomItems: [
    { itemId: 'B1', name: 'PET 薄膜', spec: '0.2mm 透明', qty: 1, position: 'P1' },
    { itemId: 'B2', name: '黑色油墨', spec: '哑黑', qty: 0.02, position: 'P1' },
    { itemId: 'B3', name: '3M 双面胶', spec: '468MP', qty: 1, position: 'P2' },
  ],
  routingVersion: 'V2',
  routingSteps: [
    { stepId: 'R1', name: '下料', seq: 10, parameter: 'PET 0.2mm' },
    { stepId: 'R2', name: '印刷', seq: 20, parameter: '第一道 黑色' },
    { stepId: 'R3', name: '贴合', seq: 30, parameter: '3M 胶' },
    { stepId: 'R4', name: '冲形', seq: 40, parameter: '两步：半断 + 全断' },
    { stepId: 'R5', name: '检验', seq: 50, parameter: '外观 / 尺寸' },
  ],
  filmVersion: 'V2',
  filmStyles: [
    { styleId: 'S1', styleNo: 'ST-01', name: '正面-哑黑', colorNo: 'BLACK-1', mesh: 120 },
    { styleId: 'S2', styleNo: 'ST-02', name: '侧边-银', colorNo: 'SILVER-1', mesh: 100 },
  ],
  drawingVersion: 'V2',
  drawings: [
    { drawingNo: 'DWG-101', name: '外形尺寸图', version: 'V2' },
    { drawingNo: 'DWG-102', name: '刀模图', version: 'V2' },
    { drawingNo: 'DWG-103', name: '包装图', version: 'V1' },
  ],
  specVersion: 'V1',
}

/** 一条变更明细：一行只表达一个对象的变更 */
export interface ChangeRow {
  key: string
  module: ChangeModule
  action: ChangeAction
  target: string
  field: string
  value: string
  remark: string
}

/** 各模块可选的变更对象（录入时用选择器，避免手打） */
export const MODULE_TARGETS: Record<ChangeModule, string[]> = {
  BOM: ['0.1mm 铝箔（M1）', 'PET 薄膜 0.2mm', '3M 双面胶 468MP', '黑色油墨 哑黑'],
  ROUTING: ['下料', '印刷', '贴合', '冲形', '检验', '新增工序'],
  FILM: ['正面-哑黑', '侧边-银', '新增样式'],
  DRAWING: ['DWG-101 外形尺寸图', 'DWG-102 刀模图', 'DWG-103 包装图', '新增图纸'],
  SPEC: ['材料表', '加工要求', '印刷参数', '检验要求'],
}

/** 各模块可选的变更字段 */
export const MODULE_FIELDS: Record<ChangeModule, string[]> = {
  BOM: ['数量', '位置', '物料'],
  ROUTING: ['步骤', '参数', '顺序'],
  FILM: ['色号', '印法', '目数', '表面效果', '图片'],
  DRAWING: ['版本', '附件'],
  SPEC: ['内容'],
}

/** 预填示例：按 owner 举的例子落三行（BOM 加材料、改冲形、加印刷工序） */
export function demoChangeRows(): ChangeRow[] {
  return [
    {
      key: 'demo-1',
      module: 'BOM',
      action: 'ADD',
      target: '0.1mm 铝箔（M1）',
      field: '物料',
      value: '用量 1，位置 P2（贴在 3M 胶下）',
      remark: '客户要求增加屏蔽层',
    },
    {
      key: 'demo-2',
      module: 'ROUTING',
      action: 'UPDATE',
      target: '冲形',
      field: '步骤',
      value: '两步冲合并为一次冲断',
      remark: '按客户图纸 V3',
    },
    {
      key: 'demo-3',
      module: 'FILM',
      action: 'ADD',
      target: '新增样式',
      field: '色号',
      value: 'SILVER-2 / 目数 100 / 正印',
      remark: '面板加印银色 logo',
    },
  ]
}

export interface ImpactHint {
  key: string
  level: ImpactLevel
  text: string
}

/** 影响提示：按勾选模块与已录行自动生成，只提示不阻断 */
export function impactHints(modules: ChangeModule[], rows: ChangeRow[]): ImpactHint[] {
  const picked = new Set(modules)
  const hints: ImpactHint[] = []
  const has = (module: ChangeModule) => picked.has(module) && rows.some((row) => row.module === module)

  if (has('BOM')) {
    hints.push({ key: 'bom', level: 'INFO', text: 'BOM 版本将由 V3 升为 V4；作业规范材料表需要同步，否则打印件与 BOM 不一致。' })
  }
  if (has('ROUTING')) {
    hints.push({ key: 'routing', level: 'WARN', text: '工艺路线版本将由 V2 升为 V3；新增或变更的工序需要同步补作业规范。' })
  }
  if (has('FILM')) {
    hints.push({ key: 'film', level: 'WARN', text: '菲林按样式出新版本；旧片按切换方式处置，需要重新出片并按新片晒版，网版不单独录变更。' })
  }
  if (has('DRAWING')) {
    hints.push({ key: 'drawing', level: 'INFO', text: '图纸升版后现行版失效，生产与检验需改用新版本。' })
  }
  if (has('SPEC')) {
    hints.push({ key: 'spec', level: 'INFO', text: '作业规范版本将由 V1 升为 V2，打印模板按新版本出。' })
  }
  if (has('BOM') && has('SPEC')) {
    hints.push({ key: 'bom-spec', level: 'WARN', text: 'BOM 与作业规范同一张单变更，需同批生效，避免材料表滞后。' })
  }
  if (has('ROUTING') && has('FILM')) {
    hints.push({ key: 'routing-film', level: 'WARN', text: '新增印刷工序必须同时有对应菲林样式，否则齐套匹配会缺版。' })
  }
  if (has('BOM') && has('ROUTING')) {
    hints.push({ key: 'bom-routing', level: 'INFO', text: '物料与工序同批变更，已在制工单按旧版本领料的要单独确认。' })
  }
  return hints
}

/** 变更需求单列表样例 */
export interface ChangeRequestSample {
  code: string
  sourceOrder: string
  product: string
  modules: ChangeModule[]
  status: ChangeRequestStatus
  applicant: string
  createdAt: string
}

export const rqSamples: ChangeRequestSample[] = [
  {
    code: 'RQ-261207-001',
    sourceOrder: 'SM-20261207-0001',
    product: 'YL-002-MEOO 黑色按键膜',
    modules: ['BOM', 'ROUTING', 'FILM'],
    status: 'DRAFT',
    applicant: '张工',
    createdAt: '2026-12-07 21:10',
  },
  {
    code: 'RQ-261206-003',
    sourceOrder: 'SM-20261206-0007',
    product: 'YL-118-KEYS 白色面板',
    modules: ['DRAWING'],
    status: 'PENDING',
    applicant: '李工',
    createdAt: '2026-12-06 15:42',
  },
  {
    code: 'RQ-261205-002',
    sourceOrder: 'SM-20261205-0003',
    product: 'YL-072-COVER 透明视窗',
    modules: ['FILM', 'SPEC'],
    status: 'EFFECTIVE',
    applicant: '王工',
    createdAt: '2026-12-05 09:28',
  },
]

let seq = 0
export function nextRowKey(): string {
  seq += 1
  return `row-${seq}`
}
