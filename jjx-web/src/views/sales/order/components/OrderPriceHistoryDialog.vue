<template>
  <el-dialog
    :model-value="modelValue"
    title="历史价格"
    width="980px"
    append-to-body
    destroy-on-close
    @close="emit('update:modelValue', false)"
  >
    <el-table v-loading="loading" :data="rows" border empty-text="暂无历史价格">
      <el-table-column prop="orderDate" label="订单日期" width="120" />
      <el-table-column prop="orderNo" label="订单号" min-width="150" />
      <el-table-column prop="productCode" label="产品编码" min-width="140" />
      <el-table-column prop="productName" label="产品名称" min-width="140" />
      <el-table-column prop="customerMaterialNo" label="客户物料号" min-width="130" />
      <el-table-column prop="quantity" label="数量" width="90" align="right" />
      <el-table-column prop="unit" label="单位" width="80" />
      <el-table-column label="单价" width="120" align="right">
        <template #default="scope">
          {{ formatPrice(scope.row.unitPrice) }} {{ scope.row.currency || 'CNY' }}
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="pageNum"
      v-model:page-size="pageSize"
      :total="total"
      :page-sizes="[10, 20, 50]"
      layout="total, sizes, prev, pager, next, jumper"
      style="justify-content: flex-end; margin-top: 16px"
      @current-change="load"
      @size-change="handleSizeChange"
    />
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { orderApi, type OrderPriceHistoryRow } from '@/api/sales/order'

const props = defineProps<{ modelValue: boolean; customerId?: number }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const loading = ref(false)
const rows = ref<OrderPriceHistoryRow[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

function formatPrice(value?: number) {
  return Number(value || 0).toFixed(2)
}

async function load() {
  if (!props.customerId) return
  loading.value = true
  try {
    const response = await orderApi.getPriceHistory({
      customerId: props.customerId,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    rows.value = response.data?.records || []
    total.value = response.data?.total || 0
  } catch {
    rows.value = []
    total.value = 0
    ElMessage.error('历史价格加载失败')
  } finally {
    loading.value = false
  }
}

function handleSizeChange() {
  pageNum.value = 1
  load()
}

watch(
  () => [props.modelValue, props.customerId] as const,
  ([visible]) => {
    if (!visible) return
    pageNum.value = 1
    load()
  }
)
</script>
