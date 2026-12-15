<template>
  <div class="order-table">
    <el-table
      v-loading="loading"
      :data="orderList"
      style="width: 100%"
      @selection-change="handleSelectionChange"
      @sort-change="handleSortChange"
      :row-key="rowKey"
    >
      <el-table-column type="selection" width="55" />

      <el-table-column prop="orderNo" label="订单编号" min-width="250" sortable="custom">
        <template #default="{ row }">
          <div class="order-no-cell">
            <el-tag
              :type="row.orderType === 'plan' ? 'primary' : 'warning'"
              size="small"
              effect="plain"
            >
              {{ row.orderType === 'plan' ? '计划' : '工单' }}
            </el-tag>
            <el-link :underline="false" @click="handleView(row)">
              <span class="order-no">{{ row.orderNo }}</span>
            </el-link>
          </div>
        </template>
      </el-table-column>

      <!-- dev-20261008-016：新增「销售单号」列，便于计划/工单溯源到销售订单 -->
      <el-table-column prop="salesOrderNo" label="销售单号" width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.salesOrderNo || '-' }}</template>
      </el-table-column>

      <el-table-column prop="productName" label="产品信息" min-width="200">
        <template #default="{ row }">
          <div class="product-info">
            <div class="product-name">{{ row.productName }}</div>
            <div class="product-code">{{ row.productCode }}</div>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="产出身份" width="120">
        <template #default="{ row }">
          <el-tag v-if="row.outputType === 'MATERIAL'" type="warning" size="small">半成品/材料</el-tag>
          <el-tag v-else type="info" size="small">产品</el-tag>
        </template>
      </el-table-column>

      <el-table-column label="作业规范版本" width="165">
        <template #default="{ row }"><WorkSpecVersionLink :version-id="row.workSpecVersionId" empty-text="未指定" /></template>
      </el-table-column>
      <el-table-column prop="quantity" label="数量" width="120">
        <template #default="{ row }">
          <div class="quantity-info">
            <div class="quantity-label">计划: {{ row.plannedQuantity }}</div>
            <div class="quantity-label">完成: {{ row.completedQuantity }}</div>
            <div class="quantity-label">剩余: {{ row.remainingQuantity }}</div>
          </div>
        </template>
      </el-table-column>

      <el-table-column prop="progress" label="进度" width="120">
        <template #default="{ row }">
          <div class="progress-info">
            <el-progress
              :percentage="row.progress"
              :status="getProgressStatus(row.progress)"
              :show-text="false"
              style="width: 80px"
            />
            <span class="progress-label">{{ row.progressLabel }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column prop="time" label="时间" width="180">
        <template #default="{ row }">
          <div class="time-info">
            <div class="time-label">计划: {{ row.planDateRange }}</div>
            <div class="time-label" v-if="row.actualTimeRange">实际: {{ row.actualTimeRange }}</div>
          </div>
        </template>
      </el-table-column>

      <el-table-column prop="status" label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="row.statusType as any" size="small">
            {{ row.statusLabel }}
          </el-tag>
          <el-tag v-if="row.reworkFlag === 1" type="danger" size="small"> 返工中 </el-tag>
        </template>
      </el-table-column>

      <el-table-column prop="materialStatusLabel" label="领料状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag
            :type="getMaterialStatusTagType(row.materialStatus) as any"
            size="small"
            effect="plain"
          >
            {{ row.materialStatusLabel || '未领料' }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column prop="priority" label="优先级" width="80">
        <template #default="{ row }">
          <el-tag :type="getPriorityTagType(row.priority) as any" size="small" effect="plain">
            {{ row.priorityLabel }}
          </el-tag>
        </template>
      </el-table-column>

      <template v-if="showPlanResource">
        <el-table-column label="齐套状态" width="110">
          <template #default="{ row }">
            <el-tag :type="kitTagType(row.kitStatus) as any" size="small">
              {{ row.kitStatus ? PlanKitStatusEnum.getLabel(row.kitStatus) : '-' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="成品预留" width="120">
          <template #default="{ row }">
            <el-tooltip :content="row.stockReserveError || '无失败原因'" placement="top">
              <el-tag :type="reserveTagType(row.stockReserveStatus) as any" size="small">
                {{ row.stockReserveStatus ? PlanReserveStatusEnum.getLabel(row.stockReserveStatus) : '-' }}
              </el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="原料占用" width="120">
          <template #default="{ row }">
            <el-tooltip :content="row.materialReserveError || '无失败原因'" placement="top">
              <el-tag :type="reserveTagType(row.materialReserveStatus) as any" size="small">
                {{ row.materialReserveStatus ? PlanReserveStatusEnum.getLabel(row.materialReserveStatus) : '-' }}
              </el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="资源" width="150">
          <template #default="{ row }">
            <el-button link type="primary" @click="emit('plan-resource-detail', row)">明细</el-button>
            <el-button
              link
              type="warning"
              v-hasPermi="['production:order:edit']"
              @click="emit('retry-plan-resource', row)"
            >
              重试
            </el-button>
          </template>
        </el-table-column>
      </template>

      <el-table-column label="操作" :width="showPlanResource ? 520 : 260" fixed="right">
        <template #default="{ row }">
          <!-- 半成品入库（dev-20261213-031）：工单停工/完工时把半成品入架，状态由后端校验 -->
          <el-button link type="primary" @click="openSemiInbound(row)">半成品入库</el-button>
          <OrderTableActions
            :order="row"
            @edit="() => handleEdit(row)"
            @convert="() => handleConvert(row)"
            @start="() => handleStart(row)"
            @complete="() => handleComplete(row)"
            @cancel="() => handleCancel(row)"
            @delete="() => handleDelete(row)"
            @more-action="(command: string) => handleMoreAction(row, command)"
            @trace="(o: ProductionOrderVO) => emit('trace', o)"
            @production-trace="(o: ProductionOrderVO) => emit('production-trace', o)"
            @refresh="emit('refresh')"
          />
        </template>
      </el-table-column>
    </el-table>

    <!-- 分页 -->
    <div class="pagination" v-if="total > 0">
      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        :total="total"
        @size-change="handleSizeChange"
        @current-change="handleCurrentChange"
      />
    </div>

    <!-- 半成品入库弹窗（dev-20261213-031） -->
    <SemiInboundDialog
      v-model:visible="semiDialogVisible"
      :preset-order="semiOrder"
      @success="emit('refresh')"
    />
  </div>
</template>

<script setup lang="ts">
import WorkSpecVersionLink from '@/components/product/WorkSpecVersionLink.vue'
import { ref, computed } from 'vue'
import OrderTableActions from './OrderTableActions.vue'
import SemiInboundDialog from '@/views/inventory/inbound/components/SemiInboundDialog.vue'
import type { ProductionOrderVO } from '@/types/production/order'
import { getPriorityTagType } from '../utils/orderFormatters'
import { PlanKitStatusEnum, PlanReserveStatusEnum } from '@/enums/production'

// 领料状态标签样式
function getMaterialStatusTagType(status?: number | null): string {
  const map: Record<number, string> = {
    0: 'info', // 未领料
    1: 'warning', // 待发料
    2: 'success', // 已领料
  }
  return map[status ?? 0] || 'info'
}

function kitTagType(status?: string | null): string {
  return status ? String(PlanKitStatusEnum.getTagProps(status as any).type || 'info') : 'info'
}
function reserveTagType(status?: string | null): string {
  return status ? String(PlanReserveStatusEnum.getTagProps(status as any).type || 'info') : 'info'
}

interface Props {
  orderList: ProductionOrderVO[]
  loading?: boolean
  total?: number
  pageNum?: number
  pageSize?: number
  showPlanResource?: boolean
}


const semiDialogVisible = ref(false)
const semiOrder = ref<{
  orderId: string | number
  orderNo: string
  productCode?: string
  productName?: string
} | null>(null)

function openSemiInbound(row: ProductionOrderVO) {
  semiOrder.value = {
    orderId: row.orderId,
    orderNo: row.orderNo,
    productCode: row.productCode,
    productName: row.productName,
  }
  semiDialogVisible.value = true
}

const props = withDefaults(defineProps<Props>(), {
  loading: false,
  total: 0,
  pageNum: 1,
  pageSize: 20,
  showPlanResource: false,
})

const emit = defineEmits<{
  'selection-change': [selection: ProductionOrderVO[]]
  'sort-change': [prop: string, order: 'ascending' | 'descending' | null]
  'page-change': [page: number, size: number]
  view: [order: ProductionOrderVO]
  edit: [order: ProductionOrderVO]
  convert: [order: ProductionOrderVO]
  start: [order: ProductionOrderVO]
  complete: [order: ProductionOrderVO]
  cancel: [order: ProductionOrderVO]
  delete: [order: ProductionOrderVO]
  'more-action': [order: ProductionOrderVO, command: string]
  trace: [order: ProductionOrderVO]
  'production-trace': [order: ProductionOrderVO]
  'plan-resource-detail': [order: ProductionOrderVO]
  'retry-plan-resource': [order: ProductionOrderVO]
  refresh: []
}>()

// 分页状态
const currentPage = ref(props.pageNum)
const pageSize = ref(props.pageSize)

// 计算属性
const rowKey = (row: ProductionOrderVO) => row.orderId

// 方法
const handleSelectionChange = (selection: ProductionOrderVO[]) => {
  emit('selection-change', selection)
}

const handleSortChange = ({
  prop,
  order,
}: {
  prop: string
  order: 'ascending' | 'descending' | null
}) => {
  emit('sort-change', prop, order)
}

const handleSizeChange = (size: number) => {
  pageSize.value = size
  emit('page-change', currentPage.value, size)
}

const handleCurrentChange = (page: number) => {
  currentPage.value = page
  emit('page-change', page, pageSize.value)
}

const handleView = (order: ProductionOrderVO) => {
  emit('view', order)
}

const handleEdit = (order: ProductionOrderVO) => {
  emit('edit', order)
}

const handleConvert = (order: ProductionOrderVO) => {
  emit('convert', order)
}

const handleStart = (order: ProductionOrderVO) => {
  emit('start', order)
}

const handleComplete = (order: ProductionOrderVO) => {
  emit('complete', order)
}

const handleCancel = (order: ProductionOrderVO) => {
  emit('cancel', order)
}

const handleDelete = (order: ProductionOrderVO) => {
  emit('delete', order)
}

const handleMoreAction = (order: ProductionOrderVO, command: string) => {
  emit('more-action', order, command)
}

const getProgressStatus = (progress: number) => {
  if (progress >= 100) return 'success'
  if (progress >= 80) return 'warning'
  return ''
}
</script>

<style scoped>
.order-table {
  margin-bottom: 20px;
}

.order-no-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}

.order-no {
  font-weight: 500;
}

.product-info {
  line-height: 1.4;
}

.product-name {
  font-weight: 500;
  margin-bottom: 2px;
}

.product-code {
  font-size: 12px;
  color: #909399;
}

.quantity-info {
  line-height: 1.4;
}

.quantity-label {
  font-size: 12px;
  color: #606266;
}

.progress-info {
  display: flex;
  align-items: center;
  gap: 8px;
}

.progress-label {
  font-size: 12px;
  color: #606266;
  min-width: 40px;
}

.time-info {
  line-height: 1.4;
}

.time-label {
  font-size: 12px;
  color: #606266;
  margin-bottom: 2px;
}

.pagination {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}
</style>
