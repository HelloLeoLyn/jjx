<template>
  <el-table
    :data="rows"
    size="small"
    ref="tableRef"
    class="material-table"
    :row-class-name="rowClass"
    @selection-change="(v: any[]) => emit('selection-change', v)"
  >
    <el-table-column type="selection" width="46" fixed="left" :selectable="rowSelectable" />
    <el-table-column label="物料" min-width="220">
      <template #default="{ row }">
        <div class="material-name">{{ row.materialName || '-' }}</div>
        <div class="muted">
          {{ row.materialCode }}<span v-if="row.qualityLotNo"> · {{ row.qualityLotNo }}</span>
        </div>
        <div v-if="row.isReinspection" class="quantity-context__emphasis">
          复检批 · 原批 {{ row.parentQualityLotNo || '-' }}
        </div>
        <div
          v-if="row.inspectionResult === InboundInspectionResultEnum.FAIL.value"
          class="failure-reason"
        >
          {{ deriveIqcReasonText(row) || '不合格原因待补充' }}
        </div>
      </template>
    </el-table-column>
    <el-table-column label="来料数量" min-width="110" align="right">
      <template #default="{ row }"
        >{{ row.isReinspection ? (row.reinspectionQuantity ?? 0) : row.quantity }}
        <span class="muted">{{ row.unit || '单位未登记' }}</span></template
      >
    </el-table-column>
    <el-table-column label="合格数量" min-width="100" align="right">
      <template #default="{ row }">{{ row.qualifiedQuantity ?? 0 }}</template>
    </el-table-column>
    <el-table-column label="不良数量" min-width="100" align="right">
      <template #default="{ row }"
        ><span :class="{ 'failure-reason': Number(row.rejectedQuantity) > 0 }">{{
          row.rejectedQuantity ?? 0
        }}</span></template
      >
    </el-table-column>
    <el-table-column label="检验进度" min-width="175">
      <template #default="{ row }">
        <el-tag v-if="row.reviewStatus === QualityReviewStatus.PENDING" type="warning"
          >待主管复核</el-tag
        >
        <el-tag v-else-if="row.reviewStatus === QualityReviewStatus.APPROVED" type="success"
          >已复核</el-tag
        >
        <el-tooltip
          v-else-if="iqcRowAwaitingEntry(row, orderStatus)"
          :content="iqcEntryProblems(row).join('；')"
          :disabled="!iqcEntryProblems(row).length"
          placement="top"
          :show-after="250"
        >
          <span
            >{{ iqcEntryProblems(row).length ? '待录入' : '待提交'
            }}<span v-if="row.reviewStatus === QualityReviewStatus.REJECTED" class="failure-reason">
              · 已驳回</span
            ></span
          >
        </el-tooltip>
        <span v-else class="muted">{{
          QualityReviewStatusEnum.getLabel(row.reviewStatus) || '未检验'
        }}</span>
        <el-tag
          v-if="
            row.inspectionResult === InboundInspectionResultEnum.PASS.value ||
            row.inspectionResult === InboundInspectionResultEnum.FAIL.value
          "
          size="small"
          effect="plain"
          :type="InboundInspectionResultEnum.getTagProps(row.inspectionResult).type"
          class="result-tag"
          >{{ InboundInspectionResultEnum.getLabel(row.inspectionResult) }}</el-tag
        >
        <el-popover v-if="needsDisposition(row)" trigger="hover" width="260">
          <template #reference
            ><div class="disposition-hint">
              待处置
              {{ row.trace?.remainingDispositionQuantity ?? row.remainingDispositionQuantity }}
              {{ row.unit || '' }}
            </div></template
          >
          <div>
            已处置 {{ row.trace?.disposedQuantity ?? disposedQuantity(row) }} {{ row.unit || '' }}
          </div>
          <div>
            剩余可处置
            {{ row.trace?.remainingDispositionQuantity ?? row.remainingDispositionQuantity ?? 0 }}
            {{ row.unit || '' }}
          </div>
        </el-popover>
      </template>
    </el-table-column>
    <TableActionColumn
      :actions="materialActions"
      :min-width="175"
      :max-visible="1"
      display="text"
      @action="handleMaterialAction"
      fixed="right"
    >
    </TableActionColumn>
  </el-table>
</template>

<script setup lang="ts">
/**
 * 来料检验材料表（dev-20260924-024 刀1：从 iqc/index.vue 抽出的展示型子组件）
 * 只负责展示与事件上抛；数量/判定/原因均为只读派生结果（013 口径）。
 * 操作栏复用统一组件 TableActionColumn（dev-20260928-038 口径：IQC 操作栏统一）。
 * 根节点就是 el-table，父页面针对 .material-table 的 scoped 样式仍然生效。
 *
 * dev-20260929-007：一行材料 = 它的数量、结论、原因、检验批号 + 全部动作。
 *   原「待处理明细」独立表已下线，处置入口回到本表的「不良处置」（判据唯一出处 iqcRowRules.iqcNeedsDisposition）；
 *   结清构成看「处置历史」，跨批次待处置看 /inventory/iqc-quarantine。
 */
import { ref } from 'vue'
import { iqcEntryProblems, iqcRowAwaitingEntry } from '../iqcWorkbenchProgress'
import { InspectionResultEnum as InboundInspectionResultEnum } from '@/enums/inventory/InboundEnum'
import { QualityReviewStatus, QualityReviewStatusEnum } from '@/enums/quality/InspectionEnum'
import TableActionColumn from '@/components/common-ui/TableActionColumn/index.vue'
import type { TableAction } from '@/components/common-ui/TableActionColumn/types'
import { deriveIqcReasonText, iqcNeedsDisposition } from '../iqcRowRules'

const { canEdit, canJudge, canDispose, isCompleted } = defineProps<{
  rows: any[]
  orderStatus?: number
  canEdit: (row: any) => boolean
  rowClass: (ctx: { row: any }) => string
  progress: (row: any) => number
  canJudge: boolean
  canDispose: boolean
  isCompleted: boolean
}>()

const tableRef = ref<{ clearSelection: () => void }>()
defineExpose({ clearSelection: () => tableRef.value?.clearSelection() })

const emit = defineEmits<{
  (e: 'selection-change', rows: any[]): void
  (e: 'edit', row: any): void
  (e: 'review', row: any): void
  (e: 'print', row: any): void
  (e: 'history', row: any): void
  (e: 'disposition-history', row: any): void
  (e: 'dispose', row: any): void
  (e: 'open-lot', row: any): void
}>()

/** 该行是否待处置（判据唯一出处：iqcRowRules.iqcNeedsDisposition） */
function needsDisposition(row: any) {
  return iqcNeedsDisposition(row, isCompleted)
}

function disposedQuantity(row: any) {
  if (row.trace?.disposedQuantity != null) return Number(row.trace.disposedQuantity)
  return Math.max(
    0,
    Number(row.rejectedQuantity || 0) - Number(row.remainingDispositionQuantity || 0)
  )
}

/**
 * 待办链按原优先级互斥取唯一一项：能录入 → 录入，否则待审 → 审核。
 *
 * dev-20260929-007：处置（不良处置）与只读入口（处置历史/打印/质量历史）不进待办互斥 ——
 * 它们按自身条件出现：处置看「已审定不良 + 剩余可处置量 > 0」，只读入口看有无检验批。
 * 打印/历史属于只读附属入口，order 靠后，收进统一组件的「更多」。
 */
/** 勾选规则：可编辑行（检验录入）或品质主管可审核的待审行（批量通过） */
function rowSelectable(row: any): boolean {
  if (canEdit(row)) return true
  return canJudge && row.reviewStatus === QualityReviewStatus.PENDING
}

function pendingActionKey(row: any): 'edit' | 'review' | null {
  if (canEdit(row)) return 'edit'
  if (canJudge && row.reviewStatus === QualityReviewStatus.PENDING) return 'review'
  return null
}

const materialActions: TableAction<any>[] = [
  {
    key: 'edit',
    label: '检验录入',
    type: 'primary',
    order: 1,
    visible: ({ row }) => pendingActionKey(row) === 'edit',
  },
  {
    key: 'lot-entry',
    label: '查看检验批',
    order: 4,
    // dev-20261117-027：可录入的行由「检验录入」直接跳台账，这里只保留给不可编辑但有 lotId 的行
    visible: ({ row }) => !!row.lotId && pendingActionKey(row) !== 'edit',
  },
  {
    key: 'review',
    label: '主管复核',
    type: 'success',
    order: 2,
    visible: ({ row }) => pendingActionKey(row) === 'review',
  },
  {
    key: 'dispose',
    label: '不良处置',
    type: 'warning',
    order: 3,
    visible: ({ row }) => canDispose && needsDisposition(row),
  },
  {
    key: 'disposition-history',
    label: '处置历史',
    order: 9,
    visible: ({ row }) => !!row.lotId,
  },
  {
    key: 'checks',
    label: ({ row }) => `检测项目（${row.inspectionItems?.length || 0}项）`,
    order: 8,
  },
  { key: 'print', label: '打印检验报告', order: 10, visible: ({ row }) => !!row.inspectionId },
  { key: 'history', label: '查看质量历史', order: 11, visible: ({ row }) => !!row.lotId },
]

function handleMaterialAction(key: string, row: any) {
  if (key === 'open-lot' || key === 'lot-entry') return emit('open-lot', row)
  if (key === 'checks') return openInspectionEntry(row)
  if (key === 'print') return emit('print', row)
  if (key === 'history') return emit('history', row)
  if (key === 'disposition-history') return emit('disposition-history', row)
  // 处置入口：只按「已审定不良 + 剩余可处置量 > 0」判定，不参与待办互斥
  if (key === 'dispose') {
    if (canDispose && needsDisposition(row)) emit('dispose', row)
    return
  }
  if (pendingActionKey(row) !== key) return
  if (key === 'edit') return openInspectionEntry(row)
  emit('review', row)
}

/**
 * 检验录入统一入口（dev-20261117-027）：
 * 有检验批的行跳转台账录入/判定，关闭工作台直接弹窗写入；
 * 无 lotId 的历史行保留原录入弹窗作为兜底（反例要求：不得失去可用入口）。
 */
function openInspectionEntry(row: any) {
  if (row?.lotId) return emit('open-lot', row)
  return emit('edit', row)
}
</script>

<style scoped>
.material-name {
  font-weight: 500;
  line-height: 1.6;
}
.failure-reason {
  color: var(--el-color-danger);
  font-size: 12px;
}
.result-tag {
  margin-left: 6px;
}
.disposition-hint {
  color: var(--el-color-warning-dark-2);
  font-size: 12px;
  margin-top: 4px;
}

.quantity-context {
  line-height: 1.6;
  white-space: normal;
}

.quantity-context__emphasis {
  color: var(--el-color-warning-dark-2);
  font-weight: 600;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.pending-tag {
  margin-top: 4px;
}
.operation-muted {
  color: var(--el-text-color-placeholder);
  font-size: 12px;
}
</style>
