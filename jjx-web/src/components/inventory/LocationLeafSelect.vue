<!--
  末级库位远程选择（dev-20261215-021；dev-20261216-009 增加可选分页）
  入库/出库/移库/盘点/库存明细等选择器接入：按 warehouseId 远程搜索启用且末级的格，
  默认只取 50 条，不再先拉整仓库位再在前端过滤；paged=true 时按 limit 分页加载并展示剩余条数。
-->
<template>
  <div class="location-leaf-field">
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
      <div v-if="placement" class="placement-filters" @click.stop @mousedown.prevent>
        <button
          v-for="filter in placementFilters"
          :key="filter.value"
          type="button"
          :class="{ active: placementFilter === filter.value }"
          @click.stop="changePlacementFilter(filter.value)"
        >
          {{ filter.label }}
        </button>
      </div>
      <el-option
        v-for="item in displayOptions"
        :key="String(item.locationId)"
        :label="labelOf(item)"
        :value="String(item.locationId)"
        :disabled="!!placementInfo(item)?.disabled"
        :title="placementInfo(item)?.reason || placementInfo(item)?.capacityText"
        :class="{ 'placement-option': !!placement }"
      >
        <template v-if="placementInfo(item)">
          <div class="placement-option-title">
            <span>{{ item.locationName || item.locationCode }}</span
            ><span>{{
              placementInfo(item)?.sameMaterial
                ? '同物料'
                : placementInfo(item)?.occupied
                  ? '已有物料'
                  : '空位'
            }}</span>
          </div>
          <div class="placement-option-sub">{{ placementInfo(item)?.occupancyText }}</div>
          <div
            class="placement-option-sub"
            :class="{ 'placement-blocked': placementInfo(item)?.disabled }"
          >
            {{ placementInfo(item)?.reason || placementInfo(item)?.capacityText }}
          </div>
        </template>
      </el-option>
      <div v-if="showLoadMore" class="leaf-select-more" @click.stop>
        <button
          type="button"
          class="leaf-select-more__btn"
          :disabled="loading || !hasMore"
          @mousedown.prevent
          @click.stop="loadMore"
        >
          {{ loading ? '加载中…' : `加载更多（还有 ${remaining} 条）` }}
        </button>
      </div>
    </el-select>
    <div
      v-if="placement && selectedOption"
      class="placement-selected"
      :class="{ 'placement-blocked': placementInfo(selectedOption)?.disabled }"
    >
      {{ placementInfo(selectedOption)?.occupancyText }}
      <div>
        {{
          placementInfo(selectedOption)?.reason ||
          placementInfo(selectedOption)?.capacityText ||
          '正在核对占用与容量…'
        }}
      </div>
    </div>
    <div v-if="placementError" class="placement-blocked">{{ placementError }}</div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { debounce } from 'lodash-es'
import { locationApi } from '@/api/inventory/location'
import type {
  LocationLeafOption,
  LocationIncoming,
  LocationPlacementOption,
  LocationOptionsRequest,
} from '@/types/inventory/location'

interface Props {
  placement?: { incoming: LocationIncoming[]; focusKey?: string }
  modelValue?: string | number | null
  warehouseId?: string | number | null
  placeholder?: string
  disabled?: boolean
  clearable?: boolean
  limit?: number
  /** 可选：打开选择器时是否自动拉取第一页（默认 true） */
  autoLoad?: boolean
  /** 可选：是否启用分页加载（默认 false，其他调用方保持原有一次取 limit 条的行为） */
  paged?: boolean
  /**
   * 可选：自定义末级库位搜索（无库存库位查看权限的入口注入自己的工程接口）。
   * paged=true 时第四个参数为偏移量；返回对象可带 total 用于展示剩余条数。
   */
  fetchLeaves?: (
    warehouseId: number,
    keyword: string,
    limit: number,
    offset?: number
  ) => Promise<any>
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
  paged: false,
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: string | undefined): void
  (e: 'change', item: LocationLeafOption | null): void
}>()

const paging = computed(() => props.paged || !!props.placement)
const placementFilter = ref<NonNullable<LocationOptionsRequest['filter']>>('recommended')
const placementFilters = [
  { value: 'recommended', label: '推荐' },
  { value: 'empty', label: '空位' },
  { value: 'same', label: '同物料' },
  { value: 'all', label: '全部' },
] as const
const placementError = ref('')
function placementInfo(item: LocationLeafOption): LocationPlacementOption | undefined {
  return 'capacityText' in item ? (item as LocationPlacementOption) : undefined
}
function changePlacementFilter(value: NonNullable<LocationOptionsRequest['filter']>) {
  placementFilter.value = value
  void fetchOptions(keyword.value)
}
const options = ref<LocationLeafOption[]>([])
const selectedOption = ref<LocationLeafOption | null>(null)
const loading = ref(false)
/** 分页状态：服务端总数与已消费的原始条数（含去重前），由 paged=true 使用。 */
const total = ref(0)
const loadedCount = ref(0)
const keyword = ref('')
const cache = new Map<string, LocationLeafOption>()
let requestId = 0
let loadingSelectedKey = ''

const hasWarehouse = computed(
  () => props.warehouseId !== null && props.warehouseId !== undefined && props.warehouseId !== ''
)
const selectedKey = computed(() =>
  props.modelValue == null || props.modelValue === '' ? '' : String(props.modelValue)
)
const displayOptions = computed(() => {
  const selected = selectedOption.value
  if (!selected) return options.value
  const key = String(selected.locationId)
  return options.value.some((item) => String(item.locationId) === key)
    ? options.value
    : [selected, ...options.value]
})
const remaining = computed(() => (paging.value ? Math.max(0, total.value - loadedCount.value) : 0))
const hasMore = computed(() => paging.value && loadedCount.value < total.value)
const showLoadMore = computed(
  () => paging.value && (hasMore.value || (loading.value && options.value.length > 0))
)

function labelOf(item: LocationLeafOption): string {
  const code = item.locationCode || ''
  const name = item.locationName || ''
  return code && name ? `${code} · ${name}` : code || name || String(item.locationId)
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

async function requestPage(keywordText: string, offset: number, append: boolean) {
  const warehouse = Number(props.warehouseId)
  if (!hasWarehouse.value || !Number.isFinite(warehouse)) {
    if (!append) {
      options.value = []
      total.value = 0
      loadedCount.value = 0
    }
    return
  }
  const current = ++requestId
  loading.value = true
  try {
    placementError.value = ''
    const response = props.placement
      ? await locationApi.placementOptions({
          warehouseId: warehouse,
          incoming: props.placement.incoming,
          focusKey: props.placement.focusKey,
          keyword: keywordText,
          filter: placementFilter.value,
          offset,
          limit: props.limit,
          includeIds: selectedKey.value ? [Number(selectedKey.value)] : [],
        })
      : props.fetchLeaves
        ? props.paged
          ? await props.fetchLeaves(warehouse, keywordText, props.limit, offset)
          : await props.fetchLeaves(warehouse, keywordText, props.limit)
        : await locationApi.searchLeaves(warehouse, keywordText, props.limit)
    if (current !== requestId) return
    const rows = (
      props.placement ? (response.data as any)?.records || [] : response.data || []
    ) as LocationLeafOption[]
    rows.forEach(remember)
    if (append) {
      const seen = new Set(options.value.map((item) => String(item.locationId)))
      options.value = [
        ...options.value,
        ...rows.filter((item) => !seen.has(String(item.locationId))),
      ]
    } else {
      options.value = rows
    }
    if (paging.value) {
      const explicitTotal = Number(
        props.placement ? (response.data as any)?.total : (response as any)?.total
      )
      if (Number.isFinite(explicitTotal)) {
        total.value = explicitTotal
      } else if (append) {
        total.value = Math.max(total.value, loadedCount.value + rows.length)
      } else {
        total.value = rows.length
      }
      const consumed = props.placement
        ? Math.min(props.limit, Math.max(0, total.value - offset))
        : rows.length
      loadedCount.value = append ? loadedCount.value + consumed : consumed
    }
    await syncSelected()
  } catch (error) {
    if (current === requestId && !append) {
      options.value = []
      total.value = 0
      loadedCount.value = 0
    }
    if (props.placement && current === requestId)
      placementError.value = '库位占用与容量加载失败，请重新搜索或重试'
    console.error('加载末级库位失败:', error)
  } finally {
    if (current === requestId) loading.value = false
  }
}

function fetchOptions(keywordText: string) {
  keyword.value = (keywordText || '').trim()
  return requestPage(keyword.value, 0, false)
}

function loadMore() {
  if (!paging.value || loading.value || !hasMore.value) return Promise.resolve()
  return requestPage(keyword.value, loadedCount.value, true)
}

const runSearch = debounce((keywordText: string) => {
  void fetchOptions(keywordText)
}, 300)
function onRemoteSearch(keywordText: string) {
  runSearch(keywordText)
}

function onModelChange(value: string | number | null | undefined) {
  const key = value == null || value === '' ? undefined : String(value)
  const item = key
    ? options.value.find((row) => String(row.locationId) === key) || cache.get(key) || null
    : null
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
    total.value = 0
    loadedCount.value = 0
    keyword.value = ''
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

watch(
  () => props.placement,
  () => {
    if (!props.placement || !hasWarehouse.value) return
    runSearch(keyword.value)
  },
  { deep: true }
)

watch(
  selectedKey,
  () => {
    void syncSelected()
  },
  { immediate: true }
)

onBeforeUnmount(() => runSearch.cancel())

defineExpose({ search: fetchOptions, refresh: () => fetchOptions(''), loadMore })
</script>

<style scoped>
.location-leaf-field {
  width: 100%;
  min-width: 0;
}
.placement-filters {
  display: flex;
  gap: 6px;
  padding: 5px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.placement-filters button {
  border: 0;
  border-radius: 4px;
  padding: 4px 10px;
  background: var(--el-fill-color-light);
  cursor: pointer;
}
.placement-filters button.active {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
:global(.el-select-dropdown__item.placement-option) {
  height: auto;
  min-height: 76px;
  padding-top: 6px;
  padding-bottom: 6px;
  line-height: 21px;
}
.placement-option-title {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  font-weight: 500;
}
.placement-option-sub,
.placement-selected {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  white-space: normal;
  line-height: 1.6;
}
.placement-selected {
  margin-top: 4px;
}
.placement-blocked {
  color: var(--el-color-danger);
  font-size: 12px;
}

.leaf-select-more {
  display: flex;
  justify-content: center;
  padding: 4px 0;
  border-top: 1px solid var(--el-border-color-lighter);
}
.leaf-select-more__btn {
  border: none;
  background: transparent;
  color: var(--el-color-primary);
  cursor: pointer;
  font-size: 12px;
  line-height: 24px;
  padding: 0 8px;
}
.leaf-select-more__btn:disabled {
  color: var(--el-text-color-secondary);
  cursor: default;
}
</style>
