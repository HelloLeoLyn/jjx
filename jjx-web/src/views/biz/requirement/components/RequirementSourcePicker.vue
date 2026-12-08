<template>
  <el-select
    :model-value="modelValue ?? undefined"
    filterable
    remote
    clearable
    reserve-keyword
    :remote-method="search"
    :loading="loading"
    :disabled="disabled"
    :placeholder="placeholder"
    style="width: 100%"
    @update:model-value="onChange"
  >
    <el-option v-for="row in options" :key="String(row.id)" :label="row.no" :value="row.id">
      <span>{{ row.no }}</span>
      <span class="source-sub">{{ row.label }}</span>
    </el-option>
  </el-select>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { searchRequirementSource } from '@/api/biz/requirement'

defineOptions({ name: 'RequirementSourcePicker' })

const props = withDefaults(
  defineProps<{
    type: string
    modelValue?: number | null
    /** 编辑回显用：来源单号（新建时为空） */
    initialNo?: string
    disabled?: boolean
    placeholder?: string
  }>(),
  { modelValue: null, disabled: false, placeholder: '输单号/编码搜索' }
)

const emit = defineEmits<{
  'update:modelValue': [value: number | null]
  selected: [row: Record<string, any> | null]
}>()

const options = ref<Record<string, any>[]>([])
const loading = ref(false)

async function search(keyword?: string) {
  if (!props.type) {
    options.value = []
    return
  }
  loading.value = true
  try {
    const res: any = await searchRequirementSource(props.type, keyword || '')
    options.value = Array.isArray(res?.data) ? res.data : []
  } catch {
    options.value = []
  } finally {
    loading.value = false
  }
}

function onChange(value: number | null) {
  emit('update:modelValue', value ?? null)
  const row = options.value.find((item) => Number(item.id) === Number(value)) || null
  emit('selected', row)
}

watch(
  () => props.type,
  (_value, oldValue) => {
    if (oldValue === undefined) {
      void search('')
      return
    }
    options.value = []
    emit('update:modelValue', null)
    emit('selected', null)
    void search('')
  },
  { immediate: true }
)

watch(
  () => props.modelValue,
  (id) => {
    if (id == null || !props.initialNo) return
    if (options.value.some((row) => Number(row.id) === Number(id))) return
    options.value = [{ id, no: props.initialNo, label: '' }, ...options.value]
  },
  { immediate: true }
)
</script>

<style scoped>
.source-sub {
  float: right;
  margin-left: 12px;
  color: #909399;
}
</style>
