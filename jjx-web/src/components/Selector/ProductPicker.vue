<template>
  <el-select
    v-model="selectedValue"
    :placeholder="placeholder"
    :clearable="clearable"
    :disabled="disabled"
    :size="size"
    filterable
    remote
    :remote-method="handleRemoteSearch"
    :loading="loading"
    @focus="ensureLoaded"
    @clear="handleClear"
    @change="handleChange"
    class="product-picker"
  >
    <el-option
      v-for="item in options"
      :key="item.productId"
      :label="getOptionLabel(item)"
      :value="item.productId"
    />
    <template v-if="pageMethod" #footer>
      <el-pagination size="small" :current-page="currentPage" :page-size="20" :total="total" layout="total, prev, next" @current-change="loadPage" />
    </template>
  </el-select>
</template>

<script setup lang="ts">
import { ref, computed, watch, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { productApi } from '@/api/product'

/**
 * 产品选择器（2026-08-11）
 * 与 CustomerSelector 同款交互，但解决"点开无下拉"问题：
 * - 聚焦时自动加载全部已发布产品（空关键字搜索），点开即有列表
 * - 输入关键字时远程搜索过滤
 * - change 回传完整产品对象
 */
export interface ProductOption {
  productId: number
  productCode: string
  productName: string
  specification?: string
  unit?: string
  [key: string]: any
}

interface Props {
  modelValue: ProductOption | number | string | null | undefined
  placeholder?: string
  clearable?: boolean
  disabled?: boolean
  size?: 'large' | 'default' | 'small'
  /** 回传值类型：object=完整产品 / productId=产品ID / productCode=产品编码 */
  valueType?: 'object' | 'productId' | 'productCode'
  /** 是否在聚焦时预加载全部产品（默认 true，点开即有列表） */
  preload?: boolean
  debounceDelay?: number
  minKeywordLength?: number
  /** DEV-1121：专属客户过滤（可选，不传时全库搜索，行为不变） */
  customerId?: number
  /** 可选场景搜索器；未指定时保留已发布产品的通用搜索。 */
  resolveMethod?: (id: number) => Promise<{ code: number; data?: ProductOption | null }>
  pageMethod?: (keyword: string, pageNum: number, pageSize: number) => Promise<{ data?: { records: ProductOption[]; total: number } | null }>
  searchMethod?: (keyword: string, customerId?: number) => Promise<{ code: number; data?: ProductOption[] | null }>
}

const props = withDefaults(defineProps<Props>(), {
  modelValue: null,
  placeholder: '请选择产品',
  clearable: true,
  disabled: false,
  size: 'default',
  valueType: 'object',
  preload: true,
  debounceDelay: 300,
  minKeywordLength: 1,
  customerId: undefined,
})

const emit = defineEmits<{
  'update:modelValue': [value: any]
  change: [value: any, product: ProductOption | null]
  clear: []
}>()

const options = ref<ProductOption[]>([])
const loading = ref(false)
let debounceTimer: ReturnType<typeof setTimeout> | null = null
let preloaded = false
let defaultOptions: ProductOption[] = []
let generation = 0
const currentPage = ref(1), total = ref(0)
let currentKeyword = ''
async function loadPage(page = 1, keyword = currentKeyword) {
  if (!props.pageMethod) return
  const current = ++generation
  currentPage.value = page; currentKeyword = keyword; loading.value = true
  try {
    const res = await props.pageMethod(keyword, page, 20)
    if (current !== generation) return
    if (!res.data || !Array.isArray(res.data.records)) throw new Error('搜索产品失败')
    const selected = typeof props.modelValue === 'object' ? props.modelValue : options.value.find(item => item.productId === props.modelValue)
    options.value = res.data.records
    if (selected && !options.value.some(item => item.productId === selected.productId)) options.value = [selected, ...options.value]
    total.value = res.data.total
  } catch {
    if (current === generation) {
      const selectedId = typeof props.modelValue === 'object' ? props.modelValue?.productId : props.modelValue
      options.value = options.value.filter(item => item.productId === Number(selectedId))
      total.value = 0; ElMessage.error('搜索产品失败，请重试')
    }
  } finally { if (current === generation) loading.value = false }
}

const selectedValue = computed({
  get: () => {
    if (!props.modelValue) return null
    if (typeof props.modelValue === 'object') {
      return (props.modelValue as ProductOption).productId
    }
    return props.modelValue
  },
  set: (val) => {
    if (!val) {
      emit('update:modelValue', null)
      emit('change', null, null)
      return
    }
    const product = options.value.find((item) => item.productId === val)
    if (!product) return

    if (props.valueType === 'productId') {
      emit('update:modelValue', product.productId)
      emit('change', product.productId, product)
    } else if (props.valueType === 'productCode') {
      emit('update:modelValue', product.productCode)
      emit('change', product.productCode, product)
    } else {
      emit('update:modelValue', product)
      emit('change', product, product)
    }
  },
})

const getOptionLabel = (item: ProductOption) => {
  return `${item.productCode} - ${item.productName}`
}

function searchProducts(keyword: string) {
  return props.searchMethod ? props.searchMethod(keyword, props.customerId) : productApi.search(keyword, props.customerId)
}

/** 默认查询保留已发布产品；显式场景搜索器自行定义候选范围。 */
async function preloadAll() {
  if (!props.preload) return
  if (preloaded) { options.value = [...defaultOptions]; return }
  const current = ++generation
  loading.value = true
  try {
    const res = await searchProducts('')
    if (current !== generation) return
    if (res.code !== 200 || !Array.isArray(res.data)) throw new Error('搜索产品失败')
    defaultOptions = [...res.data]
    options.value = res.data
    preloaded = true
  } catch {
    if (current === generation) { options.value = []; preloaded = false; ElMessage.error('搜索产品失败，请重试') }
  } finally { if (current === generation) loading.value = false }
}

/** 聚焦时确保有数据；加载失败后可再次聚焦重试。 */
function ensureLoaded() {
  if (props.pageMethod) { void loadPage(); return }
  if (options.value.length === 0) void preloadAll()
}

const handleRemoteSearch = (query: string) => {
  const current = ++generation
  if (debounceTimer) clearTimeout(debounceTimer)
  loading.value = false
  if (props.pageMethod) {
    debounceTimer = setTimeout(() => { void loadPage(1, query.trim()) }, props.debounceDelay)
    return
  }
  if (!query || query.length < props.minKeywordLength) {
    if (props.preload) void preloadAll()
    else options.value = []
    return
  }
  debounceTimer = setTimeout(async () => {
    loading.value = true
    try {
      const res = await searchProducts(query)
      if (current !== generation) return
      if (res.code !== 200 || !Array.isArray(res.data)) throw new Error('搜索产品失败')
      options.value = res.data
    } catch {
      if (current === generation) { options.value = []; ElMessage.error('搜索产品失败') }
    } finally { if (current === generation) loading.value = false }
  }, props.debounceDelay)
}

const handleClear = () => {
  generation++
  if (debounceTimer) clearTimeout(debounceTimer)
  options.value = []
  defaultOptions = []
  preloaded = false
  currentKeyword = ''; currentPage.value = 1; total.value = 0
  loading.value = false
  emit('update:modelValue', null)
  emit('clear')
}

const handleChange = () => {
  // 无需额外逻辑
}

// 编辑回显：modelValue 为数字时按 ID 加载产品名
watch(
  () => props.modelValue,
  (val) => {
    if (!val) return
    if (typeof val === 'object') {
      if (!options.value.some(item => item.productId === val.productId)) options.value = [val, ...options.value]
      return
    }
    const currentId = typeof val === 'object' ? (val as ProductOption).productId : val
    if (!currentId) return
    if (options.value.some((o) => o.productId === currentId)) return
    if (props.pageMethod && !props.resolveMethod) return

    loading.value = true
    const resolveProduct = props.resolveMethod || productApi.info
    resolveProduct(Number(currentId))
      .then((res: any) => {
        if (res.code === 200 && res.data) {
          const target = res.data as ProductOption
          if (!options.value.some((o) => o.productId === target.productId)) {
            options.value = [target, ...options.value]
          }
        }
      })
      .catch(() => {})
      .finally(() => {
        loading.value = false
      })
  },
  { immediate: true }
)

// 客户或搜索来源切换时清空缓存，旧响应不得串入新场景。
watch(
  () => [props.customerId, props.searchMethod, props.pageMethod],
  () => {
    generation++
    if (debounceTimer) clearTimeout(debounceTimer)
    options.value = []; defaultOptions = []; preloaded = false; loading.value = false
  },
)

onBeforeUnmount(() => {
  generation++
  if (debounceTimer) clearTimeout(debounceTimer)
})
</script>

<style scoped>
.product-picker {
  width: 100%;
}
</style>
