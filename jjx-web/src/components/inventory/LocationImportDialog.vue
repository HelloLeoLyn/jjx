<template>
  <el-dialog :model-value="visible" title="导入库位" width="88%" :close-on-click-modal="false" @update:model-value="emit('update:visible', $event)">
    <el-alert title="按“区域/架/层/格”逐段导入，名称与编码由系统生成；临时位只填名称。与页面保存共用同一标准校验，存在错误时整批不保存。" type="info" :closable="false" />
    <el-upload :auto-upload="false" :show-file-list="false" accept=".xlsx,.xls" :on-change="readFile" style="margin: 12px 0">
      <el-button :loading="reading">选择 Excel</el-button>
      <template #tip>表头须包含“区域”，可含“架/层/格/临时位名称/备注/宽度/高度/深度”，导入前可逐行修改。</template>
    </el-upload>
    <el-button link type="primary" @click="downloadTemplate">下载导入模板</el-button>
    <el-table :data="rows" max-height="450" border>
      <el-table-column type="index" width="55" />
      <el-table-column label="区域" width="120"><template #default="{ row }"><el-select v-model="row.areaCode" clearable placeholder="A-Z" style="width: 100%"><el-option v-for="area in areaOptions" :key="area" :label="area" :value="area" /></el-select></template></el-table-column>
      <el-table-column label="架" width="110"><template #default="{ row }"><el-input v-model="row.shelfCode" maxlength="2" placeholder="01" /></template></el-table-column>
      <el-table-column label="层" width="110"><template #default="{ row }"><el-input v-model="row.levelCode" maxlength="2" placeholder="03" /></template></el-table-column>
      <el-table-column label="格" width="110"><template #default="{ row }"><el-input v-model="row.positionCode" maxlength="2" placeholder="02" /></template></el-table-column>
      <el-table-column label="临时位名称" min-width="160"><template #default="{ row }"><el-input v-model="row.tempName" maxlength="20" placeholder="临时位专用，≤20字" /></template></el-table-column>
      <el-table-column v-for="field in dimensions" :key="field.key" :label="field.label" width="150"><template #default="{ row }"><el-input-number v-model="row[field.key]" :min="0" :precision="2" style="width: 125px" /></template></el-table-column>
      <el-table-column label="备注" min-width="150"><template #default="{ row }"><el-input v-model="row.remark" maxlength="500" /></template></el-table-column>
      <el-table-column width="70"><template #default="{ $index }"><el-button link type="danger" @click="rows.splice($index, 1)">移除</el-button></template></el-table-column>
    </el-table>
    <template #footer><span style="margin-right: 12px">共 {{ rows.length }} 条</span><el-button @click="emit('update:visible', false)">取消</el-button><el-button type="primary" :loading="saving" :disabled="!rows.length" @click="save">导入当前仓库</el-button></template>
  </el-dialog>
</template>
<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage, type UploadFile } from 'element-plus'
import * as XLSX from 'xlsx'
import { locationApi } from '@/api/inventory/location'
import { TEMP_LOCATION_TYPE } from '@/enums/inventory/LocationEnum'
const props = defineProps<{ visible: boolean; warehouseId: number }>()
const emit = defineEmits<{ (e: 'update:visible', value: boolean): void; (e: 'success'): void }>()
interface Row { areaCode: string; shelfCode: string; levelCode: string; positionCode: string; tempName: string; width?: number; height?: number; depth?: number; remark: string }
const rows = ref<Row[]>([])
const reading = ref(false)
const saving = ref(false)
const areaOptions = Array.from({ length: 26 }, (_, index) => String.fromCharCode(65 + index))
const dimensions = [{ key: 'width', label: '宽度（cm）' }, { key: 'height', label: '高度（cm）' }, { key: 'depth', label: '深度（cm）' }] as const
watch(() => props.visible, value => { if (value) rows.value = [] })
function numeric(value: unknown): number | undefined { if (value == null || String(value).trim() === '') return undefined; const n = Number(value); if (!Number.isFinite(n) || n < 0) throw new Error('尺寸必须是非负数或留空'); return n }
function text(value: unknown): string { return value == null ? '' : String(value).trim() }
async function readFile(file: UploadFile) {
  if (!file.raw) return
  reading.value = true
  rows.value = []
  try {
    const book = XLSX.read(await file.raw.arrayBuffer(), { type: 'array' })
    const data = XLSX.utils.sheet_to_json<Record<string, unknown>>(book.Sheets[book.SheetNames[0]], { defval: '' })
    if (data.length > 1000) throw new Error('每次最多导入1000条')
    const keys = data.length ? Object.keys(data[0]) : []
    if (!keys.includes('区域')) throw new Error('未找到“区域”列；请使用标准导入模板（区域/架/层/格/临时位名称）')
    rows.value = data.map(row => ({
      areaCode: text(row['区域']).toUpperCase(),
      shelfCode: text(row['架']),
      levelCode: text(row['层']),
      positionCode: text(row['格']),
      tempName: text(row['临时位名称']),
      width: numeric(row['宽度'] ?? row['宽度(cm)']),
      height: numeric(row['高度'] ?? row['高度(cm)']),
      depth: numeric(row['深度'] ?? row['深度(cm)']),
      remark: text(row['备注']),
    }))
    ElMessage.success(`已读取 ${rows.value.length} 条，请核对后导入`)
  } catch (error) { ElMessage.error(error instanceof Error ? error.message : '读取 Excel 失败') }
  finally { reading.value = false }
}
function invalid(row: Row): string {
  const temp = row.tempName.trim()
  const two = (value: string, label: string) => value && !/^\d{2}$/.test(value.trim()) ? `${label}须为两位数字` : ''
  if (temp) {
    if (temp.length > 20) return '临时位名称最多20字'
    if (temp.includes('|')) return '临时位名称不能包含 |'
    if (row.areaCode) return '同一行不能同时填区域和临时位名称'
    return ''
  }
  if (!/^[A-Z]$/.test(row.areaCode)) return '区域须为单个大写字母 A-Z'
  const shelf = two(row.shelfCode, '架'); const level = two(row.levelCode, '层'); const cell = two(row.positionCode, '格')
  if (shelf || level || cell) return shelf || level || cell
  if (row.levelCode && !row.shelfCode) return '填层前须先填架'
  if (row.positionCode && !row.levelCode) return '填格前须先填层'
  return ''
}
async function save() {
  const error = rows.value.map((row, index) => ({ row, index })).find(({ row }) => invalid(row))
  if (error) { ElMessage.warning(`第 ${error.index + 1} 行：${invalid(error.row)}`); return }
  saving.value = true
  try {
    const data = rows.value.map((row, index) => ({
      areaCode: row.areaCode,
      shelfCode: row.shelfCode.trim(),
      levelCode: row.levelCode.trim(),
      positionCode: row.positionCode.trim(),
      tempName: row.tempName.trim(),
      locationType: row.tempName.trim() ? TEMP_LOCATION_TYPE : 'normal',
      sortOrder: String(index + 1),
      width: row.width == null ? '' : String(row.width),
      height: row.height == null ? '' : String(row.height),
      depth: row.depth == null ? '' : String(row.depth),
      remark: row.remark,
    }))
    ElMessage.success((await locationApi.importLocation(data, props.warehouseId)).data || '导入完成')
    emit('update:visible', false); emit('success')
  } finally { saving.value = false }
}
async function downloadTemplate() {
  const data = await locationApi.downloadImportTemplate()
  const url = URL.createObjectURL(new Blob([data as unknown as BlobPart]))
  const a = document.createElement('a'); a.href = url; a.download = '库位导入模板.xlsx'; a.click(); URL.revokeObjectURL(url)
}
</script>
