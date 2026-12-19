<template>
  <el-dialog
    :model-value="visible"
    :title="`IQC 确认入库 · ${inboundNo || ''}`"
    width="1240px"
    append-to-body
    :close-on-click-modal="false"
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="posting-summary">
      <span>{{ warehouseName }} · {{ items.length }} 行材料</span
      ><span>仅允收数量进入可用库存<span v-if="hasQuarantine">，其余进入隔离台账</span></span>
    </div>
    <div class="bulk-bar">
      <span>统一设置库位</span>
      <LocationLeafSelect
        v-model="bulkLocationId"
        :warehouse-id="warehouseId"
        :placement="placement.context()"
        :disabled="loading || submitting"
        placeholder="查看推荐、占用及容量"
        style="width: 350px"
      />
      <el-button :disabled="!bulkLocationId || submitting" @click="applyBulk">应用到全部</el-button>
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
      show-icon
    />
    <el-table
      ref="tableRef"
      v-loading="loading"
      :data="items"
      size="small"
      max-height="500"
      class="posting-table"
      :row-class-name="rowClass"
      @selection-change="onSelectionChange"
    >
      <el-table-column type="selection" width="42" />
      <el-table-column label="物料" min-width="185"
        ><template #default="{ row }"
          ><strong>{{ row.materialName }}</strong>
          <div class="muted">
            {{ row.materialCode }}<span v-if="row.rollNo"> · 卷 {{ row.rollNo }}</span>
          </div>
          <div
            v-if="row.supplierMaterialName && row.supplierMaterialName !== row.materialName"
            class="muted"
          >
            供应商品名 {{ row.supplierMaterialName }}
          </div></template
        ></el-table-column
      >
      <el-table-column label="收货数量" width="115" align="right"
        ><template #default="{ row }"
          >{{ row.quantity }} <small>{{ row.unit }}</small></template
        ></el-table-column
      >
      <el-table-column label="可用入库" width="115" align="right"
        ><template #default="{ row }"
          >{{ Number(row.acceptedQuantity || 0) }} <small>{{ row.unit }}</small></template
        ></el-table-column
      >
      <el-table-column v-if="hasQuarantine" label="隔离数量" width="105" align="right"
        ><template #default="{ row }"
          >{{ Math.max(0, Number(row.quantity) - Number(row.acceptedQuantity || 0)) }}
          <small>{{ row.unit }}</small></template
        ></el-table-column
      >
      <el-table-column label="入库库位" min-width="320"
        ><template #default="{ row }"
          ><LocationLeafSelect
            v-model="row.locationId"
            :warehouse-id="warehouseId"
            :placement="placement.context(keyOf(row))"
            :disabled="submitting || loading" /></template
      ></el-table-column>
      <el-table-column label="入库检查" min-width="230"
        ><template #default="{ row }">
          <div v-if="placement.measurement(keyOf(row))?.problem" class="problem-text">
            {{ placement.measurement(keyOf(row))?.problem }}
          </div>
          <div v-if="placement.measurement(keyOf(row))?.area != null" class="muted">
            实测 {{ placement.measurement(keyOf(row))?.measured }} {{ row.unit }} · 面积
            {{ placement.measurement(keyOf(row))?.area }}㎡
          </div>
          <div
            v-if="placement.rowCheck(keyOf(row))"
            :class="placement.rowCheck(keyOf(row))?.valid ? 'muted' : 'problem-text'"
          >
            {{ placement.rowCheck(keyOf(row))?.message }}
          </div>
          <el-popover v-if="row.rollNo" trigger="click" width="320"
            ><template #reference><el-button link type="primary">核对实测宽长</el-button></template>
            <div>卷号 {{ row.rollNo }}</div>
            <div>宽 {{ row.rollWidthMm }} mm × 长 {{ row.rollLengthM }} m</div>
            <div>原收货数量与IQC允收量保持原凭证记录；需修正请到采购收货核对。</div>
            <el-button link type="primary" @click="goPurchase">去采购单核对</el-button></el-popover
          >
          <el-button v-else-if="row.rollPlan?.length" link type="primary" @click="openPlan(row)"
            >核对/修正卷计划</el-button
          >
        </template></el-table-column
      >
    </el-table>
    <div class="posting-note">
      空位不代表一定放得下；未配置容量的位置需现场核对尺寸与承重。预检不占位，确认入库时重新校验。
    </div>
    <template #footer
      ><el-button @click="emit('update:visible', false)">取消</el-button
      ><el-button
        type="primary"
        :loading="submitting"
        :disabled="loading || !allSelected || !placement.valid.value"
        @click="confirm"
        >{{ hasQuarantine ? '确认入库并生成隔离台账' : '确认入库' }}</el-button
      ></template
    >
    <RollReceiptPlanDialog v-model="planVisible" :item="planItem" @success="reload" />
  </el-dialog>
</template>
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { inboundApi } from '@/api/inventory/inbound'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import RollReceiptPlanDialog from '@/components/inventory/RollReceiptPlanDialog.vue'
import { useInboundPlacement } from './useInboundPlacement'
import { useUserStore } from '@/store/modules/user'
import type { InboundItemVO } from '@/types/inventory/inbound'
const props = defineProps<{ visible: boolean; inboundId?: number; inboundNo?: string }>()
const emit = defineEmits<{ (e: 'update:visible', value: boolean): void; (e: 'success'): void }>()
const userStore = useUserStore(),
  router = useRouter()
const loading = ref(false),
  submitting = ref(false)
type PostingRow = Omit<InboundItemVO, 'locationId'> & { locationId?: string | number }
const items = ref<PostingRow[]>([]),
  selectedRows = ref<PostingRow[]>([])
const warehouseId = ref<number>(),
  warehouseName = ref('')
const bulkLocationId = ref<string>(),
  tableRef = ref<any>()
const planItem = ref<InboundItemVO>(),
  planVisible = ref(false)
const keyOf = (row: PostingRow) => `${props.inboundId}:${row.inboundItemId || row.itemId}`
const hasQuarantine = computed(() =>
  items.value.some((row) => Number(row.quantity) > Number(row.acceptedQuantity || 0))
)
const allSelected = computed(
  () => items.value.length > 0 && items.value.every((row) => !!row.locationId)
)
const placement = useInboundPlacement(() =>
  props.visible && props.inboundId
    ? [
        {
          inboundId: props.inboundId,
          items: items.value.map((row) => ({
            itemId: Number(row.inboundItemId || row.itemId),
            locationId: row.locationId ? Number(row.locationId) : undefined,
          })),
        },
      ]
    : []
)
function rowClass({ row }: { row: PostingRow }) {
  return placement.measurement(keyOf(row))?.problem ||
    (row.locationId && placement.rowCheck(keyOf(row))?.valid === false)
    ? 'posting-problem'
    : ''
}
function onSelectionChange(rows: PostingRow[]) {
  selectedRows.value = rows
}
function clearSelection() {
  tableRef.value?.clearSelection?.()
}
function applyBulkToSelected() {
  if (bulkLocationId.value)
    selectedRows.value.forEach((row) => {
      row.locationId = bulkLocationId.value
    })
}
function applyBulk() {
  if (bulkLocationId.value)
    items.value.forEach((row) => {
      row.locationId = bulkLocationId.value
    })
}
function openPlan(row: PostingRow) {
  planItem.value = {
    ...row,
    locationId: row.locationId == null ? undefined : String(row.locationId),
  }
  planVisible.value = true
}
function goPurchase() {
  emit('update:visible', false)
  router.push('/purchase/order')
}
async function reload() {
  if (!props.inboundId) return
  loading.value = true
  const saved = new Map(
    items.value.map((row) => [String(row.inboundItemId || row.itemId), row.locationId])
  )
  try {
    const detail = (await inboundApi.getById(String(props.inboundId))).data
    warehouseId.value = Number(detail?.warehouseId)
    warehouseName.value = detail?.warehouseName || '当前仓库'
    items.value = (detail?.items || []).map((row) => ({
      ...row,
      locationId: saved.get(String(row.inboundItemId || row.itemId)) || row.locationId,
    }))
    await placement.refresh()
  } finally {
    loading.value = false
  }
}
watch(
  () => [props.visible, props.inboundId] as const,
  async ([visible]) => {
    if (!visible) return
    items.value = []
    selectedRows.value = []
    bulkLocationId.value = undefined
    await reload()
  },
  { immediate: true }
)
async function confirm() {
  if (!props.inboundId || submitting.value || !allSelected.value) return
  submitting.value = true
  try {
    if (!(await placement.refresh())) {
      ElMessage.warning('请处理行内入库检查提示，已选库位已保留')
      return
    }
    const confirmed = await inboundApi.confirm(
      String(props.inboundId),
      String(userStore.userId || ''),
      String(userStore.nickName || userStore.userName || ''),
      {
        items: items.value.map((row) => ({
          itemId: Number(row.inboundItemId || row.itemId),
          locationId: Number(row.locationId),
        })),
      }
    )
    if (confirmed.data !== true) {
      ElMessage.warning('入库单状态已变化，请重新检查；已选库位已保留')
      await placement.refresh()
      return
    }
    ElMessage.success(
      hasQuarantine.value ? '入库过账完成，不合格数量已进入隔离台账' : '入库过账完成'
    )
    emit('success')
    emit('update:visible', false)
  } finally {
    submitting.value = false
  }
}
</script>
<style scoped>
.posting-summary,
.bulk-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}
.posting-summary {
  justify-content: space-between;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  padding: 10px 12px;
  border-radius: 6px;
}
.bulk-bar {
  margin: 16px 0;
}
.muted,
.posting-note {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.problem-text {
  color: var(--el-color-danger);
  font-size: 12px;
}
.posting-note {
  margin-top: 12px;
}
:deep(.posting-problem td) {
  background: var(--el-color-danger-light-9);
}
</style>
