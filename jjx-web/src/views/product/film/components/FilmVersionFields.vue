<template>
  <div class="film-version-fields">
    <el-form-item label="版本号" :required="!readOnly">
      <span v-if="readOnly || initial"
        >{{ draft.versionNo || 'V1' }}{{ initial ? '（初始草稿）' : '' }}</span
      >
      <el-input
        v-else
        v-model="draft.versionNo"
        aria-label="版本号"
        maxlength="32"
        :disabled="locked"
      />
    </el-form-item>
    <el-form-item label="图纸">
      <div class="drawing-fields">
        <div v-if="draft.drawingFileId" class="drawing-current">
          <span>{{ drawingFileName || `图纸 #${draft.drawingFileId}` }}</span>
          <el-button link type="primary" :loading="downloading" @click="download"
            >下载图纸</el-button
          >
          <el-button v-if="!readOnly" link type="danger" :disabled="locked" @click="emit('remove')"
            >移除图纸</el-button
          >
        </div>
        <span v-else-if="readOnly" class="muted">该版本尚无图纸</span>
        <AttachmentCenter
          v-if="!readOnly"
          drop-zone
          :key="draftId"
          ref="drawingCenter"
          variant="upload-only"
          source-type="print_artwork_version"
          default-document-type="FILM"
          :source-id="sourceId"
          :draft-id="draftId"
          :auto-bind="false"
          :locked="locked"
          :actions="['remove']"
          @uploaded="(payload) => emit('uploaded', payload)"
        />
      </div>
    </el-form-item>
    <el-form-item label="技术要求">
      <p v-if="readOnly" class="technical-text">{{ draft.technicalSpec || '未填写' }}</p>
      <el-input
        v-else
        v-model="draft.technicalSpec"
        :aria-label="initial ? '初始版本技术要求' : '版本技术要求'"
        type="textarea"
        :rows="3"
        maxlength="2000"
        :disabled="locked"
      />
    </el-form-item>
    <el-form-item label="版本样式" class="version-styles-field">
      <el-table v-if="readOnly" :data="styles" border style="width: 100%">
        <el-table-column prop="styleNo" label="样式编号" /><el-table-column
          prop="name"
          label="样式名称"
        /><el-table-column prop="inkColor" label="油墨色号" />
      </el-table>
      <VersionStylesEditor
        v-else
        :key="draftId"
        :model-value="styles"
        :film-name="filmName"
        @update:model-value="(value) => emit('update:styles', value)"
      />
    </el-form-item>
    <p v-if="initial" class="muted">
      保存时自动建立初始草稿版本，图纸一并保存；也可先建档，稍后补充图纸。
    </p>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AttachmentCenter from '@/components/attachment/AttachmentCenter.vue'
import VersionStylesEditor from '@/components/printing/VersionStylesEditor.vue'
import type { FilmStyle } from '@/components/printing/printStyles'
import { downloadFile } from '@/components/product/productFilePreviewUtils'
import { filmError } from '../composables/useFilmManagement'

const props = defineProps<{
  draft: { versionNo?: string; technicalSpec: string; drawingFileId?: number | null }
  styles: FilmStyle[]
  filmName?: string
  draftId: string
  sourceId?: number
  drawingFileName?: string | null
  initial?: boolean
  readOnly?: boolean
  locked?: boolean
}>()
const emit = defineEmits<{
  'update:styles': [value: FilmStyle[]]
  uploaded: [payload: { attachmentId: number }]
  remove: []
}>()
const drawingCenter = ref<InstanceType<typeof AttachmentCenter>>()
const downloading = ref(false)
async function download() {
  if (!props.draft.drawingFileId) return
  downloading.value = true
  try {
    await downloadFile({
      id: props.draft.drawingFileId,
      fileName: props.drawingFileName || '菲林图纸',
    })
  } catch (error) {
    ElMessage.error(filmError(error, '图纸下载失败'))
  } finally {
    downloading.value = false
  }
}
defineExpose({
  uploading: computed(() => !!drawingCenter.value?.uploading),
  getPendingEntries: () => drawingCenter.value?.getPendingEntries() || [],
  clearPending: () => drawingCenter.value?.clearPending(),
})
</script>

<style scoped>
.film-version-fields {
  width: 100%;
  min-width: 0;
}
.version-styles-field :deep(.el-form-item__content) {
  min-width: 0;
}
.drawing-fields {
  width: 100%;
}
.drawing-current {
  display: flex;
  gap: 12px;
  align-items: center;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.technical-text {
  white-space: pre-wrap;
  margin: 0;
}
</style>
