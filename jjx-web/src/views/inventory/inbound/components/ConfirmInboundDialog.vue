<template>
  <el-dialog
    :model-value="visible"
    title="确认入库 · 按明细选择库位"
    width="1280px"
    append-to-body
    :close-on-click-modal="false"
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="bulk-tip">按明细选择入库位置；格内序号1–99可留空。预检不占位，确认时重新校验。</div>
    <div class="bulk-bar">
      <span class="bulk-label">统一设置库位</span>
      <WarehouseSelector
        v-if="Object.keys(warehouseNames).length > 1"
        v-model="bulkWarehouseId"
        placeholder="选择本次入库仓库"
        style="width: 160px"
        @change="bulkLocationId = undefined"
      />
      <LocationLeafSelect
        v-model="bulkLocationId"
        :warehouse-id="bulkWarehouseId"
        :placement="placement.context()"
        style="width: 350px"
        :disabled="submitting || (placement.checking.value && loading)"
      />
      <el-button :disabled="!bulkLocationId || submitting" @click="applyBulk"
        >应用到本仓库所有行</el-button
      >
      <el-button
        :disabled="!bulkLocationId || !selectedRows.length || submitting"
        @click="applyBulkToSelected"
        >应用到选中（{{ selectedRows.length }}）</el-button
      >
      <el-button link :disabled="!selectedRows.length" @click="clearSelection">取消选择</el-button>
      <el-button link type="primary" :loading="placement.checking.value" @click="placement.refresh"
        >重新检查</el-button
      >
    </div>
    <el-alert
      v-if="placement.error.value"
      :title="placement.error.value"
      type="error"
      :closable="false"
    />
    <el-table
      ref="tableRef"
      v-loading="loading"
      :data="rows"
      border
      size="small"
      class="confirm-table"
      max-height="420"
      @selection-change="onSelectionChange"
    >
      <el-table-column type="selection" width="46" />
      <el-table-column prop="inboundNo" label="入库单号" width="150" />
      <el-table-column label="物料 / 批次" min-width="200"
        ><template #default="{ row }"
          ><div>{{ row.materialName }}</div>
          <div class="bulk-tip">{{ row.materialCode }} · {{ row.batchNo || '-' }}</div></template
        ></el-table-column
      >
      <el-table-column label="入库数量" width="110" align="right"
        ><template #default="{ row }"
          >{{ placement.incoming.value.find((item) => item.key === keyOf(row))?.quantity ?? '-' }}
          {{ row.unit }}</template
        ></el-table-column
      >
      <el-table-column label="入库库位" min-width="320"
        ><template #default="{ row }"
          ><LocationLeafSelect
            v-model="row.locationId"
            :warehouse-id="row.warehouseId"
            :placement="placement.context(keyOf(row))"
            :disabled="submitting"
            @change="refreshSlotUse(row.locationId)" /></template
      ></el-table-column>
      <el-table-column label="入库检查" min-width="220"
        ><template #default="{ row }"
          ><div :class="placement.rowCheck(keyOf(row))?.valid ? 'bulk-tip' : 'problem-text'">
            {{
              placement.measurement(keyOf(row))?.problem || placement.rowCheck(keyOf(row))?.message
            }}
          </div></template
        ></el-table-column
      >
      <el-table-column label="格内序号" width="110" align="center">
        <template #default="{ row }">
          <el-input-number
            v-model="row.slotNo"
            :min="1"
            :max="99"
            :controls="false"
            placeholder="1-99"
            style="width: 80px"
          />
        </template>
      </el-table-column>
      <el-table-column label="该格已用序号" width="130" align="center">
        <template #default="{ row }">{{ usedText(row.locationId) }}</template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="emit('update:visible', false)">取消</el-button>
      <el-button
        type="primary"
        :loading="submitting"
        :disabled="!allSelected || !placement.valid.value"
        @click="submit"
      >
        确认入库
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/** 确认入库专用弹窗（dev-20261125-002）：按明细行选库位，支持同一物料多库位。 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { inboundApi } from '@/api/inventory/inbound'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import WarehouseSelector from '@/components/Selector/WarehouseSelector.vue'
import { useInboundPlacement } from './useInboundPlacement'
import { stockItemApi } from '@/api/inventory/stockItem'
import { firstSlotConflict } from '@/utils/inventorySlot'

export interface ConfirmTarget {
  inboundId: string | number
  inboundNo?: string
  warehouseId?: string | number
  warehouseName?: string
}

interface ConfirmRow {
  inboundId: string
  inboundNo?: string
  warehouseId?: string | number
  itemId: number
  materialCode?: string
  materialName?: string
  batchNo?: string
  locationId?: string | number
  unit?: string
  /** 格内序号 1-99（dev-20261213-017）：空=不编号 */
  slotNo?: number
}

const props = withDefaults(
  defineProps<{ visible: boolean; orders: ConfirmTarget[]; submitting?: boolean }>(),
  { orders: () => [], submitting: false }
)
const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (
    e: 'confirm',
    selections: Array<{
      inboundId: string
      items: Array<{ itemId: number; locationId: number; slotNo?: number }>
    }>
  ): void
}>()

const loading = ref(false)
const rows = ref<ConfirmRow[]>([])
/** 库位 → 已占用格内序号（选号提示，避免撞号；后端仍以唯一键兜底） */
const slotUse = reactive<Record<number, number[]>>({})
async function refreshSlotUse(locationId?: string | number) {
  if (!locationId) return
  try {
    const res = await stockItemApi.locationSlots(String(locationId))
    slotUse[Number(locationId)] = (res.data || [])
      .map((row) => Number(row.slotNo))
      .filter((value) => value >= 1)
  } catch {
    slotUse[Number(locationId)] = []
  }
}
function usedText(locationId?: string | number): string {
  if (!locationId) return '-'
  const used = slotUse[Number(locationId)]
  return used && used.length ? used.join('、') : '无'
}
const bulkLocationId = ref<string>()
const bulkWarehouseId = ref<string | number>()
const tableRef = ref<any>()
const selectedRows = ref<ConfirmRow[]>([])

function onSelectionChange(selection: ConfirmRow[]) {
  selectedRows.value = selection
}

function clearSelection() {
  tableRef.value?.clearSelection?.()
}

const warehouseNames = reactive<Record<string, string>>({})
const keyOf = (row: ConfirmRow) => `${row.inboundId}:${row.itemId}`
const placement = useInboundPlacement(() =>
  props.visible
    ? (props.orders || []).map((order) => ({
        inboundId: Number(order.inboundId),
        items: rows.value
          .filter((row) => row.inboundId === String(order.inboundId))
          .map((row) => ({
            itemId: row.itemId,
            locationId: row.locationId ? Number(row.locationId) : undefined,
          })),
      }))
    : []
)
function applyTo(targets: ConfirmRow[]) {
  if (!bulkLocationId.value || !bulkWarehouseId.value) return
  targets
    .filter((row) => String(row.warehouseId) === String(bulkWarehouseId.value))
    .forEach((row) => {
      row.locationId = bulkLocationId.value
    })
  void refreshSlotUse(bulkLocationId.value)
}
function applyBulkToSelected() {
  applyTo(selectedRows.value)
}
function applyBulk() {
  applyTo(rows.value)
}

watch(
  () => [props.visible, props.orders] as const,
  async ([visible]) => {
    if (!visible) return
    loading.value = true
    rows.value = []
    bulkLocationId.value = undefined
    bulkWarehouseId.value = undefined
    Object.keys(warehouseNames).forEach((key) => delete warehouseNames[key])
    Object.keys(slotUse).forEach((key) => delete slotUse[Number(key)])
    try {
      for (const order of props.orders || []) {
        const detail = (await inboundApi.getById(String(order.inboundId))).data
        const items = detail?.items || []
        const warehouse = detail?.warehouseId ?? order.warehouseId
        warehouseNames[String(warehouse ?? '')] = order.warehouseName || detail?.warehouseName || ''
        if (!bulkWarehouseId.value) bulkWarehouseId.value = warehouse
        for (const item of items) {
          rows.value.push({
            inboundId: String(order.inboundId),
            inboundNo: order.inboundNo || detail?.inboundNo,
            warehouseId: warehouse,
            itemId: Number(item.inboundItemId || item.itemId),
            materialCode: item.materialCode,
            materialName: item.materialName,
            batchNo: item.batchNo || item.rollNo || '',
            locationId: item.locationId,
            unit: item.unit,
          })
        }
      }
    } finally {
      loading.value = false
    }
  },
  { immediate: true, deep: true }
)

const allSelected = computed(
  () => rows.value.length > 0 && rows.value.every((row) => !!row.locationId)
)

async function submit() {
  if (!allSelected.value || props.submitting || placement.checking.value) return
  if (!(await placement.refresh())) {
    ElMessage.warning('请处理行内入库检查，已选库位已保留')
    return
  }
  const conflict = firstSlotConflict(rows.value, slotUse)
  if (conflict) {
    ElMessage.warning(conflict)
    return
  }
  const grouped = new Map<string, Array<{ itemId: number; locationId: number; slotNo?: number }>>()
  for (const row of rows.value) {
    const slotNo = row.slotNo == null ? undefined : Number(row.slotNo)
    const list = grouped.get(row.inboundId) || []
    list.push({ itemId: row.itemId, locationId: Number(row.locationId), slotNo })
    grouped.set(row.inboundId, list)
  }
  emit(
    'confirm',
    Array.from(grouped.entries()).map(([inboundId, items]) => ({ inboundId, items }))
  )
}
</script>

<style scoped>
.problem-text {
  color: var(--el-color-danger);
  font-size: 12px;
}
.bulk-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
  flex-wrap: wrap;
}
.bulk-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.bulk-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.confirm-table {
  margin-top: 12px;
}
</style>
