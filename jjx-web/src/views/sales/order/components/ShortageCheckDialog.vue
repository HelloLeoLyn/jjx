<template>
  <el-dialog
    :model-value="modelValue"
    title="齐套检查 - 预览确认"
    width="1280px"
    append-to-body
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
  >
    <div v-loading="loading" class="preview-body">
      <el-alert
        v-if="errorMsg"
        type="error"
        :closable="false"
        show-icon
        :title="errorMsg"
        class="section-gap"
      />

      <div class="order-info">
        <span><span class="info-label">订单号</span>{{ preview.orderNo || orderNo || '-' }}</span>
        <span><span class="info-label">检查时间</span>{{ checkTime || '-' }}</span>
      </div>

      <div class="summary-bar">
        缺料 {{ summary.shortageCount }} 种物料 · 在途已覆盖 {{ summary.coveredCount }} · 现货覆盖
        {{ summary.stockCoveredCount }} 种产品 · 无BOM产品 {{ summary.noBomCount }} 个 ·
        半成品库存不足 {{ semiShortageCount }} 种
      </div>

      <el-alert
        v-if="calculationIssues.length"
        type="warning"
        :closable="false"
        show-icon
        title="需求尚未完整计算：以下物料需核实，当前结果不能作为齐套通过或确定采购量"
        class="section-gap"
      >
        <p v-for="(issue, index) in calculationIssues" :key="index">{{ issue.message }}</p>
      </el-alert>

      <section class="preview-section">
        <h3>第一步 · 成品库存覆盖</h3>
        <el-table :data="preview.productRows" border empty-text="暂无产品明细">
          <el-table-column prop="productCode" label="产品编码" min-width="120" />
          <el-table-column prop="productName" label="产品名称" min-width="140" />
          <el-table-column label="订单数量" width="100" align="right">
            <template #default="{ row }">{{ fmtNum(row.orderQty) }}</template>
          </el-table-column>
          <el-table-column label="成品可用" width="100" align="right">
            <template #default="{ row }">{{ fmtNum(row.productAvailable) }}</template>
          </el-table-column>
          <el-table-column label="已占(现货预留)" width="120" align="right">
            <template #default="{ row }">{{ fmtNum(row.reservedQty) }}</template>
          </el-table-column>
          <el-table-column label="待生产(缺货段)" width="120" align="right">
            <template #default="{ row }">{{ fmtNum(row.pendingQty) }}</template>
          </el-table-column>
          <el-table-column label="在制工单(来源)" width="150" align="center">
            <template #default="{ row }">{{ row.wipWorkOrderNo || '-' }}</template>
          </el-table-column>
          <el-table-column label="需生产(BOM展开)" width="150" align="right">
            <template #default="{ row }">{{ fmtNum(row.needProduce) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="productStatus[row.status]?.type || 'info'" size="small">
                {{ productStatus[row.status]?.label || row.status }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section class="preview-section">
        <h3>第二步 · 半成品库存覆盖（机种+项目集合）</h3>
        <el-table
          :data="preview.semiRows || []"
          border
          empty-text="无可抵扣的半成品库存（按机种+项目集合）"
        >
          <el-table-column prop="materialCode" label="半成品编码" min-width="190" />
          <el-table-column
            prop="materialName"
            label="半成品名称"
            min-width="170"
            show-overflow-tooltip
          />
          <el-table-column label="项目组合" min-width="150">
            <template #default="{ row }">{{ (row.projectNames || []).join('+') || '-' }}</template>
          </el-table-column>
          <el-table-column label="需求" width="90" align="right">
            <template #default="{ row }">{{ fmtNum(row.demandQty) }}</template>
          </el-table-column>
          <el-table-column label="库存可用" width="95" align="right">
            <template #default="{ row }">{{ fmtNum(row.stockAvailable) }}</template>
          </el-table-column>
          <el-table-column label="本次消耗" width="90" align="right">
            <template #default="{ row }">{{ fmtNum(row.allocatedQty) }}</template>
          </el-table-column>
          <el-table-column label="组合后剩余" width="90" align="right">
            <template #default="{ row }">
              <span :class="{ shortage: Number(row.gapQty) > 0 }">{{ fmtNum(row.gapQty) }}</span>
            </template>
          </el-table-column>
        </el-table>
        <p class="semi-tip">
          半成品按机种+项目集合识别，多个半成品可组合覆盖一台成品，覆盖全部所需项目才抵扣；已覆盖部分不再展开原料；半成品不足只提示。
        </p>
      </section>

      <section class="preview-section">
        <h3>第三步 · 物料齐套明细</h3>
        <el-table :data="preview.materialRows" border empty-text="暂无物料需求">
          <el-table-column prop="materialCode" label="物料编码" min-width="120" />
          <el-table-column prop="materialName" label="物料名称" min-width="140" />
          <el-table-column prop="unit" label="单位" width="70" />
          <el-table-column label="需求(含损耗)" width="120" align="right">
            <template #default="{ row }">{{ fmtNum(row.demand) }}</template>
          </el-table-column>
          <el-table-column label="可用" width="85" align="right">
            <template #default="{ row }">{{ fmtNum(row.available) }}</template>
          </el-table-column>
          <el-table-column label="在途" width="85" align="right">
            <template #default="{ row }">{{ fmtNum(row.inTransit) }}</template>
          </el-table-column>
          <el-table-column label="实际缺口" width="95" align="right">
            <template #default="{ row }">
              <span :class="{ shortage: row.status === 'shortage' }">{{
                fmtNum(row.actualGap)
              }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="{ row }">
              <span v-if="calculationIssues.length">待核实</span>
              <el-tag v-else :type="materialStatus[row.status]?.type || 'info'" size="small">
                {{ materialStatus[row.status]?.label || row.status }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <el-alert
        v-if="
          !loading &&
          !errorMsg &&
          !calculationIssues.length &&
          summary.shortageCount === 0 &&
          semiShortageCount === 0
        "
        type="success"
        :closable="false"
        show-icon
        title="齐套通过：无缺料（含在途已覆盖），未生成缺料预警"
      />
      <el-alert
        v-else-if="!loading && !errorMsg && !calculationIssues.length && semiShortageCount > 0"
        type="warning"
        :closable="false"
        show-icon
        title="半成品库存不足（只提示，不阻断）：原料按抵扣后剩余量检查"
      />
    </div>

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button
        v-if="summary.shortageCount > 0 && hasPermi('sales:inventory:alert:check')"
        type="primary"
        :loading="submitting"
        :disabled="!!errorMsg || loading || !!calculationIssues.length"
        @click="handleConfirm"
      >
        确认生成缺料预警
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { alertApi } from '@/api/inventory/alert'
import { hasPermi } from '@/directives'

interface Summary {
  shortageCount: number
  coveredCount: number
  stockCoveredCount: number
  noBomCount: number
}

const props = defineProps<{
  modelValue: boolean
  orderId: number
  orderNo: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  success: [summary: Summary]
}>()

const emptySummary = (): Summary => ({
  shortageCount: 0,
  coveredCount: 0,
  stockCoveredCount: 0,
  noBomCount: 0,
})

const loading = ref(false)
const submitting = ref(false)
const errorMsg = ref('')
const checkTime = ref('')
const preview = ref<any>({
  orderNo: '',
  productRows: [],
  materialRows: [],
  summary: emptySummary(),
})
const summary = computed<Summary>(() => preview.value.summary || emptySummary())
const semiShortageCount = computed<number>(
  () => (preview.value.semiRows || []).filter((row: any) => Number(row?.gapQty ?? 0) > 0).length
)
const calculationIssues = computed<Array<{ message: string }>>(
  () => preview.value.calculationIssues || []
)

const productStatus: Record<string, { label: string; type: 'success' | 'warning' | 'info' }> = {
  'stock-covered': { label: '现货覆盖', type: 'success' },
  'to-produce': { label: '需生产', type: 'warning' },
  'no-bom': { label: '无BOM跳过', type: 'info' },
}
const materialStatus: Record<string, { label: string; type: 'success' | 'info' | 'danger' }> = {
  ok: { label: '充足', type: 'success' },
  covered: { label: '在途覆盖', type: 'info' },
  shortage: { label: '缺料', type: 'danger' },
}

function fmtNum(value: any): string {
  if (value === null || value === undefined || value === '') return '-'
  const number = Number(value)
  return Number.isInteger(number) ? String(number) : number.toFixed(4).replace(/\.?0+$/, '')
}

async function loadPreview() {
  loading.value = true
  errorMsg.value = ''
  checkTime.value = ''
  preview.value = {
    orderNo: props.orderNo,
    productRows: [],
    materialRows: [],
    summary: emptySummary(),
  }
  try {
    const response: any = await alertApi.orderShortagePreview(props.orderId)
    preview.value = response?.data || preview.value
    checkTime.value = new Date().toLocaleString()
  } catch (error: any) {
    errorMsg.value = error?.message || '齐套检查预览加载失败'
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) loadPreview()
  },
  { immediate: true }
)

async function handleConfirm() {
  submitting.value = true
  try {
    await alertApi.checkOrderShortage(props.orderId)
    const confirmedSummary = { ...summary.value }
    emit('update:modelValue', false)
    emit('success', confirmedSummary)
  } catch (error: any) {
    ElMessage.error(error?.message || '生成缺料预警失败')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.preview-body {
  max-height: 70vh;
  overflow-y: auto;
  padding: 4px;
}
.section-gap {
  margin-bottom: 12px;
}
.order-info {
  display: flex;
  gap: 32px;
  padding: 12px 16px;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
}
.info-label {
  margin-right: 8px;
  color: #909399;
}
.summary-bar {
  margin: 12px 0;
  padding: 10px 14px;
  color: #606266;
  background: #f5f7fa;
  border-radius: 4px;
}
.preview-section {
  margin-bottom: 18px;
}
.preview-section h3 {
  margin: 0 0 10px;
  font-size: 15px;
  color: #303133;
}
.shortage {
  color: #f56c6c;
  font-weight: 600;
}
.semi-tip {
  margin: 6px 0 0;
  color: #909399;
  font-size: 12px;
}
</style>
