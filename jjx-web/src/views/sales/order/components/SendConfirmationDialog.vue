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
      <template v-if="!sentDocument">
        <el-alert
          v-if="!isReady"
          class="send-alert"
          type="warning"
          :closable="false"
          show-icon
          title="所有明细确认结论齐套后才能发送确认书；缺结论可在本弹窗补录并保存。"
        />
        <el-alert
          v-else
          class="send-alert"
          type="success"
          :closable="false"
          show-icon
          title="确认资料已齐套，可以发送确认书。"
        />
        <div class="send-toolbar">
          <span class="muted">
            发送动作一次完成：生成新的确认书版本并记录发送时间/发送人；发送后客户回签只能基于最新已发送版本。
          </span>
          <el-button size="small" :loading="loading" @click="refresh">刷新</el-button>
        </div>
        <div v-if="latestSentVersion" class="latest-sent">
          当前最新已发送版本：V{{ latestSentVersion.versionNo }}（发送人
          {{ latestSentVersion.sentBy || '—' }}，发送时间 {{ displayTime(latestSentVersion.sentTime) }}）。
          重新发送且内容有变化时将生成新版本，旧版本不能再用于回签。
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
              <div>{{ row.record ? ConfirmationConclusionEnum.getLabel(row.record.conclusion) : '未录' }}</div>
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
                v-if="row.flow === ConfirmationFlowEnum.WAITING_APPROVAL.value && canWaive"
                link
                type="primary"
                @click="waive(row)"
              >
                批准无需确认
              </el-button>
              <span v-if="!canEditConclusion(row) && !(row.flow === ConfirmationFlowEnum.WAITING_APPROVAL.value && canWaive)" class="muted">
                {{ row.flow === ConfirmationFlowEnum.WAITING_DRAWING.value ? '待工程出图' : '—' }}
              </span>
            </template>
          </el-table-column>
        </el-table>
      </template>

      <template v-else>
        <el-alert
          class="send-alert"
          type="success"
          :closable="false"
          show-icon
          :title="`确认书 V${sentDocument.versionNo} 已发送`"
        />
        <div class="sent-meta">
          <span>发送时间：{{ displayTime(sentDocument.sentTime) }}</span>
          <span>发送人：{{ sentDocument.sentBy || sentDocument.createBy || '—' }}</span>
          <span>版本校验：{{ sentDocument.sha256 }}</span>
        </div>
        <div class="result-actions">
          <el-button type="primary" @click="previewVisible = true">预览</el-button>
          <el-button @click="handlePrint">打印</el-button>
          <el-button @click="handleExport">导出 PDF</el-button>
        </div>
      </template>
    </div>
    <template #footer>
      <template v-if="!sentDocument">
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :disabled="!canSend" :loading="sending" @click="send">
          发送确认书
        </el-button>
      </template>
      <template v-else>
        <el-button @click="visible = false">关闭</el-button>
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
          />
        </el-select>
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

  <el-dialog v-model="previewVisible" title="确认书预览" width="900px" append-to-body>
    <div v-if="sentDocument" class="send-confirm-print-area">
      <A4Canvas :padding-mm="15">
        <div class="frozen-company">
          <img
            v-if="sentDocument.snapshot.company.logo"
            :src="sentDocument.snapshot.company.logo"
            alt="公司标志"
          />
          <div>
            <strong>{{ sentDocument.snapshot.company.name }}</strong>
            <small>
              {{ sentDocument.snapshot.company.address }}
              {{ sentDocument.snapshot.company.phone }}
            </small>
          </div>
        </div>
        <h2>销售订单确认书 <small>V{{ sentDocument.versionNo }}</small></h2>
        <div class="print-info">
          <span>订单号：{{ printOrder.orderNo }}</span>
          <span>客户：{{ printOrder.customerName }}</span>
          <span>订单日期：{{ printOrder.orderDate }}</span>
          <span>交货日期：{{ printOrder.deliveryDate || '—' }}</span>
          <span>币种：{{ printOrder.currency || 'CNY' }}</span>
          <span>付款条件：{{ paymentTermsText }}</span>
          <span>联系人：{{ printOrder.contactPerson || '—' }}</span>
          <span>电话：{{ printOrder.contactPhone || '—' }}</span>
          <span class="wide">交货地址：{{ printOrder.deliveryAddress || '—' }}</span>
          <span class="wide">发送时间：{{ displayTime(sentDocument.sentTime) }}</span>
        </div>
        <table class="print-items">
          <thead>
            <tr>
              <th>序号</th>
              <th>产品 / 规格</th>
              <th>客户版本</th>
              <th>数量</th>
              <th>单价</th>
              <th>金额</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, index) in sentDocument.snapshot.items" :key="item.itemId">
              <td>{{ index + 1 }}</td>
              <td>{{ item.productCode }} {{ item.productName }}<br />{{ item.specification }}</td>
              <td>{{ item.customerVersion }}</td>
              <td>{{ item.quantity }} {{ item.unit }}</td>
              <td>{{ moneyPair(item.unitPrice, printOrder.currency, printOrder.exchangeRate) }}</td>
              <td>{{ moneyPair(item.amount, printOrder.currency, printOrder.exchangeRate) }}</td>
            </tr>
          </tbody>
        </table>
        <div class="print-total">
          <div>总数量：{{ printOrder.totalQuantity }}</div>
          <div>
            折扣前总金额：{{ moneyPair(printOrder.totalAmount, printOrder.currency, printOrder.exchangeRate) }}
          </div>
          <div>
            最终金额：{{ moneyPair(printOrder.finalAmount, printOrder.currency, printOrder.exchangeRate) }}
          </div>
        </div>
        <div
          v-for="item in sentDocument.snapshot.items"
          :key="`image-${item.itemId}`"
          class="print-confirmation"
        >
          <strong>{{ item.productCode }} · {{ ConfirmationConclusionEnum.getLabel(item.conclusion) }}</strong>
          <span>规范 {{ item.specVersionNo }} · 明细 #{{ item.itemId }}</span>
          <span v-if="item.historyRecordId">沿用历史 #{{ item.historyRecordId }}</span>
          <div v-if="item.confirmationImages?.length" class="frozen-image">
            <div
              v-for="image in item.confirmationImages"
              :key="`${image.attachmentId}-${image.sha256}`"
            >
              <img :src="attachmentApi.downloadUrl(image.attachmentId)" alt="订单确认图" />
              <small>
                {{ image.fileName || `确认图 #${image.attachmentId}` }} · 文件版本
                {{ image.version || '—' }} · SHA-256 {{ image.sha256 }}
              </small>
            </div>
          </div>
          <div v-else-if="item.image" class="frozen-image">
            <img :src="attachmentApi.downloadUrl(item.image.attachmentId)" alt="订单确认图" />
            <small>
              图片 #{{ item.image.attachmentId }} · 文件版本 {{ item.image.version }} · SHA-256
              {{ item.image.sha256 }}
            </small>
          </div>
          <span v-else-if="item.conclusion === 'NO_CONFIRMATION'">经批准无需确认图</span>
          <span v-else class="muted">未冻结确认图</span>
        </div>
        <div class="signatures">
          <span>销售方签章：________________</span>
          <span>客户确认签字：________________</span>
        </div>
        <div class="frozen-note">
          确认书版本 V{{ sentDocument.versionNo }} · 发送于 {{ displayTime(sentDocument.sentTime) }} ·
          校验 {{ sentDocument.sha256 }}
        </div>
      </A4Canvas>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderConfirmationApi } from '@/api/sales/orderConfirmation'
import {
  customerReceiptApi,
  type OrderConfirmationImageLine,
} from '@/api/sales/customerReceipt'
import {
  confirmationDocumentApi,
  type ConfirmationDocument,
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
  ConfirmationFlowEnum,
  ConfirmationSuggestionEnum,
} from '@/enums/sales/OrderConfirmationEnum'
import { WorkSpecVersionStatus } from '@/enums/product/workSpec'
import { useUserStore } from '@/store/modules/user'
import A4Canvas from '@/components/A4Canvas/index.vue'
import { moneyPair } from '../composables/useOrderForm'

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
const previewVisible = ref(false)

const decisionVisible = ref(false)
const decisionSaving = ref(false)
const decisionLine = ref<OrderConfirmationLineVO | null>(null)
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
const canSend = computed(
  () =>
    !sending.value &&
    userStore.hasPermission('sales:order:edit') &&
    isReady.value &&
    linesReady.value,
)
const latestSentVersion = computed(() => {
  const sent = versions.value.filter((item) => Boolean(item.sentTime))
  if (!sent.length) return null
  return sent.slice().sort((a, b) => b.versionNo - a.versionNo)[0]
})
const printOrder = computed<Record<string, any>>(() => sentDocument.value?.snapshot?.order ?? {})
const paymentTermsText = computed(() => {
  const labels: Record<string, string> = {
    prepaid: '预付',
    cod: '货到付款',
    net30: '月结30天',
    net60: '月结60天',
  }
  const value = String(printOrder.value.paymentTerms || '')
  return labels[value] || value || '—'
})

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
  previewVisible.value = false
  decisionVisible.value = false
  decisionLine.value = null
  historyOptions.value = []
}

async function refresh() {
  if (!props.orderId) return
  loading.value = true
  try {
    const [summaryResult, imagesResult, versionsResult] = await Promise.all([
      orderConfirmationApi.summary(props.orderId),
      customerReceiptApi.images(props.orderId).catch(() => ({ data: [] as OrderConfirmationImageLine[] })),
      confirmationDocumentApi
        .versions(props.orderId)
        .catch(() => ({ data: [] as ConfirmationDocumentVersion[] })),
    ])
    summary.value = summaryResult?.data ?? null
    images.value = imagesResult?.data ?? []
    versions.value = Array.isArray(versionsResult?.data) ? versionsResult.data : []
  } catch (error) {
    console.error('加载发送确认书数据失败', error)
    ElMessage.error('加载发送确认书数据失败')
  } finally {
    loading.value = false
  }
}

function openDecision(row: OrderConfirmationLineVO) {
  decisionLine.value = row
  decisionForm.value = {
    conclusion: row.record?.conclusion ?? '',
    historyId: row.record?.historyId ?? null,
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
    historyOptions.value = result?.data?.records ?? []
  } catch (error) {
    console.error('加载历史确认基准失败', error)
    ElMessage.error('加载历史确认基准失败')
  } finally {
    historyLoading.value = false
  }
}

function historyLabel(history: OrderConfirmationHistoryPage['records'][number]) {
  const version = history.record.basis?.customerVersion || '无版本'
  const time = (history.record.operatedAt || '').replace('T', ' ').slice(0, 16)
  return `${version} / ${time}${history.imageValid ? '' : '（图片已失效）'}`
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
  sending.value = true
  try {
    const result = await confirmationDocumentApi.send(props.orderId)
    const document = result?.data
    if (!document) throw new Error('发送结果为空')
    sentDocument.value = document
    ElMessage.success(`确认书 V${document.versionNo} 已发送`)
    emit('success', document)
    const versionsResult = await confirmationDocumentApi
      .versions(props.orderId)
      .catch(() => ({ data: [] as ConfirmationDocumentVersion[] }))
    versions.value = Array.isArray(versionsResult?.data) ? versionsResult.data : []
  } catch (error) {
    console.error('发送确认书失败', error)
    ElMessage.error('发送确认书失败')
  } finally {
    sending.value = false
  }
}

async function handlePrint() {
  if (!sentDocument.value) return
  previewVisible.value = true
  await nextTick()
  document.body.classList.add('send-confirm-printing')
  try {
    window.print()
  } finally {
    document.body.classList.remove('send-confirm-printing')
  }
}

async function handleExport() {
  if (!sentDocument.value) return
  await handlePrint()
  ElMessage.info('请在打印窗口选择“另存为 PDF”完成导出')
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
  handlePrint,
  handleExport,
  decisionForm,
  decisionLine,
  decisionVisible,
  decisionSaving,
  historyOptions,
  summary,
  images,
  versions,
  sentDocument,
  latestSentVersion,
  canSend,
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
}
.muted {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
.print-document {
  margin-top: 12px;
}
.frozen-company {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 12px;
  text-align: center;
}
.frozen-company img {
  max-height: 45px;
  max-width: 100px;
}
.frozen-company strong {
  display: block;
  font-size: 21px;
}
.frozen-company small {
  display: block;
  color: #777;
}
h2 {
  text-align: center;
  font-size: 18px;
  margin: 18px 0;
}
h2 small {
  font-size: 12px;
}
.print-info {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 5px 16px;
  font-size: 11px;
  margin-bottom: 15px;
}
.print-info .wide {
  grid-column: 1 / -1;
}
.print-items {
  width: 100%;
  border-collapse: collapse;
  font-size: 11px;
}
.print-items th,
.print-items td {
  border: 1px solid #ddd;
  padding: 5px;
  text-align: left;
}
.print-items th {
  background: #2b5aa7;
  color: white;
}
.print-total {
  text-align: right;
  margin: 12px 0;
}
.print-confirmation {
  border-top: 1px solid #ddd;
  padding: 10px 0;
  display: grid;
  gap: 3px;
  break-inside: avoid;
}
.frozen-image img {
  display: block;
  max-width: 100%;
  max-height: 400px;
  object-fit: contain;
}
.frozen-image small {
  display: block;
  overflow-wrap: anywhere;
  color: #777;
}
.signatures {
  display: flex;
  justify-content: space-between;
  margin-top: 30px;
}
.frozen-note {
  color: #999;
  font-size: 9px;
  margin-top: 20px;
  overflow-wrap: anywhere;
}
</style>

<style>
@media print {
  body.send-confirm-printing * {
    visibility: hidden !important;
  }
  body.send-confirm-printing .send-confirm-print-area,
  body.send-confirm-printing .send-confirm-print-area * {
    visibility: visible !important;
  }
  body.send-confirm-printing .send-confirm-print-area {
    position: absolute;
    left: 0;
    top: 0;
    width: 210mm;
  }
  body.send-confirm-printing .send-confirm-print-area .print-items thead {
    display: table-header-group;
  }
  body.send-confirm-printing .send-confirm-print-area .print-items tr {
    break-inside: avoid;
  }
}
</style>
