<template>
  <div class="app-container">
    <!-- 搜索区域 -->
    <el-card class="search-card" shadow="never">
      <el-form :model="queryParams" ref="queryForm" :inline="true" label-width="80px">
        <el-form-item label="订单号" prop="orderNo">
          <el-input
            v-model="queryParams.orderNo"
            placeholder="请输入订单号"
            clearable
            style="width: 200px"
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item label="客户名称" prop="customerName">
          <el-input
            v-model="queryParams.customerName"
            placeholder="请输入客户名称"
            clearable
            style="width: 200px"
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item label="订单状态" prop="orderStatus">
          <el-select
            v-model="queryParams.orderStatus"
            placeholder="请选择订单状态"
            clearable
            style="width: 200px"
          >
            <el-option
              v-for="item in SalesOrderStatusEnum.items"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="订单日期">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
            style="width: 240px"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
          <el-button icon="Refresh" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 操作按钮区域 -->
    <el-card class="operation-card" shadow="never">
      <el-row :gutter="10" class="mb8">
        <el-col :span="1.5">
          <el-button
            type="primary"
            plain
            icon="Plus"
            v-hasPermi="['sales:order:add']"
            @click="handleAdd"
            >新增</el-button
          >
        </el-col>
        <el-col :span="1.5">
          <el-button
            type="success"
            plain
            icon="Edit"
            v-hasPermi="['sales:order:edit']"
            :disabled="single"
            @click="handleUpdate"
          >
            修改
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button
            type="danger"
            plain
            icon="Delete"
            v-hasPermi="['sales:order:delete']"
            :disabled="multiple"
            @click="handleDelete"
          >
            删除
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button
            type="warning"
            plain
            icon="Download"
            v-hasPermi="['sales:order:export']"
            @click="handleExport"
            >导出</el-button
          >
        </el-col>
        <el-col :span="1.5">
          <el-button
            type="success"
            plain
            icon="DocumentCopy"
            v-hasPermi="['sales:order:export']"
            @click="handleExportExcel"
            >导出Excel</el-button
          >
          <el-button
            type="warning"
            plain
            icon="CopyDocument"
            v-hasPermi="['sales:order:add']"
            :disabled="single"
            @click="handleCopySelected"
            >复制</el-button
          >
        </el-col>
      </el-row>
    </el-card>

    <!-- 数据表格 -->
    <el-card class="table-card" shadow="never">
      <el-table
        v-loading="loading"
        :data="orderList"
        @selection-change="handleSelectionChange"
        @sort-change="handleSortChange"
        border
      >
        <el-table-column type="selection" width="55" align="center" />
        <el-table-column label="订单号" align="center" prop="orderNo" width="180">
          <template #default="scope">
            <el-button link type="primary" @click="handleView(scope.row)">
              {{ scope.row.orderNo }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="客户名称" align="center" prop="customerName" width="180" />
        <el-table-column label="订单日期" align="center" prop="orderDate" width="120">
          <template #default="scope">
            <span>{{ parseDate(scope.row.orderDate) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="交货日期" align="center" prop="deliveryDate" width="120">
          <template #default="scope">
            <span>{{ parseDate(scope.row.deliveryDate) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="订单状态" prop="orderStatus" width="150">
          <template #default="scope">
            <el-tag :type="SalesOrderStatusEnum.getTagProps(scope.row.orderStatus).type">
              {{ SalesOrderStatusEnum.getLabel(scope.row.orderStatus) }}
            </el-tag>
            <!-- 分批发货（2026-09-21 dev-20260921-039）：发出部分后订单仍在生产中，这里标明已发/未发 -->
            <el-tag
              v-if="isPartialShipped(scope.row)"
              type="warning"
              size="small"
              style="margin-left: 4px"
            >
              已发 {{ scope.row.shippedQuantity }}/{{ scope.row.totalQuantity }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="确认书" width="230">
          <template #default="scope">
            <template v-if="confirmationStateOf(scope.row)">
              <el-tag :type="confirmationStateTagType(scope.row)" size="small">
                {{ confirmationStateLabel(scope.row) }}
              </el-tag>
              <div v-if="confirmationLatestSentText(scope.row)" class="money-sub">
                {{ confirmationLatestSentText(scope.row) }}
              </div>
            </template>
            <span v-else class="money-sub">—</span>
          </template>
        </el-table-column>
        <el-table-column label="生产状态" prop="prodStatus" width="120">
          <template #default="scope">
            <el-tag :type="ProdStatusEnum.getTagProps(scope.row.prodStatus).type">
              {{ ProdStatusEnum.getLabel(scope.row.prodStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="提交生产" width="170">
          <template #default="scope">
            <el-tag
              v-if="scope.row.productionSubmitStatus === ProductionSubmitStatusEnum.SUBMITTED.value"
              :type="ProductionSubmitStatusEnum.getTagProps(scope.row.productionSubmitStatus).type"
              size="small"
            >
              {{ ProductionSubmitStatusEnum.getLabel(scope.row.productionSubmitStatus) }}
            </el-tag>
            <span v-else class="money-sub">未提交</span>
            <div v-if="scope.row.productionSubmitTime" class="money-sub">
              {{ String(scope.row.productionSubmitTime).replace('T', ' ').slice(0, 16) }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="支付状态" prop="paymentStatus" width="120">
          <template #default="scope">
            <el-tag :type="PaymentStatusEnum.getTagProps(scope.row.paymentStatus).type">
              {{ PaymentStatusEnum.getLabel(scope.row.paymentStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="币种 / 汇率" align="center" width="110">
          <template #default="scope">
            <div>{{ scope.row.currency || 'CNY' }}</div>
            <div v-if="scope.row.currency && scope.row.currency !== 'CNY'" class="money-sub">
              1 {{ scope.row.currency }} = {{ scope.row.exchangeRate || '—' }} CNY
            </div>
          </template>
        </el-table-column>
        <el-table-column label="含税总额（折前）" align="right" prop="totalAmount" width="200">
          <template #default="scope">
            <div>
              {{ moneyPair(scope.row.totalAmount, scope.row.currency, scope.row.exchangeRate) }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="实际应收" align="right" prop="finalAmount" width="200">
          <template #default="scope">
            <div class="money-primary">
              {{ moneyPair(scope.row.finalAmount, scope.row.currency, scope.row.exchangeRate) }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="销售员" align="center" prop="salesManagerName" width="100" />
        <el-table-column label="创建时间" align="center" prop="createTime" width="180">
          <template #default="scope">
            <span>{{ parseTime(scope.row.createTime) }}</span>
          </template>
        </el-table-column>
        <TableActionColumn
          :actions="orderRowActions"
          :min-width="270"
          display="text"
          @action="handleOrderRowAction"
        />
      </el-table>

      <!-- 分页 -->
      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="queryParams.pageNum"
        v-model:limit="queryParams.pageSize"
        @pagination="getList"
      />
    </el-card>

    <!-- 审核对话框 -->
    <ReviewDialog
      v-model="reviewDialogVisible"
      :order-id="currentOrderId"
      @success="handleReviewSuccess"
    />

    <!-- 订单详情对话框 -->
    <OrderDetailDrawer v-model="detailOpen" :order-id="currentOrderId" @success="getList" />

    <!-- 确认凭证附件弹窗（dev-20261018-019：Upload + Manager 共用同一订单会话，
         与订单编辑页同一 sourceType+sourceId 队列；新上传待保存、随订单保存落定） -->
    <el-dialog
      v-model="confirmAttachmentVisible"
      :title="`确认凭证 - ${confirmAttachmentOrderNo}`"
      width="860px"
      append-to-body
      destroy-on-close
    >
      <template v-if="confirmAttachmentVisible && confirmAttachmentOrderId">
        <AttachmentUpload
          :session="confirmAttachSession"
          class="attach-block"
          :accept="['.pdf', '.doc', '.docx', '.xls', '.xlsx', '.jpg', '.jpeg', '.png']"
          button-text="上传确认凭证"
          drop-zone
          @uploaded="(item) => confirmAttachSession.registerUploaded(item.pending, item.ownership)"
          @error="onConfirmAttachError"
        />
        <AttachmentManager
          :session="confirmAttachSession"
          class="attach-block"
          title="确认凭证"
          source-type="sales_order"
          :source-no="confirmAttachmentOrderNo"
          row-save
          batch-save
          @error="onConfirmAttachError"
        />
        <div class="attach-hint">
          上传后点「保存附件」立即建立引用；类型/备注/排序随同一次保存提交。保存失败保留待保存项，可重试。
        </div>
      </template>
      <template #footer>
        <el-button :loading="confirmAttachSaving" @click="commitConfirmAttachments"
          >保存附件</el-button
        >
        <el-button type="primary" @click="confirmAttachmentVisible = false">关 闭</el-button>
      </template>
    </el-dialog>

    <CustomerReceiptDialog
      v-model="receiptDialogVisible"
      :order-id="receiptOrderId"
      @success="getList"
    />

    <SendConfirmationDialog
      v-model="sendDialogVisible"
      :order-id="sendOrderId"
      :order-no="sendOrderNo"
      @success="handleSendSuccess"
    />

    <!-- 验证对话框 -->
    <ValidationDialog
      v-model="validationDialogVisible"
      :mode="validationMode"
      :order-id="currentOrderId"
      :order-no="currentOrderNo"
      @success="handleValidationSuccess"
      @cancel="handleValidationCancel"
    />

    <TraceTimeline v-model="traceDrawerVisible" :traceId="currentTraceId" />
    <ShortageCheckDialog
      v-model="shortageCheckVisible"
      :order-id="shortageCheckOrderId"
      :order-no="shortageCheckOrderNo"
      @success="handleShortageCheckSuccess"
    />
  </div>
</template>

<script setup lang="ts">
defineOptions({
  name: 'SalesOrder',
})

import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElLoading } from 'element-plus'

const router = useRouter()
const route = useRoute()
import TraceTimeline from '@/components/TraceTimeline/index.vue'
import { orderApi } from '@/api/sales/order'
import { orderStatusApi } from '@/api/sales/orderStatus'
import { parseTime, download, parseDate } from '@/utils/format'
import { moneyPair } from './composables/useOrderForm'
import ReviewDialog from './components/ReviewDialog.vue'
import OrderDetailDrawer from './components/OrderDetailDrawer.vue'
import AttachmentUpload from '@/components/attachment/AttachmentUpload.vue'
import AttachmentManager from '@/components/attachment/AttachmentManager.vue'
import { attachmentRefApi } from '@/api/system/attachmentRef'
import {
  useAttachmentSession,
  type AttachmentChanges,
  type AttachmentSaveResult,
} from '@/composables/useAttachmentSession'
import ValidationDialog from './components/ValidationDialog.vue'
import CustomerReceiptDialog from './components/CustomerReceiptDialog.vue'
import SendConfirmationDialog from './components/SendConfirmationDialog.vue'
import {
  confirmationDocumentApi,
  type ConfirmationDocumentSendStatus,
} from '@/api/sales/confirmationDocument'
import ShortageCheckDialog from './components/ShortageCheckDialog.vue'
import type { SalesOrderProductVO, SalesOrderQueryDTO, SalesOrderVO } from '@/types/sales/order'
import {
  SalesOrderStatusEnum,
  PaymentStatusEnum,
  ProdStatusEnum,
  ProductionSubmitStatusEnum,
} from '@/enums/sales/OrderEnum'
import { ConfirmationDocumentStatusEnum } from '@/enums/sales/OrderConfirmationEnum'
import type { TableAction } from '@/components/common-ui/TableActionColumn/types'

const statusIs = (row: any, status: number) => row.orderStatus === status

// 确认书状态（未发送/已发送/内容变化/已回签）由后端统一判定；列表只缓存当前页状态。
// 放在行操作定义之前，列表动作契约测试可直接提取这份状态。
const confirmationSendStates = ref<Record<number, ConfirmationDocumentSendStatus>>({})
const confirmationStatusOf = (row: any) =>
  confirmationSendStates.value[Number(row.orderId)] ?? null
const confirmationStateOf = (row: any) => confirmationStatusOf(row)?.state ?? null
const confirmationStateTagType = (row: any) =>
  ConfirmationDocumentStatusEnum.getTagProps(confirmationStateOf(row) ?? '').type
const confirmationStateLabel = (row: any) => {
  const status = confirmationStatusOf(row)
  if (!status) return ''
  if (status.state === ConfirmationDocumentStatusEnum.SENT.value)
    return `已发送 V${status.latestSent?.versionNo ?? '?'}`
  if (status.state === ConfirmationDocumentStatusEnum.CHANGED.value)
    return `需发送新版本（已发送 V${status.latestSent?.versionNo ?? '?'}）`
  return ConfirmationDocumentStatusEnum.getLabel(status.state)
}
const confirmationLatestSentText = (row: any) => {
  const status = confirmationStatusOf(row)
  if (!status?.latestSent) return ''
  const record = status.sendRecords?.[0]
  const time = record?.sentTime || status.latestSent.sentTime
  const operator = record?.operatorName || record?.operator || status.latestSent.sentBy
  return [time ? String(time).replace('T', ' ').slice(0, 16) : '', operator || '']
    .filter(Boolean)
    .join(' · ')
}
const confirmationSendLabel = (row: any) => {
  const state = confirmationStateOf(row)
  if (state === ConfirmationDocumentStatusEnum.CHANGED.value) return '发送新版本'
  if (state === ConfirmationDocumentStatusEnum.SENT.value) return '重新发送'
  return '发送确认书'
}
const canReceiveConfirmation = (row: any) =>
  statusIs(row, SalesOrderStatusEnum.REVIEWED.value) &&
  confirmationStateOf(row) === ConfirmationDocumentStatusEnum.SENT.value

/** 部分发货：已发数量 > 0 且未发完（订单仍停在生产中） */
const isPartialShipped = (row: any) =>
  Number(row.shippedQuantity || 0) > 0 &&
  Number(row.shippedQuantity || 0) < Number(row.totalQuantity || 0)
const orderRowActions: TableAction<any>[] = [
  { key: 'trace', label: '查看流水', type: 'info' },

  {
    key: 'submit',
    label: '提交审核',
    permission: 'sales:order:submit',
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.DRAFT.value),
  },
  {
    key: 'startReview',
    label: '审核',
    permission: 'sales:order:review',
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.PENDING_REVIEW.value),
    disabled: () => reviewDialogVisible.value || startingReviewIds.value.size > 0,
  },
  {
    key: 'review',
    label: '审核',
    permission: 'sales:order:approve',
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.REVIEWING.value),
    disabled: () => reviewDialogVisible.value || startingReviewIds.value.size > 0,
  },
  {
    key: 'send',
    label: ({ row }) => confirmationSendLabel(row),
    permission: 'sales:order:edit',
    visible: ({ row }) =>
      statusIs(row, SalesOrderStatusEnum.REVIEWED.value) &&
      confirmationStateOf(row) !== ConfirmationDocumentStatusEnum.SIGNED.value,
  },
  {
    key: 'receipt',
    label: '客户回签',
    permission: 'sales:order:confirmation:receipt:edit',
    visible: ({ row }) =>
      statusIs(row, SalesOrderStatusEnum.REVIEWED.value) &&
      confirmationStateOf(row) !== ConfirmationDocumentStatusEnum.SIGNED.value,
    disabled: ({ row }) => !canReceiveConfirmation(row),
    disabledReason: ({ row }) => {
      if (confirmationStateOf(row) === ConfirmationDocumentStatusEnum.CHANGED.value)
        return '确认书内容已变化，请先发送新版本后再登记客户回签'
      if (confirmationStateOf(row) === ConfirmationDocumentStatusEnum.UNSENT.value)
        return '确认书尚未发送，请先发送确认书'
      return '确认书当前不可登记客户回签'
    },
  },

  // {
  //   key: 'proof',
  //   label: '确认凭证',
  //   type: 'info',
  //   permission: 'sales:order:view',
  //   visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.CONFIRMED.value),
  // },
  {
    key: 'resubmit',
    label: '重新提交',
    permission: 'sales:order:submit',
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.REJECTED.value),
  },

  {
    key: 'delivery',
    label: '查看发货',
    permission: 'sales:delivery:view',
    // 与后端 SalesDeliveryWorkflowService 口径对齐：仅「生产中 / 已发货 / 已完成」可进入发货（已完成用于回看发货与签收记录）
    visible: ({ row }) =>
      [
        SalesOrderStatusEnum.PRODUCING.value,
        SalesOrderStatusEnum.SHIPPED.value,
        SalesOrderStatusEnum.COMPLETED.value,
      ].includes(row.orderStatus),
  },
  {
    key: 'shortage',
    label: '齐套检查',
    type: 'info',
    permission: 'sales:inventory:alert:check',
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.CONFIRMED.value),
  },
  {
    key: 'submitProduction',
    label: '提交生产',
    type: 'success',
    permission: 'sales:order:edit',
    visible: ({ row }) =>
      statusIs(row, SalesOrderStatusEnum.CONFIRMED.value) &&
      row.productionSubmitStatus !== ProductionSubmitStatusEnum.SUBMITTED.value,
  },
  {
    key: 'complete',
    label: '完成订单',
    type: 'success',
    permission: 'sales:order:edit',
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.SHIPPED.value),
  },
  {
    key: 'completed',
    label: '订单已完成',
    type: 'info',
    disabled: true,
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.COMPLETED.value),
  },
  {
    key: 'cancelled',
    label: '订单已取消',
    type: 'info',
    disabled: true,
    visible: ({ row }) => statusIs(row, SalesOrderStatusEnum.CANCELLED.value),
  },
  {
    key: 'edit',
    label: '修改',
    permission: 'sales:order:edit',
    visible: ({ row }) =>
      [SalesOrderStatusEnum.DRAFT.value, SalesOrderStatusEnum.REJECTED.value].includes(
        row.orderStatus
      ),
  },
  {
    key: 'cancel',
    label: '取消订单',
    type: 'danger',
    permission: 'sales:order:edit',
    visible: ({ row }) =>
      ![
        SalesOrderStatusEnum.SHIPPED.value,
        SalesOrderStatusEnum.COMPLETED.value,
        SalesOrderStatusEnum.CANCELLED.value,
      ].includes(row.orderStatus),
  },
]
const handleOrderRowAction = (key: string, row: any) => {
  const handlers: Record<string, () => void> = {
    trace: () => showTrace(row),
    submit: () => void handleSubmitReview(row),
    startReview: () => void handleStartReview(row),
    review: () => handleReview(row),
    printReview: () => handleReviewPrint(row, 47),
    printChangeReview: () => handleReviewPrint(row, 53),
    resubmit: () => void handleResubmit(row),
    send: () => handleSendConfirmation(row),
    receipt: () => handleReceipt(row),
    shortage: () => handleRecheckShortage(row),
    submitProduction: () => void handleSubmitProduction(row),
    proof: () => openConfirmAttachment(row),
    delivery: () =>
      void router.push({
        path: '/sales/delivery',
        query: { orderId: String(row.orderId), orderNo: row.orderNo },
      }),
    complete: () => void handleCompleteOrder(row),
    cancel: () => void handleCancelOrder(row),
    edit: () => handleUpdate(row),
  }
  handlers[key]?.()
}

// 查询参数
const queryParams = reactive<SalesOrderQueryDTO>({
  pageNum: 1,
  pageSize: 10,
  // 销售订单列表只显示标准订单(1)，样品单走样品单页，避免混入（DEV-xxx 修复）
  orderType: 1,
  orderNo: undefined,
  customerName: undefined,
  orderStatus: undefined,
  orderDateStart: undefined,
  orderDateEnd: undefined,
  orderByColumn: undefined,
  isAsc: undefined,
})

// 响应式数据
const loading = ref(false)
const ids = ref<number[]>([])
const selectedRow = ref<any>(null)
const single = ref(true)
const multiple = ref(true)
const total = ref(0)
const detailOpen = ref(false)
const dateRange = ref<string[]>([])

// 审核相关
const reviewDialogVisible = ref(false)
const currentOrderId = ref(0)
const currentOrderNo = ref('')

// 验证相关
const validationDialogVisible = ref(false)
const validationMode = ref<'submit' | 'resubmit'>('submit')
const receiptDialogVisible = ref(false)
const receiptOrderId = ref(0)
const sendDialogVisible = ref(false)
const sendOrderId = ref(0)
const sendOrderNo = ref('')
// 表格数据
const orderList = ref<any[]>([])

// 当前页订单读取确认书发送状态；发送/回签入口只消费后端统一判定结果。
const loadConfirmationStates = async (rows: any[]) => {
  const targets = rows.filter((row) =>
    [
      SalesOrderStatusEnum.REVIEWED.value,
      SalesOrderStatusEnum.CONFIRMED.value,
      SalesOrderStatusEnum.PRODUCING.value,
      SalesOrderStatusEnum.SHIPPED.value,
      SalesOrderStatusEnum.COMPLETED.value,
    ].includes(row.orderStatus),
  )
  if (!targets.length) {
    confirmationSendStates.value = {}
    return
  }
  const entries = await Promise.all(
    targets.map(async (row) => {
      try {
        const result = await confirmationDocumentApi.status(row.orderId)
        return [Number(row.orderId), result?.data ?? null] as const
      } catch (error) {
        console.warn('读取确认书发送状态失败', row.orderId, error)
        return [Number(row.orderId), null] as const
      }
    }),
  )
  const states: Record<number, ConfirmationDocumentSendStatus> = {}
  for (const [orderId, status] of entries) {
    if (status) states[orderId] = status
  }
  confirmationSendStates.value = states
}

// 获取订单列表
const getList = async () => {
  loading.value = true
  try {
    if (dateRange.value && dateRange.value.length === 2) {
      queryParams.orderDateStart = dateRange.value[0]
      queryParams.orderDateEnd = dateRange.value[1]
    } else {
      queryParams.orderDateStart = undefined
      queryParams.orderDateEnd = undefined
    }

    const response = await orderApi.getOrders(queryParams)
    orderList.value = response.data?.records || []
    total.value = response.data?.total || 0
    await loadConfirmationStates(orderList.value)
  } catch (error) {
    console.error('获取订单列表失败:', error)
    ElMessage.error('获取订单列表失败')
  } finally {
    loading.value = false
  }
}

// 搜索按钮操作
const handleQuery = () => {
  queryParams.pageNum = 1
  getList()
}

// 重置按钮操作
const resetQuery = () => {
  dateRange.value = []
  Object.assign(queryParams, {
    pageNum: 1,
    pageSize: 10,
    orderNo: undefined,
    customerName: undefined,
    orderStatus: undefined,
    startDate: undefined,
    endDate: undefined,
    orderByColumn: undefined,
    isAsc: undefined,
  })
  getList()
}

// 多选框选中数据
const handleSelectionChange = (selection: any[]) => {
  ids.value = selection.map((item) => item.orderId)
  selectedRow.value = selection.length === 1 ? selection[0] : null
  single.value = selection.length !== 1
  multiple.value = !selection.length
}

// 排序触发
const handleSortChange = (column: any) => {
  if (column.prop && column.order) {
    queryParams.orderByColumn = column.prop
    queryParams.isAsc = column.order === 'ascending' ? 'asc' : 'desc'
  } else {
    queryParams.orderByColumn = undefined
    queryParams.isAsc = undefined
  }
  getList()
}

// 新增订单
const handleAdd = () => {
  router.push('/sales/order/add')
}

// 修改订单
const handleUpdate = (row?: any) => {
  const orderId = row?.orderId || ids.value[0]
  if (!orderId) {
    ElMessage.warning('请选择要修改的订单')
    return
  }

  // 检查订单状态是否可修改
  const order = orderList.value.find((o) => o.orderId === orderId)
  if (order && order.orderStatus !== 1 && order.orderStatus !== 5) {
    ElMessage.warning('只有草稿或已驳回状态的订单才能修改')
    return
  }

  router.push(`/sales/order/edit/${orderId}`)
}

// 删除订单
const handleDelete = (row?: any) => {
  const orderIds = row?.orderId || ids.value
  ElMessageBox.confirm('是否确认删除订单号为"' + orderIds + '"的数据项？', '警告', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
    .then(() => orderApi.deleteOrder(orderIds))
    .then(() => {
      getList()
      ElMessage.success('删除成功')
    })
    .catch(() => {})
}

// 导出订单
const handleExport = () => {
  ElMessageBox.confirm('是否确认导出所有订单数据项？', '警告', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
    .then(() => {
      const loading = ElLoading.service({ text: '导出中...', lock: true })
      return orderApi
        .exportOrders(queryParams)
        .then((response: any) => {
          download(response, '订单列表.xlsx')
        })
        .finally(() => loading.close())
    })
    .catch(() => {})
}

// 导出Excel（单张订单表单，需选中一行）
const handleExportExcel = () => {
  const orderId = ids.value[0]
  if (!orderId) {
    ElMessage.warning('请先选中一行订单')
    return
  }
  orderApi.exportOrderExcel(orderId).then((response: any) => {
    download(response, `销售订单_${orderId}.xlsx`)
  })
}

// 提交审核
const handleSubmitReview = async (row: any) => {
  try {
    // 先打开验证对话框
    validationMode.value = 'submit'
    currentOrderId.value = row.orderId
    currentOrderNo.value = row.orderNo
    validationDialogVisible.value = true
  } catch (error) {
    console.error('打开验证对话框失败', error)
  }
}

// 待审核订单从同一入口开始并直接打开窗口，结果仍由审核人明确选择。
const startingReviewIds = ref(new Set<number>())
const handleStartReview = async (row: any) => {
  if (reviewDialogVisible.value || startingReviewIds.value.size > 0) return
  if (statusIs(row, SalesOrderStatusEnum.REVIEWING.value)) {
    handleReview(row)
    return
  }
  startingReviewIds.value.add(row.orderId)
  try {
    await orderStatusApi.startReview(row.orderId)
    row.orderStatus = SalesOrderStatusEnum.REVIEWING.value
    handleReview(row)
    await getList()
  } catch (error) {
    if (error !== 'cancel') {
      console.error('开始审核失败', error)
    }
  } finally {
    startingReviewIds.value.delete(row.orderId)
  }
}

// 统一审核入口，不预设审核结果。
const handleReview = (row: any) => {
  if (reviewDialogVisible.value) return
  currentOrderId.value = row.orderId
  reviewDialogVisible.value = true
}

// 重新提交审核：与提交审核共用订单交接确认弹窗，可核对/修改打样与承接人；提交按钮调用 resubmit
const handleResubmit = (row: any) => {
  validationMode.value = 'resubmit'
  currentOrderId.value = row.orderId
  currentOrderNo.value = row.orderNo
  validationDialogVisible.value = true
}

// 发送确认书（列表行操作入口；详情只读展示）
const handleSendConfirmation = (row: any) => {
  sendOrderId.value = row.orderId
  sendOrderNo.value = row.orderNo
  sendDialogVisible.value = true
}

const handleSendSuccess = async () => {
  await getList()
}

// 提交生产（dev-20261217-021）：回签后列表行操作；后端只做销售交接并自动生成计划，不预占库存。
const handleSubmitProduction = async (row: any) => {
  if (!row?.orderId) return
  try {
    const preResponse: any = await orderStatusApi.precheckSubmitProduction(row.orderId)
    const precheck = preResponse?.data
    if (!precheck) {
      ElMessage.error('提交生产前检查失败：接口未返回检查结果')
      return
    }
    if (precheck.blocked) {
      const blockers = (precheck.blockers || [])
        .filter((item: any) => !item.passed)
        .map((item: any) => `${item.label}：${item.message}`)
        .join('；')
      ElMessage.error(blockers || '当前订单不满足提交生产条件')
      return
    }
    const warningRows = (precheck.warnings || []).filter(
      (item: any) => !item.passed || item.requiresConfirmation,
    )
    const warningText = warningRows.length
      ? warningRows.map((item: any) => `${item.label}：${item.message}`).join('\n')
      : '资源与规范资料未发现需提醒项'
    try {
      await ElMessageBox.confirm(
        `${warningText}\n\n提交生产将自动为每个产品生成生产计划（不预占库存、不固定最终生产数量），是否继续？`,
        '提交生产',
        { confirmButtonText: '提交生产', cancelButtonText: '取消', type: 'warning' },
      )
    } catch {
      return
    }
    let confirmVersion = false
    if (precheck.requiresConfirmation) {
      const issueText =
        (precheck.issues || [])
          .filter((issue: any) => issue.kind !== 'NO_PUBLISHED')
          .map((issue: any) => issue.message)
          .join('\n') || '规范版本需二次确认'
      try {
        await ElMessageBox.confirm(
          `${issueText}\n\n确认按最新已发布版本排产并继续提交生产？`,
          '规范版本二次确认',
          { confirmButtonText: '确认并提交', cancelButtonText: '取消', type: 'warning' },
        )
      } catch {
        return
      }
      confirmVersion = true
    }
    const response: any = await orderStatusApi.submitProduction(row.orderId, confirmVersion)
    const result = response?.data
    ElMessage.success(
      result?.alreadySubmitted
        ? '该订单已提交生产，已存在生产计划，未重复生成'
        : `提交生产成功，已生成生产计划 ${result?.planCount ?? 0} 张`,
    )
    const resultWarnings = (result?.warnings || [])
      .filter((item: any) => !item.passed || item.requiresConfirmation)
      .map((item: any) => `${item.label}：${item.message}`)
      .join('\n')
    if (resultWarnings) {
      await ElMessageBox.alert(resultWarnings, '提交生产预警（已留存）', {
        confirmButtonText: '知道了',
        type: 'warning',
      }).catch(() => {})
    }
    await getList()
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') {
      console.error('提交生产失败', error)
      ElMessage.error(error?.msg || error?.message || '提交生产失败')
    }
  }
}

// 客户回签（仅列表行操作入口；确认书未发送时不可用）
const handleReceipt = (row: any) => {
  if (!canReceiveConfirmation(row)) {
    const state = confirmationStateOf(row)
    if (state === ConfirmationDocumentStatusEnum.CHANGED.value)
      ElMessage.warning('确认书内容已变化，请先发送新版本后再登记客户回签')
    else ElMessage.warning('确认书尚未发送或已回签，请先确认发送状态')
    return
  }
  receiptOrderId.value = row.orderId
  receiptDialogVisible.value = true
}

// 确认凭证附件（截图/文件查看与补充）
const confirmAttachmentVisible = ref(false)
const confirmAttachmentOrderId = ref<number>()
const confirmAttachmentOrderNo = ref('')
const confirmAttachmentTraceId = ref('')
/**
 * 列表「确认凭证」弹窗的附件会话（dev-20261018-019）：
 * - 与订单编辑页同一 sourceType + sourceId ⇒ 同一份待保存队列（localStorage 按来源+单据键隔离）；
 * - 订单此时已确认、没有「订单保存」可搭，因此弹窗内「保存附件」统一落定：新上传先待保存，
 *   点保存才建引用；失败保留、成功才清已接受项（001 §2-4 / §7-1 的保存语义）。
 * - 产品级/整单级按后端冻结契约：本弹窗只上传整单级确认凭证，不改已有引用的产品归属。
 */
const confirmAttachSession = useAttachmentSession({
  sourceType: 'sales_order',
  sourceId: computed(() => confirmAttachmentOrderId.value ?? null),
  traceId: computed(() => confirmAttachmentTraceId.value),
  viewPerm: 'sales:order:view',
  editPerm: 'sales:order:edit',
  saveHandler: saveConfirmAttachInfo,
})
const confirmAttachSaving = ref(false)

async function saveConfirmAttachInfo(changes: AttachmentChanges): Promise<AttachmentSaveResult> {
  const sourceId = Number(confirmAttachmentOrderId.value)
  if (!sourceId) throw new Error('订单尚未保存，不能上传确认凭证')
  const acceptedUploads: { attachmentId: number; refId: number }[] = []
  for (const entry of changes.uploads) {
    if (!entry.documentType) {
      throw new Error(`附件「${entry.fileName || entry.attachmentId}」未选择资料类型`)
    }
    const res: any = await attachmentRefApi.createRef({
      attachmentId: entry.attachmentId,
      sourceType: 'sales_order',
      sourceId,
      productId: null,
      productCode: null,
      documentType: entry.documentType,
    })
    const refId = Number(res?.data)
    if (!refId) throw new Error(res?.msg || '确认凭证附件保存失败')
    acceptedUploads.push({ attachmentId: entry.attachmentId, refId })
  }
  const acceptedUpdates: number[] = []
  if (changes.updates.length) {
    const items = changes.updates.map((u) => ({
      refId: u.refId,
      documentType: u.documentType,
      remark: u.remark,
      sortOrder: u.sortOrder,
    }))
    await attachmentRefApi.batchUpdate(items)
    acceptedUpdates.push(...items.map((i) => i.refId))
  }
  return { acceptedUploads, acceptedUpdates }
}

async function commitConfirmAttachments() {
  if (!confirmAttachmentOrderId.value) return
  confirmAttachSaving.value = true
  try {
    const committed = await confirmAttachSession.commit({ kind: 'all' })
    if (!committed.validation.ok) {
      ElMessage.warning(committed.validation.issues[0]?.message || '附件未就绪，请处理后重试')
      return
    }
    ElMessage.success('附件已保存')
  } catch (e: any) {
    ElMessage.error(e?.message || '附件保存失败')
  } finally {
    confirmAttachSaving.value = false
  }
}

function onConfirmAttachError(payload: { action: string; message: string }) {
  if (payload.action === 'upload') return
  ElMessage.error(payload.message || '附件处理失败')
}

const openConfirmAttachment = (row: any) => {
  confirmAttachmentOrderId.value = row.orderId
  confirmAttachmentOrderNo.value = row.orderNo || ''
  confirmAttachmentTraceId.value = row.traceId || ''
  confirmAttachmentVisible.value = true
}

// 订单齐套检查：打开只读试算预览，确认后才生成预警
const shortageCheckVisible = ref(false)
const shortageCheckOrderId = ref(0)
const shortageCheckOrderNo = ref('')
const handleRecheckShortage = (row: any) => {
  shortageCheckOrderId.value = row.orderId
  shortageCheckOrderNo.value = row.orderNo || ''
  shortageCheckVisible.value = true
}

const handleShortageCheckSuccess = async (summary: { shortageCount: number }) => {
  if (summary.shortageCount === 0) {
    ElMessage.success('齐套检查完成：无缺料（含在途已覆盖），未生成缺料预警')
    return
  }
  try {
    await ElMessageBox.confirm(
      `缺料预警已生成（${summary.shortageCount} 种物料），是否前往【库存预警】查看？`,
      '齐套检查完成',
      {
        confirmButtonText: '前往查看',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
    router.push('/inventory/alert')
  } catch (error) {
    // 取消后留在当前页面
  }
}

// 完成订单
const handleCompleteOrder = async (row: any) => {
  try {
    await ElMessageBox.confirm(`确定要完成订单【${row.orderNo}】吗？`, '完成订单', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'info',
    })
    await orderStatusApi.completeOrder(row.orderId)
    ElMessage.success('订单完成')
    getList()
  } catch (error) {
    if (error !== 'cancel') {
      console.error('完成订单失败', error)
    }
  }
}

// 取消订单
const handleCancelOrder = async (row: any) => {
  try {
    const { value: reason } = await ElMessageBox.prompt('请输入取消原因', '取消订单', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      inputType: 'textarea',
      inputPlaceholder: '请输入取消原因',
      inputValidator: (value) => {
        if (!value) return '请填写取消原因'
        return true
      },
    })
    await orderStatusApi.cancelOrder(row.orderId, reason)
    ElMessage.success('取消订单成功')
    getList()
  } catch (error) {
    if (error !== 'cancel') {
      console.error('取消订单失败', error)
    }
  }
}

const handleCopySelected = () => {
  if (!selectedRow.value) return
  handleCopyOrder(selectedRow.value)
}

// 复制订单（已取消等终态订单一键重新生成新草稿单）
const handleCopyOrder = async (row: any) => {
  try {
    await ElMessageBox.confirm(
      `确定复制订单【${row.orderNo}】生成一张新的草稿订单吗？`,
      '复制订单',
      { confirmButtonText: '确定', cancelButtonText: '取消', type: 'info' }
    )
    const res: any = await orderApi.copyOrder(row.orderId)
    if (res?.code === 200) {
      ElMessage.success(`复制成功，新订单已生成（草稿）`)
      getList()
    } else {
      ElMessage.error(res?.msg || '复制失败')
    }
  } catch (error) {
    if (error !== 'cancel') {
      console.error('复制订单失败', error)
    }
  }
}

// 查看详情
const handleView = (row: any) => {
  currentOrderId.value = row.orderId
  detailOpen.value = true
}

// 审核成功回调
const handleReviewSuccess = () => {
  getList()
}

// 验证成功回调
// 2026-08-18 修复：子组件 ValidationDialog 已调用 submitOrderReview 提交审核，
// 这里只刷新列表，不再重复提交（此前一次点击会触发两次接口调用，第二次必失败）
const handleValidationSuccess = async () => {
  getList()
}

// 验证取消回调
const handleValidationCancel = () => {
  // 用户取消了验证，不做任何操作
  console.log('用户取消了订单验证')
}

// 组件挂载时获取数据
onMounted(async () => {
  await getList()
  const bizId = Number(route.query.bizId)
  if (!bizId) return
  try {
    const res = await orderApi.getOrder(bizId)
    if (!res?.data) return
    handleView(res.data)
    const { bizId: _bizId, ...query } = route.query
    router.replace({ path: route.path, query })
  } catch {
    // 目标不存在或无权限时保持正常列表
  }
})
// 链路追踪抽屉
const traceDrawerVisible = ref(false)
const currentTraceId = ref('')
const currentBizId = ref('')
function showTrace(row: any) {
  currentTraceId.value = row.traceId || ''
  currentBizId.value = row.orderId ? String(row.orderId) : ''
  traceDrawerVisible.value = true
}

function handleReviewPrint(row: any, templateId: 47 | 53) {
  router.push({
    path: '/sales/order/review-print',
    query: { orderId: row.orderId, templateId },
  })
}
</script>

<style scoped lang="scss">
.app-container {
  padding: 20px;
}

.search-card,
.operation-card,
.table-card {
  margin-bottom: 20px;
}

.operation-buttons {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.mb8 {
  margin-bottom: 8px;
}

/* 确认凭证弹窗（Upload / Manager） */
.attach-block {
  margin-bottom: 8px;
}
.attach-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

/* 金额口径（dev-20261019-020）：人民币为主，折合原币作副行 */
.money-sub {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}
.money-primary {
  font-weight: 600;
}
</style>
