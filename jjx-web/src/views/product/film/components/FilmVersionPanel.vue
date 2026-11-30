<template>
  <div class="film-version-panel">
    <div class="version-toolbar">
      <el-select :model-value="selectedId" placeholder="选择版本" :disabled="busy || creating" @update:model-value="selectVersion">
        <el-option v-for="version in artwork.versions" :key="version.versionId" :value="version.versionId" :label="`${version.versionNo}${version.versionId === artwork.defaultVersionId ? ' · 当前' : ''} · ${ArtworkVersionStatusEnum.getLabel(version.status || '')}`" />
      </el-select>
      <el-button v-if="!creating" v-hasPermi="['engineering:film:edit']" :disabled="busy" @click="createVersion">新增版本</el-button>
      <el-button v-if="selected && !creating" v-hasPermi="['engineering:film:edit']" :disabled="busy" @click="openRevision()">基于此版修订</el-button>
      <el-button v-if="selected && !creating" v-hasPermi="['engineering:film:edit']" :disabled="busy" @click="openRevision(true)">复制为新菲林</el-button>
      <el-button v-if="creating" :disabled="busy" @click="cancelCreate">取消新增</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <template v-if="selected || creating">
      <p v-if="!creating && selected?.sourceVersionId">来源：{{ selected.sourceArtworkNo }} / {{ selected.sourceVersionNo }}；原因：{{ selected.derivationReason }}</p>
      <p v-if="readOnly" class="muted">该版本{{ ArtworkVersionStatusEnum.getLabel(selected?.status || '') }}，内容只读；需要修改图纸或样式时请新增版本。</p>
      <el-form :disabled="busy" label-width="90px">
        <FilmVersionFields :key="commandId" ref="fields" :draft="draft" :film-name="artwork.name" v-model:styles="styles" :source-id="creating ? undefined : selectedId" :draft-id="`film-edit-${commandId}`" :drawing-file-name="!creating && draft.drawingFileId === selected?.drawingFileId ? selected?.drawingFileName : undefined" :read-only="readOnly" :locked="saving" @uploaded="uploaded" @remove="removeDrawing" />
        <el-form-item v-if="readOnly && styles.length" label="默认油墨"><span>{{ styles.map(style => `${style.name}：${style.inkNo || '未填写'}`).join('；') }}</span></el-form-item>
      </el-form>
      <el-button v-if="!readOnly" v-hasPermi="['engineering:film:edit']" type="primary" :loading="saving" :disabled="busy && !saving" @click="save">{{ creating ? '保存新版本' : '保存版本' }}</el-button>
    </template>
    <el-empty v-else description="尚无版本，可新增版本补充图纸与样式" :image-size="60" />
    <FilmDerivedVersion v-if="deriving && selected" :artwork="artwork" :source="selected" :independent="independent" @cancel="deriving=false" @saved="revisionSaved" />
  </div>
</template>

<script setup lang="ts">
import { computed, ref, reactive, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { printingArtworkApi as api } from '@/api/product/film'
import { ArtworkVersionStatusEnum } from '@/enums/product/film'
import type { ArtworkView, ArtworkCommand } from '@/types/engineering/printingArtwork'
import { readStyles, type FilmStyle } from '@/components/printing/printStyles'
import { filmError, newFilmRequestId } from '../composables/useFilmManagement'
import FilmVersionFields from './FilmVersionFields.vue'
import FilmDerivedVersion from './FilmDerivedVersion.vue'

const props = defineProps<{ artwork: ArtworkView; disabled?: boolean }>()
const emit = defineEmits<{ saved: [versionId: number]; copied: [versionId:number,artworkId:number] }>()
const fields = ref<InstanceType<typeof FilmVersionFields>>()
const selectedId = ref<number>(), creating = ref(false), saving = ref(false), error = ref('')
const deriving=ref(false)
const independent=ref(false)
const selected = computed(() => props.artwork.versions?.find(version => version.versionId === selectedId.value))
const readOnly = computed(() => !creating.value && selected.value?.status !== ArtworkVersionStatusEnum.DRAFT.value)
const busy = computed(() => deriving.value || saving.value || !!fields.value?.uploading || !!props.disabled)
const draft = reactive({ versionNo: '', technicalSpec: '', drawingFileId: undefined as number | undefined })
const styles = ref<FilmStyle[]>([]), commandId = ref('')
let snapshot = '', removedDrawing = false
function values() { return JSON.stringify({ ...draft, styles: styles.value }) }
function reset() {
  commandId.value = newFilmRequestId(); error.value = ''; removedDrawing = false
  const version = creating.value ? undefined : selected.value
  Object.assign(draft, { versionNo: version?.versionNo || `V${(props.artwork.versions?.length || 0) + 1}`, technicalSpec: version?.technicalSpec || '', drawingFileId: version?.drawingFileId || undefined })
  try { styles.value = readStyles(version?.stylesJson) }
  catch { styles.value = []; error.value = '版本样式资料格式异常，请重新加载' }
  snapshot = values()
}
async function confirmDiscard() {
  if (busy.value) return false
  if (!readOnly.value && (values() !== snapshot || fields.value?.getPendingEntries().length)) {
    try { await ElMessageBox.confirm('当前版本有未保存内容，切换后将重新加载。', '切换版本', { type: 'warning' }) }
    catch { return false }
  }
  return true
}
async function selectVersion(id: number) {
  if (id === selectedId.value || !await confirmDiscard()) return
  selectedId.value = id; creating.value = false; reset()
}
async function createVersion() {
  if (!await confirmDiscard()) return
  creating.value = true; reset()
}
async function openRevision(copy=false) {
  if(!await confirmDiscard()) return
  independent.value=copy;deriving.value=true
}
function revisionSaved(id:number,artworkId?:number) {
  deriving.value=false
  if(independent.value && artworkId) emit('copied',id,artworkId)
  else {selectedId.value=id;emit('saved',id)}
}
async function cancelCreate() {
  if (!await confirmDiscard()) return
  creating.value = false; reset()
}
function uploaded(payload: { attachmentId: number }) { draft.drawingFileId = payload.attachmentId }
function removeDrawing() { removedDrawing = true; draft.drawingFileId = undefined; fields.value?.clearPending() }
async function save() {
  if (busy.value || readOnly.value || error.value === '版本样式资料格式异常，请重新加载') return
  const pending = fields.value?.getPendingEntries() || []
  if (pending.length > 1) return ElMessage.warning('一个版本只保存一份图纸，请移除多余文件')
  if (pending.length && !pending[0].documentType) return ElMessage.warning('请选择图纸资料类型（二级）')
  if (!draft.versionNo.trim()) return ElMessage.warning('请填写版本号')
  saving.value = true; error.value = ''
  try {
    const command: ArtworkCommand = { requestId: commandId.value, expectedRevision: creating.value ? props.artwork.revision || 0 : selected.value?.revision || 0,
      versionNo: draft.versionNo.trim(), technicalSpec: draft.technicalSpec || undefined, stylesJson: JSON.stringify(styles.value),
      drawingFileId: pending[0]?.attachmentId ?? (creating.value || removedDrawing ? undefined : selected.value?.drawingFileId || undefined), drawingDocumentType: pending[0]?.documentType || undefined }
    const result = creating.value ? await api.createVersion(props.artwork.artworkId, command) : await api.editVersion(selectedId.value!, command)
    const id = creating.value ? Number(result.data?.versionId) : selectedId.value!
    fields.value?.clearPending(); snapshot = values()
    creating.value = false; selectedId.value = id
    emit('saved', id); ElMessage.success('版本已保存')
  } catch (failure) { error.value = filmError(failure, '版本保存失败，输入已保留') }
  finally { saving.value = false }
}
watch(() => props.artwork, (artwork, previous) => {
  if (!previous || artwork.artworkId !== previous.artworkId) selectedId.value = artwork.defaultVersionId ?? artwork.versions?.[0]?.versionId
  else if (!artwork.versions?.some(version => version.versionId === selectedId.value)) selectedId.value = artwork.defaultVersionId ?? artwork.versions?.[0]?.versionId
  creating.value = false; reset()
}, { immediate: true })
defineExpose({ busy })
</script>

<style scoped>
.version-toolbar { display: flex; gap: 12px; margin-bottom: 16px; }
.version-toolbar .el-select { width: 280px; }
.muted { color: var(--el-text-color-secondary); }
</style>
