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
      <div v-if="skippableFailed.length" class="start-skip">
        <b>网版/刀模跳过申请</b>
        <p class="skip-tip">未通过项需勾选并填写原因，提交后进入待审核；审核通过后自动开工。</p>
        <div
          v-for="item in skippableFailed"
          v-show="!hasOpenSkip(item.code)"
          :key="item.code"
          class="skip-row"
        >
          <el-checkbox
            v-model="skipForm[item.code].checked"
            v-hasPermi="['production:order:start:skip:apply']"
          >
            申请跳过{{ item.label }}
          </el-checkbox>
          <el-input
            v-model="skipForm[item.code].reason"
            type="textarea"
            :rows="2"
            maxlength="500"
            :placeholder="`请填写跳过${item.label}的原因`"
            style="flex: 1; min-width: 240px"
          />
          <el-button
            type="warning"
            :loading="applying === item.code"
            v-hasPermi="['production:order:start:skip:apply']"
            @click="applySkip(item)"
            >提交申请</el-button
          >
        </div>
      </div>
      <div v-if="skips.length" class="start-skip">
        <b>跳过申请记录</b>
        <div v-for="skip in skips" :key="skip.skipId" class="skip-record">
          <el-tag size="small" :type="statusType(skip.status)">{{ statusLabel(skip.status) }}</el-tag>
          <span>{{ checkLabel(skip.checkCode) }}</span>
          <span>申请人：{{ skip.applicantName || '-' }}</span>
          <span>申请时间：{{ skip.applyTime || '—' }}</span>
          <span>原因：{{ skip.reason }}</span>
          <span v-if="skip.consumedTime">已用于开工：{{ skip.consumedTime }}</span>
          <span v-if="skip.approverName">审核人：{{ skip.approverName }}</span>
          <span v-if="skip.approveTime">审核时间：{{ skip.approveTime }}</span>
          <span v-if="skip.approveRemark">审核意见：{{ skip.approveRemark }}</span>
          <template v-if="skip.status === ProductionStartSkipStatusEnum.PENDING.value">
            <el-button
              size="small"
              type="success"
              v-hasPermi="['production:order:start:skip:approve']"
              @click="approveSkip(skip)"
              >通过</el-button
            >
            <el-button
              size="small"
              type="danger"
              plain
              v-hasPermi="['production:order:start:skip:approve']"
              @click="rejectSkip(skip)"
              >驳回</el-button
            >
          </template>
        </div>
      </div>
    </template>
  </section>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  applyStartSkip,
  approveStartSkip,
  previewStart,
  rejectStartSkip,
  startSkipList,
  type ProductionStartPreview,
  type ProductionStartSkip,
} from '@/api/production/order'
import { ProductionMaterialStatusEnum } from '@/enums/production/WorkOrderEnum'
import { ProductionStartSkipStatusEnum } from '@/enums/production/ProductionStartSkipStatusEnum'
import type { ProductionOrderVO } from '@/types/production/order'
const props = defineProps<{ order: ProductionOrderVO }>()
const emit = defineEmits<{ ready: [ready: boolean]; started: [] }>()
const data = ref<ProductionStartPreview | null>(null)
const skips = ref<ProductionStartSkip[]>([])
const applying = ref('')
const skipForm = reactive<Record<string, { checked: boolean; reason: string }>>({
  SCREEN: { checked: false, reason: '' },
  DIE: { checked: false, reason: '' },
})
const loading = ref(false)
const error = ref('')
let sequence = 0
const summary = computed(() => data.value?.order || props.order)
const skippableFailed = computed(() =>
  (data.value?.conditions || []).filter(
    (item) => !item.passed && (item.code === 'SCREEN' || item.code === 'DIE')
  )
)
const warnings = computed(() => {
  const values = [...(data.value?.warnings || [])]
  if (summary.value.materialStatus !== ProductionMaterialStatusEnum.PICKED.value)
    values.unshift('领料尚未完成，请按需另行领料。')
  return values
})
function statusLabel(status: number) {
  return ProductionStartSkipStatusEnum.getLabel(status)
}
function statusType(status: number) {
  return ProductionStartSkipStatusEnum.getTagProps(status).type || 'info'
}
function checkLabel(code: string) {
  return code === 'SCREEN' ? '网版' : code === 'DIE' ? '刀模' : code
}
function hasOpenSkip(code: string) {
  return skips.value.some(
    (skip) => skip.checkCode === code && !skip.consumedTime && skip.status !== ProductionStartSkipStatusEnum.REJECTED.value
  )
}
async function load() {
  const current = ++sequence
  const id = String(props.order.orderId)
  data.value = null; skips.value = []; error.value = ''; loading.value = true; emit('ready', false)
  for (const form of Object.values(skipForm)) { form.checked = false; form.reason = '' }
  try {
    const response = await previewStart(id)
    if (current !== sequence) return
    if (!response.data || typeof response.data.blocked !== 'boolean' || String(response.data.order?.orderId) !== id || !response.data.conditions?.length)
      throw new Error('开工检查结果不完整，请重新检查')
    data.value = response.data
    const list = await startSkipList(id)
    if (current !== sequence) return
    skips.value = list?.data || []
    emit('ready', !response.data.blocked)
  } catch (cause: any) {
    if (current === sequence) error.value = cause?.message || '开工检查失败，请重试'
  } finally { if (current === sequence) loading.value = false }
}
async function applySkip(item: { code: string; label: string }) {
  const form = skipForm[item.code]
  if (!form?.checked) { ElMessage.warning(`请先勾选申请跳过${item.label}`); return }
  const reason = form.reason.trim()
  if (!reason) { ElMessage.warning(`请填写跳过${item.label}的原因`); return }
  applying.value = item.code
  try {
    await applyStartSkip(String(props.order.orderId), { checkCode: item.code, reason })
    ElMessage.success('跳过申请已提交，等待审核')
    form.checked = false; form.reason = ''
    await load()
  } catch (cause: any) {
    ElMessage.error(cause?.message || '跳过申请提交失败')
  } finally { applying.value = '' }
}
async function approveSkip(skip: ProductionStartSkip) {
  try {
    const { value } = await ElMessageBox.prompt('审核意见（选填）', '审核通过跳过申请', {
      confirmButtonText: '审核通过',
      cancelButtonText: '取消',
      inputPlaceholder: '选填',
    })
    const response = await approveStartSkip(skip.skipId, value || '')
    ElMessage.success(response?.data ? '审核通过并已自动开工' : '审核通过，等待其他项审核')
    if (response?.data) emit('started')
  } catch (cause: any) {
    if (cause !== 'cancel' && cause !== 'close') ElMessage.error(cause?.message || '审核失败')
  } finally { await load() }
}
async function rejectSkip(skip: ProductionStartSkip) {
  try {
    const { value } = await ElMessageBox.prompt('驳回原因（必填）', '驳回跳过申请', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '请填写驳回原因',
      inputValidator: (value: string) => (value?.trim() ? true : '请填写驳回原因'),
    })
    await rejectStartSkip(skip.skipId, value.trim())
    ElMessage.success('已驳回，申请人可重新提交')
  } catch (cause: any) {
    if (cause !== 'cancel' && cause !== 'close') ElMessage.error(cause?.message || '驳回失败')
  } finally { await load() }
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
.start-skip { margin-top: 10px; padding: 10px 12px; background: #f5f7fa; border-radius: 6px; font-size: 12px; }
.skip-tip { margin: 4px 0 8px; color: #909399; }
.skip-row { display: flex; align-items: flex-start; gap: 8px; margin-top: 6px; flex-wrap: wrap; }
.skip-record { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 6px; }
</style>
