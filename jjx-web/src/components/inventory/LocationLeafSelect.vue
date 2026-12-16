<!--
  末级库位远程选择（dev-20261215-021）
  入库/出库/移库/盘点/库存明细等选择器接入：按 warehouseId 远程搜索启用且末级的格，
  默认只取 50 条，不再先拉整仓库位再在前端过滤。
-->
<template>
  <el-select
    :model-value="selectedKey"
    :placeholder="placeholder"
    :disabled="disabled || !hasWarehouse"
    :clearable="clearable"
    filterable
    remote
    :remote-method="onRemoteSearch"
    :loading="loading"
    :reserve-keyword="false"
    style="width: 100%"
    @update:model-value="onModelChange"
  >
    <el-option
      v-for="item in displayOptions"
      :key="String(item.locationId)"
      :label="labelOf(item)"
      :value="String(item.locationId)"
    />
  </el-select>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { debounce } from 'lodash-es'
import { locationApi } from '@/api/inventory/location'
import type { LocationLeafOption } from '@/types/inventory/location'

interface Props {
  modelValue?: string | number | null
  warehouseId?: string | number | null
  placeholder?: string
  disabled?: boolean
  clearable?: boolean
  limit?: number
  /** 可选：打开选择器时是否自动拉取第一页（默认 true；油墨位置选择器传 false，输入关键字后才搜索） */
  autoLoad?: boolean
  /** 可选：自定义末级库位搜索（无库存库位查看权限的入口注入自己的工程接口） */
  fetchLeaves?: (warehouseId: number, keyword: string, limit: number) => Promise<any>
  /** 可选：自定义已选库位回显 */
  loadLocation?: (locationId: number) => Promise<any>
}

const props = withDefaults(defineProps<Props>(), {
  modelValue: '',
  warehouseId: '',
  placeholder: '搜索并选择末级库位（名称或编码）',
  disabled: false,
  clearable: true,
  limit: 50,
  autoLoad: true,
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: string | undefined): void
  (e: 'change', item: LocationLeafOption | null): void
}>()

const options = ref<LocationLeafOption[]>([])
const selectedOption = ref<LocationLeafOption | null>(null)
const loading = ref(false)
const cache = new Map<string, LocationLeafOption>()
let requestId = 0
let loadingSelectedKey = ''

const hasWarehouse = computed(() => props.warehouseId !== null && props.warehouseId !== undefined && props.warehouseId !== '')
const selectedKey = computed(() => props.modelValue == null || props.modelValue === '' ? '' : String(props.modelValue))
const displayOptions = computed(() => {
  const selected = selectedOption.value
  if (!selected) return options.value
  const key = String(selected.locationId)
  return options.value.some((item) => String(item.locationId) === key) ? options.value : [selected, ...options.value]
})

function labelOf(item: LocationLeafOption): string {
  const code = item.locationCode || ''
  const name = item.locationName || ''
  return code && name ? `${code} · ${name}` : (code || name || String(item.locationId))
}

function remember(item: LocationLeafOption | null | undefined) {
  if (item && item.locationId != null) cache.set(String(item.locationId), item)
}

async function syncSelected() {
  const key = selectedKey.value
  if (!key) {
    selectedOption.value = null
    return
  }
  const hit = options.value.find((item) => String(item.locationId) === key) || cache.get(key)
  if (hit) {
    selectedOption.value = hit
    return
  }
  if (loadingSelectedKey === key) return
  loadingSelectedKey = key
  try {
    const response = props.loadLocation
      ? await props.loadLocation(Number(key))
      : await locationApi.getInfo(Number(key))
    const row = response.data as LocationLeafOption | undefined
    if (row && String(row.locationId) === selectedKey.value) {
      remember(row)
      selectedOption.value = row
    }
  } catch (error) {
    // 回显失败不阻断表单，保留当前值，用户可重新选择。
    console.error('加载库位名称失败:', error)
  } finally {
    if (loadingSelectedKey === key) loadingSelectedKey = ''
  }
}

async function fetchOptions(keyword: string) {
  const warehouse = Number(props.warehouseId)
  if (!hasWarehouse.value || !Number.isFinite(warehouse)) {
    options.value = []
    return
  }
  const current = ++requestId
  loading.value = true
  try {
    const response = props.fetchLeaves
      ? await props.fetchLeaves(warehouse, (keyword || '').trim(), props.limit)
      : await locationApi.searchLeaves(warehouse, (keyword || '').trim(), props.limit)
    if (current !== requestId) return
    const rows = (response.data || []) as LocationLeafOption[]
    rows.forEach(remember)
    options.value = rows
    await syncSelected()
  } catch (error) {
    if (current === requestId) options.value = []
    console.error('加载末级库位失败:', error)
  } finally {
    if (current === requestId) loading.value = false
  }
}

const runSearch = debounce((keyword: string) => {
  void fetchOptions(keyword)
}, 300)
function onRemoteSearch(keyword: string) {
  runSearch(keyword)
}

function onModelChange(value: string | number | null | undefined) {
  const key = value == null || value === '' ? undefined : String(value)
  const item = key ? (options.value.find((row) => String(row.locationId) === key) || cache.get(key) || null) : null
  if (key && item) {
    remember(item)
    selectedOption.value = item
  }
  emit('update:modelValue', key)
  emit('change', item)
}

watch(
  () => props.warehouseId,
  () => {
    options.value = []
    requestId++
    if (!hasWarehouse.value) {
      loading.value = false
      return
    }
    if (props.autoLoad) void fetchOptions('')
    else loading.value = false
  },
  { immediate: true }
)

watch(selectedKey, () => { void syncSelected() }, { immediate: true })

onBeforeUnmount(() => runSearch.cancel())

defineExpose({ search: fetchOptions, refresh: () => fetchOptions('') })
</script>