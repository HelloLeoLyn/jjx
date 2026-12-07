<template>
  <el-drawer
    :model-value="modelValue"
    title="菲林片完整履历"
    size="min(760px, 96vw)"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
    @open="load"
  >
    <div v-loading="loading">
      <el-alert v-if="error" :title="error" type="error" :closable="false" />
      <template v-if="data">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="片号">{{ data.copyNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{
            statuses.getLabel(data.status)
          }}</el-descriptions-item>
          <el-descriptions-item label="出片申请">{{
            data.request?.requestNo || (data.parentCopyId ? '由母片拆出' : '历史未关联')
          }}</el-descriptions-item>
          <el-descriptions-item label="存放位置">{{ data.location || '-' }}</el-descriptions-item>
          <el-descriptions-item label="尺寸">{{ data.size || '-' }}</el-descriptions-item>
          <el-descriptions-item label="材质">{{ data.material || '-' }}</el-descriptions-item>
          <el-descriptions-item label="厚度(mm)">{{ data.thicknessMm ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="母片"
            ><el-button
              v-if="data.parent?.copyId"
              link
              type="primary"
              @click="emit('navigate', Number(data.parent.copyId))"
              >{{ data.parent.copyNo }}</el-button
            ><span v-else>-</span></el-descriptions-item
          >
          <el-descriptions-item label="回片时间">{{
            data.receivedTime || '-'
          }}</el-descriptions-item>
        </el-descriptions>
        <el-alert
          v-if="data.legacySnapshotMissing"
          title="历史记录没有保存原内容快照；申请中的片回片时请核对档案。"
          type="warning"
          :closable="false"
          style="margin-top: 12px"
        />
        <template v-if="data.contentSnapshot">
          <p>
            本片内容：{{ snapshotFilmNo(data.contentSnapshot) }}
            <span v-if="data.contentSnapshot.model === 'FILM_VERSION'" class="version-identity">V{{ data.contentSnapshot.versionNo }}（版本快照）</span>
            <a
              v-if="snapshotDesignId(data.contentSnapshot)"
              :href="attachmentApi.downloadUrl(snapshotDesignId(data.contentSnapshot))"
              target="_blank"
              rel="noopener"
              >查看设计图</a
            >
          </p>
          <el-table :data="data.contentSnapshot.styles || []" size="small" border
            ><el-table-column prop="styleNo" label="样式号" /><el-table-column
              prop="name"
              label="名称" /><el-table-column prop="colorNo" label="色号"
          /></el-table>
        </template>
        <p v-if="data.children?.length">
          拆出的子片：<el-button
            v-for="child in data.children"
            :key="child.copyId"
            link
            type="primary"
            @click="emit('navigate', Number(child.copyId))"
            >{{ child.copyNo }}</el-button
          >
        </p>
        <h4>变化流水</h4>
        <el-empty
          v-if="!data.events?.length"
          description="旧记录未保存完整历史；后续变化将逐条留存"
        />
        <el-timeline v-else>
          <el-timeline-item
            v-for="event in data.events"
            :key="event.eventId"
            :timestamp="String(event.time || '')"
            placement="top"
          >
            <strong>{{ actions.getLabel(event.action) }}</strong>
            <p v-if="(event.beforeStatus || event.afterStatus) && event.beforeStatus !== event.afterStatus">
              {{ event.beforeStatus ? statuses.getLabel(event.beforeStatus) : '未建档' }} →
              {{ event.afterStatus ? statuses.getLabel(event.afterStatus) : '-' }}
            </p>
            <p>{{ event.reason }} · {{ event.operator || '-' }}</p>
            <template v-for="field in metadataFields" :key="field.key">
              <p v-if="event.snapshot?.after && (event.snapshot.before?.[field.key] ?? '') !== (event.snapshot.after[field.key] ?? '')">
                {{ field.label }}：{{ metadataText(event.snapshot.before?.[field.key]) }} → {{ metadataText(event.snapshot.after[field.key]) }}
              </p>
            </template>
          </el-timeline-item>
        </el-timeline>
      </template>
    </div>
  </el-drawer>
</template>
<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'
import { FilmCopyActionEnum as actions, FilmCopyStatusEnum as statuses } from '@/enums/product/film'
const props = defineProps<{ modelValue: boolean; copyId: number | null }>()
const metadataFields = [
  { key: 'location', label: '存放位置' }, { key: 'size', label: '尺寸' },
  { key: 'material', label: '材质' }, { key: 'thicknessMm', label: '厚度(mm)' },
]
function metadataText(value: unknown) { return value == null || value === '' ? '未填写' : String(value) }
/** 版本快照的来源在 sourceFilm 下，历史 FILM 快照在顶层；两者都只读展示。 */
function snapshotFilmNo(snapshot: any) { return snapshot?.sourceFilm?.filmNo || snapshot?.filmNo || '-' }
function snapshotDesignId(snapshot: any) { return snapshot?.sourceFilm?.designFileId || snapshot?.designFileId || data.value?.designFileId || null }
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'navigate', id: number): void
}>()
const data = ref<any>(null),
  loading = ref(false),
  error = ref('')
let serial = 0
async function load() {
  if (!props.copyId || !props.modelValue) return
  const current = ++serial
  data.value = null
  error.value = ''
  loading.value = true
  try {
    const result: any = await filmModelApi.copyTimeline(props.copyId)
    if (current === serial && props.modelValue) data.value = result?.data || null
  } catch (cause) {
    if (current === serial) error.value = cause instanceof Error ? cause.message : '履历加载失败'
  } finally {
    if (current === serial) loading.value = false
  }
}
watch(
  () => props.copyId,
  () => {
    if (props.modelValue) void load()
  }
)
watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) {
      serial++
      data.value = null
    }
  }
)
onBeforeUnmount(() => {
  serial++
})
</script>
<style scoped>
.version-identity { margin-left: 8px; color: var(--el-text-color-secondary); font-size: 12px; }
</style>
