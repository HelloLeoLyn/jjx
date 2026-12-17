<template>
  <div class="app-container">
    <el-form inline @submit.prevent="load">
      <el-form-item v-if="!isLockedLocation" label="仓库">
        <el-select v-model="warehouseId" placeholder="请选择仓库" style="width: 220px" @change="load">
          <el-option v-for="w in warehouses" :key="w.warehouseId" :label="w.warehouseName" :value="Number(w.warehouseId)" />
        </el-select>
      </el-form-item>
      <el-form-item label="位置"><el-input v-model="keyword" clearable placeholder="名称、编码或完整路径" /></el-form-item>
      <el-form-item><el-button @click="load">刷新</el-button></el-form-item>
    </el-form>
    <div class="toolbar">
      <el-button v-hasPermi="['inventory:storage-location:add']" type="primary" :disabled="!warehouseId" @click="edit()">新增位置</el-button>
      <el-button v-hasPermi="['inventory:storage-location:add']" :disabled="!warehouseId" @click="openGenerate">批量生成</el-button>
      <el-button v-hasPermi="['inventory:storage-location:add']" :disabled="!warehouseId" @click="importVisible = true">导入</el-button>
      <el-button :disabled="!warehouseId" @click="exportLocations">导出</el-button>
    </div>
    <el-alert title="位置名称与编码按“区-架-层-格”标准段生成，临时位单独维护；库存存放在末级位置，上级按单位汇总。已有库存的位置请使用“细分并分配库存”。" type="info" :closable="false" />
    <el-table :key="tableKey" v-loading="loading" :data="filtered" row-key="locationId" border lazy :load="loadChildren" style="margin-top: 12px" :tree-props="{ children: 'children', hasChildren: 'hasChildren' }" empty-text="当前仓库暂无位置">
      <el-table-column prop="locationName" label="位置名称" min-width="240" show-overflow-tooltip />
      <el-table-column prop="locationCode" label="编码" min-width="150" />
      <el-table-column label="收 / 发 / 结存" min-width="270">
        <template #default="{ row }">
          <div v-for="b in row.balances" :key="b.unit">{{ number(b.received) }} / {{ number(b.issued) }} / {{ number(b.quantity) }} {{ b.unit }}<span v-if="Number(b.reserved)">（预留 {{ number(b.reserved) }}）</span></div>
          <span v-if="!row.balances.length">暂无库存流水</span>
        </template>
      </el-table-column>
      <el-table-column label="容量管理" min-width="160">
        <template #default="{ row }"><span v-if="row.capacityEnabled">{{ number(row.usedCapacity) }} / {{ number(row.capacity) }} {{ row.capacityUnit }}</span><span v-else>未启用</span></template>
      </el-table-column>
      <el-table-column label="状态" width="90"><template #default="{ row }"><el-tag v-bind="LocationStatusEnum.getTagProps(row.status)">{{ LocationStatusEnum.getLabel(row.status) }}</el-tag></template></el-table-column>
      <el-table-column label="操作" min-width="250" fixed="right">
        <template #default="{ row }">
          <el-button v-hasPermi="['inventory:storage-location:edit']" link type="primary" @click="edit(row)">编辑</el-button>
          <el-button v-if="row.status === LocationStatusEnum.NORMAL.value" v-hasPermi="['inventory:storage-location:add']" link type="primary" :disabled="row.leaf && occupied(row) && !canSubdivide" :title="addChildHint(row)" @click="addChild(row)">{{ row.leaf && occupied(row) ? '细分并分配库存' : '新增下级' }}</el-button>
          <el-button v-hasPermi="['inventory:storage-location:edit']" link @click="toggle(row)">{{ row.status === LocationStatusEnum.NORMAL.value ? '停用' : '启用' }}</el-button>
          <el-button v-hasPermi="['inventory:storage-location:delete']" link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-dialog v-model="visible" :title="form.locationId ? '编辑位置' : '新增位置'" width="640px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" label-width="110px" :rules="rules">
        <el-form-item label="位置类型">
          <el-select v-model="form.locationType" :disabled="legacy" style="width: 100%">
            <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <template v-if="isTemp">
          <el-form-item label="临时位名称" prop="tempName"><el-input v-model="form.tempName" maxlength="20" show-word-limit placeholder="例如 印刷室；≤20字，不能包含 |" /></el-form-item>
          <el-form-item label="位置编码"><el-input :model-value="tempCodePreview" disabled /></el-form-item>
        </template>
        <template v-else-if="legacy">
          <el-form-item label="标准提示"><el-alert type="warning" :closable="false" title="旧版非标位置：名称与编码不可修改，只能维护类型/容量/状态/备注；新位置请按区/架/层/格标准新建。" /></el-form-item>
          <el-form-item label="位置名称"><el-input :model-value="form.legacyName" disabled /></el-form-item>
          <el-form-item label="位置编码"><el-input :model-value="form.legacyCode" disabled /></el-form-item>
        </template>
        <template v-else>
          <el-form-item label="区域" prop="areaCode">
            <el-select v-model="form.areaCode" placeholder="A-Z" style="width: 100%">
              <el-option v-for="area in areaOptions" :key="area" :label="area + '区'" :value="area" />
            </el-select>
          </el-form-item>
          <el-form-item label="架">
            <el-select v-model="form.shelfCode" clearable placeholder="留空表示到区为止" style="width: 100%">
              <el-option v-for="n in twoDigitOptions" :key="n" :label="n + '架'" :value="n" />
            </el-select>
          </el-form-item>
          <el-form-item label="层">
            <el-select v-model="form.levelCode" clearable :disabled="!form.shelfCode" placeholder="须先选架" style="width: 100%">
              <el-option v-for="n in twoDigitOptions" :key="n" :label="n + '层'" :value="n" />
            </el-select>
          </el-form-item>
          <el-form-item label="格">
            <el-select v-model="form.positionCode" clearable :disabled="!form.levelCode" placeholder="须先选层；末级位置才能存放库存" style="width: 100%">
              <el-option v-for="n in twoDigitOptions" :key="n" :label="n + '格'" :value="n" />
            </el-select>
          </el-form-item>
          <el-form-item label="位置名称"><el-input :model-value="previewName || '按段自动生成'" disabled /></el-form-item>
          <el-form-item label="位置编码"><el-input :model-value="previewCode || '按段自动生成'" disabled /></el-form-item>
        </template>
        <el-form-item label="容量管理"><el-switch v-model="form.capacityEnabled" /><span class="hint">按库存记账单位限制容量</span></el-form-item>
        <template v-if="form.capacityEnabled">
          <el-form-item label="容量"><el-input-number v-model="form.capacity" :min="0" :precision="4" /></el-form-item>
          <el-form-item label="容量单位"><el-select v-model="form.capacityUnit" placeholder="请选择库存记账单位"><el-option v-for="unit in units" :key="unit.value" :label="unit.label" :value="unit.value" /></el-select></el-form-item>
          <el-alert title="不同单位不会自动换算；上级含多种单位库存时，请关闭容量管理。" type="info" :closable="false" />
        </template>
        <el-form-item label="尺寸（cm）"><div class="dimensions"><el-input-number v-model="form.width" :min="0" placeholder="宽，可不填" /><el-input-number v-model="form.height" :min="0" placeholder="高，可不填" /><el-input-number v-model="form.depth" :min="0" placeholder="深，可不填" /></div></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sortOrder" :min="0" /></el-form-item>
        <el-form-item label="状态"><el-radio-group v-model="form.status"><el-radio v-for="item in LocationStatusEnum.items" :key="item.value" :value="item.value">{{ item.label }}</el-radio></el-radio-group></el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="visible = false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
    <el-dialog v-model="generateVisible" title="批量生成标准库位" width="640px" :close-on-click-modal="false">
      <el-form label-width="110px">
        <el-form-item label="区域">
          <el-select v-model="gen.areaCode" placeholder="A-Z" style="width: 100%"><el-option v-for="area in areaOptions" :key="area" :label="area + '区'" :value="area" /></el-select>
        </el-form-item>
        <el-form-item label="架号区间">
          <el-input-number v-model="gen.shelfFrom" :min="1" :max="9" :precision="0" controls-position="right" style="width: 120px" />
          <span class="range-sep">至</span>
          <el-input-number v-model="gen.shelfTo" :min="1" :max="9" :precision="0" controls-position="right" style="width: 120px" />
        </el-form-item>
        <el-form-item label="层号区间">
          <el-input-number v-model="gen.levelFrom" :min="1" :max="9" :precision="0" controls-position="right" style="width: 120px" />
          <span class="range-sep">至</span>
          <el-input-number v-model="gen.levelTo" :min="1" :max="9" :precision="0" controls-position="right" style="width: 120px" />
        </el-form-item>
        <el-form-item label="格号区间">
          <el-input-number v-model="gen.cellFrom" :min="1" :max="9" :precision="0" controls-position="right" style="width: 120px" />
          <span class="range-sep">至</span>
          <el-input-number v-model="gen.cellTo" :min="1" :max="9" :precision="0" controls-position="right" style="width: 120px" />
        </el-form-item>
        <el-form-item label="预览"><span class="hint">{{ genPreview }}</span></el-form-item>
        <el-alert title="区保持单选；架/层/格各按 01–09 范围自动补齐父节点并生成末级格；已存在的格会跳过，不会重复建节点。" type="info" :closable="false" />
      </el-form>
      <template #footer><el-button @click="generateVisible = false">取消</el-button><el-button type="primary" :loading="generating" @click="doGenerate">生成</el-button></template>
    </el-dialog>
    <LocationSubdivisionDialog v-if="subdivision" :location="subdivision" @close="subdivision = undefined" @success="subdivision = undefined; load()" />
    <LocationImportDialog v-if="warehouseId" v-model:visible="importVisible" :warehouse-id="warehouseId" @success="load" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
import { warehouseApi } from '@/api/inventory/warehouse'
import { locationApi } from '@/api/inventory/location'
import { dictApi } from '@/api/system/dict'
import { hasPermi } from '@/directives'
import { LocationStatusEnum, LocationTypeEnum, TEMP_LOCATION_TYPE } from '@/enums/inventory/LocationEnum'
import type { LocationNode, StorageLocationSaveDTO, StorageLocationUpdateDTO } from '@/types/inventory/location'
import type { InventoryWarehouse } from '@/types/inventory/warehouse'
import LocationImportDialog from '@/components/inventory/LocationImportDialog.vue'
import LocationSubdivisionDialog from '@/components/inventory/LocationSubdivisionDialog.vue'
defineOptions({ name: 'WarehouseLocation' })

interface LocationForm {
  locationId?: number
  locationType: string
  areaCode: string
  shelfCode: string | null
  levelCode: string | null
  positionCode: string | null
  tempName: string
  capacityEnabled: boolean
  capacityUnit: string | null
  capacity: number | null
  width: number | null
  height: number | null
  depth: number | null
  sortOrder: number
  status: string
  remark: string
  legacyName: string
  legacyCode: string
}

const STANDARD_NAME = /^([A-Z])区(?:-(\d{2})架(?:-(\d{2})层(?:-(\d{2})格)?)?)?$/
const areaOptions = Array.from({ length: 26 }, (_, index) => String.fromCharCode(65 + index))
const twoDigitOptions = Array.from({ length: 100 }, (_, index) => String(index).padStart(2, '0'))
const pad2 = (value: number) => String(value).padStart(2, '0')
const typeOptions = LocationTypeEnum.items

const route = useRoute()
/** 刀模/菲林库位入口（dev-20261215-024 / dev-20261216-031）：复用本页但锁死对应仓库，不显示仓库选择。 */
const LOCKED_WAREHOUSE_CODES: Record<string, string> = { DieLocation: 'WH-DIE', FilmLocation: 'WH-FLM' }
const lockedWarehouseCode = computed(() => LOCKED_WAREHOUSE_CODES[String(route.name || '')] || '')
const isDieLocation = computed(() => route.name === 'DieLocation')
const isFilmLocation = computed(() => route.name === 'FilmLocation')
const isLockedLocation = computed(() => Boolean(lockedWarehouseCode.value))
const warehouses = ref<InventoryWarehouse[]>([])
const warehouseId = ref<number>()
const nodes = ref<LocationNode[]>([])
const keyword = ref('')
const tableKey = ref(0)
const loading = ref(false)
const visible = ref(false)
const saving = ref(false)
const importVisible = ref(false)
const subdivision = ref<LocationNode>()
const legacy = ref(false)
const codePrefix = ref('')
const formRef = ref<FormInstance>()
const units = ref<{ value: string; label: string }[]>([])
const generateVisible = ref(false)
const generating = ref(false)
const gen = reactive({ areaCode: '', shelfFrom: 1, shelfTo: 1, levelFrom: 1, levelTo: 1, cellFrom: 1, cellTo: 9 })
const canSubdivide = computed(() => ['inventory:storage-location:add', 'inventory:storage-location:edit', 'inventory:transfer:add', 'inventory:transfer:edit', 'inventory:transfer:approve'].every(permission => hasPermi(permission)))

const blank = (): LocationForm => ({ locationId: undefined, locationType: 'normal', areaCode: '', shelfCode: null, levelCode: null, positionCode: null, tempName: '', capacityEnabled: false, capacity: null, capacityUnit: null, width: null, height: null, depth: null, sortOrder: 0, status: LocationStatusEnum.NORMAL.value, remark: '', legacyName: '', legacyCode: '' })
const form = reactive(blank())
const isTemp = computed(() => form.locationType === TEMP_LOCATION_TYPE)
const rules = computed(() => ({
  areaCode: !isTemp.value && !legacy.value ? [{ required: true, message: '请选择区域', trigger: 'change' }] : [],
  tempName: isTemp.value ? [{ required: true, message: '请填写临时位名称', trigger: 'blur' }] : [],
}))
const previewName = computed(() => {
  if (!form.areaCode) return ''
  let name = `${form.areaCode}区`
  if (form.shelfCode) name += `-${form.shelfCode}架`
  if (form.shelfCode && form.levelCode) name += `-${form.levelCode}层`
  if (form.shelfCode && form.levelCode && form.positionCode) name += `-${form.positionCode}格`
  return name
})
const previewCode = computed(() => {
  if (!form.areaCode) return ''
  if (!codePrefix.value) return ''
  let code = `${codePrefix.value}${form.areaCode}`
  if (form.shelfCode) code += `-R${form.shelfCode}`
  if (form.shelfCode && form.levelCode) code += `L${form.levelCode}`
  if (form.shelfCode && form.levelCode && form.positionCode) code += `B${form.positionCode}`
  return code
})
const tempCodePreview = computed(() => codePrefix.value ? `${codePrefix.value}T-0001（自动编号）` : '按仓库用途码自动编号')
const genRange = (from: unknown, to: unknown) => {
  const start = Number(from)
  const end = Number(to)
  return Number.isInteger(start) && Number.isInteger(end) && start >= 1 && end <= 9 && start <= end
    ? { start, end }
    : null
}
const genPreview = computed(() => {
  if (!gen.areaCode) return '请先选择区域'
  const shelf = genRange(gen.shelfFrom, gen.shelfTo)
  if (!shelf) return '架号须在 01–09 之间且起始不大于结束'
  const level = genRange(gen.levelFrom, gen.levelTo)
  if (!level) return '层号须在 01–09 之间且起始不大于结束'
  const cell = genRange(gen.cellFrom, gen.cellTo)
  if (!cell) return '格号须在 01–09 之间且起始不大于结束'
  const total = (shelf.end - shelf.start + 1) * (level.end - level.start + 1) * (cell.end - cell.start + 1)
  const first = `${gen.areaCode}区-${pad2(shelf.start)}架-${pad2(level.start)}层-${pad2(cell.start)}格`
  const last = `${gen.areaCode}区-${pad2(shelf.end)}架-${pad2(level.end)}层-${pad2(cell.end)}格`
  return `架${pad2(shelf.start)}–${pad2(shelf.end)} × 层${pad2(level.start)}–${pad2(level.end)} × 格${pad2(cell.start)}–${pad2(cell.end)} = ${total} 个末级格；首个：${first}，末个：${last}`
})
const number = (value?: number | null) => value == null ? '—' : Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 4 })
const occupied = (row: LocationNode) => row.balances.some(b => Number(b.quantity) !== 0 || Number(b.reserved) !== 0)
function parseSegments(name: string) {
  const matched = STANDARD_NAME.exec(name || '')
  return matched ? { areaCode: matched[1], shelfCode: matched[2] ?? null, levelCode: matched[3] ?? null, positionCode: matched[4] ?? null } : null
}
function depthOf(row: LocationNode) {
  const segments = parseSegments(row.locationName)
  if (!segments) return 0
  return segments.positionCode ? 4 : segments.levelCode ? 3 : segments.shelfCode ? 2 : 1
}
function addChildHint(row: LocationNode) {
  if (depthOf(row) === 0) return '旧版非标位置不能在其下新增，请用标准段新建'
  if (depthOf(row) >= 4) return '格已是最末级'
  if (row.leaf && occupied(row) && !canSubdivide) return '有库存细分需同时具有库位编辑及移库新增、编辑、审核权限'
  return '按该位置的下一段新建'
}
function filterTree(rows: LocationNode[], predicate: (node: LocationNode) => boolean): LocationNode[] {
  return rows.flatMap(row => { const children = filterTree(row.children, predicate); return predicate(row) || children.length ? [{ ...row, children }] : [] })
}
const filtered = computed(() => {
  const needle = keyword.value.trim().toLowerCase()
  if (!needle) return nodes.value
  return filterTree(nodes.value, row => `${row.locationName} ${row.locationCode} ${row.path}`.toLowerCase().includes(needle))
})
async function loadChildren(row: LocationNode, _treeNode: unknown, resolve: (children: LocationNode[]) => void) {
  const selected = warehouseId.value
  if (!selected) { resolve([]); return }
  try {
    const response = await locationApi.children(selected, row.locationId)
    resolve(selected === warehouseId.value ? response.data || [] : [])
  } catch (error) {
    console.error('加载下级位置失败:', error)
    resolve([])
  }
}
let requestId = 0
async function loadNaming() {
  codePrefix.value = ''
  if (!warehouseId.value) return
  try { codePrefix.value = (await locationApi.naming(warehouseId.value)).data?.codePrefix || '' } catch { codePrefix.value = '' }
}
async function load() {
  const id = ++requestId
  nodes.value = []
  if (!warehouseId.value) { loading.value = false; return }
  loading.value = true
  try {
    await loadNaming()
    const response = await locationApi.children(warehouseId.value)
    if (id === requestId) {
      nodes.value = response.data || []
      tableKey.value++
    }
  } finally { if (id === requestId) loading.value = false }
}
function edit(row?: LocationNode) {
  const next = blank()
  legacy.value = false
  if (row) {
    const segments = parseSegments(row.locationName)
    legacy.value = !segments && row.locationType !== TEMP_LOCATION_TYPE
    next.locationId = row.locationId
    next.locationType = row.locationType || 'normal'
    next.capacityEnabled = !!row.capacityEnabled
    next.capacityUnit = row.capacityUnit ?? null
    next.capacity = row.capacity ?? null
    next.width = row.width ?? null
    next.height = row.height ?? null
    next.depth = row.depth ?? null
    next.sortOrder = row.sortOrder ?? 0
    next.status = row.status
    next.remark = row.remark ?? ''
    next.legacyName = row.locationName
    next.legacyCode = row.locationCode
    if (row.locationType === TEMP_LOCATION_TYPE) next.tempName = row.locationName
    else if (segments) Object.assign(next, segments)
  }
  Object.assign(form, next)
  visible.value = true
  formRef.value?.clearValidate()
}
function addChild(row: LocationNode) {
  if (row.leaf && occupied(row)) { subdivision.value = row; return }
  const segments = parseSegments(row.locationName)
  const depth = depthOf(row)
  if (!segments || depth >= 4) { ElMessage.warning('该位置不是可细分的标准分组节点'); return }
  edit()
  form.areaCode = segments.areaCode
  form.shelfCode = segments.shelfCode
  form.levelCode = segments.levelCode
  if (depth === 1) form.shelfCode = '01'
  else if (depth === 2) form.levelCode = '01'
  else form.positionCode = '01'
}
async function save() {
  if (!await formRef.value?.validate()) return
  if (isTemp.value) {
    const name = form.tempName.trim()
    if (!name || name.length > 20 || name.includes('|')) { ElMessage.warning('临时位名称须为 1-20 字且不能包含 |'); return }
  } else if (!legacy.value && !form.areaCode) { ElMessage.warning('请选择区域'); return }
  if (form.capacityEnabled && (!(Number(form.capacity) > 0) || !form.capacityUnit)) { ElMessage.warning('请填写大于0的容量并选择单位'); return }
  saving.value = true
  try {
    const payload: StorageLocationSaveDTO = {
      warehouseId: warehouseId.value!,
      locationType: form.locationType,
      tempName: '',
      capacityEnabled: form.capacityEnabled,
      capacityUnit: form.capacityUnit ?? null,
      capacity: form.capacity ?? null,
      width: form.width ?? null,
      height: form.height ?? null,
      depth: form.depth ?? null,
      sortOrder: form.sortOrder,
      status: form.status,
      remark: form.remark,
    }
    if (isTemp.value) payload.tempName = form.tempName.trim()
    else if (!legacy.value) {
      payload.areaCode = form.areaCode
      payload.shelfCode = form.shelfCode ?? ''
      payload.levelCode = form.shelfCode ? form.levelCode ?? '' : ''
      payload.positionCode = form.levelCode ? form.positionCode ?? '' : ''
    }
    if (form.locationId) await locationApi.update({ ...payload, locationId: form.locationId } as StorageLocationUpdateDTO)
    else await locationApi.add(payload)
    visible.value = false; ElMessage.success('位置已保存'); await load()
  } finally { saving.value = false }
}
function openGenerate() {
  gen.areaCode = ''
  gen.shelfFrom = 1
  gen.shelfTo = 1
  gen.levelFrom = 1
  gen.levelTo = 1
  gen.cellFrom = 1
  gen.cellTo = 9
  generateVisible.value = true
}
async function doGenerate() {
  if (!gen.areaCode) { ElMessage.warning('请选择区域'); return }
  const shelf = genRange(gen.shelfFrom, gen.shelfTo)
  if (!shelf) { ElMessage.warning('架号须在 01–09 之间且起始不大于结束'); return }
  const level = genRange(gen.levelFrom, gen.levelTo)
  if (!level) { ElMessage.warning('层号须在 01–09 之间且起始不大于结束'); return }
  const cell = genRange(gen.cellFrom, gen.cellTo)
  if (!cell) { ElMessage.warning('格号须在 01–09 之间且起始不大于结束'); return }
  const total = (shelf.end - shelf.start + 1) * (level.end - level.start + 1) * (cell.end - cell.start + 1)
  generating.value = true
  try {
    const created = (await locationApi.generate({
      warehouseId: warehouseId.value!, areaCode: gen.areaCode,
      shelfFrom: shelf.start, shelfTo: shelf.end,
      levelFrom: level.start, levelTo: level.end,
      cellFrom: cell.start, cellTo: cell.end,
    })).data || []
    ElMessage.success(`已生成 ${created.length} 个末级格${created.length < total ? '（已存在的格已跳过）' : ''}`)
    generateVisible.value = false
    await load()
  } finally { generating.value = false }
}
async function toggle(row: LocationNode) {
  const status = row.status === LocationStatusEnum.NORMAL.value ? LocationStatusEnum.DISABLED.value : LocationStatusEnum.NORMAL.value
  await ElMessageBox.confirm(`确认${LocationStatusEnum.getLabel(status)}“${row.path}”？存在库存或预留的位置无法停用。`, '修改位置状态')
  await locationApi.updateStatus(row.locationId, status); await load()
}
async function remove(row: LocationNode) {
  await ElMessageBox.confirm(`确认删除“${row.path}”？有下级或历史引用的位置需要保留，可在移空后停用。`, '删除位置', { type: 'warning' })
  await locationApi.delete(row.locationId); await load()
}
async function exportLocations() {
  const blob = await locationApi.export({ pageNum: 1, pageSize: 10, warehouseId: warehouseId.value })
  const url = URL.createObjectURL(new Blob([blob as unknown as BlobPart]))
  const a = document.createElement('a'); a.href = url; a.download = '库位列表.xlsx'; a.click(); URL.revokeObjectURL(url)
}
onMounted(async () => {
  warehouses.value = (await warehouseApi.getOptions()).data || []
  if (isLockedLocation.value) {
    const lockedWarehouse = warehouses.value.find(w => w.warehouseCode === lockedWarehouseCode.value)
    warehouseId.value = lockedWarehouse ? Number(lockedWarehouse.warehouseId) : undefined
    if (!lockedWarehouse) ElMessage.warning(`未找到${isFilmLocation.value ? '菲林仓 WH-FLM' : '刀模仓 WH-DIE'}，无法加载库位`)
  } else {
    const requested = Number(route.query.warehouseId)
    const selected = warehouses.value.find(w => Number(w.warehouseId) === requested) || warehouses.value[0]
    warehouseId.value = selected ? Number(selected.warehouseId) : undefined
  }
  await load()
  units.value = ((await dictApi.getItems('unit')).data || []).map(item => ({ value: item.itemValue, label: `${item.label} (${item.itemValue})` }))
})
</script>
<style scoped>
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.dimensions { display: flex; gap: 8px; flex-wrap: wrap; }
.dimensions :deep(.el-input-number) { width: 140px; }
.hint { margin-left: 12px; color: var(--el-text-color-secondary); }
.range-sep { margin: 0 8px; color: var(--el-text-color-secondary); }
</style>
