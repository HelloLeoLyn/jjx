<template>
  <el-select :model-value="modelValue" filterable clearable :disabled="disabled" :loading="loading" placeholder="选择已放行且覆盖所需样式的网版" style="width:100%" @change="select">
    <el-option v-if="modelValue && !options.some(row => row.plateId === modelValue)" :value="modelValue" :label="plateNo || `网版 #${modelValue}`" disabled />
    <el-option v-for="row in options" :key="row.plateId" :value="row.plateId" :label="`${row.plateNo} / ${row.frameNo} / ${row.mesh}目`" />
  </el-select>
  <small v-if="error" class="error">{{ error }}</small>
</template>
<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
const props = defineProps<{ filmId?: number | null; filmStyleJson?: string | null; requirements?: string | null; modelValue?: number | null; plateNo?: string | null; disabled?: boolean }>()
const emit = defineEmits<{ select: [row: any | null] }>()
const options = ref<any[]>([]), loading = ref(false), error = ref('')
let generation = 0
function standaloneStyle(raw?: string | null) {
  try {
    const snapshot = raw ? JSON.parse(raw) : null
    return snapshot?.model === 'STYLE' && Array.isArray(snapshot.styles) && snapshot.styles.length > 0
  } catch { return false }
}
watch(() => [props.filmId, props.filmStyleJson, props.requirements, props.disabled], async () => {
  const current = ++generation
  options.value = []; error.value = ''; loading.value = false
  if (!props.filmStyleJson || props.disabled) return
  if (!props.filmId && !standaloneStyle(props.filmStyleJson)) return
  loading.value = true
  try {
    const response: any = await filmModelApi.filmPlates({ filmId: Number(props.filmId) || 0, filmStyleJson: props.filmStyleJson, requirements: props.requirements || undefined })
    if (current === generation) options.value = response?.data || []
  } catch (reason: any) {
    if (current === generation) error.value = reason?.message || '网版候选读取失败'
  } finally { if (current === generation) loading.value = false }
}, { immediate: true })
function select(id: number | null | undefined) { emit('select', options.value.find(row => row.plateId === id) || null) }
onBeforeUnmount(() => { generation++ })
</script>
<style scoped>.error { color:var(--el-color-danger); }</style>
