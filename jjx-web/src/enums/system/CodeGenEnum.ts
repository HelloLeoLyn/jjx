import { createNamedEnum } from '../base'

/**
 * 代码生成记录状态（前端原型占位）。
 * 后端生成记录表落地后，这里的值与后端枚举对齐。
 */
export const CodeGenRecordStatusEnum = createNamedEnum(
  {
    SUCCESS: { value: 'success', label: '生成成功', tagProps: { type: 'success' } },
    FAILED: { value: 'failed', label: '生成失败', tagProps: { type: 'danger' } },
    PREVIEW: { value: 'preview', label: '仅预览', tagProps: { type: 'info' } },
  },
  { type: 'info' },
)
