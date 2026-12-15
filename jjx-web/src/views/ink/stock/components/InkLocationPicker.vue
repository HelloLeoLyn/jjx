<template>
  <LocationLeafSelect
    :model-value="modelValue"
    :warehouse-id="disabled ? null : warehouseId"
    :placeholder="placeholder"
    :disabled="disabled || !warehouseId"
    :clearable="clearable"
    :fetch-leaves="fetchLeaves"
    :load-location="loadLocation"
    @update:model-value="onChange"
  />
</template>
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import { inkLocationApi, type InkLocation } from '@/api/engineering/inkLocation'
import type { LocationLeafOption } from '@/types/inventory/location'
// 基于公共叶子库位选择器：锁定 WH-INK，只认已登记油墨位、启用末级、当前空闲；v-model 为 location_id。
defineOptions({ name: 'InkLocationPicker' })
const props = withDefaults(
  defineProps<{
    modelValue?: string | number | null
    disabled?: boolean
    clearable?: boolean
    placeholder?: string
  }>(),
  {
    modelValue: '',
    disabled: false,
    clearable: true,
    placeholder: '搜索 WH-INK 启用末级空闲油墨位（名称或编码）',
  }
)
const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()
const warehouseId = ref<number | null>(null)

onMounted(async () => {
  try {
    const response = await inkLocationApi.warehouse()
    warehouseId.value = Number(response?.data) || null
  } catch {
    warehouseId.value = null
  }
})

function toLeaf(item: Pick<InkLocation, 'locationId' | 'code' | 'name' | 'status'>): LocationLeafOption {
  return {
    locationId: item.locationId,
    locationCode: item.code,
    locationName: item.name,
    status: item.status,
  }
}

async function fetchLeaves(_warehouseId: number, keyword: string, limit: number) {
  const response = await inkLocationApi.list({
    keyword: keyword.trim() || undefined,
    availableOnly: true,
  })
  const records = (response.data?.records || []).filter(
    (item) => item.capacity === 1 && item.enabled && item.free
  )
  return { ...response, data: records.slice(0, limit).map(toLeaf) }
}

async function loadLocation(locationId: number) {
  const response = await inkLocationApi.detail(locationId)
  return { ...response, data: response.data ? toLeaf(response.data) : undefined }
}

function onChange(value: string | undefined) {
  if (props.disabled) return
  emit('update:modelValue', value ?? '')
}
</script>
