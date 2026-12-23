<template>
  <el-table :data="rows" size="large" border row-key="key" class="create-style-table">
    <el-table-column label="预览" width="76" align="center">
      <template #default="{ row }">
        <div v-if="row.image" class="style-image-preview">
          <el-image
            :src="row.image"
            :preview-src-list="[row.image]"
            preview-teleported
            fit="contain"
            class="style-thumb"
          />
        </div>
        <span v-else class="muted">未上传</span>
      </template>
    </el-table-column>
    <el-table-column label="印刷方向" width="110">
      <template #default="{ row }">
        <el-select
          :model-value="directionOf(row)"
          popper-class="film-input-options"
          size="large"
          :disabled="disabled"
          clearable
          placeholder="正印 / 反印"
          @update:model-value="onDirectionChange(row, $event)"
        >
          <el-option label="正印" value="正印" />
          <el-option label="反印" value="反印" />
        </el-select>
      </template>
    </el-table-column>

    <el-table-column label="色号" min-width="210">
      <template #default="{ row }">
        <ColorCodePicker
          v-model="row.colorNo"
          allow-manual
          size="large"
          :disabled="disabled"
          placeholder="选择色号或手工输入"
          @update:model-value="onColorChange(row)"
          @pick="onColorPick(row, $event)"
        />
      </template>
    </el-table-column>
    <el-table-column label="名称" min-width="165">
      <template #default="{ row }">
        <!-- <el-tag v-if="row.styleId" size="large" type="info">库中复制</el-tag> -->
        <el-input
          v-model="row.name"
          size="large"
          :disabled="disabled"
          placeholder="必填，例如：覆黑"
        />
      </template>
    </el-table-column>
    <el-table-column label="目数" min-width="120">
      <template #default="{ row }">
        <el-input-number
          v-model="row.mesh"
          size="large"
          :min="0"
          :max="10000"
          :disabled="disabled"
          controls-position="right"
          style="width: 100%"
        />
      </template>
    </el-table-column>
    <el-table-column label="印刷说明" min-width="210">
      <template #default="{ row }">
        <!-- <div v-if="coPlateSummary(row)" class="co-plate-summary">共版：{{ coPlateSummary(row) }}</div> -->
        <el-button
          link
          type="primary"
          size="small"
          class="print-desc-trigger"
          :disabled="disabled"
          :title="printSummary(row)"
          @click="openPrintDescription(row)"
          >{{ printSummary(row) }}</el-button
        >
      </template>
    </el-table-column>
    <el-table-column label="操作" width="270" align="center" fixed="right">
      <template #default="{ row, $index }">
        <FilmStyleImageActions
          :key="`image-${row.key}-${row.imageRevision || 0}`"
          :model-value="row.image"
          :disabled="disabled"
          :can-crop="showCrop && Boolean(designImage)"
          @update:model-value="row.image = $event"
          @preview="previewImage = row.image"
          @remove="emit('remove-image', row)"
          @crop="emit('crop', row)"
        />
        <template v-if="showActions">
          <el-button
            link
            :type="row.coPlateGroupId || hasPendingCoPlate(row) ? 'success' : 'primary'"
            size="small"
            :disabled="disabled"
            :title="coPlateTitle(row)"
            @click="emit('co-plate', row)"
            >共版</el-button
          >
          <el-button
            link
            type="primary"
            size="small"
            :disabled="disabled"
            @click="emit('copy', row)"
            >复制</el-button
          >
          <el-button
            link
            type="danger"
            size="small"
            :disabled="disabled"
            @click="emit('remove', $index)"
            >删行</el-button
          >
          <div v-if="hasPendingCoPlate(row)" class="co-plate-summary pending-co-plate">
            共版：{{ pendingCoPlateLabel(row) }}（保存后生效）
          </div>
        </template>
      </template>
    </el-table-column>
  </el-table>
  <el-image-viewer
    v-if="previewImage"
    :url-list="[previewImage]"
    teleported
    @close="previewImage = ''"
  />
  <FilmPrintDescriptionDialog
    :model-value="printDialogVisible"
    :print-method="editingRow?.printMethod"
    :print-options="editingRow?.printOptions"
    :note="editingRow?.surface"
    :disabled="disabled"
    @update:model-value="printDialogVisible = $event"
    @save="applyPrintDescription"
  />
</template>

<script setup lang="ts">
import { ref } from 'vue'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import type { ColorSample } from '@/api/engineering/colorSample'
import { printMethodText, readPrintRequirements } from '@/utils/printRequirements'
import FilmStyleImageActions from './FilmStyleImageActions.vue'
import FilmPrintDescriptionDialog from './FilmPrintDescriptionDialog.vue'
import { filmStyleNameFromColorGroups, type FilmStyleEditorRow } from './filmSpecEditor'

export type { FilmStyleEditorRow } from './filmSpecEditor'

/**
 * 新建菲林规范 / 编辑菲林规范共用的色版行编辑表格。
 * 列顺序固定为：预览 / 印刷方向 / 名称 / 色号 / 目数 / 印刷说明 / 操作。
 * 印刷方式、工艺要求、备注统一收进「印刷说明」弹窗，保存只回写当前行，提交由父级统一处理。
 */
const props = withDefaults(
  defineProps<{
    rows: FilmStyleEditorRow[]
    designImage?: string
    disabled?: boolean
    showActions?: boolean
    showCrop?: boolean
  }>(),
  { designImage: '', disabled: false, showActions: true, showCrop: true }
)

const emit = defineEmits<{
  copy: [row: FilmStyleEditorRow]
  remove: [index: number]
  'remove-image': [row: FilmStyleEditorRow]
  crop: [row: FilmStyleEditorRow]
  'color-change': [row: FilmStyleEditorRow]
  'co-plate': [row: FilmStyleEditorRow]
}>()

const previewImage = ref('')
const printDialogVisible = ref(false)
const editingRow = ref<FilmStyleEditorRow | null>(null)

function directionOf(row: FilmStyleEditorRow): string {
  return readPrintRequirements(row.printOptions, row.printMethod).direction
}

/** 印刷方向沿用 printOptions.direction；旧版把方向存在 printSide 的记录迁移后清掉旧方向值。 */
function onDirectionChange(row: FilmStyleEditorRow, value: string | undefined | null) {
  const direction = String(value || '')
  const requirements = readPrintRequirements(row.printOptions, row.printMethod)
  const nextOptions =
    direction || requirements.tags.length
      ? JSON.stringify({ direction, tags: requirements.tags })
      : ''
  row.printOptions = nextOptions
  if (['正印', '反印'].includes(row.printMethod || '')) row.printMethod = ''
  autoNameIfEmpty(row)
}

/** 名称只在空时带入；已有名称（自动或手改）不覆盖。 */
function autoNameIfEmpty(row: FilmStyleEditorRow) {
  if (String(row.name || '').trim()) return
  const name = filmStyleNameFromColorGroups(directionOf(row), row.colorGroups)
  if (name) row.name = name
}

/** 色号变化先清掉上一次色组，随后由 pick 写入本次档案色组；手工输入/清空不会带入旧色组。 */
function onColorChange(row: FilmStyleEditorRow) {
  row.colorGroups = []
  emit('color-change', row)
}

function onColorPick(row: FilmStyleEditorRow, sample: ColorSample) {
  row.colorGroups = Array.isArray(sample.groups) ? [...sample.groups] : []
  autoNameIfEmpty(row)
}

function printSummary(row: FilmStyleEditorRow): string {
  const method = printMethodText(row.printMethod)
  const requirements = readPrintRequirements(row.printOptions, row.printMethod)
  return [method, requirements.tags.join('、')].filter(Boolean).join(' · ') || '设置'
}

function hasPendingCoPlate(row: FilmStyleEditorRow): boolean {
  return row.coPlateTargetStyleId != null || row.coPlateTargetRowKey != null
}

function pendingCoPlateLabel(row: FilmStyleEditorRow): string {
  if (row.coPlateTargetLabel) return row.coPlateTargetLabel
  return row.coPlateTargetStyleId != null ? '已选色版' : '本弹窗色版行'
}

function coPlateSummary(row: FilmStyleEditorRow): string {
  if (hasPendingCoPlate(row)) return pendingCoPlateLabel(row)
  if (!row.coPlateGroupId) return ''
  const label = String(row.coPlateLabel || '').trim()
  if (!label) return '已设置'
  const own = String(row.styleNo || '').trim()
  const others = label
    .split('、')
    .map((item) => item.trim())
    .filter((item) => item && item !== own)
  return others.length ? others.join('、') : '已设置'
}

function coPlateTitle(row: FilmStyleEditorRow): string {
  const summary = coPlateSummary(row)
  if (summary) return hasPendingCoPlate(row) ? `共版：${summary}（保存后生效）` : `共版：${summary}`
  return row.styleId ? '选择已有色版共版' : '选择已有色版或本弹窗其他色版行共版'
}

function openPrintDescription(row: FilmStyleEditorRow) {
  if (props.disabled) return
  editingRow.value = row
  printDialogVisible.value = true
}

function applyPrintDescription(value: { printMethod: string; printOptions: string; note: string }) {
  const row = editingRow.value
  if (!row) return
  const target = props.rows.find((item) => item.key === row.key)
  if (!target) return
  target.printMethod = value.printMethod
  target.printOptions = value.printOptions || undefined
  target.surface = value.note
}
</script>

<style scoped>
.create-style-table {
  width: 100%;
  min-width: 0;
}
/* 操作列的图片菜单浮层不能被单元格裁掉。 */
.create-style-table :deep(.el-table__cell),
.create-style-table :deep(.cell) {
  overflow: visible;
}
.create-style-table :deep(.el-input),
.create-style-table :deep(.el-select),
.create-style-table :deep(.el-input-number) {
  width: 100%;
}
.print-desc-trigger {
  height: auto;
  padding: 0;
  white-space: normal;
  text-align: left;
  line-height: 20px;
}
.co-plate-summary {
  color: var(--el-color-success);
  font-size: 12px;
  line-height: 18px;
  margin-bottom: 2px;
  word-break: break-word;
}
.pending-co-plate {
  margin: 2px 0 0;
}
.ink-history-current {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}
.ink-history-current.is-pickable {
  color: var(--el-color-primary);
  cursor: pointer;
}
.style-image-preview {
  position: relative;
  width: 48px;
  height: 48px;
  margin: 0 auto;
}
.style-thumb {
  width: 48px;
  height: 48px;
  border-radius: 4px;
  border: 1px solid var(--el-border-color-light);
}
.style-thumb-remove {
  position: absolute;
  top: -7px;
  right: -7px;
  width: 18px;
  height: 18px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: var(--el-color-danger);
  color: #fff;
  font-size: 13px;
  line-height: 18px;
  cursor: pointer;
}
.style-thumb-remove:hover {
  background: var(--el-color-danger-dark-2);
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
