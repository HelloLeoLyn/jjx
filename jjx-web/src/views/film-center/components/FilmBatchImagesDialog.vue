<template>
  <AppDialog class="film-input-dialog" v-model="visible" title="批量上传色版图片" width="min(900px, 96vw)" append-to-body destroy-on-close>
    <p class="hint">逐张指定归属行；一张图可分配多行，一行只能分配一张图。改错时先清除原归属，再选新归属，点击应用后生效。</p>
    <el-upload ref="upload" :auto-upload="false" :show-file-list="false" accept="image/*" multiple :on-change="onFiles">
      <el-button>选择图片（可多选）</el-button>
    </el-upload>
    <el-table :data="items" row-key="key" border size="large" class="batch-image-table">
      <el-table-column label="图片" width="96">
        <template #default="{ row }">
          <el-image v-if="row.image" :src="row.image" :preview-src-list="[row.image]" preview-teleported fit="contain" class="preview" />
          <span v-else>读取中</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" label="文件名" min-width="180" show-overflow-tooltip />
      <el-table-column label="归属色版行" min-width="300">
        <template #default="{ row }">
          <el-select size="large" popper-class="film-input-options" v-model="row.rowKeys" multiple clearable placeholder="选择归属色版行" style="width: 100%">
            <el-option
              v-for="(style, index) in rows" :key="style.key" :value="style.key"
              :label="rowLabel(style, index, row.key)"
              :disabled="owner(style.key, row.key) !== undefined"
            />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="80">
        <template #default="{ row }"><el-button link type="danger" @click="remove(row.key)">删除</el-button></template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="items.some((item) => !item.image)" @click="apply">应用到色版行</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import './filmFormControls.css'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadFile, UploadInstance } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import type { FilmBatchImage, FilmDraftStyle } from '../mock'

const props = defineProps<{ modelValue: boolean; rows: FilmDraftStyle[]; images: FilmBatchImage[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; apply: [images: FilmBatchImage[]] }>()
const visible = computed({ get: () => props.modelValue, set: (value) => emit('update:modelValue', value) })
const upload = ref<UploadInstance>()
const items = ref<FilmBatchImage[]>([])
let sequence = 0
let generation = 0
watch(() => props.modelValue, (open) => {
  generation += 1
  if (!open) return
  const keys = new Set(props.rows.map((row) => row.key))
  items.value = props.images.map((item) => ({ ...item, rowKeys: item.rowKeys.filter((key) => keys.has(key)) }))
  sequence = Math.max(sequence, ...items.value.map((item) => item.key))
}, { immediate: true })
onBeforeUnmount(() => { generation += 1 })

function onFiles(file: UploadFile) {
  if (!file.raw) return
  upload.value?.clearFiles()
  const item = { key: ++sequence, name: file.raw.name, image: '', rowKeys: [] as number[] }
  items.value.push(item)
  const current = generation
  const reader = new FileReader()
  reader.onload = () => {
    if (current !== generation) return
    const target = items.value.find((entry) => entry.key === item.key)
    if (target) target.image = String(reader.result || '')
  }
  reader.onerror = () => {
    if (current !== generation) return
    remove(item.key)
    ElMessage.warning(`图片读取失败：${item.name}`)
  }
  reader.readAsDataURL(file.raw)
}
function remove(key: number) { items.value = items.value.filter((item) => item.key !== key) }
function owner(rowKey: number, current: number) {
  return items.value.find((item) => item.key !== current && item.rowKeys.includes(rowKey))
}
function rowLabel(row: FilmDraftStyle, index: number, current: number) {
  const occupied = owner(row.key, current)
  const label = `第 ${index + 1} 行 · ${row.name || '未填名称'}${row.colorNo ? ` / ${row.colorNo}` : ''}`
  return occupied ? `${label}（已分配给 ${occupied.name}）` : label
}
function apply() {
  if (items.value.some((item) => !item.image)) return ElMessage.warning('请等待图片读取完成')
  if (!props.images.length && !items.value.some((item) => item.rowKeys.length)) {
    return ElMessage.warning('请先给图片选择归属色版行')
  }
  emit('apply', items.value.map((item) => ({ ...item, rowKeys: [...item.rowKeys] })))
}
</script>

<style scoped>
.hint { margin: 0 0 12px; color: var(--el-text-color-secondary); }
.batch-image-table { margin-top: 12px; }
.preview { width: 48px; height: 48px; }
</style>
