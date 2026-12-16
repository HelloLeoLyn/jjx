<template>
  <div class="ink-location-picker">
    <LocationLeafSelect
      :model-value="modelValue"
      :warehouse-id="disabled || locationDisabled ? null : warehouseId"
      :placeholder="placeholder"
      :disabled="disabled || locationDisabled || !warehouseId"
      :clearable="clearable"
      :limit="10"
      :auto-load="true"
      :paged="true"
      :fetch-leaves="fetchLeaves"
      :load-location="loadLocation"
      class="ink-location-picker__leaf"
      @update:model-value="onLocationChange"
    />
    <el-select
      :model-value="slotKey"
      :placeholder="slotPlaceholder"
      :disabled="disabled || !modelValue || slotsLoading || !freeSlots.length"
      :clearable="clearable"
      class="ink-location-picker__slot"
      @update:model-value="onSlotChange"
    >
      <el-option v-for="slot in freeSlots" :key="slot" :label="String(slot)" :value="slot" />
    </el-select>
    <div v-if="slotHint" class="ink-location-picker__hint">{{ slotHint }}</div>
  </div>
</template>
<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import { inkLocationApi, type InkLocation } from '@/api/engineering/inkLocation'
import type { LocationLeafOption } from '@/types/inventory/location'
// 基于公共叶子库位选择器：锁定 WH-INK、已登记油墨位；打开即加载首页 10 条，
// 下拉分页加载后续页（服务端 offset），输入关键字防抖远程搜索并重置首页，清空关键字回首页；
// 服务端 availableOnly + enabled/free 过滤；选定库位后只查询该位置已占/空闲小格号。
defineOptions({ name: 'InkLocationPicker' })
const props = withDefaults(
  defineProps<{
    modelValue?: string | number | null
    /** 小格号 1-99，空=整格（v-model:slotNo） */
    slotNo?: number | null
    disabled?: boolean
    /** 只锁定库位不清空小格号（编辑已建批次时改序号） */
    locationDisabled?: boolean
    clearable?: boolean
    placeholder?: string
    slotPlaceholder?: string
    /** 编辑当前批次时排除自身占用，便于回显/修改序号 */
    excludeBatchId?: number | null
  }>(),
  {
    modelValue: '',
    slotNo: null,
    disabled: false,
    locationDisabled: false,
    clearable: true,
    placeholder: '选择 WH-INK 启用末级油墨位（名称或编码）',
    slotPlaceholder: '小格号（留空=整格）',
    excludeBatchId: null,
  }
)
const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'update:slotNo', value: number | null): void
}>()
const warehouseId = ref<number | null>(null)
const freeSlots = ref<number[]>([])
const wholeOccupied = ref(false)
const slotsLoading = ref(false)
let slotRequest = 0

const slotKey = computed(() => (props.slotNo == null ? undefined : Number(props.slotNo)))
const slotHint = computed(() => {
  if (!props.modelValue || slotsLoading.value) return ''
  if (wholeOccupied.value) return '该位置已被整格占用，无空位'
  if (!freeSlots.value.length) return '该位置已无可用小格号'
  return ''
})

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

async function fetchLeaves(_warehouseId: number, keyword: string, limit: number, offset = 0) {
  const text = (keyword || '').trim()
  const size = Math.max(1, Math.min(20, Number(limit) || 10))
  const start = Math.max(0, Number(offset) || 0)
  const response = await inkLocationApi.list({
    keyword: text || undefined,
    availableOnly: true,
    limit: size,
    offset: start,
  })
  const records = (response.data?.records || []).filter((item) => item.enabled && item.free)
  const total = Number(response.data?.total) || 0
  return { ...response, data: records.map(toLeaf), total }
}

async function loadLocation(locationId: number) {
  const response = await inkLocationApi.detail(locationId)
  return { ...response, data: response.data ? toLeaf(response.data) : undefined }
}

async function loadSlots(value: string | number | null | undefined) {
  const id = Number(value)
  if (!value || !Number.isFinite(id) || id <= 0) {
    slotRequest++
    freeSlots.value = []
    wholeOccupied.value = false
    slotsLoading.value = false
    return
  }
  const current = ++slotRequest
  slotsLoading.value = true
  try {
    const response = await inkLocationApi.slots(id, props.excludeBatchId ?? undefined)
    if (current !== slotRequest) return
    const data = response.data
    wholeOccupied.value = Boolean(data?.wholeOccupied)
    freeSlots.value = (data?.freeSlots || []).map(Number).filter((slot) => Number.isInteger(slot))
    // 整格占用时服务端返回的空闲列表为空，不额外展示已占序号为可选项。
    if (props.slotNo != null && !freeSlots.value.includes(Number(props.slotNo))) {
      emit('update:slotNo', null)
    }
  } catch {
    if (current === slotRequest) {
      freeSlots.value = []
      wholeOccupied.value = false
    }
  } finally {
    if (current === slotRequest) slotsLoading.value = false
  }
}

function onLocationChange(value: string | undefined) {
  if (props.disabled) return
  const next = value ?? ''
  const previous = props.modelValue == null ? '' : String(props.modelValue)
  emit('update:modelValue', next)
  if (next !== previous && props.slotNo != null) emit('update:slotNo', null)
}

function onSlotChange(value: number | string | null | undefined) {
  if (props.disabled) return
  if (value == null || value === '') {
    emit('update:slotNo', null)
    return
  }
  const slot = Number(value)
  if (!Number.isInteger(slot) || !freeSlots.value.includes(slot)) return
  emit('update:slotNo', slot)
}

watch(
  () => [props.modelValue, props.excludeBatchId] as const,
  ([value]) => {
    void loadSlots(value)
  },
  { immediate: true }
)
</script>
<style scoped>
.ink-location-picker {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  width: 100%;
}
.ink-location-picker__leaf {
  flex: 1;
  min-width: 0;
}
.ink-location-picker__slot {
  width: 150px;
  flex-shrink: 0;
}
.ink-location-picker__hint {
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
</style>
