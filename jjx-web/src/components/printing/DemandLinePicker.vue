<template>
  <AppDialog
    v-model="dialogVisible"
    title="选择消耗需求（同一色号）"
    width="min(1000px, 96vw)"
    :close-on-click-modal="false"
  >
    <el-alert
      title="勾选同一色号的消耗需求行，按未领用量汇总建议克数；提交后只生成一张调配单/一次入库。"
      type="info"
      :closable="false"
    />
    <div class="picker-toolbar">
      <span class="picker-color">
        当前色号：
        <el-tag v-if="lockedColor" type="info" effect="plain">{{ lockedColor }}</el-tag>
        <span v-else class="picker-color-empty">
          未锁定（勾选任意一行后自动锁定，异色号行不可选）
        </span>
      </span>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </div>
    <el-alert v-if="notice" :title="notice" type="error" :closable="false" class="picker-notice" />
    <el-table v-loading="loading" :data="rows" row-key="lineId" height="360">
      <el-table-column width="46" align="center">
        <template #header>
          <el-checkbox
            :model-value="allSelected"
            :indeterminate="someSelected"
            :disabled="single || !rows.length"
            @change="toggleAll"
          />
        </template>
        <template #default="{ row }">
          <el-checkbox
            :model-value="isSelected(row)"
            :disabled="isDisabled(row)"
            @change="toggle(row)"
          />
        </template>
      </el-table-column>
      <el-table-column prop="demandNo" label="需求单" min-width="170" />
      <el-table-column label="来源" min-width="150">
        <template #default="{ row }">
          {{ InkDemandSourceEnum.getLabel(row.sourceType) }} {{ row.sourceNo || '-' }}
        </template>
      </el-table-column>
      <el-table-column prop="colorNo" label="色号" width="110" />
      <el-table-column prop="demandGrams" label="需求(g)" width="110" />
      <el-table-column prop="postedGrams" label="已领用(g)" width="110" />
      <el-table-column prop="remainingGrams" label="未领用(g)" width="110" />
    </el-table>
    <p class="picker-summary">
      已选 {{ selectedRows.length }} 行，建议 {{ suggestedText }} g；{{
        single ? '单选模式，只能选择一行。' : '只能合并同一色号的消耗需求。'
      }}
    </p>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :disabled="!selectedRows.length" @click="confirm">
        确定选择
      </el-button>
    </template>
  </AppDialog>
</template>
<script setup lang="ts">
/**
 * 共用消耗需求选择器（dev-20261213-022）。
 * 候选只来自 inkDemandApi.openLines(colorNo?)；只能选同一色号，异色行置灰，混入异色行自动剔除并只提示一次。
 * 输出 { colorNo, lineIds, suggestedGrams, lines }：需求页用它跳转合并调墨，调配页用它回填色号并走 mixCreate。
 */
import { computed, ref, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import {
  inkDemandApi,
  type DemandLineSelection,
  type InkOpenLine,
} from '@/api/engineering/inkDemand'
import { InkDemandSourceEnum } from '@/enums/product/inkDemand'

defineOptions({ name: 'DemandLinePicker' })

const props = withDefaults(
  defineProps<{ modelValue: boolean; colorNo?: string; single?: boolean }>(),
  { colorNo: '', single: false }
)
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'confirm', value: DemandLineSelection): void
}>()

const dialogVisible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})
const rows = ref<InkOpenLine[]>([])
const selectedIds = ref<number[]>([])
const lockedColor = ref('')
const notice = ref('')
const loading = ref(false)
let generation = 0

const MAX_LINES = 100
const normalize = (value: unknown) => String(value ?? '').trim().toUpperCase()

const selectedRows = computed(() =>
  rows.value.filter((row) => selectedIds.value.includes(row.lineId))
)
const suggestedGrams = computed(() =>
  Number(
    selectedRows.value
      .reduce((sum, row) => sum + Number(row.remainingGrams || 0), 0)
      .toFixed(3)
  )
)
const suggestedText = computed(() => suggestedGrams.value.toFixed(3))
const sameColorRows = computed(() => {
  const color = lockedColor.value || normalize(rows.value[0]?.colorNo)
  return color ? rows.value.filter((row) => normalize(row.colorNo) === color) : []
})
const allSelected = computed(
  () =>
    sameColorRows.value.length > 0 &&
    sameColorRows.value.every((row) => selectedIds.value.includes(row.lineId))
)
const someSelected = computed(() => !allSelected.value && selectedRows.value.length > 0)

function isSelected(row: InkOpenLine) {
  return selectedIds.value.includes(row.lineId)
}
/** 异色行置灰：一旦锁定色号（或由父级传入色号），其它色号不可勾选。 */
function isDisabled(row: InkOpenLine) {
  // 单选模式允许直接改选任意色号的一行，不受已选色号限制。
  if (props.single) return false
  return !!lockedColor.value && normalize(row.colorNo) !== normalize(lockedColor.value)
}
/** 勾选集合的唯一归一入口：剔除异色号行与重复行，只提示一次。 */
function applySelection(candidates: InkOpenLine[]) {
  const known = new Map(rows.value.map((row) => [row.lineId, row]))
  const color = normalize(lockedColor.value || candidates[0]?.colorNo || props.colorNo)
  const kept: InkOpenLine[] = []
  let dropped = 0
  for (const row of candidates) {
    if (!known.has(row.lineId)) continue
    if (color && normalize(row.colorNo) !== color) {
      dropped++
      continue
    }
    if (!kept.some((item) => item.lineId === row.lineId)) kept.push(row)
  }
  selectedIds.value = kept.slice(0, MAX_LINES).map((row) => row.lineId)
  lockedColor.value = kept.length ? normalize(kept[0].colorNo) : normalize(props.colorNo)
  notice.value = dropped ? `已自动剔除 ${dropped} 行异色号需求：只能合并同一色号（${color}）` : ''
}
function toggle(row: InkOpenLine) {
  if (loading.value || isDisabled(row)) return
  const next = isSelected(row)
    ? selectedRows.value.filter((item) => item.lineId !== row.lineId)
    : [...selectedRows.value, row]
  if (props.single) {
    const picked = next.length ? [next[next.length - 1]] : []
    selectedIds.value = picked.map((item) => item.lineId)
    lockedColor.value = picked.length ? normalize(picked[0].colorNo) : normalize(props.colorNo)
    notice.value = ''
    return
  }
  applySelection(next)
}
/** 表头全选只选当前色号；未锁定色号时以第一行的色号作为当前色号。 */
function toggleAll() {
  if (props.single || loading.value) return
  const color = normalize(lockedColor.value || rows.value[0]?.colorNo)
  if (!color) return
  const same = rows.value.filter((row) => normalize(row.colorNo) === color)
  if (same.length && same.every((row) => isSelected(row))) {
    applySelection(selectedRows.value.filter((row) => normalize(row.colorNo) !== color))
    return
  }
  lockedColor.value = color
  applySelection(same)
}
async function load() {
  const current = ++generation
  loading.value = true
  notice.value = ''
  try {
    const color = normalize(props.colorNo) || normalize(lockedColor.value)
    const result = await inkDemandApi.openLines(color || undefined)
    if (current !== generation) return
    rows.value = result.data || []
    const kept = selectedRows.value.filter((row) =>
      rows.value.some((item) => item.lineId === row.lineId)
    )
    selectedIds.value = kept.map((row) => row.lineId)
    lockedColor.value = kept.length
      ? normalize(kept[0].colorNo)
      : normalize(props.colorNo)
  } catch {
    if (current !== generation) return
    rows.value = []
    selectedIds.value = []
    // 全局响应拦截器已提示一次；弹窗内不再重复报错。
  } finally {
    if (current === generation) loading.value = false
  }
}
function confirm() {
  if (!selectedRows.value.length) {
    notice.value = '请至少勾选一行消耗需求'
    return
  }
  const lines = selectedRows.value.map((row) => ({ ...row }))
  const payload: DemandLineSelection = {
    colorNo: lines[0].colorNo,
    lineIds: lines.map((row) => row.lineId),
    suggestedGrams: suggestedGrams.value,
    lines,
  }
  dialogVisible.value = false
  emit('confirm', payload)
}

watch(
  () => props.modelValue,
  (visible) => {
    generation++
    if (!visible) return
    selectedIds.value = []
    lockedColor.value = normalize(props.colorNo)
    notice.value = ''
    void load()
  },
  { immediate: true }
)
watch(
  () => props.colorNo,
  () => {
    if (!props.modelValue) return
    selectedIds.value = []
    lockedColor.value = normalize(props.colorNo)
    void load()
  }
)
</script>
<style scoped>
.picker-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 12px 0;
}
.picker-color-empty {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.picker-notice {
  margin-bottom: 12px;
}
.picker-summary {
  margin: 12px 0 0;
}
</style>
