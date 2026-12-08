<template>
  <div class="film-style-image-actions">
    <el-upload
      ref="upload"
      :auto-upload="false"
      :show-file-list="false"
      accept="image/*"
      :disabled="disabled"
      :on-change="onChange"
    >
      <el-button link type="primary" size="small" :disabled="disabled">
        {{ modelValue ? replaceLabel : chooseLabel }}
      </el-button>
    </el-upload>
    <el-button link type="primary" size="small" :disabled="disabled || !modelValue" @click="emit('preview')">预览</el-button>
    <el-button link type="danger" size="small" :disabled="disabled || !modelValue" @click="emit('remove')">删除</el-button>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadFile, UploadInstance } from 'element-plus'

/**
 * 新建菲林 / 新建色版行的图片操作（任务码 dev-20261208-132）。
 * 上传/换图、预览、删除统一收在「操作」列；图片本身只在左侧「图片预览」列只读展示，
 * 缩略图右上角 × 是删除的另一入口。图片仍是随单上传的本地读取结果，不在这里落库。
 */
const props = withDefaults(defineProps<{
  modelValue: string
  disabled?: boolean
  chooseLabel?: string
  replaceLabel?: string
}>(), { disabled: false, chooseLabel: '上传', replaceLabel: '换图' })

const emit = defineEmits<{
  'update:modelValue': [value: string]
  preview: []
  remove: []
}>()

const upload = ref<UploadInstance>()
let selection = 0

// 序号防止换图、删除或关闭弹窗后旧的 FileReader 结果回填缩略图。
function onChange(file: UploadFile) {
  const raw = file.raw
  if (!raw) return
  upload.value?.clearFiles()
  const current = ++selection
  const reader = new FileReader()
  reader.onload = () => {
    if (current === selection) emit('update:modelValue', String(reader.result || ''))
  }
  reader.onerror = () => {
    if (current !== selection) return
    ElMessage.warning('图片读取失败，请重新选择')
  }
  reader.readAsDataURL(raw)
}

watch(() => props.modelValue, (value) => {
  if (!value) selection += 1
})
onBeforeUnmount(() => { selection += 1 })
</script>

<style scoped>
.film-style-image-actions {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 2px;
}
.film-style-image-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
</style>
