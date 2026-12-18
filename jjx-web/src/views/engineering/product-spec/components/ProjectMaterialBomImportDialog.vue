<template>
  <el-dialog
    v-model="visible"
    title="从 BOM 引入项目材料"
    width="880px"
    append-to-body
    destroy-on-close
    :close-on-click-modal="false"
  >
    <div class="bom-material-import">
      <div class="import-toolbar">
        <div class="version-picker">
          <span class="label">BOM 版本</span>
          <el-select
            :model-value="versionId ?? undefined"
            placeholder="选择 BOM 版本"
            :disabled="loadingVersions || !versions.length"
            style="width: 320px"
            @change="handleVersionChange"
          >
            <el-option
              v-for="version in versions"
              :key="version.bomId"
              :label="versionLabel(version)"
              :value="version.bomId"
            />
          </el-select>
        </div>
        <el-radio-group
          :model-value="overwriteExisting"
          :disabled="loadingItems || !existingCount"
          @change="handleOverwriteChange"
        >
          <el-radio :value="false">已有材料跳过</el-radio>
          <el-radio :value="true">用 BOM 覆盖已有材料</el-radio>
        </el-radio-group>
      </div>
      <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
      <el-alert v-else-if="itemError" :title="itemError" type="error" :closable="false" show-icon />
      <el-alert
        v-else-if="loadingVersions || loadingItems"
        title="正在加载 BOM 版本和材料行…"
        type="info"
        :closable="false"
        show-icon
      />
      <template v-else>
        <el-alert
          v-if="removedRows.length"
          :title="removedMessage"
          type="warning"
          :closable="false"
          show-icon
        />
        <el-alert
          v-if="existingCount"
          :title="existingMessage"
          type="info"
          :closable="false"
          show-icon
        />
        <el-table :data="rows" border size="small" max-height="360" empty-text="该 BOM 版本没有材料行">
          <el-table-column width="46" align="center">
            <template #header>
              <el-checkbox
                :model-value="allSelected"
                :indeterminate="someSelected"
                :disabled="!selectableIndexes.length"
                @change="(checked: any) => toggleAll(!!checked)"
              />
            </template>
            <template #default="{ row }">
              <el-checkbox
                :model-value="selected.has(row.index)"
                :disabled="!rowSelectable(row)"
                @change="(checked: any) => toggleRow(row, !!checked)"
              />
            </template>
          </el-table-column>
          <el-table-column label="材料" min-width="220">
            <template #default="{ row }">
              <span>{{ row.row.materialName || row.row.materialCode || '—' }}</span>
              <span v-if="row.row.materialCode" class="material-code">{{ row.row.materialCode }}</span>
            </template>
          </el-table-column>
          <el-table-column label="项目" min-width="140">
            <template #default="{ row }">{{ row.row.processName || '—' }}</template>
          </el-table-column>
          <el-table-column label="规格" min-width="140">
            <template #default="{ row }">{{ row.row.specification || '—' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="row.existingIndex === null ? 'success' : 'info'" size="small">
                {{ row.existingIndex === null ? '新增' : '已存在' }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
        <p class="import-summary">
          已选 {{ selectionCount }} 项（新增 {{ selectedNewCount }} 项，覆盖 {{ selectedOverwriteCount }}
          项）；确认只写入项目材料草稿，保存后生效，不回写 BOM。
        </p>
      </template>
    </div>
    <template #footer>
      <el-button @click="cancel">取消</el-button>
      <el-button type="primary" :disabled="!canConfirm" @click="confirmImport">确认引入</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { EngineeringBom } from '@/types/product/bom'
import type { ProjectMaterial } from '@/api/product/workSpec'
import { productBomApi } from '@/api/product/bom'
import { BomStatusEnum } from '@/enums/product'
import {
  buildBomImportRows,
  defaultBomImportSelection,
  projectMaterialsMissingFromBom,
  sortBomVersionsLatestFirst,
  type BomImportRow,
} from './bomMaterialImport'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    bomCode?: string
    currentMaterials?: ProjectMaterial[]
  }>(),
  { bomCode: '', currentMaterials: () => [] }
)

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirm: [payload: { rows: Record<string, any>[]; overwriteExisting: boolean }]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const versions = ref<EngineeringBom[]>([])
const versionId = ref<number | null>(null)
const items = ref<Record<string, any>[]>([])
const selected = ref<Set<number>>(new Set())
const overwriteExisting = ref(false)
const loadingVersions = ref(false)
const loadingItems = ref(false)
const error = ref('')
const itemError = ref('')
let versionsGeneration = 0
let itemsGeneration = 0

const rows = computed(() => buildBomImportRows(items.value, props.currentMaterials))
const removedRows = computed(() =>
  projectMaterialsMissingFromBom(props.currentMaterials || [], items.value)
)
const existingCount = computed(() => rows.value.filter((row) => row.existingIndex !== null).length)
const removedMessage = computed(() => {
  const names = removedRows.value
    .map((row) => row.materialName || row.materialCode || '—')
    .join('、')
  return `当前项目材料有 ${removedRows.value.length} 项不在该版本 BOM 中：${names}。引入不会自动删除这些行。`
})
const existingMessage = computed(
  () =>
    `已有 ${existingCount.value} 项材料默认跳过；如需更新，请选择“用 BOM 覆盖已有材料”并勾选对应行。`
)

function rowSelectable(row: BomImportRow) {
  return row.existingIndex === null || overwriteExisting.value
}
const selectableIndexes = computed(() =>
  rows.value
    .filter((row) => rowSelectable(row))
    .map((row) => row.index)
)
const allSelected = computed(
  () =>
    selectableIndexes.value.length > 0 &&
    selectableIndexes.value.every((index) => selected.value.has(index))
)
const someSelected = computed(
  () =>
    !allSelected.value && selectableIndexes.value.some((index) => selected.value.has(index))
)
const selectedRows = computed(() =>
  rows.value
    .filter((row) => selected.value.has(row.index))
    .map((row) => row.row)
)
const selectionCount = computed(() => selectedRows.value.length)
const selectedNewCount = computed(
  () => rows.value.filter((row) => row.existingIndex === null && selected.value.has(row.index)).length
)
const selectedOverwriteCount = computed(
  () => rows.value.filter((row) => row.existingIndex !== null && selected.value.has(row.index)).length
)
const canConfirm = computed(
  () =>
    !!versionId.value &&
    !loadingVersions.value &&
    !loadingItems.value &&
    !error.value &&
    !itemError.value &&
    selected.value.size > 0
)

watch(overwriteExisting, (value) => {
  const next = new Set(selected.value)
  rows.value.forEach((row) => {
    if (row.existingIndex === null) return
    if (value) next.add(row.index)
    else next.delete(row.index)
  })
  selected.value = next
})

function versionLabel(version: EngineeringBom) {
  const label = version.bomVersion || version.version || version.bomCode || String(version.bomId)
  const status =
    version.approveStatus != null ? BomStatusEnum.getLabel(Number(version.approveStatus)) : ''
  return [label, status, version.isCurrent ? '现行' : ''].filter(Boolean).join(' · ')
}

function resetSelection() {
  selected.value = defaultBomImportSelection(rows.value)
  overwriteExisting.value = false
}

function handleVersionChange(value: number | string | undefined) {
  const id = Number(value)
  if (!Number.isFinite(id) || id === versionId.value) return
  versionId.value = id
  void loadItems()
}

function handleOverwriteChange(value: string | number | boolean | undefined) {
  overwriteExisting.value = !!value
}

function toggleRow(row: BomImportRow, checked: boolean) {
  if (!rowSelectable(row)) return
  const next = new Set(selected.value)
  if (checked) next.add(row.index)
  else next.delete(row.index)
  selected.value = next
}

function toggleAll(checked: boolean) {
  selected.value = checked ? new Set(selectableIndexes.value) : new Set()
}

async function loadItems() {
  const bomId = versionId.value
  const generation = ++itemsGeneration
  items.value = []
  itemError.value = ''
  selected.value = new Set()
  overwriteExisting.value = false
  if (!bomId) {
    loadingItems.value = false
    return
  }
  loadingItems.value = true
  try {
    const res: any = await productBomApi.listEngineeringBomItem(bomId)
    if (generation !== itemsGeneration) return
    items.value = Array.isArray(res?.data) ? res.data : []
    resetSelection()
  } catch (cause) {
    if (generation !== itemsGeneration) return
    items.value = []
    itemError.value = 'BOM 材料行加载失败，请检查权限或网络后重试'
  } finally {
    if (generation === itemsGeneration) loadingItems.value = false
  }
}

async function reloadVersions() {
  const generation = ++versionsGeneration
  itemsGeneration++
  versions.value = []
  versionId.value = null
  items.value = []
  selected.value = new Set()
  overwriteExisting.value = false
  error.value = ''
  itemError.value = ''
  loadingItems.value = false
  if (!props.bomCode) {
    loadingVersions.value = false
    error.value = '当前项目没有可用的 BOM 编码，无法加载 BOM 版本'
    return
  }
  loadingVersions.value = true
  try {
    const res: any = await productBomApi.getBomVersions(props.bomCode)
    if (generation !== versionsGeneration) return
    const list = sortBomVersionsLatestFirst((res?.data || []) as EngineeringBom[])
    versions.value = list
    if (!list.length) {
      error.value = '未找到可用的 BOM 版本'
      return
    }
    versionId.value = list[0].bomId
    await loadItems()
  } catch (cause) {
    if (generation !== versionsGeneration) return
    versions.value = []
    versionId.value = null
    items.value = []
    error.value = 'BOM 版本加载失败，请检查权限或网络后重试'
  } finally {
    if (generation === versionsGeneration) loadingVersions.value = false
  }
}

function cancel() {
  visible.value = false
}

function confirmImport() {
  if (!canConfirm.value) return
  emit('confirm', { rows: selectedRows.value, overwriteExisting: overwriteExisting.value })
  visible.value = false
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      void reloadVersions()
      return
    }
    versionsGeneration++
    itemsGeneration++
    loadingVersions.value = false
    loadingItems.value = false
  },
  { immediate: true }
)
</script>

<style scoped>
.bom-material-import {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.import-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.version-picker {
  display: flex;
  align-items: center;
  gap: 8px;
}
.version-picker .label {
  color: #606266;
  font-size: 13px;
}
.material-code {
  margin-left: 6px;
  color: #909399;
  font-size: 12px;
}
.import-summary {
  margin: 0;
  color: #606266;
  font-size: 12px;
  line-height: 1.6;
}
</style>
