<template>
  <div class="version-styles-editor">
    <el-table :data="modelValue" size="small" border style="width: 100%">
      <el-table-column label="样式编号" min-width="130"><template #default="{ row }">{{ row.styleNo || '保存时自动编号' }}</template></el-table-column>
      <el-table-column label="样式名称" min-width="130"><template #default="{ row, $index }"><el-input :model-value="row.name" maxlength="100" @update:model-value="v => update($index, 'name', v)" /></template></el-table-column>
      <el-table-column label="油墨色号" min-width="120"><template #default="{ row, $index }"><el-input :model-value="row.inkColor" maxlength="100" @update:model-value="v => update($index, 'inkColor', v)" /></template></el-table-column>
      <el-table-column label="默认油墨" min-width="240"><template #default="{ row, $index }"><InkInput :ink-no="row.inkNo" :ink-material-id="row.inkMaterialId" @change="value => updateInk($index, value)" /></template></el-table-column>
      <el-table-column width="65"><template #default="{ $index }"><el-button link type="danger" @click="emit('update:modelValue', modelValue.filter((_, i) => i !== $index))">删除</el-button></template></el-table-column>
    </el-table>
    <el-button :disabled="modelValue.length >= 100" link type="primary" @click="emit('update:modelValue', [...modelValue, { name: '', inkColor: '' }])">添加样式</el-button>
  </div>
</template>
<script setup lang="ts">
import InkInput, { type InkValue } from './InkInput.vue'
import type { FilmStyle } from './printStyles'
export type { FilmStyle } from './printStyles'
const props = defineProps<{ modelValue: FilmStyle[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: FilmStyle[]] }>()
function update(index: number, key: 'name' | 'inkColor', value: string) {
  emit('update:modelValue', props.modelValue.map((row, i) => i === index ? { ...row, [key]: value } : row))
}
function updateInk(index: number, value: InkValue) {
  emit('update:modelValue', props.modelValue.map((row, i) => i === index ? { ...row, ...value } : row))
}
</script>
<style scoped>
.version-styles-editor {
  width: 100%;
  min-width: 0;
  max-width: 100%;
}
</style>
