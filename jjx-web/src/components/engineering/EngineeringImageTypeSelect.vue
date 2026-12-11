<template>
  <ElSelect
    :model-value="modelValue || ''"
    :placeholder="placeholder"
    :clearable="clearable"
    :disabled="disabled"
    :size="size"
    class="engineering-image-type-select"
    @update:model-value="change"
  >
    <ElOptionGroup v-for="group in groups" :key="group.key" :label="group.label">
      <ElOption
        v-for="option in group.types"
        :key="option.code"
        :label="option.label"
        :value="option.code"
      />
    </ElOptionGroup>
  </ElSelect>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import { ElOption, ElOptionGroup, ElSelect } from 'element-plus'
import {
  buildEngineeringImageTypeGroups,
  type EngineeringImageDocType,
} from './engineeringImageTypeGroups'

/**
 * 工程图片资料类型选择（任务码 dev-20261211-015）。
 *
 * 为什么新建而不是复用 components/attachment/AttachmentTypeSelect：
 * 后者的分组依据是一级分类（parentCode → 一级分类名），过滤依据是 sources，
 * 无法表达「部位分组 + 产品工艺路线部位过滤」；改它会波及附件中心等既有调用方。
 * 这里只做工程图片场景的展示分组，选中值仍写回 row.documentType，保存链路不变。
 */
defineOptions({ name: 'EngineeringImageTypeSelect' })

const props = withDefaults(
  defineProps<{
    modelValue?: string | null
    /** 工程资料类型叶子（至少含 code/name/categoryName/subTypeName）。 */
    types: EngineeringImageDocType[]
    /** 产品工艺路线里现有的部位（PANEL/UP_LINE/DOWN_LINE）；空数组=不过滤。 */
    availableGroups?: string[]
    disabled?: boolean
    clearable?: boolean
    placeholder?: string
    size?: 'small' | 'default' | 'large'
  }>(),
  {
    modelValue: null,
    availableGroups: () => [],
    disabled: false,
    clearable: true,
    placeholder: '请选择资料类型',
    size: 'small',
  }
)

const emit = defineEmits<{ 'update:modelValue': [value: string | null] }>()

const groups = computed(() =>
  buildEngineeringImageTypeGroups(props.types || [], props.availableGroups)
)

function change(value: string | null | undefined) {
  emit('update:modelValue', value || null)
}
</script>
