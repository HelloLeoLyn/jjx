<template>
  <el-card class="pending-plan-card" shadow="never">
    <template #header>
      <div class="pending-plan-header">
        <span class="pending-plan-title">待排产（已回签、未生成活动计划）</span>
        <el-button link type="primary" :loading="loading" @click="loadPending">刷新</el-button>
      </div>
    </template>
    <el-table v-loading="loading" :data="pendingList" size="small" row-key="orderId">
      <el-table-column prop="orderNo" label="销售订单号" min-width="150" />
      <el-table-column prop="customerName" label="客户" min-width="140" show-overflow-tooltip />
      <el-table-column label="交货日期" width="110">
        <template #default="{ row }">{{ fmtDate(row.deliveryDate) }}</template>
      </el-table-column>
      <el-table-column prop="totalQuantity" label="数量" width="80" />
      <el-table-column label="回签时间" width="160">
        <template #default="{ row }">{{ fmtDateTime(row.confirmedAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openCheck(row)">校验</el-button>
          <el-button
            link
            type="success"
            v-hasPermi="['production:order:edit']"
            :loading="generatingId === row.orderId"
            @click="handleGenerate(row)"
          >
            生成生产计划
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <div v-if="total > 0" class="pagination">
      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @size-change="handlePageChange"
        @current-change="handlePageChange"
      />
    </div>
    <PlanPrecheckDialog
      v-model:visible="checkVisible"
      :order-id="checkOrderId"
      @generated="handleGenerated"
    />
  </el-card>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import PlanPrecheckDialog from './PlanPrecheckDialog.vue'
import {
  generateProductionPlan,
  getPendingPlanOrders,
  getPlanPrecheck,
  type PendingPlanOrder,
} from '@/api/production/planEntry'

const emit = defineEmits<{ (e: 'generated'): void }>()

const loading = ref(false)
const generatingId = ref<number | null>(null)
const pendingList = ref<PendingPlanOrder[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const checkVisible = ref(false)
const checkOrderId = ref<number | null>(null)

function fmtDate(value?: string | null) {
  return value ? String(value).slice(0, 10) : '-'
}
function fmtDateTime(value?: string | null) {
  return value ? String(value).replace('T', ' ').slice(0, 19) : '-'
}

async function loadPending() {
  loading.value = true
  try {
    const response: any = await getPendingPlanOrders({ pageNum: pageNum.value, pageSize: pageSize.value })
    const page = response?.data
    pendingList.value = page?.records ?? []
    total.value = Number(page?.total ?? 0)
  } catch (error: any) {
    pendingList.value = []
    total.value = 0
    ElMessage.error(error?.msg || error?.message || '加载待排产列表失败')
  } finally {
    loading.value = false
  }
}

function handlePageChange() {
  void loadPending()
}

function openCheck(row: PendingPlanOrder) {
  checkOrderId.value = row.orderId
  checkVisible.value = true
}

async function handleGenerate(row: PendingPlanOrder) {
  generatingId.value = row.orderId
  try {
    const response: any = await getPlanPrecheck(row.orderId)
    const precheck = response?.data
    if (!precheck) {
      ElMessage.error('排产前校验失败，请稍后重试')
      return
    }
    if (precheck.blocked) {
      checkOrderId.value = row.orderId
      checkVisible.value = true
      ElMessage.error('存在未通过的硬性校验，请查看校验清单')
      return
    }
    let confirmVersion = false
    if (precheck.requiresConfirmation) {
      const message = precheck.issues?.map((issue: any) => issue.message).join('\n') || '按最新已发布版本排产？'
      try {
        await ElMessageBox.confirm(message, '排产版本二次确认', {
          confirmButtonText: '确认并生成',
          cancelButtonText: '取消',
          type: 'warning',
        })
        confirmVersion = true
      } catch {
        return
      }
    }
    const resultResponse: any = await generateProductionPlan(row.orderId, confirmVersion)
    const result = resultResponse?.data
    const errors = [result?.stockReserveError, result?.materialReserveError].filter(Boolean)
    if (errors.length) {
      ElMessage.warning(`生产计划已生成，部分资源占用失败：${errors.join('；')}，可在计划列表重试`)
    } else {
      ElMessage.success('生产计划已生成')
    }
    emit('generated')
    await loadPending()
  } catch (error: any) {
    ElMessage.error(error?.msg || error?.message || '生成生产计划失败')
  } finally {
    generatingId.value = null
  }
}

function handleGenerated() {
  emit('generated')
  void loadPending()
}

onMounted(loadPending)
</script>

<style scoped>
.pending-plan-card {
  margin-bottom: 16px;
}
.pending-plan-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.pending-plan-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
