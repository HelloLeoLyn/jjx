<template>
  <div class="version-styles-editor">
    <el-table :data="modelValue" size="small" border style="width: 100%">
      <el-table-column label="样式编号" min-width="130"><template #default="{ row }">{{ row.styleNo || '保存时自动编号' }}</template></el-table-column>
      <el-table-column label="样式名称" min-width="130"><template #default="{ row, $index }"><el-input :model-value="row.name" maxlength="100" @update:model-value="v => update($index, 'name', v)" /></template></el-table-column>
      <el-table-column label="油墨色号" min-width="120"><template #default="{ row, $index }"><el-input :model-value="row.inkColor" maxlength="100" @update:model-value="v => update($index, 'inkColor', v)" /></template></el-table-column>
      <el-table-column label="默认油墨" min-width="240"><template #default="{ row, $index }"><InkInput :ink-no="row.inkNo" :ink-material-id="row.inkMaterialId" @change="value => updateInk($index, value)" /></template></el-table-column>
      <el-table-column width="65"><template #default="{ $index }"><el-button link type="danger" @click="remove($index)">删除</el-button></template></el-table-column>
    </el-table>
    <el-button :disabled="modelValue.length >= 100" link type="primary" @click="add">添加样式</el-button>
  </div>
</template>
<script setup lang="ts">
import { toRaw, watch } from 'vue'
import InkInput, { type InkValue } from './InkInput.vue'
import type { FilmStyle } from './printStyles'
export type { FilmStyle } from './printStyles'
const props = defineProps<{ modelValue: FilmStyle[]; filmName?: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: FilmStyle[]] }>()
// 仅记录本次窗口生成的名称；已有资料和用户手改名称不进入自动命名。
const generated = new WeakMap<FilmStyle, number | null>()
let sequence = 0
const baseName = () => (props.filmName || '').trim().slice(0, 100)
const defaultName = (serial: number | null) => {
  const suffix = serial == null ? '' : `-${serial}`
  return `${baseName().slice(0, 100 - suffix.length)}${suffix}`
}
function renameGenerated(row: FilmStyle): FilmStyle {
  const key = toRaw(row)
  if (!generated.has(key)) return row
  const serial = generated.get(key)!
  const next = { ...row, name: defaultName(serial) }
  generated.set(next, serial)
  return next
}
watch(() => props.filmName, (_name, previous) => {
  if (previous === undefined && !props.modelValue.length && props.filmName !== undefined) {
    const row = { name: defaultName(null), inkColor: '' }
    generated.set(row, null)
    emit('update:modelValue', [row])
    return
  }
  const next = props.modelValue.map(renameGenerated)
  if (next.some((row, i) => row.name !== props.modelValue[i].name)) emit('update:modelValue', next)
}, { immediate: true })
function add() {
  if (props.modelValue.length >= 100) return
  if (props.filmName === undefined) {
    emit('update:modelValue', [...props.modelValue, { name: '', inkColor: '' }])
    return
  }
  sequence = Math.max(sequence, props.modelValue.length)
  props.modelValue.forEach(row => {
    // 已有编号名称只用于避重，不因此被认作自动名称。
    const serial = Number(row.name.match(/-(\d+)$/)?.[1])
    if (Number.isSafeInteger(serial) && serial > 0 && row.name === defaultName(serial)) sequence = Math.max(sequence, serial)
    if (generated.get(toRaw(row)) === null) generated.set(toRaw(row), 1)
  })
  const serial = props.modelValue.length ? ++sequence : null
  const row = { name: defaultName(serial), inkColor: '' }
  generated.set(row, serial)
  emit('update:modelValue', [...props.modelValue.map(renameGenerated), row])
}
function remove(index: number) {
  // 删除不重排名称，已生成的序号继续递增。
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}
function patch(row: FilmStyle, values: Partial<FilmStyle>, manualName = false): FilmStyle {
  const next = { ...row, ...values }, key = toRaw(row)
  if (!manualName && generated.has(key)) generated.set(next, generated.get(key)!)
  return next
}
function update(index: number, key: 'name' | 'inkColor', value: string) {
  emit('update:modelValue', props.modelValue.map((row, i) => i === index ? patch(row, { [key]: value }, key === 'name') : row))
}
function updateInk(index: number, value: InkValue) {
  emit('update:modelValue', props.modelValue.map((row, i) => i === index ? patch(row, value) : row))
}
</script>
<style scoped>
.version-styles-editor {
  width: 100%;
  min-width: 0;
  max-width: 100%;
}
</style>
