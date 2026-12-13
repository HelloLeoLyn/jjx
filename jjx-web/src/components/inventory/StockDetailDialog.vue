<template>
  <el-dialog
    title="批次库存（收发存）"
    v-model="dialogVisible"
    width="90%"
    append-to-body
    :close-on-click-modal="false"
    top="5vh"
    @close="handleClose"
  >
    <!-- 物料汇总信息 -->
    <el-card class="summary-card" shadow="never">
      <div v-if="isInk" class="ink-identity">
        <div class="ink-name">{{ materialName }}</div>
        <div class="ink-code">{{ materialCode }}</div>
        <div class="ink-attributes">
          <span v-for="attribute in inkAttributes" :key="attribute.key">{{ attribute.text }}</span>
          <span v-if="inkBrand">品牌：{{ inkBrand }}</span>
          <span v-if="materialDetail?.material.supplierMaterialName">供应商品名：{{ materialDetail.material.supplierMaterialName }}</span>
        </div>
      </div>
      <div v-if="materialInfoError" class="material-info-tip">{{ materialInfoError }}</div>
      <el-descriptions :column="4" border size="small">
        <el-descriptions-item v-if="!isInk" label="物料编码">{{ materialCode }}</el-descriptions-item>
        <el-descriptions-item v-if="!isInk" label="物料名称">{{ materialName }}</el-descriptions-item>
        <el-descriptions-item v-if="!isInk" label="规格型号">{{ specification }}</el-descriptions-item>
        <el-descriptions-item label="单位">{{ unit }}</el-descriptions-item>
        <el-descriptions-item label="累计入库">{{ quantityText(summaryReceived) }}</el-descriptions-item>
        <el-descriptions-item label="累计出库">{{ quantityText(summaryIssued) }}</el-descriptions-item>
        <el-descriptions-item label="结存数量">
          <b>{{ quantityText(totalQuantity) }}</b>
        </el-descriptions-item>
        <el-descriptions-item label="可用数量">{{ quantityText(availableQuantity) }}</el-descriptions-item>
        <el-descriptions-item label="总预留数量">{{ quantityText(totalReserved) }}</el-descriptions-item>
        <el-descriptions-item label="最早有效期">{{ isInk ? inkExpiryText(earliestExpiry) : earliestExpiry || '-' }}</el-descriptions-item>
      </el-descriptions>
      <!-- 口径说明：解决“只看到结存、看不出入过多少/怎么变的” -->
      <div class="ledger-tip">
        口径：<b>结存 = 累计入库 − 累计出库 ± 盘点调整</b>；入库原始量以「入库单明细」为准，
        每笔变动记录在「库存流水」里（只增不改）。点任一行「变动流水」可看该批次的每次进出与变动前后余额。
      </div>
    </el-card>

    <!-- 搜索栏 -->
    <el-card class="search-card" shadow="never">
      <el-form :model="queryParams" :inline="true" size="small">
        <el-form-item label="批次号">
          <el-input
            v-model="queryParams.batchNo"
            placeholder="请输入批次号"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item label="仓库">
          <el-select
            v-model="queryParams.warehouseId"
            placeholder="请选择仓库"
            clearable
            style="width: 150px"
          >
            <el-option
              v-for="item in warehouseOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="库位">
          <el-select
            v-model="queryParams.locationId"
            placeholder="请选择库位"
            clearable
            style="width: 150px"
          >
            <el-option
              v-for="item in locationOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select
            v-model="queryParams.status"
            placeholder="请选择状态"
            clearable
            style="width: 120px"
          >
            <el-option v-for="state in StockItemStatusEnum.items" :key="state.value" :label="state.label" :value="state.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="hideZero">仅看有结存</el-checkbox>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleReset">重置</el-button>
          <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 批次库存表格（收发存三栏） -->
    <el-card class="table-card" shadow="never">
      <el-table v-loading="loading" :data="displayList" border style="width: 100%" max-height="420">
        <el-table-column label="批次号" prop="batchNo" width="150" show-overflow-tooltip />
        <el-table-column v-if="!isInk" label="卷号" prop="rollNo" width="150" show-overflow-tooltip />
        <el-table-column v-if="!isInk" label="原始尺寸" width="160"><template #default="{ row }">{{ row.rollNo ? `${row.rollWidthMm}mm × ${row.originalRollLengthM}m` : '-' }}</template></el-table-column>
        <el-table-column v-if="!isInk" label="剩余长度(m)" width="120"><template #default="{ row }">{{ row.rollNo ? row.remainingRollLengthM : '-' }}<el-tag v-if="row.partialRoll" size="small" type="warning">余卷</el-tag></template></el-table-column>
        <el-table-column label="仓库" prop="warehouseName" width="100" />
        <el-table-column label="库位（含格内序号）" width="170">
          <template #default="{ row }">{{ locationText(row) }}</template>
        </el-table-column>
        <!-- 收发存三栏：入库/已出库为流水派生，结存=quantity -->
        <el-table-column label="入库数量" width="100" align="right">
          <template #default="{ row }">
            <span v-if="row.receivedQuantity === undefined" class="no-perm">-</span>
            <span v-else class="qty-in">{{ quantityText(row.receivedQuantity, row.unit) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="已出库" width="100" align="right">
          <template #default="{ row }">
            <span v-if="row.issuedQuantity === undefined" class="no-perm">-</span>
            <span v-else class="qty-out">{{ quantityText(row.issuedQuantity, row.unit) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结存数量" prop="quantity" width="100" align="right"><template #default="{ row }">{{ isInk ? quantityText(row.quantity, row.unit) : row.quantity }}</template></el-table-column>
        <el-table-column label="预留数量" prop="reservedQuantity" width="90" align="right"><template #default="{ row }">{{ isInk ? quantityText(row.reservedQuantity, row.unit) : row.reservedQuantity }}</template></el-table-column>
        <el-table-column label="可用数量" prop="availableQuantity" width="90" align="right"><template #default="{ row }"><b v-if="isInk">{{ quantityText(row.availableQuantity, row.unit) }}</b><span v-else>{{ row.availableQuantity }}</span></template></el-table-column>
        <el-table-column label="单位成本" prop="unitCost" width="90" align="right">
          <template #default="{ row }">
            {{ row.unitCost ? formatCurrency(row.unitCost) : '-' }}
          </template>
        </el-table-column>
        <el-table-column label="生产日期" prop="productionDate" width="100" align="center">
          <template #default="{ row }">
            {{ row.productionDate || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="有效期至" prop="expiryDate" :width="isInk ? 165 : 100" align="center">
          <template #default="{ row }">
            <span v-if="isInk" :class="inkExpiryClass(row.expiryDate)">{{ inkExpiryText(row.expiryDate) }}</span>
            <span v-else-if="row.expiryDate" :class="{ expiring: isExpiring(row.expiryDate) }">
              {{ row.expiryDate }}
            </span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <!-- 0 结存不再显示“生效”，改为“已用尽”，避免误读 -->
            <el-tag v-if="isExhausted(row)" type="info" size="small">已用尽</el-tag>
            <el-tag v-else :type="StockItemStatusEnum.getTagProps(row.status).type" size="small">
              {{ row.statusName || StockItemStatusEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最后入库" prop="lastInboundTime" width="150" align="center" />
        <el-table-column label="最后出库" prop="lastOutboundTime" width="150" align="center" />
        <el-table-column label="操作" width="170" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canViewFlow"
              link
              type="primary"
              size="small"
              @click="openFlow(row)"
            >变动流水</el-button>
            <span v-else class="no-perm">-</span>
            <el-button v-if="canEditSlot && !isExhausted(row)" link type="primary" size="small" @click="editSlot(row)">编格内序号</el-button>
            <el-button v-if="row.rollNo && row.lastOutboundItemId && isExhausted(row) && canReturnRoll" link type="primary" size="small" @click="returnRow = row; returnVisible = true">余卷退料</el-button>
          </template>
        </el-table-column>
      </el-table>

      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="queryParams.current"
        v-model:limit="queryParams.pageSize"
        @pagination="getList"
      />
    </el-card>

    <!-- 批次变动流水抽屉 -->
    <BatchTransactionDrawer
      v-model:visible="flowVisible"
      :inventory-item-id="flowInventoryItemId"
      :batch-no="flowBatchNo"
    />
    <RollReturnDialog v-model="returnVisible" :row="returnRow" @success="refreshAll(); getMaterialSummary()" />
    <el-dialog v-model="rollFlowVisible" :title="`卷材流水：${rollFlowNo}`" width="1000px" append-to-body>
      <el-table :data="rollFlows" border>
        <el-table-column prop="sourceNo" label="单据号" width="160" />
        <el-table-column prop="transactionTime" label="时间" width="170" />
        <el-table-column label="收(㎡)"><template #default="{ row }">{{ Number(row.quantity) > 0 ? row.quantity : '-' }}</template></el-table-column>
        <el-table-column label="发(㎡)"><template #default="{ row }">{{ Number(row.quantity) < 0 ? Math.abs(Number(row.quantity)) : '-' }}</template></el-table-column>
        <el-table-column prop="afterQuantity" label="该库位结存(㎡)" />
        <el-table-column prop="unitCost" label="过账单位成本" />
        <el-table-column label="操作" width="110"><template #default="{ row }">
          <el-button v-if="canReverse(row)" link type="danger" @click="reverseFlow(row)">红冲</el-button>
        </template></el-table-column>
      </el-table>
    </el-dialog>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import dayjs from 'dayjs'
import { materialMasterApi } from '@/api/inventory/materialMaster'
import type { MaterialMasterDetail } from '@/types/inventory/materialMaster'
import { InventoryItemTypeEnum } from '@/enums/inventory'
import { previewMasterSpecification } from './materialMasterModel'
import { stockItemApi, rollApi } from '@/api/inventory/stockItem'
import type { RollFlow } from '@/api/inventory/stockItem'
import RollReturnDialog from './RollReturnDialog.vue'

import { stockApi } from '@/api/inventory/stock'
import { warehouseApi } from '@/api/inventory/warehouse'
import { locationApi } from '@/api/inventory/location'
import { formatCurrency } from '@/utils/format'
import { slotLabel } from '@/utils/inventorySlot'
import { useUserStore } from '@/store/modules/user'
import { StockItemStatusEnum } from '@/enums/inventory/StockItemEnum'
import type {
  StockItemQueryParams,
  StockItemVO,
  StockVO,
  BatchFlowSummaryVO,
} from '@/types/inventory/stock'
import BatchTransactionDrawer from './BatchTransactionDrawer.vue'

/**
 * 批次库存（收发存口径，dev-20260923-017 一期）
 *
 * 展示口径（业内「收发存台账」）：
 *  - 入库数量 / 已出库 = 由库存流水（inventory_transaction）按批次聚合得到（唯一真源）；
 *  - 结存数量 = 批次表 inventory_stock_item.quantity（= 入库 − 出库 ± 调整），两者必须一致；
 *  - 「变动流水」抽屉展示每笔变动与变动前后余额（需 inventory:transaction:view）；
 *  - 0 结存显示「已用尽」，并提供「仅看有结存」过滤。
 * 设计依据：jjx-docs/design/stock-ledger-receiving-issuing-balance-dev-20260923-016.md
 */
const props = defineProps<{
  visible: boolean
  stockId?: string
  inventoryItemId?: string
}>()

const emit = defineEmits<{
  (e: 'update:visible', val: boolean): void
}>()

const userStore = useUserStore()
const canReturnRoll = computed(() => userStore.hasPermission('inventory:inbound:add') && userStore.hasPermission('inventory:inbound:edit'))
const returnVisible = ref(false)
const returnRow = ref<StockItemVO>()
const rollFlowVisible = ref(false)
const rollFlowNo = ref('')
const rollFlows = ref<RollFlow[]>([])
const canReverse = (row: RollFlow) => !!row.sourceItemId && (
  (row.sourceType === 'roll_return' && Number(row.quantity) > 0 && canReturnRoll.value) ||
  (row.transactionType.toLowerCase() === 'outbound' && Number(row.quantity) < 0 && userStore.hasPermission('inventory:outbound:add') && userStore.hasPermission('inventory:outbound:edit'))
)
const reverseFlow = async (row: RollFlow) => {
  const { value: reason } = await ElMessageBox.prompt('请填写红冲原因', '红冲卷材凭证', { inputValidator: (v) => !!v?.trim() || '请填写原因' })
  if (row.sourceType === 'roll_return') await rollApi.reverseReturn(String(row.sourceItemId), reason)
  else await rollApi.reverseIssue(String(row.sourceItemId), reason)
  ElMessage.success('已生成红冲凭证')
  rollFlows.value = (await rollApi.flow(rollFlowNo.value)).data || []
  await refreshAll(); await getMaterialSummary()
}
const canViewFlow = computed(() => userStore.hasPermission('inventory:transaction:view'))
/** 格内序号沿用入库编辑权限（不新增权限点，dev-20261213-017） */
const canEditSlot = computed(() => userStore.hasPermission('inventory:inbound:edit'))
/** 展示口径：库位路径-序号（口径见 utils/inventorySlot）；未编号只显示库位 */
function locationText(row: StockItemVO): string {
  return slotLabel(row.locationName, row.slotNo)
}
async function editSlot(row: StockItemVO) {
  const { value } = await ElMessageBox.prompt(
    `格内序号 1-99，仅做找货标识（不进流水/批次/成本）；当前：${row.slotNo ?? '未编号'}；留空=清除`,
    '编格内序号',
    {
      inputValue: row.slotNo ? String(row.slotNo) : '',
      inputValidator: (input) => !input || /^([1-9]|[1-9][0-9])$/.test(String(input).trim()) || '请输入 1-99 的整数，留空清除',
    }
  )
  await stockItemApi.updateSlotNo(String(row.itemId), value ? Number(value) : null)
  ElMessage.success('格内序号已更新')
  await getList()
}

const dialogVisible = ref(props.visible)
watch(
  () => props.visible,
  (val) => {
    dialogVisible.value = val
    if (val && props.inventoryItemId) {
      queryParams.inventoryItemId = props.inventoryItemId
      getMaterialSummary()
      refreshAll()
      loadWarehouseOptions()
    }
  }
)
watch(dialogVisible, (val) => {
  emit('update:visible', val)
})

// 物料汇总信息
const materialCode = ref('')
const materialName = ref('')
const specification = ref('')
const unit = ref('')
const totalQuantity = ref(0)
const totalReserved = ref(0)
const availableQuantity = ref(0)
const earliestExpiry = ref('')
const materialDetail = ref<MaterialMasterDetail | null>(null)
const materialInfoError = ref('')
let summaryRequest = 0
const isInk = computed(() => materialDetail.value?.material.materialMeta === 'INK' ||
  materialDetail.value?.configuration?.path.some(category => category.categoryCode === 'RAW_INK') === true)
const inkAttributes = computed(() => {
  const detail = materialDetail.value
  if (!detail?.configuration) return []
  return detail.configuration.schema.fields.filter(field => ['color_code', 'ink_type', 'curing_method'].includes(field.key))
    .flatMap(field => {
      const text = previewMasterSpecification({ ...detail.configuration!.schema, fields: [field] }, detail.attributes, '')
      return text ? [{ key: field.key, text }] : []
    })
})
// 品牌沿用档案值；字典标签从已有配置接口读取，不从规格字符串猜测。
const inkBrand = ref('')
function quantityText(value?: number | string | null, rowUnit?: string): string {
  return isInk.value ? `${fmt(value)} ${rowUnit || unit.value}`.trim() : fmt(value)
}
function expiryDays(date?: string): number | null {
  if (!date || !dayjs(date).isValid()) return null
  return dayjs(date).startOf('day').diff(dayjs().startOf('day'), 'day')
}
function inkExpiryText(date?: string): string {
  const days = expiryDays(date)
  if (days == null) return date ? '日期异常' : '未填写'
  const text = dayjs(date).format('YYYY-MM-DD')
  if (days < 0) return `${text}（已过期）`
  if (days === 0) return `${text}（今天到期）`
  return days <= 30 ? `${text}（剩${days}天）` : text
}
function inkExpiryClass(date?: string) {
  const days = expiryDays(date)
  return { expired: days != null && days < 0, expiring: days != null && days >= 0 && days <= 30 }
}

// 查询参数
const queryParams = reactive<StockItemQueryParams>({
  current: 1,
  pageSize: 10,
  inventoryItemId: props.inventoryItemId || '',
  batchNo: '',
  warehouseId: undefined,
  locationId: undefined,
  status: undefined,
})

// 响应式数据
const loading = ref(false)
const itemList = ref<StockItemVO[]>([])
const total = ref(0)
const hideZero = ref(false)
/** 批次 → 收发存汇总（流水派生） */
const flowSummary = ref<Record<string, BatchFlowSummaryVO>>({})

// 变动流水抽屉
const flowVisible = ref(false)
const flowInventoryItemId = ref<string>()
const flowBatchNo = ref<string>()

// 使用真实仓库与末级库位；仓库切换时清除旧库位条件。
const warehouseOptions = ref<{ value: string; label: string }[]>([])
const locationOptions = ref<{ value: string; label: string }[]>([])
async function loadWarehouseOptions() {
  warehouseOptions.value = ((await warehouseApi.getOptions()).data || []).map(row => ({ value: String(row.warehouseId), label: row.warehouseName }))
}
let locationRequest = 0
watch(() => queryParams.warehouseId, async value => {
  const request = ++locationRequest
  queryParams.locationId = undefined
  locationOptions.value = []
  if (!value) return
  const rows = (await locationApi.getByWarehouse(Number(value))).data || []
  if (request === locationRequest) locationOptions.value = rows.map(row => ({ value: String(row.locationId), label: row.locationName }))
})

function fmt(v?: number | string | null): string {
  const n = Number(v ?? 0)
  return Number.isFinite(n) ? String(Math.round(n * 10000) / 10000) : '0'
}

function isExhausted(row: StockItemVO): boolean {
  return Number(row.quantity || 0) <= 0
}

/** 累计入库/出库（该库存物品下所有批次，流水派生；与结存三栏同源） */
const summaryReceived = computed(() =>
  Object.values(flowSummary.value).reduce((s, v) => s + Number(v.receivedQuantity || 0), 0)
)
const summaryIssued = computed(() =>
  Object.values(flowSummary.value).reduce((s, v) => s + Number(v.issuedQuantity || 0), 0)
)

/** 表格展示数据：把流水派生的收/发并到批次行上 + 可选隐藏 0 结存 */
const displayList = computed(() => {
  const rows = itemList.value.map((row) => {
    if (row.rollNo) return row
    const s = flowSummary.value[row.batchNo]
    return {
      ...row,
      receivedQuantity: s ? Number(s.receivedQuantity || 0) : undefined,
      issuedQuantity: s ? Number(s.issuedQuantity || 0) : undefined,
    }
  })
  return hideZero.value ? rows.filter((r) => Number(r.quantity || 0) !== 0) : rows
})

// 获取物料汇总信息
const getMaterialSummary = async () => {
  const request = ++summaryRequest
  materialDetail.value = null
  materialInfoError.value = ''
  inkBrand.value = ''
  if (!props.stockId) return
  try {
    const res = await stockApi.getById(props.stockId)
    if (request !== summaryRequest) return
    const data = res.data as StockVO
    if (data) {
      materialCode.value = data.materialCode || ''
      materialName.value = data.materialName || ''
      specification.value = data.specification || ''
      unit.value = data.unit || ''
      totalQuantity.value = data.totalQuantity || 0
      totalReserved.value = data.totalReserved || 0
      availableQuantity.value = data.availableQuantity || 0
      earliestExpiry.value = data.earliestExpiry || ''
      const canViewMaterial = ['inventory:material:view', 'engineering:bom:add', 'engineering:bom:edit'].some(permission => userStore.hasPermission(permission))
      if (data.itemType === InventoryItemTypeEnum.MATERIAL.value && data.sourceId && canViewMaterial) {
        try {
          const detail = await materialMasterApi.detail(Number(data.sourceId))
          if (request !== summaryRequest) return
          materialDetail.value = detail.data
          const brand = detail.data?.material.brand
          inkBrand.value = brand || ''
          if (isInk.value && brand) {
            const dictionaries = await materialMasterApi.dictionaries()
            if (request === summaryRequest) inkBrand.value = dictionaries.data?.brand?.find(option => option.code === brand)?.label || brand
          }
        } catch (error) {
          if (request !== summaryRequest) return
          materialInfoError.value = '物料补充资料加载失败，库存数量仍按库存记录显示。'
          console.error('加载批次库存物料资料失败:', error)
        }
      }
    }
  } catch (error) {
    console.error('获取物料汇总信息失败:', error)
  }
}

// 批次收发存汇总（入库/出库/结存，来源=库存流水）
const getBatchSummary = async () => {
  if (!props.inventoryItemId) return
  try {
    const res = await stockItemApi.batchSummary(props.inventoryItemId)
    const map: Record<string, BatchFlowSummaryVO> = {}
    ;(res.data || []).forEach((it) => {
      map[it.batchNo] = it
    })
    flowSummary.value = map
  } catch (error) {
    console.error('获取批次收发存汇总失败:', error)
    flowSummary.value = {}
  }
}

// 获取批次明细列表
const getList = async () => {
  loading.value = true
  try {
    const res = await stockItemApi.list(queryParams)
    itemList.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    console.error('获取批次明细失败:', error)
    ElMessage.error('获取批次明细失败')
  } finally {
    loading.value = false
  }
}

/** 列表 + 收发存汇总一起刷新 */
const refreshAll = async () => {
  await Promise.all([getList(), getBatchSummary()])
}

// 搜索
const handleQuery = () => {
  queryParams.current = 1
  getList()
}

// 重置
const handleReset = () => {
  queryParams.current = 1
  queryParams.batchNo = ''
  queryParams.warehouseId = undefined
  queryParams.locationId = undefined
  queryParams.status = undefined
  hideZero.value = false
  getList()
}

// 打开变动流水
const openFlow = async (row: StockItemVO) => {
  if (row.rollNo) {
    rollFlowNo.value = row.rollNo
    rollFlows.value = (await rollApi.flow(row.rollNo)).data || []
    rollFlowVisible.value = true
    return
  }
  flowInventoryItemId.value = String(row.inventoryItemId || props.inventoryItemId || '')
  flowBatchNo.value = row.batchNo
  flowVisible.value = true
}

// 关闭
const handleClose = () => {
  summaryRequest++
  dialogVisible.value = false
  flowVisible.value = false
  rollFlowVisible.value = false
  returnVisible.value = false
}

// 判断是否临期（30天内）
const isExpiring = (dateStr: string): boolean => {
  if (!dateStr) return false
  const expiryDate = new Date(dateStr)
  const now = new Date()
  const diffDays = Math.ceil((expiryDate.getTime() - now.getTime()) / (1000 * 60 * 60 * 24))
  return diffDays <= 30 && diffDays >= 0
}
</script>

<style scoped>
.summary-card,
.search-card,
.table-card {
  margin-bottom: 12px;
}

.expiring {
  color: #e6a23c;
  font-weight: bold;
}
.expired {
  color: #f56c6c;
  font-weight: bold;
}
.ink-identity { margin-bottom: 14px; }
.ink-name { font-size: 18px; font-weight: 600; overflow-wrap: anywhere; }
.ink-code, .material-info-tip { margin-top: 6px; color: #909399; font-size: 12px; }
.ink-attributes { display: flex; flex-wrap: wrap; gap: 8px 20px; margin-top: 8px; font-size: 13px; }

.ledger-tip {
  margin-top: 8px;
  padding: 6px 10px;
  background: #fdf6ec;
  border-radius: 4px;
  font-size: 12px;
  line-height: 18px;
  color: #8a6d3b;
}

.qty-in {
  color: #67c23a;
}

.qty-out {
  color: #e6a23c;
}

.no-perm {
  color: #c0c4cc;
}
</style>
