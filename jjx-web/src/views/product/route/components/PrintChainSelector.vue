<template>
  <div class="print-chain-selector">
    <el-select
      :model-value="modelKey"
      :disabled="disabled"
      :loading="loading"
      remote
      reserve-keyword
      filterable
      clearable
      placeholder="搜索网版号 / 菲林号 / 样式号 / 色号"
      style="width: 100%"
      @change="choose"
      @visible-change="onVisible"
    >
      <el-option v-if="currentKey" :value="currentKey" :label="currentLabel" />
      <el-option v-for="row in options" :key="keyOf(row)" :value="keyOf(row)" :label="labelOf(row)">
        <div class="chain-option">
          <span class="chain-part" :class="{ 'is-muted': !row.plateId }">{{ plateText(row) }}</span>
          <span class="chain-sep">/</span>
          <span class="chain-part" :class="{ 'is-muted': !row.filmId }">{{
            row.filmId ? row.filmNo || `档案#${row.filmId}` : '未挂档案'
          }}</span>
          <span class="chain-sep">/</span>
          <span class="chain-part">{{ styleText(row) }}</span>
        </div>
      </el-option>
      <template #empty>
        <div class="chain-empty">{{ loading ? '加载中…' : '没有匹配的菲林样式' }}</div>
      </template>
    </el-select>
    <div v-if="multiStyle" class="chain-hint">
      <el-tag type="danger" size="small" effect="plain"
        >历史绑定含 {{ styleCount }} 个样式，请重新选择单一样式</el-tag
      >
    </div>
    <small v-else-if="!filmId && legacyLabel" class="chain-legacy">历史绑定：{{ legacyLabel }}</small>
    <small v-if="!filmId && draftStyleNo" class="chain-legacy">草稿样式 {{ draftStyleNo }}，关联菲林后请在这里选择</small>
    <small v-if="error" class="chain-error">{{ error }}</small>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
import { StyleStatusEnum } from '@/enums/product/film'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'
import {
  buildChainFields,
  clearChainFields,
  parseChainSnapshot,
  snapshotStyles,
  type PrintChainRow,
} from './printChain'

const props = defineProps<{
  filmId?: number | null
  filmStyleJson?: string | null
  requirements?: string | null
  processName?: string | null
  plateId?: number | null
  plateNo?: string | null
  productId?: number | null
  disabled?: boolean
  legacyLabel?: string
}>()
const emit = defineEmits<{ change: [patch: any] }>()

const options = ref<PrintChainRow[]>([])
const loading = ref(false)
const error = ref('')
let searchToken = 0

const snapshot = computed<any>(() => parseChainSnapshot(props.filmStyleJson))
const styles = computed<any[]>(() => snapshotStyles(props.filmStyleJson))
const styleCount = computed(() => styles.value.length)
const multiStyle = computed(() => styles.value.length > 1)
const draftStyleNo = computed(() => snapshot.value?.model === 'ROUTE_DRAFT' ? String(styles.value[0]?.styleNo || '') : '')
/** 当前已绑样式名，用于判断印序是否仍等于上一次自动带出的名字。 */
const currentStyleName = computed(() => {
  const style = styles.value[0]
  return style ? String(style.name || '').trim() || String(style.styleNo || '').trim() : ''
})
const currentKey = computed(() =>
  props.filmId && styles.value.length
    ? `current:${props.filmId}:${styles.value[0]?.styleId ?? 0}:${props.plateId ?? 0}`
    : ''
)
const currentLabel = computed(() => {
  if (!props.filmId || !styles.value.length) return ''
  const plate = props.plateNo || (props.plateId ? `网版#${props.plateId}` : '未选建议网版')
  return `${plate} / ${snapshot.value?.filmNo || `档案#${props.filmId}`} / ${styleText(styles.value[0] as PrintChainRow)}`
})
const modelKey = computed(() => currentKey.value)

function parseRequirements(): any {
  try {
    const parsed = props.requirements ? JSON.parse(props.requirements) : {}
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch {
    return {}
  }
}
function keyOf(row: PrintChainRow) {
  return `chain:${row.filmId ?? 0}:${row.styleId}:${row.plateId ?? 0}`
}
function styleText(row: PrintChainRow) {
  const parts = [row.styleNo, row.name || ''].filter(Boolean).join(' ')
  const extra: string[] = []
  if (row.colorNo) extra.push(String(row.colorNo))
  if (row.mesh) extra.push(`${row.mesh}目`)
  if (row.status === StyleStatusEnum.DRAFT.value) extra.push('草稿')
  return extra.length ? `${parts} · ${extra.join(' · ')}` : parts
}
function plateText(row: PrintChainRow) {
  if (!row.plateId) return '未晒版'
  const pending =
    row.plateStatus && row.plateStatus !== ScreenPlateStatusEnum.RELEASED.value
      ? `（${ScreenPlateStatusEnum.getLabel(row.plateStatus)}）`
      : ''
  return `${row.plateNo || `网版#${row.plateId}`}${pending}`
}
function labelOf(row: PrintChainRow) {
  return `${plateText(row)} / ${row.filmId ? row.filmNo || `档案#${row.filmId}` : '未挂档案'} / ${styleText(row)}`
}

async function search(keyword = '') {
  if (props.disabled) return
  const token = ++searchToken
  loading.value = true
  error.value = ''
  try {
    const response: any = await filmModelApi.styleChains({
      productId: props.productId ?? undefined,
      keyword: keyword.trim() || undefined,
      pageNum: 1,
      pageSize: 30,
    })
    if (token === searchToken) options.value = response?.data?.records || []
  } catch (reason: any) {
    if (token === searchToken) error.value = reason?.message || '样式链查询失败'
  } finally {
    if (token === searchToken) loading.value = false
  }
}
function onVisible(open: boolean) {
  if (open && !options.value.length) void search('')
}

function choose(value: string | null | undefined) {
  if (!value) {
    clearSelection()
    return
  }
  const row = options.value.find((item) => keyOf(item) === value)
  if (row) apply(row)
}

function apply(row: PrintChainRow) {
  if (row.status === StyleStatusEnum.DISABLED.value) {
    error.value = '该样式已停用，请选择其它样式'
    return
  }
  const fields = buildChainFields(row, props.requirements, props.processName, currentStyleName.value)
  if (!fields) {
    error.value = '该样式还没有加入菲林档案，请先在菲林档案中关联后再绑定'
    return
  }
  emit('change', fields)
}

function clearSelection() {
  const requirements = parseRequirements()
  delete requirements.styles
  emit('change', {
    ...clearChainFields(currentStyleName.value, props.processName),
    printRequirements: JSON.stringify(requirements),
  })
}

onMounted(() => {
  if (!props.disabled) void search('')
})
watch(
  () => props.disabled,
  (disabled) => {
    if (!disabled && !options.value.length) void search('')
  }
)
</script>

<style scoped>
.chain-option {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.chain-part {
  overflow: hidden;
  text-overflow: ellipsis;
}
.chain-part.is-muted {
  color: var(--el-color-warning);
}
.chain-sep {
  color: var(--el-text-color-placeholder);
}
.chain-hint {
  margin-top: 4px;
}
.chain-legacy {
  color: var(--el-text-color-secondary);
}
.chain-error {
  color: var(--el-color-danger);
}
.chain-empty {
  padding: 8px 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  text-align: center;
}
</style>
