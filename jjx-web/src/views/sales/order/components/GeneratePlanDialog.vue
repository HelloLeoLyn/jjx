<template>
  <el-dialog v-model="dialogVisible" title="生成生产计划" width="600px">
    <el-descriptions :column="2" border size="small">
      <el-descriptions-item label="订单号">{{ order?.orderNo || '-' }}</el-descriptions-item>
      <el-descriptions-item label="客户">{{ order?.customerName || '-' }}</el-descriptions-item>
      <el-descriptions-item label="订单金额">{{ fmt(order?.finalAmount) }}</el-descriptions-item>
      <el-descriptions-item label="交货日期">{{ order?.deliveryDate || '-' }}</el-descriptions-item>
    </el-descriptions>
    <el-alert type="info" :closable="false" style="margin-top: 12px"
      title="客户回签确认后才能生成生产计划。计划需在生产订单的计划视图审批，生成计划不会改变订单确认状态。" />
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="loading" @click="handleGenerate">确定生成</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { orderStatusApi } from '@/api/sales/orderStatus'

const props = defineProps<{ visible: boolean; order?: any }>()
const emit = defineEmits<{ (e: 'update:visible', value: boolean): void; (e: 'success'): void }>()
const dialogVisible = computed({
  get: () => props.visible,
  set: (value) => emit('update:visible', value),
})
const loading = ref(false)
function fmt(value?: number | string | null): string {
  if (value == null || value === '') return '-'
  const amount = Number(value)
  return Number.isFinite(amount) ? amount.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : String(value)
}
async function handleGenerate() {
  if (!props.order?.orderId) return
  loading.value = true
  try {
    await orderStatusApi.generatePlan(props.order.orderId)
    ElMessage.success('生产计划已生成，请到生产订单的计划视图审批')
    dialogVisible.value = false
    emit('success')
  } catch (error: any) {
    ElMessage.error(error?.message || '生成生产计划失败')
  } finally { loading.value = false }
}
</script>
