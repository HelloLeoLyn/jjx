<template>
  <div class="table-actions">
    <el-space :size="4">
      <!-- 生产履历（P4-C：只读时间线） -->
      <el-tooltip content="生产履历" placement="top">
        <el-button
          type="primary"
          size="small"
          icon="Tickets"
          v-hasPermi="['production:order:view']"
          circle
          @click="handleProductionTrace"
        />
      </el-tooltip>

      <!-- 编辑按钮 -->
      <el-tooltip content="编辑订单" placement="top" v-if="order.canEdit">
        <el-button
          type="primary"
          size="small"
          icon="Edit"
          v-hasPermi="['production:order:edit']"
          circle
          @click="handleEdit"
        />
      </el-tooltip>

      <!-- 转为工单按钮 -->
      <el-tooltip content="转为工单" placement="top" v-if="order.canConvertToWorkOrder">
        <el-button
          type="success"
          size="small"
          icon="RefreshRight"
          v-hasPermi="['production:order:edit']"
          circle
          @click="handleConvert"
        />
      </el-tooltip>

      <!-- 开始执行：高频主操作，图标+文字 -->
      <el-button
        v-if="order.canStart"
        type="warning"
        size="small"
        icon="VideoPlay"
        v-hasPermi="['production:operation-execution:edit']"
        @click="handleStart"
      >
        开始执行
      </el-button>

      <!-- 完成工单：高频主操作，图标+文字 -->
      <el-button
        v-if="order.canComplete"
        type="success"
        size="small"
        icon="CircleCheck"
        v-hasPermi="['production:operation-execution:edit']"
        @click="handleComplete"
      >
        完成工单
      </el-button>

      <!-- 生成领料单（2026-08-18：从下拉菜单提为行内按钮，高频操作） -->
      <el-tooltip
        :content="
          order.materialStatus !== ProductionMaterialStatusEnum.NOT_PICKED.value
            ? '生成/追加领料单'
            : '生成领料单'
        "
        placement="top"
        v-if="isWorkOrder && activeWorkOrderStatuses.includes(Number(order.orderStatus))"
      >
        <el-button
          type="warning"
          size="small"
          icon="Box"
          v-hasPermi="['production:order:edit']"
          circle
          @click="handlePickMaterial"
        />
      </el-tooltip>

      <!-- 油墨需求（dev-20261221-009：从计划转工单剥离为工单独立入口，冻结色号由需求页读取、克数人工确认） -->
      <el-tooltip content="油墨需求" placement="top" v-if="showInkDemand">
        <el-button
          type="primary"
          size="small"
          icon="Brush"
          aria-label="油墨需求"
          circle
          @click="handleInkDemand"
        />
      </el-tooltip>

      <el-tooltip content="打印领料单（最近一张）" placement="top" v-if="order.materialOutboundId">
        <el-button type="info" size="small" icon="Printer" circle @click="handlePrintMaterial" />
      </el-tooltip>

      <!-- 草稿/待审核：下一步动作直接放行内，不再藏进「更多」 -->
      <el-button
        v-if="canSubmitReview"
        type="primary"
        size="small"
        @click="openPreview('production.submitReview')"
      >
        提交审核
      </el-button>
      <el-button
        v-if="canApprove"
        type="success"
        size="small"
        @click="openPreview('production.approve')"
      >
        审核通过
      </el-button>
      <el-button
        v-if="canReject"
        type="danger"
        size="small"
        plain
        @click="openPreview('production.reject')"
      >
        驳回
      </el-button>

      <!-- 更多操作 -->
      <el-dropdown popper-class="order-more-menu" @command="handleMoreActionCommand">
        <el-button size="small" circle>
          <el-icon><More /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <!-- 生产执行：工单专属，按阶段显示；终态保留但禁用并说明原因 -->
            <el-dropdown-item v-if="showExecutionGroup" disabled class="menu-group-title">
              生产执行
            </el-dropdown-item>
            <el-dropdown-item v-if="showMaterialCalculation" command="material-calculation">
              <el-icon><DataAnalysis /></el-icon>
              用料计算
            </el-dropdown-item>
            <el-dropdown-item v-if="showPrintWorkSpec" command="print-work-spec">
              <el-icon><Document /></el-icon>
              打印作业规范
            </el-dropdown-item>
            <el-dropdown-item v-if="canReviewStartSkip" command="start-skip-review">
              <el-icon><Tickets /></el-icon>
              开工跳过审核
            </el-dropdown-item>
            <el-dropdown-item
              v-if="showWorkSpecUsage"
              command="work-spec-usage"
              :disabled="!!workSpecDisabledReason"
              :title="workSpecDisabledReason || undefined"
            >
              <el-icon><Switch /></el-icon>
              作业规范换版
            </el-dropdown-item>
            <el-dropdown-item
              v-if="showSupplementMaterial"
              command="supplement-material"
              :disabled="!!supplementDisabledReason"
              :title="supplementDisabledReason || undefined"
            >
              <el-icon><Box /></el-icon>
              <span class="menu-item-text">
                申请补料
                <span class="menu-item-desc">超耗 / 报废补产</span>
              </span>
            </el-dropdown-item>

            <!-- 单据与查看 -->
            <el-dropdown-item
              disabled
              class="menu-group-title"
              :divided="showExecutionGroup"
            >
              单据与查看
            </el-dropdown-item>
            <el-dropdown-item command="print">
              <el-icon><Printer /></el-icon>
              打印制造指令单
            </el-dropdown-item>
            <el-dropdown-item
              command="trace"
              :disabled="!hasTrace"
              :title="hasTrace ? undefined : '暂无流水记录'"
            >
              <el-icon><Connection /></el-icon>
              查看流水
            </el-dropdown-item>

            <!-- 状态变更：取消保留红色 + 独立分组 -->
            <el-dropdown-item v-if="showCancel" disabled class="menu-group-title" divided>
              状态变更
            </el-dropdown-item>
            <el-dropdown-item v-if="showCancel" command="cancel" class="danger-item">
              <el-icon><CircleClose /></el-icon>
              取消订单
            </el-dropdown-item>

            <!-- 危险操作：单独分隔、红色 -->
            <el-dropdown-item divided command="delete" v-if="canDeleteOrder" class="danger-item">
              <el-icon><Delete /></el-icon>
              删除订单
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </el-space>

    <!-- 操作预览器 -->
    <OperationPreviewDialog
      v-model="previewVisible"
      :operation="previewOperation"
      :biz-id="previewBizId"
      :biz-no="previewBizNo"
      :status-text-map="orderStatusTextMap"
      :current-status="orderStatus"
      :confirm-disabled="previewOperation?.key === 'production.start' && !startReady"
      @success="handlePreviewSuccess"
    >
      <template #preview>
        <ProductionStartPreview v-if="previewVisible && previewOperation?.key === 'production.start'" :key="previewBizId || 0" :order="order" @ready="startReady = $event" @started="handleStartSkipStarted" />
      </template>
    </OperationPreviewDialog>
    <ProductionStartSkipReviewDialog
      v-model="skipReviewVisible"
      :order-id="order.orderId"
      :order-no="order.orderNo"
      @started="handleStartSkipReviewStarted"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { hasPermi } from '@/directives'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Box,
  CircleClose,
  Connection,
  DataAnalysis,
  Delete,
  Document,
  More,
  Printer,
  Switch,
  Tickets,
} from '@element-plus/icons-vue'
import ProductionStartPreview from './ProductionStartPreview.vue'
import ProductionStartSkipReviewDialog from './ProductionStartSkipReviewDialog.vue'
import OperationPreviewDialog from '@/components/OperationPreviewDialog/index.vue'
import { getOperation } from '@/components/OperationPreviewDialog/registry'
import {
  ProductionMaterialStatusEnum,
  ProductionOrderStatusEnum,
} from '@/enums/production/WorkOrderEnum'
import { OrderType, type ProductionOrderVO } from '@/types/production/order'

interface Props {
  order: ProductionOrderVO
}

const props = defineProps<Props>()
const activeWorkOrderStatuses: number[] = [
  ProductionOrderStatusEnum.APPROVED.value,
  ProductionOrderStatusEnum.PLANNED.value,
  ProductionOrderStatusEnum.PENDING_START.value,
  ProductionOrderStatusEnum.IN_PROGRESS.value,
  ProductionOrderStatusEnum.PAUSED.value,
]
const emit = defineEmits<{
  view: []
  edit: []
  convert: []
  start: []
  complete: []
  cancel: []
  delete: []
  'more-action': [command: string]
  trace: [order: any]
  'production-trace': [order: any]
  refresh: []
}>()

// 计算属性
const orderStatus = computed(() => Number(props.order.orderStatus))
const isWorkOrder = computed(
  () => String(props.order.orderType || '').toUpperCase() === OrderType.WORK_ORDER.toUpperCase()
)
const terminalStatuses: number[] = [
  ProductionOrderStatusEnum.COMPLETED.value,
  ProductionOrderStatusEnum.CANCELLED.value,
  ProductionOrderStatusEnum.CLOSED.value,
]
const isTerminal = computed(() => terminalStatuses.includes(orderStatus.value))
const terminalLabel = computed(() => {
  switch (orderStatus.value) {
    case ProductionOrderStatusEnum.COMPLETED.value:
      return '已完成'
    case ProductionOrderStatusEnum.CANCELLED.value:
      return '已取消'
    case ProductionOrderStatusEnum.CLOSED.value:
      return '已关闭'
    default:
      return ''
  }
})

const canSubmitReview = computed(
  () =>
    orderStatus.value === ProductionOrderStatusEnum.DRAFT.value &&
    hasPermi(['production:order:edit'])
)
const canApprove = computed(
  () =>
    orderStatus.value === ProductionOrderStatusEnum.PENDING_APPROVAL.value &&
    hasPermi(['production:order:edit'])
)
const canReject = canApprove

const hasTrace = computed(() => Boolean((props.order as any).traceId))

const canDelete = computed(() => {
  return (
    orderStatus.value === ProductionOrderStatusEnum.DRAFT.value ||
    orderStatus.value === ProductionOrderStatusEnum.CANCELLED.value
  )
})
const canDeleteOrder = computed(() => canDelete.value && hasPermi(['production:order:delete']))

// 菜单显隐：类型不适用直接隐藏；阶段不适用（终态）保留禁用项并给原因
const showMaterialCalculation = computed(
  () => isWorkOrder.value && hasPermi(['production:order:view'])
)
const showPrintWorkSpec = computed(
  () => isWorkOrder.value && hasPermi(['production:order:view'])
)
const showWorkSpecUsage = computed(
  () => isWorkOrder.value && hasPermi(['production:order:edit'])
)
const showSupplementMaterial = computed(
  () => isWorkOrder.value && hasPermi(['inventory:outbound:supplement'])
)
const showInkDemand = computed(
  () =>
    isWorkOrder.value &&
    activeWorkOrderStatuses.includes(orderStatus.value) &&
    hasPermi(['ink:edit'])
)
const showExecutionGroup = computed(
  () =>
    showMaterialCalculation.value ||
    showPrintWorkSpec.value ||
    showWorkSpecUsage.value ||
    showSupplementMaterial.value
)
const showCancel = computed(
  () => props.order.canCancel && !isTerminal.value && hasPermi(['production:order:edit'])
)

const workSpecDisabledReason = computed(() =>
  terminalLabel.value ? `${terminalLabel.value}工单不可换版` : ''
)
const supplementDisabledReason = computed(() =>
  terminalLabel.value ? `${terminalLabel.value}工单不可补料` : ''
)

// 操作预览器状态
const previewVisible = ref(false)
const startReady = ref(false)
const previewOperation = ref<any>(null)
const previewBizId = ref<number | null>(null)
const previewBizNo = ref('')
const skipReviewVisible = ref(false)
const canReviewStartSkip = computed(() =>
  isWorkOrder.value && hasPermi(['production:order:start:skip:approve'])
)

const orderStatusTextMap: Record<number, string> = Object.fromEntries(
  ProductionOrderStatusEnum.items.map((i) => [Number(i.value), i.label])
)

function openPreview(opKey: string) {
  const op = getOperation(opKey)
  if (!op) {
    ElMessage.warning(`未注册的操作：${opKey}`)
    return
  }
  startReady.value = false
  previewOperation.value = op
  previewBizId.value = Number(props.order.orderId)
  previewBizNo.value = props.order.orderNo
  previewVisible.value = true
}

function handlePreviewSuccess() {
  emit('refresh')
}
function handleStartSkipStarted() {
  previewVisible.value = false
  emit('refresh')
}
function handleStartSkipReviewStarted() {
  skipReviewVisible.value = false
  emit('refresh')
}

// 方法
const handleEdit = () => {
  emit('edit')
}

// P4-C：生产履历（只读时间线）
const handleProductionTrace = () => {
  emit('production-trace', props.order)
}

const handleConvert = () => {
  emit('convert')
}

const handleStart = () => {
  openPreview('production.start')
}

const handleComplete = () => {
  openPreview('production.complete')
}

// 2026-08-18：生成领料单提为行内按钮（原下拉菜单）
const handlePickMaterial = () => {
  emit('more-action', 'pick-material')
}

const handleInkDemand = () => {
  emit('more-action', 'ink-demand')
}

const handlePrintMaterial = () => {
  window.open(`/print/outbound/${props.order.materialOutboundId}`, '_blank')
}

const handleDelete = () => {
  emit('delete')
}

const handleMoreActionCommand = (command: string) => {
  if (command === 'delete') {
    handleDelete()
  } else if (command === 'trace') {
    emit('trace', props.order)
  } else if (command === 'cancel') {
    openPreview('production.cancel')
  } else if (command === 'print-work-spec') {
    handlePrintWorkSpec()
  } else if (command === 'start-skip-review') {
    skipReviewVisible.value = true
  } else {
    emit('more-action', command)
  }
}

// 打印作业规范（dev-20261011-036）：按工单绑定的 work_spec_version_id 出纸；未绑版本不出当前态。
function handlePrintWorkSpec() {
  const versionId = Number((props.order as any).workSpecVersionId || 0)
  if (!versionId) {
    ElMessageBox.alert(
      '该工单未绑定作业规范版本，历史未知——请先补版本（作业规范换版）后再打印。',
      '打印作业规范',
      { confirmButtonText: '知道了', type: 'warning' }
    )
    return
  }
  const params = new URLSearchParams({
    versionId: String(versionId),
    orderId: String(props.order.orderId),
    print: '1',
  })
  if (props.order.productCode) params.set('productCode', props.order.productCode)
  if (props.order.productName) params.set('productName', props.order.productName)
  window.open(`/print/work-spec/${props.order.productId}?${params.toString()}`, '_blank')
}
</script>

<style scoped>
.table-actions {
  display: flex;
  align-items: center;
}
</style>

<style>
/* 下拉菜单挂到 body，样式需全局作用域（popper-class 隔离命名） */
.order-more-menu .menu-group-title {
  padding: 4px 16px;
  font-size: 12px;
  line-height: 20px;
  color: var(--el-text-color-secondary);
  cursor: default;
}
.order-more-menu .menu-group-title:hover {
  background: transparent;
}
.order-more-menu .menu-item-text {
  display: inline-flex;
  flex-direction: column;
  line-height: 1.25;
}
.order-more-menu .menu-item-desc {
  margin-top: 2px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.order-more-menu .danger-item,
.order-more-menu .danger-item .el-icon {
  color: var(--el-color-danger);
}
.order-more-menu .el-dropdown-menu__item.is-disabled {
  pointer-events: auto;
  cursor: not-allowed;
}
</style>
