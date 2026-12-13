<template>
  <el-alert
    title="色号结存 = 累计入 − 累计出 ± 盘点调整，全部由油墨流水重算；罐上的剩余量只是派生缓存，不能直接改。"
    type="info"
    :closable="false"
  />
  <div class="toolbar">
    <el-input v-model="keyword" placeholder="按色号筛选" clearable @keyup.enter="loadSummary" />
    <el-button :loading="loading" @click="loadSummary">查询</el-button>
    <el-button @click="checkLedger">核对账本</el-button>
    <el-tag v-if="reconcileDiff !== null" :type="reconcileDiff ? 'danger' : 'success'">
      {{ reconcileDiff ? `派生剩余量与账本不一致：${reconcileDiff} 罐` : '派生剩余量与账本一致' }}
    </el-tag>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <el-table
    v-loading="loading"
    :data="rows"
    row-key="colorNo"
    highlight-current-row
    empty-text="暂无油墨流水"
    @row-click="selectColor"
  >
    <el-table-column prop="colorNo" label="色号" min-width="140" />
    <el-table-column prop="batchCount" label="罐数" width="80" />
    <el-table-column label="累计入(g)" width="120"
      ><template #default="{ row }">{{ grams(row.inGrams) }}</template></el-table-column
    >
    <el-table-column label="累计出(g)" width="120"
      ><template #default="{ row }">{{ grams(row.outGrams) }}</template></el-table-column
    >
    <el-table-column label="盘点调整(g)" width="130"
      ><template #default="{ row }">{{ grams(row.adjustGrams) }}</template></el-table-column
    >
    <el-table-column label="结存(g)" width="120"
      ><template #default="{ row }"
        ><strong>{{ grams(row.balanceGrams) }}</strong></template
      ></el-table-column
    >
  </el-table>

  <template v-if="selectedColor">
    <el-divider>色号 {{ selectedColor }} · 按位置/罐下钻</el-divider>
    <el-table :data="batches" size="small" empty-text="该色号暂无罐记录">
      <el-table-column prop="tankNo" label="位置" min-width="120" />
      <el-table-column prop="batchNo" label="批次" min-width="140" />
      <el-table-column label="状态" width="110"
        ><template #default="{ row }"
          ><el-tag :type="InkBatchStatusEnum.getTagProps(row.status).type">{{
            InkBatchStatusEnum.getLabel(row.status)
          }}</el-tag></template
        ></el-table-column
      >
      <el-table-column label="累计入(g)" width="110"
        ><template #default="{ row }">{{ grams(row.inGrams) }}</template></el-table-column
      >
      <el-table-column label="累计出(g)" width="110"
        ><template #default="{ row }">{{ grams(row.outGrams) }}</template></el-table-column
      >
      <el-table-column label="调整(g)" width="100"
        ><template #default="{ row }">{{ grams(row.adjustGrams) }}</template></el-table-column
      >
      <el-table-column label="结存(g)" width="110"
        ><template #default="{ row }">{{ grams(row.balanceGrams) }}</template></el-table-column
      >
      <el-table-column label="操作" width="110">
        <template #default="{ row }">
          <el-button
            v-hasPermi="['ink:edit']"
            link
            type="primary"
            :disabled="row.status === InkBatchStatusEnum.VOID.value"
            @click="openAdjust(row)"
            >盘点</el-button
          >
        </template>
      </el-table-column>
    </el-table>

    <el-divider>流水明细（只增不改，纠错走红冲）</el-divider>
    <el-table :data="ledger" size="small" empty-text="暂无流水">
      <el-table-column prop="occurredAt" label="发生时间" min-width="160" />
      <el-table-column label="类型" width="110"
        ><template #default="{ row }"
          ><el-tag :type="typeTag(row.transactionType)">{{
            typeLabel(row.transactionType)
          }}</el-tag></template
        ></el-table-column
      >
      <el-table-column label="数量(g)" width="110"
        ><template #default="{ row }"
          >{{ signed(row) }}</template
        ></el-table-column
      >
      <el-table-column prop="tankNo" label="位置" width="110" />
      <el-table-column prop="batchNo" label="批次" min-width="140" />
      <el-table-column label="工单" min-width="120"
        ><template #default="{ row }">{{ row.sourceNo || row.orderId || '-' }}</template></el-table-column
      >
      <el-table-column prop="operatorName" label="操作人" width="110" />
      <el-table-column prop="remark" label="说明" min-width="160" />
      <el-table-column label="操作" width="90">
        <template #default="{ row }">
          <el-button
            v-hasPermi="['ink:edit']"
            link
            type="danger"
            :disabled="row.transactionType === 'REVERSE' || row.transactionType === 'WRITE_OFF'"
            @click="reverse(row)"
            >红冲</el-button
          >
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="ledgerPage"
      :page-size="20"
      :total="ledgerTotal"
      layout="total, prev, pager, next"
      @current-change="loadLedger"
    />
  </template>

  <AppDialog
    v-model="adjustVisible"
    title="盘点调整"
    width="520px"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-form label-width="100px">
      <el-form-item label="位置/批次"
        >{{ adjustBatch?.tankNo }} · {{ adjustBatch?.batchNo }}</el-form-item
      >
      <el-form-item label="账面结存"
        >{{ grams(adjustBatch?.balanceGrams) }} g</el-form-item
      >
      <el-form-item label="盘点实数(g)" required
        ><el-input-number v-model="adjustForm.targetGrams" :min="0" :precision="3" style="width: 100%"
      /></el-form-item>
      <el-form-item label="差异(g)">{{ grams(adjustDelta) }}</el-form-item>
      <el-form-item label="盘点原因" required
        ><el-input v-model="adjustForm.reason" type="textarea" maxlength="300"
      /></el-form-item>
    </el-form>
    <template #footer
      ><el-button :disabled="saving" @click="adjustVisible = false">取消</el-button
      ><el-button type="primary" :loading="saving" @click="submitAdjust">保存盘点</el-button></template
    >
  </AppDialog>
</template>
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  inkLedgerApi,
  type InkLedgerBatch,
  type InkLedgerRow,
  type InkLedgerSummary,
} from '@/api/engineering/inkLedger'
import { InkBatchStatusEnum } from '@/enums/product/inkBatch'

defineOptions({ name: 'InkStockPanel' })
const rows = ref<InkLedgerSummary[]>([]),
  batches = ref<InkLedgerBatch[]>([]),
  ledger = ref<InkLedgerRow[]>([])
const keyword = ref(''),
  selectedColor = ref(''),
  loading = ref(false),
  error = ref(''),
  reconcileDiff = ref<number | null>(null)
const ledgerPage = ref(1),
  ledgerTotal = ref(0)
const adjustVisible = ref(false),
  adjustBatch = ref<InkLedgerBatch | null>(null),
  saving = ref(false)
const adjustForm = ref({ targetGrams: 0, reason: '' })

/** 流水类型是展示标签，不是状态机；状态/权限仍走既有枚举与指令。 */
const TYPE_LABELS: Record<string, string> = {
  IN: '调配入库',
  OUT: '工单领用',
  WRITE_OFF: '作废出库',
  ADJUST: '盘点调整',
  REVERSE: '红冲纠错',
}
function typeLabel(type: string) {
  return TYPE_LABELS[type] || type
}
function typeTag(type: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (type === 'IN') return 'success'
  if (type === 'OUT') return 'warning'
  if (type === 'WRITE_OFF') return 'danger'
  if (type === 'REVERSE') return 'info'
  return 'primary'
}
function grams(value: number | string | null | undefined) {
  return Number(value ?? 0).toFixed(3)
}
function signed(row: InkLedgerRow) {
  return `${row.direction > 0 ? '+' : '-'}${grams(row.grams)}`
}
const adjustDelta = computed(() =>
  adjustBatch.value
    ? Number(adjustForm.value.targetGrams || 0) - Number(adjustBatch.value.balanceGrams || 0)
    : 0
)

async function loadSummary() {
  loading.value = true
  error.value = ''
  try {
    const response = await inkLedgerApi.summary(keyword.value.trim() || undefined)
    rows.value = response.data || []
    if (selectedColor.value && !rows.value.some((item) => item.colorNo === selectedColor.value)) {
      selectedColor.value = ''
      batches.value = []
      ledger.value = []
      ledgerTotal.value = 0
    }
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '色号结存加载失败'
  } finally {
    loading.value = false
  }
}
async function selectColor(row: InkLedgerSummary) {
  selectedColor.value = row.colorNo
  ledgerPage.value = 1
  try {
    const [batchResponse, ledgerResponse] = await Promise.all([
      inkLedgerApi.batches(row.colorNo),
      inkLedgerApi.list({ colorNo: row.colorNo, pageNum: 1, pageSize: 20 }),
    ])
    batches.value = batchResponse.data || []
    ledger.value = ledgerResponse.data?.records || []
    ledgerTotal.value = ledgerResponse.data?.total || 0
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '色号下钻加载失败'
  }
}
async function loadLedger() {
  if (!selectedColor.value) return
  try {
    const response = await inkLedgerApi.list({
      colorNo: selectedColor.value,
      pageNum: ledgerPage.value,
      pageSize: 20,
    })
    ledger.value = response.data?.records || []
    ledgerTotal.value = response.data?.total || 0
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '流水加载失败'
  }
}
async function checkLedger() {
  try {
    const response = await inkLedgerApi.reconcile()
    reconcileDiff.value = (response.data || []).length
    if (reconcileDiff.value)
      ElMessage.warning(`发现 ${reconcileDiff.value} 罐派生剩余量与账本不一致`)
    else ElMessage.success('派生剩余量与账本一致')
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : '账本核对失败')
  }
}
function openAdjust(row: InkLedgerBatch) {
  adjustBatch.value = row
  adjustForm.value = { targetGrams: Number(row.balanceGrams || 0), reason: '' }
  adjustVisible.value = true
}
async function submitAdjust() {
  if (!adjustBatch.value || saving.value) return
  if (!adjustForm.value.reason.trim()) {
    ElMessage.warning('请填写盘点原因')
    return
  }
  if (!Number.isFinite(Number(adjustForm.value.targetGrams)) || adjustForm.value.targetGrams < 0) {
    ElMessage.warning('盘点实数须为非负克数')
    return
  }
  saving.value = true
  try {
    await inkLedgerApi.adjust({
      batchId: adjustBatch.value.batchId,
      targetGrams: Number(adjustForm.value.targetGrams),
      expectedRevision: adjustBatch.value.revision,
      reason: adjustForm.value.reason.trim(),
    })
    ElMessage.success('盘点已保存，结存已按流水重算')
    adjustVisible.value = false
    await refresh()
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : '盘点保存失败')
  } finally {
    saving.value = false
  }
}
async function reverse(row: InkLedgerRow) {
  if (row.transactionType === 'REVERSE' || row.transactionType === 'WRITE_OFF') return
  try {
    const result = (await ElMessageBox.prompt('红冲会写一条反向流水，原流水永久保留。', '红冲纠错', {
      inputPlaceholder: '红冲原因',
      inputPattern: /\S+/,
      inputErrorMessage: '红冲原因必填',
      confirmButtonText: '红冲',
      cancelButtonText: '取消',
    })) as { value?: string }
    const reason = String(result.value ?? '').trim()
    if (!reason) return
    await inkLedgerApi.reverse(row.ledgerId, reason)
    ElMessage.success('已红冲，结存已按流水重算')
    await refresh()
  } catch (cause) {
    if (cause === 'cancel' || cause === 'close') return
    ElMessage.error(cause instanceof Error ? cause.message : '红冲失败')
  }
}
async function refresh() {
  await loadSummary()
  if (selectedColor.value) {
    const response = await inkLedgerApi.batches(selectedColor.value)
    batches.value = response.data || []
    await loadLedger()
  }
}
onMounted(() => {
  void loadSummary()
})
</script>
<style scoped>
.toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
  margin: 12px 0;
}
.toolbar .el-input {
  max-width: 240px;
}
</style>
