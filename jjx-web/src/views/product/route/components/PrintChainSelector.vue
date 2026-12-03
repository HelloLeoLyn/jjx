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
    <small v-if="error" class="chain-error">{{ error }}</small>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
import { StyleStatusEnum } from '@/enums/product/film'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'

interface ChainRow {
  styleId: number
  styleNo: string
  name?: string | null
  colorNo?: string | null
  inkNo?: string | null
  printSide?: string | null
  finish?: string | null
  mesh?: number | null
  status?: string | null
  filmId?: number | null
  filmNo?: string | null
  filmName?: string | null
  designFileId?: number | null
  plateId?: number | null
  plateNo?: string | null
  plateStatus?: string | null
  plateUsable?: boolean | null
}

const props = defineProps<{
  filmId?: number | null
  filmStyleJson?: string | null
  requirements?: string | null
  plateId?: number | null
  plateNo?: string | null
  productId?: number | null
  disabled?: boolean
  legacyLabel?: string
}>()
const emit = defineEmits<{ change: [patch: any] }>()

const options = ref<ChainRow[]>([])
const loading = ref(false)
const error = ref('')
let searchToken = 0


const snapshot = computed<any>(() => parse(props.filmStyleJson))
const styles = computed<ChainRow[]>(() => {
  const list = snapshot.value?.styles
  return Array.isArray(list) ? list : []
})
const styleCount = computed(() => styles.value.length)
const multiStyle = computed(() => styles.value.length > 1)
const currentKey = computed(() =>
  props.filmId && styles.value.length
    ? `current:${props.filmId}:${styles.value[0]?.styleId ?? 0}:${props.plateId ?? 0}`
    : ''
)
const currentLabel = computed(() => {
  if (!props.filmId || !styles.value.length) return ''
  const plate =
    props.plateNo || (props.plateId ? `网版#${props.plateId}` : '未选建议网版')
  return `${plate} / ${snapshot.value?.filmNo || `档案#${props.filmId}`} / ${styleText(styles.value[0])}`
})
const modelKey = computed(() => currentKey.value)

function parse(raw: any) {
  if (!raw) return null
  try {
    return typeof raw === 'string' ? JSON.parse(raw) : raw
  } catch {
    return null
  }
}
function parseRequirements(): any {
  const parsed = parse(props.requirements)
  return parsed && typeof parsed === 'object' ? parsed : {}
}
function keyOf(row: ChainRow) {
  return `chain:${row.filmId ?? 0}:${row.styleId}:${row.plateId ?? 0}`
}
function styleText(row: ChainRow) {
  const parts = [row.styleNo, row.name || ''].filter(Boolean).join(' ')
  const extra: string[] = []
  if (row.colorNo) extra.push(String(row.colorNo))
  if (row.mesh) extra.push(`${row.mesh}目`)
  if (row.status === StyleStatusEnum.DRAFT.value) extra.push('草稿')
  return extra.length ? `${parts} · ${extra.join(' · ')}` : parts
}
function plateText(row: ChainRow) {
  if (!row.plateId) return '未晒版'
  const pending =
    row.plateStatus && row.plateStatus !== ScreenPlateStatusEnum.RELEASED.value
      ? `（${ScreenPlateStatusEnum.getLabel(row.plateStatus)}）`
      : ''
  return `${row.plateNo || `网版#${row.plateId}`}${pending}`
}
function labelOf(row: ChainRow) {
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

function apply(row: ChainRow) {
  if (!row.filmId) {
    error.value = '该样式还没有加入菲林档案，请先在菲林档案中关联后再绑定'
    return
  }
  const style = {
    styleId: row.styleId,
    styleNo: row.styleNo,
    name: row.name ?? null,
    colorNo: row.colorNo ?? null,
    inkColor: row.colorNo ?? '',
    printSide: row.printSide ?? null,
    finish: row.finish ?? null,
    mesh: row.mesh ?? null,
  }
  const binding = {
    model: 'FILM',
    filmId: row.filmId,
    filmNo: row.filmNo ?? null,
    filmName: row.filmName ?? null,
    designFileId: row.designFileId ?? null,
    styles: [style],
  }
  const requirements = parseRequirements()
  requirements.styles = [{ styleId: row.styleId, styleNo: row.styleNo, inkColor: row.colorNo ?? '' }]
  // 目数默认取样式推荐目数，可改；已有上下限时不覆盖。
  if (row.mesh && requirements.meshMin == null && requirements.meshMax == null) {
    requirements.meshMin = row.mesh
    requirements.meshMax = row.mesh
  }
  emit('change', {
    filmId: row.filmId,
    filmStyleJson: JSON.stringify(binding),
    printRequirements: JSON.stringify(requirements),
    defaultPlateId: row.plateId ?? null,
    defaultPlateNo: row.plateNo ?? '',
    defaultFrameNo: '',
    // 选了新链即脱离旧图案版本身份，避免旧字段回显。
    artworkVersionId: null,
    artworkNo: '',
    artworkName: '',
    artworkVersionNo: '',
  })
}

function clearSelection() {
  const requirements = parseRequirements()
  delete requirements.styles
  emit('change', {
    filmId: null,
    filmStyleJson: null,
    printRequirements: JSON.stringify(requirements),
    defaultPlateId: null,
    defaultPlateNo: '',
    defaultFrameNo: '',
    artworkVersionId: null,
    artworkNo: '',
    artworkName: '',
    artworkVersionNo: '',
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
