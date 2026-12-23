<template>
  <el-select
    :model-value="modelValue"
    :placeholder="placeholder"
    :allow-create="creatable"
    filterable
    clearable
    default-first-option
    :reserve-keyword="false"
    @update:model-value="update"
    @change="change"
  >
    <el-option v-if="includeUngrouped" label="未分组" :value="UNGROUPED_COLOR_GROUP" />
    <el-option v-for="group in options" :key="group" :label="group" :value="group" />
  </el-select>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import { UNGROUPED_COLOR_GROUP } from '@/api/engineering/colorSample'
const props = withDefaults(defineProps<{
  modelValue?: string
  groups: string[]
  creatable?: boolean
  includeUngrouped?: boolean
  placeholder?: string
}>(), { modelValue: '', creatable: false, includeUngrouped: false, placeholder: '选择色组' })
const emit = defineEmits<{
  'update:modelValue': [value: string]
  change: [value: string]
}>()
// 单项回显不能依赖当前候选是否仍存在；不拉取全量色号。
const options = computed(() => [...new Set([...props.groups, props.modelValue])]
  .filter(value => value && value !== UNGROUPED_COLOR_GROUP))
function update(value: string | undefined | null) { emit('update:modelValue', value || '') }
function change(value: string | undefined | null) { emit('change', value || '') }
</script>
