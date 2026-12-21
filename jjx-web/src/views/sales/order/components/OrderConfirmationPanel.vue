<!-- 订单确认图适用性面板（dev-20261212-015）：提交审核看建议与阻断，审核界面出正式结论。 -->
<template>
  <div class="order-confirmation-panel">
    <div class="panel-header">
      <span class="panel-title">确认图适用性</span>
      <el-tag
        v-if="mode === 'audit' && summary"
        :type="ConfirmationFlowEnum.getTagProps(summary.flow).type"
      >
        {{ ConfirmationFlowEnum.getLabel(summary.flow) }}
      </el-tag>
      <el-tag
        v-else-if="mode === 'submit' && submitCheck"
        :type="submitCheck.canSubmit ? 'success' : 'danger'"
      >
        {{ submitCheck.canSubmit ? '可提交' : '不可提交' }}
      </el-tag>
      <el-button size="small" :loading="loading" @click="refresh">刷新</el-button>
    </div>

    <el-alert
      v-if="blockers.length"
      class="panel-alert"
      :type="mode === 'submit' ? 'error' : 'warning'"
      :closable="false"
      show-icon
      :title="
        mode === 'submit' ? '确认关键字段不完整，不能提交审核' : '以下无需确认结论尚未批准'
      "
    >
      <div v-for="(blocker, index) in blockers" :key="index">{{ blocker }}</div>
    </el-alert>

    <el-table v-loading="loading" :data="rows" border size="small" class="panel-table">
      <el-table-column label="产品" min-width="170">
        <template #default="{ row }">
          <div>{{ row.productCode || '—' }}</div>
          <div class="sub-line">{{ row.productName }}</div>
        </template>
      </el-table-column>

      <el-table-column label="系统建议" min-width="180">
        <template #default="{ row }">
          <el-tag :type="ConfirmationSuggestionEnum.getTagProps(row.suggestion).type">
            {{ ConfirmationSuggestionEnum.getLabel(row.suggestion) }}
          </el-tag>
          <div v-for="(reason, index) in row.reasons" :key="index" class="sub-line">
            {{ reason }}
          </div>
        </template>
      </el-table-column>

      <template v-if="mode === 'audit'">
        <el-table-column label="正式结论" width="150">
          <template #default="{ row }">
            <el-select
              v-model="draftOf(row.itemId).conclusion"
              placeholder="请选择"
              :disabled="row.suggestion === 'MANUAL_REVIEW'"
              style="width: 100%"
            >
              <el-option
                v-for="option in ConfirmationConclusionEnum.items"
                :key="option.value"
                :label="option.label"
                :value="option.value"
                :disabled="option.value === 'REUSE_HISTORY' && !row.historyIds?.length"
              />
            </el-select>
            <div
              v-if="
                !row.historyIds?.length &&
                row.suggestion !== 'MANUAL_REVIEW' &&
                draftOf(row.itemId).conclusion !== 'NEW_DRAWING' &&
                draftOf(row.itemId).conclusion !== 'NO_CONFIRMATION'
              "
              class="sub-line"
            >
              当前没有可沿用的同指纹历史，请改选“新出图”
            </div>
          </template>
        </el-table-column>

        <el-table-column label="历史基准" width="190">
          <template #default="{ row }">
            <el-select
              v-if="draftOf(row.itemId).conclusion === 'REUSE_HISTORY'"
              v-model="draftOf(row.itemId).historyId"
              :loading="historyLoading[row.itemId]"
              placeholder="选择历史确认"
              style="width: 100%"
              @visible-change="(visible: boolean) => visible && loadHistory(row.itemId)"
            >
              <el-option
                v-for="history in histories[row.itemId] || []"
                :key="history.record.id"
                :label="historyLabel(history)"
                :value="history.record.id"
              />
            </el-select>
            <span v-else class="sub-line">—</span>
          </template>
        </el-table-column>

        <el-table-column label="依据/原因" min-width="170">
          <template #default="{ row }">
            <el-input
              v-model="draftOf(row.itemId).reason"
              :placeholder="
                draftOf(row.itemId).conclusion === 'NO_CONFIRMATION'
                  ? '无需确认必须填写原因'
                  : '选填'
              "
              maxlength="1000"
            />
          </template>
        </el-table-column>
      </template>

      <el-table-column label="状态" min-width="170">
        <template #default="{ row }">
          <template v-if="mode === 'submit'">
            <el-tag :type="row.blocked ? 'danger' : 'success'">
              {{ row.blocked ? '关键字段不全' : '可提交' }}
            </el-tag>
          </template>
          <template v-else>
            <el-tag v-if="row.suggestion === 'MANUAL_REVIEW' || row.flow === 'UNDECIDED'" type="info">
              待工程资料，不影响商务审核
            </el-tag>
            <el-tag v-else :type="ConfirmationFlowEnum.getTagProps(row.flow).type">
              {{ ConfirmationFlowEnum.getLabel(row.flow) }}
            </el-tag>
            <el-button
              v-if="row.flow === 'WAITING_APPROVAL' && canWaive"
              type="primary"
              link
              @click="waive(row)"
              >批准无需确认</el-button
            >
          </template>
        </template>
      </el-table-column>
    </el-table>

    <div v-if="mode === 'audit'" class="panel-footer">
      <el-button size="small" :loading="saving" @click="saveDecisions()">保存结论</el-button>
      <span class="sub-line">
        新出图待工程确认不影响商务审核；无需确认须由特批权限批准。
      </span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderConfirmationApi } from '@/api/sales/orderConfirmation'
import {
  ConfirmationConclusionEnum,
  ConfirmationFlowEnum,
  ConfirmationSuggestionEnum,
} from '@/enums/sales/OrderConfirmationEnum'
import { WorkSpecVersionStatus } from '@/enums/product/workSpec'
import { useUserStore } from '@/store/modules/user'
import type {
  ConfirmationConclusion,
  ConfirmationFlow,
  ConfirmationSuggestion,
  OrderConfirmationRecordVO,
  OrderConfirmationSubmitCheckVO,
  OrderConfirmationSummaryVO,
} from '@/types/sales/order'

const props = defineProps<{
  orderId: number
  mode: 'submit' | 'audit'
}>()

interface Draft {
  conclusion?: ConfirmationConclusion
  historyId?: number | null
  reason: string
}

interface Row {
  itemId: number
  productCode: string
  productName: string
  suggestion: ConfirmationSuggestion
  reasons: string[]
  flow: ConfirmationFlow | ''
  record: OrderConfirmationRecordVO | null
  blocked: boolean
  historyIds: number[]
}

interface HistoryEntry {
  record: OrderConfirmationRecordVO
  imageValid: boolean
  specVersionNo?: string | null
  specVersionStatus?: string | null
}

const userStore = useUserStore()
const loading = ref(false)
const saving = ref(false)
const summary = ref<OrderConfirmationSummaryVO | null>(null)
const submitCheck = ref<OrderConfirmationSubmitCheckVO | null>(null)
const drafts = reactive<Record<number, Draft>>({})
const histories = reactive<Record<number, HistoryEntry[]>>({})
const historyLoading = reactive<Record<number, boolean>>({})

const lines = computed(() => summary.value?.lines ?? [])
const canWaive = computed(() => userStore.hasPermission('sales:order:confirmation:waive'))

const rows = computed<Row[]>(() => {
  if (props.mode === 'submit') {
    return (submitCheck.value?.items ?? []).map((item) => ({
      itemId: item.itemId,
      productCode: item.productCode,
      productName: item.productName,
      suggestion: item.suggestion,
      reasons: item.reasons ?? [],
      flow: '' as const,
      record: null,
      blocked: item.blocked,
      historyIds: [],
    }))
  }
  return lines.value.map((line) => ({
    itemId: line.itemId,
    productCode: line.productCode,
    productName: line.productName,
    suggestion: line.assessment.suggestion,
    reasons: line.assessment.reasons ?? [],
    flow: line.flow,
    record: line.record,
    blocked: line.flow === 'UNDECIDED',
    historyIds: line.assessment.historyIds ?? [],
  }))
})

const blockers = computed<string[]>(() => {
  if (props.mode === 'submit') return submitCheck.value?.blockers ?? []
  return lines.value.flatMap((line) => {
    // 003：缺工程资料的明细显示“待工程资料”，不阻断商务审核；仅“无需确认未批准”仍需处理。
    if (line.flow === 'WAITING_APPROVAL')
      return [`${display(line.productCode, line.productName)}的无需确认结论尚未批准`]
    return []
  })
})

const canProceed = computed(() =>
  props.mode === 'submit'
    ? Boolean(submitCheck.value?.canSubmit)
    : blockers.value.length === 0
)

function display(code: string, name: string) {
  return code ? `${code}${name ? ` ${name}` : ''}` : name || '明细'
}

function draftOf(itemId: number): Draft {
  if (!drafts[itemId]) drafts[itemId] = { reason: '' }
  return drafts[itemId]
}

function historyLabel(history: HistoryEntry) {
  const version =
    history.specVersionNo ||
    (history.record.basis?.specVersionId ? '规范版本未取到' : '未关联规范版本')
  const status = history.specVersionStatus
    ? `（${WorkSpecVersionStatus.getLabel(history.specVersionStatus)}）`
    : ''
  const time = (history.record.operatedAt || '').replace('T', ' ').slice(0, 16)
  return `${version}${status} / ${time}${history.imageValid ? '' : '（图片已失效）'}`
}

function syncDrafts() {
  for (const line of lines.value) {
    const eligible = new Set(line.assessment.historyIds ?? [])
    const storedConclusion = line.record?.conclusion
    const storedHistoryId = line.record?.historyId ?? null
    const conclusion =
      storedConclusion === 'REUSE_HISTORY' &&
      (!storedHistoryId || !eligible.has(storedHistoryId))
        ? undefined
        : storedConclusion
    drafts[line.itemId] = {
      conclusion,
      historyId: conclusion === 'REUSE_HISTORY' ? storedHistoryId : null,
      reason: line.record?.reason ?? '',
    }
  }
}

async function refresh() {
  if (!props.orderId) return
  loading.value = true
  try {
    if (props.mode === 'submit') {
      const response = await orderConfirmationApi.submitCheck(props.orderId)
      submitCheck.value = response.data ?? null
    } else {
      const response = await orderConfirmationApi.summary(props.orderId)
      summary.value = response.data ?? null
      syncDrafts()
    }
  } catch (error) {
    console.error('加载确认图适用性失败', error)
    ElMessage.error('加载确认图适用性失败')
  } finally {
    loading.value = false
  }
}

async function loadHistory(itemId: number) {
  if (histories[itemId] || historyLoading[itemId]) return
  historyLoading[itemId] = true
  try {
    const response = await orderConfirmationApi.history(props.orderId, itemId, 1, 20)
    const eligible = new Set(
      lines.value.find((line) => line.itemId === itemId)?.assessment.historyIds ?? []
    )
    histories[itemId] = (response.data?.records ?? []).filter((history) =>
      eligible.has(history.record.id)
    )
  } catch (error) {
    console.error('加载历史确认基准失败', error)
    ElMessage.error('加载历史确认基准失败')
  } finally {
    historyLoading[itemId] = false
  }
}

/**
 * 审核界面保存正式结论；返回 false 表示仍有未决/未特批，不允许提交审核通过。
 * 已保存且基准未变化的明细不重复写事实。
 */
async function saveDecisions(partial = false): Promise<boolean> {
  if (props.mode !== 'audit') return canProceed.value
  const missing: string[] = []
  for (const line of lines.value) {
    const draft = draftOf(line.itemId)
    if (!draft.conclusion) {
      if (!partial) missing.push(`${display(line.productCode, line.productName)}：请选择正式结论`)
      continue
    }
    if (
      draft.conclusion === 'REUSE_HISTORY' &&
      (!draft.historyId || !(line.assessment.historyIds ?? []).includes(draft.historyId))
    ) {
      missing.push(
        `${display(line.productCode, line.productName)}：当前没有可沿用的同指纹历史，请改选“新出图”`
      )
    }
    if (draft.conclusion === 'NO_CONFIRMATION' && !draft.reason.trim()) {
      missing.push(`${display(line.productCode, line.productName)}：无需确认必须填写原因`)
    }
  }
  if (missing.length) {
    ElMessage.warning(missing.join('；'))
    return false
  }

  const pending = lines.value.filter((line) => {
    const draft = draftOf(line.itemId)
    if (partial && !draft.conclusion) return false
    if (!line.record) return Boolean(draft.conclusion)
    const sameConclusion = line.record.conclusion === draft.conclusion
    const sameHistory =
      draft.conclusion !== 'REUSE_HISTORY' || line.record.historyId === draft.historyId
    return !(sameConclusion && sameHistory)
  })

  saving.value = true
  try {
    for (const line of pending) {
      const draft = draftOf(line.itemId)
      await orderConfirmationApi.decide(props.orderId, line.itemId, {
        conclusion: draft.conclusion!,
        customerVersion: line.assessment.basis.customerVersion,
        changeDescription: line.assessment.basis.changeDescription,
        historyId: draft.conclusion === 'REUSE_HISTORY' ? draft.historyId : null,
        reason: draft.reason,
        expectedRecordId: line.record?.id ?? 0,
      })
    }
    await refresh()
    if (!partial && !canProceed.value) {
      ElMessage.warning(blockers.value.join('；'))
      return false
    }
    if (pending.length) ElMessage.success('确认结论已保存')
    return true
  } catch (error) {
    console.error('保存确认结论失败', error)
    ElMessage.error('保存确认结论失败')
    return false
  } finally {
    saving.value = false
  }
}

async function waive(row: Row) {
  if (!row.record) return
  try {
    const { value } = await ElMessageBox.prompt('请填写批准依据', '批准无需确认', {
      confirmButtonText: '批准',
      cancelButtonText: '取消',
      inputValidator: (input: string) => (input && input.trim() ? true : '必须填写批准依据'),
    })
    await orderConfirmationApi.approveWaiver(props.orderId, row.itemId, row.record.id, value)
    ElMessage.success('已批准无需确认')
    await refresh()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') console.error('批准无需确认失败', error)
  }
}

watch(
  () => [props.orderId, props.mode],
  () => {
    summary.value = null
    submitCheck.value = null
    refresh()
  },
  { immediate: true }
)

defineExpose({ refresh, saveDecisions, blockers, canProceed, lines, rows, drafts, submitCheck, summary })
</script>

<style scoped lang="scss">
.order-confirmation-panel {
  margin-bottom: 16px;
}

.panel-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.panel-title {
  font-weight: 600;
}

.panel-alert {
  margin-bottom: 8px;
}

.panel-table {
  width: 100%;
}

.sub-line {
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}

.panel-footer {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 8px;
}
</style>
