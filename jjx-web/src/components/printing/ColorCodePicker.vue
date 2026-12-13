<template>
  <el-select
    :model-value="modelValue"
    filterable
    remote
    default-first-option
    clearable
    :disabled="disabled"
    :loading="loading"
    :placeholder="placeholder"
    :remote-method="search"
    style="width: 100%"
    @update:model-value="onChange"
  >
    <el-option v-for="item in options" :key="item.code" :label="item.code" :value="item.code">
      <span class="color-code-option">
        <span class="color-code-chip" :style="chipStyle(item.hex)" />
        <span class="color-code-text">{{ item.code }}</span>
        <span v-if="item.label && item.label !== item.code" class="color-code-meta">{{
          item.label
        }}</span>
      </span>
    </el-option>
  </el-select>
</template>
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { colorSampleApi, type ColorSample } from '@/api/engineering/colorSample'

/**
 * 色号选择器（正向带出）：色号来自系统字典 engineering_color，屏幕色值取字典项 ext_data.hex。
 * 仅接受接口返回的启用档案；选中时抛出 pick 事件，由调用方决定是否带出色样。
 */
defineOptions({ name: 'ColorCodePicker' })

const props = withDefaults(
  defineProps<{ modelValue?: string; disabled?: boolean; placeholder?: string }>(),
  { modelValue: '', disabled: false, placeholder: '搜索已建档色号' }
)
const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'pick', value: ColorSample): void
}>()

const options = ref<ColorSample[]>([])
const loading = ref(false)
let sequence = 0

async function search(keyword = '') {
  const current = ++sequence
  loading.value = true
  try {
    const response = await colorSampleApi.list({ keyword: keyword || undefined, limit: 100 })
    if (current === sequence) options.value = response.data || []
  } catch {
    if (current === sequence) options.value = []
  } finally {
    if (current === sequence) loading.value = false
  }
}

function onChange(value: string) {
  if (!value) {
    emit('update:modelValue', '')
    return
  }
  const hit = options.value.find((item) => item.code.toUpperCase() === value.trim().toUpperCase())
  if (!hit) return
  emit('update:modelValue', hit.code.toUpperCase())
  emit('pick', hit)
}

function chipStyle(hex?: string | null) {
  return hex
    ? { backgroundColor: hex, border: '1px solid var(--el-border-color)' }
    : { backgroundColor: 'transparent', border: '1px dashed var(--el-border-color)' }
}

onMounted(() => {
  void search('')
  void props
})
</script>
<style scoped>
.color-code-option {
  display: flex;
  align-items: center;
  gap: 8px;
}
.color-code-chip {
  display: inline-block;
  width: 14px;
  height: 14px;
  border-radius: 3px;
  flex: none;
}
.color-code-text {
  font-family: var(--el-font-family-mono, monospace);
}
.color-code-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
