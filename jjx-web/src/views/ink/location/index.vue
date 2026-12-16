<template>
  <div class="app-container">
    <el-form inline @submit.prevent="refresh">
      <el-form-item label="查看范围">
        <span class="scope-label">{{ scopeTitle }}</span>
        <el-button v-if="scopeRow" link type="primary" @click="viewAll">查看全部</el-button>
      </el-form-item>
      <el-form-item>
        <el-button @click="refresh">刷新</el-button>
      </el-form-item>
    </el-form>
    <div class="toolbar">
      <el-button
        v-hasPermi="['ink:edit']"
        type="primary"
        :disabled="!warehouseId || busy"
        @click="openCreate"
        >新增油墨位</el-button
      >
    </div>
    <el-alert
      title="油墨位从油墨仓 WH-INK 现有末级库位登记；编码、名称与层级跟随库位主数据，区域为油墨扩展属性。换位请移库，移库保留原批次及色号结存。"
      type="info"
      :closable="false"
    />
    <el-alert
      v-if="warehouseError"
      title="油墨仓库位加载失败"
      type="error"
      :closable="false"
      class="page-alert"
    />
    <el-alert v-if="error" :title="error" type="error" :closable="false" class="page-alert" />
    <el-table
      :key="tableKey"
      v-loading="loading"
      :data="tableData"
      row-key="locationId"
      border
      lazy
      :load="loadChildren"
      :tree-props="{ children: 'children', hasChildren: 'hasChildren' }"
      empty-text="当前范围暂无库位"
      class="location-table"
    >
      <el-table-column prop="locationCode" label="编码" min-width="170" />
      <el-table-column label="名称" min-width="230" show-overflow-tooltip>
        <template #default="{ row }">
          <el-button link type="primary" @click="viewNode(row)">{{
            row.locationName
          }}</el-button>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag v-bind="LocationStatusEnum.getTagProps(statusOf(row))">{{
            LocationStatusEnum.getLabel(statusOf(row))
          }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="当前占用" min-width="300">
        <template #default="{ row }">
          <span>{{ occupancyText(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220">
        <template #default="{ row }">
          <template v-if="inkOf(row)">
            <el-button v-hasPermi="['ink:edit']" link type="primary" @click="openEdit(row)"
              >编辑</el-button
            >
            <el-button
              v-hasPermi="['ink:edit']"
              link
              :disabled="toggleDisabled(row)"
              @click="toggle(row)"
              >{{ statusOf(row) === LocationStatusEnum.NORMAL.value ? '停用' : '启用' }}</el-button
            >
            <el-button
              v-if="inkOf(row)?.batchId"
              v-hasPermi="['ink:edit']"
              link
              type="primary"
              @click="openMove(row)"
              >移库</el-button
            >
          </template>
        </template>
      </el-table-column>
    </el-table>

    <AppDialog
      v-model="editing"
      :title="editingCode ? '编辑油墨位' : '新增油墨位'"
      width="560px"
      :close-on-click-modal="false"
    >
      <el-form label-width="90px">
        <el-form-item label="库位" required>
          <LocationLeafSelect
            v-if="!editingCode"
            v-model="form.locationId"
            :warehouse-id="warehouseId"
            :disabled="!warehouseId"
            :fetch-leaves="fetchCandidates"
            :load-location="loadCandidate"
            placeholder="搜索 WH-INK 启用末级库位（名称或编码）"
            @change="onLocationChange"
          />
          <el-input v-else :model-value="form.code + ' · ' + form.name" disabled />
        </el-form-item>
        <template v-if="editingCode">
          <el-form-item label="编码"><el-input :model-value="form.code" disabled /></el-form-item>
          <el-form-item label="位置名称"
            ><el-input :model-value="form.name" disabled
          /></el-form-item>
        </template>
        <el-form-item label="区域">
          <el-input v-model="form.area" maxlength="100" placeholder="留空则按库位区段自动带出" />
        </el-form-item>
        <el-alert
          v-if="!editingCode"
          type="info"
          :closable="false"
          title="编码/名称跟随 WH-INK 库位主数据；如需新建库位，请到仓库库位维护或批量生成。"
        />
      </el-form>
      <template #footer>
        <el-button :disabled="busy" @click="editing = false">取消</el-button>
        <el-button type="primary" :loading="busy" @click="save">保存</el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="moving"
      title="移库"
      width="520px"
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form label-width="90px">
        <el-form-item label="批次">{{ movingBatch?.batchNo }}</el-form-item>
        <el-form-item label="原位置">{{ movingBatch?.fromCode }}</el-form-item>
        <el-form-item label="目标空位" required>
          <InkLocationPicker
            v-if="moving"
            v-model="moveForm.toLocationId"
            v-model:slot-no="moveForm.toSlotNo"
          />
        </el-form-item>
        <el-form-item label="原因" required>
          <el-input v-model="moveForm.reason" type="textarea" maxlength="300" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="busy" @click="moving = false">取消</el-button>
        <el-button type="primary" :loading="busy" @click="move">确认移库</el-button>
      </template>
    </AppDialog>
  </div>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import InkLocationPicker from '@/views/ink/stock/components/InkLocationPicker.vue'
import { LocationStatusEnum } from '@/enums/inventory/LocationEnum'
import { inkLocationApi, type InkLocation } from '@/api/engineering/inkLocation'
import type { LocationLeafOption, LocationNode } from '@/types/inventory/location'

defineOptions({ name: 'InkLocation' })

const warehouseId = ref<number | null>(null)
const warehouseError = ref(false)
const rootRows = ref<LocationNode[]>([])
const scopeRow = ref<LocationNode | null>(null)
const tableKey = ref(0)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const inkByLocation = ref<Map<number, InkLocation>>(new Map())
const editing = ref(false)
const editingCode = ref('')
const moving = ref(false)
const movingBatch = ref<{
  batchId: number
  batchNo?: string
  fromCode: string
  revision: number
}>()
const form = reactive<{ locationId: string; code: string; name: string; area: string }>({
  locationId: '',
  code: '',
  name: '',
  area: '',
})
const moveForm = reactive<{ toLocationId: string; toSlotNo: number | null; reason: string }>({
  toLocationId: '',
  toSlotNo: null,
  reason: '',
})
let generation = 0

const scopeTitle = computed(() => {
  const row = scopeRow.value
  if (!row) return '全部 WH-INK 库位'
  return row.path || row.locationName
})
/** 树表格首屏只渲染区；选中节点后以该节点为根查看其子树（子级仍按需懒加载）。 */
const tableData = computed<LocationNode[]>(() =>
  scopeRow.value ? [scopeRow.value] : rootRows.value
)

function inkOf(row: LocationNode): InkLocation | undefined {
  return inkByLocation.value.get(row.locationId)
}
function statusOf(row: LocationNode): string {
  return inkOf(row)?.status ?? row.status
}
function remainingText(ink: InkLocation): string {
  return ink.remainingGrams == null ? '—' : String(ink.remainingGrams)
}
function occupancyText(row: LocationNode): string {
  const ink = inkOf(row)
  if (!ink) return row.leaf ? '未登记' : '—'
  if (ink.batchId == null) return '空位'
  const slot = ink.slotNo == null ? '' : `小格号 ${ink.slotNo} · `
  return `${slot}${ink.batchNo ?? ''} · ${ink.colorNo ?? ''} · 剩余 ${remainingText(ink)} g`
}
function toggleDisabled(row: LocationNode): boolean {
  const ink = inkOf(row)
  if (busy.value || !ink) return true
  return !ink.free && statusOf(row) === LocationStatusEnum.NORMAL.value
}

async function loadRoots() {
  if (!warehouseId.value) {
    rootRows.value = []
    return
  }
  const result = await inkLocationApi.treeChildren(warehouseId.value, null)
  rootRows.value = result.data || []
}
async function loadOccupancy() {
  const params: { locationId?: number } = {}
  if (scopeRow.value) params.locationId = scopeRow.value.locationId
  const result = await inkLocationApi.list(params)
  const map = new Map<number, InkLocation>()
  for (const record of result.data?.records || []) map.set(Number(record.locationId), record)
  inkByLocation.value = map
}
async function refresh() {
  const current = ++generation
  loading.value = true
  error.value = ''
  scopeRow.value = null
  try {
    if (!warehouseId.value) {
      rootRows.value = []
      inkByLocation.value = new Map()
      return
    }
    await Promise.all([loadRoots(), loadOccupancy()])
    if (current === generation) tableKey.value++
  } catch (e: any) {
    if (current === generation) error.value = e?.message || '油墨库位加载失败'
  } finally {
    if (current === generation) loading.value = false
  }
}
async function reloadOccupancy() {
  const current = ++generation
  try {
    await loadOccupancy()
  } catch (e: any) {
    if (current === generation) ElMessage.error(e?.message || '油墨位占用加载失败')
  }
}
async function loadChildren(
  row: LocationNode,
  _treeNode: unknown,
  resolve: (data: LocationNode[]) => void
) {
  if (!warehouseId.value) {
    resolve([])
    return
  }
  try {
    const result = await inkLocationApi.treeChildren(warehouseId.value, row.locationId)
    resolve(result.data || [])
  } catch (e: any) {
    ElMessage.error(e?.message || '库位加载失败')
    resolve([])
  }
}
async function viewNode(row: LocationNode) {
  if (scopeRow.value?.locationId === row.locationId) return
  if (busy.value) return
  scopeRow.value = row
  tableKey.value++
  await reloadOccupancy()
}
async function viewAll() {
  if (!scopeRow.value) return
  await refresh()
}

function openCreate() {
  if (busy.value) return
  editingCode.value = ''
  Object.assign(form, { locationId: '', code: '', name: '', area: '' })
  editing.value = true
}
function openEdit(row: LocationNode) {
  const ink = inkOf(row)
  if (!ink || busy.value) return
  editingCode.value = ink.code
  Object.assign(form, {
    locationId: String(ink.locationId),
    code: ink.code,
    name: ink.name,
    area: ink.area || '',
  })
  editing.value = true
}
function fetchCandidates(_warehouseId: number, keyword: string, limit: number) {
  return inkLocationApi.registerLeaves(keyword, limit)
}
function loadCandidate(locationId: number) {
  return inkLocationApi.registerLeaf(locationId)
}
function onLocationChange(item: LocationLeafOption | null) {
  if (!item) {
    form.code = ''
    form.name = ''
    return
  }
  form.code = item.locationCode || ''
  form.name = item.locationName || ''
  const match = /^([A-Z])区/.exec(item.locationName || '')
  if (match && !form.area.trim()) form.area = `${match[1]}区`
}
async function save() {
  if (busy.value) return
  if (!editingCode.value && !form.locationId) {
    ElMessage.warning('请选择 WH-INK 启用末级库位')
    return
  }
  const existing = !!editingCode.value
  busy.value = true
  try {
    const area = form.area.trim() || undefined
    if (existing) await inkLocationApi.update(editingCode.value, { area })
    else await inkLocationApi.create({ locationId: Number(form.locationId), area })
    editing.value = false
    ElMessage.success(existing ? '油墨位已更新' : '油墨位已登记')
    await reloadOccupancy()
  } catch (e: any) {
    ElMessage.error(e?.message || '油墨位保存失败')
  } finally {
    busy.value = false
  }
}
async function toggle(row: LocationNode) {
  const ink = inkOf(row)
  if (!ink || busy.value) return
  const enabled = statusOf(row) !== LocationStatusEnum.NORMAL.value
  busy.value = true
  try {
    await ElMessageBox.confirm(`确定${enabled ? '启用' : '停用'}位置 ${ink.code}？`, '油墨位档案')
    await inkLocationApi.status(ink.code, enabled)
    await reloadOccupancy()
  } catch (e: any) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e?.message || '位置状态修改失败')
  } finally {
    busy.value = false
  }
}
function openMove(row: LocationNode) {
  const ink = inkOf(row)
  if (!ink || ink.batchId == null || ink.revision == null || busy.value) return
  movingBatch.value = {
    batchId: ink.batchId,
    batchNo: ink.batchNo,
    fromCode: ink.code,
    revision: ink.revision,
  }
  Object.assign(moveForm, { toLocationId: '', toSlotNo: null, reason: '' })
  moving.value = true
}
async function move() {
  if (busy.value || !movingBatch.value) return
  if (!moveForm.toLocationId || !moveForm.reason.trim()) {
    ElMessage.warning('请选择目标空位并填写原因')
    return
  }
  busy.value = true
  try {
    await inkLocationApi.move(movingBatch.value.batchId, {
      toLocationId: Number(moveForm.toLocationId),
      toSlotNo: moveForm.toSlotNo,
      expectedRevision: movingBatch.value.revision,
      reason: moveForm.reason.trim(),
    })
    moving.value = false
    ElMessage.success('移库完成，批次及结存保留')
    await reloadOccupancy()
  } catch (e: any) {
    ElMessage.error(e?.message || '移库失败，请刷新后重试')
  } finally {
    busy.value = false
  }
}

onMounted(async () => {
  try {
    const result = await inkLocationApi.warehouse()
    warehouseId.value = Number(result.data) || null
  } catch {
    warehouseError.value = true
    return
  }
  if (warehouseId.value) await refresh()
})
onBeforeUnmount(() => {
  generation++
})
</script>
<style scoped>
.scope-label {
  margin-right: 8px;
  color: var(--el-text-color-regular);
}
.toolbar {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  align-items: center;
  margin: 12px 0;
}
.page-alert {
  margin: 8px 0;
}
.location-table {
  margin-top: 12px;
}
</style>