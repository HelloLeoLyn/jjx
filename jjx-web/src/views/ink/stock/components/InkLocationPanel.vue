<template>
  <el-alert
    title="油墨位从油墨仓 WH-INK 现有末级库位登记；每格可放序号 1-99 的批次，或整格占用 1 个批次（整格与其他序号互斥）。换位/改序号请移库或编辑，移库保留原批次及色号结存。"
    type="info"
    :closable="false"
  />
  <div class="toolbar">
    <el-input
      v-model="keyword"
      placeholder="编码、区域、批次或色号"
      clearable
      @keyup.enter="load"
    />
    <el-checkbox v-model="onlyFree">只看启用空位</el-checkbox>
    <el-button @click="load">刷新</el-button>
    <el-button v-hasPermi="['ink:edit']" type="primary" @click="edit()">登记油墨位</el-button>
    <el-tag>启用空位 {{ freeCount }} / 位置 {{ total }}</el-tag>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <el-table v-loading="loading" :data="displayRows" row-key="locationId">
    <el-table-column prop="code" label="编码" min-width="150" />
    <el-table-column prop="name" label="位置名称" min-width="130" />
    <el-table-column prop="area" label="区域" min-width="100" />
    <el-table-column prop="capacity" label="容量（序号）" width="110" />
    <el-table-column label="占用序号" width="140">
      <template #default="{ row }">{{ slotOccupancy(row) }}</template>
    </el-table-column>
    <el-table-column label="空闲序号数" width="110">
      <template #default="{ row }">{{ row.freeSlotCount ?? 0 }}</template>
    </el-table-column>
    <el-table-column label="状态" width="110"
      ><template #default="{ row }"
        ><el-tag v-bind="LocationStatusEnum.getTagProps(row.status)">{{
          LocationStatusEnum.getLabel(row.status)
        }}</el-tag
        ><span v-if="!row.enabled && row.status === LocationStatusEnum.NORMAL.value"
          >（上级停用/非末级）</span
        ></template
      ></el-table-column
    >
    <el-table-column label="当前占用" min-width="300">
      <template #default="{ row }">
        <template v-if="batchesOf(row).length">
          <div v-for="batch in batchesOf(row)" :key="batch.batchId" class="occupancy-row">
            <span>
              {{ slotText(batch.slotNo) }} · {{ batch.batchNo }} · {{ batch.colorNo }} · 剩余
              {{ batch.remainingGrams }} g
            </span>
            <el-button
              v-hasPermi="['ink:edit']"
              link
              type="primary"
              @click="openMove(row, batch)"
              >移库</el-button
            >
          </div>
        </template>
        <span v-else>{{ row.enabled ? '空位' : '无占用' }}</span>
      </template>
    </el-table-column>
    <el-table-column label="操作" width="180"
      ><template #default="{ row }">
        <el-button v-hasPermi="['ink:edit']" link @click="edit(row)">编辑</el-button>
        <el-button
          v-hasPermi="['ink:edit']"
          link
          :disabled="
            busy ||
            (row.status === LocationStatusEnum.NORMAL.value && batchesOf(row).length > 0)
          "
          @click="toggle(row)"
          >{{ row.status === LocationStatusEnum.NORMAL.value ? '停用' : '启用' }}</el-button
        >
        <el-button link @click="showHistory(row.code)">历史</el-button>
      </template></el-table-column
    >
  </el-table>
  <el-divider>旧文本位置归类</el-divider>
  <p>迁移会自动建立历史位置档案；如仍有未归类批次，可在此选定目标空位，原位置保留在移库历史。</p>
  <el-table :data="legacyRows" empty-text="没有未归类批次">
    <el-table-column prop="batchNo" label="批次" /><el-table-column
      prop="legacyText"
      label="旧位置"
    />
    <el-table-column label="操作"
      ><template #default="{ row }"
        ><el-button v-hasPermi="['ink:edit']" link @click="openLegacy(row)"
          >归类到位置</el-button
        ></template
      ></el-table-column
    >
  </el-table>
  <AppDialog
    v-model="editing"
    :title="editingCode ? '编辑油墨位' : '登记油墨位'"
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
        <el-form-item label="位置名称"><el-input :model-value="form.name" disabled /></el-form-item>
      </template>
      <el-form-item label="区域">
        <el-input v-model="form.area" maxlength="100" placeholder="留空则按库位区段自动带出" />
      </el-form-item>
      <el-form-item label="容量">最多 99 个序号（整格占用 1 个批次）</el-form-item>
      <el-alert
        v-if="!editingCode"
        type="info"
        :closable="false"
        title="编码/名称跟随 WH-INK 库位主数据；如需新建库位，请到仓库库位维护或批量生成。"
      />
    </el-form>
    <template #footer
      ><el-button :disabled="busy" @click="editing = false">取消</el-button
      ><el-button type="primary" :loading="busy" @click="save">保存</el-button></template
    >
  </AppDialog>
  <AppDialog
    v-model="moving"
    title="移库 / 旧位置归类"
    width="520px"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-form label-width="90px">
      <el-form-item label="批次">{{ movingBatch?.batchNo }}</el-form-item>
      <el-form-item label="原位置">{{
        locationSlotLabel(movingBatch?.fromCode, movingBatch?.fromSlot)
      }}</el-form-item>
      <el-form-item label="目标位置" required
        ><InkLocationPicker
          v-if="moving"
          v-model="moveForm.toLocationId"
          v-model:slot-no="moveForm.toSlotNo"
      /></el-form-item>
      <el-form-item label="原因" required
        ><el-input v-model="moveForm.reason" type="textarea" maxlength="300"
      /></el-form-item>
    </el-form>
    <template #footer
      ><el-button :disabled="busy" @click="moving = false">取消</el-button
      ><el-button type="primary" :loading="busy" @click="move">确认移库</el-button></template
    >
  </AppDialog>
  <AppDialog v-model="historyVisible" :title="`位置历史 · ${historyCode}`" width="900px">
    <el-table v-loading="historyLoading" :data="historyRows">
      <el-table-column prop="moveTime" label="时间" min-width="160" /><el-table-column
        prop="batchId"
        label="批次ID"
        width="90"
      />
      <el-table-column prop="operator" label="操作人" /><el-table-column
        prop="fromCode"
        label="从"
        min-width="120"
      />
      <el-table-column label="原序号" width="90"
        ><template #default="{ row }">{{ slotText(row.fromSlot) }}</template></el-table-column
      >
      <el-table-column prop="toCode" label="到" min-width="120" /><el-table-column
        label="目标序号"
        width="90"
        ><template #default="{ row }">{{ slotText(row.toSlot) }}</template></el-table-column
      >
      <el-table-column prop="reason" label="原因" min-width="150" />
    </el-table>
    <p>显示最近200条记录。</p>
  </AppDialog>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import { LocationStatusEnum } from '@/enums/inventory/LocationEnum'
import {
  inkLocationApi,
  type InkLocation,
  type InkLocationBatch,
  type InkLocationMove,
  type LegacyInkLocation,
} from '@/api/engineering/inkLocation'
import type { LocationLeafOption } from '@/types/inventory/location'
import InkLocationPicker from './InkLocationPicker.vue'
const props = defineProps<{ locationId?: number | null }>()
const keyword = ref(''),
  onlyFree = ref(false),
  freeCount = ref(0),
  total = ref(0)
const rows = ref<InkLocation[]>([]),
  legacyRows = ref<LegacyInkLocation[]>([])
const loading = ref(false),
  busy = ref(false),
  error = ref(''),
  editing = ref(false),
  editingCode = ref('')
const warehouseId = ref<number | null>(null)
const form = reactive<{ locationId: string | undefined; code: string; name: string; area: string }>({
  locationId: '',
  code: '',
  name: '',
  area: '',
})
const displayRows = computed(() =>
  rows.value.filter((row) => !onlyFree.value || (row.enabled && row.free))
)
/** 序号展示：空=整格；历史记录空序号同样按整格解释。 */
function slotText(slot?: number | null) {
  return slot == null ? '整格' : String(slot)
}
function locationSlotLabel(code?: string, slot?: number | null) {
  if (!code) return ''
  return slot == null ? code : `${code}-${slot}`
}
function slotOccupancy(row: InkLocation) {
  if (row.wholeOccupied) return '整格'
  return row.occupiedSlots?.length ? row.occupiedSlots.join('、') : '—'
}
function batchesOf(row: InkLocation): InkLocationBatch[] {
  if (row.batches?.length) return row.batches
  if (!row.batchId) return []
  return [
    {
      batchId: row.batchId,
      batchNo: row.batchNo,
      colorNo: row.colorNo,
      remainingGrams: row.remainingGrams,
      revision: row.revision,
      slotNo: row.slotNo,
    },
  ]
}
const moving = ref(false),
  movingBatch = ref<{
    batchId: number
    batchNo?: string
    fromCode: string
    fromSlot?: number | null
    revision: number
  }>()
const moveForm = reactive<{ toLocationId: string; toSlotNo: number | null; reason: string }>({
  toLocationId: '',
  toSlotNo: null,
  reason: '',
})
const historyVisible = ref(false),
  historyLoading = ref(false),
  historyCode = ref(''),
  historyRows = ref<InkLocationMove[]>([])
let generation = 0,
  historyGeneration = 0
async function load() {
  const current = ++generation
  loading.value = true
  error.value = ''
  try {
    const params: { keyword?: string; locationId?: number } = {
      keyword: keyword.value.trim() || undefined,
    }
    if (props.locationId != null) params.locationId = props.locationId
    const [result, legacy] = await Promise.all([
      inkLocationApi.list(params),
      inkLocationApi.legacy(),
    ])
    if (current === generation) {
      rows.value = result.data?.records || []
      freeCount.value = result.data?.freeCount || 0
      total.value = Number(result.data?.total ?? rows.value.length)
      legacyRows.value = legacy.data || []
    }
  } catch (e: any) {
    if (current === generation) error.value = e?.message || '位置加载失败'
  } finally {
    if (current === generation) loading.value = false
  }
}
async function ensureWarehouse() {
  if (warehouseId.value) return
  try {
    const result = await inkLocationApi.warehouse()
    warehouseId.value = Number(result.data) || null
  } catch {
    warehouseId.value = null
  }
}
function edit(row?: InkLocation) {
  if (busy.value) return
  editingCode.value = row?.code || ''
  Object.assign(form, {
    locationId: row ? String(row.locationId) : '',
    code: row?.code || '',
    name: row?.name || '',
    area: row?.area || '',
  })
  editing.value = true
  if (!row) void ensureWarehouse()
}
function fetchCandidates(_warehouseId: number, keywordText: string, limit: number) {
  return inkLocationApi.registerLeaves(keywordText, limit)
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
  if (!editingCode.value && !form.locationId)
    return ElMessage.warning('请选择 WH-INK 启用末级库位')
  busy.value = true
  try {
    const area = form.area.trim() || undefined
    if (editingCode.value) await inkLocationApi.update(editingCode.value, { area })
    else await inkLocationApi.create({ locationId: Number(form.locationId), area })
    editing.value = false
    ElMessage.success('油墨位已保存')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '油墨位保存失败')
  } finally {
    busy.value = false
  }
}
async function toggle(row: InkLocation) {
  if (busy.value) return
  busy.value = true
  try {
    const enabled = row.status !== LocationStatusEnum.NORMAL.value
    await ElMessageBox.confirm(`确定${enabled ? '启用' : '停用'}位置 ${row.code}？`, '油墨位档案')
    await inkLocationApi.status(row.code, enabled)
    await load()
  } catch (e: any) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e?.message || '位置状态修改失败')
  } finally {
    busy.value = false
  }
}
function openMove(row: InkLocation, batch?: InkLocationBatch) {
  const target = batch ?? batchesOf(row)[0]
  if (!target || target.revision == null || busy.value) return
  movingBatch.value = {
    batchId: target.batchId,
    batchNo: target.batchNo,
    fromCode: row.code,
    fromSlot: target.slotNo ?? null,
    revision: target.revision,
  }
  Object.assign(moveForm, { toLocationId: '', toSlotNo: null, reason: '' })
  moving.value = true
}
function openLegacy(row: LegacyInkLocation) {
  if (busy.value) return
  movingBatch.value = {
    batchId: row.batchId,
    batchNo: row.batchNo,
    fromCode: row.legacyText,
    fromSlot: null,
    revision: row.revision,
  }
  Object.assign(moveForm, { toLocationId: '', toSlotNo: null, reason: '旧文本位置归类' })
  moving.value = true
}
async function move() {
  if (busy.value || !movingBatch.value) return
  if (!moveForm.toLocationId || !moveForm.reason.trim())
    return ElMessage.warning('请选择目标位置并填写原因')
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
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '移库失败，请刷新后重试')
  } finally {
    busy.value = false
  }
}
async function showHistory(code: string) {
  const current = ++historyGeneration
  historyCode.value = code
  historyRows.value = []
  historyVisible.value = true
  historyLoading.value = true
  try {
    const result = await inkLocationApi.history(code)
    if (current === historyGeneration) historyRows.value = result.data || []
  } catch (e: any) {
    if (current === historyGeneration) ElMessage.error(e?.message || '历史加载失败')
  } finally {
    if (current === historyGeneration) historyLoading.value = false
  }
}
watch(
  () => props.locationId,
  () => {
    void load()
  }
)
onMounted(load)
onBeforeUnmount(() => {
  generation++
  historyGeneration++
})
</script>
<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  align-items: center;
  margin: 16px 0;
}
.toolbar .el-input {
  width: min(320px, 100%);
}
.occupancy-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  line-height: 1.8;
}
</style>
