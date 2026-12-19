<template>
  <div class="iqc-page">
    <el-card v-if="selectedInbound" v-loading="detailLoading" class="detail-card" shadow="never">
      <template #header>
        <div class="workbench-header">
          <div class="batch-identity">
            <strong>{{ selectedInbound.inboundNo }}</strong>
            <span>{{ selectedInbound.supplierName || '供应商未登记' }}</span>
            <span class="muted"
              >采购单 {{ selectedInbound.sourceNo || '-' }} · {{ workRows.length }} 行材料</span
            >
          </div>
          <div class="header-actions">
            <el-tag v-if="!isInspectMode" type="info" effect="plain">只读</el-tag>
            <el-button link type="primary" @click="metadataExpanded = !metadataExpanded">
              {{ metadataExpanded ? '收起资料' : '批次资料' }}
            </el-button>
            <el-button v-if="batchRows.length" link type="primary" @click="lineageVisible = true"
              >批次溯源</el-button
            >
          </div>
        </div>
      </template>
      <div v-if="metadataExpanded" class="batch-metadata">
        <span>到货时间：{{ selectedInbound.createTime || '-' }}</span>
        <span>入库单状态：{{ InboundOrderStatusEnum.getLabel(selectedInbound.orderStatus) }}</span>
        <span>收货数量按各材料的单位查看，不跨单位合计</span>
      </div>
      <InspectionStageBar
        :stages="['录入检验', '提交检验', '主管复核', '确认入库']"
        :current="workflow.stage"
        :hint="workflow.hint"
      />
      <div class="inspection-toolbar">
        <div class="toolbar-selection">
          <template v-if="canInspect && hasEditableRows">
            <el-button :disabled="!selectedEditableRows.length" @click="batchPassSelected">
              批量判合格（已选 {{ selectedEditableRows.length }} 行）
            </el-button>
            <el-button link :disabled="!selectedEditableRows.length" @click="resetSelectedRows"
              >重置所选检验</el-button
            >
          </template>
          <el-button v-if="selectedRows.length" link @click="cancelSelection">取消选择</el-button>
          <span class="muted"
            >共 {{ workRows.length }} 行 · 合格 {{ passCount }} · 不良 {{ failCount }}</span
          >
        </div>
        <div class="toolbar-primary">
          <el-button
            v-if="canJudge && selectedReviewRows.length"
            type="primary"
            :loading="reviewSubmitting"
            @click="batchApproveSelected"
          >
            批量通过复核（{{ selectedReviewRows.length }} 行）
          </el-button>
          <template v-if="canInspect && hasEditableRows">
            <span class="submission-hint">{{
              workflow.incomplete ? `还有 ${workflow.incomplete} 行未完成` : '录入已完成，可以提交'
            }}</span>
            <el-button
              type="primary"
              :disabled="!workflow.canSubmit || detailLoading"
              :loading="submitting"
              @click="submitInspection"
              >提交检验</el-button
            >
          </template>
          <span v-else-if="workflow.pending" class="muted">等待主管复核，可在材料行查看进度</span>
          <template v-else-if="isApproved && !isCompleted">
            <span class="muted">检验已全部复核，待确认入库</span>
            <el-button v-if="canConfirmInbound" type="primary" @click="goPosting"
              >去确认入库</el-button
            >
          </template>
          <span v-else-if="isCompleted" class="muted">入库流程已完成</span>
        </div>
      </div>
      <IqcMaterialTable
        ref="materialTable"
        :order-status="selectedInbound.orderStatus"
        :rows="workRows"
        :can-edit="rowCanEdit"
        :row-class="rowClassName"
        :progress="checkProgress"
        :can-judge="canJudge"
        :can-dispose="canDispose"
        :is-completed="isCompleted"
        @selection-change="handleSelectionChange"
        @edit="openMaterialChecks"
        @review="openReview"
        @print="printRow"
        @history="openHistory"
        @disposition-history="openDispositionHistory"
        @dispose="openDispositionForMaterial"
        @open-lot="handleOpenLot"
      />
    </el-card>
    <el-empty v-else description="未选择来料批次" />
    <MaterialChecksDialog
      v-model:visible="checksVisible"
      :row="activeWorkRow"
      :next-label="nextEditableLabel"
      :readonly="!activeWorkRow || !rowCanEdit(activeWorkRow)"
      @saved="handleChecksSaved"
      @next="openNextEditableRow"
    />
    <IqcReviewDialog
      v-model:visible="reviewVisible"
      :inbound-id="activeInboundId"
      :inbound-no="activeInboundNo"
      :item-id="activeReviewItemId"
      @success="handleFlowSuccess"
    />
    <DispositionHistoryDialog
      v-model:visible="dispositionHistoryVisible"
      :material-label="dispositionHistoryLabel"
      :rows="dispositionHistoryRows"
      :can-dispose="canDispose"
      @approve="approveScrapRow"
      @complete-rework="completeReworkRow"
    />
    <QualityHistoryDrawer
      v-model:visible="historyVisible"
      :lot-no="historyLotNo"
      :rows="historyRows"
      :loading="historyLoading"
    />
    <BatchLineageDrawer
      v-model:visible="lineageVisible"
      :batch-no="''"
      :batches="batchRows"
      :source-no="selectedInbound?.inboundNo"
    />
    <IqcQuarantineDialog
      v-model:visible="dispositionVisible"
      :inbound-id="activeInboundId"
      :inbound-no="activeInboundNo"
      :item-id="activeItemId"
      :quarantine-row="activeQuarantine"
      @success="handleFlowSuccess"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRouter } from 'vue-router'
import { hasPermi } from '@/directives'
import { iqcApi } from '@/api/inventory/iqc'
import { qualityLotApi, type QualityLotHistory, type QualityTraceView } from '@/api/quality/lot'
import { inboundApi } from '@/api/inventory/inbound'
import type { IqcPendingVO } from '@/types/inventory/inbound'
import IqcReviewDialog from '@/views/inventory/inbound/components/IqcReviewDialog.vue'
import IqcQuarantineDialog from '@/views/inventory/inbound/components/IqcQuarantineDialog.vue'
import MaterialChecksDialog from './MaterialChecksDialog.vue'
import IqcMaterialTable from './IqcMaterialTable.vue'

import BatchLineageDrawer from './BatchLineageDrawer.vue'
import QualityHistoryDrawer from './QualityHistoryDrawer.vue'
import DispositionHistoryDialog from './DispositionHistoryDialog.vue'
import InspectionStageBar from '@/components/InspectionStageBar.vue'
import { batchPassIqcRow, deriveIqcReasonText, iqcNeedsDisposition } from '../iqcRowRules'
import {
  InboundOrderStatusEnum,
  InspectionResultEnum as InboundInspectionResultEnum,
} from '@/enums/inventory/InboundEnum'
import {
  InspectionResult as QualityInspectionResult,
  QualityReviewStatus,
  QualityReviewStatusEnum,
} from '@/enums/quality/InspectionEnum'
import {
  iqcEntryProblems,
  iqcRowAwaitingEntry,
  iqcWorkbenchProgress,
} from '../iqcWorkbenchProgress'
import { sanitize } from '@/utils/reasonSanitizer'

type FlowKey = 'ALL' | 'UNINSPECTED' | 'REVIEW' | 'APPROVED' | 'COMPLETED'
type WorkRow = {
  itemId: string
  inspectionId?: number
  lotId?: number
  materialCode: string
  materialName: string
  unit?: string
  batchNo?: string
  remainingDispositionQuantity: number
  quantity: number
  qualifiedQuantity: number
  rejectedQuantity: number
  acceptedQuantity: number
  inspectionResult: string
  disposition?: string
  rejectReason: string
  reviewStatus?: string
  isReinspection: boolean
  reinspectionQuantity: number
  qualityLotNo?: string
  parentQualityLotNo?: string
  baseAcceptedQuantity: number
  locked: boolean
  inspectionItems: any[]
  trace?: QualityTraceView
}
/**
 * dev-20260929-007（单页工作台）：本组件不再自己读路由。
 *   页面把「当前来料批次 + 模式」传下来：mode=view 只读；mode=handle 可按权限处理当前待办。
 *   改动完成后 emit('changed')，由页面刷新左侧列表的待办列。
 */
const props = withDefaults(
  defineProps<{
    inboundId: number | string
    mode?: 'view' | 'handle'
    action?: 'inspect' | 'reinspect'
  }>(),
  { mode: 'view' }
)
const emit = defineEmits<{ (e: 'changed'): void; (e: 'open-lot', row: any): void }>()
const router = useRouter()
const isInspectMode = computed(() => props.mode === 'handle')
const canInspect = computed(() => isInspectMode.value && hasPermi('quality:lot:inspect'))
const canJudge = computed(() => isInspectMode.value && hasPermi('quality:lot:judge'))
const canDispose = computed(() => isInspectMode.value && hasPermi(['quality:ncr:dispose']))
const canConfirmInbound = computed(() => hasPermi('inventory:inbound:confirm'))
function handleOpenLot(row: any) {
  emit('open-lot', row)
}
const flowOptions: Array<{
  key: FlowKey
  label: string
  orderStatus?: number
  fillInspection?: boolean
}> = [
  { key: 'ALL', label: '全部' },
  {
    key: 'UNINSPECTED',
    label: '待检验',
    orderStatus: InboundOrderStatusEnum.PENDING.value,
    fillInspection: false,
  },
  {
    key: 'REVIEW',
    label: '待审核',
    orderStatus: InboundOrderStatusEnum.PENDING.value,
    fillInspection: true,
  },
  { key: 'APPROVED', label: '已批准', orderStatus: InboundOrderStatusEnum.APPROVED.value },
  { key: 'COMPLETED', label: '已完成', orderStatus: InboundOrderStatusEnum.COMPLETED.value },
]
const listQuery = reactive({
  pageNum: 1,
  pageSize: 10,
  inboundNo: '',
  flowStatus: 'ALL' as FlowKey,
})
const inboundRows = ref<IqcPendingVO[]>([]),
  listTotal = ref(0),
  listLoading = ref(false),
  detailLoading = ref(false)
const selectedInboundId = ref<string | number>(''),
  selectedInbound = ref<IqcPendingVO>(),
  workRows = ref<WorkRow[]>([]),
  dispositionRows = ref<any[]>([])
/** 隔离品（待处置/已处置）带上下文行 —— 与处置单历史同一读口（iqc-workbench）。 */
const quarantines = ref<any[]>([])
/** 该来料批次的批次链路（工作台一次带回，供「批次溯源」抽屉） */
const batchRows = ref<any[]>([])
const lineageVisible = ref(false)
/** 当前正在处置的那一行隔离品（传给弹窗，避免弹窗只有瘦实体、判不了） */
const activeQuarantine = ref<any>()
/** 处置历史弹窗：当前查看的材料行（按 inbound_item_id 过滤该行的处置单） */
const dispositionHistoryVisible = ref(false)
const dispositionHistoryItem = ref<WorkRow>()
const dispositionHistoryRows = computed(() => {
  const item = dispositionHistoryItem.value
  if (!item) return []
  return dispositionRows.value.filter((row: any) => {
    if (row.inboundItemId != null && item.itemId != null) {
      return String(row.inboundItemId) === String(item.itemId)
    }
    // 兼容早期未写 inbound_item_id 的行：回退按检验批匹配
    return item.lotId != null && String(row.lotId) === String(item.lotId)
  })
})
const dispositionHistoryLabel = computed(() => {
  const item = dispositionHistoryItem.value
  if (!item) return ''
  const lot = item.qualityLotNo ? ` · ${item.qualityLotNo}` : ''
  return `${item.materialCode || '-'} ${item.materialName || ''}${lot}`.trim()
})

const historyRows = ref<QualityLotHistory[]>([])
const historyLoading = ref(false)
const historyVisible = ref(false)
const historyLotNo = ref('')
const inspectionRemark = ref(''),
  submitting = ref(false),
  checksVisible = ref(false),
  reviewVisible = ref(false),
  reviewSubmitting = ref(false),
  dispositionVisible = ref(false)
const activeWorkRow = ref<WorkRow>(),
  activeInboundId = ref<number>(),
  activeInboundNo = ref(''),
  activeItemId = ref<string>()
/** 单项审核入口：为空=整单视图（兼容旧入口），有值=只显示该行 */
const activeReviewItemId = ref<number>()
const num = (value?: number | string | null) =>
  value == null || value === ''
    ? '-'
    : Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 4 })
/** dev-20260924-017：校验未通过的行（行级红标，提交时一次提示 + 定位第一处） */
const metadataExpanded = ref(false)
const materialTable = ref<InstanceType<typeof IqcMaterialTable>>()
const problemRowIds = ref<Set<number>>(new Set())
function rowClassName({ row }: { row: WorkRow }) {
  if (problemRowIds.value.has(Number(row.itemId)) && iqcEntryProblems(row).length)
    return 'iqc-problem-row'
  if (row.inspectionResult === InboundInspectionResultEnum.FAIL.value) return 'iqc-problem-row'
  // dev-20260929-007：待处置行淡黄底（合并「待处理明细」后，待处置靠标签 + 底色保证可见性）
  return iqcNeedsDisposition(row, isCompleted.value) ? 'iqc-pending-row' : ''
}
const isApproved = computed(
  () =>
    workRows.value.length > 0 &&
    workRows.value.every((row) => row.reviewStatus === QualityReviewStatus.APPROVED)
)
const isCompleted = computed(
  () => selectedInbound.value?.orderStatus === InboundOrderStatusEnum.COMPLETED.value
)
const hasEditableRows = computed(() => workRows.value.some(rowCanEdit))
const workflow = computed(() =>
  iqcWorkbenchProgress(workRows.value, selectedInbound.value?.orderStatus)
)
const passCount = computed(
  () =>
    workRows.value.filter((row) => row.inspectionResult === InboundInspectionResultEnum.PASS.value)
      .length
)
const failCount = computed(
  () =>
    workRows.value.filter((row) => row.inspectionResult === InboundInspectionResultEnum.FAIL.value)
      .length
)
function selectedFlowOption() {
  return flowOptions.find((option) => option.key === listQuery.flowStatus) || flowOptions[0]
}
function orderStatusLabel(row: IqcPendingVO) {
  return row.orderStatus === InboundOrderStatusEnum.PENDING.value
    ? row.inspectionResult
      ? '待审核'
      : '待检验'
    : InboundOrderStatusEnum.getLabel(row.orderStatus)
}
function rowCanEdit(row: WorkRow) {
  return canInspect.value && iqcRowAwaitingEntry(row, selectedInbound.value?.orderStatus)
}
function createCheck(
  checkItem: string,
  standard: string,
  inspectionMethod: string,
  equipment: string
) {
  return {
    checkItem,
    standard,
    inspectionMethod,
    equipment,
    actualValue: '',
    result: QualityInspectionResult.PASS,
    crQuantity: 0,
    maQuantity: 0,
    miQuantity: 0,
    remark: '',
  }
}
function defaultInspectionItems() {
  return [
    createCheck('规格', '与采购订单及实物一致', '核对', '目视'),
    createCheck('颜色', '与标准样板无明显偏差', '比较样板', '目视/样板'),
    createCheck('外观', '无脏污、黑点、变形、折伤、刮伤、混料、晶点、毛边', '目视', '目视'),
    createCheck('长度', '符合图纸或采购要求', '测量', '钢直尺/卡尺'),
    createCheck('宽度', '符合图纸或采购要求', '测量', '钢直尺/卡尺'),
    createCheck('厚度', '符合图纸或采购要求', '测量', '千分尺'),
    createCheck('特性', '附着力及其他特性符合要求', '测试', '3M600胶'),
    createCheck('包装、标识', '包装完整，标识与订单及实物一致并符合环保要求', '目视', '目视'),
  ]
}
function normalizeInspectionItem(check: any) {
  return {
    checkItem: check.checkItem,
    standard: check.standard,
    inspectionMethod: check.inspectionMethod,
    equipment: check.equipment,
    actualValue: check.actualValue,
    result: check.result,
    crQuantity: Number(check.crQuantity || 0),
    maQuantity: Number(check.maQuantity || 0),
    miQuantity: Number(check.miQuantity || 0),
    remark: check.remark,
  }
}
function clearSelection() {
  selectedInboundId.value = ''
  selectedInbound.value = undefined
  workRows.value = []
  dispositionRows.value = []
  inspectionRemark.value = ''
  activeWorkRow.value = undefined
}
async function loadList(preserveSelection = false) {
  listLoading.value = true
  try {
    const filter = selectedFlowOption()
    const result = await inboundApi.iqcList({
      pageNum: listQuery.pageNum,
      pageSize: listQuery.pageSize,
      inboundNo: listQuery.inboundNo || undefined,
      orderStatus: filter.orderStatus,
      fillInspection: filter.fillInspection,
    })
    inboundRows.value = result.data?.records || []
    listTotal.value = result.data?.total || 0
    if (!preserveSelection) clearSelection()
    else if (selectedInbound.value)
      selectedInbound.value =
        inboundRows.value.find((row) => row.inboundId === selectedInboundId.value) ||
        selectedInbound.value
  } finally {
    listLoading.value = false
  }
}
function searchList() {
  listQuery.pageNum = 1
  loadList()
}
function handlePageChange() {
  loadList()
}
async function refreshAll() {
  const id = selectedInboundId.value
  if (id) await loadById(String(id))
}
async function loadById(id: string) {
  const { data } = await inboundApi.getById(id)
  if (!data) throw new Error('来料批次不存在或无权访问')
  selectedInboundId.value = data.inboundId
  selectedInbound.value = {
    ...data,
    materialCount: data.items?.length || 0,
    inspectedCount: 0,
    pendingReviewCount: 0,
    approvedCount: 0,
    failRowCount: 0,
    orderStatus: Number(data.status),
  }
  await loadInboundDetail(selectedInbound.value)
}
async function selectInbound(row?: IqcPendingVO) {
  if (!row || (selectedInboundId.value === row.inboundId && workRows.value.length)) return
  selectedInbound.value = row
  selectedInboundId.value = row.inboundId
  await loadInboundDetail(row)
}
async function loadInboundDetail(row: IqcPendingVO) {
  const requestedId = row.inboundId
  workRows.value = []
  inspectionRemark.value = ''
  detailLoading.value = true
  try {
    // dev-20260929-007：唯一读口 —— 单据头 / 隔离品(带上下文) / 处置单 一次取回，不再三路并发各自拼装
    const { data: workbench } = await inboundApi.getIqcWorkbench(String(requestedId))
    const data = workbench?.inbound
    quarantines.value = workbench?.quarantines || []
    dispositionRows.value = workbench?.dispositions || []
    batchRows.value = workbench?.batches || []
    const remainingByItemLot = new Map<string, number>()
    quarantines.value.forEach((record: any) => {
      const key = `${record.inboundItemId}:${record.lotId || ''}`
      remainingByItemLot.set(
        key,
        (remainingByItemLot.get(key) || 0) + Number(record.remainingQuantity || 0)
      )
    })
    // dev-20260929-007（L1）：检验批与检验项由工作台一次带回，材料行不再逐行请求（原为 2 请求/行）。
    // 字段口径与 api/production/quality.ts 的 toQualityVO 一致，避免出现第二套映射。
    const lotById = new Map<number, any>(
      (workbench?.lots || []).map((lot: any) => [Number(lot.lotId), lot])
    )
    const itemsByLot = new Map<number, any[]>()
    ;(workbench?.lotItems || []).forEach((item: any) => {
      const key = Number(item.lotId)
      if (!itemsByLot.has(key)) itemsByLot.set(key, [])
      itemsByLot.get(key)!.push(item)
    })
    const toLotView = (lot: any) =>
      lot
        ? {
            inspectionId: lot.lotId,
            inspectionNo: lot.lotNo,
            result: String(lot.result || QualityInspectionResult.PENDING).toLowerCase(),
            totalQty: lot.lotQuantity,
            passQty: lot.passQuantity,
            failQty: lot.failQuantity,
            previousInspectionId: lot.parentLotId,
            reviewStatus: lot.reviewStatus,
            materialCode: lot.materialCode,
            defectDesc: lot.defectReason,
            items: (itemsByLot.get(Number(lot.lotId)) || []).map((it: any) => ({ ...it })),
            trace: undefined as QualityTraceView | undefined,
          }
        : undefined
    const loadedRows = (data?.items || []).map((item: any): WorkRow => {
      // dev-20260922-009：新模型检验批在 lotId（inspectionId 已置空），优先取 lotId，回退旧字段
      const lotRef = item.lotId ?? item.inspectionId
      const quality = lotRef ? toLotView(lotById.get(Number(lotRef))) : undefined
      const previousQuality = quality?.previousInspectionId
        ? toLotView(lotById.get(Number(quality.previousInspectionId)))
        : undefined
      const isReinspection = Boolean(
          quality?.previousInspectionId && quality?.result === QualityInspectionResult.PENDING
        ),
        reinspectionQuantity = isReinspection
          ? Number(quality?.totalQty || previousQuality?.failQty || 0)
          : 0,
        baseAcceptedQuantity = Number(item.acceptedQuantity || 0),
        fresh = !quality || quality.result === QualityInspectionResult.PENDING
      return {
        itemId: String(item.inboundItemId || item.itemId),
        inspectionId: quality?.inspectionId,
        lotId: lotRef,
        materialCode: item.materialCode,
        materialName: item.materialName,
        unit: item.unit,
        batchNo: item.batchNo,
        qualityLotNo: quality?.inspectionNo,
        parentQualityLotNo: previousQuality?.inspectionNo,
        remainingDispositionQuantity:
          remainingByItemLot.get(`${item.inboundItemId || item.itemId}:${lotRef || ''}`) || 0,
        quantity: Number(item.quantity || 0),
        qualifiedQuantity: fresh
          ? 0
          : isReinspection
            ? Number(quality?.passQty || 0)
            : Number(item.qualifiedQuantity ?? item.quantity ?? 0),
        rejectedQuantity: fresh ? 0 : isReinspection ? 0 : Number(item.rejectedQuantity || 0),
        acceptedQuantity: fresh
          ? 0
          : isReinspection
            ? reinspectionQuantity
            : Number(item.acceptedQuantity ?? item.quantity ?? 0),
        inspectionResult: fresh
          ? ''
          : isReinspection
            ? quality?.result === QualityInspectionResult.PENDING
              ? ''
              : quality?.result === QualityInspectionResult.FAIL
                ? InboundInspectionResultEnum.FAIL.value
                : InboundInspectionResultEnum.PASS.value
            : item.inspectionResult || InboundInspectionResultEnum.PASS.value,
        disposition: isReinspection ? undefined : item.disposition,
        rejectReason: isReinspection ? '' : sanitize(item.rejectReason),
        reviewStatus: quality?.reviewStatus,
        isReinspection,
        reinspectionQuantity,
        baseAcceptedQuantity,
        locked:
          quality?.reviewStatus === QualityReviewStatus.PENDING ||
          quality?.reviewStatus === QualityReviewStatus.APPROVED,
        inspectionItems: quality?.items?.length
          ? quality.items.map(normalizeInspectionItem)
          : defaultInspectionItems(),
        trace: quality?.trace,
      }
    })
    if (selectedInboundId.value === requestedId) {
      workRows.value = loadedRows
      inspectionRemark.value = data?.inspectionRemark || ''
    }
  } finally {
    detailLoading.value = false
  }
}
watch(
  workRows,
  (rows) => {
    rows.forEach((row) => {
      if (row.rejectReason.length > 200) {
        row.rejectReason = row.rejectReason.slice(0, 200)
        ElMessage.warning('不合格补充说明最多 200 字，已截断')
      }
    })
  },
  { deep: true }
)
function handleResultChange(row: WorkRow) {
  if (row.inspectionResult === InboundInspectionResultEnum.PASS.value) {
    row.disposition = undefined
    row.acceptedQuantity = row.qualifiedQuantity
  } else if (row.inspectionResult === InboundInspectionResultEnum.FAIL.value) syncDisposition(row)
}
function syncDisposition(row: WorkRow) {
  row.acceptedQuantity = row.qualifiedQuantity
}
function recalRow(row: WorkRow) {
  row.qualifiedQuantity = Number(row.qualifiedQuantity || 0)
  row.rejectedQuantity = Number(row.rejectedQuantity || 0)
  row.acceptedQuantity = row.qualifiedQuantity
  row.inspectionResult =
    row.rejectedQuantity > 0
      ? InboundInspectionResultEnum.FAIL.value
      : row.qualifiedQuantity > 0
        ? InboundInspectionResultEnum.PASS.value
        : ''
  handleResultChange(row)
  if (row.inspectionResult === InboundInspectionResultEnum.FAIL.value) syncDisposition(row)
}
function checkProgress(row: WorkRow) {
  return row.inspectionItems.filter(
    (check: any) =>
      String(check.actualValue || '').trim() ||
      Number(check.crQuantity || 0) > 0 ||
      Number(check.maQuantity || 0) > 0 ||
      Number(check.miQuantity || 0) > 0 ||
      String(check.remark || '').trim()
  ).length
}
// ==================== 批量操作 + 连续录入（dev-20260916-008） ====================
const selectedRows = ref<WorkRow[]>([])
const selectedEditableRows = computed(() => selectedRows.value.filter((row) => rowCanEdit(row)))

function handleSelectionChange(rows: WorkRow[]) {
  selectedRows.value = rows
}

/** 整批合格：结论合格 + 实测记录留空 + CR/MA/MI 归零 + 合格/接收=收货数（全检口径） */
function batchPassSelected() {
  const rows = selectedEditableRows.value
  if (!rows.length) return
  rows.forEach((row) => batchPassIqcRow(row))
  ElMessage.success(`已对 ${rows.length} 行按整批合格填充（实测记录留空）`)
}

/** 清空选中行：检验项与行级结论复位（不改收货数量） */
function cancelSelection() {
  materialTable.value?.clearSelection()
  selectedRows.value = []
}
async function resetSelectedRows() {
  if (!selectedEditableRows.value.length) return
  try {
    await ElMessageBox.confirm(
      '将清除所选可编辑材料的检验判定和记录，收货数量不变。',
      '重置所选检验',
      { type: 'warning' }
    )
  } catch {
    return
  }

  selectedEditableRows.value.forEach((row) => {
    ;(row.inspectionItems || []).forEach((check: any) => {
      check.actualValue = ''
      check.crQuantity = 0
      check.maQuantity = 0
      check.miQuantity = 0
      check.result = undefined
      check.remark = ''
    })
    row.qualifiedQuantity = 0
    row.rejectedQuantity = 0
    row.acceptedQuantity = 0
    row.inspectionResult = ''
    row.rejectReason = ''
    row.disposition = undefined
  })
  cancelSelection()
}

/** 下一可编辑行（供弹窗"保存并下一行"） */
const nextEditableRow = computed(() => {
  const current = activeWorkRow.value
  if (!current) return undefined
  const index = workRows.value.indexOf(current)
  if (index < 0) return undefined
  return workRows.value.slice(index + 1).find((row) => rowCanEdit(row))
})
const nextEditableLabel = computed(() =>
  nextEditableRow.value ? nextEditableRow.value.materialCode : ''
)
function openNextEditableRow() {
  const next = nextEditableRow.value
  if (!next) {
    ElMessage.success('已是最后一个可编辑材料')
    checksVisible.value = false
    return
  }
  activeWorkRow.value = next
}

function openMaterialChecks(row?: WorkRow) {
  if (!row) return
  activeWorkRow.value = row
  checksVisible.value = true
}
function handleChecksSaved() {
  if (activeWorkRow.value && rowCanEdit(activeWorkRow.value)) recalRow(activeWorkRow.value)
  if (activeWorkRow.value) problemRowIds.value.delete(Number(activeWorkRow.value.itemId))
}
function activateSelected() {
  activeInboundId.value = Number(selectedInbound.value?.inboundId)
  activeInboundNo.value = selectedInbound.value?.inboundNo || ''
}
function openReview(row?: WorkRow) {
  if (!canJudge.value) return
  activateSelected()
  // 行内入口：只审这一行；无参调用保留整单视图（旧入口）
  activeReviewItemId.value = row?.itemId ? Number(row.itemId) : undefined
  reviewVisible.value = true
}

/** 可批量通过的行：品质主管权限 + 当前待审核 */
const selectedReviewRows = computed(() =>
  selectedRows.value.filter((row) => row.reviewStatus === QualityReviewStatus.PENDING)
)

async function batchApproveSelected() {
  const rows = selectedReviewRows.value
  if (!canJudge.value || !rows.length || reviewSubmitting.value) return
  try {
    const { value } = await ElMessageBox.prompt(
      `将一次性锁定 ${rows.length} 项检验报告，确认全部通过？`,
      '批量 IQC 审核',
      {
        inputPlaceholder: '审核意见（选填）',
        confirmButtonText: '批量通过',
        cancelButtonText: '取消',
      }
    )
    reviewSubmitting.value = true
    const result = await inboundApi.batchApproveInspectionItems(
      rows.map((row) => Number(row.itemId)),
      { remark: value?.trim() || undefined }
    )
    const list = result.data || []
    const ok = list.filter((item: any) => item.success).length
    const failed = list.filter((item: any) => !item.success)
    if (failed.length) {
      ElMessage.warning(
        `成功 ${ok} 项，失败 ${failed.length} 项：${failed.map((item: any) => `${item.itemId} ${item.message}`).join('；')}`
      )
    } else {
      ElMessage.success(`已通过 ${ok} 项`)
    }
    await handleFlowSuccess()
  } finally {
    reviewSubmitting.value = false
  }
}
/** 材料行「处置历史」：只看这一行材料的处置单（含 通过/驳回/完成返工）。 */
function openDispositionHistory(row?: any) {
  if (!row) return
  dispositionHistoryItem.value = row as WorkRow
  dispositionHistoryVisible.value = true
}

/** 材料行「不良处置」：按 (材料行 + 检验批) 找到该行的隔离品，带着完整上下文打开处置弹窗。 */
function openDispositionForMaterial(row?: WorkRow) {
  if (!row) return
  const target = quarantines.value.find(
    (record: any) =>
      Number(record.remainingQuantity || 0) > 0 &&
      String(record.inboundItemId) === String(row.itemId) &&
      (row.lotId == null || String(record.lotId) === String(row.lotId))
  )
  if (!target) {
    ElMessage.warning('该材料当前没有可处置的隔离品（可能已结清）')
    return
  }
  openPendingDisposition(target)
}

/** 待处理明细行「处置」：带着这一行的完整上下文打开处置弹窗。 */
function openPendingDisposition(row: any) {
  activeInboundId.value = Number(selectedInbound.value?.inboundId)
  activeInboundNo.value = selectedInbound.value?.inboundNo || ''
  activeItemId.value = row.inboundItemId == null ? undefined : String(row.inboundItemId)
  activeQuarantine.value = row
  dispositionVisible.value = true
}

/** 材料行「处置历史」弹窗：报废审批（通过/驳回）—— 动作由本组件执行，弹窗只上抛（dev-20260929-007）。 */
async function approveScrapRow(row: any, approved: boolean) {
  if (!hasPermi('quality:ncr:dispose')) return
  let remark: string | undefined
  try {
    const result = await ElMessageBox.prompt(
      approved ? '审批意见（可选）' : '请填写驳回原因',
      approved ? '通过报废审批' : '驳回报废审批',
      { inputValidator: (value) => approved || Boolean(value?.trim()) || '请填写驳回原因' }
    )
    remark = result.value
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    throw error
  }
  await iqcApi.approveScrap(String(row.dispositionId), { approved, remark })
  ElMessage.success('处理完成')
  await handleFlowSuccess()
}

/** 处置单历史：确认返工完成（生成复检子批与待复检记录）。 */
async function completeReworkRow(row: any) {
  if (!hasPermi('quality:ncr:dispose')) return
  try {
    await ElMessageBox.confirm('确认返工已完成并生成待复检记录？', '完成返工')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    throw error
  }
  await iqcApi.completeRework(String(row.dispositionId))
  ElMessage.success('处理完成')
  await handleFlowSuccess()
}
async function openHistory(row: WorkRow) {
  if (!row.lotId) return
  historyLotNo.value = row.qualityLotNo || row.batchNo || `检验批 ${row.lotId}`
  historyLoading.value = true
  historyVisible.value = true
  try {
    const { data } = await qualityLotApi.history(row.lotId)
    historyRows.value = data || []
  } finally {
    historyLoading.value = false
  }
}
function printRow(row: WorkRow) {
  router.push({
    path: '/production/quality-print/iqc-report',
    query: { inboundId: selectedInbound.value?.inboundId, inspectionId: row.inspectionId },
  })
}
function goPosting() {
  router.push({ path: '/inventory/inbound', query: { bizId: selectedInbound.value?.inboundId } })
}
async function handleFlowSuccess() {
  await refreshAll()
  emit('changed')
}
async function submitInspection() {
  if (!selectedInbound.value || submitting.value || !hasEditableRows.value) return
  if (!canInspect.value) {
    ElMessage.warning('当前为检验详情模式，不能提交检验')
    return
  }
  // dev-20260924-017：校验从"发现一处就 return"改为"收集全部问题 + 行级红标 + 一次性提示"
  const problems: string[] = []
  const badRowIds = new Set<number>()
  for (const item of workRows.value) {
    if (!rowCanEdit(item)) continue
    item.acceptedQuantity = Number(item.qualifiedQuantity || 0)
    const rowIssues = iqcEntryProblems(item)
    if (rowIssues.length) {
      problems.push(`${item.materialCode}：${rowIssues.join('；')}`)
      badRowIds.add(Number(item.itemId))
    }
  }
  problemRowIds.value = badRowIds
  if (problems.length) {
    await nextTick()
    document
      .querySelector('.iqc-problem-row')
      ?.scrollIntoView({ block: 'center', behavior: 'smooth' })
    const esc = (text: string) => text.replace(/</g, '&lt;').replace(/>/g, '&gt;')
    await ElMessageBox.alert(
      `<div style="max-height:320px;overflow:auto">${problems
        .map((p) => `<div>· ${esc(p)}</div>`)
        .join('')}</div>`,
      `还有 ${badRowIds.size} 行需要处理`,
      { dangerouslyUseHTMLString: true, confirmButtonText: '知道了' }
    ).catch(() => undefined)
    return
  }
  submitting.value = true
  try {
    const { data } = await inboundApi.submitApprove(String(selectedInbound.value.inboundId), {
      inspectionRemark: inspectionRemark.value || undefined,
      items: workRows.value.map(
        ({
          itemId,
          lotId,
          inspectionResult,
          disposition,
          qualifiedQuantity,
          rejectedQuantity,
          acceptedQuantity,
          rejectReason,
          inspectionItems,
        }) => ({
          itemId,
          lotId,
          inspectionResult,
          disposition,
          qualifiedQuantity,
          rejectedQuantity,
          acceptedQuantity,
          rejectReason: rejectReason || undefined,
          inspectionItems: inspectionItems.map(normalizeInspectionItem),
        })
      ),
    })
    if (data) {
      ElMessage.success('检验已逐项提交，等待品质主管复核')
      await refreshAll()
      emit('changed')
    } else ElMessage.error('检验提交未生效，请检查入库单状态或刷新后重试')
  } finally {
    submitting.value = false
  }
}
/** 载入当前批次；action=inspect/reinspect 时直接定位到对应可编辑行（原 URL 参数行为保持不变）。 */
async function loadCurrent() {
  const id = Number(props.inboundId)
  if (!id) return
  await loadById(String(id))
  if (props.mode !== 'handle' || (props.action !== 'inspect' && props.action !== 'reinspect'))
    return
  const reinspection = props.action === 'reinspect'
  const target = workRows.value.find(
    (row) => rowCanEdit(row) && row.isReinspection === reinspection
  )
  if (target) openMaterialChecks(target)
  else ElMessage.info('该项待办已变化，请查看当前材料状态')
}
onMounted(loadCurrent)
watch(() => props.inboundId, loadCurrent)
onBeforeUnmount(clearSelection)
</script>

<style scoped>
.workbench-header,
.header-actions,
.inspection-toolbar,
.toolbar-selection,
.toolbar-primary {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.workbench-header,
.inspection-toolbar {
  justify-content: space-between;
}
.batch-identity {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px 16px;
}
.batch-identity strong {
  font-size: 17px;
}
.batch-metadata {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 24px;
  padding-bottom: 12px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.inspection-toolbar {
  margin: 12px 0;
}
.submission-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.detail-card :deep(.el-card__header) {
  padding: 14px 18px;
}
.detail-card :deep(.el-card__body) {
  padding: 16px 18px;
}
@media (max-width: 900px) {
  .toolbar-primary {
    margin-left: auto;
  }
}

.iqc-page {
  padding: 0;
}
/* dev-20260924-017：校验未通过的行 → 红底标记，便于提交时定位 */
:deep(.iqc-problem-row) > td {
  background: var(--el-color-danger-light-9) !important;
}
/* dev-20260929-007：合并「待处理明细」后，待处置行用淡黄底 + 行内「待处置」标签保证可见性 */
:deep(.iqc-pending-row) > td {
  background: var(--el-color-warning-light-9) !important;
}
.header,
.guide-content {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  font-weight: 600;
}
.list-tip,
.check-progress {
  color: #909399;
  font-size: 12px;
}
.list-tip {
  margin-bottom: 10px;
}
.progress-part {
  margin-left: 10px;
  color: #606266;
}
.radio-cell {
  display: flex;
  min-height: 24px;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
.detail-card {
  margin-top: 16px;
}
.workbench-section {
  margin-top: 16px;
}
.section-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-weight: 600;
}
.section-tip,
.muted {
  color: #909399;
  font-size: 12px;
  font-weight: 400;
}
.emphasis {
  color: var(--el-color-warning-dark-2);
  font-size: 12px;
  font-weight: 600;
}
.posting-guide {
  margin-top: 16px;
}
.guide-content {
  width: 100%;
}
.summary-bar {
  margin: 16px 0 10px;
  padding: 10px 14px;
  color: #606266;
  background: #f4f4f5;
  border-radius: 4px;
}
.summary-bar.complete {
  color: #529b2e;
  background: #f0f9eb;
}
.material-table :deep(.el-input-number) {
  width: 112px;
}
/* 批量工具条（dev-20260916-008） */
.batch-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.batch-tip {
  color: #909399;
  font-size: 12px;
}
.reason-input {
  margin-top: 6px;
}
.remark-form {
  margin-top: 16px;
}
.detail-actions {
  display: flex;
  justify-content: flex-end;
}
</style>
