<template>
  <el-dialog
    v-model="visible"
    :title="`发送确认书${orderNo ? ' · ' + orderNo : ''}`"
    width="980px"
    append-to-body
    destroy-on-close
    @closed="reset"
  >
    <div v-loading="loading" class="send-confirm">
      <template v-if="justSent && sentDocument">
        <el-alert
          class="send-alert"
          :type="sentAlertType"
          :closable="false"
          show-icon
          :title="sentAlertTitle"
        />
        <div class="sent-meta">
          <span>版本：V{{ sentDocument.versionNo }}</span>
          <span>发送时间：{{ displayTime(sentDocument.sentTime) }}</span>
          <span>发送人：{{ sentDocument.sentBy || sentDocument.createBy || '—' }}</span>
          <span>版本校验：{{ sentDocument.sha256 }}</span>
        </div>
        <div v-if="sendResultMessage" class="latest-sent">本次服务端结果：{{ sendResultMessage }}</div>
      </template>

      <template v-else>
        <el-alert
          v-if="stateAlert"
          class="send-alert"
          :type="stateAlert.type"
          :closable="false"
          show-icon
          :title="stateAlert.title"
        />
        <el-alert
          v-if="showNotReadyAlert"
          class="send-alert"
          type="warning"
          :closable="false"
          show-icon
          title="所有明细确认结论齐套后才能发送确认书；缺结论可在本弹窗补录并保存。"
        />
        <div class="send-toolbar">
          <span class="muted">
            发送动作一次完成：生成新的确认书版本并记录发送时间/发送人；内容未变化时重新发送同一版本，不生成新版本但会新增发送审计记录。
          </span>
          <el-button size="small" :loading="loading" @click="refresh">刷新</el-button>
        </div>
        <div v-if="latestSentVersion" class="latest-sent">
          <div>
            当前最新已发送版本：V{{ latestSentVersion.versionNo }}（发送人
            {{ latestSentVersion.sentBy || '—' }}，发送时间
            {{ displayTime(latestSentVersion.sentTime) }}）。
          </div>
          <div v-if="latestSendRecord">
            最近发送/重发：{{ displayTime(latestSendRecord.sentTime) }} · 操作人
            {{ latestSendRecord.operatorName || latestSendRecord.operator || '—' }}（{{
              latestSendRecord.action
            }}）
          </div>
          <div v-if="documentState === ConfirmationDocumentStatusEnum.SENT.value">
            内容未变化：重新发送同一版本，不生成新版本，每次重发都会新增审计记录。
          </div>
          <div v-else-if="documentState === ConfirmationDocumentStatusEnum.CHANGED.value">
            当前内容已变化：发送将生成新版本 V{{ nextVersionNo }}，旧版本
            V{{ latestSentVersion.versionNo }} 作废且不能再用于客户回签。
          </div>
        </div>

        <el-table :data="summary?.lines || []" border size="small" row-key="itemId">
          <el-table-column label="产品 / 明细" min-width="150">
            <template #default="{ row }">
              <div>{{ row.productCode }} {{ row.productName }}</div>
              <div class="muted">#{{ row.itemId }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="ConfirmationFlowEnum.getTagProps(row.flow).type">
                {{ ConfirmationFlowEnum.getLabel(row.flow) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="确认结论" min-width="160">
            <template #default="{ row }">
              <div>
                {{
                  row.record
                    ? ConfirmationConclusionEnum.getLabel(row.record.conclusion)
                    : '未录'
                }}
              </div>
              <div v-if="row.record?.reason" class="muted">{{ row.record.reason }}</div>
              <div v-if="row.assessment.suggestion === 'MANUAL_REVIEW'" class="muted">
                {{ (row.assessment.reasons || []).join('；') }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="确认图（作业规范草稿/已发布 ENG_CFM）" min-width="230">
            <template #default="{ row }">
              <template v-if="imageOf(row.itemId)?.files?.length">
                <div v-for="file in imageOf(row.itemId)!.files" :key="file.attachmentId">
                  <el-button link type="primary" @click="openAttachment(file.attachmentId)">
                    {{ file.fileName || `确认图 #${file.attachmentId}` }}
                  </el-button>
                </div>
                <div class="muted">{{ imageVersionText(row.itemId) }}</div>
              </template>
              <span v-else class="muted">暂无作业规范确认图</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="170">
            <template #default="{ row }">
              <el-button v-if="canEditConclusion(row)" link type="primary" @click="openDecision(row)">
                {{ row.record ? '修改结论' : '补录结论' }}
              </el-button>
              <el-button
                v-if="
                  !orderLocked &&
                  row.flow === ConfirmationFlowEnum.WAITING_APPROVAL.value &&
                  canWaive
                "
                link
                type="primary"
                @click="waive(row)"
              >
                批准无需确认
              </el-button>
              <span
                v-if="
                  !canEditConclusion(row) &&
                  !(
                    !orderLocked &&
                    row.flow === ConfirmationFlowEnum.WAITING_APPROVAL.value &&
                    canWaive
                  )
                "
                class="muted"
              >
                {{
                  row.flow === ConfirmationFlowEnum.WAITING_DRAWING.value ? '待工程出图' : '—'
                }}
              </span>
            </template>
          </el-table-column>
        </el-table>
      </template>

      <template v-if="sentDocument">
        <div class="result-actions">
          <el-button
            type="primary"
            :disabled="!sourceFiles.length"
            @click="previewVisible = true"
            >预览</el-button
          >
          <el-button :disabled="!sourceFiles.length" @click="printSourceFiles">打印</el-button>
          <el-button :disabled="!sourceFiles.length" @click="downloadSourceFiles">下载</el-button>
        </div>
        <div v-if="!sourceFiles.length" class="muted-line">
          无确认图（已批准无需确认或未冻结确认图）
        </div>
        <div v-else class="source-file-list">
          <div
            v-for="file in sourceFiles"
            :key="`${file.attachmentId}-${file.sha256}`"
            class="source-file-row"
          >
            <span>{{ file.fileName || `确认图 #${file.attachmentId}` }}</span>
            <span class="muted">明细 #{{ file.itemId }}</span>
          </div>
        </div>
      </template>
    </div>
    <template #footer>
      <template v-if="justSent && sentDocument">
        <el-button @click="visible = false">关闭</el-button>
      </template>
      <template v-else>
        <el-button @click="visible = false">{{ showSendAction ? '取消' : '关闭' }}</el-button>
        <el-button
          v-if="showSendAction"
          type="primary"
          :disabled="!canSend"
          :loading="sending"
          @click="send"
        >
          {{ sendButtonLabel }}
        </el-button>
      </template>
    </template>
  </el-dialog>

  <el-dialog v-model="decisionVisible" title="补录确认结论" width="560px" append-to-body destroy-on-close>
    <el-form label-width="90px">
      <el-form-item label="明细">
        {{ decisionLine?.productCode }} {{ decisionLine?.productName }} #{{ decisionLine?.itemId }}
      </el-form-item>
      <el-form-item label="系统建议">
        <el-tag
          v-if="decisionLine"
          :type="ConfirmationSuggestionEnum.getTagProps(decisionLine.assessment.suggestion).type"
        >
          {{ ConfirmationSuggestionEnum.getLabel(decisionLine.assessment.suggestion) }}
        </el-tag>
        <div v-if="decisionLine?.assessment.reasons?.length" class="muted">
          {{ decisionLine.assessment.reasons.join('；') }}
        </div>
      </el-form-item>
      <el-form-item label="结论" required>
        <el-select
          v-model="decisionForm.conclusion"
          placeholder="请选择结论"
          style="width: 100%"
          :disabled="decisionLine?.assessment.suggestion === 'MANUAL_REVIEW'"
        >
          <el-option
            v-for="option in ConfirmationConclusionEnum.items"
            :key="option.value"
            :label="option.label"
            :value="option.value"
            :disabled="option.value === 'REUSE_HISTORY' && !decisionCanReuseHistory"
          />
        </el-select>
        <div
          v-if="
            decisionLine &&
            !decisionCanReuseHistory &&
            decisionLine.assessment.suggestion !== 'MANUAL_REVIEW' &&
            decisionForm.conclusion !== 'NEW_DRAWING' &&
            decisionForm.conclusion !== 'NO_CONFIRMATION'
          "
          class="muted"
        >
          当前没有可沿用的同指纹历史，请改选“新出图”；如需免确认请按无需确认审批。
        </div>
      </el-form-item>
      <el-form-item v-if="decisionForm.conclusion === 'REUSE_HISTORY'" label="历史基准" required>
        <el-select
          v-model="decisionForm.historyId"
          :loading="historyLoading"
          placeholder="选择历史确认"
          style="width: 100%"
          @visible-change="(open: boolean) => open && loadHistory()"
        >
          <el-option
            v-for="history in historyOptions"
            :key="history.record.id"
            :label="historyLabel(history)"
            :value="history.record.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="原因/依据" :required="decisionForm.conclusion === 'NO_CONFIRMATION'">
        <el-input v-model="decisionForm.reason" type="textarea" :rows="3" maxlength="1000" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="decisionVisible = false">取消</el-button>
      <el-button type="primary" :loading="decisionSaving" @click="submitDecision">保存结论</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="previewVisible" title="确认图预览" width="900px" append-to-body>
    <div v-if="sourceFiles.length" class="source-preview">
      <template v-for="file in sourceFiles" :key="`${file.attachmentId}-${file.sha256}`">
        <iframe
          v-if="isPdfFile(file)"
          :src="attachmentApi.downloadUrl(file.attachmentId)"
          class="source-preview-pdf"
          title="确认图 PDF"
        />
        <img
          v-else
          :src="attachmentApi.downloadUrl(file.attachmentId)"
          alt="确认图"
          class="source-preview-image"
        />
      </template>
    </div>
    <el-empty v-else description="无确认图" />
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderConfirmationApi } from '@/api/sales/orderConfirmation'
import {
  customerReceiptApi,
  type OrderConfirmationImageLine,
} from '@/api/sales/customerReceipt'
import {
  confirmationDocumentApi,
  type ConfirmationDocument,
  type ConfirmationDocumentSendResult,
  type ConfirmationDocumentSendStatus,
  type ConfirmationDocumentVersion,
} from '@/api/sales/confirmationDocument'
import { attachmentApi } from '@/api/system/attachment'
import type {
  ConfirmationConclusion,
  OrderConfirmationHistoryPage,
  OrderConfirmationLineVO,
  OrderConfirmationSummaryVO,
} from '@/types/sales/order'
import {
  ConfirmationConclusionEnum,
  ConfirmationDocumentStatusEnum,
  ConfirmationFlowEnum,
  ConfirmationSuggestionEnum,
} from '@/enums/sales/OrderConfirmationEnum'
import { SalesOrderStatusEnum } from '@/enums/sales/OrderEnum'
import { WorkSpecVersionStatus } from '@/enums/product/workSpec'
import { useUserStore } from '@/store/modules/user'

const props = defineProps<{ modelValue: boolean; orderId: number; orderNo?: string }>()
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'success', document?: ConfirmationDocument): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
const userStore = useUserStore()
const loading = ref(false)
const sending = ref(false)
const summary = ref<OrderConfirmationSummaryVO | null>(null)
const images = ref<OrderConfirmationImageLine[]>([])
const versions = ref<ConfirmationDocumentVersion[]>([])
const sentDocument = ref<ConfirmationDocument | null>(null)
const sentDocumentResult = ref<ConfirmationDocumentSendResult | null>(null)
const sendStatus = ref<ConfirmationDocumentSendStatus | null>(null)
const justSent = ref(false)
const previewVisible = ref(false)

const decisionVisible = ref(false)
const decisionSaving = ref(false)
const decisionLine = ref<OrderConfirmationLineVO | null>(null)
const decisionCanReuseHistory = computed(
  () => (decisionLine.value?.assessment.historyIds?.length ?? 0) > 0
)
const decisionForm = ref<{
  conclusion: ConfirmationConclusion | ''
  historyId: number | null
  reason: string
}>({ conclusion: '', historyId: null, reason: '' })
const historyOptions = ref<OrderConfirmationHistoryPage['records']>([])
const historyLoading = ref(false)

const canDecide = computed(() => userStore.hasPermission('sales:order:approve'))
const canWaive = computed(() => userStore.hasPermission('sales:order:confirmation:waive'))
const isReady = computed(() => {
  const flow = summary.value?.flow
  return flow === ConfirmationFlowEnum.READY.value || flow === ConfirmationFlowEnum.CUSTOMER_CONFIRMED.value
})
const linesReady = computed(
  () =>
    Boolean(summary.value?.lines?.length) &&
    summary.value!.lines.every(
      (line) =>
        line.flow === ConfirmationFlowEnum.READY.value ||
        line.flow === ConfirmationFlowEnum.CUSTOMER_CONFIRMED.value,
    ),
)
const latestSentVersion = computed<ConfirmationDocumentVersion | null>(() => {
  const sent = versions.value.filter((item) => Boolean(item.sentTime))
  if (sent.length) return sent.slice().sort((a, b) => b.versionNo - a.versionNo)[0]
  const latest = sendStatus.value?.latestSent
  if (!latest) return null
  return {
    id: latest.id,
    orderId: props.orderId,
    versionNo: latest.versionNo,
    sha256: '',
    createBy: '',
    createTime: '',
    sentTime: latest.sentTime,
    sentBy: latest.sentBy,
  }
})
const documentState = computed(() => {
  if (sendStatus.value?.state) return sendStatus.value.state
  return latestSentVersion.value
    ? ConfirmationDocumentStatusEnum.SENT.value
    : ConfirmationDocumentStatusEnum.UNSENT.value
})
const orderLocked = computed(() => {
  const status = sendStatus.value
  if (!status) return true
  return status.signed || status.orderStatus !== SalesOrderStatusEnum.REVIEWED.value
})
const canSend = computed(
  () =>
    !sending.value &&
    userStore.hasPermission('sales:order:edit') &&
    Boolean(sendStatus.value?.sendable) &&
    isReady.value &&
    linesReady.value && !orderLocked.value,
)
const showSendAction = computed(
  () =>
    Boolean(sendStatus.value) &&
    sendStatus.value!.orderStatus === SalesOrderStatusEnum.REVIEWED.value &&
    !sendStatus.value!.signed,
)
const nextVersionNo = computed(() => (latestSentVersion.value?.versionNo ?? 0) + 1)
const sendButtonLabel = computed(() => {
  if (documentState.value === ConfirmationDocumentStatusEnum.CHANGED.value) return '发送新版本'
  if (documentState.value === ConfirmationDocumentStatusEnum.SENT.value) return '重新发送'
  return '发送确认书'
})
const stateAlert = computed<{ type: 'success' | 'warning' | 'info'; title: string } | null>(() => {
  const state = documentState.value
  const latest = latestSentVersion.value
  if (state === ConfirmationDocumentStatusEnum.SIGNED.value)
    return {
      type: 'info',
      title: '客户已回签，确认书只读，不能重新发送；如需撤回或重签请另立任务。',
    }
  if (state === ConfirmationDocumentStatusEnum.CONFIRMED.value)
    return {
      type: 'info',
      title: '订单已确认，确认书只读，不能重新发送；如需撤回或重签请另立任务。',
    }
  if (state === ConfirmationDocumentStatusEnum.LOCKED.value)
    return {
      type: 'warning',
      title: '订单当前状态不允许发送确认书（已确认/生产中/已发货/已完成等），确认书只读。',
    }
  if (state === ConfirmationDocumentStatusEnum.CHANGED.value)
    return {
      type: 'warning',
      title: `当前内容与最新已发送版本 V${latest?.versionNo ?? '?'} 不一致；发送将生成新版本 V${nextVersionNo.value}，旧版本作废且不能再用于客户回签。`,
    }
  if (state === ConfirmationDocumentStatusEnum.SENT.value)
    return { type: 'success', title: `确认书 V${latest?.versionNo ?? '?'} 已发送，等待客户回签。` }
  if (isReady.value) return { type: 'success', title: '确认资料已齐套，可以发送确认书。' }
  return null
})
const showNotReadyAlert = computed(
  () =>
    !isReady.value &&
    (documentState.value === ConfirmationDocumentStatusEnum.UNSENT.value ||
      documentState.value === ConfirmationDocumentStatusEnum.SENT.value ||
      documentState.value === ConfirmationDocumentStatusEnum.CHANGED.value),
)
const latestSendRecord = computed(() => sendStatus.value?.sendRecords?.[0] ?? null)
const sentAlertType = computed<'success' | 'warning'>(() => {
  const result = sentDocumentResult.value
  return result?.resend && !result.versionCreated ? 'warning' : 'success'
})
const sentAlertTitle = computed(() => {
  const document = sentDocument.value
  if (!document) return ''
  const result = sentDocumentResult.value
  if (result?.resend && !result.versionCreated)
    return `确认书 V${document.versionNo} 已重新发送（内容未变化，未生成新版本）`
  if (result?.versionCreated && result.resend)
    return `确认书新版本 V${document.versionNo} 已发送，旧版本已作废，需客户重新回签`
  return `确认书 V${document.versionNo} 已发送`
})
const sendResultMessage = computed(() => {
  const result = sentDocumentResult.value
  if (!result) return ''
  if (result.versionCreated && result.resend)
    return `已发送新版本 V${result.versionNo}，旧版本作废，需客户重新回签`
  if (result.resend) return `已重新发送 V${result.versionNo}（内容未变化，未生成新版本）`
  return `已发送确认书 V${result.versionNo}`
})
const sourceFiles = computed(() => {
  const items = sentDocument.value?.snapshot?.items ?? []
  const files: Array<{
    attachmentId: number
    fileName: string
    sha256: string
    version?: string | null
    itemId: number
  }> = []
  for (const item of items) {
    const rows = item.confirmationImages?.length
      ? item.confirmationImages
      : item.image
        ? [item.image]
        : []
    for (const row of rows) {
      files.push({
        attachmentId: Number(row.attachmentId),
        fileName: 'fileName' in row ? String(row.fileName || '') : '',
        sha256: String(row.sha256 || ''),
        version: row.version,
        itemId: Number(item.itemId),
      })
    }
  }
  return files
})
function isPdfFile(file: { fileName?: string }) {
  return /\.pdf($|\?)/i.test(file.fileName || '')
}

function imageOf(itemId: number) {
  return images.value.find((line) => Number(line.itemId) === Number(itemId))
}

function imageVersionText(itemId: number) {
  const line = imageOf(itemId)
  if (!line) return '—'
  const status = line.versionStatus ? `（${WorkSpecVersionStatus.getLabel(line.versionStatus)}）` : ''
  return `规范 ${line.versionNo || '—'}${status}`
}

function canEditConclusion(row: OrderConfirmationLineVO) {
  return (
    !orderLocked.value &&
    canDecide.value &&
    row.flow === ConfirmationFlowEnum.UNDECIDED.value &&
    row.assessment.suggestion !== 'MANUAL_REVIEW'
  )
}

function displayTime(value?: string | null) {
  return value ? String(value).replace('T', ' ').slice(0, 19) : '—'
}

function openAttachment(attachmentId: number) {
  window.open(attachmentApi.downloadUrl(attachmentId), '_blank')
}

function reset() {
  loading.value = false
  sending.value = false
  summary.value = null
  images.value = []
  versions.value = []
  sentDocument.value = null
  sentDocumentResult.value = null
  sendStatus.value = null
  justSent.value = false
  previewVisible.value = false
  decisionVisible.value = false
  decisionLine.value = null
  historyOptions.value = []
}

async function loadSentDocument(documentId: number) {
  try {
    const result = await confirmationDocumentApi.detail(props.orderId, documentId)
    sentDocument.value = result?.data ?? null
  } catch (error) {
    console.warn('加载已发送确认书内容失败', error)
    sentDocument.value = null
  }
}

async function refresh() {
  if (!props.orderId) return
  loading.value = true
  try {
    const [summaryResult, imagesResult, versionsResult, statusResult] = await Promise.all([
      orderConfirmationApi.summary(props.orderId),
      customerReceiptApi.images(props.orderId).catch(() => ({ data: [] as OrderConfirmationImageLine[] })),
      confirmationDocumentApi
        .versions(props.orderId)
        .catch(() => ({ data: [] as ConfirmationDocumentVersion[] })),
      confirmationDocumentApi.status(props.orderId).catch((error) => {
        console.warn('读取确认书发送状态失败', error)
        return { data: null as ConfirmationDocumentSendStatus | null }
      }),
    ])
    summary.value = summaryResult?.data ?? null
    images.value = imagesResult?.data ?? []
    versions.value = Array.isArray(versionsResult?.data) ? versionsResult.data : []
    sendStatus.value = statusResult?.data ?? null
    if (!justSent.value) {
      if (latestSentVersion.value) await loadSentDocument(latestSentVersion.value.id)
      else sentDocument.value = null
    }
  } catch (error) {
    console.error('加载发送确认书数据失败', error)
    ElMessage.error('加载发送确认书数据失败')
  } finally {
    loading.value = false
  }
}

function openDecision(row: OrderConfirmationLineVO) {
  decisionLine.value = row
  const eligible = new Set(row.assessment.historyIds ?? [])
  const storedConclusion = row.record?.conclusion ?? ''
  const storedHistoryId = row.record?.historyId ?? null
  const conclusion =
    storedConclusion === 'REUSE_HISTORY' &&
    (!storedHistoryId || !eligible.has(storedHistoryId))
      ? ''
      : storedConclusion
  decisionForm.value = {
    conclusion,
    historyId: conclusion === 'REUSE_HISTORY' ? storedHistoryId : null,
    reason: row.record?.reason ?? '',
  }
  historyOptions.value = []
  decisionVisible.value = true
}

async function loadHistory() {
  if (!decisionLine.value || historyLoading.value) return
  historyLoading.value = true
  try {
    const result = await orderConfirmationApi.history(
      props.orderId,
      decisionLine.value.itemId,
      1,
      20,
    )
    const eligible = new Set(decisionLine.value.assessment.historyIds ?? [])
    historyOptions.value = (result?.data?.records ?? []).filter((history) =>
      eligible.has(history.record.id)
    )
  } catch (error) {
    console.error('加载历史确认基准失败', error)
    ElMessage.error('加载历史确认基准失败')
  } finally {
    historyLoading.value = false
  }
}

function historyLabel(history: OrderConfirmationHistoryPage['records'][number]) {
  const current = images.value.find(
    (line) => Number(line.itemId) === Number(decisionLine.value?.itemId)
  )
  const sameVersion =
    current != null && current.versionId != null && current.versionId === history.record.basis?.specVersionId
  const versionNo = history.specVersionNo || (sameVersion ? current.versionNo : null)
  const version = versionNo || (history.record.basis?.specVersionId ? '规范版本未取到' : '未关联规范版本')
  const statusCode = history.specVersionStatus || (sameVersion ? current.versionStatus : null)
  const status = statusCode ? `（${WorkSpecVersionStatus.getLabel(statusCode)}）` : ''
  const time = (history.record.operatedAt || '').replace('T', ' ').slice(0, 16)
  return `${version}${status} / ${time}${history.imageValid ? '' : '（图片已失效）'}`
}

async function submitDecision() {
  if (!decisionLine.value) return
  if (!decisionForm.value.conclusion) {
    ElMessage.warning('请选择结论')
    return
  }
  if (decisionForm.value.conclusion === 'REUSE_HISTORY' && !decisionForm.value.historyId) {
    ElMessage.warning('请选择历史基准')
    return
  }
  if (
    decisionForm.value.conclusion === 'REUSE_HISTORY' &&
    !decisionCanReuseHistory.value
  ) {
    ElMessage.warning('当前没有可沿用的同指纹历史，请改选“新出图”')
    return
  }
  if (decisionForm.value.conclusion === 'NO_CONFIRMATION' && !decisionForm.value.reason.trim()) {
    ElMessage.warning('无需确认必须填写原因')
    return
  }
  decisionSaving.value = true
  try {
    await orderConfirmationApi.decide(props.orderId, decisionLine.value.itemId, {
      conclusion: decisionForm.value.conclusion as ConfirmationConclusion,
      customerVersion: decisionLine.value.assessment.basis.customerVersion,
      changeDescription: decisionLine.value.assessment.basis.changeDescription,
      historyId:
        decisionForm.value.conclusion === 'REUSE_HISTORY' ? decisionForm.value.historyId : null,
      reason: decisionForm.value.reason,
      expectedRecordId: decisionLine.value.record?.id ?? 0,
    })
    ElMessage.success('确认结论已保存')
    decisionVisible.value = false
    await refresh()
  } catch (error) {
    console.error('保存确认结论失败', error)
    ElMessage.error('保存确认结论失败')
  } finally {
    decisionSaving.value = false
  }
}

async function waive(row: OrderConfirmationLineVO) {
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

async function send() {
  if (!canSend.value || sending.value) return
  const latest = latestSentVersion.value
  if (latest) {
    const changed = documentState.value === ConfirmationDocumentStatusEnum.CHANGED.value
    const message = changed
      ? `当前内容与已发送 V${latest.versionNo} 不一致，发送将生成新版本 V${latest.versionNo + 1}，旧版本 V${latest.versionNo} 作废且不能再用于客户回签。确定发送新版本？`
      : `将重新发送确认书 V${latest.versionNo}（内容未变化，不生成新版本），本次重发会新增审计记录。确定重新发送？`
    try {
      await ElMessageBox.confirm(message, changed ? '发送新版本' : '重新发送确认书', {
        confirmButtonText: changed ? '发送新版本' : '重新发送',
        cancelButtonText: '取消',
        type: 'warning',
      })
    } catch {
      return
    }
  }
  sending.value = true
  try {
    const result = await confirmationDocumentApi.send(props.orderId)
    const document = result?.data
    if (!document) throw new Error('发送结果为空')
    sentDocument.value = document
    sentDocumentResult.value = document
    justSent.value = true
    ElMessage.success(sendResultMessage.value)
    emit('success', document)
    const [versionsResult, statusResult] = await Promise.all([
      confirmationDocumentApi
        .versions(props.orderId)
        .catch(() => ({ data: [] as ConfirmationDocumentVersion[] })),
      confirmationDocumentApi.status(props.orderId).catch((error) => {
        console.warn('读取确认书发送状态失败', error)
        return { data: null as ConfirmationDocumentSendStatus | null }
      }),
    ])
    versions.value = Array.isArray(versionsResult?.data) ? versionsResult.data : []
    if (statusResult?.data) sendStatus.value = statusResult.data
  } catch (error) {
    console.error('发送确认书失败', error)
    ElMessage.error(error instanceof Error && error.message ? error.message : '发送确认书失败')
  } finally {
    sending.value = false
  }
}

async function printSourceFiles() {
  for (const file of sourceFiles.value) {
    const url = attachmentApi.downloadUrl(file.attachmentId)
    if (isPdfFile(file)) {
      window.open(url, '_blank')
      continue
    }
    const win = window.open('', '_blank')
    if (!win) continue
    win.document.write(
      `<!doctype html><html><body style="margin:0"><img src="${url}" style="display:block;max-width:100%;height:auto" /></body></html>`,
    )
    win.document.close()
    win.focus()
    win.onload = () => win.print()
  }
}

function downloadSourceFiles() {
  for (const file of sourceFiles.value) {
    const link = document.createElement('a')
    link.href = attachmentApi.downloadUrl(file.attachmentId)
    link.download = file.fileName || `确认图-${file.attachmentId}`
    link.style.display = 'none'
    document.body.appendChild(link)
    link.click()
    link.remove()
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      reset()
      refresh()
    }
  },
  { immediate: true },
)

defineExpose({
  refresh,
  send,
  openDecision,
  submitDecision,
  waive,
  loadHistory,
  printSourceFiles,
  downloadSourceFiles,
  sourceFiles,
  decisionForm,
  decisionLine,
  decisionVisible,
  decisionSaving,
  historyOptions,
  summary,
  images,
  versions,
  sentDocument,
  sentDocumentResult,
  sendStatus,
  justSent,
  documentState,
  orderLocked,
  sendResultMessage,
  latestSentVersion,
  latestSendRecord,
  stateAlert,
  canSend,
  showSendAction,
  sendButtonLabel,
  sending,
  loading,
  previewVisible,
})
</script>

<style scoped>
.send-confirm {
  min-height: 160px;
}
.send-alert {
  margin-bottom: 12px;
}
.send-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}
.latest-sent {
  margin-bottom: 10px;
  padding: 6px 10px;
  background: #f4f4f5;
  border-radius: 4px;
  color: #606266;
  font-size: 12px;
  line-height: 1.7;
}
.sent-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 20px;
  margin-bottom: 12px;
  color: #606266;
  font-size: 12px;
  overflow-wrap: anywhere;
}
.result-actions {
  display: flex;
  gap: 10px;
  margin-top: 12px;
}
.source-file-list {
  margin-top: 12px;
}
.source-file-row {
  display: flex;
  gap: 12px;
  padding: 4px 0;
  color: #606266;
}
.source-preview {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.source-preview-pdf {
  width: 100%;
  height: 70vh;
  border: 0;
}
.source-preview-image {
  display: block;
  max-width: 100%;
  height: auto;
}
.muted {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
</style>