<template>
  <el-dialog
    v-model="dialogVisible"
    title="提交生产"
    width="980px"
    append-to-body
    destroy-on-close
    class="submit-production-dialog"
  >
    <div v-loading="loading" class="submit-production-body">
      <template v-if="precheck">
        <div class="submit-order-summary">
          <div>
            <strong>{{ precheck.orderNo }}</strong>
            <span>{{ precheck.customerName || '-' }}</span>
          </div>
          <dl>
            <div>
              <dt>交货日期</dt>
              <dd>{{ fmtDate(precheck.deliveryDate) }}</dd>
            </div>
            <div>
              <dt>订单数量</dt>
              <dd>{{ precheck.totalQuantity ?? '-' }}</dd>
            </div>
          </dl>
        </div>
        <div class="submit-check-toolbar">
          <span>先核对提交条件，再查看材料与工程资源准备</span>
          <el-button size="small" :loading="loading" @click="load">重新检查</el-button>
        </div>
        <PlanConversionChecks
          :data="checksData"
          :loading="loading"
          :error="error"
          title="提交检查"
          subtitle="资源提醒不阻断提交生产"
          success-text="可以提交生产"
          blocked-text="暂不能提交"
          conditions-title="提交条件"
          materials-title="材料准备"
          :show-ink="showInk"
          :show-material-calculation="hasPermi('sales:order:view')"
          :material-calculation-disabled="loading || submitting || materialLoading || materialNavigating"
          @material-calculation="openMaterialCalculation"
        />
        <div v-if="confirmationIssues.length" class="submit-version-confirm">
          <el-alert type="warning" :closable="false" show-icon title="规范版本需核对">
            <div
              v-for="(issue, index) in confirmationIssues"
              :key="issueKey(issue, index)"
              class="version-issue"
            >
              <strong>{{ issue.productCode || issue.productName || '产品' }}</strong>
              <span>已发布：{{ issue.latestVersionNo || '—' }}</span>
              <span v-if="issue.unpublishedVersionNo">
                草稿：{{ issue.unpublishedVersionNo }}（未发布）
              </span>
              <span v-if="issue.confirmedVersionNo">
                客户回签：{{ issue.confirmedVersionNo }}
              </span>
              <p>{{ issue.message }}</p>
            </div>
            <el-checkbox v-model="versionConfirmed">
              我已核对，确认按当前已发布版本提交；未发布草稿不生效
            </el-checkbox>
          </el-alert>
        </div>
        <p v-if="precheck.blocked" class="submit-blocked-hint">
          提交条件未通过，请先处理后再提交。
        </p>
        <p v-else class="submit-ready-hint">
          提交生产将自动为每个产品生成生产计划；不预占库存，不固定最终生产数量。规范版本按当前已发布版本锁定。
        </p>
      </template>
      <div v-else-if="!loading && !error" class="submit-empty">提交前检查结果未读取，请重新检查。</div>
    </div>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="handleSubmit">
        提交生产
      </el-button>
    </template>
  </el-dialog>
  <el-dialog v-model="materialPickerVisible" title="选择计算用料的订单产品" width="min(760px, 94vw)" append-to-body>
    <p class="material-picker-hint">各产品按本订单对应明细的数量单独计算。</p>
    <el-table :data="materialItems" row-key="id" size="small" border>
      <el-table-column prop="productCode" label="产品编码" min-width="150" />
      <el-table-column prop="productName" label="产品名称" min-width="150" />
      <el-table-column prop="quantity" label="订单行数量" width="110" />
      <el-table-column prop="unitDesc" label="单位" width="70" />
      <el-table-column label="操作" width="110">
        <template #default="{ row }">
          <el-button link type="primary" :disabled="materialNavigating" @click="navigateToMaterialCalculation(row)">计算用料</el-button>
        </template>
      </el-table-column>
    </el-table>
    <template #footer><el-button @click="materialPickerVisible = false">取消</el-button></template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import { hasPermi } from '@/directives'
import { orderApi } from '@/api/sales/order'
import type { SalesOrderProductVO } from '@/types/sales/order'
import PlanConversionChecks from '@/views/production/order/components/PlanConversionChecks.vue'
import { orderStatusApi, type PlanVersionIssue, type ProductionSubmitPrecheck } from '@/api/sales/orderStatus'
import type { PlanConvertPrecheck } from '@/types/production/order'

interface Props {
  visible: boolean
  orderId?: number | null
}
const props = withDefaults(defineProps<Props>(), { orderId: null })
const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'submitted', result: any): void
}>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (value) => emit('update:visible', value),
})
const loading = ref(false)
const submitting = ref(false)
const error = ref('')
const precheck = ref<ProductionSubmitPrecheck | null>(null)
const versionConfirmed = ref(false)
let loadGeneration = 0
const route = useRoute()
const router = useRouter()
const materialLoading = ref(false)
const materialNavigating = ref(false)
const materialPickerVisible = ref(false)
const materialItems = ref<SalesOrderProductVO[]>([])
const materialDeliveryDate = ref<string | null>(null)
let materialGeneration = 0

const confirmationIssues = computed<PlanVersionIssue[]>(() =>
  (precheck.value?.issues || []).filter((issue) => issue.kind !== 'NO_PUBLISHED'),
)
const checksData = computed<PlanConvertPrecheck | null>(() => {
  const data = precheck.value
  if (!data) return null
  return {
    planId: data.orderId,
    planNo: data.orderNo,
    blocked: data.blocked,
    blockers: data.blockers,
    warnings: data.warnings,
    unverifiedCodes: data.unverifiedCodes,
    resourcesVerified: data.resourcesVerified,
    resourceChecks: data.resourceChecks,
    resourceWarnings: data.resourceWarnings,
    ink: data.ink,
  }
})
const showInk = computed(() => {
  const ink = precheck.value?.ink
  if (!ink) return false
  return !!(
    ink.required ||
    ink.verified === false ||
    (Array.isArray(ink.rows) && ink.rows.length > 0)
  )
})
const canSubmit = computed(
  () =>
    !!precheck.value &&
    !precheck.value.blocked &&
    !loading.value &&
    !submitting.value &&
    !materialLoading.value &&
    !materialNavigating.value &&
    (!confirmationIssues.value.length || versionConfirmed.value),
)

function fmtDate(value?: string | null): string {
  return value ? String(value).slice(0, 10) : '-'
}

function issueKey(issue: PlanVersionIssue, index: number): string {
  return `${issue.kind}-${issue.productId ?? issue.itemId ?? 'x'}-${index}`
}

async function load(): Promise<void> {
  const orderId = props.orderId
  if (!orderId) {
    precheck.value = null
    error.value = '订单参数无效：未登录或订单 ID 缺失'
    return
  }
  const generation = ++loadGeneration
  loading.value = true
  error.value = ''
  precheck.value = null
  versionConfirmed.value = false
  try {
    const response: any = await orderStatusApi.precheckSubmitProduction(Number(orderId))
    if (generation !== loadGeneration) return
    precheck.value = response?.data ?? null
    if (!precheck.value) error.value = '提交前检查结果读取失败，请重新检查'
  } catch (e: any) {
    if (generation !== loadGeneration) return
    error.value = e?.msg || e?.message || '提交前检查读取失败，请重新检查'
  } finally {
    if (generation === loadGeneration) loading.value = false
  }
}

async function openMaterialCalculation(): Promise<void> {
  if (!props.visible || !props.orderId || !precheck.value || loading.value || submitting.value
      || materialLoading.value || materialNavigating.value || !hasPermi('sales:order:view')) return
  const orderId = props.orderId
  const generation = ++materialGeneration
  materialLoading.value = true
  materialItems.value = []
  try {
    const response = await orderApi.getOrder(orderId)
    if (generation !== materialGeneration || !props.visible || props.orderId !== orderId) return
    const order = response.data
    if (!order || String(order.orderId) !== String(orderId)) throw new Error('订单明细读取失败，请重试')
    const items = order.items || []
    if (!items.length || items.some(item => !item.id || (item.orderId != null && String(item.orderId) !== String(orderId))))
      throw new Error('订单无有效产品明细，无法计算用料')
    materialItems.value = items
    materialDeliveryDate.value = order.deliveryDate ? String(order.deliveryDate).slice(0, 10) : null
    if (items.length === 1) await navigateToMaterialCalculation(items[0])
    else materialPickerVisible.value = true
  } catch (e: any) {
    if (generation === materialGeneration) ElMessage.error(e?.msg || e?.message || '订单产品读取失败，请重试')
  } finally {
    if (generation === materialGeneration) materialLoading.value = false
  }
}

async function navigateToMaterialCalculation(item: SalesOrderProductVO): Promise<void> {
  if (!props.visible || !props.orderId || materialNavigating.value || submitting.value
      || !hasPermi('sales:order:view') || !materialItems.value.some(row => String(row.id) === String(item.id))) return
  const orderId = String(props.orderId)
  const returnQuery = { ...route.query }
  materialNavigating.value = true
  try {
    // 来源历史记录携带订单ID，浏览器后退/计算页返回都能重新打开原提交弹窗。
    await router.replace({ path: '/sales/order', query: { ...returnQuery, resumeSubmitProduction: orderId } })
    materialPickerVisible.value = false
    dialogVisible.value = false
    const failure = await router.push({ path: '/production-material/calculation', query: {
      sourceType: 'salesOrder', orderId, itemId: String(item.id),
      ...(materialDeliveryDate.value ? { demandDate: materialDeliveryDate.value } : {}),
    } })
    if (failure) throw new Error('未能打开用料计算，请重试')
  } catch (e: any) {
    dialogVisible.value = true
    void router.replace({ path: '/sales/order', query: returnQuery })
    ElMessage.error(e?.message || '无法打开用料计算，请重试')
  } finally {
    materialNavigating.value = false
  }
}

async function handleSubmit(): Promise<void> {
  if (!canSubmit.value || !props.orderId || !precheck.value) return
  submitting.value = true
  error.value = ''
  try {
    const response: any = await orderStatusApi.submitProduction(
      Number(props.orderId),
      confirmationIssues.value.length > 0 && versionConfirmed.value,
    )
    const result = response?.data
    ElMessage.success(
      result?.alreadySubmitted
        ? '该订单已提交生产，已存在生产计划，未重复生成'
        : `提交生产成功，已生成生产计划 ${result?.planCount ?? 0} 张`,
    )
    emit('submitted', result)
    dialogVisible.value = false
  } catch (e: any) {
    error.value = e?.msg || e?.message || '提交生产失败'
    ElMessage.error(error.value)
  } finally {
    submitting.value = false
  }
}

watch(
  () => [props.visible, props.orderId] as const,
  ([visible]) => {
    materialGeneration++
    materialLoading.value = false
    materialPickerVisible.value = false
    materialItems.value = []
    if (visible) void load()
    else {
      loadGeneration++
      precheck.value = null
      error.value = ''
      versionConfirmed.value = false
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.material-picker-hint {
  margin: 0 0 12px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.submit-production-body {
  min-height: 180px;
}
.submit-order-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 16px;
  background: var(--el-fill-color-extra-light);
  border-radius: 8px;
  margin-bottom: 16px;
}
.submit-order-summary > div {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}
.submit-order-summary strong {
  font-size: 16px;
}
.submit-order-summary span,
.submit-order-summary dt {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.submit-order-summary dl {
  display: flex;
  gap: 24px;
  margin: 0;
  flex-shrink: 0;
}
.submit-order-summary dd {
  margin: 6px 0 0;
  font-size: 18px;
  font-weight: 600;
  text-align: right;
}
.submit-check-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.submit-version-confirm {
  margin: 12px 0;
}
.submit-version-confirm .el-alert__content {
  width: 100%;
}
.version-issue {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
  font-size: 12px;
  line-height: 1.7;
}
.version-issue p {
  flex-basis: 100%;
  margin: 0;
  color: var(--el-text-color-secondary);
}
.submit-blocked-hint {
  margin: 8px 0;
  color: var(--el-color-danger);
  font-size: 12px;
}
.submit-ready-hint {
  margin: 8px 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.submit-error {
  margin-bottom: 8px;
  color: var(--el-color-danger);
  font-size: 12px;
}
.submit-empty {
  padding: 16px 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
