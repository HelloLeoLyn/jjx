<template>
  <AppDialog
    v-model="dialogVisible"
    title="选择消耗需求（同一色号）"
    width="min(1000px, 96vw)"
    :close-on-click-modal="false"
  >
    <el-alert
      title="勾选同一色号的消耗需求行，按可调配余量汇总建议克数；提交后只生成一张调配单/一次入库。"
      type="info"
      :closable="false"
    />
    <div class="picker-search">
      <el-input v-model="searchKeyword" placeholder="按色号 / 需求单号过滤" clearable />
    </div>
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
    <div v-loading="loading" class="picker-groups">
      <section
        v-for="group in groups"
        :key="group.colorNo"
        class="picker-group"
        :data-color="group.colorNo"
      >
        <div class="picker-group-header">
          <el-button
            link
            class="picker-group-toggle"
            :aria-label="isExpanded(group.colorNo) ? '折叠该色号组' : '展开该色号组'"
            @click="toggleExpanded(group.colorNo)"
          >
            {{ isExpanded(group.colorNo) ? '▾' : '▸' }}
          </el-button>
          <el-checkbox
            class="picker-group-check"
            :model-value="group.allSelected"
            :indeterminate="group.indeterminate"
            :disabled="group.disabled"
            @change="toggleGroup(group)"
            @click.stop
          />
          <el-tag type="info" effect="plain">{{ group.colorNo }}</el-tag>
          <span class="picker-group-count">{{ group.rows.length }} 行</span>
          <span class="picker-group-total">可调配余量合计 {{ group.totalGrams.toFixed(3) }} g</span>
        </div>
        <el-table
          v-if="isExpanded(group.colorNo)"
          :data="group.rows"
          row-key="lineId"
          class="picker-group-table"
        >
          <el-table-column width="46" align="center">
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
          <el-table-column prop="demandGrams" label="需求(g)" width="110" />
          <el-table-column prop="postedGrams" label="已领用(g)" width="110" />
          <el-table-column prop="plannedGrams" label="已调配待领用(g)" width="130" />
          <el-table-column prop="mixableGrams" label="可调配余量(g)" width="130" />
        </el-table>
      </section>
      <p v-if="!groups.length" class="picker-empty">暂无匹配的消耗需求行</p>
    </div>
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
 * 共用消耗需求选择器（dev-20261213-022；dev-20261216-012 按色号分组/折叠 + 搜索）。
 * 候选只来自 inkDemandApi.openLines(colorNo?)；只能选同一色号，异色行置灰，混入异色行自动剔除并只提示一次；
 * 已调配待领用占满（可调配余量<=0）的行置灰不可勾选，组选/全选也会跳过。
 * 分组按色号（归一化大写）聚合；组头勾选三态、可折叠，搜索只过滤展示、不改已选集合。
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

interface InkColorGroup {
  colorNo: string
  rows: InkOpenLine[]
  totalGrams: number
  selectedCount: number
  selectableCount: number
  allSelected: boolean
  indeterminate: boolean
  disabled: boolean
}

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
const searchKeyword = ref('')
const expandedColors = ref<string[]>([])
let generation = 0

const MAX_LINES = 100
const normalize = (value: unknown) =>
  String(value ?? '')
    .trim()
    .toUpperCase()

const selectedRows = computed(() =>
  rows.value.filter((row) => selectedIds.value.includes(row.lineId))
)
const suggestedGrams = computed(() =>
  Number(
    selectedRows.value.reduce((sum, row) => sum + Number(row.mixableGrams || 0), 0).toFixed(3)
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
/** 搜索只过滤展示行，不改 selectedIds；已选但被过滤掉的行仍计入汇总与确认输出。 */
const filteredRows = computed(() => {
  const keyword = normalize(searchKeyword.value)
  if (!keyword) return rows.value
  return rows.value.filter(
    (row) => normalize(row.colorNo).includes(keyword) || normalize(row.demandNo).includes(keyword)
  )
})
const groups = computed<InkColorGroup[]>(() => {
  const colors = new Map<string, InkOpenLine[]>()
  for (const row of filteredRows.value) {
    const color = normalize(row.colorNo)
    const list = colors.get(color)
    if (list) list.push(row)
    else colors.set(color, [row])
  }
  return [...colors.entries()].map(([colorNo, groupRows]) => {
    const selectableRows = groupRows.filter(canPick)
    const selectedCount = groupRows.filter((row) => selectedIds.value.includes(row.lineId)).length
    const allSelectedInGroup =
      selectableRows.length > 0 &&
      selectableRows.every((row) => selectedIds.value.includes(row.lineId))
    return {
      colorNo,
      rows: groupRows,
      // 组头合计只算可调配余量（可调配<=0 的行贡献 0）。
      totalGrams: Number(
        groupRows.reduce((sum, row) => sum + Number(row.mixableGrams || 0), 0).toFixed(3)
      ),
      selectedCount,
      selectableCount: selectableRows.length,
      allSelected: allSelectedInGroup,
      indeterminate: selectedCount > 0 && !allSelectedInGroup,
      disabled:
        props.single ||
        selectableRows.length === 0 ||
        (!!lockedColor.value && lockedColor.value !== colorNo),
    }
  })
})

function isSelected(row: InkOpenLine) {
  return selectedIds.value.includes(row.lineId)
}
/** 可调配余量<=0（已调配待领用已占满或已领满）的行不可再参与合并调墨。 */
function canPick(row: InkOpenLine) {
  return Number(row.mixableGrams || 0) > 0
}
/** 异色行置灰：一旦锁定色号（或由父级传入色号），其它色号不可勾选；无可调配余量的行恒不可选。 */
function isDisabled(row: InkOpenLine) {
  if (!canPick(row)) return true
  // 单选模式允许直接改选任意色号的一行，不受已选色号限制。
  if (props.single) return false
  return !!lockedColor.value && normalize(row.colorNo) !== normalize(lockedColor.value)
}
function isExpanded(colorNo: string) {
  return expandedColors.value.includes(colorNo)
}
/** 折叠状态按色号记录；父级传入色号时只展开该组，其余默认折叠。 */
function resetExpanded() {
  const colors = [...new Set(rows.value.map((row) => normalize(row.colorNo)))]
  const color = normalize(props.colorNo)
  expandedColors.value = color ? colors.filter((item) => item === color) : colors
}
function toggleExpanded(colorNo: string) {
  if (isExpanded(colorNo)) {
    expandedColors.value = expandedColors.value.filter((item) => item !== colorNo)
  } else {
    expandedColors.value = [...expandedColors.value, colorNo]
  }
}
/** 勾选集合的唯一归一入口：剔除异色号行与重复行，只提示一次。 */
function applySelection(candidates: InkOpenLine[]) {
  const known = new Map(rows.value.map((row) => [row.lineId, row]))
  const color = normalize(lockedColor.value || candidates[0]?.colorNo || props.colorNo)
  const kept: InkOpenLine[] = []
  let dropped = 0
  for (const row of candidates) {
    if (!known.has(row.lineId) || !canPick(row)) continue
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
/** 组头三态复选框：勾组=选该组全部行并锁定色号；取消=移除该组全部行，撤到 0 自动解锁。 */
function toggleGroup(group: InkColorGroup) {
  if (props.single || loading.value || group.disabled) return
  if (group.allSelected) {
    applySelection(selectedRows.value.filter((row) => normalize(row.colorNo) !== group.colorNo))
    return
  }
  lockedColor.value = group.colorNo
  // 组选跳过可调配余量<=0 的行，只把可调配行加入已选集合。
  applySelection([...selectedRows.value, ...group.rows.filter(canPick)])
}
/** 兼容旧表头全选语义：只选当前锁定色号（未锁定时取第一行色号）。 */
function toggleAll() {
  if (props.single || loading.value) return
  const color = normalize(lockedColor.value || rows.value[0]?.colorNo)
  if (!color) return
  const same = rows.value.filter((row) => normalize(row.colorNo) === color && canPick(row))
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
    const kept = selectedRows.value.filter(
      (row) => rows.value.some((item) => item.lineId === row.lineId) && canPick(row)
    )
    selectedIds.value = kept.map((row) => row.lineId)
    lockedColor.value = kept.length ? normalize(kept[0].colorNo) : normalize(props.colorNo)
    resetExpanded()
  } catch {
    if (current !== generation) return
    rows.value = []
    selectedIds.value = []
    expandedColors.value = []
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
    searchKeyword.value = ''
    expandedColors.value = []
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
    searchKeyword.value = ''
    expandedColors.value = []
    void load()
  }
)
</script>
<style scoped>
.picker-search {
  margin: 12px 0 0;
}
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
.picker-groups {
  max-height: 420px;
  overflow-y: auto;
}
.picker-group {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  margin-bottom: 8px;
}
.picker-group-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  background: var(--el-fill-color-lighter);
}
.picker-group-toggle {
  padding: 0;
}
.picker-group-count,
.picker-group-total {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.picker-empty {
  color: var(--el-text-color-secondary);
  text-align: center;
  margin: 24px 0;
}
.picker-summary {
  margin: 12px 0 0;
}
</style>
