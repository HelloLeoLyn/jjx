<template>
  <el-input
    v-if="field.control === 'input'"
    v-model="model"
    :placeholder="inputPlaceholder"
    :maxlength="maxlength"
    :disabled="field.readonly"
    clearable
  />
  <el-input
    v-else-if="field.control === 'textarea'"
    v-model="model"
    type="textarea"
    :rows="3"
    :placeholder="inputPlaceholder"
    :maxlength="maxlength"
    :show-word-limit="field.maxlength > 0"
    :disabled="field.readonly"
  />
  <el-input-number
    v-else-if="field.control === 'number'"
    v-model="model"
    :disabled="field.readonly"
  />
  <el-select
    v-else-if="field.control === 'select'"
    v-model="model"
    :placeholder="selectPlaceholder"
    :disabled="field.readonly"
    clearable
    style="width: 100%"
  >
    <el-option
      v-if="field.defaultValue"
      :label="String(field.defaultValue)"
      :value="field.defaultValue"
    />
  </el-select>
  <el-switch
    v-else-if="field.control === 'switch'"
    v-model="model"
    :disabled="field.readonly"
  />
  <el-date-picker
    v-else-if="field.control === 'date'"
    v-model="model"
    type="date"
    value-format="YYYY-MM-DD"
    :placeholder="datePlaceholder"
    :disabled="field.readonly"
    style="width: 100%"
  />
  <el-date-picker
    v-else-if="field.control === 'datetime'"
    v-model="model"
    type="datetime"
    value-format="YYYY-MM-DD HH:mm:ss"
    :placeholder="datePlaceholder"
    :disabled="field.readonly"
    style="width: 100%"
  />
  <el-input
    v-else
    v-model="model"
    :placeholder="selectorPlaceholder"
    :disabled="field.readonly"
    readonly
  />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { TableField } from '../types'
import { CONTROL_OPTIONS, optionLabel } from '../types'

const props = defineProps<{
  field: TableField
  modelValue: any
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: any): void
}>()

const model = computed({
  get: () => props.modelValue,
  set: (value: any) => emit('update:modelValue', value),
})

const inputPlaceholder = computed(
  () => props.field.placeholder || `请输入${props.field.comment}`,
)
const selectPlaceholder = computed(
  () => props.field.placeholder || props.field.dict || '请选择',
)
const datePlaceholder = computed(() => props.field.placeholder || '请选择')
const selectorPlaceholder = computed(() => {
  const label = optionLabel(CONTROL_OPTIONS, props.field.control)
  return props.field.placeholder || `请选择${props.field.comment}（${label}）`
})
const maxlength = computed(() => (props.field.maxlength > 0 ? props.field.maxlength : undefined))
</script>
