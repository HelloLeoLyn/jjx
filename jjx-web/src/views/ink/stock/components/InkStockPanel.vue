<template>
  <div class="ink-stock-panel">
    <div class="stat-cards">
      <div class="stat-card">
        <span class="stat-label">色号数</span>
        <span class="stat-value numeric">{{ formatCount(stats.colorCount) }}</span>
      </div>
      <div class="stat-card">
        <span class="stat-label">罐数</span>
        <span class="stat-value numeric">{{ formatCount(stats.batchCount) }}</span>
      </div>
      <div class="stat-card">
        <span class="stat-label">总结存(g)</span>
        <span class="stat-value numeric">{{ grams(stats.balanceGrams) }}</span>
      </div>
      <div class="stat-card">
        <span class="stat-label">对账状态</span>
        <el-tag :type="reconcileTagType" class="stat-tag">{{ reconcileLabel }}</el-tag>
      </div>
    </div>

    <el-card shadow="never" class="summary-card">
      <template #header>
        <div class="card-header">
          <div class="card-heading">
            <h3>色号结存</h3>
            <p class="caliber-hint">色号结存由流水重算；罐上的剩余量只是派生缓存，不能直接修改。</p>
          </div>
          <div class="card-tools">
            <el-input
              v-model="keyword"
              placeholder="按色号筛选"
              clearable
              @keyup.enter="loadSummary"
            />
            <el-button :loading="loading" @click="loadSummary">查询</el-button>
            <el-button @click="checkLedger">核对账本</el-button>
            <el-tag v-if="reconcileDiff !== null" :type="reconcileDiff ? 'danger' : 'success'">
              {{
                reconcileDiff
                  ? `派生剩余量与账本不一致：${reconcileDiff} 罐`
                  : '派生剩余量与账本一致'
              }}
            </el-tag>
          </div>
        </div>
      </template>
      <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-alert" />
      <el-table
        v-loading="loading"
        :data="rows"
        row-key="colorNo"
        highlight-current-row
        :row-class-name="summaryRowClass"
        class="summary-table"
        @row-click="selectColor"
      >
        <el-table-column label="色号" min-width="160">
          <template #default="{ row }">
            <span class="color-cell">
              <span
                v-if="colorHex(row.colorNo)"
                class="color-swatch"
                :style="swatchStyle(row.colorNo)"
                :title="colorHex(row.colorNo)"
              />
              <span class="color-code">{{ row.colorNo }}</span>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="罐数" width="90" align="right" header-align="right">
          <template #default="{ row }">
            <span class="numeric">{{ formatCount(row.batchCount) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="累计入(g)" width="130" align="right" header-align="right">
          <template #default="{ row }">
            <span class="numeric">{{ grams(row.inGrams) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="累计出(g)" width="130" align="right" header-align="right">
          <template #default="{ row }">
            <span class="numeric">{{ grams(row.outGrams) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="盘点调整(g)" width="130" align="right" header-align="right">
          <template #default="{ row }">
            <span class="numeric">{{ grams(row.adjustGrams) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结存(g)" width="130" align="right" header-align="right">
          <template #default="{ row }">
            <strong class="numeric">{{ grams(row.balanceGrams) }}</strong>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无油墨流水" :image-size="60" />
        </template>
      </el-table>
    </el-card>

    <el-card v-if="selectedColor" shadow="never" class="detail-card">
      <template #header>
        <div class="detail-header">
          <div class="detail-title">
            <span
              v-if="colorHex(selectedColor)"
              class="color-swatch detail-swatch"
              :style="swatchStyle(selectedColor)"
              :title="colorHex(selectedColor)"
            />
            <span>色号 {{ selectedColor }}</span>
          </div>
          <el-button link @click="closeDetail">收起</el-button>
        </div>
      </template>
      <el-tabs v-model="activeTab">
        <el-tab-pane label="罐/位置" name="batches">
          <el-table :data="batches" size="small" row-key="batchId">
            <el-table-column label="位置" min-width="150">
              <template #default="{ row }">{{ locationLabel(row.tankNo, row.slotNo) }}</template>
            </el-table-column>
            <el-table-column prop="batchNo" label="批次" min-width="140" />
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag :type="InkBatchStatusEnum.getTagProps(row.status).type">
                  {{ InkBatchStatusEnum.getLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="累计入(g)" width="120" align="right" header-align="right">
              <template #default="{ row }">
                <span class="numeric">{{ grams(row.inGrams) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="累计出(g)" width="120" align="right" header-align="right">
              <template #default="{ row }">
                <span class="numeric">{{ grams(row.outGrams) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="调整(g)" width="110" align="right" header-align="right">
              <template #default="{ row }">
                <span class="numeric">{{ grams(row.adjustGrams) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="结存(g)" width="120" align="right" header-align="right">
              <template #default="{ row }">
                <span class="numeric">{{ grams(row.balanceGrams) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="90" align="center">
              <template #default="{ row }">
                <el-button
                  v-hasPermi="['ink:edit']"
                  link
                  type="primary"
                  :disabled="row.status === InkBatchStatusEnum.VOID.value"
                  @click.stop="openAdjust(row)"
                  >盘点</el-button
                >
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="该色号暂无罐记录" :image-size="60" />
            </template>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="流水明细" name="ledger">
          <el-table :data="ledger" size="small" row-key="ledgerId">
            <el-table-column prop="occurredAt" label="发生时间" min-width="165" />
            <el-table-column label="类型" width="110">
              <template #default="{ row }">
                <el-tag :type="typeTag(row.transactionType)">
                  {{ typeLabel(row.transactionType) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="数量(g)" width="120" align="right" header-align="right">
              <template #default="{ row }">
                <span class="numeric" :class="signedClass(row)">{{ signed(row) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="位置" width="145">
              <template #default="{ row }">{{ locationLabel(row.tankNo, row.slotNo) }}</template>
            </el-table-column>
            <el-table-column prop="batchNo" label="批次" min-width="140" />
            <el-table-column label="工单" min-width="120">
              <template #default="{ row }">{{ row.sourceNo || row.orderId || '-' }}</template>
            </el-table-column>
            <el-table-column prop="operatorName" label="操作人" width="110" />
            <el-table-column prop="remark" label="说明" min-width="150" />
            <el-table-column label="操作" width="90" align="center">
              <template #default="{ row }">
                <el-button
                  v-if="canReverse(row)"
                  v-hasPermi="['ink:edit']"
                  link
                  type="danger"
                  @click.stop="reverse(row)"
                  >红冲</el-button
                >
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="暂无流水" :image-size="60" />
            </template>
          </el-table>
          <el-pagination
            v-model:current-page="ledgerPage"
            class="ledger-pagination"
            :page-size="20"
            :total="ledgerTotal"
            layout="total, prev, pager, next"
            @current-change="loadLedger"
          />
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <AppDialog
      v-model="adjustVisible"
      title="盘点调整"
      width="520px"
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form label-width="100px">
        <el-form-item label="位置/批次"
          >{{ locationLabel(adjustBatch?.tankNo, adjustBatch?.slotNo) }} ·
          {{ adjustBatch?.batchNo }}</el-form-item
        >
        <el-form-item label="账面结存">{{ grams(adjustBatch?.balanceGrams) }} g</el-form-item>
        <el-form-item label="盘点实数(g)" required
          ><el-input-number
            v-model="adjustForm.targetGrams"
            :min="0"
            :precision="3"
            style="width: 100%"
        /></el-form-item>
        <el-form-item label="差异(g)">{{ grams(adjustDelta) }}</el-form-item>
        <el-form-item label="盘点原因" required
          ><el-input v-model="adjustForm.reason" type="textarea" maxlength="300"
        /></el-form-item>
      </el-form>
      <template #footer
        ><el-button :disabled="saving" @click="adjustVisible = false">取消</el-button
        ><el-button type="primary" :loading="saving" @click="submitAdjust"
          >保存盘点</el-button
        ></template
      >
    </AppDialog>
  </div>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  inkLedgerApi,
  type InkLedgerBatch,
  type InkLedgerRow,
  type InkLedgerSummary,
} from '@/api/engineering/inkLedger'
import { colorSampleApi } from '@/api/engineering/colorSample'
import { InkBatchStatusEnum } from '@/enums/product/inkBatch'
import { InkLedgerTypeEnum } from '@/enums/product/inkLedger'

type DetailTab = 'batches' | 'ledger'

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
const activeTab = ref<DetailTab>('batches')
const colorHexMap = ref<Record<string, string>>({})
let colorSampleToken = 0
const adjustVisible = ref(false),
  adjustBatch = ref<InkLedgerBatch | null>(null),
  saving = ref(false)
const adjustForm = ref({ targetGrams: 0, reason: '' })

const stats = computed(() => ({
  colorCount: rows.value.length,
  batchCount: rows.value.reduce((sum, row) => sum + Number(row.batchCount || 0), 0),
  balanceGrams: rows.value.reduce((sum, row) => sum + Number(row.balanceGrams || 0), 0),
}))
const reconcileLabel = computed(() => {
  if (reconcileDiff.value === null) return '未核对'
  return reconcileDiff.value === 0 ? '一致' : `不一致 ${formatCount(reconcileDiff.value)} 罐`
})
const reconcileTagType = computed<'info' | 'success' | 'danger'>(() => {
  if (reconcileDiff.value === null) return 'info'
  return reconcileDiff.value === 0 ? 'success' : 'danger'
})
const adjustDelta = computed(() =>
  adjustBatch.value
    ? Number(adjustForm.value.targetGrams || 0) - Number(adjustBatch.value.balanceGrams || 0)
    : 0
)

function formatCount(value: number | string | null | undefined) {
  const amount = Number(value ?? 0)
  return Number.isFinite(amount) ? amount.toLocaleString('en-US') : '0'
}
/** 千分位 + 三位小数，表格用等宽数字右对齐。 */
function grams(value: number | string | null | undefined) {
  const amount = Number(value ?? 0)
  if (!Number.isFinite(amount)) return '0.000'
  return amount.toLocaleString('en-US', { minimumFractionDigits: 3, maximumFractionDigits: 3 })
}
function signed(row: InkLedgerRow) {
  return `${row.direction > 0 ? '+' : '-'}${grams(row.grams)}`
}
function signedClass(row: InkLedgerRow) {
  return row.direction > 0 ? 'quantity-in' : 'quantity-out'
}
function normalizeColorCode(value?: string | null) {
  return (value || '').trim().replace(/\s+/g, ' ').toUpperCase()
}
function validHex(value?: string | null) {
  const hex = (value || '').trim().toUpperCase()
  return /^#[0-9A-F]{6}$/.test(hex) ? hex : ''
}
function colorHex(colorNo?: string | null) {
  return colorHexMap.value[normalizeColorCode(colorNo)] || ''
}
function swatchStyle(colorNo?: string | null) {
  return {
    backgroundColor: colorHex(colorNo),
    border: '1px solid var(--el-border-color)',
  }
}
function summaryRowClass({ row }: { row: InkLedgerSummary }) {
  return row.colorNo === selectedColor.value ? 'selected-color-row' : ''
}
/** 位置 + 小格号：整格（slotNo 为空）只显示 tankNo，不出现“号格”。 */
function locationLabel(tankNo?: string | null, slotNo?: number | null) {
  const tank = (tankNo || '').trim()
  const slot = slotNo == null ? null : Number(slotNo)
  const validSlot = slot != null && Number.isInteger(slot) && slot > 0 ? slot : null
  if (validSlot == null) return tank || '-'
  return tank ? `${tank} · ${validSlot}号格` : `${validSlot}号格`
}

/** 流水类型标签展示复用领域枚举；ADJUST 在本页按口径显示为蓝色。 */
function typeLabel(type: string) {
  return InkLedgerTypeEnum.getLabel(type)
}
function typeTag(type: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (type === InkLedgerTypeEnum.ADJUST.value) return 'primary'
  return InkLedgerTypeEnum.getTagProps(type).type || 'info'
}
function canReverse(row: InkLedgerRow) {
  return (
    row.transactionType !== InkLedgerTypeEnum.REVERSE.value &&
    row.transactionType !== InkLedgerTypeEnum.WRITE_OFF.value
  )
}

/** 参考色卡只取一次；只保留当前色号列表用得到的色值，取不到/失败都不影响主表。 */
async function loadColorSamples() {
  const token = ++colorSampleToken
  const wanted = new Set(
    rows.value.map((row) => normalizeColorCode(row.colorNo)).filter((code) => !!code)
  )
  if (!wanted.size) {
    colorHexMap.value = {}
    return
  }
  try {
    const response = await colorSampleApi.list({ limit: 500 })
    if (token !== colorSampleToken) return
    const next: Record<string, string> = {}
    for (const sample of response.data || []) {
      const code = normalizeColorCode(sample.code)
      const hex = validHex(sample.hex)
      if (wanted.has(code) && hex) next[code] = hex
    }
    colorHexMap.value = next
  } catch {
    // 色卡请求失败只影响色块展示，不阻塞库存表与下钻。
  }
}

async function loadSummary() {
  loading.value = true
  error.value = ''
  try {
    const response = await inkLedgerApi.summary(keyword.value.trim() || undefined)
    rows.value = response.data || []
    if (selectedColor.value && !rows.value.some((item) => item.colorNo === selectedColor.value)) {
      clearDetail()
    }
    void loadColorSamples()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '色号结存加载失败'
  } finally {
    loading.value = false
  }
}
function clearDetail() {
  selectedColor.value = ''
  batches.value = []
  ledger.value = []
  ledgerTotal.value = 0
  ledgerPage.value = 1
  activeTab.value = 'batches'
}
function closeDetail() {
  clearDetail()
}
async function selectColor(row: InkLedgerSummary) {
  selectedColor.value = row.colorNo
  ledgerPage.value = 1
  batches.value = []
  ledger.value = []
  ledgerTotal.value = 0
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
  if (!canReverse(row)) return
  try {
    const result = (await ElMessageBox.prompt(
      '红冲会写一条反向流水，原流水永久保留。',
      '红冲纠错',
      {
        inputPlaceholder: '红冲原因',
        inputPattern: /\S+/,
        inputErrorMessage: '红冲原因必填',
        confirmButtonText: '红冲',
        cancelButtonText: '取消',
      }
    )) as { value?: string }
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
onBeforeUnmount(() => {
  colorSampleToken++
})
</script>
<style scoped>
.ink-stock-panel {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.stat-cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
}
.stat-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  padding: 16px 18px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  background: var(--el-bg-color);
}
.stat-label {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.stat-value {
  font-size: 24px;
  font-weight: 600;
  line-height: 1.2;
  overflow-wrap: anywhere;
}
.stat-tag {
  align-self: flex-start;
}
.numeric {
  font-variant-numeric: tabular-nums;
}
.card-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.card-heading {
  min-width: 0;
}
.card-heading h3 {
  margin: 0;
  font-size: 16px;
}
.caliber-hint {
  margin: 4px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
.card-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.card-tools .el-input {
  width: min(220px, 100%);
}
.card-tools .el-button {
  margin-left: 0;
}
.error-alert {
  margin-bottom: 12px;
}
.color-cell {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.color-code {
  overflow-wrap: anywhere;
}
.color-swatch {
  display: inline-block;
  flex: none;
  width: 14px;
  height: 14px;
  border-radius: 2px;
}
.detail-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.detail-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  font-weight: 600;
}
.detail-swatch {
  width: 16px;
  height: 16px;
}
.quantity-in {
  color: var(--el-color-success);
}
.quantity-out {
  color: var(--el-color-warning);
}
.ledger-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
:deep(.el-table__row.selected-color-row > td.el-table__cell) {
  background-color: var(--el-color-primary-light-9);
}
</style>
