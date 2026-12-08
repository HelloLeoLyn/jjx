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
    <el-popover
      v-model:visible="menuVisible"
      trigger="click"
      placement="bottom-end"
      :fallback-placements="['top-end', 'bottom-start', 'top-start']"
      :width="168"
      :offset="6"
      :show-arrow="false"
      :show-after="0"
      :hide-after="0"
      :disabled="disabled"
      :teleported="true"
      :persistent="false"
      popper-class="film-style-image-menu"
      :popper-style="{ padding: '4px' }"
    >
      <template #reference>
        <el-button link type="primary" size="small" :disabled="disabled" @click.stop>图片</el-button>
      </template>
      <div class="image-menu" role="menu" @click.stop>
        <button type="button" class="image-menu-item" role="menuitem" :disabled="disabled" @click="onCommand('upload')">上传或换图</button>
        <button type="button" class="image-menu-item" role="menuitem" :disabled="disabled || !modelValue" @click="onCommand('preview')">预览</button>
        <button type="button" class="image-menu-item is-danger" role="menuitem" :disabled="disabled || !modelValue" @click="onCommand('remove')">删除</button>
        <button type="button" class="image-menu-item" role="menuitem" :disabled="disabled || !canCrop" @click="onCommand('crop')">从母图裁剪</button>
      </div>
    </el-popover>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'

/**
 * 色版行图片单一入口（任务码 dev-20261208-141）：
 * 操作列只保留「图片」一个动作，上传或换图/预览/删除/从母图裁剪都收进浮层菜单。
 * 图片本身仍只在左侧缩略图列展示；图片读取仍为本地 dataURL，不在这里落库。
 *
 * 菜单用 el-popover（teleported）挂到 body 并按「图片」按钮锚点定位：
 * 原实现是单元格内 absolute 定位的 div，会被表格裁切、浮层错位压到相邻行，且点外部不关闭。
 * 现在由浮层负责跟随锚点、点外部关闭，ESC 由组件自己监听 document 关闭。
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

function closeMenu() {
  menuVisible.value = false
}

function onCommand(command: 'upload' | 'preview' | 'remove' | 'crop') {
  closeMenu()
  if (props.disabled) return
  if (command === 'upload') {
    fileInput.value?.click()
    return
  }
  if (command === 'preview') {
    if (!props.modelValue) return
    emit('preview')
    return
  }
  if (command === 'remove') {
    if (!props.modelValue) return
    emit('remove')
    return
  }
  if (!props.canCrop) return
  emit('crop')
}

function onDocumentKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape' || !menuVisible.value) return
  closeMenu()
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

watch(() => props.modelValue, (value) => {
  if (!value) selection += 1
})
watch(() => props.disabled, (disabled) => { if (disabled) closeMenu() })

onMounted(() => document.addEventListener('keydown', onDocumentKeydown))
onBeforeUnmount(() => document.removeEventListener('keydown', onDocumentKeydown))
</script>

<style scoped>
.film-style-image-actions {
  display: inline-block;
}
.image-file-input {
  display: none;
}
.image-menu {
  display: flex;
  flex-direction: column;
  gap: 2px;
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
