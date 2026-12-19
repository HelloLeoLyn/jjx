<template>
  <div class="outbound-list">
    <!-- 页面标题（2026-08-18：统一出库管理视图，含生产领料单，按类型筛选/标签区分） -->
    <div class="page-title" style="font-size: 16px; font-weight: 600; margin-bottom: 12px">
      {{ isInk ? '油墨原料出库' : '出库管理' }}
    </div>
    <!-- 搜索栏 -->
    <el-card class="search-card">
      <el-form :model="queryParams" :inline="true">
        <el-form-item label="出库单号">
          <el-input
            v-model="queryParams.outboundNo"
            placeholder="请输入出库单号"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item label="出库类型">
          <el-select
            v-model="queryParams.outboundType"
            placeholder="请选择"
            clearable
            style="width: 120px"
          >
            <el-option label="销售出库" value="sales" />
            <el-option label="生产领料" value="production" />
            <el-option label="退货出库" value="return" />
            <el-option label="调拨出库" value="transfer" />
            <el-option label="其他出库" value="other" />
          </el-select>
        </el-form-item>
        <el-form-item label="仓库">
          <el-select
            v-model="queryParams.warehouseId"
            placeholder="请选择仓库"
            :clearable="!isInk"
            :disabled="isInk"
            style="width: 150px"
          >
            <el-option
              v-for="w in warehouseOptions"
              :key="w.warehouseId"
              :label="w.warehouseName"
              :value="String(w.warehouseId)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select
            v-model="queryParams.status"
            placeholder="请选择"
            clearable
            style="width: 120px"
          >
            <el-option
              :label="OutboundOrderStatusEnum.DRAFT.label"
              :value="OutboundOrderStatusEnum.DRAFT.value"
            />
            <el-option
              :label="OutboundOrderStatusEnum.PENDING.label"
              :value="OutboundOrderStatusEnum.PENDING.value"
            />
            <el-option
              :label="OutboundOrderStatusEnum.APPROVED.label"
              :value="OutboundOrderStatusEnum.APPROVED.value"
            />
            <el-option
              :label="OutboundOrderStatusEnum.OUT_CONFIRM.label"
              :value="OutboundOrderStatusEnum.OUT_CONFIRM.value"
            />
            <el-option
              :label="OutboundOrderStatusEnum.CANCELLED.label"
              :value="OutboundOrderStatusEnum.CANCELLED.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="补料来源">
          <!-- dev-20260923-025：按补料来源类型筛选（含试制调机/来料不良两类新增） -->
          <el-select
            v-model="queryParams.supplementReasonType"
            placeholder="全部 / 仅补料"
            clearable
            style="width: 170px"
          >
            <el-option label="生产超耗/现场缺料" value="PRODUCTION_OVERUSE" />
            <el-option label="报废后补产" value="SCRAP_REPLENISHMENT" />
            <el-option label="试制调机" value="TRIAL_ADJUSTMENT" />
            <el-option label="来料不良" value="INCOMING_DEFECT" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 操作栏 -->
    <el-card class="operation-card">
      <el-row :gutter="10">
        <el-col :span="1.5">
          <el-button v-if="!isInk || hasPermission('ink:issue')" type="primary" @click="handleCreate">
            <el-icon><Plus /></el-icon>{{ isInk ? '新建原料出库单' : '新建出库单' }}
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button @click="handleExport">
            <el-icon><Download /></el-icon>导出
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button :disabled="selectedRows.length !== 1" @click="handlePrintLabel">
            <el-icon><Printer /></el-icon>打印标签
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button @click="handleRefresh">
            <el-icon><Refresh /></el-icon>刷新
          </el-button>
        </el-col>
      </el-row>
    </el-card>

    <!-- 表格 -->
    <el-card class="table-card">
      <el-table
        v-loading="loading"
        :data="outboundList"
        border
        style="width: 100%"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="50" align="center" />
        <el-table-column label="出库单号" prop="outboundNo" min-width="150" />
        <el-table-column label="出库类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="getOutboundTypeTag(row.outboundType)" size="small">
              {{ row.outboundTypeName }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="仓库" prop="warehouseName" width="120" />
        <!-- 2026-08-18：统一视图——生产领料显示来源工单，其他显示客户 -->
        <el-table-column label="来源" width="180" show-overflow-tooltip>
          <template #default="{ row }">
            {{ sourceText(row) }}
            <!-- dev-20260923-025：补料来源展示（超耗 / 报废补产 / 试制调机 / 来料不良） -->
            <el-tooltip
              v-if="row.supplementReasonType"
              :content="row.supplementReason || ''"
              placement="top"
            >
              <el-tag type="warning" size="small" effect="plain" style="margin-left: 4px">
                补料·{{ row.supplementReasonTypeName || row.supplementReasonType }}
              </el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="总数量" prop="totalQuantity" width="100" align="right">
          <template #default="{ row }">
            {{ formatNumber(row.totalQuantity) }}
          </template>
        </el-table-column>
        <el-table-column label="总金额" prop="totalAmount" width="120" align="right">
          <template #default="{ row }"> ¥ {{ formatCurrency(row.totalAmount) }} </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="getStatusTag(row.status)" size="small">
              {{ row.statusName }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建人" prop="createBy" width="100" />
        <el-table-column label="创建时间" prop="createTime" width="150" align="center" />
        <el-table-column label="操作" min-width="250" fixed="right">
          <template #default="{ row }">
            <el-button v-if="!isInk" link type="info" @click="showTrace(row)">流水</el-button>
            <el-button link type="primary" @click="handleView(row)">详情</el-button>
            <el-button v-if="!isInk" link type="info" @click="handlePrint(row)">打印</el-button>
            <el-button
              v-if="row.status === OutboundOrderStatusEnum.DRAFT.value"
              link
              type="primary"
              v-hasPermi="outboundEditPerms"
              @click="handleEdit(row)"
              >编辑</el-button
            >
            <el-button
              v-if="
                !isInk &&
                row.outboundType === 'production' &&
                row.sourceType === 'work_order' &&
                row.status === OutboundOrderStatusEnum.PENDING.value
              "
              link
              type="success"
              v-hasPermi="['inventory:outbound:approve']"
              @click="handleApprovePick(row)"
              >审核通过</el-button
            >
            <el-button
              v-if="
                !isInk &&
                row.outboundType === 'production' &&
                row.sourceType === 'work_order' &&
                row.status === OutboundOrderStatusEnum.PENDING.value
              "
              link
              type="danger"
              v-hasPermi="['inventory:outbound:approve']"
              @click="handleRejectPick(row)"
              >驳回</el-button
            >
            <el-button
              v-if="
                row.status === OutboundOrderStatusEnum.APPROVED.value ||
                (row.outboundType !== 'production' &&
                  row.status === OutboundOrderStatusEnum.PENDING.value)
              "
              link
              type="warning"
              v-hasPermi="outboundEditPerms"
              @click="handleConfirm(row)"
              >{{ row.outboundType === 'production' ? '确认发料' : '确认出库' }}</el-button
            >
            <el-button
              v-if="
                !isInk &&
                row.sourceType === 'sample' &&
                (row.status === OutboundOrderStatusEnum.PENDING.value ||
                  row.status === OutboundOrderStatusEnum.APPROVED.value)
              "
              link
              type="danger"
              v-hasPermi="outboundEditPerms"
              @click="handleCancelSamplePick(row)"
              >作废</el-button
            >
          </template>
        </el-table-column>
      </el-table>

      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="queryParams.current"
        v-model:limit="queryParams.pageSize"
        @pagination="getList"
      />
    </el-card>

    <!-- 查看流水（DEV-569） -->
    <TraceTimeline v-model="traceDrawerVisible" :traceId="currentTraceId" />

    <!-- 出库单详情弹窗（DEV-661：含基本信息/明细/库存流水） -->
    <el-dialog
      v-model="detailVisible"
      :title="`出库单详情 - ${detailNo}`"
      width="1200px"
      append-to-body
    >
      <template v-if="currentDetail">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="单据号">{{ currentDetail.outboundNo }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{
            currentDetail.outboundTypeName
          }}</el-descriptions-item>
          <el-descriptions-item label="仓库">{{
            currentDetail.warehouseName || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ currentDetail.statusName }}</el-descriptions-item>
          <el-descriptions-item label="来源单号">{{
            currentDetail.sourceNo || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="总数量">{{
            formatNumber(currentDetail.totalQuantity)
          }}</el-descriptions-item>
          <el-descriptions-item label="总金额"
            >¥ {{ formatCurrency(currentDetail.totalAmount) }}</el-descriptions-item
          >
          <el-descriptions-item label="创建人">{{
            currentDetail.createBy || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{
            currentDetail.createTime || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{
            currentDetail.remark || '-'
          }}</el-descriptions-item>
        </el-descriptions>

        <el-divider content-position="left">出库明细</el-divider>
        <ProductionPickAllocationPanel
          v-if="
            currentDetail.outboundType === 'production' && currentDetail.sourceType === 'work_order'
          "
          :outbound-id="currentDetail.outboundId"
          :detail="currentDetail"
          @changed="refreshAllocationDetail"
        />
        <PickDetailTable v-else :rows="currentDetail.items || []" />

        <el-divider content-position="left">库存流水（DEV-661）</el-divider>
        <el-table
          v-loading="txLoading"
          :data="detailTransactions"
          border
          size="small"
          style="width: 100%"
        >
          <el-table-column label="物料" prop="materialCode" width="110" />
          <el-table-column label="名称" prop="materialName" min-width="120" show-overflow-tooltip />
          <el-table-column label="变动" prop="quantity" width="90" align="right">
            <template #default="{ row }">
              <span :style="{ color: row.quantity < 0 ? '#f56c6c' : '#67c23a' }">
                {{ row.quantity > 0 ? '+' : '' }}{{ formatNumber(row.quantity) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="变动前" prop="beforeQuantity" width="80" align="right" />
          <el-table-column label="变动后" prop="afterQuantity" width="80" align="right" />
          <el-table-column label="批次" prop="batchNo" width="110" />
          <el-table-column label="操作人" prop="operatorName" width="90" />
          <el-table-column label="时间" prop="transactionTime" width="150" />
          <el-table-column label="备注" prop="remark" min-width="100" show-overflow-tooltip />
        </el-table>
        <el-empty
          v-if="!txLoading && detailTransactions.length === 0"
          description="暂无库存流水"
          :image-size="60"
        />
      </template>
    </el-dialog>

    <!-- 操作预览器 -->
    <OperationPreviewDialog
      v-model="previewVisible"
      :operation="previewOperation"
      :biz-id="previewBizId"
      :biz-no="previewBizNo"
      :status-text-map="
        Object.fromEntries(OutboundOrderStatusEnum.items.map((item) => [item.value, item.label]))
      "
      @success="getList"
    />

    <PickIssueDialog
      v-model="pickIssueVisible"
      :row="pickIssueRow"
      :status-tag="getStatusTag"
      @success="getList"
    />

    <!-- 打印对话框（DEV-662：PDF 预览 + 打印 + 下载） -->
  </div>
</template>

<script setup lang="ts">
defineOptions({
  name: 'OutboundList',
})

import { ref, reactive, onMounted, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Download, Refresh, Printer } from '@element-plus/icons-vue'
import { outboundApi } from '@/api/inventory/outbound'
import { warehouseApi } from '@/api/inventory/warehouse'
import type { InventoryWarehouse } from '@/types/inventory/warehouse'
import { getTransactionsByDocNo } from '@/api/inventory/transaction'
import type { TransactionVO } from '@/api/inventory/transaction'
import OperationPreviewDialog from '@/components/OperationPreviewDialog/index.vue'
import PickIssueDialog from './components/PickIssueDialog.vue'
import PickDetailTable from './components/PickDetailTable.vue'
import ProductionPickAllocationPanel from './components/ProductionPickAllocationPanel.vue'
import { getOperation } from '@/components/OperationPreviewDialog/registry'
import { formatCurrency, formatNumber, download } from '@/utils/format'
import TraceTimeline from '@/components/TraceTimeline/index.vue'
import type { OutboundQueryParams, OutboundVO } from '@/types/inventory/outbound'
import { openLabelPrint } from '@/utils/labelPrint'
import { OutboundOrderStatusEnum } from '@/enums/inventory/OutboundEnum'
import { useUserStore } from '@/store/modules/user'
import { usePermission } from '@/composables/usePermission'
import { isInkPageScope, scopePermission, type InventoryPageScope } from '@/views/inventory/scope'

const props = withDefaults(
  defineProps<{ scope?: InventoryPageScope; basePath?: string }>(),
  { scope: 'INVENTORY', basePath: '/inventory/outbound' }
)
const isInk = computed(() => isInkPageScope(props.scope))
const apiScope = computed(() => (isInk.value ? props.scope : undefined))
const { hasPermission } = usePermission()
const outboundEditPerms = computed(() =>
  scopePermission(props.scope, 'ink:issue', 'inventory:outbound:edit')
)

// 查看流水（DEV-569）
const traceDrawerVisible = ref(false)
const currentTraceId = ref('')
function showTrace(row: OutboundVO) {
  currentTraceId.value = (row as any).traceId || ''
  traceDrawerVisible.value = true
}

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

// 2026-08-18：统一出库管理视图（含生产领料单，按出库类型筛选/标签区分）
// 查询参数
const queryParams = reactive<OutboundQueryParams>({
  current: 1,
  pageSize: 10,
  outboundNo: '',
  outboundType: '',
  warehouseId: '',
  status: '',
  // dev-20260923-025：补料来源筛选
  supplementReasonType: '',
})

// 响应式数据
const loading = ref(false)
const outboundList = ref<OutboundVO[]>([])
const total = ref(0)

// 获取出库单列表
const getList = async () => {
  loading.value = true
  try {
    const res = await outboundApi.list(queryParams, apiScope.value)
    outboundList.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    console.error('获取出库单列表失败:', error)
    ElMessage.error('获取出库单列表失败')
  } finally {
    loading.value = false
  }
}

// 搜索
const handleQuery = () => {
  queryParams.current = 1
  getList()
}

// 重置
const handleReset = () => {
  queryParams.current = 1
  queryParams.outboundNo = ''
  queryParams.outboundType = ''
  queryParams.warehouseId = ''
  queryParams.status = ''
  getList()
}

// 新建出库单
const handleCreate = () => {
  router.push(`${props.basePath}/create`)
}

// 导出
const handleExport = () => {
  ElMessage.info('导出功能开发中')
}

// 行选中
const selectedRows = ref<any[]>([])
const handleSelectionChange = (selection: any[]) => {
  selectedRows.value = selection
}

const handlePrintLabel = () => {
  const row = selectedRows.value[0] as OutboundVO | undefined
  if (!row?.outboundId) {
    ElMessage.warning('请先选中一行出库单')
    return
  }
  openLabelPrint(router, { type: 'box', outboundId: String(row.outboundId) })
}

// 刷新
const handleRefresh = () => {
  getList()
  ElMessage.success('数据已刷新')
}

// 查看详情（DEV-661：抽屉展示基本信息/明细/库存流水）
const detailVisible = ref(false)
async function refreshAllocationDetail() {
  if (currentDetail.value) {
    const response = await outboundApi.getById(String(currentDetail.value.outboundId), apiScope.value)
    currentDetail.value = response.data || null
  }
  await getList()
}
const detailNo = ref('')
const currentDetail = ref<OutboundVO | null>(null)
const detailTransactions = ref<TransactionVO[]>([])
const txLoading = ref(false)

// 打印出库单（跳转独立打印页）
function handlePrint(row: OutboundVO) {
  window.open(`/print/outbound/${row.outboundId}`, '_blank')
}

const handleView = async (row: OutboundVO) => {
  detailNo.value = row.outboundNo || ''
  detailVisible.value = true
  currentDetail.value = null
  detailTransactions.value = []
  try {
    const res = await outboundApi.getById(String(row.outboundId), apiScope.value)
    currentDetail.value = res.data || null
  } catch (e) {
    ElMessage.error('获取出库单详情失败')
  }
  if (!isInk.value && row.outboundNo) {
    txLoading.value = true
    try {
      const txRes = await getTransactionsByDocNo(row.outboundNo)
      detailTransactions.value = txRes.data || []
    } catch (e) {
      ElMessage.error('获取库存流水失败')
    } finally {
      txLoading.value = false
    }
  }
}

// 编辑出库单
const handleEdit = (row: OutboundVO) => {
  router.push(`${props.basePath}/edit/${row.outboundId}`)
}

// 确认出库
// 确认出库（操作预览器，Phase 2）
const previewVisible = ref(false)
const previewOperation = ref<any>(null)
const previewBizId = ref<number | null>(null)
const previewBizNo = ref('')
function openPreview(opKey: string, row: OutboundVO) {
  if (!row?.outboundId) return
  const op = getOperation(opKey)
  if (!op) return
  previewOperation.value = op
  previewBizId.value = Number(row.outboundId)
  previewBizNo.value = row.outboundNo || ''
  previewVisible.value = true
}

const pickIssueVisible = ref(false)
const pickIssueRow = ref<OutboundVO | null>(null)
const handleConfirm = (row: OutboundVO) => {
  if (row.outboundType === 'production') {
    pickIssueRow.value = row
    pickIssueVisible.value = true
    return
  }
  openPreview('outbound.confirm', row)
}
async function handleApprovePick(row: OutboundVO) {
  try {
    await ElMessageBox.confirm(`确认审核通过领料单 ${row.outboundNo}？`, '领料单审核', {
      type: 'warning',
      confirmButtonText: '审核通过',
      cancelButtonText: '取消',
    })
    await outboundApi.approve({
      outboundId: String(row.outboundId),
      approverId: String(userStore.userId || ''),
      approverName: userStore.nickName || userStore.userName || '',
    })
    ElMessage.success('审核通过，仓库现在可以确认发料')
    await getList()
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error?.message || '审核失败')
  }
}
async function handleRejectPick(row: OutboundVO) {
  try {
    const result = await ElMessageBox.prompt('请填写驳回原因', `驳回领料单 ${row.outboundNo}`, {
      inputValidator: (value) => Boolean(value?.trim()) || '请填写驳回原因',
      confirmButtonText: '确认驳回',
      cancelButtonText: '取消',
      type: 'warning',
    })
    await outboundApi.reject({
      outboundId: String(row.outboundId),
      approverId: String(userStore.userId || ''),
      approverName: userStore.nickName || userStore.userName || '',
      remark: result.value.trim(),
    })
    ElMessage.success('已驳回并释放预占库存')
    await getList()
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error?.message || '驳回失败')
  }
}
async function handleCancelSamplePick(row: OutboundVO) {
  try {
    const result = await ElMessageBox.prompt(
      '作废后将释放预占库存，库存数量不变。请填写作废原因并确认。',
      `作废打样领料单 ${row.outboundNo}`,
      {
        inputValidator: (value) => Boolean(value?.trim()) || '请填写作废原因',
        confirmButtonText: '确认作废',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
    const res = await outboundApi.cancel(String(row.outboundId), result.value.trim())
    if (!res.data) {
      ElMessage.error('作废失败，请刷新后确认单据状态')
      return
    }
    ElMessage.success('已作废并释放预占库存')
    await getList()
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error?.message || '作废失败')
  }
}
// dev-20261008-018：来源列统一显示「来源类型 + 来源单号」
const SOURCE_TYPE_LABEL: Record<string, string> = {
  work_order: '生产工单',
  SALES: '销售订单',
  SALES_DELIVERY: '销售发货单',
  sample: '样品单',
  quality_ncr: '不良单',
  purchase: '采购单',
  ink_batch: '油墨调配单',
}
const sourceText = (row: any): string => {
  const label = SOURCE_TYPE_LABEL[row.sourceType] || row.sourceType || ''
  const no = row.sourceNo || '-'
  return label ? `${label} ${no}` : no
}

// 获取出库类型标签样式
const getOutboundTypeTag = (
  type: string
): 'success' | 'warning' | 'info' | 'danger' | undefined => {
  const typeMap: Record<string, 'success' | 'warning' | 'info' | 'danger' | undefined> = {
    sales: 'success',
    SALES_SHIP: 'success',
    production: 'warning',
    sample: 'warning',
    return: 'info',
    transfer: 'danger',
    other: undefined,
  }
  return typeMap[type]
}

// 获取状态标签样式
const getStatusTag = (status: number): 'success' | 'warning' | 'info' | 'danger' | undefined => {
  return OutboundOrderStatusEnum.getTagProps(status).type as
    | 'success'
    | 'warning'
    | 'info'
    | 'danger'
    | undefined
}

const warehouseOptions = ref<InventoryWarehouse[]>([])
async function loadWarehouseOptions() {
  try {
    const res = await warehouseApi.getAllEnabled()
    warehouseOptions.value = isInk.value
      ? (res.data || []).filter(warehouse => warehouse.warehouseCode === 'WH-INK')
      : (res.data || [])
    if (isInk.value && warehouseOptions.value.length) {
      queryParams.warehouseId = String(warehouseOptions.value[0].warehouseId)
    }
  } catch {
    warehouseOptions.value = []
  }
}

onMounted(async () => {
  await loadWarehouseOptions()
  if (typeof route.query.outboundType === 'string') {
    queryParams.outboundType = route.query.outboundType
  }
  const routeStatus = Number(route.query.status)
  if (OutboundOrderStatusEnum.canDo(routeStatus)) {
    queryParams.status = String(routeStatus)
  }
  await getList()
  const bizId = Number(route.query.bizId)
  if (!bizId) return
  try {
    const res = await outboundApi.getById(String(bizId))
    if (!res?.data) return
    await handleView(res.data)
    const { bizId: _bizId, ...query } = route.query
    router.replace({ path: route.path, query })
  } catch {
    // 目标不存在或无权限时保持正常列表
  }
})
</script>

<style scoped>
.outbound-list {
  padding: 20px;
}

.search-card,
.operation-card,
.table-card {
  margin-bottom: 16px;
}
</style>
