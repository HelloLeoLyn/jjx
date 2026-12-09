<template>
  <AppDialog
    v-model="visible"
    title="拼版维护"
    width="min(1180px, 96vw)"
    destroy-on-close
    @closed="reset"
  >
    <div class="imposition-maintenance">
      <div class="maintenance-toolbar">
        <el-button type="primary" size="small" @click="startCreate">新建拼版</el-button>
        <el-button size="small" :loading="loading" @click="loadRows">刷新</el-button>
        <span class="muted">拼版图是出片依据：每张拼版必须有一张与当前版式一致的图，出片时写入实体片自己的设计图。</span>
      </div>

      <el-table :data="rows" size="small" border row-key="impositionId" class="maintenance-table">
        <el-table-column prop="impositionNo" label="拼版号" width="150" />
        <el-table-column label="名称" min-width="150">
          <template #default="{ row }">{{ row.name || '—' }}</template>
        </el-table-column>
        <el-table-column label="行 / 产品" width="100" align="center">
          <template #default="{ row }">{{ row.lineCount ?? 0 }} / {{ row.productCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="拼版图" min-width="170">
          <template #default="{ row }">
            <el-tag size="small" :type="designEnum.getTagProps(row.designStatus || designEnum.NONE.value).type">
              {{ designEnum.getLabel(row.designStatus || designEnum.NONE.value) }}
            </el-tag>
            <span v-if="row.designPendingUpdate" class="danger-text">版式已变化，请重传</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="impositionStatusEnum.getTagProps(row.status).type">
              {{ impositionStatusEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="edit(row)">编辑</el-button>
            <el-button link type="primary" @click="toggleStatus(row)">
              {{ row.status === impositionStatusEnum.ACTIVE.value ? '停用' : '启用' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <template v-if="editing">
        <el-divider content-position="left">
          {{ editing.impositionId ? `编辑 ${editing.impositionNo}` : '新建拼版' }}
        </el-divider>
        <el-form label-width="88px" class="header-form">
          <el-form-item label="名称">
            <el-input v-model="form.name" maxlength="200" placeholder="拼版名称" style="max-width: 420px" />
          </el-form-item>
          <el-form-item label="说明">
            <el-input v-model="form.remark" maxlength="500" placeholder="选填" style="max-width: 620px" />
          </el-form-item>
        </el-form>

        <div class="design-block">
          <div class="design-preview">
            <el-image
              v-if="displayPreview"
              :src="displayPreview"
              :preview-src-list="[displayPreview]"
              preview-teleported
              fit="contain"
              class="design-image"
            />
            <div v-else class="design-image empty-image">{{ designTagLabel }}</div>
          </div>
          <div class="design-meta">
            <div class="design-status-line">
              <el-tag size="small" :type="designBadge.type">{{ designBadge.label }}</el-tag>
              <span v-if="designFile" class="muted">{{ designFile.name }}</span>
              <span v-else-if="editing.designName" class="muted">{{ editing.designName }}</span>
              <span v-if="!designFile && editing.designWidth" class="muted">
                {{ editing.designWidth }} × {{ editing.designHeight }} px（仅供核对，不阻断出片）
              </span>
            </div>
            <p v-if="designFile" class="muted">
              已选图，保存拼版时会自动上传并绑定；保存前可换图或清除。
            </p>
            <p v-else-if="editing.designStatus === designEnum.NONE.value" class="danger-text">
              该拼版还没有拼版图，不能出片；请选择与当前版式一致的 PNG/JPG/TIFF 图片，保存时一起绑定。
            </p>
            <p v-else-if="editing.designStatus === designEnum.STALE.value" class="danger-text">
              拼版图与当前版式不一致（待更新），不能出片；请重新选图后保存。
            </p>
            <p v-else class="muted">拼版图与当前版式一致，可以出片；出片时会把这张图写入实体片自己的设计图。</p>
            <el-input
              v-if="editing.designFileId"
              v-model="designReason"
              maxlength="200"
              show-word-limit
              placeholder="换图原因（换图必填，会记入维护履历）"
              class="design-reason"
            />
            <FilmImageUpload
              v-model="designPreview"
              :accept="DESIGN_ACCEPT.join(',')"
              :choose-label="hasDesign ? '换图' : '选图'"
              :replace-label="hasDesign ? '换图' : '选图'"
              @select="onDesignSelected"
              @update:model-value="onDesignPreviewChanged"
            />
            <p v-if="editing.designFileId && !designReason.trim()" class="muted">
              换图前先填写原因，避免无原因替换。
            </p>
            <p v-if="bindError" class="danger-text">{{ bindError }}</p>
          </div>
        </div>

        <h4>拼版行（{{ lines.length }}）</h4>
        <el-table :data="lines" size="small" border row-key="styleId" class="line-table">
          <el-table-column label="产品" min-width="140">
            <template #default="{ row }">{{ row.productLabel }}</template>
          </el-table-column>
          <el-table-column prop="styleNo" label="色版号" width="120" />
          <el-table-column prop="name" label="名称" min-width="110" />
          <el-table-column prop="colorNo" label="色号" width="100" />
          <el-table-column label="来源版本" width="80" align="center">
            <template #default="{ row }">V{{ row.versionNo }}</template>
          </el-table-column>
          <el-table-column label="X（mm）" width="120">
            <template #default="{ row }">
              <el-input-number v-model="row.x" :min="-100000" :max="100000" :precision="2" controls-position="right" size="small" style="width: 100%" />
            </template>
          </el-table-column>
          <el-table-column label="Y（mm）" width="120">
            <template #default="{ row }">
              <el-input-number v-model="row.y" :min="-100000" :max="100000" :precision="2" controls-position="right" size="small" style="width: 100%" />
            </template>
          </el-table-column>
          <el-table-column label="旋转" width="100">
            <template #default="{ row }">
              <el-select v-model="row.rotation" size="small">
                <el-option v-for="angle in ROTATIONS" :key="angle" :label="`${angle}°`" :value="angle" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="70">
            <template #default="{ $index }">
              <el-button link type="danger" size="small" @click="removeLine($index)">移除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <h4>加色版行</h4>
        <el-form inline class="picker-form">
          <el-form-item label="产品">
            <el-select v-model="pickerProductId" filterable clearable placeholder="选择产品" style="width: 300px" @change="loadPickerStyles">
              <el-option
                v-for="product in products"
                :key="product.productId"
                :label="`${product.productCode} ${product.productName}`"
                :value="product.productId"
              />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button :disabled="!picked.length" @click="addPicked">加入拼版</el-button>
          </el-form-item>
        </el-form>
        <el-table :data="pickerStyles" size="small" border row-key="styleId" @selection-change="onPicked">
          <el-table-column type="selection" width="50" />
          <el-table-column prop="styleNo" label="色版号" width="120" />
          <el-table-column prop="name" label="名称" min-width="120" />
          <el-table-column prop="colorNo" label="色号" width="100" />
          <el-table-column label="生效版本" width="90" align="center">
            <template #default="{ row }">V{{ row.effectiveVersionNo }}</template>
          </el-table-column>
          <el-table-column label="已在拼版" width="90" align="center">
            <template #default="{ row }">{{ hasStyle(row.styleId) ? '已在' : '—' }}</template>
          </el-table-column>
        </el-table>

        <div class="editor-footer">
          <input
            ref="quickPicker"
            type="file"
            class="quick-picker"
            :accept="DESIGN_ACCEPT.join(',')"
            @change="onQuickPick"
          />
          <el-button v-if="!hasDesign" :loading="saving" @click="pickAndSave">选图并保存</el-button>
          <el-button v-if="pendingBind" type="warning" :loading="saving" @click="retryBind">重试绑定</el-button>
          <el-button @click="cancelEdit">取消</el-button>
          <el-button type="primary" :loading="saving" :disabled="!lines.length" @click="save">保存拼版</el-button>
        </div>
      </template>
    </div>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import FilmImageUpload from './FilmImageUpload.vue'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi } from '@/api/product/film'
import type { FilmImpositionRow } from '@/api/product/film'
import {
  FilmImpositionDesignStatusEnum as designEnum,
  FilmImpositionStatusEnum as impositionStatusEnum,
} from '@/enums/product/film'

interface ProductLite { productId: number; productCode: string; productName: string }
interface LineDraft {
  styleId: number
  filmVersionId: number
  versionNo: number
  styleNo: string
  name: string
  colorNo: string
  productId: number | null
  productLabel: string
  x: number
  y: number
  rotation: number
}

/** 只收图片（owner 2026-12-09 定）；大小沿用通用附件上限，不另设口径。 */
const DESIGN_ACCEPT = ['.png', '.jpg', '.jpeg', '.tiff', '.tif']
const ROTATIONS = [0, 90, 180, 270]

const props = defineProps<{ modelValue: boolean; products: ProductLite[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; changed: [] }>()

const visible = computed({ get: () => props.modelValue, set: (value) => emit('update:modelValue', value) })
const loading = ref(false)
const saving = ref(false)
const rows = ref<FilmImpositionRow[]>([])
const editing = ref<any>(null)
const lines = ref<LineDraft[]>([])
const form = ref({ name: '', remark: '' })
const designReason = ref('')
const designFile = ref<File | null>(null)
const designPreview = ref('')
const pendingBind = ref<{ impositionId: number; revision: number; attachmentId?: number; reason?: string } | null>(null)
const bindError = ref('')
const quickPicker = ref<HTMLInputElement>()
const pickerProductId = ref<number | null>(null)
const pickerStyles = ref<any[]>([])
const picked = ref<any[]>([])

const designTagLabel = computed(() => designEnum.getLabel(editing.value?.designStatus || designEnum.NONE.value))
const designBadge = computed(() => designFile.value
  ? { type: 'primary' as const, label: '已选图（保存时绑定）' }
  : { type: designEnum.getTagProps(editing.value?.designStatus || designEnum.NONE.value).type, label: designTagLabel.value })
const hasDesign = computed(() => !!editing.value?.designFileId || !!designFile.value)
const previewUrl = computed(() => {
  const fileId = editing.value?.designFileId
  if (!fileId) return ''
  const name = String(editing.value?.designName || '')
  const type = String(editing.value?.designContentType || '')
  // 浏览器不渲染 TIFF：保留已上传记录与文件名，不伪造预览。
  if (name && !/\.(png|jpe?g)$/i.test(name)) return ''
  if (type && !['image/png', 'image/jpeg', 'image/jpg'].includes(type)) return ''
  return attachmentApi.downloadUrl(Number(fileId))
})
const displayPreview = computed(() => designPreview.value || previewUrl.value)

watch(() => props.modelValue, (open) => {
  if (open) void openDialog()
}, { immediate: true })

async function openDialog() {
  reset()
  await loadRows()
}

function reset() {
  editing.value = null
  lines.value = []
  form.value = { name: '', remark: '' }
  designReason.value = ''
  designFile.value = null
  designPreview.value = ''
  pendingBind.value = null
  bindError.value = ''
  pickerProductId.value = null
  pickerStyles.value = []
  picked.value = []
}

async function loadRows() {
  loading.value = true
  try {
    const result: any = await filmModelApi.impositions({ pageNum: 1, pageSize: 200 })
    rows.value = (result?.data?.records || []).map((row: any) => ({
      ...row,
      impositionId: Number(row.impositionId),
      revision: Number(row.revision ?? 0),
      lineCount: Number(row.lineCount ?? 0),
      productCount: Number(row.productCount ?? 0),
      designStatus: String(row.designStatus || designEnum.NONE.value),
    }))
  } catch (error: any) {
    rows.value = []
    ElMessage.warning(error?.message || '拼版列表加载失败')
  } finally {
    loading.value = false
  }
}

function startCreate() {
  designReason.value = ''
  designFile.value = null
  designPreview.value = ''
  pendingBind.value = null
  bindError.value = ''
  editing.value = {
    impositionId: null,
    impositionNo: '',
    revision: 0,
    status: impositionStatusEnum.ACTIVE.value,
    designFileId: null,
    designStatus: designEnum.NONE.value,
  }
  lines.value = []
  form.value = { name: '', remark: '' }
  pickerProductId.value = null
  pickerStyles.value = []
  picked.value = []
}

async function edit(row: FilmImpositionRow) {
  try {
    designReason.value = ''
    designFile.value = null
    designPreview.value = ''
    pendingBind.value = null
    bindError.value = ''
    const result: any = await filmModelApi.impositionDetail(row.impositionId)
    applyDetail(result?.data)
  } catch (error: any) {
    ElMessage.warning(error?.message || '拼版明细加载失败')
  }
}

function applyDetail(detail: any) {
  if (!detail) return
  editing.value = {
    impositionId: Number(detail.impositionId),
    impositionNo: String(detail.impositionNo || ''),
    revision: Number(detail.revision ?? 0),
    status: String(detail.status || impositionStatusEnum.ACTIVE.value),
    designFileId: detail.designFileId != null ? Number(detail.designFileId) : null,
    designFingerprint: detail.designFingerprint ?? null,
    designStatus: String(detail.designStatus || designEnum.NONE.value),
    designName: detail.designName || null,
    designWidth: detail.designWidth ?? null,
    designHeight: detail.designHeight ?? null,
    designContentType: detail.designContentType || null,
  }
  form.value = { name: detail.name || '', remark: detail.remark || '' }
  lines.value = (Array.isArray(detail.lines) ? detail.lines : []).map((line: any) => ({
    styleId: Number(line.styleId),
    filmVersionId: Number(line.filmVersionId),
    versionNo: Number(line.versionNo),
    styleNo: String(line.styleNo || ''),
    name: String(line.name || ''),
    colorNo: String(line.colorNo || ''),
    productId: line.productId != null ? Number(line.productId) : null,
    productLabel: [line.productCode, line.productName].filter(Boolean).join(' ') || '—',
    x: Number(line.x ?? 0),
    y: Number(line.y ?? 0),
    rotation: Number(line.rotation ?? 0),
  }))
}

async function loadPickerStyles() {
  picked.value = []
  pickerStyles.value = []
  if (!pickerProductId.value) return
  try {
    const result: any = await filmModelApi.routeFilmStyles({ productId: pickerProductId.value, pageNum: 1, pageSize: 200 })
    pickerStyles.value = result?.data?.records || []
  } catch (error: any) {
    ElMessage.warning(error?.message || '色版行加载失败')
  }
}

function hasStyle(styleId: number) {
  return lines.value.some((line) => line.styleId === Number(styleId))
}

function onPicked(selection: any[]) {
  picked.value = selection.filter((row) => !hasStyle(row.styleId))
}

function addPicked() {
  const product = props.products.find((row) => row.productId === pickerProductId.value)
  for (const style of picked.value) {
    const styleId = Number(style.styleId)
    if (!styleId || hasStyle(styleId)) continue
    lines.value.push({
      styleId,
      filmVersionId: Number(style.effectiveVersionId),
      versionNo: Number(style.effectiveVersionNo),
      styleNo: String(style.styleNo || ''),
      name: String(style.name || ''),
      colorNo: String(style.colorNo || ''),
      productId: pickerProductId.value,
      productLabel: product ? `${product.productCode} ${product.productName}` : `#${pickerProductId.value}`,
      x: 0,
      y: 0,
      rotation: 0,
    })
  }
  picked.value = []
}

function removeLine(index: number) {
  lines.value.splice(index, 1)
}

function cancelEdit() {
  reset()
}

async function save() {
  if (!lines.value.length) {
    ElMessage.warning('请至少加入一个色版行')
    return
  }
  if (lines.value.some((line) => !line.styleId || !line.filmVersionId)) {
    ElMessage.warning('拼版行缺少色版或来源版本')
    return
  }
  const selectedFile = designFile.value
  if (selectedFile && editing.value?.designFileId && !designReason.value.trim()) {
    ElMessage.warning('换图必须填写原因')
    return
  }
  pendingBind.value = null
  bindError.value = ''
  const payload = {
    name: form.value.name.trim() || undefined,
    remark: form.value.remark.trim() || undefined,
    lines: lines.value.map((line, index) => ({
      styleId: line.styleId,
      filmVersionId: line.filmVersionId,
      x: Number(line.x ?? 0),
      y: Number(line.y ?? 0),
      rotation: Number(line.rotation ?? 0),
      sortNo: index + 1,
    })),
  }
  saving.value = true
  let detail: any
  try {
    const result: any = editing.value?.impositionId
      ? await filmModelApi.updateImposition(editing.value.impositionId, {
          ...payload,
          expectedRevision: Number(editing.value.revision),
        })
      : await filmModelApi.createImposition(payload)
    detail = result?.data
    applyDetail(detail)
    await loadRows()
    emit('changed')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '拼版保存失败')
    saving.value = false
    return
  }

  if (selectedFile && detail?.impositionId) {
    let attachmentId: number | undefined
    try {
      attachmentId = await uploadDesignFile(selectedFile, Number(detail.impositionId))
      const bound: any = await filmModelApi.bindImpositionDesign(Number(detail.impositionId), {
        attachmentId,
        expectedRevision: Number(detail.revision),
        reason: designReason.value.trim() || undefined,
      })
      applyDetail(bound?.data)
      designFile.value = null
      designPreview.value = ''
      designReason.value = ''
      pendingBind.value = null
      bindError.value = ''
      ElMessage.success('拼版与拼版图已保存')
    } catch (error: any) {
      pendingBind.value = {
        impositionId: Number(detail.impositionId),
        revision: Number(detail.revision),
        attachmentId,
        reason: designReason.value.trim() || undefined,
      }
      bindError.value = `拼版已保存，但拼版图未绑定：${error?.response?.data?.message || error?.message || '请重试'}`
      ElMessage.error('拼版已保存，但拼版图未绑定')
    } finally {
      saving.value = false
    }
    return
  }

  if (detail?.designStatus === designEnum.STALE.value) {
    ElMessage.warning('版式已变化：拼版图待更新，请重新选图后保存')
  } else if (detail?.designStatus === designEnum.NONE.value) {
    ElMessage.success('拼版已保存；请选图并保存后再出片')
  } else {
    ElMessage.success('拼版已保存')
  }
  saving.value = false
}

async function uploadDesignFile(file: File, impositionId: number): Promise<number> {
  const result: any = await attachmentApi.upload(file, 'film_imposition', impositionId)
  const attachmentId = Number(result?.data)
  if (!attachmentId) throw new Error('拼版图上传未返回附件ID')
  return attachmentId
}

async function retryBind() {
  const pending = pendingBind.value
  if (!pending) return
  saving.value = true
  try {
    let attachmentId = pending.attachmentId
    if (!attachmentId) {
      if (!designFile.value) throw new Error('已选图丢失，请重新选图后保存')
      attachmentId = await uploadDesignFile(designFile.value, pending.impositionId)
      pending.attachmentId = attachmentId
    }
    const bound: any = await filmModelApi.bindImpositionDesign(pending.impositionId, {
      attachmentId,
      expectedRevision: pending.revision,
      reason: pending.reason,
    })
    applyDetail(bound?.data)
    pendingBind.value = null
    bindError.value = ''
    designFile.value = null
    designPreview.value = ''
    designReason.value = ''
    await loadRows()
    emit('changed')
    ElMessage.success('拼版图已绑定')
  } catch (error: any) {
    bindError.value = `拼版已保存，但拼版图未绑定：${error?.response?.data?.message || error?.message || '请重试'}`
    ElMessage.error('重试绑定失败')
  } finally {
    saving.value = false
  }
}

function onDesignSelected(file: File) {
  designFile.value = file
  pendingBind.value = null
  bindError.value = ''
}

function onDesignPreviewChanged(value: string) {
  designPreview.value = value
  if (!value) designFile.value = null
}

function pickAndSave() {
  if (!lines.value.length) {
    ElMessage.warning('请至少加入一个色版行')
    return
  }
  quickPicker.value?.click()
}

async function onQuickPick(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  try {
    designPreview.value = await readFileAsDataUrl(file)
    designFile.value = file
    pendingBind.value = null
    bindError.value = ''
    await save()
  } catch (error: any) {
    ElMessage.warning(error?.message || '图片读取失败，请重新选择')
  }
}

function readFileAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || ''))
    reader.onerror = () => reject(new Error('图片读取失败，请重新选择'))
    reader.readAsDataURL(file)
  })
}

async function toggleStatus(row: FilmImpositionRow) {
  const target = row.status === impositionStatusEnum.ACTIVE.value
    ? impositionStatusEnum.DISABLED.value
    : impositionStatusEnum.ACTIVE.value
  const disabling = target === impositionStatusEnum.DISABLED.value
  try {
    await ElMessageBox.confirm(
      disabling ? `停用拼版 ${row.impositionNo}？停用后不能再出片，历史片保留。` : `启用拼版 ${row.impositionNo}？`,
      disabling ? '停用拼版' : '启用拼版',
      { confirmButtonText: '确定', cancelButtonText: '取消', type: 'warning' },
    )
    const result: any = await filmModelApi.changeImpositionStatus(row.impositionId, {
      target,
      expectedRevision: Number(row.revision),
      reason: disabling ? '拼版维护停用' : '拼版维护启用',
    })
    await loadRows()
    if (editing.value?.impositionId === row.impositionId && result?.data) {
      editing.value = {
        ...editing.value,
        status: String(result.data.status || target),
        revision: Number(result.data.revision ?? editing.value.revision),
      }
    }
    emit('changed')
    ElMessage.success(disabling ? '拼版已停用' : '拼版已启用')
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(error?.response?.data?.message || error?.message || '拼版状态修改失败')
    }
  }
}

defineExpose({
  rows, editing, lines, form, previewUrl, displayPreview, designFile, designPreview,
  designBadge, hasDesign, pendingBind, bindError, loadRows, edit, startCreate, save,
  retryBind, onDesignSelected, onDesignPreviewChanged, pickAndSave, onQuickPick, addPicked,
})
</script>

<style scoped>
.imposition-maintenance { display: flex; flex-direction: column; gap: 10px; }
.maintenance-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.maintenance-table { margin-bottom: 4px; }
.header-form { margin-bottom: 0; }
.design-block { display: flex; gap: 14px; align-items: flex-start; padding: 10px; border: 1px solid var(--el-border-color-light); border-radius: 6px; }
.design-preview { flex: none; }
.design-image { width: 150px; height: 110px; border: 1px solid var(--el-border-color-light); border-radius: 4px; background: var(--el-fill-color-lighter); }
.empty-image { display: flex; align-items: center; justify-content: center; color: var(--el-text-color-secondary); font-size: 13px; }
.design-meta { display: flex; flex-direction: column; gap: 6px; min-width: 0; }
.design-status-line { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.design-reason { max-width: 360px; margin-top: 4px; }
.line-table { margin-bottom: 4px; }
.picker-form { margin-bottom: 0; }
.editor-footer { display: flex; justify-content: flex-end; gap: 8px; margin-top: 12px; }
.quick-picker { display: none; }
.danger-text { color: var(--el-color-danger); font-size: 12px; margin: 0; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
h4 { margin: 8px 0 4px; font-weight: 600; color: var(--el-text-color-primary); }
</style>
