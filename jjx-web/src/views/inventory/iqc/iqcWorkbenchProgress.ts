import { InspectionResultEnum, InboundOrderStatusEnum } from '@/enums/inventory/InboundEnum'
import { QualityReviewStatus } from '@/enums/quality/InspectionEnum'
import { iqcRowProblems } from './iqcRowRules'

/** 同时供流程条、按钮和提交使用；数量/项目校验仍由 iqcRowProblems 唯一维护。 */
export function iqcEntryProblems(row: any): string[] {
  const problems = iqcRowProblems({ ...row, acceptedQuantity: Number(row.qualifiedQuantity || 0) })
  if (
    ![InspectionResultEnum.PASS.value, InspectionResultEnum.FAIL.value].includes(
      row.inspectionResult
    )
  ) {
    problems.unshift('请完成检验判定')
  }
  return problems
}

/** 业务进度不受当前账号权限影响；是否能写仍由工作台逐行权限控制。 */
export function iqcRowAwaitingEntry(row: any, orderStatus?: number): boolean {
  if ([QualityReviewStatus.PENDING, QualityReviewStatus.APPROVED].includes(row.reviewStatus))
    return false
  return (
    orderStatus === InboundOrderStatusEnum.PENDING.value ||
    orderStatus === InboundOrderStatusEnum.APPROVED.value ||
    (orderStatus === InboundOrderStatusEnum.COMPLETED.value &&
      row.reviewStatus === QualityReviewStatus.DRAFT)
  )
}

export function iqcWorkbenchProgress(rows: any[], orderStatus?: number) {
  const entryRows = rows.filter((row) => iqcRowAwaitingEntry(row, orderStatus))
  const incomplete = entryRows.filter((row) => iqcEntryProblems(row).length > 0).length
  const ready = entryRows.length - incomplete
  const pending = rows.filter((row) => row.reviewStatus === QualityReviewStatus.PENDING).length
  const approved = rows.filter((row) => row.reviewStatus === QualityReviewStatus.APPROVED).length
  const allApproved = rows.length > 0 && approved === rows.length
  const completed = orderStatus === InboundOrderStatusEnum.COMPLETED.value
  const stage = incomplete ? 0 : ready ? 1 : pending ? 2 : completed ? 4 : allApproved ? 3 : 0
  const parts = [
    incomplete && `待录入 ${incomplete}`,
    ready && `待提交 ${ready}`,
    pending && `待复核 ${pending}`,
    approved && `已复核 ${approved}`,
  ].filter(Boolean)
  return {
    stage,
    incomplete,
    ready,
    pending,
    approved,
    allApproved,
    canSubmit: entryRows.length > 0 && incomplete === 0,
    hint: parts.join(' · ') || (completed ? '入库流程已完成' : '暂无检验明细'),
  }
}
