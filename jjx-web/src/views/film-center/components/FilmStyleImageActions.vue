<template>
  <div class="film-style-image-actions">
    <input
      ref="fileInput"
      class="image-file-input"
      type="file"
      accept="image/*"
      :disabled="disabled"
      @change="onFileChange"
    />
    <el-button link type="primary" size="small" :disabled="disabled" @click.stop="menuVisible = !menuVisible">图片</el-button>
    <div v-show="menuVisible" class="image-menu" @click.stop>
      <button type="button" class="image-menu-item" :disabled="disabled" @click="chooseFile">上传或换图</button>
      <button type="button" class="image-menu-item" :disabled="disabled || !modelValue" @click="preview">预览</button>
      <button type="button" class="image-menu-item is-danger" :disabled="disabled || !modelValue" @click="remove">删除</button>
      <button type="button" class="image-menu-item" :disabled="disabled || !canCrop" @click="crop">从母图裁剪</button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'

/**
 * 色版行图片单一入口（任务码 dev-20261208-141）：
 * 操作列只保留「图片」一个动作，上传或换图/预览/删除/从母图裁剪都收进浮层菜单。
 * 图片本身仍只在左侧缩略图列展示；图片读取仍为本地 dataURL，不在这里落库。
 */
const props = withDefaults(defineProps<{
  modelValue: string
  disabled?: boolean
  canCrop?: boolean
}>(), { disabled: false, canCrop: false })

const emit = defineEmits<{
  'update:modelValue': [value: string]
  preview: []
  remove: []
  crop: []
}>()

const fileInput = ref<HTMLInputElement>()
const menuVisible = ref(false)
let selection = 0

function chooseFile() {
  menuVisible.value = false
  fileInput.value?.click()
}

function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const raw = input.files?.[0]
  input.value = ''
  if (!raw) return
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

function preview() {
  menuVisible.value = false
  emit('preview')
}

function remove() {
  menuVisible.value = false
  emit('remove')
}

function crop() {
  menuVisible.value = false
  emit('crop')
}

watch(() => props.modelValue, (value) => {
  if (!value) selection += 1
})
watch(() => props.disabled, (disabled) => { if (disabled) menuVisible.value = false })
</script>

<style scoped>
.film-style-image-actions {
  position: relative;
  display: inline-block;
}
.image-file-input {
  display: none;
}
.image-menu {
  position: absolute;
  top: 100%;
  right: 0;
  z-index: 20;
  min-width: 148px;
  padding: 4px;
  margin-top: 4px;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  box-shadow: var(--el-box-shadow-light);
}
.image-menu-item {
  display: block;
  width: 100%;
  padding: 7px 10px;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 18px;
  text-align: left;
  cursor: pointer;
  white-space: nowrap;
}
.image-menu-item:hover:not(:disabled) {
  background: var(--el-fill-color-light);
  color: var(--el-color-primary);
}
.image-menu-item.is-danger:hover:not(:disabled) {
  color: var(--el-color-danger);
}
.image-menu-item:disabled {
  color: var(--el-text-color-disabled);
  cursor: not-allowed;
}
</style>
