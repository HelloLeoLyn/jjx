<template>
  <div class="print-requirements-editor">
    <div class="requirement-group" aria-label="印刷方向">
      <el-radio-group :model-value="value.direction" :disabled="disabled" size="small" @change="direction">
        <el-radio-button label="正印" value="正印" />
        <el-radio-button label="反印" value="反印" />
      </el-radio-group>
      <el-button v-if="value.direction" link size="small" :disabled="disabled" @click="direction('')">清除方向</el-button>
    </div>
    <div class="requirement-group" aria-label="工艺要求">
      <el-check-tag v-for="tag in PRINT_REQUIREMENT_TAGS" :key="tag" :checked="value.tags.includes(tag)"
        :disabled="disabled" @change="toggle(tag, $event)">{{ tag }}</el-check-tag>
    </div>
  </div>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import { PRINT_REQUIREMENT_TAGS, readPrintRequirements } from '@/utils/printRequirements'
const props = defineProps<{ modelValue?: string | null; legacyMethod?: string; disabled?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()
const value = computed(() => readPrintRequirements(props.modelValue, props.legacyMethod))
function direction(direction: string | number | boolean | undefined) {
  emit('update:modelValue', JSON.stringify({ ...value.value, direction: String(direction || '') }))
}
function toggle(tag: string, selected: boolean) {
  if (props.disabled) return
  const tags = new Set(value.value.tags)
  if (selected) tags.add(tag)
  else tags.delete(tag)
  emit('update:modelValue', JSON.stringify({ ...value.value, tags: PRINT_REQUIREMENT_TAGS.filter(item => tags.has(item)) }))
}
</script>
<style scoped>
.print-requirements-editor { display: grid; gap: 8px; min-width: 230px; }
.requirement-group { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.el-check-tag { padding: 4px 8px; font-size: 12px; }
</style>
