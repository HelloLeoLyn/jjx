<template>
  <div class="print-chain-selector">
    <span v-if="hasStyle" class="chain-label">{{ currentLabel }}</span>
    <el-tag v-if="multiStyle" type="danger" size="small"
      >历史绑定含 {{ styles.length }} 个样式，请重新选择</el-tag
    >
    <small v-else-if="draftStyleNo">草稿样式 {{ draftStyleNo }} · 待关联正式色版</small>
    <small v-else-if="!hasStyle">{{
      legacyLabel ? `历史绑定：${legacyLabel}` : '手工录入 · 待关联色版'
    }}</small>
    <span v-if="frozenVersionNo" class="chain-version">已冻结 V{{ frozenVersionNo }}</span>
    <span v-else-if="effectiveVersionNo" class="chain-version"
      >生效 V{{ effectiveVersionNo }} · 提交时冻结</span
    >
    <el-button
      link
      type="primary"
      size="small"
      :disabled="disabled"
      @click="pickerVisible = true"
      >{{ hasStyle ? '更换' : '关联色版' }}</el-button
    >
    <el-button v-if="hasStyle && !disabled" link size="small" @click="clearSelection"
      >解除</el-button
    >
    <FilmStylePickerDialog
      v-model="pickerVisible"
      purpose="route"
      single
      :product-id="productId"
      :selected-ids="otherStyleIds"
      @pick="pick"
    />
  </div>
</template>
<script setup lang="ts">
import { computed, ref } from 'vue'
import FilmStylePickerDialog from '@/views/film-center/components/FilmStylePickerDialog.vue'
import { parseChainSnapshot, snapshotStyles, clearChainFields } from './printChain'
import type { FilmStyleLibraryRow } from '@/api/product/film'
const props = defineProps<{
  filmId?: number | null
  filmStyleJson?: string | null
  requirements?: string | null
  processName?: string | null
  productId?: number | null
  disabled?: boolean
  legacyLabel?: string
  filmVersionId?: number | null
  filmVersionNo?: number | null
  effectiveVersionNo?: number
  existingStyleIds?: number[]
}>()
const emit = defineEmits<{ change: [patch: any]; select: [style: FilmStyleLibraryRow] }>()
const pickerVisible = ref(false)
const snapshot = computed(() => parseChainSnapshot(props.filmStyleJson))
const styles = computed(() => snapshotStyles(props.filmStyleJson))
const multiStyle = computed(() => styles.value.length > 1)
const draftStyleNo = computed(() =>
  snapshot.value?.model === 'ROUTE_DRAFT' ? String(styles.value[0]?.styleNo || '') : ''
)
const hasStyle = computed(
  () => styles.value.length === 1 && snapshot.value?.model !== 'ROUTE_DRAFT'
)
const currentStyleId = computed(() => (hasStyle.value ? Number(styles.value[0]?.styleId) || 0 : 0))
const currentLabel = computed(() =>
  [styles.value[0]?.styleNo, styles.value[0]?.name].filter(Boolean).join(' ')
)
const otherStyleIds = computed(() =>
  (props.existingStyleIds || []).filter((id) => id !== currentStyleId.value)
)
const frozenVersionNo = computed(
  () =>
    Number(props.filmVersionNo) ||
    (Number(snapshot.value?.versionId) > 0 ? Number(snapshot.value?.versionNo) || 0 : 0)
)
function pick(rows: FilmStyleLibraryRow[]) {
  if (rows[0]) emit('select', rows[0])
}
function clearSelection() {
  let requirements: Record<string, unknown> = {}
  try {
    requirements = JSON.parse(props.requirements || '{}') || {}
  } catch {
    /* 保留表格里的手工资料，由保存继续校验。 */
  }
  delete requirements.styles
  emit('change', {
    ...clearChainFields(styles.value[0]?.name || styles.value[0]?.styleNo, props.processName),
    printRequirements: JSON.stringify(requirements),
  })
}
</script>
<style scoped>
.print-chain-selector {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 6px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
  line-height: 18px;
}
.chain-label {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.chain-version {
  color: var(--el-color-success);
}
</style>
