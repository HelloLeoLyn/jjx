<template>
  <AppDialog
    class="film-input-dialog"
    v-model="visibleProxy"
    :title="title"
    width="min(1180px, 96vw)"
    append-to-body
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-form size="large" label-width="110px">
      <el-form-item v-if="mode === 'create'" label="产品" required>
        <el-select
          :model-value="productCode"
          popper-class="film-input-options"
          filterable
          :loading="candidatesLoading"
          :disabled="disabled"
          placeholder="选一个尚未建立菲林规范的产品"
          style="width: 100%"
          @update:model-value="onProductChange"
        >
          <el-option
            v-for="candidate in candidates"
            :key="candidate.code"
            :label="`${candidate.code} ${candidate.name}`"
            :value="candidate.code"
          />
        </el-select>
        <el-alert
          v-if="archivedProduct"
          class="archive-alert"
          type="error"
          :closable="false"
          show-icon
          :title="`${archivedProduct.code} ${archivedProduct.name}：${ARCHIVED_PRODUCT_MESSAGE}；请到右侧色版明细继续维护。`"
        />
      </el-form-item>
      <el-form-item label="菲林名称">
        <el-input
          :model-value="filmName"
          :maxlength="filmNameMaxLength"
          :disabled="disabled"
          placeholder="默认取产品名称"
          @update:model-value="emit('update:filmName', $event)"
        />
      </el-form-item>
      <el-form-item label="完整设计图" :required="mode === 'create'">
        <FilmImageUpload
          :model-value="designImage"
          :disabled="disabled"
          choose-label="选择设计图"
          replace-label="重新上传"
          @update:model-value="onDesignImage"
        >
          <span v-if="mode === 'create'" class="muted">母图必填；可对每个色版从母图框选裁剪图案</span>
        </FilmImageUpload>
      </el-form-item>
      <el-form-item label="色版行" required>
        <FilmStyleRowsEditor
          :rows="rows"
          :design-image="designImage"
          :disabled="disabled"
          @copy="emit('copy', $event)"
          @remove="emit('remove', $event)"
          @crop="emit('crop', $event)"
          @remove-image="emit('remove-image', $event)"
          @color-change="emit('color-change', $event)"
        />
        <div class="create-add-row">
          <el-button size="large" :disabled="disabled" @click="emit('add')">+ 加一行</el-button>
          <el-button size="large" :disabled="disabled" @click="pickVisibleProxy = true">从色版库挑选</el-button>
          <el-button size="large" :disabled="disabled" @click="batchVisibleProxy = true">批量上传图片</el-button>
        </div>
      </el-form-item>
    </el-form>
    <p class="table-note"><slot name="note" /></p>
    <FilmStylePickerDialog
      v-model="pickVisibleProxy"
      :selected-ids="selectedStyleIds"
      :product-id="pickerProductId"
      @pick="emit('pick', $event)"
    />
    <FilmBatchImagesDialog
      v-model="batchVisibleProxy"
      :rows="rows"
      :images="batchImages"
      @apply="emit('apply-batch', $event)"
    />
    <FilmImageCropDialog
      v-model="cropVisibleProxy"
      :source="designImage"
      :row-key="cropRowKey"
      :row-label="cropRowLabel"
      @confirm="emit('crop-confirm', $event)"
    />
    <template #footer>
      <slot name="footer" />
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import './filmFormControls.css'
import { computed } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import FilmImageUpload from './FilmImageUpload.vue'
import FilmStyleRowsEditor from './FilmStyleRowsEditor.vue'
import FilmStylePickerDialog from './FilmStylePickerDialog.vue'
import FilmBatchImagesDialog from './FilmBatchImagesDialog.vue'
import FilmImageCropDialog from './FilmImageCropDialog.vue'
import type { FilmStyleLibraryRow } from '@/api/product/film'
import type { FilmBatchImage } from '../mock'
import type { FilmCropResult } from './filmImageCrop'
import { ARCHIVED_PRODUCT_MESSAGE } from './filmSpecEditor'
import type { FilmSpecMode, FilmSpecProductCandidate, FilmStyleEditorRow } from './filmSpecEditor'

/**
 * 新建菲林规范 / 编辑菲林规范共用弹窗：
 * 表单、色版行表格、加行/挑选/批量图工具栏与图片操作（设计图、裁剪、行图片）都在这里，
 * 两个入口只保留各自的提交语义（建档发布 V1 / 保存草稿、定版发布、放弃草稿）。
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  mode: FilmSpecMode
  filmName: string
  designImage: string
  rows: FilmStyleEditorRow[]
  disabled?: boolean
  productCode?: string
  candidates?: FilmSpecProductCandidate[]
  candidatesLoading?: boolean
  archivedProduct?: FilmSpecProductCandidate | null
  pickVisible?: boolean
  batchVisible?: boolean
  cropVisible?: boolean
  batchImages?: FilmBatchImage[]
  selectedStyleIds?: number[]
  pickerProductId?: number | null
  cropRowKey?: number | string | null
  cropRowLabel?: string
}>(), {
  disabled: false,
  productCode: '',
  candidates: () => [],
  candidatesLoading: false,
  archivedProduct: null,
  pickVisible: false,
  batchVisible: false,
  cropVisible: false,
  batchImages: () => [],
  selectedStyleIds: () => [],
  pickerProductId: null,
  cropRowKey: null,
  cropRowLabel: '当前行',
})

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'update:filmName': [value: string]
  'update:designImage': [value: string]
  'update:productCode': [value: string]
  'update:pickVisible': [value: boolean]
  'update:batchVisible': [value: boolean]
  'update:cropVisible': [value: boolean]
  'product-change': [value: string]
  add: []
  copy: [row: FilmStyleEditorRow]
  remove: [index: number]
  'remove-image': [row: FilmStyleEditorRow]
  crop: [row: FilmStyleEditorRow]
  'color-change': [row: FilmStyleEditorRow]
  pick: [rows: FilmStyleLibraryRow[]]
  'apply-batch': [images: FilmBatchImage[]]
  'crop-confirm': [result: FilmCropResult]
}>()

const title = computed(() => (props.mode === 'create' ? '新建菲林规范' : '编辑菲林规范'))
const filmNameMaxLength = computed(() => (props.mode === 'create' ? 100 : 200))
const visibleProxy = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})
const pickVisibleProxy = computed({
  get: () => props.pickVisible ?? false,
  set: (value: boolean) => emit('update:pickVisible', value),
})
const batchVisibleProxy = computed({
  get: () => props.batchVisible ?? false,
  set: (value: boolean) => emit('update:batchVisible', value),
})
const cropVisibleProxy = computed({
  get: () => props.cropVisible ?? false,
  set: (value: boolean) => emit('update:cropVisible', value),
})

function onProductChange(value: string) {
  emit('update:productCode', value)
  emit('product-change', value)
}

function onDesignImage(value: string) {
  emit('update:designImage', value)
}
</script>

<style scoped>
.archive-alert {
  margin-top: 8px;
}
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
