<template>
  <div class="confirmation-workbench" v-loading="loading">
    <div class="workbench-head no-print">
      <div>
        <el-button @click="router.back()">返回订单</el-button>
        <strong>确认书工作台 · {{ order?.orderNo || '' }}</strong>
      </div>
      <div class="head-actions">
        <el-button @click="refresh">刷新</el-button>
        <el-button type="primary" :disabled="!canGenerate" :loading="generating" @click="generate">
          生成确认书版本
        </el-button>
        <el-button :disabled="!selectedDocument" @click="handlePrint">预览打印当前版本</el-button>
      </div>
    </div>

    <div class="workbench-body no-print">
      <el-card shadow="never">
        <template #header>
          <div class="section-title">
            <span>订单与确认状态</span>
            <el-tag v-if="summary" :type="ConfirmationFlowEnum.getTagProps(summary.flow).type">
              {{ ConfirmationFlowEnum.getLabel(summary.flow) }}
            </el-tag>
          </div>
        </template>
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="订单号">{{ order?.orderNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="客户">{{ order?.customerName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="订单状态">
            {{ order ? SalesOrderStatusEnum.getLabel(order.orderStatus) : '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="订单日期">{{ order?.orderDate || '—' }}</el-descriptions-item>
          <el-descriptions-item label="交货日期">{{ order?.deliveryDate || '—' }}</el-descriptions-item>
          <el-descriptions-item label="负责人">{{ order?.salesManagerName || '—' }}</el-descriptions-item>
        </el-descriptions>
        <el-alert
          v-if="summary && !canGenerate && summary.flow !== ConfirmationFlowEnum.READY.value && summary.flow !== ConfirmationFlowEnum.CUSTOMER_CONFIRMED.value"
          type="warning" :closable="false" class="hint"
          title="所有明细确认资料齐套后，才能生成可打印的确认书版本。"
        />
      </el-card>

      <el-card shadow="never">
        <template #header><strong>逐明细确认与工程任务</strong></template>
        <el-table :data="pagedLines" border size="small" row-key="itemId">
          <el-table-column label="产品 / 明细" min-width="150">
            <template #default="{ row }">{{ row.productCode }} {{ row.productName }}<div class="muted">#{{ row.itemId }}</div></template>
          </el-table-column>
          <el-table-column label="系统建议" min-width="135">
            <template #default="{ row }">
              <el-tag :type="ConfirmationSuggestionEnum.getTagProps(row.assessment.suggestion).type">
                {{ ConfirmationSuggestionEnum.getLabel(row.assessment.suggestion) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="最终结论" min-width="150">
            <template #default="{ row }">
              {{ row.record ? ConfirmationConclusionEnum.getLabel(row.record.conclusion) : '未决' }}
              <el-button
                v-if="canDecide && order?.orderStatus === SalesOrderStatusEnum.REVIEWED.value && (!row.record || row.flow === ConfirmationFlowEnum.UNDECIDED.value)"
                link
                type="primary"
                @click="openDecision(row)"
                >补录结论</el-button
              >
            </template>
          </el-table-column>
          <el-table-column label="客户版本 / 变化项" min-width="180">
            <template #default="{ row }">
              {{ row.assessment.basis.customerVersion || '—' }}
              <div class="muted">{{ row.assessment.basis.changeDescription || '无变化说明' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="历史与确认图" min-width="170">
            <template #default="{ row }">
              <div v-if="row.record?.historyId">历史 #{{ row.record.historyId }}</div>
              <el-button v-if="imageId(row)" link type="primary" @click="openImage(imageId(row)!)">
                查看确认图 #{{ imageId(row) }}
              </el-button>
              <span v-else class="muted">暂无订单确认图</span>
              <el-button link @click="openHistory(row.itemId)">历史版本</el-button>
            </template>
          </el-table-column>
          <el-table-column label="齐套 / 出图任务" min-width="180">
            <template #default="{ row }">
              <el-tag :type="ConfirmationFlowEnum.getTagProps(row.flow).type">
                {{ ConfirmationFlowEnum.getLabel(row.flow) }}
              </el-tag>
              <div v-if="taskFor(row.itemId)" class="task-line">
                任务 #{{ taskFor(row.itemId)?.id }} · {{ taskLabel(row.itemId) }}
              </div>
              <el-button v-if="taskFor(row.itemId)" link type="primary" @click="openTask(taskFor(row.itemId)!.id)">查看/处理</el-button>
              <el-button v-else-if="row.flow === ConfirmationFlowEnum.WAITING_DRAWING.value && canInitiate" link type="primary" @click="initiate(row.itemId)">发起出图</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination v-if="(summary?.lines.length || 0) > pageSize" class="pager"
          v-model:current-page="page" :page-size="pageSize" :total="summary?.lines.length || 0"
          layout="prev, pager, next, total" />
      </el-card>

      <el-card shadow="never">
        <template #header><strong>不可覆盖的确认书版本</strong></template>
        <div class="version-select">
          <el-select v-model="selectedId" placeholder="选择已生成版本" clearable @change="loadSelected">
            <el-option v-for="version in versions" :key="version.id" :value="version.id"
              :label="`V${version.versionNo} · ${version.createTime} · ${version.createBy}`" />
          </el-select>
          <span class="muted">打印只读取所选版本的冻结订单、图片与公司抬头。</span>
        </div>
      </el-card>

      <el-card shadow="never">
        <template #header><strong>客户回签与版本追溯</strong></template>
        <div v-if="canConfirm" class="receipt-form">
          <el-alert title="客户回签必须对应当前最新确认书版本；登记成功后订单才进入已确认。" type="info" :closable="false" />
          <ConfirmMethodSelect v-model="confirmMethod" />
          <el-input v-model="confirmedBy" placeholder="客户确认人" maxlength="100" />
          <el-date-picker v-model="confirmedAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="客户确认时间" />
          <el-input v-model="receiptRemark" type="textarea" placeholder="备注" maxlength="1000" />
          <AttachmentUploader :key="selectedId ?? 0" biz-type="sales_order_confirmation_document"
            :biz-id="selectedId" :multiple="false" :accept="['.pdf', '.png', '.jpg', '.jpeg']"
            button-text="上传客户回签件" @success="onReceiptUploaded" />
          <span v-if="receiptAttachmentId" class="muted">已上传回签件 #{{ receiptAttachmentId }}</span>
          <el-button type="primary" :loading="confirming" :disabled="!receiptAttachmentId" @click="confirmReceipt">
            登记客户确认
          </el-button>
        </div>
        <el-empty v-else-if="!receipts.length" description="暂无客户回签记录" />
        <el-table v-if="receipts.length" :data="receipts" border size="small" style="margin-top: 12px">
          <el-table-column label="确认书版本" width="110"><template #default="{ row }">
            <el-button link type="primary" @click="selectReceiptVersion(row.documentId)">V{{ row.versionNo }} · 重打</el-button>
          </template></el-table-column>
          <el-table-column prop="confirmedBy" label="客户确认人" min-width="110" />
          <el-table-column prop="confirmMethod" label="确认方式" min-width="140" />
          <el-table-column prop="confirmedAt" label="确认时间" min-width="160" />
          <el-table-column label="回签件" width="110"><template #default="{ row }">
            <el-button link type="primary" @click="openImage(row.attachmentId)">查看 #{{ row.attachmentId }}</el-button>
          </template></el-table-column>
          <el-table-column prop="remark" label="备注" min-width="150" />
        </el-table>
      </el-card>
    </div>

    <A4Canvas v-if="selectedDocument" :padding-mm="15" class="print-document">
      <div class="frozen-company">
        <img v-if="selectedDocument.snapshot.company.logo" :src="selectedDocument.snapshot.company.logo" alt="公司标志" />
        <div>
          <strong>{{ selectedDocument.snapshot.company.name }}</strong>
          <small>{{ selectedDocument.snapshot.company.address }} {{ selectedDocument.snapshot.company.phone }}</small>
        </div>
      </div>
      <h2>销售订单确认书 <small>V{{ selectedDocument.versionNo }}</small></h2>
      <div class="print-info">
        <span>订单号：{{ printOrder.orderNo }}</span><span>客户：{{ printOrder.customerName }}</span>
        <span>订单日期：{{ printOrder.orderDate }}</span><span>交货日期：{{ printOrder.deliveryDate || '—' }}</span>
        <span>币种：{{ printOrder.currency || 'CNY' }}</span><span>付款条件：{{ paymentTermsText }}</span>
        <span>联系人：{{ printOrder.contactPerson || '—' }}</span><span>电话：{{ printOrder.contactPhone || '—' }}</span>
        <span class="wide">交货地址：{{ printOrder.deliveryAddress || '—' }}</span>
      </div>
      <table class="print-items">
        <thead><tr><th>序号</th><th>产品 / 规格</th><th>客户版本</th><th>数量</th><th>单价</th><th>金额</th></tr></thead>
        <tbody>
          <tr v-for="(item, index) in selectedDocument.snapshot.items" :key="item.itemId">
            <td>{{ index + 1 }}</td><td>{{ item.productCode }} {{ item.productName }}<br />{{ item.specification }}</td>
            <td>{{ item.customerVersion }}</td><td>{{ item.quantity }} {{ item.unit }}</td>
            <td>{{ moneyPair(item.unitPrice, printOrder.currency, printOrder.exchangeRate) }}</td>
            <td>{{ moneyPair(item.amount, printOrder.currency, printOrder.exchangeRate) }}</td>
          </tr>
        </tbody>
      </table>
      <div class="print-total">
        <div>总数量：{{ printOrder.totalQuantity }}</div>
        <div>折扣前总金额：{{ moneyPair(printOrder.totalAmount, printOrder.currency, printOrder.exchangeRate) }}</div>
        <div>最终金额：{{ moneyPair(printOrder.finalAmount, printOrder.currency, printOrder.exchangeRate) }}</div>
      </div>
      <div v-for="item in selectedDocument.snapshot.items" :key="`image-${item.itemId}`" class="print-confirmation">
        <strong>{{ item.productCode }} · {{ ConfirmationConclusionEnum.getLabel(item.conclusion) }}</strong>
        <span>规范 {{ item.specVersionNo }} · 明细 #{{ item.itemId }}</span>
        <span v-if="item.historyRecordId">沿用历史 #{{ item.historyRecordId }}</span>
        <div v-if="item.image" class="frozen-image">
          <img :src="attachmentApi.downloadUrl(item.image.attachmentId)" alt="订单确认图" />
          <small>图片 #{{ item.image.attachmentId }} · 文件版本 {{ item.image.version }} · SHA-256 {{ item.image.sha256 }}</small>
        </div>
        <span v-else>经批准无需确认图</span>
      </div>
      <div class="signatures"><span>销售方签章：________________</span><span>客户确认签字：________________</span></div>
      <div class="frozen-note">确认书版本 V{{ selectedDocument.versionNo }} · 生成于 {{ selectedDocument.createTime }} · 校验 {{ selectedDocument.sha256 }}</div>
    </A4Canvas>

    <el-dialog v-model="decisionVisible" title="补录确认结论" width="520px" class="no-print">
      <el-form label-width="90px">
        <el-form-item label="明细">
          {{ decisionLine?.productCode }} {{ decisionLine?.productName }} #{{ decisionLine?.itemId }}
        </el-form-item>
        <el-form-item label="结论" required>
          <el-select v-model="decisionForm.conclusion" placeholder="请选择结论" style="width: 100%">
            <el-option
              v-for="option in ConfirmationConclusionEnum.items"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item v-if="decisionForm.conclusion === 'REUSE_HISTORY'" label="历史记录ID">
          <el-input v-model.number="decisionForm.historyId" placeholder="填写可沿用的历史确认记录ID" />
        </el-form-item>
        <el-form-item label="原因/依据">
          <el-input v-model="decisionForm.reason" type="textarea" :rows="3" maxlength="1000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="decisionVisible = false">取消</el-button>
        <el-button type="primary" :loading="decisionSaving" @click="submitDecision">保存结论</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="historyVisible" title="历史确认版本" width="720px" class="no-print">
      <el-table :data="historyRows" border size="small">
        <el-table-column label="记录" prop="record.id" width="90" />
        <el-table-column label="客户版本" prop="record.basis.customerVersion" width="120" />
        <el-table-column label="确认时间" prop="record.operatedAt" min-width="190" />
        <el-table-column label="图片有效" width="100"><template #default="{ row }">{{ row.imageValid ? '有效' : '失效' }}</template></el-table-column>
      </el-table>
      <el-button :disabled="!historyHasMore" @click="loadHistory(historyPage + 1)">加载更多</el-button>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderApi } from '@/api/sales/order'
import { orderConfirmationApi } from '@/api/sales/orderConfirmation'
import { workItemApi } from '@/api/engineering/workItem'
import { confirmationDocumentApi, type ConfirmationDocument, type ConfirmationDocumentVersion } from '@/api/sales/confirmationDocument'
import { customerReceiptApi, type CustomerReceipt } from '@/api/sales/customerReceipt'
import { attachmentApi } from '@/api/system/attachment'
import type { SalesOrderVO, OrderConfirmationSummaryVO, OrderConfirmationLineVO, OrderConfirmationHistoryPage } from '@/types/sales/order'
import type { WorkItemVO } from '@/types/engineering/workItem'
import { ConfirmationConclusionEnum, ConfirmationFlowEnum, ConfirmationSuggestionEnum } from '@/enums/sales/OrderConfirmationEnum'
import { WorkItemStatusEnum } from '@/enums/engineering/WorkItemEnum'
import { SalesOrderStatusEnum } from '@/enums/sales/OrderEnum'
import { useUserStore } from '@/store/modules/user'
import A4Canvas from '@/components/A4Canvas/index.vue'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import ConfirmMethodSelect from '@/components/ConfirmMethodSelect.vue'
import { moneyPair, useOrderForm } from './composables/useOrderForm'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const { paymentTermsOptions } = useOrderForm()
const orderId = Number(route.params.orderId)
const order = ref<SalesOrderVO | null>(null)
const summary = ref<OrderConfirmationSummaryVO | null>(null)
const tasks = ref<WorkItemVO[]>([])
const versions = ref<ConfirmationDocumentVersion[]>([])
const receipts = ref<CustomerReceipt[]>([])
const confirmMethod = ref('')
const confirmedBy = ref('')
const confirmedAt = ref('')
const receiptRemark = ref('')
const receiptAttachmentId = ref<number | null>(null)
const receiptDocumentId = ref<number | null>(null)
const confirming = ref(false)
const selectedDocument = ref<ConfirmationDocument | null>(null)
const selectedId = ref<number | null>(null)
const loading = ref(false)
const generating = ref(false)
const page = ref(1)
const pageSize = 10
const pagedLines = computed(() => summary.value?.lines.slice((page.value - 1) * pageSize, page.value * pageSize) ?? [])
const printOrder = computed<Record<string, any>>(() => selectedDocument.value?.snapshot.order ?? {})
const paymentTermsText = computed(() => paymentTermsOptions.value.find(option => option.value === printOrder.value.paymentTerms)?.label || printOrder.value.paymentTerms || '—')
const allowedStatuses = new Set<number>([
  SalesOrderStatusEnum.REVIEWED.value, SalesOrderStatusEnum.CONFIRMED.value,
  SalesOrderStatusEnum.PRODUCING.value, SalesOrderStatusEnum.SHIPPED.value,
  SalesOrderStatusEnum.COMPLETED.value,
])
const canGenerate = computed(() => userStore.hasPermission('sales:order:edit')
  && !!order.value && allowedStatuses.has(order.value.orderStatus)
  && (summary.value?.flow === ConfirmationFlowEnum.READY.value
    || summary.value?.flow === ConfirmationFlowEnum.CUSTOMER_CONFIRMED.value))
const canInitiate = computed(() => userStore.hasPermission('sales:order:approve')
  || userStore.hasPermission('engineering:work-item:edit'))
const canDecide = computed(() => userStore.hasPermission('sales:order:approve'))
const decisionVisible = ref(false)
const decisionSaving = ref(false)
const decisionLine = ref<OrderConfirmationLineVO | null>(null)
const decisionForm = ref<{ conclusion: string; historyId: number | null; reason: string }>({
  conclusion: '',
  historyId: null,
  reason: '',
})
const canConfirm = computed(() => userStore.hasPermission('sales:order:confirmation:receipt:edit')
  && order.value?.orderStatus === SalesOrderStatusEnum.REVIEWED.value
  && selectedId.value != null && selectedId.value === versions.value[0]?.id
  && selectedDocument.value?.id === selectedId.value
  && summary.value?.flow === ConfirmationFlowEnum.READY.value)

function taskFor(itemId: number) { return tasks.value.find(task => task.orderItemId === itemId) }
function taskLabel(itemId: number) {
  const task = taskFor(itemId)
  return task ? WorkItemStatusEnum.getLabel(task.status) : '—'
}
function imageId(line: OrderConfirmationLineVO): number | null {
  const id = line.record?.image?.attachmentId
  return typeof id === 'number' ? id : null
}
function openImage(id: number) { window.open(attachmentApi.downloadUrl(id), '_blank') }
async function selectReceiptVersion(documentId: number) {
  selectedId.value = documentId
  await loadSelected()
  if (selectedDocument.value) { await nextTick(); handlePrint() }
}
function handlePrint() { if (selectedDocument.value) window.print() }
function openTask(id: number) { router.push({ path: '/engineering/work-item', query: { taskId: id } }) }

function openDecision(row: OrderConfirmationLineVO) {
  decisionLine.value = row
  decisionForm.value = { conclusion: '', historyId: null, reason: '' }
  decisionVisible.value = true
}

async function submitDecision() {
  if (!decisionLine.value || !decisionForm.value.conclusion) {
    ElMessage.warning('请选择结论')
    return
  }
  if (decisionForm.value.conclusion === 'REUSE_HISTORY' && !decisionForm.value.historyId) {
    ElMessage.warning('请填写历史记录ID')
    return
  }
  decisionSaving.value = true
  try {
    await orderConfirmationApi.decide(orderId, decisionLine.value.itemId, {
      conclusion: decisionForm.value.conclusion as any,
      customerVersion: decisionLine.value.assessment.basis.customerVersion,
      changeDescription: decisionLine.value.assessment.basis.changeDescription,
      historyId: decisionForm.value.conclusion === 'REUSE_HISTORY' ? decisionForm.value.historyId : null,
      reason: decisionForm.value.reason,
      expectedRecordId: decisionLine.value.record?.id ?? 0,
    })
    ElMessage.success('确认结论已补录')
    decisionVisible.value = false
    await refresh()
  } catch (error) {
    console.error('补录确认结论失败', error)
    ElMessage.error('补录确认结论失败')
  } finally {
    decisionSaving.value = false
  }
}

async function refresh() {
  if (!Number.isInteger(orderId) || orderId <= 0) { ElMessage.error('订单ID无效'); return }
  loading.value = true
  try {
    const [orderResult, summaryResult, versionsResult, receiptsResult] = await Promise.all([
      orderApi.getOrder(orderId), orderConfirmationApi.summary(orderId),
      confirmationDocumentApi.versions(orderId), customerReceiptApi.list(orderId),
    ])
    order.value = orderResult.data ?? null
    summary.value = summaryResult.data ?? null
    versions.value = versionsResult.data ?? []
    receipts.value = receiptsResult.data ?? []
    try {
      tasks.value = (await workItemApi.page({ orderId, type: 'DRAWING', pageNum: 1, pageSize: 100 })).data?.records ?? []
    } catch (error) {
      console.warn('当前账号无法读取工程出图任务', error)
      tasks.value = []
    }
    if (page.value > Math.ceil((summary.value?.lines.length || 1) / pageSize)) page.value = 1
    if (!selectedId.value && versions.value.length) selectedId.value = versions.value[0].id
    if (selectedId.value) await loadSelected()
  } catch (error) {
    console.error('加载确认书工作台失败', error)
    ElMessage.error('加载确认书工作台失败')
  } finally { loading.value = false }
}

async function loadSelected() {
  selectedDocument.value = null
  receiptAttachmentId.value = null
  receiptDocumentId.value = null
  if (!selectedId.value) return
  try { selectedDocument.value = (await confirmationDocumentApi.detail(orderId, selectedId.value)).data ?? null }
  catch (error) { console.error('读取确认书版本失败', error); ElMessage.error('读取确认书版本失败') }
}

function onReceiptUploaded(id: number) {
  receiptAttachmentId.value = id
  receiptDocumentId.value = selectedId.value
}

async function confirmReceipt() {
  if (!canConfirm.value || !selectedId.value || !receiptAttachmentId.value
    || receiptDocumentId.value !== selectedId.value) return
  if (!confirmMethod.value.trim() || !confirmedBy.value.trim() || !confirmedAt.value) {
    ElMessage.warning('请填写客户确认方式、确认人和时间')
    return
  }
  confirming.value = true
  try {
    await customerReceiptApi.confirm(orderId, {
      documentId: selectedId.value,
      confirmMethod: confirmMethod.value.trim(),
      confirmedBy: confirmedBy.value.trim(),
      confirmedAt: confirmedAt.value,
      remark: receiptRemark.value.trim(),
      attachmentId: receiptAttachmentId.value,
    })
    ElMessage.success('客户回签已登记，订单已确认')
    await refresh()
  } catch (error) {
    console.error('登记客户回签失败', error)
    ElMessage.error('登记客户回签失败')
  } finally { confirming.value = false }
}

async function generate() {
  if (!canGenerate.value) return
  try {
    await ElMessageBox.confirm('将当前订单、逐明细结论、图片和公司抬头冻结为新版本？旧版本不会覆盖。', '生成确认书版本', { type: 'warning' })
    generating.value = true
    const result = await confirmationDocumentApi.generate(orderId)
    const document = result.data
    if (!document) throw new Error('生成结果为空')
    selectedId.value = document.id
    selectedDocument.value = document
    receiptAttachmentId.value = null
    receiptDocumentId.value = null
    versions.value = (await confirmationDocumentApi.versions(orderId)).data ?? []
    ElMessage.success(`已生成确认书 V${document.versionNo}`)
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') { console.error('生成确认书失败', error); ElMessage.error('生成确认书失败') }
  } finally { generating.value = false }
}

async function initiate(itemId: number) {
  try { await workItemApi.initiate(orderId, itemId); ElMessage.success('已发起工程出图任务'); await refresh() }
  catch (error) { console.error('发起工程出图失败', error); ElMessage.error('发起工程出图失败') }
}

const historyVisible = ref(false)
const historyItemId = ref(0)
const historyRows = ref<OrderConfirmationHistoryPage['records']>([])
const historyPage = ref(0)
const historyHasMore = ref(false)
async function loadHistory(nextPage: number) {
  const result = await orderConfirmationApi.history(orderId, historyItemId.value, nextPage, 20)
  historyRows.value = nextPage === 1 ? result.data?.records ?? [] : [...historyRows.value, ...(result.data?.records ?? [])]
  historyPage.value = nextPage
  historyHasMore.value = result.data?.hasMore ?? false
}
async function openHistory(itemId: number) {
  historyItemId.value = itemId
  historyRows.value = []
  historyVisible.value = true
  try { await loadHistory(1) } catch (error) { console.error('加载历史确认失败', error); ElMessage.error('加载历史确认失败') }
}

onMounted(refresh)
</script>

<style scoped>
.confirmation-workbench { min-height: 100vh; padding: 20px; background: #f2f4f7; }
.workbench-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; gap: 12px; }
.workbench-head > div, .head-actions, .section-title, .version-select { display: flex; align-items: center; gap: 12px; }
.workbench-body { display: grid; gap: 16px; max-width: 1600px; margin: 0 auto 20px; }
.section-title { justify-content: space-between; }
.hint, .pager { margin-top: 12px; }
.muted, .task-line { color: #909399; font-size: 12px; }
.version-select .el-select { width: 340px; }
.print-document { margin-top: 20px; }
.frozen-company { display: flex; justify-content: center; align-items: center; gap: 12px; text-align: center; }
.frozen-company img { max-height: 45px; max-width: 100px; }
.frozen-company strong { display: block; font-size: 21px; }
.frozen-company small { display: block; color: #777; }
h2 { text-align: center; font-size: 18px; margin: 18px 0; }
h2 small { font-size: 12px; }
.print-info { display: grid; grid-template-columns: 1fr 1fr; gap: 5px 16px; font-size: 11px; margin-bottom: 15px; }
.print-info .wide { grid-column: 1 / -1; }
.print-items { width: 100%; border-collapse: collapse; font-size: 11px; }
.print-items th, .print-items td { border: 1px solid #ddd; padding: 5px; text-align: left; }
.print-items th { background: #2b5aa7; color: white; }
.print-total { text-align: right; margin: 12px 0; }
.print-confirmation { border-top: 1px solid #ddd; padding: 10px 0; display: grid; gap: 3px; break-inside: avoid; }
.frozen-image img { display: block; max-width: 100%; max-height: 400px; object-fit: contain; }
.frozen-image small { display: block; overflow-wrap: anywhere; color: #777; }
.signatures { display: flex; justify-content: space-between; margin-top: 30px; }
.frozen-note { color: #999; font-size: 9px; margin-top: 20px; overflow-wrap: anywhere; }
@media print {
  .no-print { display: none !important; }
  .confirmation-workbench { background: white; padding: 0; }
  .print-document { margin: 0; }
  .print-items thead { display: table-header-group; }
  .print-items tr { break-inside: avoid; }
}
</style>
