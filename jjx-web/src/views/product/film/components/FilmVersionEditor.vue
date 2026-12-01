<template>
  <div class="film-version-editor">
    <div class="editor-layout">
      <aside class="version-rail">
        <div class="rail-head">
          <strong>版本</strong>
          <el-button
            v-hasPermi="['engineering:film:edit']"
            link
            type="primary"
            :disabled="busy"
            @click="startCreate"
            >新增</el-button
          >
        </div>
        <button
          v-for="version in versions"
          :key="version.versionId"
          type="button"
          class="version-choice"
          :class="{ chosen: !creating && selectedId === version.versionId }"
          :disabled="busy"
          @click="selectVersion(version)"
        >
          <span
            >{{ version.versionNo }}
            <small v-if="version.versionId === artwork.defaultVersionId">当前</small></span
          >
          <el-tag
            size="small"
            :type="ArtworkVersionStatusEnum.getTagProps(version.status || '').type"
            >{{ ArtworkVersionStatusEnum.getLabel(version.status || '') }}</el-tag
          >
        </button>
        <div v-if="creating" class="version-choice chosen">
          <span>新版本</span><el-tag size="small" type="info">未保存</el-tag>
        </div>
        <el-empty
          v-if="!versions.length && !creating"
          description="尚无版本，点击「新增」建立版本"
          :image-size="60"
        />
      </aside>

      <section class="editor-main">
        <el-alert v-if="error" :title="error" type="error" :closable="false" />
        <template v-if="selected || creating">
          <p v-if="!creating && selected?.sourceVersionId" class="muted">
            来源：{{ selected.sourceArtworkNo }} / {{ selected.sourceVersionNo }}；原因：{{
              selected.derivationReason
            }}
          </p>
          <el-alert
            v-if="readOnly"
            type="warning"
            :closable="false"
            show-icon
            :title="`该版本${ArtworkVersionStatusEnum.getLabel(selected?.status || '')}，内容只读；如需修改图纸或样式，请先新增版本或基于此版修订。`"
          />
          <el-form :disabled="busy" label-width="90px" @submit.prevent="saveDraft">
            <FilmVersionFields
              :key="commandId"
              ref="fields"
              :draft="draft"
              :film-name="artwork.name"
              v-model:styles="styles"
              :source-id="creating ? undefined : selectedId"
              :draft-id="'film-version-' + commandId"
              :drawing-file-name="
                !creating && draft.drawingFileId === selected?.drawingFileId
                  ? selected?.drawingFileName
                  : undefined
              "
              :read-only="readOnly"
              :locked="saving"
              @uploaded="uploaded"
              @remove="removeDrawing"
            />
          </el-form>
          <div class="editor-actions">
            <el-button
              v-if="!readOnly"
              v-hasPermi="['engineering:film:edit']"
              type="primary"
              :loading="saving"
              :disabled="busy && !saving"
              @click="saveDraft"
              >{{ creating ? '保存新版本' : '保存版本' }}</el-button
            >
            <template v-if="!creating && selected">
              <el-button
                v-hasPermi="['engineering:film:edit']"
                :disabled="busy"
                @click="openDerivation(false)"
                >基于此版修订</el-button
              >
              <el-button
                v-hasPermi="['engineering:film:edit']"
                :disabled="busy"
                @click="openDerivation(true)"
                >复制为新菲林</el-button
              >
            </template>
            <el-button v-if="creating" :disabled="busy" @click="cancelCreate">取消新增</el-button>
          </div>

          <div v-if="!creating && selected" class="state-actions">
            <el-button
              v-if="selected.status === ArtworkVersionStatusEnum.DRAFT.value"
              v-hasPermi="['engineering:film:submit']"
              type="primary"
              plain
              :disabled="busy"
              @click="runAction('submit')"
              >提交审批</el-button
            >
            <template v-if="selected.status === ArtworkVersionStatusEnum.REVIEW.value">
              <el-button
                v-hasPermi="['engineering:film:approve']"
                type="success"
                :disabled="busy"
                @click="runAction('approve')"
                >批准</el-button
              >
              <el-button
                v-hasPermi="['engineering:film:reject']"
                type="danger"
                plain
                :disabled="busy"
                @click="runAction('reject')"
                >驳回</el-button
              >
            </template>
            <el-button
              v-if="selected.status === ArtworkVersionStatusEnum.APPROVED.value"
              v-hasPermi="['engineering:film:release']"
              type="success"
              :disabled="busy"
              @click="runAction('release')"
              >发布版本</el-button
            >
            <template v-if="selected.status === ArtworkVersionStatusEnum.RELEASED.value">
              <el-button
                v-if="artwork.defaultVersionId !== selected.versionId"
                v-hasPermi="['engineering:film:release']"
                :disabled="busy"
                @click="runAction('activate')"
                >设为当前版本</el-button
              >
              <el-button
                v-hasPermi="['engineering:film:disable']"
                type="warning"
                plain
                :disabled="busy"
                @click="runAction('disable')"
                >停用版本</el-button
              >
              <el-button :disabled="busy" @click="goPlate">去制版</el-button>
            </template>
            <el-button
              v-hasPermi="['engineering:film:disable']"
              link
              :disabled="busy"
              @click="showImpact"
              >查看影响范围</el-button
            >
          </div>
        </template>
      </section>
    </div>

    <FilmDerivedVersion
      v-if="deriving && selected"
      :artwork="artwork"
      :source="selected"
      :independent="independent"
      @cancel="deriving = false"
      @saved="revisionSaved"
    />
    <el-collapse v-if="!creating && selected" class="history-collapse">
      <el-collapse-item title="操作记录" name="history">
        <ResourceHistory resource-type="ARTWORK_VERSION" :resource-id="selected.versionId" />
      </el-collapse-item>
    </el-collapse>
    <el-dialog v-model="impactVisible" title="版本影响范围" width="720px" append-to-body>
      <pre class="impact-text">{{ impactText }}</pre>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/** 菲林图案版本全流程编辑（dev-20261201-012）：新增/编辑版本、基于历史版本修订、提交审批、批准/驳回、发布/停用、查看影响范围。
 *  dev-20261201-013：已发布版本提供「去制版」跳转，支持指定初始版本（跨资源搜索定位）。
 *  保存与状态流转口径与 FilmVersionPanel / 档案页 runVersionAction 一致：同一 API、同一命令体（requestId + expectedRevision）。 */
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { printingArtworkApi as api } from '@/api/product/film'
import { ArtworkVersionStatusEnum } from '@/enums/product/film'
import type { ArtworkCommand, ArtworkVersion, ArtworkView } from '@/types/engineering/printingArtwork'
import { readStyles, type FilmStyle } from '@/components/printing/printStyles'
import { filmError, newFilmRequestId } from '../composables/useFilmManagement'
import FilmVersionFields from './FilmVersionFields.vue'
import FilmDerivedVersion from './FilmDerivedVersion.vue'
import ResourceHistory from './ResourceHistory.vue'

const props = defineProps<{ artwork: ArtworkView; disabled?: boolean; initialVersionId?: number }>()
const emit = defineEmits<{
  saved: [versionId: number]
  copied: [versionId: number, artworkId: number]
}>()
const router = useRouter()

type VersionAction = 'submit' | 'approve' | 'reject' | 'release' | 'activate' | 'disable'
const actionLabels: Record<VersionAction, string> = {
  submit: '提交审批',
  approve: '批准',
  reject: '驳回',
  release: '发布版本',
  activate: '设为当前版本',
  disable: '停用版本',
}
const actionApis: Record<VersionAction, (id: number, data: ArtworkCommand) => Promise<unknown>> = {
  submit: api.submit,
  approve: api.approve,
  reject: api.reject,
  release: api.release,
  activate: api.activate,
  disable: api.disable,
}

const fields = ref<InstanceType<typeof FilmVersionFields>>()
const selectedId = ref<number>()
const creating = ref(false)
const saving = ref(false)
const error = ref('')
const deriving = ref(false)
const independent = ref(false)
const impactVisible = ref(false)
const impactText = ref('')
const draft = reactive({
  versionNo: '',
  technicalSpec: '',
  drawingFileId: undefined as number | undefined,
})
const styles = ref<FilmStyle[]>([])
const commandId = ref('')
let snapshot = ''
let removedDrawing = false

const versions = computed(() => props.artwork.versions || [])
const selected = computed(() => versions.value.find((version) => version.versionId === selectedId.value))
const readOnly = computed(
  () => !creating.value && !!selected.value && selected.value.status !== ArtworkVersionStatusEnum.DRAFT.value,
)
const busy = computed(
  () => saving.value || deriving.value || !!fields.value?.uploading || !!props.disabled,
)

function values() {
  return JSON.stringify({ ...draft, styles: styles.value })
}
function reset() {
  commandId.value = newFilmRequestId()
  error.value = ''
  removedDrawing = false
  const version = creating.value ? undefined : selected.value
  Object.assign(draft, {
    versionNo: version?.versionNo || `V${versions.value.length + 1}`,
    technicalSpec: version?.technicalSpec || '',
    drawingFileId: (version?.drawingFileId || undefined) as number | undefined,
  })
  try {
    styles.value = readStyles(version?.stylesJson)
  } catch {
    styles.value = []
    error.value = '版本样式资料格式异常，请重新加载'
  }
  snapshot = values()
}
async function confirmDiscard() {
  if (busy.value) return false
  if (!readOnly.value && (values() !== snapshot || fields.value?.getPendingEntries().length)) {
    try {
      await ElMessageBox.confirm('当前版本有未保存内容，切换后将重新加载。', '切换版本', {
        type: 'warning',
      })
    } catch {
      return false
    }
  }
  return true
}
async function selectVersion(version: ArtworkVersion) {
  if (!creating.value && version.versionId === selectedId.value) return
  if (!(await confirmDiscard())) return
  creating.value = false
  selectedId.value = version.versionId
  reset()
}
async function startCreate() {
  if (!(await confirmDiscard())) return
  creating.value = true
  reset()
}
async function cancelCreate() {
  if (!(await confirmDiscard())) return
  creating.value = false
  reset()
}
function uploaded(payload: { attachmentId: number }) {
  draft.drawingFileId = payload.attachmentId
}
function removeDrawing() {
  removedDrawing = true
  draft.drawingFileId = undefined
  fields.value?.clearPending()
}
async function saveDraft() {
  if (busy.value || readOnly.value || error.value === '版本样式资料格式异常，请重新加载') return
  const pending = fields.value?.getPendingEntries() || []
  if (pending.length > 1) {
    ElMessage.warning('一个版本只保存一份图纸，请移除多余文件')
    return
  }
  if (pending.length && !pending[0].documentType) {
    ElMessage.warning('请选择图纸资料类型（二级）')
    return
  }
  if (!draft.versionNo.trim()) {
    ElMessage.warning('请填写版本号')
    return
  }
  saving.value = true
  error.value = ''
  try {
    const command: ArtworkCommand = {
      requestId: commandId.value,
      expectedRevision: creating.value ? props.artwork.revision || 0 : selected.value?.revision || 0,
      versionNo: draft.versionNo.trim(),
      technicalSpec: draft.technicalSpec || undefined,
      stylesJson: JSON.stringify(styles.value),
      drawingFileId:
        pending[0]?.attachmentId ??
        (creating.value || removedDrawing ? undefined : selected.value?.drawingFileId || undefined),
      drawingDocumentType: pending[0]?.documentType || undefined,
    }
    const result: any = creating.value
      ? await api.createVersion(props.artwork.artworkId, command)
      : await api.editVersion(selectedId.value!, command)
    const id = creating.value ? Number(result.data?.versionId) : selectedId.value!
    fields.value?.clearPending()
    snapshot = values()
    creating.value = false
    selectedId.value = id
    ElMessage.success('版本已保存')
    emit('saved', id)
  } catch (failure) {
    error.value = filmError(failure, '版本保存失败，输入已保留')
  } finally {
    saving.value = false
  }
}
async function openDerivation(copy = false) {
  if (!(await confirmDiscard())) return
  independent.value = copy
  deriving.value = true
}
function revisionSaved(id: number, artworkId?: number) {
  deriving.value = false
  if (independent.value && artworkId) {
    emit('copied', id, artworkId)
    return
  }
  selectedId.value = id
  emit('saved', id)
}
async function reason(title: string, message = `请填写${title}原因`) {
  const result = await ElMessageBox.prompt(message, title, {
    inputPlaceholder: '原因（必填）',
    inputValidator: (value) => (value?.trim() && value.trim().length <= 500 ? true : '原因须为1至500字'),
  })
  return result.value.trim()
}
function impactSummary(value: any) {
  const actual = value?.resourceImpact
  return `路线 ${value?.routingIds?.length || 0} 条，规范 ${value?.specVersionIds?.length || 0} 个，未结工单 ${value?.orderIds?.length || 0} 张，在用执行 ${value?.executionIds?.length || 0} 个${
    actual
      ? `；计入合格备用版后，新增缺版工单 ${actual.orderIds?.length || 0} 张，${actual.unverified?.length || 0} 道工序要求无法核对`
      : ''
  }`
}
async function runAction(action: VersionAction) {
  const version = selected.value
  if (saving.value || creating.value || !version) return
  const artwork = props.artwork
  saving.value = true
  try {
    const command: ArtworkCommand = {
      requestId: newFilmRequestId(),
      expectedRevision: action === 'activate' ? artwork.revision || 0 : version.revision || 0,
    }
    if (action === 'reject') command.reason = await reason('驳回')
    else if (action === 'disable') {
      const impact: any = await api.impact(version.versionId)
      command.impactToken = impact.data?.impactToken
      command.reason = await reason('停用版本', `${impactSummary(impact.data)}；请填写停用原因`)
    } else if (
      action === 'activate' &&
      artwork.defaultVersionId &&
      artwork.defaultVersionId !== version.versionId
    ) {
      try {
        await ElMessageBox.confirm('设为当前版本时，是否同时停用原当前版本？', '切换当前版本', {
          confirmButtonText: '同时停用原版',
          cancelButtonText: '仅切换，保留原版',
          distinguishCancelAndClose: true,
        })
        command.disablePrevious = true
      } catch (cancel) {
        if (cancel !== 'cancel') throw cancel
        command.disablePrevious = false
      }
      if (command.disablePrevious) {
        const impact: any = await api.impact(artwork.defaultVersionId)
        command.impactToken = impact.data?.impactToken
        command.reason = await reason('同时停用原版', `${impactSummary(impact.data)}；请填写停用原版原因`)
      }
    } else {
      await ElMessageBox.confirm(
        `确认对 ${artwork.artworkNo} / ${version.versionNo} 执行${actionLabels[action]}？`,
        actionLabels[action],
      )
    }
    await actionApis[action](version.versionId, command)
    ElMessage.success(`${actionLabels[action]}成功`)
    emit('saved', version.versionId)
  } catch (failure) {
    if (failure !== 'cancel' && failure !== 'close')
      ElMessage.error(filmError(failure, '版本操作失败'))
  } finally {
    saving.value = false
  }
}
async function showImpact() {
  const version = selected.value
  if (!version) return
  try {
    const result: any = await api.impact(version.versionId)
    impactText.value = `${impactSummary(result.data)}\n\n${(result.data?.resourceImpact?.gaps || [])
      .map(
        (row: any) =>
          `${row.orderNo}：工序 ${row.routingItemId}（可用网版 ${row.availableBefore} → ${row.availableAfter}）`,
      )
      .join('\n')}`
    impactVisible.value = true
  } catch (failure) {
    ElMessage.error(filmError(failure, '影响范围加载失败'))
  }
}
function goPlate() {
  const version = selected.value
  if (!version) return
  void router.push({
    path: '/engineering/print-resources',
    query: { artworkId: String(props.artwork.artworkId), versionId: String(version.versionId) },
  })
}

let appliedArtworkId: number | undefined
function preferredVersionId(artwork: ArtworkView) {
  const requested = artwork.versions?.find((version) => version.versionId === props.initialVersionId)
  return requested?.versionId ?? artwork.defaultVersionId ?? artwork.versions?.[0]?.versionId
}
watch(
  () => props.artwork,
  (artwork) => {
    if (!artwork || creating.value) return
    const exists = artwork.versions?.some((version) => version.versionId === selectedId.value)
    if (appliedArtworkId !== artwork.artworkId) {
      appliedArtworkId = artwork.artworkId
      selectedId.value = preferredVersionId(artwork)
    } else if (!exists) selectedId.value = preferredVersionId(artwork)
    reset()
  },
  { immediate: true },
)
defineExpose({ busy })
</script>

<style scoped>
.film-version-editor {
  width: 100%;
  min-width: 0;
}
.editor-layout {
  display: grid;
  grid-template-columns: 200px minmax(0, 1fr);
  gap: 20px;
}
.version-rail {
  display: flex;
  flex-direction: column;
  gap: 6px;
  border-right: 1px solid var(--el-border-color-lighter);
  padding-right: 12px;
}
.rail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}
.version-choice {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  padding: 8px 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-bg-color);
  cursor: pointer;
  text-align: left;
}
.version-choice.chosen {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.version-choice small {
  margin-left: 4px;
  color: var(--el-color-primary);
}
.editor-main {
  min-width: 0;
}
.editor-actions,
.state-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}
.state-actions {
  padding-top: 12px;
  border-top: 1px dashed var(--el-border-color-lighter);
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.impact-text {
  white-space: pre-wrap;
  margin: 0;
}
.history-collapse {
  margin-top: 12px;
}
</style>
