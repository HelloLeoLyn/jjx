<template>
  <el-dialog
    :model-value="modelValue"
    title="开工跳过审核"
    width="760px"
    append-to-body
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="review-head">
      <span>工单：{{ orderNo || orderId }}</span>
      <el-button link type="primary" :loading="loading" @click="load">刷新</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <el-empty v-else-if="!loading && !skips.length" description="暂无跳过申请" />
    <div v-else v-loading="loading" class="review-list">
      <div v-for="skip in skips" :key="skip.skipId" class="review-row">
        <div class="review-line">
          <el-tag size="small" :type="statusType(skip.status)">{{ statusLabel(skip.status) }}</el-tag>
          <strong>{{ checkLabel(skip.checkCode) }}</strong>
          <span>申请人：{{ skip.applicantName || '-' }}</span>
          <span>申请时间：{{ skip.applyTime || '-' }}</span>
        </div>
        <div class="review-line">原因：{{ skip.reason }}</div>
        <div v-if="skip.approverName || skip.approveTime || skip.approveRemark" class="review-line">
          <span v-if="skip.approverName">审核人：{{ skip.approverName }}</span>
          <span v-if="skip.approveTime">审核时间：{{ skip.approveTime }}</span>
          <span v-if="skip.approveRemark">审核意见：{{ skip.approveRemark }}</span>
        </div>
        <div v-if="skip.status === ProductionStartSkipStatusEnum.PENDING.value" class="review-actions">
          <el-button v-hasPermi="['production:order:start:skip:approve']" size="small" type="success" :loading="reviewing === skip.skipId" @click="approve(skip)">通过</el-button>
          <el-button v-hasPermi="['production:order:start:skip:approve']" size="small" type="danger" plain :loading="reviewing === skip.skipId" @click="reject(skip)">驳回</el-button>
        </div>
      </div>
    </div>
  </el-dialog>
</template>
<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  approveStartSkip,
  rejectStartSkip,
  startSkipList,
  type ProductionStartSkip,
} from '@/api/production/order'
import { ProductionStartSkipStatusEnum } from '@/enums/production/ProductionStartSkipStatusEnum'

const props = defineProps<{ modelValue: boolean; orderId: number | string; orderNo?: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; started: [] }>()
const loading = ref(false)
const reviewing = ref<number | null>(null)
const skips = ref<ProductionStartSkip[]>([])
const error = ref('')
let sequence = 0

function statusLabel(status: number) {
  return ProductionStartSkipStatusEnum.getLabel(status)
}
function statusType(status: number) {
  return ProductionStartSkipStatusEnum.getTagProps(status).type || 'info'
}
function checkLabel(code: string) {
  return code === 'SCREEN' ? '网版' : code === 'DIE' ? '刀模' : code
}
async function load() {
  const current = ++sequence
  loading.value = true
  skips.value = []
  error.value = ''
  try {
    const response = await startSkipList(String(props.orderId))
    if (current === sequence) skips.value = response.data || []
  } catch (cause: any) {
    if (current === sequence) error.value = cause?.message || '加载跳过申请失败'
  } finally {
    if (current === sequence) loading.value = false
  }
}
async function approve(skip: ProductionStartSkip) {
  try {
    const { value } = await ElMessageBox.prompt('审核意见（选填）', '审核通过跳过申请', {
      confirmButtonText: '审核通过',
      cancelButtonText: '取消',
      inputPlaceholder: '选填',
    })
    reviewing.value = skip.skipId
    const response = await approveStartSkip(skip.skipId, value || '')
    ElMessage.success(response?.data ? '审核通过并已自动开工' : '审核通过，等待其他项审核')
    if (response?.data) emit('started')
    await load()
  } catch (cause: any) {
    if (cause !== 'cancel' && cause !== 'close') ElMessage.error(cause?.message || '审核失败')
  } finally {
    reviewing.value = null
  }
}
async function reject(skip: ProductionStartSkip) {
  try {
    const { value } = await ElMessageBox.prompt('驳回原因（必填）', '驳回跳过申请', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '请填写驳回原因',
      inputValidator: (value: string) => (value?.trim() ? true : '请填写驳回原因'),
    })
    reviewing.value = skip.skipId
    await rejectStartSkip(skip.skipId, value.trim())
    ElMessage.success('已驳回，申请人可重新提交')
    await load()
  } catch (cause: any) {
    if (cause !== 'cancel' && cause !== 'close') ElMessage.error(cause?.message || '驳回失败')
  } finally {
    reviewing.value = null
  }
}
watch(
  () => [props.modelValue, props.orderId] as const,
  ([visible]) => {
    if (visible) void load()
    else { sequence++; skips.value = []; loading.value = false }
  },
  { immediate: true }
)
</script>
<style scoped>
.review-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; font-size: 13px; }
.review-list { display: flex; flex-direction: column; gap: 10px; max-height: 55vh; overflow: auto; }
.review-row { padding: 10px 12px; border: 1px solid #e4e7ed; border-radius: 6px; font-size: 13px; line-height: 1.8; }
.review-line { display: flex; gap: 10px; flex-wrap: wrap; align-items: center; }
.review-actions { margin-top: 6px; }
</style>
