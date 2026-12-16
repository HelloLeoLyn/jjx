<!--
  菲林库位选择 + 小格号输入（dev-20261216-031）

  基于公共 LocationLeafSelect：仓库固定为菲林仓 WH-FLM，远程搜索只返回启用末级格，
  选项显示「标准编码 · 标准名称」。小格号 1-99，可留空（空=整个大格）。
  旧 StorageLocationSelect（自由文本 + 最近使用）不再用于菲林位置。
-->
<template>
  <div class="film-location-picker">
    <LocationLeafSelect
      :model-value="modelValue"
      :warehouse-id="warehouseId"
      :placeholder="placeholder"
      :disabled="disabled || loadingWarehouse"
      :clearable="clearable"
      :fetch-leaves="fetchLeaves"
      :load-location="loadLocation"
      class="film-location-picker__leaf"
      @update:model-value="onLocationChange"
    />
    <el-input-number
      :model-value="slotNo ?? undefined"
      :min="SLOT_MIN"
      :max="SLOT_MAX"
      :precision="0"
      :controls="false"
      :disabled="disabled || !modelValue"
      :value-on-clear="null"
      :placeholder="slotPlaceholder"
      class="film-location-picker__slot"
      @update:model-value="onSlotChange"
    />
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElInputNumber } from 'element-plus'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import { filmModelApi } from '@/api/product/film'
import { SLOT_MAX, SLOT_MIN } from '@/utils/inventorySlot'

interface Props {
  /** 标准库位ID（v-model） */
  modelValue?: string | number | null
  /** 小格号 1-99，空=整个大格（v-model:slotNo） */
  slotNo?: number | null
  placeholder?: string
  slotPlaceholder?: string
  disabled?: boolean
  clearable?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  modelValue: '',
  slotNo: null,
  placeholder: '搜索菲林仓末级库位（标准名或编码）',
  slotPlaceholder: '小格号 1-99',
  disabled: false,
  clearable: true,
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: string | undefined): void
  (e: 'update:slotNo', value: number | null): void
}>()

const warehouseId = ref<number | null>(null)
const loadingWarehouse = ref(false)

onMounted(async () => {
  loadingWarehouse.value = true
  try {
    const res: any = await filmModelApi.filmLocationWarehouse()
    warehouseId.value = Number(res?.data) || null
  } catch {
    warehouseId.value = null
  } finally {
    loadingWarehouse.value = false
  }
})

function fetchLeaves(_warehouseId: number, keyword: string, limit: number) {
  return filmModelApi.filmLocationLeaves(keyword, limit)
}

function loadLocation(locationId: number) {
  return filmModelApi.filmLocationLeaf(locationId)
}

function onLocationChange(value: string | undefined) {
  emit('update:modelValue', value)
  if (!value && props.slotNo != null) emit('update:slotNo', null)
}

function onSlotChange(value: number | null | undefined) {
  emit('update:slotNo', value == null ? null : Number(value))
}
</script>

<style scoped>
.film-location-picker {
  display: flex;
  gap: 8px;
  width: 100%;
}

.film-location-picker__leaf {
  flex: 1;
  min-width: 0;
}

.film-location-picker__slot {
  width: 120px;
  flex-shrink: 0;
}
</style>
