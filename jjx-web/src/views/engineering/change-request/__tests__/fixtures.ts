import type { ChangeContext, ChangeRow } from '../types'

/** 测试用上下文：结构与 change-request/context 返回一致 */
export const demoContext: ChangeContext = {
  sampleOrder: {
    order_no: 'SM-20261207-0001',
    customer_name: '宁波华翔电子',
    product_code: 'YL-002-MEOO',
    product_name: '黑色按键膜',
    sample_qty: 200,
    engineering_note: '按键区哑黑，按键数 5 个；面板加印银色 logo；背面贴 3M 胶；冲形一次冲断。',
    dispatch_to_name: '张工',
    dispatch_by: '李主管',
  },
  customerDocs: [
    { id: 1, file_name: '客户图纸-YL002-V3.pdf', version: 'V3', drawing_no: 'CUS-YL002' },
    { id: 2, file_name: '客户技术要求-20261205.docx' },
  ],
  bom: {
    version: 'V1.0',
    items: [{ item_id: 11, material_name: 'PET 薄膜', quantity: 1, unit: '张' }],
  },
  routing: { version: 'V2', steps: [{ detail_id: 21, process_name: '冲形', process_order: 40 }] },
  film: { version: 'V2', styles: [{ styleId: 1, styleNo: 'ST-01', name: '正面-哑黑', colorNo: 'BLACK-1', mesh: 120 }] },
  drawings: [{ id: 31, drawing_no: 'DWG-101', drawing_name: '外形尺寸图', version: 'V2', is_current: 1 }],
  spec: { version_no: 'V1', status: 'PUBLISHED' },
}

/** 按 owner 例子预填的三行：BOM 加材料、改冲形、加印刷工序 */
export function demoRows(): ChangeRow[] {
  return [
    {
      key: 'demo-1',
      module: 'BOM',
      action: 'ADD',
      targetLabel: '0.1mm 铝箔（M1）',
      field: '物料',
      newValue: '用量 1，位置 P2',
      remark: '客户要求增加屏蔽层',
    },
    {
      key: 'demo-2',
      module: 'ROUTING',
      action: 'UPDATE',
      targetLabel: '冲形',
      field: '步骤',
      newValue: '两步冲合并为一次冲断',
      remark: '按客户图纸 V3',
    },
    {
      key: 'demo-3',
      module: 'FILM',
      action: 'ADD',
      targetLabel: '新增样式',
      field: '色号',
      newValue: 'SILVER-2 / 目数 100 / 正印',
      remark: '面板加印银色 logo',
    },
  ]
}
