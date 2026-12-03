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

      <!-- 开始执行按钮 -->
      <el-tooltip content="开始执行" placement="top" v-if="order.canStart">
        <el-button
          type="warning"
          size="small"
          icon="VideoPlay"
          v-hasPermi="['production:operation-execution:edit']"
          circle
          @click="handleStart"
        />
      </el-tooltip>

      <!-- 完成按钮 -->
      <el-tooltip content="完成工单" placement="top" v-if="order.canComplete">
        <el-button
          type="success"
          size="small"
          icon="CircleCheck"
          v-hasPermi="['production:operation-execution:edit']"
          circle
          @click="handleComplete"
        />
      </el-tooltip>

      <!-- 生成领料单（2026-08-18：从下拉菜单提为行内按钮，高频操作） -->
      <el-tooltip
        :content="
          order.materialStatus !== ProductionMaterialStatusEnum.NOT_PICKED.value
            ? '生成/追加领料单'
            : '生成领料单'
        "
        placement="top"
        v-if="
          order.orderType === OrderType.WORK_ORDER &&
          materialPickOrderStatuses.includes(Number(order.orderStatus))
        "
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

      <el-tooltip content="打印领料单（最近一张）" placement="top" v-if="order.materialOutboundId">
        <el-button type="info" size="small" icon="Printer" circle @click="handlePrintMaterial" />
      </el-tooltip>

      <!-- 更多操作 -->
      <el-dropdown @command="handleMoreActionCommand">
        <el-button size="small" circle>
          <el-icon><More /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item
              command="material-calculation"
              v-if="String(order.orderType).toUpperCase() === OrderType.WORK_ORDER.toUpperCase() && hasPermi(['production:order:view'])"
            >
              <el-icon><DataAnalysis /></el-icon>
              用料计算
            </el-dropdown-item>
            <el-dropdown-item
              command="print-work-spec"
              v-if="order.orderType === OrderType.WORK_ORDER && hasPermi(['production:order:view'])"
            >
              <el-icon><Printer /></el-icon>
              打印作业规范
            </el-dropdown-item>
            <el-dropdown-item
              command="work-spec-usage"
              v-if="order.orderType === OrderType.WORK_ORDER && hasPermi(['production:order:edit'])"
            >
              <el-icon><Switch /></el-icon>
              换版登记
            </el-dropdown-item>
            <el-dropdown-item
              command="submit-review"
              v-if="
                order.orderStatus === ProductionOrderStatusEnum.DRAFT.value &&
                hasPermi(['production:order:edit'])
              "
            >
              <el-icon><Promotion /></el-icon>
              提交审核
            </el-dropdown-item>
            <el-dropdown-item
              command="approve"
              v-if="
                order.orderStatus === ProductionOrderStatusEnum.PENDING_APPROVAL.value &&
                hasPermi(['production:order:edit'])
              "
            >
              <el-icon><Check /></el-icon>
              审核通过
            </el-dropdown-item>
            <el-dropdown-item
              command="reject"
              v-if="
                order.orderStatus === ProductionOrderStatusEnum.PENDING_APPROVAL.value &&
                hasPermi(['production:order:edit'])
              "
            >
              <el-icon><CloseBold /></el-icon>
              审核驳回
            </el-dropdown-item>
            <el-dropdown-item
              command="supplement-material"
              v-if="order.orderType === OrderType.WORK_ORDER && hasPermi(['inventory:outbound:supplement'])"
            >
              <el-icon><Box /></el-icon>
              申请补料（超耗/报废补产）
            </el-dropdown-item>
            <el-dropdown-item command="copy" v-if="hasPermi(['production:order:add'])">
              <el-icon><CopyDocument /></el-icon>
              复制订单
            </el-dropdown-item>
            <el-dropdown-item
              command="cancel"
              v-if="order.canCancel && hasPermi(['production:order:edit'])"
            >
              <el-icon><CircleClose /></el-icon>
              取消订单
            </el-dropdown-item>
            <el-dropdown-item command="export" v-if="hasPermi(['production:order:export'])">
              <el-icon><Download /></el-icon>
              导出订单
            </el-dropdown-item>
            <el-dropdown-item command="print">
              <el-icon><Printer /></el-icon>
              打印订单
            </el-dropdown-item>
            <el-dropdown-item command="trace">
              <el-icon><Connection /></el-icon>
              查看流水
            </el-dropdown-item>
            <el-dropdown-item
              divided
              command="delete"
              v-if="canDelete"
              v-hasPermi="['production:order:delete']"
            >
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
      @success="handlePreviewSuccess"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { hasPermi } from '@/directives'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  More,
  CopyDocument,
  Download,
  Printer,
  Clock,
  Box,
  Promotion,
  Check,
  CloseBold,
  Tickets,
  Switch,
} from '@element-plus/icons-vue'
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
const materialPickOrderStatuses: number[] = [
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
const canDelete = computed(() => {
  return (
    props.order.orderStatus === ProductionOrderStatusEnum.DRAFT.value ||
    props.order.orderStatus === ProductionOrderStatusEnum.CANCELLED.value
  )
})

// 操作预览器状态
const previewVisible = ref(false)
const previewOperation = ref<any>(null)
const previewBizId = ref<number | null>(null)
const previewBizNo = ref('')

const orderStatusTextMap: Record<number, string> = Object.fromEntries(
  ProductionOrderStatusEnum.items.map((i) => [Number(i.value), i.label])
)

function openPreview(opKey: string) {
  const op = getOperation(opKey)
  if (!op) {
    ElMessage.warning(`未注册的操作：${opKey}`)
    return
  }
  previewOperation.value = op
  previewBizId.value = Number(props.order.orderId)
  previewBizNo.value = props.order.orderNo
  previewVisible.value = true
}

function handlePreviewSuccess() {
  emit('refresh')
}

// 方法
const handleView = () => {
  emit('view')
}

// P4-C：生产履历（只读时间线）
const handleProductionTrace = () => {
  emit('production-trace', props.order)
}

const handleEdit = () => {
  emit('edit')
}

const handleConvert = () => {
  emit('convert')
}

const handleStart = async () => {
  if (props.order.materialStatus === ProductionMaterialStatusEnum.NOT_PICKED.value) {
    const confirmed = await ElMessageBox.confirm(
      '该工单尚未生成领料单，确认直接开工？',
      '开始执行',
      {
        confirmButtonText: '确认开工',
        cancelButtonText: '取消',
        type: 'warning',
      }
    ).catch(() => false)
    if (!confirmed) return
  }
  openPreview('production.start')
}

const handleComplete = () => {
  openPreview('production.complete')
}

const handleCancel = () => {
  openPreview('production.cancel')
}

// 2026-08-18：生成领料单提为行内按钮（原下拉菜单）
const handlePickMaterial = () => {
  emit('more-action', 'pick-material')
}

const handlePrintMaterial = () => {
  window.open(`/print/outbound/${props.order.materialOutboundId}`, '_blank')
}

const handleDelete = () => {
  emit('delete')
}

const handleMoreActionCommand = (command: string) => {
  if (command === 'submit-review') {
    openPreview('production.submitReview')
  } else if (command === 'approve') {
    openPreview('production.approve')
  } else if (command === 'reject') {
    openPreview('production.reject')
  } else if (command === 'delete') {
    handleDelete()
  } else if (command === 'trace') {
    emit('trace', props.order)
  } else if (command === 'cancel') {
    // 2026-08-18：取消订单从行内移入下拉菜单
    openPreview('production.cancel')
  } else if (command === 'print-work-spec') {
    handlePrintWorkSpec()
  } else {
    emit('more-action', command)
  }
}

// 打印作业规范（dev-20261011-036）：按工单绑定的 work_spec_version_id 出纸；未绑版本不出当前态。
function handlePrintWorkSpec() {
  const versionId = Number((props.order as any).workSpecVersionId || 0)
  if (!versionId) {
    ElMessageBox.alert(
      '该工单未绑定作业规范版本，历史未知——请先补版本（换版登记）后再打印。',
      '打印作业规范',
      { confirmButtonText: '知道了', type: 'warning' },
    )
    return
  }
  const params = new URLSearchParams({ versionId: String(versionId), orderId: String(props.order.orderId), print: '1' })
  if (props.order.productCode) params.set('productCode', props.order.productCode)
  if (props.order.productName) params.set('productName', props.order.productName)
  window.open(`/print/product-spec/${props.order.productId}?${params.toString()}`, '_blank')
}
</script>

<style scoped>
.table-actions {
  display: flex;
  align-items: center;
}
</style>
