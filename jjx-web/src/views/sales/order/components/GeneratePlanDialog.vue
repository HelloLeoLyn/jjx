<template>
  <el-dialog v-model="dialogVisible" title="生成生产计划" width="620px">
    <el-descriptions :column="2" border size="small">
      <el-descriptions-item label="订单号">{{ order?.orderNo || '-' }}</el-descriptions-item>
      <el-descriptions-item label="客户">{{ order?.customerName || '-' }}</el-descriptions-item>
      <el-descriptions-item label="订单金额">{{ fmt(order?.finalAmount) }}</el-descriptions-item>
      <el-descriptions-item label="交货日期">{{ order?.deliveryDate || '-' }}</el-descriptions-item>
    </el-descriptions>
    <el-alert type="info" :closable="false" style="margin-top: 12px"
      title="客户回签确认后才能生成生产计划。计划需在生产订单的计划视图审批，生成计划不会改变订单确认状态。" />
    <el-alert
      v-if="issues.length"
      :type="blocked ? 'error' : 'warning'"
      :closable="false"
      show-icon
      style="margin-top: 12px"
      :title="blocked ? '当前不能生成生产计划' : '排产前需二次确认'"
    >
      <ul class="issue-list">
        <li v-for="(issue, index) in issues" :key="issue.kind + '-' + (issue.itemId ?? index) + '-' + index">
          {{ issue.message }}
        </li>
      </ul>
    </el-alert>
    <div v-if="needsConfirm && !blocked" class="confirm-note">
      二次确认后按各产品当前最新已发布版本锁定并写入生产计划，确认人/时间记录在计划备注。
    </div>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="loading || checkLoading" :disabled="blocked" @click="handleGenerate">
        {{ needsConfirm && !blocked ? '确认并生成' : '确定生成' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderStatusApi, type PlanVersionCheck } from '@/api/sales/orderStatus'

const props = defineProps<{ visible: boolean; order?: any }>()
const emit = defineEmits<{ (e: 'update:visible', value: boolean): void; (e: 'success'): void }>()
const dialogVisible = computed({
  get: () => props.visible,
  set: (value) => emit('update:visible', value),
})
const loading = ref(false)
const checkLoading = ref(false)
const checkResult = ref<PlanVersionCheck | null>(null)
const issues = computed(() => checkResult.value?.issues ?? [])
const blocked = computed(() => !!checkResult.value?.blocked)
const needsConfirm = computed(() => !!checkResult.value?.requiresConfirmation)

function fmt(value?: number | string | null): string {
  if (value == null || value === '') return '-'
  const amount = Number(value)
  return Number.isFinite(amount) ? amount.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : String(value)
}

async function loadCheck() {
  if (!props.order?.orderId) {
    checkResult.value = null
    return
  }
  checkLoading.value = true
  try {
    const result = await orderStatusApi.planVersionCheck(props.order.orderId)
    checkResult.value = result?.data ?? null
  } catch (error) {
    console.warn('排产版本检查失败', error)
    checkResult.value = null
  } finally {
    checkLoading.value = false
  }
}

watch(
  () => props.visible,
  async (visible) => {
    if (visible) await loadCheck()
    else checkResult.value = null
  },
  { immediate: true }
)

async function handleGenerate() {
  if (!props.order?.orderId) return
  if (checkResult.value == null) await loadCheck()
  if (blocked.value) {
    ElMessage.error('存在不能排产的问题，请先处理后再生成')
    return
  }
  let confirmVersion = false
  if (needsConfirm.value) {
    try {
      await ElMessageBox.confirm(
        issues.value.map((issue) => issue.message).join('\n'),
        '排产版本二次确认',
        {
          confirmButtonText: '确认按最新版本排产',
          cancelButtonText: '取消',
          type: 'warning',
        }
      )
      confirmVersion = true
    } catch {
      return
    }
  }
  loading.value = true
  try {
    if (confirmVersion) await orderStatusApi.generatePlan(props.order.orderId, true)
    else await orderStatusApi.generatePlan(props.order.orderId)
    ElMessage.success('生产计划已生成，请到生产订单的计划视图审批')
    dialogVisible.value = false
    emit('success')
  } catch (error: any) {
    ElMessage.error(error?.message || '生成生产计划失败')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.issue-list {
  margin: 4px 0 0;
  padding-left: 18px;
  line-height: 1.6;
}
.confirm-note {
  margin-top: 10px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
</style>
