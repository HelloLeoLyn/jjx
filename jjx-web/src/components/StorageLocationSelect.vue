<!--
  存放位置输入（任务码 dev-20261212-008）

  可选可输：聚焦/输入时给出本模块最近使用的存放位置（最多 10 条），也可直接输入新值。
  字段仍是自由文本：不建库位主数据、不校验格式、不弹相似提示。
  用法：
    <StorageLocationSelect v-model="form.location" :candidates="locationCandidates" placeholder="如 W01-05（排-槽）" />
  候选由页面从各模块的 locations 接口读取，保存成功后自行刷新（下次打开可见）。
-->
<template>
  <el-autocomplete
    :model-value="modelValue ?? ''"
    :fetch-suggestions="suggest"
    :debounce="0"
    :placeholder="placeholder"
    :maxlength="maxlength"
    :disabled="disabled"
    :clearable="clearable"
    value-key="value"
    class="storage-location-select"
    style="width: 100%"
    @update:model-value="onInput"
  />
</template>

<script setup lang="ts">
import { ElAutocomplete } from 'element-plus'
import { filterLocations } from './storageLocation'

interface Props {
  /** 当前存放位置，自由文本 */
  modelValue?: string | null
  /** 按类型不同的示例占位 */
  placeholder?: string
  /** 本模块已用过的存放位置（后端最近使用倒序，最多 20 条；组件内再去重截 10 条） */
  candidates?: string[]
  /** 与数据库列一致的最大长度 */
  maxlength?: number
  disabled?: boolean
  clearable?: boolean
}

interface Emits {
  (e: 'update:modelValue', value: string): void
}

const props = withDefaults(defineProps<Props>(), {
  modelValue: '',
  placeholder: '选择最近使用的位置，或直接输入新位置',
  candidates: () => [],
  maxlength: 200,
  disabled: false,
  clearable: true,
})

const emit = defineEmits<Emits>()

function onInput(value: string | number | null | undefined) {
  emit('update:modelValue', value == null ? '' : String(value))
}

function suggest(query: string, done: (items: { value: string }[]) => void) {
  done(filterLocations(props.candidates, query).map((value) => ({ value })))
}
</script>

<style scoped>
.storage-location-select {
  width: 100%;
}
</style>
