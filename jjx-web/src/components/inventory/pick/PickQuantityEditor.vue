<template>
  <el-input-number
    :model-value="modelValue"
    :min="min"
    :max="max"
    :precision="precision"
    :disabled="disabled"
    :size="size"
    :controls-position="controlsPosition"
    :style="{ width }"
    @update:model-value="(value?: number) => emit('update:modelValue', value)"
  />
</template>

<script setup lang="ts">
/**
 * 领料预览的本次领料数量编辑列：只负责透传数量输入与上下限，不计算业务数量。
 */
defineOptions({ name: 'PickQuantityEditor' })

withDefaults(
  defineProps<{
    modelValue?: number | null
    min?: number
    max?: number
    precision?: number
    disabled?: boolean
    size?: 'small' | 'default' | 'large'
    controlsPosition?: '' | 'right'
    width?: string
  }>(),
  {
    modelValue: undefined,
    min: 0,
    max: undefined,
    precision: undefined,
    disabled: false,
    size: 'small',
    controlsPosition: undefined,
    width: '120px',
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: number | undefined]
}>()
</script>
