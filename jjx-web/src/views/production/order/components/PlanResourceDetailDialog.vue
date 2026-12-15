<template>
  <el-dialog
    v-model="dialogVisible"
    :title="`计划资源明细${detail?.salesOrderNo ? ' - ' + detail.salesOrderNo : ''}`"
    width="900px"
    append-to-body
    destroy-on-close
  >
    <div v-loading="loading">
      <template v-if="detail">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="本单齐套">
            <el-tag :type="kitTag.type" size="small">{{ kitLabel }}</el-tag>
            <span v-if="detail.kitShortageCount != null" class="inline-note">
              缺料 {{ detail.kitShortageCount }} 种
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="成品预留">
            <el-tag :type="stockTag.type" size="small">{{ stockLabel }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="原料占用">
            <el-tag :type="materialTag.type" size="small">{{ materialLabel }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="最近尝试" :span="3">
            {{ detail.resourceAttemptTime || '-' }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detail.kitCheckError" label="齐套失败原因" :span="3">
            {{ detail.kitCheckError }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detail.stockReserveError" label="成品预留失败原因" :span="3">
            {{ detail.stockReserveError }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detail.materialReserveError" label="原料占用失败原因" :span="3">
            {{ detail.materialReserveError }}
          </el-descriptions-item>
        </el-descriptions>

        <el-tabs v-model="activeTab" style="margin-top: 12px">
          <el-tab-pane label="缺料明细" name="kit">
            <el-table :data="shortageRows" size="small" max-height="320">
              <el-table-column prop="materialCode" label="物料编码" width="140" />
              <el-table-column prop="materialName" label="物料名称" min-width="160" show-overflow-tooltip />
              <el-table-column prop="demand" label="需求" width="90" />
              <el-table-column prop="available" label="可用" width="90" />
              <el-table-column prop="inTransit" label="在途" width="90" />
              <el-table-column prop="actualGap" label="实际缺口" width="100" />
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="成品预留明细" name="stock">
            <el-table :data="detail.stockReserveItems || []" size="small" max-height="320">
              <el-table-column prop="productCode" label="产品编码" width="150" />
              <el-table-column prop="productName" label="产品名称" min-width="180" show-overflow-tooltip />
              <el-table-column prop="reserveQuantity" label="预留数量" width="120" />
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="原料占用明细" name="material">
            <el-table :data="detail.materialReserveItems || []" size="small" max-height="320">
              <el-table-column prop="materialCode" label="物料编码" width="150" />
              <el-table-column prop="materialName" label="物料名称" min-width="180" show-overflow-tooltip />
              <el-table-column prop="reserveQuantity" label="占用数量" width="120" />
              <el-table-column prop="expireTime" label="到期时间" width="170" />
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </template>
      <el-empty v-else-if="!loading" description="暂无资源明细" />
    </div>
    <template #footer>
      <el-button
        :loading="retryingCheck"
        v-hasPermi="['production:order:edit']"
        @click="handleRetryCheck"
      >
        重试齐套检查
      </el-button>
      <el-button
        type="warning"
        :loading="retryingResource"
        v-hasPermi="['production:order:edit']"
        @click="handleRetryResource"
      >
        重试资源占用
      </el-button>
      <el-button type="primary" @click="dialogVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  getPlanResourceDetail,
  retryPlanCheck,
  retryPlanResources,
  type PlanResourceDetail,
} from '@/api/production/planEntry'
import { PlanKitStatusEnum, PlanReserveStatusEnum } from '@/enums/production'

const props = defineProps<{ visible: boolean; salesOrderId?: number | null }>()
const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'refreshed'): void
}>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (value) => emit('update:visible', value),
})
const loading = ref(false)
const retryingCheck = ref(false)
const retryingResource = ref(false)
const activeTab = ref('kit')
const detail = ref<PlanResourceDetail | null>(null)

const kitTag = computed(() =>
  detail.value?.kitStatus
    ? PlanKitStatusEnum.getTagProps(detail.value.kitStatus as any)
    : { type: 'info' as const }
)
const kitLabel = computed(() =>
  detail.value?.kitStatus ? PlanKitStatusEnum.getLabel(detail.value.kitStatus as any) : '-'
)
const stockTag = computed(() =>
  detail.value?.stockReserveStatus
    ? PlanReserveStatusEnum.getTagProps(detail.value.stockReserveStatus as any)
    : { type: 'info' as const }
)
const stockLabel = computed(() =>
  detail.value?.stockReserveStatus
    ? PlanReserveStatusEnum.getLabel(detail.value.stockReserveStatus as any)
    : '-'
)
const materialTag = computed(() =>
  detail.value?.materialReserveStatus
    ? PlanReserveStatusEnum.getTagProps(detail.value.materialReserveStatus as any)
    : { type: 'info' as const }
)
const materialLabel = computed(() =>
  detail.value?.materialReserveStatus
    ? PlanReserveStatusEnum.getLabel(detail.value.materialReserveStatus as any)
    : '-'
)

const shortageRows = computed<any[]>(() => {
  const rows = detail.value?.shortagePreview?.materialRows
  if (!Array.isArray(rows)) return []
  return rows.filter((row: any) => row?.status === 'shortage')
})

async function loadDetail() {
  if (!props.salesOrderId) {
    detail.value = null
    return
  }
  loading.value = true
  try {
    const response: any = await getPlanResourceDetail(props.salesOrderId)
    detail.value = response?.data ?? null
  } catch (error: any) {
    detail.value = null
    ElMessage.error(error?.msg || error?.message || '加载资源明细失败')
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.visible, props.salesOrderId] as const,
  async ([visible]) => {
    if (visible) await loadDetail()
    else detail.value = null
  },
  { immediate: true }
)

async function handleRetryCheck() {
  if (!props.salesOrderId) return
  retryingCheck.value = true
  try {
    const response: any = await retryPlanCheck(props.salesOrderId)
    detail.value = response?.data ?? detail.value
    ElMessage.success('本单齐套检查已重试')
    emit('refreshed')
  } catch (error: any) {
    ElMessage.error(error?.msg || error?.message || '重试齐套检查失败')
  } finally {
    retryingCheck.value = false
  }
}

async function handleRetryResource() {
  if (!props.salesOrderId) return
  retryingResource.value = true
  try {
    const response: any = await retryPlanResources(props.salesOrderId)
    detail.value = response?.data ?? detail.value
    const result = detail.value
    if (result?.stockReserveError || result?.materialReserveError) {
      ElMessage.warning('部分资源占用仍失败，请查看失败原因')
    } else {
      ElMessage.success('资源占用已重试')
    }
    emit('refreshed')
  } catch (error: any) {
    ElMessage.error(error?.msg || error?.message || '重试资源占用失败')
  } finally {
    retryingResource.value = false
  }
}
</script>

<style scoped>
.inline-note {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
