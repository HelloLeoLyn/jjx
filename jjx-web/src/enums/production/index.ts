// src/enums/production/index.ts
import { WorkOrderEnum, ProductionOrderStatusEnum, ExecutionStatusEnum, RecordTypeEnum } from './WorkOrderEnum'

// 重新导出所有内容
export * from './WorkOrderEnum'
export * from './QualityTemplateEnum'
export * from './WorkReportEnum'
export * from './EquipmentStatusEnum'
export * from './ExecutionTypeEnum'
export * from './ProductionTaskEnum'
export * from './PlanResourceEnum'

// 重新导出统一对象
export { WorkOrderEnum, ProductionOrderStatusEnum, ExecutionStatusEnum, RecordTypeEnum }

/**
 * 生产模块所有枚举的统一导出对象
 */
export const ProductionModuleEnum = {
  workOrder: WorkOrderEnum,
  orderStatus: ProductionOrderStatusEnum,
  executionStatus: ExecutionStatusEnum,
  recordType: RecordTypeEnum,
}
