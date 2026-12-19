<template>
  <div class="production-order">
    <!-- 页面标题 -->
    <div class="page-header">
      <h1 class="page-title">生产订单管理</h1>
    </div>

    <!-- 视图切换 -->
    <OrderViewSwitcher :view-type="activeView" @change="handleViewChange" />

    <!-- 统计卡片 -->
    <OrderStatsCards :stats="stats" :loading="loading" @refresh="loadStats" />

    <OrderBatchActions
      :selected-rows="selectedRows"
      :view-type="activeView"
      :loading="loading"
      :saving="saving"
      :deleting="deleting"
      @create="handleCreate"
      @refresh="refreshData"
      @export="handleExport"
      @batch-delete="handleBatchDelete"
      @batch-print="handleBatchPrint"
      @batch-command="handleBatchCommand"
    />

    <!-- 搜索筛选（dev-20260917-018：三个表格视图 + 甘特视图共用） -->
    <OrderSearchFilter
      :search-form="searchForm"
      :view-type="activeView === 'gantt' ? 'all' : activeView"
      :loading="loading"
      @search="handleSearch"
      @reset="handleReset"
      @update:search-form="handleSearchFormUpdate"
    />

    <!-- 订单表格 -->
    <OrderTable
      v-if="activeView !== 'gantt'"
      :order-list="orderList"
      :loading="loading"
      :total="total"
      :page-num="searchForm.pageNum"
      :page-size="searchForm.pageSize"
      :show-plan-resource="activeView === 'plan'"
      @selection-change="handleSelectionChange"
      @sort-change="handleSortChange"
      @page-change="handlePageChange"
      @view="handleViewOrder"
      @edit="handleEditOrder"
      @convert="handleConvertOrder"
      @start="handleStartOrder"
      @complete="handleCompleteOrder"
      @cancel="handleCancelOrder"
      @delete="handleDeleteOrder"
      @more-action="handleMoreAction"
      @trace="handleTrace"
      @production-trace="handleProductionTrace"
      @plan-resource-detail="handlePlanResourceDetail"
      @retry-plan-resource="handleRetryPlanResource"
      @refresh="refreshData"
    />

    <!-- 甘特图视图 -->
    <GanttChart
      v-if="activeView === 'gantt'"
      ref="ganttRef"
      :order-type="searchForm.orderType"
      :search-form="searchForm"
      @view="handleViewOrder"
    />

    <!-- 订单表单对话框 -->
    <OrderFormDialog
      v-model:visible="formDialogVisible"
      :order="currentOrder"
      :loading="saving"
      @submit="handleFormSubmit"
      @close="handleFormClose"
    />

    <!-- 状态更新对话框 -->
    <OrderStatusDialog
      v-model:visible="statusDialogVisible"
      :order="currentOrder"
      :loading="saving"
      @submit="handleStatusSubmit"
      @close="handleStatusClose"
    />

    <!-- 计划转工单（可拆分）弹窗 -->
    <el-dialog
      v-model="convertDialogVisible"
      title="计划转工单（可拆分）"
      class="plan-convert-dialog"
      top="3vh"
      width="min(1280px, 96vw)"
      append-to-body
      destroy-on-close
    >
      <template v-if="convertPlan">
        <div class="convert-plan-summary">
          <div>
            <strong>{{ convertPlan.orderNo }}</strong
            ><span
              >{{ convertPlan.productCode || convertPlan.productName
              }}<template
                v-if="
                  convertPlan.productCode &&
                  convertPlan.productName &&
                  convertPlan.productCode !== convertPlan.productName
                "
              >
                · {{ convertPlan.productName }}</template
              ></span
            >
          </div>
          <dl>
            <div>
              <dt>计划数量</dt>
              <dd>{{ convertPlan.plannedQuantity }}</dd>
            </div>
            <div>
              <dt>剩余可下达</dt>
              <dd>{{ convertRemaining }}</dd>
            </div>
          </dl>
        </div>
        <div class="convert-check-toolbar">
          <span>先核对下达条件，再安排资源准备</span
          ><el-button
            size="small"
            :loading="convertChecking"
            @click="loadConvertPrecheck(convertPlan.orderId)"
            >重新检查</el-button
          >
        </div>
        <PlanConversionChecks
          compact
          :data="convertPrecheck"
          :loading="convertChecking"
          :error="convertCheckError"
          :show-material-calculation="hasPermi('production:order:view')"
          :material-calculation-disabled="converting || openingMaterialCalculation"
          @material-calculation="openPlanMaterialCalculation"
        />
        <div
          v-if="convertPrecheck?.ink?.verified && convertPrecheck.ink.required"
          class="convert-ink-option"
        >
          <el-checkbox v-model="convertCreateInk" :disabled="!hasPermi('ink:edit')"
            >转工单后发起油墨需求</el-checkbox
          >
          <span>先生成工单，再填写各色号克数并确认；已有未关闭需求直接复用。</span>
        </div>
        <h4 class="convert-split-title">本次下达与拆分</h4>
        <el-table :data="convertRows" border size="large" class="convert-split-table">
          <el-table-column label="数量" min-width="150">
            <template #default="{ row }">
              <el-input-number
                size="large"
                v-model="row.plannedQuantity"
                :min="0"
                :precision="0"
                :controls="false"
                style="width: 140px"
              />
            </template>
          </el-table-column>
          <el-table-column label="计划开始" min-width="170">
            <template #default="{ row }">
              <el-date-picker
                size="large"
                v-model="row.planStartDate"
                type="date"
                value-format="YYYY-MM-DD"
                style="width: 140px"
              />
            </template>
          </el-table-column>
          <el-table-column label="计划结束" min-width="170">
            <template #default="{ row }">
              <el-date-picker
                size="large"
                v-model="row.planEndDate"
                type="date"
                value-format="YYYY-MM-DD"
                style="width: 140px"
              />
            </template>
          </el-table-column>
          <el-table-column label="优先级" min-width="110">
            <template #default="{ row }">
              <el-select v-model="row.priority" size="large">
                <el-option label="高" value="high" />
                <el-option label="中" value="medium" />
                <el-option label="低" value="low" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="70" align="center">
            <template #default="{ $index }">
              <el-button link type="danger" @click="convertRows.splice($index, 1)">删</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="convert-split-summary">
          <span :style="{ color: convertTotalQty > convertRemaining ? '#f56c6c' : '#303133' }">
            合计：{{ convertTotalQty }} / 剩余可下达 {{ convertRemaining }}
          </span>
          <el-button size="small" @click="addConvertRow">＋ 添加拆分</el-button>
        </div>
      </template>
      <template #footer>
        <el-button @click="convertDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="converting || convertChecking"
          :disabled="convertTotalQty <= 0 || convertTotalQty > convertRemaining || convertBlocked"
          @click="submitConvert"
        >
          转工单
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="convertResultVisible"
      title="工单已生成 · 油墨准备"
      width="620px"
      append-to-body
    >
      <p>
        已生成
        {{ convertedIds.length }}
        张工单。逐张选择后发起需求，色号取该工单冻结规范；需求克数需人工确认。
      </p>
      <el-radio-group v-model="selectedConvertedId" class="converted-order-list">
        <el-radio v-for="(id, index) in convertedIds" :key="id" :value="id"
          >第 {{ index + 1 }} 张工单 · 数量 {{ convertRows[index]?.plannedQuantity }} ·
          {{ convertRows[index]?.planStartDate }} 至 {{ convertRows[index]?.planEndDate }}</el-radio
        >
      </el-radio-group>
      <template #footer
        ><el-button @click="convertResultVisible = false">稍后处理</el-button
        ><el-button
          type="primary"
          :disabled="selectedConvertedId == null"
          @click="openConvertedInk(selectedConvertedId!)"
          >发起 / 查看油墨需求</el-button
        ></template
      >
    </el-dialog>

    <!-- 删除确认对话框 -->
    <OrderDeleteDialog
      v-model:visible="deleteDialogVisible"
      :order="currentOrder"
      :selected-rows="selectedRows"
      :loading="deleting"
      :require-reason="requireDeleteReason"
      @confirm="handleDeleteConfirm"
      @close="handleDeleteClose"
    />

    <!-- 查看流水（DEV-569） -->
    <TraceTimeline v-model="traceDrawerVisible" :traceId="currentTraceId" />

    <!-- P4-C：生产履历（只读时间线） -->
    <ProductionTraceDrawer v-model:visible="prodTraceVisible" :order-id="prodTraceOrderId" />

    <!-- 工单换版记录（dev-20261011-013） -->
    <WorkSpecUsageDialog
      v-model:visible="workSpecUsageVisible"
      :order="workSpecUsageOrder"
      @success="handleWorkSpecUsageSuccess"
    />

    <!-- 生产随工单详情抽屉（2026-08-11） -->
    <el-drawer v-model="workCardVisible" title="生产随工单" size="860px" destroy-on-close>
      <ProductionWorkCard v-if="workCardOrderId" :order-id="workCardOrderId" />
    </el-drawer>

    <!-- 计划资源占用明细（dev-20261215-004） -->
    <PlanResourceDetailDialog
      v-model:visible="planResourceVisible"
      :sales-order-id="planResourceSalesOrderId"
      @refreshed="refreshData"
    />

    <!-- 2026-08-18：领料预览确认弹窗（A4打印样式） -->
    <PickPreviewDialog
      v-model="pickPreviewVisible"
      v-if="pickPreviewOrder"
      :work-order-id="pickPreviewOrder.orderId"
      :order-no="pickPreviewOrder.orderNo"
      :product-code="pickPreviewOrder.productCode"
      :product-name="pickPreviewOrder.productName"
      :planned-quantity="pickPreviewOrder.plannedQuantity"
      :mode="pickMode"
      @success="handlePickCreated"
      @open-calculation="handleOpenMaterialCalculation"
    />
  </div>
</template>

<script setup lang="ts">
defineOptions({
  name: 'ProductionOrderList',
})

import { ref, reactive, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import PlanConversionChecks from './components/PlanConversionChecks.vue'
import type { PlanConvertPrecheck } from '@/types/production/order'
import OrderViewSwitcher from './components/OrderViewSwitcher.vue'
import OrderStatsCards from './components/OrderStatsCards.vue'
import OrderBatchActions from './components/OrderBatchActions.vue'
import OrderSearchFilter from './components/OrderSearchFilter.vue'
import OrderTable from './components/OrderTable.vue'
import OrderFormDialog from './components/OrderFormDialog.vue'
import OrderStatusDialog from './components/OrderStatusDialog.vue'
import OrderDeleteDialog from './components/OrderDeleteDialog.vue'
import GanttChart from './components/GanttChart.vue'
import TraceTimeline from '@/components/TraceTimeline/index.vue'
import ProductionTraceDrawer from './components/ProductionTraceDrawer.vue'
import ProductionWorkCard from './components/ProductionWorkCard.vue'
import PickPreviewDialog from './components/PickPreviewDialog.vue'
import PlanResourceDetailDialog from './components/PlanResourceDetailDialog.vue'
import WorkSpecUsageDialog from './components/WorkSpecUsageDialog.vue'
import { OutboundOrderStatusEnum } from '@/enums/inventory/OutboundEnum'
import type {
  ProductionOrderVO,
  ProductionOrderQuery,
  ProductionOrderCreateDTO,
  ProductionOrderUpdateDTO,
  OrderStatusUpdateDTO,
  ProductionOrderStats,
} from '@/types/production/order'
import { OrderType, OrderStatus } from '@/types/production/order'
import { useProductionOrder } from './composables/useProductionOrder'
import { hasPermi } from '@/directives'
import { useProductionOrderStats } from './composables/useProductionOrderStats'
import { useOrderOperations } from './composables/useOrderOperations'
import {
  exportProductionOrder,
  batchUpdateOrderStatus,
  convertPlanToWorkOrders,
  completeExecution,
  getPlanConvertPrecheck,
  getProductionOrderDetail,
} from '@/api/production/order'
import { download } from '@/utils/format'
import { retryPlanResources } from '@/api/production/planEntry'
import { useRoute, useRouter } from 'vue-router'
import {
  savePlanConversionDraft,
  readPlanConversionDraft,
  discardPlanConversionDraft,
} from './composables/planConversionDraft'

// 视图状态：排程管理菜单(/production/schedule)默认进甘特图，生产订单菜单默认全部视图（2026-08-11）
const route = useRoute()
const router = useRouter()
const activeView = ref<'plan' | 'work_order' | 'all' | 'gantt'>(
  route.path.includes('schedule') ? 'gantt' : 'all'
)

// 甘特图组件引用（筛选区统一后，搜索/重置需通知甘特重取数，dev-20260917-018）
const ganttRef = ref<{ refresh: () => void } | null>(null)

// 搜索表单
const searchForm = reactive<ProductionOrderQuery>({
  orderNo: '',
  productName: '',
  productCode: '',
  orderType: 'all',
  planType: undefined,
  orderStatus: '',
  approvalStatus: '',
  executionStatus: '',
  planDateStart: '',
  planDateEnd: '',
  createTimeStart: '',
  createTimeEnd: '',
  salesOrderNo: '',
  instanceCode: '',
  pageNum: 1,
  pageSize: 20,
  sortField: '',
  sortOrder: undefined,
})

// 当前操作订单
const currentOrder = ref<ProductionOrderVO | null>(null)

// 选中的行
const selectedRows = ref<ProductionOrderVO[]>([])

// 对话框可见性
const formDialogVisible = ref(false)
const statusDialogVisible = ref(false)
const deleteDialogVisible = ref(false)
const planResourceVisible = ref(false)
const planResourceSalesOrderId = ref<number | null>(null)

// 是否需要删除原因
const requireDeleteReason = ref(false)

// 使用Composables
const { orderList, total, loading, loadData } = useProductionOrder()

const { stats, loadStats } = useProductionOrderStats()

const {
  saving,
  deleting,
  createOrder,
  updateOrder,
  updateOrderStatus,
  deleteOrder,
  batchDeleteOrders,
} = useOrderOperations()

// 生命周期
onMounted(() => {
  loadData('all')
  loadStats()
})

// 监听视图变化
watch(activeView, (newView) => {
  if (newView !== 'gantt') {
    searchForm.orderType =
      newView === 'all' ? 'all' : newView === 'plan' ? OrderType.PLAN : OrderType.WORK_ORDER
    searchForm.pageNum = 1
    loadData(newView === 'all' ? 'all' : newView)
  } else {
    // 甘特视图没有「类型」筛选控件：进入时不沿用表格视图的类型条件，避免隐形过滤
    // （筛选区已于 dev-20260917-018 统一到甘特视图，若沿用则用户无法在甘特里解除）
    searchForm.orderType = 'all'
  }
})

// 搜索相关方法
const handleSearch = () => {
  searchForm.pageNum = 1
  if (activeView.value === 'gantt') {
    ganttRef.value?.refresh()
    return
  }
  loadData(activeView.value === 'all' ? 'all' : activeView.value)
}

const handleReset = () => {
  Object.assign(searchForm, {
    orderNo: '',
    productName: '',
    productCode: '',
    orderType:
      activeView.value === 'all'
        ? 'all'
        : activeView.value === 'plan'
          ? OrderType.PLAN
          : OrderType.WORK_ORDER,
    planType: undefined,
    orderStatus: '',
    approvalStatus: '',
    executionStatus: '',
    planDateStart: '',
    planDateEnd: '',
    createTimeStart: '',
    createTimeEnd: '',
    salesOrderNo: '',
    instanceCode: '',
    pageNum: 1,
    pageSize: 20,
    sortField: '',
    sortOrder: undefined,
  })
  if (activeView.value === 'gantt') {
    ganttRef.value?.refresh()
    return
  }
  loadData(activeView.value === 'all' ? 'all' : activeView.value)
}

const handleSearchFormUpdate = (value: ProductionOrderQuery) => {
  Object.assign(searchForm, value)
}

// 分页和排序
const handlePageChange = (page: number, size: number) => {
  if (activeView.value === 'gantt') return
  searchForm.pageNum = page
  searchForm.pageSize = size
  loadData(activeView.value === 'all' ? 'all' : activeView.value)
}

const handleSortChange = (prop: string, order: 'ascending' | 'descending' | null) => {
  if (activeView.value === 'gantt') return
  searchForm.sortField = prop
  searchForm.sortOrder = order === 'ascending' ? 'asc' : order === 'descending' ? 'desc' : undefined
  loadData(activeView.value === 'all' ? 'all' : activeView.value)
}

// 视图切换
const handleViewChange = (view: 'plan' | 'work_order' | 'all' | 'gantt') => {
  activeView.value = view
}

// 刷新数据
const refreshData = () => {
  if (activeView.value !== 'gantt') {
    loadData(activeView.value === 'all' ? 'all' : activeView.value)
  }
  loadStats()
}

// 扫码定位（2026-08-12 DEV-979）：route.query.orderNo → 填入搜索并查询
watch(
  () => route.query.orderNo as string | undefined,
  (no) => {
    if (no && activeView.value !== 'gantt') {
      searchForm.orderNo = no
      searchForm.pageNum = 1
      loadData(activeView.value === 'all' ? 'all' : activeView.value)
    }
  },
  { immediate: true }
)

// 导出功能
const handleExport = async () => {
  try {
    const res = await exportProductionOrder({ ...searchForm })
    download(res, `生产订单_${new Date().toISOString().slice(0, 10)}.xlsx`)
    ElMessage.success('导出成功')
  } catch (error) {
    console.error('导出失败:', error)
    ElMessage.error('导出失败')
  }
}

// 打印当前页勾选的工单；首个 ID 保持既有单工单路由兼容，完整集合由 query 传递。
const handleBatchPrint = () => {
  const orderIds = selectedRows.value.map((row) => row.orderId).filter(Boolean)
  if (orderIds.length === 0) {
    ElMessage.warning('请先勾选要打印的工单')
    return
  }
  const routeData = router.resolve({
    name: 'ProductionOrderPrint',
    params: { id: orderIds[0] },
    query: { ids: orderIds.join(',') },
  })
  window.open(routeData.href, '_blank')
}

// 批量操作
const handleBatchDelete = () => {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择要删除的订单')
    return
  }
  deleteDialogVisible.value = true
}

const handleBatchCommand = async (command: string) => {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择订单')
    return
  }

  try {
    switch (command) {
      case 'approve':
        await handleBatchApprove()
        break
      case 'start':
        await handleBatchStart()
        break
      case 'complete':
        await handleBatchComplete()
        break
      case 'cancel':
        await handleBatchCancel()
        break
      default:
        ElMessage.warning('暂不支持该批量操作')
    }
  } catch (error) {
    console.error('批量操作失败:', error)
    ElMessage.error('批量操作失败')
  }
}

const handleBatchApprove = async () => {
  const confirm = await ElMessageBox.confirm(
    `确定要批量审批 ${selectedRows.value.length} 个计划吗？`,
    '批量审批确认',
    {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'warning',
    }
  )

  if (confirm) {
    try {
      await batchUpdateOrderStatus({
        orderIds: selectedRows.value.map((row) => row.orderId),
        orderStatus: OrderStatus.APPROVED,
        remark: '批量审批',
      })
      ElMessage.success('批量审批成功')
      selectedRows.value = []
      refreshData()
    } catch (error) {
      console.error('批量审批失败:', error)
      ElMessage.error('批量审批失败')
    }
  }
}

const handleBatchStart = async () => {
  const confirm = await ElMessageBox.confirm(
    `确定要批量开始 ${selectedRows.value.length} 个工单吗？`,
    '批量开始确认',
    {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'warning',
    }
  )

  if (confirm) {
    try {
      await batchUpdateOrderStatus({
        orderIds: selectedRows.value.map((row) => row.orderId),
        orderStatus: OrderStatus.IN_PROGRESS,
        remark: '批量开始',
      })
      ElMessage.success('批量开始成功')
      selectedRows.value = []
      refreshData()
    } catch (error) {
      console.error('批量开始失败:', error)
      ElMessage.error('批量开始失败')
    }
  }
}

const handleBatchComplete = async () => {
  const confirm = await ElMessageBox.confirm(
    `确定要批量完成 ${selectedRows.value.length} 个工单吗？`,
    '批量完成确认',
    {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'warning',
    }
  )

  if (confirm) {
    // V1 Release Fix：批量完成逐单调用正式 completeOrder（后端 FQC/工序/数量 gate），不再走通用状态更新
    let okCount = 0
    let failCount = 0
    const failMsgs: string[] = []
    for (const row of selectedRows.value) {
      try {
        await completeExecution(String(row.orderId), { completedQuantity: 0 })
        okCount++
      } catch (e: any) {
        failCount++
        const msg = e?.msg || e?.message || '完成失败'
        failMsgs.push(`${row.orderNo || row.orderId}: ${msg}`)
      }
    }
    selectedRows.value = []
    refreshData()
    if (okCount > 0) ElMessage.success(`批量完成成功 ${okCount} 个`)
    if (failCount > 0) {
      ElMessage.error(`批量完成失败 ${failCount} 个（多为完工校验未通过）`)
      console.warn('批量完成失败明细:', failMsgs)
    }
  }
}

const handleBatchCancel = async () => {
  const confirm = await ElMessageBox.confirm(
    `确定要批量取消 ${selectedRows.value.length} 个订单吗？`,
    '批量取消确认',
    {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'warning',
    }
  )

  if (confirm) {
    try {
      await batchUpdateOrderStatus({
        orderIds: selectedRows.value.map((row) => row.orderId),
        orderStatus: OrderStatus.CANCELLED,
        remark: '批量取消',
      })
      ElMessage.success('批量取消成功')
      selectedRows.value = []
      refreshData()
    } catch (error) {
      console.error('批量取消失败:', error)
      ElMessage.error('批量取消失败')
    }
  }
}

// 表格操作
const handleSelectionChange = (selection: ProductionOrderVO[]) => {
  selectedRows.value = selection
}

const handlePlanResourceDetail = (order: any) => {
  const id = Number(order?.salesOrderId)
  if (!id) {
    ElMessage.warning('该计划未关联销售订单')
    return
  }
  planResourceSalesOrderId.value = id
  planResourceVisible.value = true
}

const handleRetryPlanResource = async (order: any) => {
  const id = Number(order?.salesOrderId)
  if (!id) {
    ElMessage.warning('该计划未关联销售订单')
    return
  }
  try {
    await ElMessageBox.confirm('重试该订单的成品预留和原料占用？', '重试资源占用确认', {
      confirmButtonText: '重试',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    const response: any = await retryPlanResources(id)
    const detail = response?.data
    if (detail?.stockReserveError || detail?.materialReserveError) {
      ElMessage.warning('部分资源占用仍失败，请查看资源明细')
    } else {
      ElMessage.success('资源占用已重试')
    }
    refreshData()
  } catch (error: any) {
    ElMessage.error(error?.msg || error?.message || '重试资源占用失败')
  }
}

const handleViewOrder = (order: any) => {
  // 打开生产随工单详情抽屉（2026-08-11 方案A：工单头+工序明细+领料+质检+签字区）
  workCardOrderId.value = order.orderId
  workCardVisible.value = true
}

const handleEditOrder = (order: any) => {
  currentOrder.value = order
  formDialogVisible.value = true
}

// 计划转工单（可拆分弹窗，2026-08-11）
const convertDialogVisible = ref(false)
const convertPlan = ref<any>(null)
const convertRows = ref<any[]>([])
const converting = ref(false)
const convertChecking = ref(false)
const convertPrecheck = ref<PlanConvertPrecheck | null>(null)
const convertCheckError = ref('')
const convertCreateInk = ref(false)
const convertResultVisible = ref(false)
const convertedIds = ref<(number | string)[]>([])
let convertCheckGeneration = 0
const convertBlocked = computed(
  () => convertChecking.value || Boolean(convertPrecheck.value?.blocked)
)

async function loadConvertPrecheck(planId: any, preserveInkChoice = false) {
  const inkChoice = convertCreateInk.value
  convertPrecheck.value = null
  convertCheckError.value = ''
  const generation = ++convertCheckGeneration
  if (!planId) return
  convertChecking.value = true
  try {
    const response: any = await getPlanConvertPrecheck(planId)
    if (
      generation !== convertCheckGeneration ||
      String(convertPlan.value?.orderId) !== String(planId)
    )
      return
    convertPrecheck.value = response?.data ?? null
    convertCreateInk.value =
      hasPermi('ink:edit') &&
      !!convertPrecheck.value?.ink?.verified &&
      !!convertPrecheck.value.ink.required &&
      (preserveInkChoice
        ? inkChoice
        : convertPrecheck.value.ink.rows.some((row) => row.availableGrams <= 0))
  } catch (error: any) {
    if (generation === convertCheckGeneration)
      convertCheckError.value = error?.msg || error?.message || '转工单校验读取失败，请重试'
  } finally {
    if (generation === convertCheckGeneration) convertChecking.value = false
  }
}
const convertTotalQty = computed(() =>
  convertRows.value.reduce((s, r) => s + (Number(r.plannedQuantity) || 0), 0)
)

// V1 Fix Pack FIX-3：剩余可下达数量（计划 remaining_quantity；兼容旧数据无字段时回落 planned）
const convertRemaining = computed(() => {
  const v = convertPlan.value?.remainingQuantity
  if (v != null && Number(v) >= 0) return Number(v)
  return Number(convertPlan.value?.plannedQuantity || 0)
})

const handleConvertOrder = (order: any) => {
  convertPlan.value = order
  convertPrecheck.value = null
  convertCreateInk.value = false
  convertedIds.value = []
  const today = new Date()
  const fmt = (d: Date) => d.toISOString().slice(0, 10)
  const remaining =
    order.remainingQuantity != null && Number(order.remainingQuantity) >= 0
      ? Number(order.remainingQuantity)
      : Number(order.plannedQuantity || 0)
  convertRows.value = [
    {
      productId: String(order.productId),
      productCode: order.productCode || '',
      productName: order.productName || '',
      plannedQuantity: Math.min(Number(order.plannedQuantity || 0), remaining),
      planStartDate: order.planStartDate ? String(order.planStartDate).slice(0, 10) : fmt(today),
      planEndDate: order.planEndDate
        ? String(order.planEndDate).slice(0, 10)
        : fmt(new Date(today.getTime() + 7 * 24 * 3600 * 1000)),
      priority: order.priority ? String(order.priority).toLowerCase() : 'medium',
      remark: '',
    },
  ]
  convertDialogVisible.value = true
  void loadConvertPrecheck(order.orderId)
}

const openingMaterialCalculation = ref(false)
async function openPlanMaterialCalculation() {
  if (
    openingMaterialCalculation.value ||
    converting.value ||
    !hasPermi('production:order:view') ||
    !convertPlan.value?.orderId
  )
    return
  if (
    !convertRows.value.length ||
    convertRows.value.some(
      (row) => !Number.isInteger(Number(row.plannedQuantity)) || Number(row.plannedQuantity) <= 0
    ) ||
    convertTotalQty.value > convertRemaining.value
  ) {
    ElMessage.warning('请填写各拆分行的正整数数量，合计不得超过剩余可下达数量')
    return
  }
  openingMaterialCalculation.value = true
  let token = ''
  const returnQuery = { ...route.query }
  try {
    token = savePlanConversionDraft({
      plan: convertPlan.value,
      rows: convertRows.value,
      createInk: convertCreateInk.value,
    })
    const demandDate = convertRows.value
      .map((row) => String(row.planEndDate || ''))
      .sort()
      .at(-1)
    // 将返回凭据放在来源历史记录上，浏览器“后退”与页面返回按钮都能恢复草稿。
    await router.replace({ path: route.path, query: { ...returnQuery, conversionDraft: token } })
    convertDialogVisible.value = false
    const failure = await router.push({
      path: '/production-material/calculation',
      query: {
        sourceType: 'productionPlan',
        orderId: String(convertPlan.value.orderId),
        requestedQuantity: String(convertTotalQty.value),
        demandDate,
        conversionDraft: token,
      },
    })
    if (failure) throw new Error('未能打开用料计算，请重试')
  } catch (error: any) {
    if (token) discardPlanConversionDraft(token)
    void router.replace({ path: '/production/order', query: returnQuery })
    convertDialogVisible.value = true
    ElMessage.error(error?.message || '无法保存转工单草稿，请检查浏览器会话存储')
  } finally {
    openingMaterialCalculation.value = false
  }
}
async function restorePlanConversionDraft(token: string) {
  const draft = readPlanConversionDraft(token)
  if (!draft) {
    ElMessage.warning('转工单草稿已失效，请重新打开计划')
    return
  }
  const generation = ++convertCheckGeneration
  convertChecking.value = true
  convertPrecheck.value = null
  convertPlan.value = draft.plan
  convertRows.value = draft.rows
  convertCreateInk.value = draft.createInk
  convertedIds.value = []
  convertDialogVisible.value = true
  discardPlanConversionDraft(token)
  try {
    const response = await getProductionOrderDetail(String(draft.plan.orderId))
    if (
      generation !== convertCheckGeneration ||
      String(convertPlan.value?.orderId) !== String(draft.plan.orderId)
    )
      return
    if (response.data) convertPlan.value = response.data
    await loadConvertPrecheck(draft.plan.orderId, true)
  } catch (error: any) {
    if (generation !== convertCheckGeneration) return
    convertPrecheck.value = null
    convertChecking.value = false
    convertCheckError.value = error?.message || '计划信息刷新失败，请重新检查'
  }
}
watch(
  () => [route.path, route.query.conversionDraft],
  ([path, token]) => {
    if (
      openingMaterialCalculation.value ||
      path !== '/production/order' ||
      typeof token !== 'string' ||
      !token
    )
      return
    void restorePlanConversionDraft(token)
    const { conversionDraft, ...query } = route.query
    void router.replace({ path: route.path, query })
  },
  { immediate: true }
)

const selectedConvertedId = ref<number | string>()
async function openConvertedInk(id: number | string) {
  if (!hasPermi('ink:edit') || !convertedIds.value.some((value) => String(value) === String(id)))
    return
  selectedConvertedId.value = id
  await router.push({
    path: '/ink/demand',
    query: { create: '1', orderId: String(id), fromPlan: '1' },
  })
}
watch(convertResultVisible, (open) => {
  if (open) selectedConvertedId.value = convertedIds.value[0]
})

// 添加拆分行
const addConvertRow = () => {
  const base = convertRows.value[0] || {}
  convertRows.value.push({ ...base, plannedQuantity: 0, remark: '' })
}

// 提交转工单
const submitConvert = async () => {
  if (converting.value) return
  if (convertBlocked.value) {
    ElMessage.error('存在阻断项，暂不能转工单')
    return
  }
  converting.value = true
  try {
    const dto = {
      planId: String(convertPlan.value.orderId),
      workOrders: convertRows.value.map((r) => ({
        productId: r.productId,
        productCode: r.productCode,
        productName: r.productName,
        plannedQuantity: Number(r.plannedQuantity),
        planStartDate: r.planStartDate,
        planEndDate: r.planEndDate,
        priority: r.priority,
        remark: r.remark || '',
      })),
      batchConvert: convertRows.value.length > 1,
    }
    const res: any = await convertPlanToWorkOrders(dto)
    if (res.code === 200 || res.code === 0) {
      ElMessage.success('转为工单成功')
      convertDialogVisible.value = false
      convertedIds.value = Array.isArray(res.data) ? res.data : []
      if (convertCreateInk.value && convertedIds.value.length) {
        convertResultVisible.value = true
        if (convertedIds.value.length === 1) void openConvertedInk(convertedIds.value[0])
      }
      refreshData()
    } else {
      ElMessage.error(res.msg || '转为工单失败')
    }
  } catch (error: any) {
    console.error('转为工单失败:', error)
    ElMessage.error(error?.msg || '转为工单失败')
  } finally {
    converting.value = false
  }
}

const handleStartOrder = (order: any) => {
  currentOrder.value = order
  statusDialogVisible.value = true
}

const handleCompleteOrder = async (order: any) => {
  // V1 Release Fix：订单正式完成必须走 completeOrder（后端 FQC/工序/数量 gate），不走通用状态更新
  const confirm = await ElMessageBox.confirm(
    `确定要完成工单 ${order.orderNo} 吗？`,
    '完成工单确认',
    {
      confirmButtonText: '确认完成',
      cancelButtonText: '取消',
      type: 'warning',
    }
  ).catch(() => null)
  if (!confirm) return
  try {
    await completeExecution(String(order.orderId), { completedQuantity: 0 })
    ElMessage.success('工单已完成')
    refreshData()
  } catch (e: any) {
    const msg = e?.msg || e?.message || '完成工单失败'
    if (
      msg.includes('FQC') ||
      msg.includes('质检') ||
      msg.includes('完工检验') ||
      msg.includes('校验不通过')
    ) {
      ElMessage.error('完工校验未通过，订单暂不能完成：' + msg)
    } else {
      ElMessage.error(msg)
    }
  }
}

const handleCancelOrder = (order: any) => {
  ElMessageBox.confirm(`确定要取消订单 ${order.orderNo} 吗？`, '取消订单确认', {
    confirmButtonText: '确认',
    cancelButtonText: '取消',
    type: 'warning',
  }).then(async () => {
    try {
      await updateOrderStatus({
        orderId: order.orderId,
        orderStatus: OrderStatus.CANCELLED,
        remark: '用户手动取消',
      })
      ElMessage.success('取消订单成功')
      refreshData()
    } catch (error) {
      console.error('取消订单失败:', error)
      ElMessage.error('取消订单失败')
    }
  })
}

const handleDeleteOrder = (order: any) => {
  currentOrder.value = order
  deleteDialogVisible.value = true
}

const handleMoreAction = (order: ProductionOrderVO, command: string) => {
  switch (command) {
    case 'material-calculation':
      router.push({
        path: '/production-material/calculation',
        query: { orderNo: order.orderNo, orderId: String(order.orderId) },
      })
      break
    case 'print':
      handlePrintOrder(order)
      break
    case 'pick-material':
      handlePickMaterial(order)
      break
    case 'supplement-material':
      handleSupplementMaterial(order)
      break
    case 'work-spec-usage':
      handleWorkSpecUsage(order)
      break
    default:
      ElMessage.warning('暂不支持该操作')
  }
}

// 生成领料单（2026-08-18：先预览确认——A4打印样式弹窗展示BOM展开/可用量/替代料，可调实领数量）
const pickPreviewVisible = ref(false)
const pickPreviewOrder = ref<any>(null)
// 2026-09-08 部分领料修正：工单已有领料单 → 追加补领模式；没有 → 首张领料单模式
const pickMode = ref<'first' | 'append' | 'supplement'>('first')

function handleSupplementMaterial(order: any) {
  pickMode.value = 'supplement'
  pickPreviewOrder.value = order
  pickPreviewVisible.value = true
}

async function handlePickMaterial(order: any) {
  pickMode.value = 'first'
  try {
    const { materialPickApi } = await import('@/api/inventory/materialPick')
    const res: any = await materialPickApi.pickCount(order.orderId)
    if ((res?.data ?? 0) > 0) pickMode.value = 'append'
  } catch {
    // 查不到按首领处理，后端首领接口兜底报错
  }
  pickPreviewOrder.value = order
  pickPreviewVisible.value = true
}

// 预览确认生成成功 → 引导去确认发料
function handlePickCreated() {
  loadData()
  ElMessageBox.confirm(
    '领料单已提交审核并预占库存；审核通过后，仓库才能确认发料。是否前往出库管理查看？',
    '领料单待审核',
    {
      confirmButtonText: '查看领料单',
      cancelButtonText: '稍后',
      type: 'success',
    }
  )
    .then(() => {
      // 2026-09-21：无「出库作业」查看权限时不要硬跳（路由未注册会落到空白页，用户会以为系统坏了）
      if (!hasPermi('inventory:outbound:view')) {
        ElMessage.warning('你没有「库存管理 → 出库作业」的查看权限，请联系管理员开通后再确认发料')
        return
      }
      router.push({
        path: '/inventory/outbound',
        query: {
          outboundType: 'production',
          status: String(OutboundOrderStatusEnum.PENDING.value),
        },
      })
    })
    .catch(() => {})
}

function handleOpenMaterialCalculation() {
  const currentOrder = pickPreviewOrder.value
  pickPreviewVisible.value = false
  if (!currentOrder) return
  router.push({
    path: '/production-material/calculation',
    query: { orderNo: currentOrder.orderNo, orderId: String(currentOrder.orderId) },
  })
}

const handlePrintOrder = (order: any) => {
  window.open(`/print/production-order/${order.orderId}`, '_blank')
}

// 查看流水（DEV-569）
const traceDrawerVisible = ref(false)
const currentTraceId = ref('')

// P4-C：生产履历（只读时间线）
const prodTraceVisible = ref(false)
const prodTraceOrderId = ref<number | null>(null)
const handleProductionTrace = (order: any) => {
  prodTraceOrderId.value = order?.orderId ?? null
  prodTraceVisible.value = true
}

// 工单换版记录（dev-20261011-013）
const workSpecUsageVisible = ref(false)
const workSpecUsageOrder = ref<ProductionOrderVO | null>(null)
const handleWorkSpecUsage = (order: ProductionOrderVO) => {
  workSpecUsageOrder.value = order
  workSpecUsageVisible.value = true
}
const handleWorkSpecUsageSuccess = () => {
  workSpecUsageVisible.value = false
  refreshData()
}

// 生产随工单详情抽屉（2026-08-11）
const workCardVisible = ref(false)
const workCardOrderId = ref<string | number>('')
const handleTrace = (order: any) => {
  currentTraceId.value = order.traceId || ''
  traceDrawerVisible.value = true
}

// 创建订单
const handleCreate = () => {
  currentOrder.value = null
  formDialogVisible.value = true
}

// 表单提交
const handleFormSubmit = async (data: ProductionOrderCreateDTO | ProductionOrderUpdateDTO) => {
  try {
    if ('orderId' in data) {
      // 更新订单
      await updateOrder(data as ProductionOrderUpdateDTO)
      ElMessage.success('更新订单成功')
    } else {
      // 创建订单
      await createOrder(data as ProductionOrderCreateDTO)
      ElMessage.success('创建订单成功')
    }
    formDialogVisible.value = false
    refreshData()
  } catch (error) {
    console.error('保存订单失败:', error)
    ElMessage.error('保存订单失败')
  }
}

const handleFormClose = () => {
  currentOrder.value = null
}

// 状态更新
const handleStatusSubmit = async (data: OrderStatusUpdateDTO) => {
  try {
    // V1 Release Fix：目标为 COMPLETED 时必须走正式 completeOrder（FQC/工序/数量 gate）
    if (data.orderStatus === OrderStatus.COMPLETED) {
      await completeExecution(String(data.orderId), { completedQuantity: 0 })
      ElMessage.success('工单已完成')
      statusDialogVisible.value = false
      refreshData()
      return
    }
    await updateOrderStatus(data)
    ElMessage.success('更新状态成功')
    statusDialogVisible.value = false
    refreshData()
  } catch (error: any) {
    console.error('更新状态失败:', error)
    const msg = error?.msg || error?.message || '更新状态失败'
    if (
      msg.includes('FQC') ||
      msg.includes('质检') ||
      msg.includes('完工检验') ||
      msg.includes('校验不通过') ||
      msg.includes('完成操作')
    ) {
      ElMessage.error('完工校验未通过，订单暂不能完成：' + msg)
    } else {
      ElMessage.error(msg)
    }
  }
}

const handleStatusClose = () => {
  currentOrder.value = null
}

// 删除确认
const handleDeleteConfirm = async (reason?: string) => {
  try {
    if (currentOrder.value) {
      // 删除单个订单
      await deleteOrder(currentOrder.value.orderId, reason)
      ElMessage.success('删除订单成功')
    } else if (selectedRows.value.length > 0) {
      // 批量删除
      const orderIds = selectedRows.value.map((order) => order.orderId)
      await batchDeleteOrders(orderIds, reason)
      ElMessage.success(`批量删除 ${orderIds.length} 个订单成功`)
    }
    deleteDialogVisible.value = false
    selectedRows.value = []
    refreshData()
  } catch (error) {
    console.error('删除订单失败:', error)
    ElMessage.error('删除订单失败')
  }
}

const handleDeleteClose = () => {
  currentOrder.value = null
}
</script>

<style scoped>
.production-order {
  padding: 20px;
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}

.page-title {
  margin: 0;
  font-size: 24px;
  font-weight: 500;
  color: #303133;
}

.batch-print-action {
  margin-bottom: 8px;
}

.gantt-view {
  min-height: 400px;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: #f5f7fa;
  border-radius: 4px;
  border: 1px solid #ebeef5;
}

.convert-check-row {
  line-height: 1.7;
}

.convert-checking {
  margin-bottom: 10px;
  color: #909399;
  font-size: 13px;
}
</style>

<style scoped>
.convert-check-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.convert-ink-option {
  display: flex;
  gap: 12px;
  align-items: center;
  flex-wrap: wrap;
  padding: 4px 10px;
  background: var(--el-color-primary-light-9);
  border-radius: 6px;
  margin-bottom: 8px;
}
.convert-ink-option span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.convert-split-title {
  font-size: 13px;
  margin: 10px 0 6px;
}
.converted-order-list {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}
</style>

<style scoped>
.convert-plan-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 10px 12px;
  background: var(--el-fill-color-extra-light);
  border-radius: 8px;
  margin-bottom: 8px;
}
.convert-plan-summary > div {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 4px 12px;
  min-width: 0;
}
.convert-plan-summary strong {
  font-size: 16px;
}
.convert-plan-summary span,
.convert-plan-summary dt {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.convert-plan-summary dl {
  display: flex;
  gap: 16px;
  margin: 0;
  flex-shrink: 0;
}
.convert-plan-summary dl > div {
  display: flex;
  align-items: baseline;
  gap: 8px;
}
.convert-plan-summary dd {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  text-align: right;
}
.convert-plan-summary dl > div:last-child dd {
  color: var(--el-color-primary);
}
.convert-split-summary {
  margin-top: 6px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.convert-split-table :deep(.el-table__cell) {
  width: 100%;
  padding: 4px 0;
}
@media (max-width: 700px) {
  .convert-plan-summary {
    flex-wrap: wrap;
    gap: 8px;
  }
  .convert-plan-summary dl {
    flex-wrap: wrap;
    gap: 8px 16px;
  }
}
:global(.plan-convert-dialog) {
  display: flex;
  flex-direction: column;
  max-height: 94vh;
  margin-bottom: 3vh;
}
:global(.plan-convert-dialog .el-dialog__header) {
  padding-bottom: 8px;
}
:global(.plan-convert-dialog .el-dialog__footer) {
  padding-top: 8px;
}
:global(.plan-convert-dialog .el-dialog__header),
:global(.plan-convert-dialog .el-dialog__footer) {
  flex-shrink: 0;
}
:global(.plan-convert-dialog .el-dialog__body) {
  min-height: 0;
  overflow-y: auto;
}
</style>
