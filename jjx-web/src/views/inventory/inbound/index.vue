<template>
  <div class="inbound-list">
    <!-- 搜索栏 -->
    <el-card class="search-card">
      <el-form :model="queryParams" :inline="true">
        <el-form-item label="入库单号">
          <el-input
            v-model="queryParams.inboundNo"
            placeholder="请输入入库单号"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item label="入库类型">
          <el-select
            v-model="queryParams.inboundType"
            placeholder="请选择"
            clearable
            style="width: 120px"
          >
            <el-option label="采购入库" value="purchase" />
            <el-option label="生产入库" value="production" />
            <el-option label="退货入库" value="return" />
            <el-option label="打样退料入库" value="sample_return" />
            <el-option label="调拨入库" value="transfer" />
            <el-option label="其他入库" value="other" />
            <el-option label="让步接收入库" value="iqc_release" />
            <el-option label="返工复检入库" value="iqc_rework" />
            <el-option label="成品让步特采入库" value="fqc_concession" />
          </el-select>
        </el-form-item>
        <el-form-item label="仓库">
          <el-select
            v-model="queryParams.warehouseId"
            placeholder="请选择仓库"
            clearable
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
            v-model="queryParams.orderStatus"
            placeholder="请选择"
            clearable
            style="width: 120px"
          >
            <el-option label="草稿" :value="0" />
            <el-option label="待审批" :value="1" />
            <el-option label="已批准" :value="2" />
            <el-option label="已驳回" :value="3" />
            <el-option label="已入库" :value="7" />
            <el-option label="已取消" :value="9" />
            <el-option label="已完成" :value="10" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleReset">重置</el-button>
          <!-- dev-20260922-022（收尾 · 用户拍板 4）：一验批一单后单据变多，支持批量确认入库 -->
          <el-button
            type="success"
            :disabled="!confirmableSelected.length"
            :loading="batchConfirming"
            v-hasPermi="['inventory:inbound:confirm']"
            @click="handleBatchConfirm"
            >批量确认入库（已选 {{ confirmableSelected.length }} 张）</el-button
          >
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 操作栏 -->
    <el-card class="operation-card">
      <el-row :gutter="10">
        <el-col :span="1.5">
          <el-button
            :disabled="multiple"
            type="danger"
            v-hasPermi="['inventory:inbound:edit']"
            @click="() => handleDelete()"
          >
            <el-icon><Delete /></el-icon>删除
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button @click="handleExport">
            <el-icon><Download /></el-icon>导出
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button
            type="primary"
            v-hasPermi="['inventory:inbound:add']"
            @click="semiDialogVisible = true"
          >
            <el-icon><Plus /></el-icon>半成品入库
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
        :data="inboundList"
        @selection-change="handleSelectionChange"
        border
      >
        <el-table-column type="selection" width="55" align="center" />
        <el-table-column label="入库单号" prop="inboundNo" min-width="150">
          <template #default="{ row }">
            <!-- 红冲单（复检换代产生，单号后缀 -R）单独标识 -->
            <el-tag v-if="isReverse(row)" type="danger" size="small" effect="plain">红冲</el-tag>
            <el-link @click="handleView(row)" type="primary">
              {{ row.inboundNo }}
            </el-link>
          </template>
        </el-table-column>
        <el-table-column label="入库类型" width="100" align="center">
          <template #default="{ row }">
            {{ inboundTypeText(row) }}
          </template>
        </el-table-column>
        <el-table-column label="业务来源" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">
            {{ inboundSourceText(row) }}
          </template>
        </el-table-column>
        <el-table-column label="仓库" prop="warehouseName" width="120" />
        <el-table-column label="供应商" prop="supplierName" width="150" show-overflow-tooltip />
        <el-table-column label="来源批次数量" width="120" align="right">
          <template #default="{ row }">{{ row.sourceLotQuantity == null ? '—' : formatNumber(row.sourceLotQuantity) }}</template>
        </el-table-column>
        <el-table-column label="本单数量" prop="totalQuantity" width="100" align="right">
          <template #default="{ row }">
            {{ formatNumber(row.totalQuantity) }}
          </template>
        </el-table-column>
        <!-- 已入库量：真正过账入库的数量（为 0 表示尚未确认入库），dev-20260929-013 -->
        <el-table-column label="本单已入库" width="110" align="right">
          <template #default="{ row }">
            {{ formatNumber(row.postedQuantity ?? 0) }}
          </template>
        </el-table-column>
        <el-table-column label="来源批不合格" width="120" align="right">
          <template #default="{ row }">{{ row.sourceRejectedQuantity == null ? '—' : formatNumber(row.sourceRejectedQuantity) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="getStatusTag(row.status)" size="small">{{
              inboundStatusText(row)
            }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建人" prop="createBy" width="100" />
        <el-table-column label="创建时间" prop="createTime" width="180" align="center" />
        <el-table-column label="操作" min-width="200" fixed="right">
          <template #default="{ row }">
            <el-button link type="info" @click="showTrace(row)">流水</el-button>
            <el-button link type="info" @click="handlePrint(row)">打印</el-button>
            <el-button
              v-if="isPurchase(row) && row.status === InboundOrderStatusEnum.APPROVED.value && !isPosted(row)"
              link
              type="primary"
              v-hasPermi="['inventory:inbound:confirm']"
              @click="handleIqcPosting(row)"
              >确认入库</el-button
            >
            <el-button
              v-if="
                !isPurchase(row) &&
                [
                  InboundOrderStatusEnum.DRAFT.value,
                  InboundOrderStatusEnum.PENDING.value,
                  InboundOrderStatusEnum.APPROVED.value,
                ].includes(row.status)
              "
              link
              type="primary"
              v-hasPermi="['inventory:inbound:confirm']"
              @click="handleManualConfirm(row)"
              >确认入库</el-button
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

    <!-- 入库单详情对话框（唯一实现：components/InboundDetail.vue） -->
    <el-dialog
      :title="dialogTitle"
      v-model="detailDialogVisible"
      width="1200px"
      append-to-body
      destroy-on-close
      class="inbound-detail-dialog"
    >
      <InboundDetail
        v-if="detailDialogVisible && detailInboundId"
        ref="detailRef"
        :inbound-id="detailInboundId"
        show-actions
        @confirm="onDetailConfirm"
        @trace="onDetailTrace"
        @print="onDetailPrint"
      />
      <template #footer>
        <el-button @click="detailDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <IqcPostingDialog
      v-model:visible="postingDialogVisible"
      :inbound-id="postingInboundId"
      :inbound-no="postingInboundNo"
      @success="afterInboundAction"
    />
    <!-- 确认入库：库位必选（dev-20261125-001） -->
    <ConfirmInboundDialog
      v-model:visible="confirmDialogVisible"
      :orders="confirmTargets"
      :submitting="confirmSubmitting"
      @confirm="doConfirm"
    />
    <!-- 半成品入库（dev-20261213-025）：工单停工/完工时按项目集合登记 -->
    <SemiInboundDialog v-model:visible="semiDialogVisible" @success="afterInboundAction" />
    <!-- 操作预览器 -->
    <OperationPreviewDialog
      v-model="previewVisible"
      :operation="previewOperation"
      :biz-id="previewBizId"
      :biz-no="previewBizNo"
      :status-text-map="inboundStatusTextMap"
      @success="afterInboundAction"
    />
  </div>
</template>

<script setup lang="ts">
defineOptions({
  name: 'InboundList',
})

import { ref, reactive, onMounted, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete, Download, Refresh } from '@element-plus/icons-vue'
import { inboundApi } from '@/api/inventory/inbound'
import { warehouseApi } from '@/api/inventory/warehouse'
import type { InventoryWarehouse } from '@/types/inventory/warehouse'
import OperationPreviewDialog from '@/components/OperationPreviewDialog/index.vue'
import ConfirmInboundDialog from './components/ConfirmInboundDialog.vue'
import SemiInboundDialog from './components/SemiInboundDialog.vue'
import { getOperation } from '@/components/OperationPreviewDialog/registry'
import { formatNumber, download } from '@/utils/format'
import TraceTimeline from '@/components/TraceTimeline/index.vue'
import InboundDetail from './components/InboundDetail.vue'
import IqcPostingDialog from './components/IqcPostingDialog.vue'
import {
  InboundOrderStatusEnum,
  inboundSourceLabel,
  inboundStatusLabel,
  inboundTypeLabel,
  isReverseInbound,
} from '@/enums/inventory/InboundEnum'
import type { InboundQueryParams, InboundVO } from '@/types/inventory/inbound'
import { useUserStore } from '@/store/modules/user'

const router = useRouter()
const route = useRoute()

// 查询参数
const queryParams = reactive<InboundQueryParams>({
  current: 1,
  pageSize: 10,
  inboundNo: '',
  inboundType: '',
  warehouseId: '',
  orderStatus: '',
})

// 响应式数据
const loading = ref(false)
const inboundList = ref<InboundVO[]>([])
const total = ref(0)
const ids = ref<string[]>([])
const single = ref(true)
const multiple = ref(true)
const detailDialogVisible = ref(false)
const detailInboundId = ref<number | null>(null)
const dialogTitle = ref('')
/** 当前详情对应的列表行（详情内动作沿用列表同一套 handler，避免第二套实现） */
const detailRow = ref<InboundVO | null>(null)
const detailRef = ref<InstanceType<typeof InboundDetail> | null>(null)

const postingDialogVisible = ref(false)
const postingInboundId = ref<number>()
const postingInboundNo = ref('')

// 获取入库单列表
const getList = async () => {
  loading.value = true
  try {
    const res = await inboundApi.list(queryParams)
    inboundList.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    console.error('获取入库单列表失败:', error)
    ElMessage.error('获取入库单列表失败')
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
  queryParams.inboundNo = ''
  queryParams.inboundType = ''
  queryParams.warehouseId = ''
  queryParams.orderStatus = ''
  getList()
}

// 多选框选中
const handleSelectionChange = (selection: InboundVO[]) => {
  ids.value = selection.map((item) => item.inboundId)
  single.value = selection.length !== 1
  multiple.value = !selection.length
  selectedRows.value = selection
}

// ==================== 批量确认入库（dev-20260922-022 收尾） ====================
const userStore = useUserStore()
const selectedRows = ref<InboundVO[]>([])
const batchConfirming = ref(false)
/** 确认入库弹窗（库位必选） */
const confirmDialogVisible = ref(false)
/** 半成品入库弹窗（dev-20261213-025） */
const semiDialogVisible = ref(false)
const confirmSubmitting = ref(false)
const confirmTargets = ref<Array<{ inboundId: string; inboundNo?: string; warehouseId?: string; warehouseName?: string }>>([])

function openConfirmDialog(rows: InboundVO[]) {
  confirmTargets.value = rows.map((row) => ({
    inboundId: String(row.inboundId),
    inboundNo: row.inboundNo,
    warehouseId: row.warehouseId,
    warehouseName: row.warehouseName,
  }))
  confirmDialogVisible.value = true
}

async function doConfirm(
  selections: Array<{ inboundId: string; items: Array<{ itemId: number; locationId: number }> }>
) {
  if (!selections.length) return
  confirmSubmitting.value = true
  batchConfirming.value = true
  const operatorId = String(userStore.userId || 1)
  const operatorName = userStore.nickName || '当前用户'
  const failed: string[] = []
  let ok = 0
  for (const s of selections) {
    try {
      await inboundApi.confirm(s.inboundId, operatorId, operatorName, { items: s.items })
      ok += 1
    } catch (e: any) {
      failed.push(`${s.inboundId}：${e?.message || '失败'}`)
    }
  }
  confirmSubmitting.value = false
  batchConfirming.value = false
  confirmDialogVisible.value = false
  if (ok > 0) ElMessage.success(`确认入库完成：成功 ${ok} 张`)
  if (failed.length) ElMessage.error(`失败 ${failed.length} 张 —— ${failed.join('；')}`)
  afterInboundAction()
}

/** 红冲单：复检换代生成的负数量单（单号后缀 -R 或数量为负） */
const isReverse = (row: InboundVO) => isReverseInbound(row.inboundNo, row.totalQuantity)

/** 可确认入库：采购单=已批准；其它来源=草稿/待审批/已批准（与表格按钮口径一致） */
const confirmable = (row: InboundVO) =>
  isPurchase(row)
    ? row.status === InboundOrderStatusEnum.APPROVED.value
    : [
        InboundOrderStatusEnum.DRAFT.value,
        InboundOrderStatusEnum.PENDING.value,
        InboundOrderStatusEnum.APPROVED.value,
      ].includes(row.status as never)

const confirmableSelected = computed(() => selectedRows.value.filter(confirmable))

function handleBatchConfirm() {
  const targets = confirmableSelected.value
  if (!targets.length) return
  openConfirmDialog(targets)
}

// 删除入库单
const handleDelete = (row?: InboundVO) => {
  const inboundIds = row ? [row.inboundId] : ids.value
  if (inboundIds.length === 0) {
    ElMessage.warning('请选择要删除的入库单')
    return
  }

  ElMessageBox.confirm('确认删除选中的入库单吗？', '提示', { type: 'warning' })
    .then(() => {
      ElMessage.success('删除功能开发中')
      // TODO: 调用删除API
      // await inboundApi.delete(inboundIds)
      getList()
    })
    .catch(() => {})
}

// 导出
const handleExport = () => {
  ElMessage.info('导出功能开发中')
}

// 刷新
const handleRefresh = () => {
  getList()
  ElMessage.success('数据已刷新')
}

// 打印入库单（跳转独立打印页）
function handlePrint(row: InboundVO) {
  window.open(`/print/inbound/${row.inboundId}`, '_blank')
}
// 查看详情（唯一实现：components/InboundDetail.vue，列表与详情内动作共用 handler）
const handleView = (row: InboundVO) => {
  dialogTitle.value = '入库单详情'
  detailRow.value = row
  detailInboundId.value = Number(row.inboundId)
  detailDialogVisible.value = true
}
/** 详情内「确认入库」：采购来源走 IQC 过账弹窗，其余走通用操作预览器（与列表同一口径） */
const onDetailConfirm = () => {
  if (!detailRow.value) return
  if (isPurchase(detailRow.value)) handleIqcPosting(detailRow.value)
  else openConfirmDialog([detailRow.value])
}
const onDetailTrace = () => {
  if (detailRow.value) showTrace(detailRow.value)
}
const onDetailPrint = () => {
  if (detailRow.value) handlePrint(detailRow.value)
}
/** 入库动作成功后：刷新列表并重载详情（详情打开时） */
const afterInboundAction = () => {
  getList()
  void detailRef.value?.refresh()
}

// 提交审批
// ===== 操作预览器（Phase 2：库存模块）=====
const previewVisible = ref(false)
const previewOperation = ref<any>(null)
const previewBizId = ref<number | null>(null)
const previewBizNo = ref('')
const inboundStatusTextMap = Object.fromEntries(
  InboundOrderStatusEnum.items.map((item) => [item.value, item.label])
)
/** 状态文案：生产来源的 PENDING 显示「待确认入库」，采购侧维持「待审批」（dev-20260923-012） */
const inboundStatusText = (row: InboundVO) =>
  inboundStatusLabel(row.status, {
    sourceType: row.sourceType,
    inboundType: row.inboundType,
    fallbackName: row.statusName,
  })
/** 类型文案：红冲单标注「生产入库（红冲）」（dev-20260923-012） */
const inboundTypeText = (row: InboundVO) =>
  inboundTypeLabel(row.inboundType, {
    fallbackName: row.inboundTypeName,
    reverse: isReverse(row),
  })
const inboundSourceText = (row: InboundVO) => inboundSourceLabel(row.sourceType, row.sourceNo)
/** 已过账（已入库量达到允收量）：不再显示「确认入库」，dev-20260929-013 */
const isPosted = (row: InboundVO) => {
  const posted = Number(row.postedQuantity ?? 0)
  const accepted = Number(row.acceptedQuantity ?? 0)
  return posted > 0 && posted >= accepted
}
function openPreview(opKey: string, row: InboundVO) {
  if (!row?.inboundId) return
  const op = getOperation(opKey)
  if (!op) return
  previewOperation.value = op
  previewBizId.value = Number(row.inboundId)
  previewBizNo.value = row.inboundNo || ''
  previewVisible.value = true
}

const isPurchase = (row: InboundVO) =>
  !!row.sourceId &&
  (['PURCHASE', 'PURCHASE_ORDER'].includes(row.sourceType?.toUpperCase() || '') ||
    row.inboundType?.toUpperCase() === 'PURCHASE')
const handleManualConfirm = (row: InboundVO) => openConfirmDialog([row])
const handleIqcPosting = (row: InboundVO) => {
  postingInboundId.value = Number(row.inboundId)
  postingInboundNo.value = row.inboundNo || ''
  postingDialogVisible.value = true
}
// 取消入库单
const handleCancel = async (row: InboundVO) => openPreview('inbound.cancel', row)
// 查看流水（DEV-569）
const traceDrawerVisible = ref(false)
const currentTraceId = ref('')
function showTrace(row: InboundVO) {
  currentTraceId.value = (row as any).traceId || ''
  traceDrawerVisible.value = true
}

// 获取状态标签样式
const getStatusTag = (status?: number): 'success' | 'warning' | 'info' | 'danger' | undefined => {
  return status === undefined || status === null
    ? undefined
    : (InboundOrderStatusEnum.getTagProps(status).type as
        | 'success'
        | 'warning'
        | 'info'
        | 'danger'
        | undefined)
}

const warehouseOptions = ref<InventoryWarehouse[]>([])
async function loadWarehouseOptions() {
  try {
    const res = await warehouseApi.getAllEnabled()
    warehouseOptions.value = res.data || []
  } catch {
    warehouseOptions.value = []
  }
}

onMounted(async () => {
  await getList()
  await loadWarehouseOptions()
  const bizId = Number(route.query.bizId)
  if (!bizId) return
  try {
    const res = await inboundApi.getById(String(bizId))
    if (!res?.data) return
    handleView(res.data)
    const { bizId: _bizId, ...query } = route.query
    router.replace({ path: route.path, query })
  } catch {
    // 目标不存在或无权限时保持正常列表
  }
})
</script>

<style scoped>
.inbound-list {
  padding: 20px;
}

.search-card,
.operation-card,
.table-card {
  margin-bottom: 16px;
}
/* 详情弹窗：内容区限高滚动，标题与关闭按钮常驻 */
.inbound-detail-dialog :deep(.el-dialog__body) {
  max-height: 70vh;
  overflow-y: auto;
}
</style>
