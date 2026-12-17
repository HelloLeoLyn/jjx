<template>
  <el-dialog
    v-model="dialogVisible"
    title="排产前校验"
    width="980px"
    append-to-body
    destroy-on-close
  >
    <div v-loading="checking">
      <el-descriptions v-if="precheck" :column="2" border size="small">
        <el-descriptions-item label="销售订单">{{ precheck.orderNo || '-' }}</el-descriptions-item>
        <el-descriptions-item label="客户">{{ precheck.customerName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="交货日期">{{ fmtDate(precheck.deliveryDate) }}</el-descriptions-item>
        <el-descriptions-item label="订单数量">{{ precheck.totalQuantity ?? '-' }}</el-descriptions-item>
      </el-descriptions>

      <template v-if="precheck">
        <div class="section-title">硬性校验（全部通过才可生成）</div>
        <div class="check-list">
          <div v-for="item in precheck.hardChecks" :key="item.code" class="check-row">
            <el-tag :type="item.passed ? 'success' : 'danger'" size="small">
              {{ item.passed ? '通过' : '未通过' }}
            </el-tag>
            <span class="check-label">{{ item.label }}</span>
            <span class="check-message">{{ item.message }}</span>
          </div>
        </div>

        <div class="section-title">提示项（缺料只警告，不阻断生成）</div>
        <div class="check-list">
          <div v-for="item in precheck.warnings" :key="item.code" class="check-row">
            <el-tag :type="item.passed ? 'success' : 'warning'" size="small">
              {{ item.passed ? '正常' : '提示' }}
            </el-tag>
            <span class="check-label">{{ item.label }}</span>
            <span class="check-message">{{ item.message }}</span>
          </div>
        </div>

        <template v-if="semiRows.length || semiErrors.length">
          <div class="section-title">半成品可用性（库存足够部分抵扣，缺口按制造BOM展开下层原料；仅提示不阻断）</div>
          <el-table v-if="semiRows.length" :data="semiRows" size="small" border class="semi-table">
            <el-table-column prop="productCode" label="产品" min-width="90" show-overflow-tooltip />
            <el-table-column label="半成品" min-width="150" show-overflow-tooltip>
              <template #default="{ row }">
                <span>{{ row.materialCode || '-' }}</span>
                <span v-if="row.materialName" class="semi-name">{{ row.materialName }}</span>
              </template>
            </el-table-column>
            <el-table-column label="需求" min-width="80">
              <template #default="{ row }">{{ fmtQty(row.demandQty) }} {{ row.unit || '' }}</template>
            </el-table-column>
            <el-table-column label="库存可用" min-width="80">
              <template #default="{ row }">{{ fmtQty(row.stockAvailable) }}</template>
            </el-table-column>
            <el-table-column label="在制供给" min-width="80">
              <template #default="{ row }">{{ fmtQty(row.productionSupply) }}</template>
            </el-table-column>
            <el-table-column label="采购供给" min-width="80">
              <template #default="{ row }">{{ fmtQty(row.purchaseSupply) }}</template>
            </el-table-column>
            <el-table-column label="库存抵扣" min-width="80">
              <template #default="{ row }">{{ fmtQty(row.allocatedStock) }}</template>
            </el-table-column>
            <el-table-column label="缺口" min-width="76">
              <template #default="{ row }">{{ fmtQty(row.gapQty) }}</template>
            </el-table-column>
            <el-table-column label="需生产" min-width="76">
              <template #default="{ row }">{{ fmtQty(row.makeGapQty) }}</template>
            </el-table-column>
            <el-table-column label="需采购" min-width="76">
              <template #default="{ row }">{{ fmtQty(row.purchaseGapQty) }}</template>
            </el-table-column>
          </el-table>
          <el-alert
            v-if="semiErrors.length"
            type="warning"
            :closable="false"
            show-icon
            style="margin-top: 8px"
            :title="'制造需求试算未完整：' + semiErrors.join('；')"
          />
        </template>

        <el-alert
          v-if="precheck.blocked"
          type="error"
          :closable="false"
          show-icon
          style="margin-top: 12px"
          title="存在未通过的硬性校验，请先处理后再生成生产计划"
        />
        <el-alert
          v-else-if="precheck.requiresConfirmation"
          type="warning"
          :closable="false"
          show-icon
          style="margin-top: 12px"
          title="规范版本存在更新未发布或回签版本不一致，生成时需二次确认按最新已发布版本排产"
        />
      </template>
      <el-empty v-else-if="!checking" description="暂无校验结果" />
    </div>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="generating || checking"
        :disabled="!precheck || precheck.blocked"
        @click="handleGenerate"
      >
        {{ precheck?.requiresConfirmation ? '确认并生成' : '生成生产计划' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { generateProductionPlan, getPlanPrecheck, type PlanPrecheck } from '@/api/production/planEntry'

const props = defineProps<{ visible: boolean; orderId?: number | null }>()
const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'generated'): void
}>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (value) => emit('update:visible', value),
})
const checking = ref(false)
const generating = ref(false)
const precheck = ref<PlanPrecheck | null>(null)
const semiRows = computed<any[]>(() => {
  const rows = precheck.value?.semiPreview?.semiRows
  return Array.isArray(rows) ? rows : []
})
const semiErrors = computed<string[]>(() => {
  const errors = precheck.value?.semiPreview?.errors
  if (!Array.isArray(errors)) return []
  return errors.map((item: any) => (typeof item === 'string' ? item : String(item?.message ?? item)))
})

function fmtDate(value?: string | null): string {
  if (!value) return '-'
  return String(value).slice(0, 10)
}

function fmtQty(value: any): string {
  if (value === null || value === undefined || value === '') return '-'
  const number = Number(value)
  if (!Number.isFinite(number)) return String(value)
  return String(Number(number.toFixed(4)))
}

async function loadPrecheck() {
  if (!props.orderId) {
    precheck.value = null
    return
  }
  checking.value = true
  try {
    const response: any = await getPlanPrecheck(props.orderId)
    precheck.value = response?.data ?? null
  } catch (error: any) {
    precheck.value = null
    ElMessage.error(error?.msg || error?.message || '排产前校验失败')
  } finally {
    checking.value = false
  }
}

watch(
  () => [props.visible, props.orderId] as const,
  async ([visible]) => {
    if (visible) await loadPrecheck()
    else precheck.value = null
  },
  { immediate: true }
)

async function handleGenerate() {
  if (!props.orderId || !precheck.value) return
  if (precheck.value.blocked) {
    ElMessage.error('存在未通过的硬性校验，请先处理后再生成')
    return
  }
  let confirmVersion = false
  if (precheck.value.requiresConfirmation) {
    const message = precheck.value.issues?.map((issue) => issue.message).join('\n') || '按最新已发布版本排产？'
    try {
      await ElMessageBox.confirm(message, '排产版本二次确认', {
        confirmButtonText: '确认并生成',
        cancelButtonText: '取消',
        type: 'warning',
      })
      confirmVersion = true
    } catch {
      return
    }
  }
  generating.value = true
  try {
    const response: any = await generateProductionPlan(props.orderId, confirmVersion)
    const result = response?.data
    const errors = [result?.stockReserveError, result?.materialReserveError].filter(Boolean)
    if (errors.length) {
      ElMessage.warning(`生产计划已生成，部分资源占用失败：${errors.join('；')}，可在计划列表重试`)
    } else {
      ElMessage.success('生产计划已生成')
    }
    dialogVisible.value = false
    emit('generated')
  } catch (error: any) {
    ElMessage.error(error?.msg || error?.message || '生成生产计划失败')
  } finally {
    generating.value = false
  }
}
</script>

<style scoped>
.section-title {
  margin: 16px 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.check-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.check-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  line-height: 1.5;
}
.check-label {
  min-width: 92px;
  color: var(--el-text-color-regular);
}
.check-message {
  flex: 1;
  color: var(--el-text-color-secondary);
  word-break: break-word;
}
.semi-table {
  margin-top: 4px;
}
.semi-name {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
}
</style>
