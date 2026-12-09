<template>
  <div class="film-image-upload" :class="{ compact }">
    <el-image
      v-if="modelValue"
      :src="modelValue"
      :preview-src-list="[modelValue]"
      preview-teleported
      fit="contain"
      class="image-preview"
    />
    <el-upload
      ref="upload"
      :auto-upload="false"
      :show-file-list="false"
      :accept="accept"
      :disabled="disabled"
      :on-change="onChange"
    >
      <el-button :link="compact" type="primary" :size="compact ? 'small' : 'default'" :disabled="disabled">
        {{ modelValue ? replaceLabel : chooseLabel }}
      </el-button>
    </el-upload>
    <span v-if="fileName" class="picked" :title="fileName">已选：{{ fileName }}</span>
    <el-button v-if="modelValue || fileName" link type="danger" size="small" :disabled="disabled" @click="remove">移除</el-button>
    <slot />
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadFile, UploadInstance } from 'element-plus'

const props = withDefaults(defineProps<{
  modelValue: string
  compact?: boolean
  disabled?: boolean
  chooseLabel?: string
  replaceLabel?: string
  /** 可接受的图片类型；默认任意图片，拆片子片图只收 PNG/JPG/TIFF。 */
  accept?: string
}>(), { compact: false, disabled: false, chooseLabel: '上传', replaceLabel: '换图', accept: 'image/*' })
const emit = defineEmits<{ 'update:modelValue': [value: string]; select: [file: File] }>()
const upload = ref<UploadInstance>()
const fileName = ref('')
let selection = 0

// 图片仍只保存在前端 mock；序号防止移除、换图或关闭弹窗后旧读取结果回填。
function onChange(file: UploadFile) {
  if (props.disabled) return
  const raw = file.raw
  if (!raw) return
  emit('select', raw)
  upload.value?.clearFiles()
  const current = ++selection
  const reader = new FileReader()
  fileName.value = raw.name
  reader.onload = () => {
    if (current === selection) emit('update:modelValue', String(reader.result || ''))
  }
  reader.onerror = () => {
    if (current !== selection) return
    fileName.value = ''
    ElMessage.warning('图片读取失败，请重新选择')
  }
  reader.readAsDataURL(raw)
}

function remove() {
  selection += 1
  fileName.value = ''
  emit('update:modelValue', '')
}

watch(() => props.modelValue, (value) => {
  if (!value) {
    selection += 1
    fileName.value = ''
  }
})
onBeforeUnmount(() => { selection += 1 })
</script>

<style scoped>
.film-image-upload { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; min-width: 0; }
.image-preview { width: 96px; height: 72px; flex-shrink: 0; border: 1px solid var(--el-border-color-light); border-radius: 4px; }
.picked { color: var(--el-text-color-secondary); font-size: 12px; overflow-wrap: anywhere; max-width: 100%; }
.compact { justify-content: center; gap: 4px; }
.compact .image-preview { width: 40px; height: 40px; }
.compact .picked { flex-basis: 100%; }
</style>
