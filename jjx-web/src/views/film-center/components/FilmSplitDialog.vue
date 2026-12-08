<template>
  <AppDialog
    v-model="visible"
    title="拆片"
    width="min(1240px, 96vw)"
    destroy-on-close
    :close-on-click-modal="false"
    @closed="reset"
  >
    <div v-loading="loading" class="split-dialog">
      <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
      <template v-if="mother">
        <el-descriptions :column="4" size="small" border class="mother-info">
          <el-descriptions-item label="母片">{{ mother.copyNo }}</el-descriptions-item>
          <el-descriptions-item label="来源">{{ motherSourceLabel }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="copyStatusEnum.getTagProps(mother.status).type">
              {{ copyStatusEnum.getLabel(mother.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="覆盖色版">{{ motherStyles.length }} 个</el-descriptions-item>
        </el-descriptions>

        <div class="split-layout">
          <section class="mother-pane">
            <h4>母片图</h4>
            <el-image
              v-if="motherImageUrl"
              :src="motherImageUrl"
              :preview-src-list="[motherImageUrl]"
              preview-teleported
              fit="contain"
              class="mother-image"
            />
            <div v-else class="mother-image mother-image-empty">母片无图</div>
            <p class="muted">
              {{ motherImageUrl ? '子片图默认从母片图在线裁剪；也可本地上传或留空（无图可拆）。' : '母片没有图，子片可本地上传，也可留空；无图不阻断拆片。' }}
            </p>
            <p class="muted">拆片只拆实物片：不校验档案归属，子片不建 film 档案，档案层保持不变。</p>
          </section>

          <section class="children-pane">
            <div class="children-head">
              <h4>子片（{{ children.length }}）</h4>
              <el-button size="small" @click="addChild">加一个子片</el-button>
            </div>
            <div v-for="(child, index) in children" :key="index" class="child-card">
              <div class="child-head">
                <strong>子片 {{ index + 1 }}</strong>
                <span class="muted">片号保存后生成</span>
                <el-button v-if="children.length > 1" link type="danger" size="small" @click="removeChild(index)">移除</el-button>
              </div>
              <div class="child-image-row">
                <FilmImageUpload
                  v-model="child.image"
                  compact
                  accept="image/png,image/jpeg,image/tiff"
                  choose-label="上传"
                  replace-label="换图"
                  @update:model-value="(value: string) => onImageChanged(index, value)"
                />
                <el-tag size="small" :type="childSourceTag(child).type">{{ childSourceTag(child).label }}</el-tag>
                <el-button link type="primary" size="small" :disabled="!motherImageUrl" @click="openCrop(index)">裁剪</el-button>
                <el-button link type="danger" size="small" :disabled="!child.image" @click="clearImage(index)">清除</el-button>
              </div>
              <div class="child-styles">
                <el-select
                  v-model="child.styleIds"
                  multiple
                  filterable
                  collapse-tags
                  collapse-tags-tooltip
                  placeholder="选择本子片覆盖的色版（同一色版只能给一个子片）"
                  style="width: 100%"
                >
                  <el-option
                    v-for="style in assignableStyles(index)"
                    :key="style.styleId"
                    :label="styleLabel(style)"
                    :value="style.styleId"
                  />
                </el-select>
                <p v-if="!child.styleIds.length" class="danger-text">请至少选择一个色版。</p>
              </div>
            </div>
          </section>
        </div>

        <div class="split-summary">
          <span>拆出张数：<strong>{{ children.length }}</strong></span>
          <span>母片剩余色版：<strong>{{ remainingCount }}</strong></span>
          <span>拆后状态：<strong>{{ predictedStatusLabel }}</strong></span>
          <span v-if="crossProducts.length > 1" class="warn">跨 {{ crossProducts.length }} 个产品，确认时会提示</span>
        </div>
        <el-alert
          v-if="duplicateStyles.length"
          :title="`同一色版不能分配给多个子片：${duplicateStyleLabels.join('、')}`"
          type="warning"
          :closable="false"
          show-icon
        />
      </template>
    </div>
    <template #footer>
      <el-button :disabled="saving" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="!canSubmit" @click="submit">确认拆片</el-button>
    </template>

    <FilmImageCropDialog
      v-model="cropVisible"
      :source="motherImageUrl"
      :row-key="cropIndex"
      :row-label="cropIndex == null ? '' : `子片 ${cropIndex + 1}`"
      @confirm="onCropConfirm"
    />
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import FilmImageUpload from './FilmImageUpload.vue'
import FilmImageCropDialog from './FilmImageCropDialog.vue'
import type { FilmCropResult } from './filmImageCrop'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi } from '@/api/product/film'
import { FilmCopyStatusEnum as copyStatusEnum } from '@/enums/product/film'

interface SplitStyle {
  styleId: number
  styleNo: string
  name?: string | null
  colorNo?: string | null
  productId?: number | null
}
interface SplitMother {
  copyId: number
  copyNo: string
  status: string
  revision: number
  filmId?: number | null
  impositionNo?: string | null
  filmNo?: string | null
  designFileId?: number | null
  covers?: { styleId: number; productId?: number; productCode?: string | null; productName?: string | null }[]
  styles?: SplitStyle[]
}
interface ChildDraft {
  styleIds: number[]
  image: string
  designSource: string
  sourceType: 'NONE' | 'CROP' | 'UPLOAD'
}

const props = defineProps<{ modelValue: boolean; copy: SplitMother | null }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; split: [result: any] }>()

const visible = computed({ get: () => props.modelValue, set: (value) => emit('update:modelValue', value) })
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const mother = ref<SplitMother | null>(null)
const children = ref<ChildDraft[]>([])
const cropVisible = ref(false)
const cropIndex = ref<number | null>(null)
let operationId = ''

const motherStyles = computed(() => (mother.value?.styles || []).map((style) => ({
  ...style,
  styleId: Number(style.styleId),
  styleNo: String(style.styleNo || ''),
})))
const motherImageUrl = computed(() => mother.value?.designFileId
  ? attachmentApi.downloadUrl(Number(mother.value.designFileId))
  : '')
const motherSourceLabel = computed(() => {
  if (mother.value?.impositionNo) return `拼版 ${mother.value.impositionNo}`
  return mother.value?.filmNo ? `档案 ${mother.value.filmNo}` : '实物片'
})
const assignedStyleIds = computed(() => {
  const ids = new Set<number>()
  for (const child of children.value) for (const id of child.styleIds) ids.add(id)
  return ids
})
const remainingCount = computed(() => motherStyles.value.filter((style) => !assignedStyleIds.value.has(style.styleId)).length)
const predictedStatus = computed(() => remainingCount.value === 0
  ? copyStatusEnum.EXHAUSTED.value
  : copyStatusEnum.REMAINING.value)
const predictedStatusLabel = computed(() => copyStatusEnum.getLabel(predictedStatus.value))
const crossProducts = computed(() => {
  const products = new Set<number>()
  for (const child of children.value)
    for (const styleId of child.styleIds) {
      const style = motherStyles.value.find((row) => row.styleId === styleId)
      if (style?.productId) products.add(Number(style.productId))
    }
  return Array.from(products)
})
const duplicateStyles = computed(() => {
  const counts = new Map<number, number>()
  for (const child of children.value)
    for (const id of child.styleIds) counts.set(id, (counts.get(id) || 0) + 1)
  return Array.from(counts.entries()).filter(([, count]) => count > 1).map(([id]) => id)
})
const duplicateStyleLabels = computed(() => duplicateStyles.value.map((id) => {
  const style = motherStyles.value.find((row) => row.styleId === id)
  return style ? `${style.styleNo} ${style.name || ''}`.trim() : `#${id}`
}))

watch(() => props.modelValue, (open) => {
  if (open) void load()
}, { immediate: true })

function reset() {
  loading.value = false
  saving.value = false
  error.value = ''
  mother.value = null
  children.value = []
  cropVisible.value = false
  cropIndex.value = null
  operationId = ''
}

async function load() {
  reset()
  const copyId = Number(props.copy?.copyId || 0)
  if (!copyId) {
    error.value = '缺少母片'
    return
  }
  loading.value = true
  try {
    const result: any = await filmModelApi.copyEngineering(copyId)
    const detail = result?.data
    if (!detail) throw new Error('母片不存在')
    if (![copyStatusEnum.AVAILABLE.value, copyStatusEnum.REMAINING.value].includes(detail.status)) {
      throw new Error('只有可用或剩余可用的片可以拆片')
    }
    mother.value = {
      ...detail,
      copyId: Number(detail.copyId || copyId),
      copyNo: String(detail.copyNo || props.copy?.copyNo || ''),
      status: String(detail.status),
      revision: Number(detail.revision ?? props.copy?.revision ?? 0),
      impositionNo: detail.impositionNo || props.copy?.impositionNo || null,
      filmNo: detail.film?.filmNo || props.copy?.filmNo || null,
      styles: (detail.styles || []).map((style: any) => ({
        ...style,
        styleId: Number(style.styleId),
      })),
    }
    if (!mother.value?.styles?.length) error.value = '母片没有覆盖色版，不能拆片'
    children.value = [emptyChild()]
    operationId = newOperationId()
  } catch (cause: any) {
    error.value = cause?.response?.data?.message || cause?.message || '母片读取失败'
  } finally {
    loading.value = false
  }
}

function emptyChild(): ChildDraft {
  return { styleIds: [], image: '', designSource: '', sourceType: 'NONE' }
}

function addChild() {
  children.value.push(emptyChild())
}

function removeChild(index: number) {
  children.value.splice(index, 1)
}

function assignableStyles(index: number) {
  const used = new Set<number>()
  children.value.forEach((child, childIndex) => {
    if (childIndex !== index) child.styleIds.forEach((id) => used.add(id))
  })
  return motherStyles.value.filter((style) => !used.has(style.styleId))
}

function coverOf(style: SplitStyle) {
  return (mother.value?.covers || props.copy?.covers || []).find((cover) => Number(cover.styleId) === style.styleId)
}

function styleLabel(style: SplitStyle) {
  const cover = coverOf(style)
  const product = [cover?.productCode, cover?.productName].filter(Boolean).join(' ')
    || (style.productId ? `#${style.productId}` : '')
  return [style.styleNo, style.name, style.colorNo, product].filter(Boolean).join(' · ')
}

function childSourceTag(child: ChildDraft) {
  if (child.sourceType === 'CROP') return { label: '母图裁剪', type: 'success' as const }
  if (child.sourceType === 'UPLOAD') return { label: '本地上传', type: 'primary' as const }
  return { label: '未裁剪/无图', type: 'info' as const }
}

function onImageChanged(index: number, value: string) {
  const child = children.value[index]
  if (!child) return
  child.image = value || ''
  if (child.image) {
    child.sourceType = 'UPLOAD'
    child.designSource = JSON.stringify({ source: 'UPLOAD' })
  } else {
    child.sourceType = 'NONE'
    child.designSource = ''
  }
}

function clearImage(index: number) {
  const child = children.value[index]
  if (!child) return
  child.image = ''
  child.designSource = ''
  child.sourceType = 'NONE'
}

function openCrop(index: number) {
  if (!motherImageUrl.value) {
    ElMessage.warning('母片没有图，不能裁剪；可直接本地上传或留空')
    return
  }
  cropIndex.value = index
  cropVisible.value = true
}

function onCropConfirm(result: FilmCropResult) {
  const index = Number(result.rowKey)
  const child = children.value[index]
  if (!child) return
  child.image = result.image
  child.sourceType = 'CROP'
  child.designSource = JSON.stringify({
    source: 'CROP',
    motherCopyId: Number(mother.value?.copyId || props.copy?.copyId || 0),
    motherFileId: mother.value?.designFileId != null ? Number(mother.value.designFileId) : null,
    x: result.rect.x,
    y: result.rect.y,
    width: result.rect.width,
    height: result.rect.height,
  })
  cropVisible.value = false
}

const canSubmit = computed(() => {
  if (loading.value || saving.value || !!error.value || !mother.value) return false
  if (!children.value.length) return false
  if (duplicateStyles.value.length) return false
  return children.value.every((child) => child.styleIds.length > 0)
})

async function submit() {
  if (!canSubmit.value || !mother.value) return
  const styleIds = new Set(motherStyles.value.map((style) => style.styleId))
  for (const child of children.value)
    for (const id of child.styleIds)
      if (!styleIds.has(id)) {
        ElMessage.warning('子片包含母片未覆盖的色版，请刷新后重试')
        return
      }
  if (crossProducts.value.length > 1) {
    try {
      await ElMessageBox.confirm(
        `本次拆出的子片覆盖 ${crossProducts.value.length} 个产品。拆片属实物层，跨产品不阻断；确认继续？`,
        '跨产品拆片',
        { confirmButtonText: '继续拆片', cancelButtonText: '取消', type: 'warning' },
      )
    } catch {
      return
    }
  }
  saving.value = true
  try {
    const payload = {
      expectedRevision: Number(mother.value.revision),
      operationId: operationId || newOperationId(),
      children: children.value.map((child) => ({
        styleIds: [...child.styleIds],
        designImage: child.image || undefined,
        designSource: child.designSource || undefined,
      })),
    }
    const result: any = await filmModelApi.splitPhysical(Number(mother.value.copyId), payload)
    ElMessage.success(`拆片完成，生成 ${result?.data?.childCopyIds?.length ?? children.value.length} 张子片`)
    emit('split', result?.data)
    visible.value = false
  } catch (cause: any) {
    ElMessage.error(cause?.response?.data?.message || cause?.message || '拆片失败')
  } finally {
    saving.value = false
  }
}

function newOperationId(): string {
  return 'split-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
}

defineExpose({
  mother,
  children,
  motherStyles,
  motherImageUrl,
  remainingCount,
  predictedStatus,
  duplicateStyles,
  canSubmit,
  load,
  addChild,
  removeChild,
  assignableStyles,
  openCrop,
  onCropConfirm,
  submit,
})
</script>

<style scoped>
.split-dialog { display: flex; flex-direction: column; gap: 12px; }
.mother-info { margin-bottom: 2px; }
.split-layout { display: grid; grid-template-columns: 320px minmax(0, 1fr); gap: 16px; align-items: start; }
.mother-pane, .children-pane { min-width: 0; }
.mother-image { width: 100%; height: 240px; border: 1px solid var(--el-border-color-light); border-radius: 6px; background: var(--el-fill-color-lighter); }
.mother-image-empty { display: flex; align-items: center; justify-content: center; color: var(--el-text-color-secondary); }
.children-head { display: flex; align-items: center; justify-content: space-between; }
.child-card { border: 1px solid var(--el-border-color); border-radius: 6px; padding: 10px 12px; margin-bottom: 10px; background: var(--el-fill-color-blank); }
.child-head { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.child-image-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 8px; }
.child-styles { display: flex; flex-direction: column; gap: 4px; }
.split-summary { display: flex; flex-wrap: wrap; gap: 18px; padding: 10px 12px; background: var(--el-fill-color-light); border-radius: 6px; font-size: 13px; }
.danger-text { margin: 2px 0 0; color: var(--el-color-danger); font-size: 12px; }
.warn { color: var(--el-color-warning); }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
h4 { margin: 0 0 8px; font-weight: 600; color: var(--el-text-color-primary); }
@media (max-width: 900px) { .split-layout { grid-template-columns: 1fr; } }
</style>
