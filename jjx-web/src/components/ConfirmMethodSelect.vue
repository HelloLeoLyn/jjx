<template>
  <el-select
    :model-value="modelValue"
    :placeholder="placeholder"
    :disabled="disabled"
    :clearable="clearable"
    :loading="loading"
    filterable
    style="width: 100%"
    @update:model-value="handleUpdate"
  >
    <el-option
      v-for="item in options"
      :key="item.itemKey"
      :label="item.label || item.itemKey"
      :value="item.itemValue"
    />
  </el-select>
</template>

<script setup lang="ts">
import { useDict } from '@/composables/useDict'

defineOptions({ name: 'ConfirmMethodSelect' })

interface Props {
  modelValue?: string
  placeholder?: string
  disabled?: boolean
  clearable?: boolean
}

withDefaults(defineProps<Props>(), {
  modelValue: '',
  placeholder: '请选择确认方式',
  disabled: false,
  clearable: false,
})

const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()
const { options, loading } = useDict('sales_confirm_method')

function handleUpdate(value: string) {
  emit('update:modelValue', value ?? '')
}
</script>
