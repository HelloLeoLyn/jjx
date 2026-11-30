<template>
  <EditableSearchSelect
    :model-value="selectedKey" :display-value="displayValue" :options="options" option-key="selectionKey"
    :label-of="labelOf" :loading="search.loading.value" :loading-more="search.loadingMore.value"
    :failed="search.failed.value" :total="search.total.value" :min-width="580" size="small"
    placeholder="搜索样式、色号、网版或菲林" clearable
    @search="search.search" @select="select" @clear="emit('clear')" @load-more="search.loadMore"
  >
    <template #option="{ item }">
      <div class="style-heading"><strong>{{ item.styleName || item.styleNo }}</strong><span>{{ item.inkColor || '色号未记录' }}</span></div>
      <div class="style-source">菲林：{{ item.artworkNo }}<template v-if="item.name"> {{ item.name }}</template> / {{ item.versionNo }}</div>
      <div class="style-source">网版：{{ item.plateNo }} · 网框：{{ item.frameNo }}</div>
      <div class="style-source">默认油墨：{{ item.inkNo || '未填写' }}</div>
      <span v-if="item.availability !== true" class="unavailable">当前不可用</span>
    </template>
    <template #footer>
      <div v-if="search.failed.value" class="style-source">查询失败，<el-button link type="primary" size="small" @click="search.retry()">重试</el-button></div>
    </template>
  </EditableSearchSelect>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import EditableSearchSelect from './EditableSearchSelect.vue'
import { usePrintResourceSearch } from './usePrintResourceSearch'
import type { PrintSearchRow } from '@/api/engineering/printingSearch'

const props = defineProps<{ plateId?: number | null; plateNo?: string; artworkName?: string | null; versionNo?: string | null; requirements?: string | null }>()
const emit = defineEmits<{ select: [item: PrintSearchRow]; clear: [] }>()
const search = usePrintResourceSearch({ scene: 'STYLE' })
const keyOf = (item: PrintSearchRow) => `${item.plateId}:${item.versionId}:${item.styleNo}`
const options = computed(() => search.items.value.map(item => ({ ...item, selectionKey: keyOf(item) })))
const styles = computed(() => {
  try { return JSON.parse(props.requirements || '{}').styles || [] } catch { return [] }
})
const selectedKey = computed(() => props.plateId && styles.value.length === 1
  ? `${props.plateId}:${styles.value[0].versionId}:${styles.value[0].styleNo}` : null)
const displayValue = computed(() =>
  props.plateId
    ? selectionLabel(
        props.plateNo || `网版 #${props.plateId}`,
        props.artworkName,
        props.versionNo,
        styles.value.length === 1 ? styles.value[0].styleNo : styles.value.length ? `${styles.value.length} 个历史样式` : '未记录样式',
      )
    : ''
)
function selectionLabel(plateNo: string, artworkName?: string | null, versionNo?: string | null, styleNo?: string) {
  const film = [artworkName?.trim() || '菲林名称未记录', versionNo?.trim() || '版本未记录'].join(' ')
  return `${plateNo} / ${film} / ${styleNo || '未记录样式'}`
}
const labelOf = (item: PrintSearchRow) =>
  selectionLabel(item.plateNo || `网版 #${item.plateId}`, item.name, item.versionNo, item.styleNo)
function select(item: PrintSearchRow) {
  if (!item.plateId || !item.versionId || !item.styleNo || item.availability !== true) {
    ElMessage.warning('请选择已放行且关联资料可用的网版样式')
    return
  }
  emit('select', item)
}
</script>

<style scoped>
.style-heading { display: flex; justify-content: space-between; gap: 16px; }
.style-source { font-size: 12px; color: var(--el-text-color-secondary); margin-top: 4px; }
.unavailable { color: var(--el-color-warning); font-size: 12px; }
</style>
