<template>
  <el-select
    :model-value="selected"
    :multiple="true"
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
import { UNGROUPED_COLOR_GROUP } from '@/utils/colorGroup'
const props = withDefaults(defineProps<{
  /** 新形态为色组数组；兼容旧调用方传入的单值字符串。 */
  modelValue?: string[] | string
  groups: string[]
  creatable?: boolean
  includeUngrouped?: boolean
  placeholder?: string
}>(), { modelValue: () => [], creatable: false, includeUngrouped: false, placeholder: '选择色组' })
const emit = defineEmits<{
  'update:modelValue': [value: string[]]
  change: [value: string[]]
}>()
const selected = computed(() => normalize(props.modelValue))
// 已选但当前候选里不存在的历史分组也要回显；不拉取全量色号。
const options = computed(() => [...new Set([...(props.groups || []), ...selected.value])]
  .map(normalizeValue).filter(value => value && value !== UNGROUPED_COLOR_GROUP))
function normalizeValue(value: unknown) {
  return typeof value === 'string' ? value.trim() : ''
}
function normalize(value: string[] | string | undefined | null) {
  if (!Array.isArray(value) && typeof value !== 'string') return []
  const source = typeof value === 'string' ? [value] : value
  const result: string[] = []
  for (const item of source) {
    const group = normalizeValue(item)
    if (group && !result.includes(group)) result.push(group)
  }
  return result
}
/** 未分组与具体色组互斥：新点未分组时只留未分组，已选未分组后再点色组则移出未分组。 */
function selection(value: string[] | string | undefined | null) {
  const next = normalize(value)
  if (!props.includeUngrouped || !next.includes(UNGROUPED_COLOR_GROUP) || next.length === 1) return next
  const hadUngrouped = selected.value.includes(UNGROUPED_COLOR_GROUP)
  return hadUngrouped ? next.filter(item => item !== UNGROUPED_COLOR_GROUP) : [UNGROUPED_COLOR_GROUP]
}
function update(value: string[] | string | undefined | null) { emit('update:modelValue', selection(value)) }
function change(value: string[] | string | undefined | null) { emit('change', selection(value)) }
</script>
