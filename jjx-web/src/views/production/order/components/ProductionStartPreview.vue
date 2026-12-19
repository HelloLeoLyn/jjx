<template>
  <section class="start-preview" aria-label="开工检查" v-loading="loading">
    <el-descriptions :column="2" border size="small">
      <el-descriptions-item label="产品">{{ summary.productCode || '—' }} · {{ summary.productName || '—' }}</el-descriptions-item>
      <el-descriptions-item label="计划数量">{{ summary.plannedQuantity ?? '—' }} {{ summary.productUnit || '' }}</el-descriptions-item>
      <el-descriptions-item label="计划日期">{{ summary.planStartDate || '—' }} 至 {{ summary.planEndDate || '—' }}</el-descriptions-item>
      <el-descriptions-item label="作业规范">{{ data?.workSpecVersionNo || (summary.workSpecVersionId ? `版本ID ${summary.workSpecVersionId}` : '未绑定') }}</el-descriptions-item>
      <el-descriptions-item label="领料状态">{{ summary.materialStatus == null ? '未核验' : ProductionMaterialStatusEnum.getLabel(summary.materialStatus) || '未核验' }}</el-descriptions-item>
    </el-descriptions>
    <div class="check-heading"><b>开工条件</b><el-button link type="primary" :loading="loading" @click="load">重新检查</el-button></div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <p v-else-if="loading">正在检查开工条件…</p>
    <template v-else-if="data">
      <div v-for="item in data.conditions" :key="item.code" class="check-row" :class="{ blocker: !item.passed }">
        <el-tag size="small" :type="item.passed ? 'success' : 'danger'">{{ item.passed ? '通过' : '需处理' }}</el-tag>
        <span>{{ item.label }}</span><span v-if="!item.passed">{{ item.message }}</span>
      </div>
      <div v-if="warnings.length" class="start-warnings" role="status">
        <b>准备提醒（不阻断开工）</b>
        <p v-for="message in warnings" :key="message">{{ message }}</p>
      </div>
    </template>
  </section>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { previewStart, type ProductionStartPreview } from '@/api/production/order'
import { ProductionMaterialStatusEnum } from '@/enums/production/WorkOrderEnum'
import type { ProductionOrderVO } from '@/types/production/order'
const props = defineProps<{ order: ProductionOrderVO }>()
const emit = defineEmits<{ ready: [ready: boolean] }>()
const data = ref<ProductionStartPreview | null>(null)
const loading = ref(false)
const error = ref('')
let sequence = 0
const summary = computed(() => data.value?.order || props.order)
const warnings = computed(() => {
  const values = [...(data.value?.warnings || [])]
  if (summary.value.materialStatus !== ProductionMaterialStatusEnum.PICKED.value)
    values.unshift('领料尚未完成，请按需另行领料。')
  return values
})
async function load() {
  const current = ++sequence
  const id = String(props.order.orderId)
  data.value = null; error.value = ''; loading.value = true; emit('ready', false)
  try {
    const response = await previewStart(id)
    if (current !== sequence) return
    if (!response.data || typeof response.data.blocked !== 'boolean' || String(response.data.order?.orderId) !== id || !response.data.conditions?.length)
      throw new Error('开工检查结果不完整，请重新检查')
    data.value = response.data
    emit('ready', !response.data.blocked)
  } catch (cause: any) {
    if (current === sequence) error.value = cause?.message || '开工检查失败，请重试'
  } finally { if (current === sequence) loading.value = false }
}
watch(() => props.order.orderId, load, { immediate: true })
onBeforeUnmount(() => { sequence++; emit('ready', false) })
</script>
<style scoped>
.start-preview { margin: 12px 0; }
.check-heading { display: flex; align-items: center; justify-content: space-between; margin-top: 10px; }
.check-row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 5px 0; font-size: 13px; }
.blocker { color: var(--el-color-danger); }
.start-warnings { padding: 10px 12px; margin-top: 8px; background: var(--el-color-warning-light-9); border-radius: 6px; font-size: 12px; }
.start-warnings p { margin: 5px 0 0; line-height: 1.6; }
</style>
