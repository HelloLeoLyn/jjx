<template>
  <section class="draft-library" v-loading="draft.loading.value">
    <el-alert v-if="draft.error.value" :title="draft.error.value" type="error" :closable="false">
      <template v-if="draft.conflict.value">
        <el-button :disabled="draft.busy.value" @click="recover(false)">比较并重新应用</el-button>
        <el-button :disabled="draft.busy.value" @click="recover(true)">放弃并重读</el-button>
      </template>
      <el-button v-else link @click="draft.load()">重试</el-button>
    </el-alert>
    <el-alert
      v-if="viewOnly || draft.readOnlyReason.value"
      :title="
        viewOnly
          ? '只读查看；如需编辑请从列表点「继续制定」或「制定规范」进入'
          : draft.readOnlyReason.value
      "
      type="info"
      :closable="false"
      show-icon
    />
    <div class="draft-actions">
      <el-tag :type="draft.stateTagType.value">{{ draft.stateLabel.value }}</el-tag>
      <el-tag v-if="draft.dirty.value" type="warning" effect="plain">有未保存改动</el-tag>
      <span>制定负责人</span>
      <span>{{ draft.ownerLabel.value }}</span>
      <el-button
        v-if="!viewOnly && draft.canClaim.value"
        :disabled="draft.busy.value"
        type="primary"
        @click="ownerAction(false)"
        >制定规范</el-button
      >
      <el-button
        v-if="!viewOnly && draft.canTransfer.value"
        :disabled="draft.busy.value"
        @click="ownerAction(true)"
        >{{ draft.transferLabel.value }}</el-button
      >
      <el-button
        v-if="canEditSpec"
        type="primary"
        :loading="draft.saving.value"
        :disabled="!draft.ready.value || draft.busy.value"
        @click="save"
        >{{ isImageLibrary ? '保存' : '保存草稿' }}</el-button
      >
      <el-button :disabled="draft.busy.value" @click="history">操作记录</el-button>
      <el-button v-if="draft.dirty.value" :disabled="draft.busy.value" @click="cancel"
        >取消未保存改动</el-button
      >
    </div>
    <div class="image-check-panel" data-testid="image-check-panel">
      <div class="image-check-head">
        <strong>图片校验</strong>
        <el-tag v-if="imageCheckStale" size="small" type="warning" effect="plain"
          >有未保存改动，保存后重新校验</el-tag
        >
      </div>
      <el-alert
        v-if="imageCheckLoading && !imageCheck.ready && !imageCheckError"
        type="info"
        :closable="false"
        show-icon
        title="正在加载图片校验结果…"
      />
      <el-alert
        v-else-if="imageCheckError"
        type="warning"
        :closable="false"
        show-icon
        :title="imageCheckError"
      >
        <el-button link type="primary" :loading="imageCheckLoading" @click="reloadImageCheck()"
          >重试</el-button
        >
      </el-alert>
      <template v-else-if="imageCheck.ready">
        <el-alert
          v-if="imageCheck.missingRequired.length"
          type="error"
          :closable="false"
          show-icon
          :title="`必需图片缺失：${imageCheck.missingRequired.join('、')}`"
        />
        <el-alert
          v-if="imageCheck.missingOptional.length"
          type="warning"
          :closable="false"
          show-icon
          :title="`建议补充：${imageCheck.missingOptional.join('、')}（可继续提交定版）`"
        />
        <el-alert
          v-if="!imageCheck.missingRequired.length && !imageCheck.missingOptional.length"
          type="success"
          :closable="false"
          show-icon
          :title="`图片校验通过：工程图片齐全（${imageCheck.total} 份）`"
        />
      </template>
      <el-alert v-else type="info" :closable="false" show-icon title="暂无图片校验结果" />
    </div>
    <el-alert
      v-if="isImageLibrary && draft.ready.value && !draft.spec.value.preparedById && !draft.canClaim.value"
      type="info"
      :closable="false"
      show-icon
      title="该产品还没有制定作业规范负责人，需先由有作业规范编辑权限的同事制定规范，之后才能在这里维护图片。"
    >
      <el-button link type="primary" @click="goWorkSpec">去产品作业规范</el-button>
    </el-alert>
    <p>
      {{
        isImageLibrary
          ? '图片加入作业规范草稿，点「保存」后才生效；新版移除附件不会删除旧版文件。'
          : '附件随作业规范一起定版。新版移除附件不会删除旧版文件。'
      }}
    </p>
    <div v-if="canEditSpec" class="draft-actions">
      <span v-if="!uploadTypeAvailable" class="upload-type-hint"
        >资料类型不可用，暂不能上传，请重试加载</span
      >
      <AttachmentUpload
        :session="draft.session"
        :ownership="draft.ownership.value"
        :disabled="draft.busy.value || !uploadTypeAvailable"
        :blocked-reason="uploadBlockedReason"
        :accept="acceptedFiles"
        :max-size-m-b="100"
        :drop-zone="isImageLibrary"
        :tip="isImageLibrary ? '可多选或把文件拖进来；上传后先加入清单，点「保存」才生效' : ''"
        @uploaded="uploaded"
      />
    </div>
    <el-table v-if="draft.files.value.length" :data="draft.files.value" size="small" border>
      <el-table-column type="index" label="顺序" width="65" />
      <el-table-column label="缩略图" width="72" align="center">
        <template #default="{ row }">
          <template v-if="fileKind(row) === 'image'">
            <el-image
              v-if="thumbOf(row)"
              :src="thumbOf(row)"
              fit="cover"
              style="width: 44px; height: 44px; border-radius: 4px"
              :preview-src-list="[fileUrl(row)]"
              preview-teleported
            />
            <el-icon v-else :size="20"><Document /></el-icon>
          </template>
          <span v-else-if="fileKind(row) === 'pdf'" class="thumb-pdf">PDF</span>
          <el-icon v-else :size="20"><Document /></el-icon>
        </template>
      </el-table-column>
      <el-table-column label="文件" min-width="200">
        <template #default="{ row }">
          <el-button link type="primary" :disabled="draft.busy.value" @click="openFile(row)">{{
            row.displayName || row.fileName
          }}</el-button>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="92" align="center">
        <template #default="{ row }">
          <el-tag v-if="isPending(row.attachmentId)" size="small" type="warning">待保存</el-tag>
          <el-tag v-else size="small" type="success">已保存</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="资料类型" min-width="190"
        ><template #default="{ row }">
          <EngineeringImageTypeSelect
            v-if="canEditSpec"
            :model-value="row.documentType"
            :types="docTypes"
            :available-groups="availableGroups"
            :disabled="draft.busy.value"
            @update:model-value="(value) => setRowDocumentType(row, value)"
          />
          <span v-else>{{ typeLabel(row.documentType) }}</span>
        </template></el-table-column
      >
      <el-table-column label="打印" width="100"
        ><template #default="{ row }">
          <el-checkbox
            :model-value="row.print"
            :disabled="
              !canEditSpec ||
              draft.busy.value ||
              detectFileKind(row.fileName, row.fileType) === 'other'
            "
            @update:model-value="(value) => (draft.prints[row.attachmentId] = !!value)"
            >打印</el-checkbox
          >
        </template></el-table-column
      >
      <el-table-column v-if="canEditSpec" label="操作" width="90" align="center">
        <template #default="{ row }">
          <el-button link type="danger" :disabled="draft.busy.value" @click="removeFile(row)"
            >移除</el-button
          >
        </template>
      </el-table-column>
      <el-table-column v-if="canEditSpec" label="排序" width="130"
        ><template #default="{ row, $index }">
          <el-button
            link
            :disabled="draft.busy.value || !$index"
            @click="draft.move(row.attachmentId, -1)"
            >上移</el-button
          >
          <el-button
            link
            :disabled="draft.busy.value || $index === draft.files.value.length - 1"
            @click="draft.move(row.attachmentId, 1)"
            >下移</el-button
          >
        </template></el-table-column
      >
    </el-table>
    <ProductWorkSpecVersionPanel
      v-if="productId && showVersions"
      :product-id="productId"
      @updated="emit('updated')"
    />
    <!-- 规范操作记录与产品流水同一个组件：只传 scope，不再维护第二套表格/查询。 -->
    <TraceTimeline
      v-model="historyVisible"
      biz-type="product"
      :biz-id="String(productId)"
      scope="work_spec"
    />
  </section>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, toRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRouter } from 'vue-router'
import { useUserStore } from '@/store/modules/user'
import TraceTimeline from '@/components/TraceTimeline/index.vue'
import type { PendingEntry } from '@/composables/useAttachmentRefs'
import AttachmentUpload from '@/components/attachment/AttachmentUpload.vue'
import ProductWorkSpecVersionPanel from '../../product-spec/components/ProductWorkSpecVersionPanel.vue'
import { useWorkSpecAttachmentSession } from '../../product-spec/components/useWorkSpecAttachmentSession'
import { detectFileKind } from '../../product-spec/components/versionDocset'
import { classifyEngineeringFile } from '@/utils/engineeringImageType'
import EngineeringImageTypeSelect from '@/components/engineering/EngineeringImageTypeSelect.vue'
import {
  buildEngineeringImageTypeGroups,
  engineeringImageTypeLabel,
} from '@/components/engineering/engineeringImageTypeGroups'
import { attachmentApi } from '@/api/system/attachment'
import { useImageThumbnails } from '@/composables/useImageThumbnails'
import { useEngineeringImageCheck } from '@/composables/useEngineeringImageCheck'
import { Document } from '@element-plus/icons-vue'
const props = withDefaults(
  defineProps<{
    productId: number
    productCode: string
    productName: string
    categories?: string[]
    active?: boolean
    showVersions?: boolean
    /** 列表「作业规范」入口以只读查看打开；编辑走「制定规范/继续制定」。 */
    viewOnly?: boolean
    /** 工程图片页的图片库维护入口：按 engineering:drawing:edit 授权，只提交附件清单（dev-20261205-020）。 */
    mode?: 'work-spec' | 'image-library'
    /** owner：作业规范制定人经 spec:edit 维护，保存走负责人校验；drawing：按工程图片权限维护（dev-20261210-013）。 */
    maintenanceMode?: 'owner' | 'drawing'
    /** 产品工艺路线现有部位（PANEL/UP_LINE/DOWN_LINE），用于过滤资料类型分组；空数组=不过滤（dev-20261211-015）。 */
    availableGroups?: string[]
  }>(),
  {
    showVersions: true,
    viewOnly: false,
    mode: 'work-spec',
    maintenanceMode: 'drawing',
    availableGroups: () => [],
  }
)
const emit = defineEmits<{ busy: [value: boolean]; loaded: [files: any[]]; updated: [] }>()
const isImageLibrary = props.mode === 'image-library'
const draft = useWorkSpecAttachmentSession(
  toRef(props, 'productId'),
  toRef(props, 'productCode'),
  isImageLibrary
    ? {
        editPerm:
          props.maintenanceMode === 'owner' ? 'engineering:work-spec:edit' : 'engineering:drawing:edit',
        imageMaintenance: props.maintenanceMode !== 'owner',
      }
    : {}
)
const user = useUserStore()
const router = useRouter()
const {
  check: imageCheck,
  reload: reloadImageCheck,
  loading: imageCheckLoading,
  error: imageCheckError,
} = useEngineeringImageCheck(toRef(props, 'productId'))
const imageCheckStale = computed(() => draft.dirty.value)
const canEdit = computed(() => {
  if (props.viewOnly) return false
  if (!isImageLibrary) return user.hasPermission('product:edit')
  return (
    user.hasPermission('engineering:drawing:edit') ||
    (props.maintenanceMode === 'owner' && user.hasPermission('engineering:work-spec:edit'))
  )
})
const canEditSpec = computed(() => canEdit.value && draft.canWrite.value)
// 两个工程入口均承接后端ENGINEERING_DOC有效字典；旧categories固定列表不再截断。
const docTypes = computed(() => draft.engineeringTypes.value)
// 上传不要求预选资料类型：上传后由清单逐行选择；未选不能保存、不落库。
const uploadTypeAvailable = computed(() => docTypes.value.length > 0)
// 上传自动归类只在当前可见类型里找，避免落到被产品部位过滤隐藏的类型（dev-20261211-015）。
const visibleDocTypes = computed(() => {
  const visible = new Set(
    buildEngineeringImageTypeGroups(docTypes.value, props.availableGroups).flatMap((group) =>
      group.types.map((option) => option.code)
    )
  )
  return docTypes.value.filter((type) => visible.has(type.code))
})
const uploadBlockedReason = computed(() =>
  uploadTypeAvailable.value ? '' : '资料类型不可用，暂不能上传'
)
function fileUrl(row: any) {
  return attachmentApi.downloadUrl(row.attachmentId)
}
const { urlOf: thumbUrl } = useImageThumbnails(160)
/** 清单行只渲染 160px 缩略图，原图只在打开文件/大图预览时加载。 */
function thumbOf(row: any) {
  return thumbUrl(Number(row.attachmentId), 160)
}
function openFile(row: any) {
  window.open(fileUrl(row), '_blank')
}
function removeFile(row: any) {
  if (!canEditSpec.value) return
  // 按 attachmentId 移除，不依赖 refId；没有 ref 的行也不会因 id=undefined 连带删除整表。
  draft.removeByAttachment(Number(row.attachmentId))
  draft.session.persist()
}
function fileKind(row: any) {
  return detectFileKind(row.fileName || '', row.fileType || '')
}
/** 已上传但还没随草稿保存的文件（图片库维护用它显示待保存状态）。 */
function isPending(attachmentId: number) {
  return draft.session.pending.value.some((item: any) => item.attachmentId === attachmentId)
}
function goWorkSpec() {
  router.push('/engineering/work-spec')
}
const typeLabel = (value?: string | null) => {
  const type = docTypes.value.find((item) => item.code === value)
  return type ? engineeringImageTypeLabel(type) : value || '未选择'
}
function setRowDocumentType(row: { attachmentId: number }, value: string | null) {
  const code = value || ''
  if (code) {
    const rule = draft.engineeringTypes.value.find((type: any) => type.code === code)
    const same = draft.files.value.find(
      (file: any) => file.documentType === code && file.attachmentId !== row.attachmentId
    )
    if (same && rule?.dupPolicy === 'BLOCK') {
      ElMessage.error(`已存在同类型图片「${same.displayName || same.fileName}」，该类型只允许一张`)
      return
    }
    if (same && rule?.dupPolicy === 'WARN') ElMessage.warning('已有同类型图片，请确认是否重复')
  }
  draft.setDocumentType(row.attachmentId, code)
  void reloadImageCheck()
}
const acceptedFiles = [
  '.pdf',
  '.jpg',
  '.jpeg',
  '.png',
  '.gif',
  '.webp',
  '.bmp',
  '.svg',
  '.dwg',
  '.dxf',
  '.step',
  '.stp',
  '.igs',
  '.iges',
  '.ai',
  '.psd',
  '.cdr',
  '.zip',
  '.doc',
  '.docx',
  '.xls',
  '.xlsx',
]
function uploaded(payload: { pending: PendingEntry }) {
  const classified = classifyEngineeringFile(payload.pending.fileName || '', visibleDocTypes.value)
  if (classified) {
    const rule = draft.engineeringTypes.value.find((type: any) => type.code === classified)
    const same = draft.files.value.find((file: any) => file.documentType === classified)
    if (same && rule?.dupPolicy === 'BLOCK') {
      ElMessage.error(`已存在同类型图片「${same.displayName || same.fileName}」，该类型只允许一张`)
      return
    }
    if (same && rule?.dupPolicy === 'WARN') ElMessage.warning('已有同类型图片，请确认是否重复')
  }
  const duplicate = draft.files.value.some((file) =>
    payload.pending.sha256 && file.sha256
      ? payload.pending.sha256 === file.sha256
      : file.fileName === payload.pending.fileName && file.fileSize === payload.pending.fileSize
  )
  // 按文件名自动归类；识别不出留空，由用户在清单行内选择（不默认任何类型）。
  draft.register(payload.pending, classified)
  void reloadImageCheck()
  if (duplicate)
    ElMessage.info(
      payload.pending.sha256
        ? '已有相同内容的文件，请检查后保存'
        : '可能重复：文件名和大小相同，请检查后保存'
    )
}
async function save() {
  // 与作业规范面板共用同一保存前汇总校验与文案；只读/非负责人不会进入附件校验。
  const check = await draft.validateBeforeSave()
  if (!check.ok) {
    ElMessage.error(check.message)
    return
  }
  try {
    await draft.save()
    ElMessage.success('草稿已保存')
    emit('updated')
    await reloadImageCheck()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '保存失败，改动已保留')
  }
}
async function ownerAction(transfer: boolean) {
  try {
    if (transfer) await draft.transfer()
    else await draft.claim()
    emit('updated')
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close')
      ElMessage.error(cause instanceof Error ? cause.message : '负责人操作失败')
  }
}
async function recover(discard: boolean) {
  try {
    await draft.recover(discard)
    emit('updated')
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close')
      ElMessage.error(cause instanceof Error ? cause.message : '冲突恢复失败，改动已保留')
  }
}
async function cancel() {
  try {
    await ElMessageBox.confirm('放弃尚未保存的附件和顺序改动？', '取消改动')
    draft.session.pending.value = []
    draft.session.persist()
    await draft.load(true)
    await reloadImageCheck()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(String(error))
  }
}
const historyVisible = ref(false)
function history() {
  historyVisible.value = true
}
watch(
  () => props.productId,
  async () => {
    void reloadImageCheck()
    if (!canEdit.value) return
    try {
      await draft.session.loadDocumentTypes()
    } catch (error) {
      ElMessage.error(error instanceof Error ? error.message : '资料类型加载失败')
    }
  },
  { immediate: true }
)
watch(
  () => draft.busy.value || draft.dirty.value,
  (value) => emit('busy', value),
  { immediate: true }
)
onBeforeUnmount(() => emit('busy', false))
defineExpose({ save, dirty: draft.dirty, busy: draft.busy })
</script>
<style scoped>
.draft-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin: 12px 0;
}
.upload-type-hint {
  color: var(--el-color-warning);
  font-size: 13px;
}
.thumb-pdf {
  display: inline-block;
  padding: 2px 4px;
  border: 1px solid #f56c6c;
  border-radius: 3px;
  color: #f56c6c;
  font-size: 11px;
  font-weight: 600;
}
.draft-library > p {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.image-check-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 12px 0;
}
.image-check-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.image-check-panel :deep(.el-alert) {
  margin: 0;
}
.draft-library :deep(.wsv-card) {
  margin-top: 18px;
}
</style>
