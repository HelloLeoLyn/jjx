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
      placeholder="搜索样式号 / 名称 / 色号"
      style="width: 100%"
      @change="choose"
      @visible-change="onVisible"
    >
      <el-option v-if="currentKey" :value="currentKey" :label="currentLabel" />
      <el-option v-for="row in options" :key="keyOf(row)" :value="keyOf(row)" :label="labelOf(row)">
        <div class="chain-option">
          <span class="chain-part">{{ styleText(row) }}</span>
          <el-tag v-if="row.filmId" size="small" type="info" effect="plain">{{
            row.filmNo || `档案#${row.filmId}`
          }}</el-tag>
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
    <div v-else-if="frozenVersionNo" class="chain-frozen">
      <el-tag size="small" type="success" effect="plain"
        >已冻结菲林版本 V{{ frozenVersionNo }}</el-tag
      >
    </div>
    <div v-else-if="selectedVersionNo" class="chain-frozen">
      <el-tag size="small" type="info" effect="plain">该行生效版本 V{{ selectedVersionNo }}</el-tag>
    </div>
    <small v-else-if="hasStyle" class="chain-hint-text">
      提交/审批时按样式自动冻结当前已发布菲林版本；网版由齐套/开工按冻结版本+样式自动匹配，非提交必填
    </small>
    <small v-else-if="legacyLabel" class="chain-legacy">历史绑定：{{ legacyLabel }}</small>
    <small v-if="!hasStyle && draftStyleNo" class="chain-legacy"
      >草稿样式 {{ draftStyleNo }}，提交前请选择正式菲林样式</small
    >
    <small v-if="error" class="chain-error">{{ error }}</small>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
import { StyleStatusEnum } from '@/enums/product/film'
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
  productId?: number | null
  disabled?: boolean
  legacyLabel?: string
  /** 提交/审批后冻结的菲林版本（草稿为空）。 */
  filmVersionId?: number | null
  filmVersionNo?: number | null
}>()
const emit = defineEmits<{ change: [patch: any] }>()

const options = ref<PrintChainRow[]>([])
const loading = ref(false)
const error = ref('')
const selectedVersionNo = ref(0)
let searchToken = 0

const snapshot = computed<any>(() => parseChainSnapshot(props.filmStyleJson))
const styles = computed<any[]>(() => snapshotStyles(props.filmStyleJson))
const styleCount = computed(() => styles.value.length)
const multiStyle = computed(() => styles.value.length > 1)
const hasStyle = computed(() => styles.value.length === 1)
const draftStyleNo = computed(() =>
  snapshot.value?.model === 'ROUTE_DRAFT' ? String(styles.value[0]?.styleNo || '') : ''
)
/** 当前已绑样式名，用于判断印序是否仍等于上一次自动带出的名字。 */
const currentStyleName = computed(() => {
  const style = styles.value[0]
  return style ? String(style.name || '').trim() || String(style.styleNo || '').trim() : ''
})
const currentStyleId = computed(() => (hasStyle.value ? Number(styles.value[0]?.styleId) || 0 : 0))
const currentKey = computed(() => (currentStyleId.value > 0 ? `style:${currentStyleId.value}` : ''))
const currentLabel = computed(() =>
  hasStyle.value ? styleText(styles.value[0] as PrintChainRow) : ''
)
const modelKey = computed(() => currentKey.value)
const frozenVersionNo = computed(() => {
  const versionNo = Number(props.filmVersionNo) || 0
  if (versionNo > 0) return versionNo
  // 004 冻结在 FILM 快照里，历史 FILM 快照没有 versionId，不显示伪造版本。
  const snapshotNo = Number(snapshot.value?.versionNo) || 0
  const snapshotId = Number(snapshot.value?.versionId) || 0
  return snapshotId > 0 && snapshotNo > 0 ? snapshotNo : 0
})

function parseRequirements(): any {
  try {
    const parsed = props.requirements ? JSON.parse(props.requirements) : {}
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch {
    return {}
  }
}
function keyOf(row: PrintChainRow) {
  return `style:${row.styleId}`
}
function styleText(row: PrintChainRow) {
  const parts = [row.styleNo, row.name || ''].filter(Boolean).join(' ')
  const extra: string[] = []
  if (row.colorNo) extra.push(String(row.colorNo))
  if (row.mesh) extra.push(`${row.mesh}目`)
  if (row.effectiveVersionNo) extra.push(`V${row.effectiveVersionNo}`)
  if (row.status === StyleStatusEnum.DRAFT.value) extra.push('草稿')
  return extra.length ? `${parts} · ${extra.join(' · ')}` : parts
}
function labelOf(row: PrintChainRow) {
  return styleText(row)
}

async function search(keyword = '') {
  if (props.disabled) return
  const token = ++searchToken
  loading.value = true
  error.value = ''
  try {
    const response: any = await filmModelApi.routeFilmStyles({
      productId: props.productId ?? undefined,
      keyword: keyword.trim() || undefined,
      pageNum: 1,
      pageSize: 30,
    })
    if (token === searchToken) options.value = response?.data?.records || []
  } catch (reason: any) {
    if (token === searchToken) error.value = reason?.message || '样式查询失败'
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
  selectedVersionNo.value = Number(row.effectiveVersionNo) || 0
  const fields = buildChainFields(row, props.requirements, props.processName, currentStyleName.value)
  if (!fields) {
    error.value = '该样式缺少样式ID，请刷新后重试'
    return
  }
  error.value = ''
  emit('change', fields)
}

function clearSelection() {
  selectedVersionNo.value = 0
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
.chain-hint {
  margin-top: 4px;
}
.chain-frozen {
  margin-top: 4px;
}
.chain-hint-text {
  display: block;
  margin-top: 4px;
  color: var(--el-text-color-secondary);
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
