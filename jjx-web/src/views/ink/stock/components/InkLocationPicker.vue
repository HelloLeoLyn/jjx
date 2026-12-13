<template>
  <el-select
    :model-value="modelValue"
    filterable
    remote
    clearable
    :disabled="disabled"
    :loading="loading"
    :remote-method="search"
    placeholder="选择已建档的启用空位"
    style="width: 100%"
    @visible-change="opened"
    @update:model-value="select"
  >
    <el-option
      v-if="modelValue && !options.some((item) => item.code === modelValue)"
      :value="modelValue"
      :label="modelValue"
      disabled
    />
    <el-option
      v-for="item in options"
      :key="item.locationId"
      :value="item.code"
      :label="`${item.code} · ${item.name}（${item.area}）`"
    />
  </el-select>
  <span v-if="error" class="location-error">位置加载失败，请重新展开选择</span>
</template>
<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { inkLocationApi, type InkLocation } from '@/api/engineering/inkLocation'
// 通用StorageLocationSelect允许自由文本，不能承担油墨受控空位校验；两个入口共用本组件。
defineOptions({ name: 'InkLocationPicker' })
const props = withDefaults(defineProps<{ modelValue?: string; disabled?: boolean }>(), {
  modelValue: '',
  disabled: false,
})
const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()
const options = ref<InkLocation[]>([]),
  loading = ref(false),
  error = ref(false)
let generation = 0
async function search(keyword = '') {
  const current = ++generation
  loading.value = true
  error.value = false
  try {
    const result = await inkLocationApi.list({
      keyword: keyword.trim() || undefined,
      availableOnly: true,
    })
    if (current === generation)
      options.value = (result.data?.records || []).filter((item) => item.enabled && item.free)
  } catch {
    if (current === generation) {
      options.value = []
      error.value = true
    }
  } finally {
    if (current === generation) loading.value = false
  }
}
function select(value?: string) {
  if (props.disabled) return
  if (!value) emit('update:modelValue', '')
  else {
    const hit = options.value.find((item) => item.code === value)
    if (hit) emit('update:modelValue', hit.code)
  }
}
function opened(visible: boolean) {
  if (visible) void search()
}
onMounted(() => {
  if (!props.disabled) void search()
})
onBeforeUnmount(() => {
  generation++
})
</script>
<style scoped>
.location-error {
  color: var(--el-color-danger);
  font-size: 12px;
}
</style>
