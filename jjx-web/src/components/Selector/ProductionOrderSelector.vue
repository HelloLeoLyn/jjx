<template>
  <el-select
    :model-value="selectedKey"
    filterable
    remote
    :remote-method="remoteSearch"
    :loading="loading"
    :disabled="disabled"
    :clearable="clearable"
    :placeholder="placeholder"
    :reserve-keyword="false"
    :style="{ width }"
    @update:model-value="onChange"
  >
    <el-option
      v-for="order in displayOptions"
      :key="String(order.orderId)"
      :label="labelOf(order)"
      :value="String(order.orderId)"
    />
  </el-select>
</template>

<script setup lang="ts">
/** 生产工单公共选择器：按工单号远程搜索，显示工单号/产品/状态，不向下游暴露内部 ID 输入。 */
import { computed, onMounted, ref, watch } from 'vue'
import { getProductionOrderDetail, getProductionOrderPage } from '@/api/production/order'
import { OrderStatus, type ProductionOrderVO } from '@/types/production/order'

interface Props {
  modelValue?: number | string | null
  disabled?: boolean
  clearable?: boolean
  placeholder?: string
  width?: string
}
const props = withDefaults(defineProps<Props>(), {
  modelValue: null,
  disabled: false,
  clearable: true,
  placeholder: '输入工单号搜索',
  width: '100%',
})
const emit = defineEmits<{
  (e: 'update:modelValue', value: number | undefined): void
  (e: 'change', value: ProductionOrderVO | null): void
}>()

const orders = ref<ProductionOrderVO[]>([])
const selectedOrder = ref<ProductionOrderVO | null>(null)
const loading = ref(false)
let requestId = 0
let detailRequestId = 0

const selectedKey = computed(() =>
  props.modelValue == null || props.modelValue === '' ? '' : String(props.modelValue)
)
const displayOptions = computed(() => {
  const selected = selectedOrder.value
  if (!selected || !selectedKey.value) return orders.value
  if (orders.value.some((order) => String(order.orderId) === selectedKey.value)) return orders.value
  return [selected, ...orders.value]
})
const labelOf = (order: ProductionOrderVO) =>
  [order.orderNo || '生产工单', order.productName, order.statusLabel].filter(Boolean).join(' · ')

async function search(keyword: string) {
  const current = ++requestId
  loading.value = true
  try {
    const res = await getProductionOrderPage({
      pageNum: 1,
      pageSize: 20,
      orderType: 'WORK_ORDER',
      orderNo: keyword.trim() || undefined,
    })
    if (current !== requestId) return
    orders.value = ((res.data?.records || []) as ProductionOrderVO[]).filter(
      (order) => String(order.orderStatus) !== String(OrderStatus.CANCELLED)
    )
  } catch {
    if (current === requestId) orders.value = []
  } finally {
    if (current === requestId) loading.value = false
  }
}

function remoteSearch(keyword: string) {
  void search(keyword || '')
}

async function loadSelected() {
  const key = selectedKey.value
  const current = ++detailRequestId
  if (!key) {
    selectedOrder.value = null
    return
  }
  const loaded = orders.value.find((order) => String(order.orderId) === key)
  if (loaded) {
    selectedOrder.value = loaded
    return
  }
  try {
    const res = await getProductionOrderDetail(key)
    if (current === detailRequestId && String(res.data?.orderId) === key) {
      selectedOrder.value = (res.data as ProductionOrderVO) || null
    }
  } catch {
    if (current === detailRequestId) selectedOrder.value = null
  }
}

function onChange(value: unknown) {
  const key = value == null || value === '' ? null : String(value)
  const order = key
    ? displayOptions.value.find((item) => String(item.orderId) === key) || null
    : null
  selectedOrder.value = order
  emit('update:modelValue', key ? Number(key) : undefined)
  emit('change', order)
}

watch(() => props.modelValue, () => void loadSelected(), { immediate: true })
onMounted(() => void search(''))
</script>
