<template>
  <div class="engineering-style-selector">
  <EditableSearchSelect
    :model-value="selectedKey"
    :display-value="displayValue"
    :options="options"
    option-key="selectionKey"
    :label-of="labelOf"
    :loading="search.loading.value"
    :loading-more="search.loadingMore.value"
    :failed="search.failed.value"
    :total="search.total.value"
    :min-width="580"
    size="small"
    :placeholder="linking ? '只搜索当前菲林版本和样式的可用网版' : '搜索样式、色号、网版或菲林'"
    clearable
    @search="search.search"
    @select="select"
    @clear="clearSelection"
    @load-more="search.loadMore"
  >
    <template #option="{ item }">
      <div class="style-heading">
        <strong>{{ item.styleName || item.styleNo }}</strong
        ><span>{{ item.inkColor || '色号未记录' }}</span>
      </div>
      <div class="style-source">
        菲林：{{ item.artworkNo }}<template v-if="item.name"> / {{ item.name }}</template> /
        {{ item.versionNo }} · {{ ArtworkVersionStatusEnum.getLabel(item.versionStatus || '') }}
      </div>
      <div class="style-source">网版：{{ item.plateNo || '待关联网版' }} · 网框：{{ item.frameNo }}</div>
      <div class="style-source">默认油墨：{{ item.inkNo || '未填写' }}</div>
      <span v-if="item.plateId && item.availability !== true" class="unavailable">当前不可用</span>
    </template>
    <template #footer>
      <div v-if="search.failed.value" class="style-source">
        查询失败，<el-button link type="primary" size="small" @click="search.retry()"
          >重试</el-button
        >
      </div>
    </template>
  </EditableSearchSelect>
    <div v-if="styles.length === 1" class="style-source">
      <span v-if="!plateId">已选菲林样式，待关联网版。</span>
      <el-button v-if="!linking" link type="primary" size="small" @click="linkPlate">{{ plateId ? '更换网版' : '关联网版' }}</el-button>
      <el-button v-else link size="small" @click="cancelLink">取消关联网版</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ArtworkVersionStatusEnum } from '@/enums/product/film'
import { ElMessage } from 'element-plus'
import EditableSearchSelect from './EditableSearchSelect.vue'
import { usePrintResourceSearch } from './usePrintResourceSearch'
import type { PrintSearchRow } from '@/api/engineering/printingSearch'

const props = defineProps<{
  plateId?: number | null
  plateNo?: string
  artworkName?: string | null
  versionNo?: string | null
  requirements?: string | null
}>()
const emit = defineEmits<{ select: [item: PrintSearchRow]; clear: [] }>()
const linking = ref(false)
const search = usePrintResourceSearch({ scene: 'STYLE', filters: () => linking.value && styles.value.length === 1
  ? { boundVersionId: styles.value[0].versionId, boundStyleNo: styles.value[0].styleNo } : {} })
const keyOf = (item: PrintSearchRow) => `${item.plateId || 'film'}:${item.versionId}:${item.styleNo}`
const options = computed(() =>
  search.items.value.map((item) => ({ ...item, selectionKey: keyOf(item) }))
)
const styles = computed(() => {
  try {
    return JSON.parse(props.requirements || '{}').styles || []
  } catch {
    return []
  }
})
const selectedKey = computed(() =>
  styles.value.length === 1
    ? `${props.plateId || 'film'}:${styles.value[0].versionId}:${styles.value[0].styleNo}`
    : null
)
const displayValue = computed(() =>
  (props.plateId || styles.value.length === 1)
    ? selectionLabel(
        props.plateNo || (props.plateId ? `网版 #${props.plateId}` : '待关联网版'),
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
  selectionLabel(item.plateNo || (item.plateId ? `网版 #${item.plateId}` : '待关联网版'), item.name, item.versionNo, item.styleNo)
function select(item: PrintSearchRow) {
  const engineeringStatuses: string[] = [ArtworkVersionStatusEnum.DRAFT.value, ArtworkVersionStatusEnum.REVIEW.value,
    ArtworkVersionStatusEnum.APPROVED.value, ArtworkVersionStatusEnum.RELEASED.value]
  if (!item.versionId || !item.styleNo || (item.plateId ? item.availability !== true : !engineeringStatuses.includes(item.versionStatus || ''))) {
    ElMessage.warning('请选择未停用的菲林样式，或已放行且资料可用的网版样式')
    return
  }
  const old = styles.value[0]
  if (linking.value && (!item.plateId || item.versionId !== old?.versionId || item.styleNo !== old?.styleNo)) {
    ElMessage.warning('只能关联当前菲林版本和样式的可用网版')
    return
  }
  linking.value = false
  search.reset()
  emit('select', item)
}
function linkPlate() {
  linking.value = true
  search.search(styles.value[0].styleNo)
}
function cancelLink() { linking.value = false; search.reset() }
function clearSelection() { cancelLink(); emit('clear') }
watch(() => props.requirements, cancelLink)
</script>

<style scoped>
.engineering-style-selector { width: 100%; min-width: 0; }
.style-heading {
  display: flex;
  justify-content: space-between;
  gap: 16px;
}
.style-source {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 4px;
}
.unavailable {
  color: var(--el-color-warning);
  font-size: 12px;
}
</style>
