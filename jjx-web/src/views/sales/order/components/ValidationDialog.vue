<template>
  <el-dialog
    v-model="visible"
    :title="`订单交接确认 - ${orderNo}`"
    width="1200"
    :close-on-click-modal="false"
    :close-on-press-escape="false"
    :show-close="false"
    destroy-on-close
  >
    <el-alert
      v-if="preview?.errors?.length"
      type="error"
      :closable="false"
      show-icon
      title="商务字段需要先补全"
      class="business-alert"
    >
      <div v-for="(item, index) in preview.errors" :key="index">{{ item }}</div>
    </el-alert>
    <el-alert
      v-else
      type="info"
      :closable="false"
      show-icon
      title="工程资料不阻断商务提交；审核通过后按下方勾选派发工程规范任务/生成打样单。"
      class="business-alert"
    />

    <el-table v-loading="loading" :data="rows" border size="small">
      <el-table-column label="产品" min-width="170">
        <template #default="{ row }">
          <div>{{ row.productCode || '—' }}</div>
          <div class="sub-line">{{ row.productName }}</div>
        </template>
      </el-table-column>
      <el-table-column label="数量" width="90" align="center" prop="quantity" />
      <el-table-column label="规范状态" width="130" align="center">
        <template #default="{ row }">
          <el-tag :type="specTagType(row.specStatus)">{{ row.specStatusLabel }}</el-tag>
          <div v-if="row.specVersionNo" class="sub-line">{{ row.specVersionNo }}</div>
        </template>
      </el-table-column>
      <el-table-column label="是否打样" width="160" align="center">
        <template #default="{ row }">
          <el-checkbox
            :model-value="row.needSample === 1"
            :disabled="row.needSample === 2"
            @update:model-value="(value: boolean | string | number) => onSampleChange(row, Boolean(value))"
            >需打样</el-checkbox
          >
          <div v-if="row.needSample === 2" class="sub-line">已生成样品单</div>
          <div v-else-if="row.needSample === -1" class="sub-line error-text">生成失败，可重试</div>
          <div v-else class="sub-line">
            系统建议：{{ row.sampleSuggestion === 1 ? '需打样' : '不需要' }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="承接组 / 人" min-width="200">
        <template #default="{ row }">
          <el-select
            v-model="row.engineerId"
            filterable
            clearable
            placeholder="默认按责任矩阵"
            :loading="engineersLoading"
            style="width: 100%"
            @change="(value: number | null) => onEngineerChange(row, value)"
          >
            <el-option
              v-for="user in engineers"
              :key="user.userId"
              :label="`${user.name}（${user.userName}）`"
              :value="user.userId"
            />
          </el-select>
          <div class="sub-line">{{ row.groupKey || '—' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="期望时间" width="110" align="center">
        <template #default="{ row }">{{ row.expectDate || '—' }}</template>
      </el-table-column>
    </el-table>

    <el-alert
      v-if="preview?.order?.workItemDispatchError"
      type="error"
      :closable="false"
      show-icon
      class="retry-alert"
      :title="`工程任务派发失败：${preview.order.workItemDispatchError}`"
    >
      <el-button type="primary" link :loading="retryingWorkItems" @click="retryWorkItems">重试派发</el-button>
    </el-alert>

    <el-alert
      v-if="preview?.order?.sampleCreateError"
      type="warning"
      :closable="false"
      show-icon
      class="retry-alert"
      :title="`上次生成样品单失败：${preview.order.sampleCreateError}`"
    >
      <el-button type="primary" link :loading="retrying" @click="retrySamples">重试生成</el-button>
    </el-alert>

    <div v-if="asyncEvents.length" class="async-events">
      <div class="async-title">审核后处理</div>
      <div v-for="event in asyncEvents" :key="event.id" class="async-line">
        <span class="async-name">{{ event.eventName }}</span>
        <el-tag :type="AsyncEventStatusEnum.getTagProps(event.status).type" size="small">
          {{ AsyncEventStatusEnum.getLabel(event.status) }}
        </el-tag>
        <span v-if="event.lastError" class="error-text">{{ event.lastError }}</span>
        <span v-if="event.retryCount" class="sub-line">已重试 {{ event.retryCount }} 次</span>
      </div>
      <el-button
        v-if="hasAsyncFailed"
        type="primary"
        link
        :loading="retryingAsyncEvents"
        @click="retryAsyncEvents"
      >
        重试失败项
      </el-button>
    </div>

    <el-card shadow="never" class="summary-card">
      <div class="summary-line">
        审核通过后将派发：工程规范 <b>{{ preview?.summary?.specCount ?? 0 }}</b> 条、打样
        <b>{{ sampleCount }}</b> 条
        <span v-if="preview?.summary?.failedCount" class="error-text">
          （{{ preview.summary.failedCount }} 条打样待重试）
        </span>
      </div>
      <el-input
        v-model="note"
        type="textarea"
        :rows="3"
        maxlength="500"
        show-word-limit
        placeholder="交接说明（选填）：把工程要做的事一次讲清"
      />
    </el-card>

    <template #footer>
      <div class="dialog-footer">
        <el-button @click="handleCancel" :disabled="loading || submitting">取消</el-button>
        <el-button @click="save(false)" :loading="saving" :disabled="loading || submitting">仅保存</el-button>
        <el-button type="primary" @click="save(true)" :loading="submitting" :disabled="loading || saving">
          {{ isResubmit ? '重新提交' : '保存并提交审核' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { orderHandoverApi } from '@/api/sales/handover'
import { orderStatusApi } from '@/api/sales/orderStatus'
import type { HandoverEngineer, OrderHandoverItem, OrderHandoverPreview } from '@/types/sales/handover'
import { AsyncEventStatusEnum } from '@/enums/system/AsyncEventEnum'

const props = defineProps<{
  modelValue: boolean
  orderId: number
  orderNo: string
  mode?: 'submit' | 'resubmit'
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  success: []
  cancel: []
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
const isResubmit = computed(() => props.mode === 'resubmit')

const loading = ref(false)
const saving = ref(false)
const submitting = ref(false)
const retrying = ref(false)
const retryingWorkItems = ref(false)
const retryingAsyncEvents = ref(false)
const preview = ref<OrderHandoverPreview | null>(null)
const rows = ref<OrderHandoverItem[]>([])
const note = ref('')
const engineers = ref<HandoverEngineer[]>([])
const engineersLoading = ref(false)

const sampleCount = computed(() => rows.value.filter((row) => row.needSample === 1).length)
const asyncEvents = computed(() => preview.value?.asyncEvents ?? [])
const hasAsyncFailed = computed(() =>
  asyncEvents.value.some((event) => event.status === AsyncEventStatusEnum.FAILED.value),
)

function specTagType(status: string) {
  if (status === 'AVAILABLE') return 'success'
  if (status === 'NEED_CHANGE') return 'warning'
  return 'danger'
}

function onSampleChange(row: OrderHandoverItem, value: boolean) {
  row.needSample = value ? 1 : 0
}

function onEngineerChange(row: OrderHandoverItem, userId: number | null) {
  const user = engineers.value.find((item) => item.userId === userId)
  row.engineerName = user ? user.name : null
}

function handleCancel() {
  if (loading.value || saving.value || submitting.value) return
  visible.value = false
  emit('cancel')
}

async function loadEngineers() {
  if (engineers.value.length || engineersLoading.value) return
  engineersLoading.value = true
  try {
    const res = await orderHandoverApi.engineers()
    engineers.value = res.data ?? []
  } catch (error) {
    console.error('加载工程人员失败', error)
  } finally {
    engineersLoading.value = false
  }
}

async function load() {
  loading.value = true
  try {
    await loadEngineers()
    const res = await orderHandoverApi.preview(props.orderId)
    preview.value = res.data ?? null
    rows.value = (res.data?.items ?? []).map((item) => ({ ...item }))
    note.value = res.data?.order?.handoverNote ?? ''
  } catch (error) {
    console.error('加载订单交接确认失败', error)
    ElMessage.error('加载订单交接确认失败')
  } finally {
    loading.value = false
  }
}

async function save(submit: boolean) {
  if (preview.value?.errors?.length) {
    ElMessage.error(`商务字段需要先补全：${preview.value.errors.join('；')}`)
    return
  }
  if (submit) submitting.value = true
  else saving.value = true
  try {
    await orderHandoverApi.save(props.orderId, {
      note: note.value,
      items: rows.value.map((row) => ({
        itemId: row.itemId,
        needSample: row.needSample === 1 ? 1 : 0,
        engineerId: row.engineerId ?? null,
        engineerName: row.engineerName ?? null,
      })),
    })
    if (submit) {
      if (isResubmit.value) {
        await orderStatusApi.resubmit(props.orderId)
        ElMessage.success('订单交接确认已保存并重新提交审核')
      } else {
        await orderStatusApi.submitOrderReview(props.orderId)
        ElMessage.success('订单交接确认已保存并提交审核')
      }
      visible.value = false
      emit('success')
    } else {
      ElMessage.success('订单交接确认已保存')
      await load()
    }
  } catch (error) {
    console.error('保存订单交接确认失败', error)
    ElMessage.error(submit ? (isResubmit.value ? '重新提交失败' : '提交审核失败') : '保存订单交接确认失败')
  } finally {
    saving.value = false
    submitting.value = false
  }
}

async function retryWorkItems() {
  retryingWorkItems.value = true
  try {
    const res = await orderHandoverApi.retryWorkItems(props.orderId)
    preview.value = res.data ?? preview.value
    rows.value = (res.data?.items ?? rows.value).map((item) => ({ ...item }))
    ElMessage.success('已重试派发工程任务')
  } catch (error) {
    console.error('重试派发工程任务失败', error)
    ElMessage.error('重试派发工程任务失败')
  } finally {
    retryingWorkItems.value = false
  }
}

async function retryAsyncEvents() {
  retryingAsyncEvents.value = true
  try {
    const res = await orderHandoverApi.retryAsyncEvents(props.orderId)
    preview.value = res.data ?? preview.value
    rows.value = (res.data?.items ?? rows.value).map((item) => ({ ...item }))
    ElMessage.success('已重试审核后处理失败项')
  } catch (error) {
    console.error('重试审核后处理失败项失败', error)
    ElMessage.error('重试审核后处理失败项失败')
  } finally {
    retryingAsyncEvents.value = false
  }
}

async function retrySamples() {
  retrying.value = true
  try {
    const res = await orderHandoverApi.retrySamples(props.orderId)
    preview.value = res.data ?? preview.value
    rows.value = (res.data?.items ?? rows.value).map((item) => ({ ...item }))
    ElMessage.success('已重试生成样品单')
  } catch (error) {
    console.error('重试生成样品单失败', error)
    ElMessage.error('重试生成样品单失败')
  } finally {
    retrying.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) load()
    else {
      preview.value = null
      rows.value = []
      note.value = ''
    }
  },
  { immediate: true }
)

defineExpose({
  rows,
  note,
  preview,
  loading,
  saving,
  submitting,
  sampleCount,
  asyncEvents,
  hasAsyncFailed,
  save,
  retrySamples,
  retryWorkItems,
  retryAsyncEvents,
})
</script>

<style scoped lang="scss">
.business-alert,
.retry-alert {
  margin-bottom: 12px;
}

.async-events {
  margin-bottom: 12px;
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  background: #fafafa;
}

.async-title {
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
}

.async-line {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 12px;
  line-height: 1.8;
}

.summary-card {
  margin-top: 16px;
}

.summary-line {
  margin-bottom: 10px;
  font-size: 14px;
}

.sub-line {
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}

.error-text {
  color: #f56c6c;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}
</style>
