<template>
  <div class="outbound-create">
    <!-- 基本信息 -->
    <el-form
      ref="formRef"
      :model="formData"
      :rules="formRules"
      label-width="120px"
      class="base-form"
    >
      <el-row :gutter="20">
        <el-col :span="8">
          <el-form-item label="出库类型" prop="outboundType">
            <el-select v-model="formData.outboundType" :disabled="isInk" placeholder="请选择出库类型" style="width: 100%">
              <el-option label="销售发货" value="sales" />
              <el-option label="生产领料" value="production" />
              <el-option label="退货出库" value="return" />
              <el-option label="调拨出库" value="transfer" />
              <el-option label="其他出库" value="other" />
              <el-option label="报废出库" value="scrap" />
            </el-select>
            <!-- 2026-09-30 dev-20260930-040：讲清"选什么"——出库类型决定物品种类 -->
            <div class="form-tip">
              销售发货 = 出成品（产品）；生产领料 = 出原材料（物料）；明细里按仓库列出可用量
            </div>
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="仓库" prop="warehouseId">
            <el-select
              v-model="formData.warehouseId"
              :disabled="isInk"
              placeholder="请选择仓库"
              style="width: 100%"
              @change="handleWarehouseChange"
            >
              <el-option
                v-for="warehouse in warehouseList"
                :key="warehouse.warehouseId"
                :label="warehouse.warehouseName"
                :value="warehouse.warehouseId"
              />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col v-if="!isInk" :span="8">
          <el-form-item label="来源单号">
            <el-select
              v-if="formData.sourceType === 'work_order'"
              v-model="formData.sourceId"
              filterable
              remote
              clearable
              :remote-method="searchWorkOrders"
              :loading="orderLoading"
              placeholder="输入工单号搜索"
              style="width: 100%"
              @change="onWorkOrderChange"
            >
              <el-option
                v-for="o in orderOptions"
                :key="o.orderId"
                :label="`${o.orderNo} · ${o.productName || ''}`"
                :value="o.orderId"
              />
            </el-select>
            <el-select
              v-else-if="formData.sourceType === 'engineering_change'"
              v-model="formData.sourceId"
              filterable
              remote
              clearable
              :remote-method="searchRequirements"
              :loading="requirementLoading"
              placeholder="输入变更单号搜索"
              style="width: 100%"
              @change="onRequirementChange"
            >
              <el-option
                v-for="r in requirementOptions"
                :key="r.requirementId"
                :label="`${r.requirementNo} · ${r.title || ''}`"
                :value="r.requirementId"
              />
            </el-select>
            <el-input v-else v-model="formData.sourceNo" placeholder="来源单号（选填）" style="width: 100%" />
          </el-form-item>
        </el-col>
      </el-row>

      <el-row :gutter="20">
        <el-col v-if="!isInk" :span="8">
          <el-form-item label="来源类型">
            <el-select
              v-model="formData.sourceType"
              placeholder="请选择来源类型"
              style="width: 100%"
              @change="onSourceTypeChange"
            >
              <el-option label="销售订单" value="sales_order" />
              <el-option label="生产工单" value="work_order" />
              <el-option label="调拨单" value="transfer_order" />
              <el-option label="工程变更" value="engineering_change" />
              <el-option label="其他" value="other" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="8" v-if="formData.outboundType === 'scrap'">
          <el-form-item label="处置去向">
            <el-select v-model="formData.disposal" placeholder="请选择处置去向" style="width: 100%">
              <el-option label="报废" value="报废" />
              <el-option label="印刷试印" value="印刷试印" />
              <el-option label="裁切垫刀" value="裁切垫刀" />
              <el-option label="余料" value="余料" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="备注">
            <el-input v-model="formData.remark" placeholder="请输入备注" style="width: 100%" />
          </el-form-item>
        </el-col>
      </el-row>
    </el-form>

    <!-- 出库明细（2026-09-30 dev-20260930-040：语义统一为「物品」＝库存物品，成品/原材料按出库类型决定） -->
    <div class="item-section">
      <div class="section-header">
        <h3>出库明细</h3>
        <div class="section-actions">
          <el-button v-if="canIssue" type="primary" @click="handleAddItem" size="small">
            <el-icon><Plus /></el-icon>添加物品
          </el-button>
        </div>
      </div>

      <el-table :data="formData.items" border style="width: 100%">
        <el-table-column label="序号" width="60" align="center">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column label="物品" min-width="220">
          <template #default="{ row, $index }">
            <!-- 2026-09-30 dev-20260930-038：出库选的是「库存物品」（成品/原材料），不是物料主数据 -->
            <InventoryItemSelector
              v-model="row.inventoryItemId"
              :item-type="itemTypeForOutbound"
              :warehouse-id="formData.warehouseId"
              :scope="apiScope"
              :placeholder="itemPlaceholder"
              @change="(item: any) => handleItemChange(row, item)"
            />
          </template>
        </el-table-column>
        <el-table-column label="物品编码" width="130">
          <template #default="{ row }">
            <span class="cell-text">{{ row.materialCode || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="物品名称" width="150">
          <template #default="{ row }">
            <span class="cell-text">{{ row.materialName || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="规格型号" width="120">
          <template #default="{ row }">
            <span class="cell-text">{{ row.specification || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="单位" width="70" align="center">
          <template #default="{ row }">
            <span class="cell-text">{{ row.unit || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="批次号" width="120">
          <template #default="{ row }">
            <el-input v-model="row.batchNo" placeholder="批次号" />
          </template>
        </el-table-column>
        <el-table-column v-if="!isInk" label="整卷实发" width="240">
          <template #default="{ row }">
            <el-select v-model="row.stockItemId" placeholder="搜索卷号（非卷材留空）" clearable filterable remote :remote-method="(q: string) => loadRolls(row, q)" @visible-change="(open: boolean) => open && loadRolls(row)" @change="selectRoll(row)">
              <el-option v-for="roll in row.rollOptions || []" :key="roll.itemId" :value="roll.itemId" :label="`${roll.rollNo} / ${roll.remainingRollLengthM}m / ${roll.quantity}㎡`" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="数量" width="120" align="right">
          <template #default="{ row }">
            <el-input-number
              v-model="row.quantity"
              :disabled="!!row.stockItemId"
              :min="0.001"
              :precision="4"
              :step="1"
              controls-position="right"
              style="width: 100%"
            />
          </template>
        </el-table-column>
        <el-table-column v-if="!isInk" label="库位" width="180">
          <template #default="{ row }">
            <LocationLeafSelect v-model="row.locationId" :warehouse-id="formData.warehouseId" placeholder="请选择库位" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right" align="center">
          <template #default="{ $index }">
            <el-button
              v-if="canIssue"
              link
              type="danger"
              @click="handleRemoveItem($index)"
              :disabled="formData.items.length <= 1"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 汇总信息 -->
      <div class="summary-section">
        <el-row :gutter="20">
          <el-col :span="6">
            <div class="summary-item">
              <span class="label">物料种类：</span>
              <span class="value">{{ itemCount }}</span>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="summary-item">
              <span class="label">出库总数量：</span>
              <span class="value">{{ formatNumber(totalQuantity) }}</span>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="summary-item">
              <span class="label">出库总金额：</span>
              <span class="value">¥ {{ formatCurrency(totalAmount) }}</span>
            </div>
          </el-col>
        </el-row>
      </div>
    </div>

    <!-- 底部操作栏 -->
    <div class="form-actions">
      <el-button @click="router.back()">取消</el-button>
      <el-button v-if="canIssue" type="primary" :loading="loading" @click="handleSubmit">
        {{ isEdit ? '保存修改' : (isInk ? '创建原料出库单' : '创建出库单') }}
      </el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import { stockItemApi } from '@/api/inventory/stockItem'
import type { StockItemVO } from '@/types/inventory/stock'
import { outboundApi } from '@/api/inventory/outbound'
import { warehouseApi } from '@/api/inventory/warehouse'
import { formatCurrency, formatNumber } from '@/utils/format'
import { getProductionOrderPage } from '@/api/production/order'
import { pageRequirement } from '@/api/biz/requirement'
import type { ProductionOrderVO } from '@/types/production/order'
import InventoryItemSelector from '@/components/Selector/InventoryItemSelector.vue'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import type { InventoryWarehouse } from '@/types/inventory/warehouse'
import { usePermission } from '@/composables/usePermission'
import { isInkPageScope, type InventoryPageScope } from '@/views/inventory/scope'

const props = withDefaults(
  defineProps<{ scope?: InventoryPageScope; backPath?: string }>(),
  { scope: 'INVENTORY', backPath: '/inventory/outbound' }
)
const isInk = computed(() => isInkPageScope(props.scope))
const apiScope = computed(() => (isInk.value ? props.scope : undefined))
const { hasPermission } = usePermission()
const canIssue = computed(() => !isInk.value || hasPermission('ink:issue'))
const router = useRouter()
const route = useRoute()
const formRef = ref<FormInstance>()
const loading = ref(false)

// 编辑模式：路由带 :id
const isEdit = computed(() => !!route.params.id)
const outboundId = computed(() => String(route.params.id || ''))

interface OutboundItemRow {
  stockItemId?: string
  rollNo?: string
  rollOptions?: StockItemVO[]
  /** 库存物品ID（成品/原材料的库存身份，出库确认按它扣减）（dev-20260930-038） */
  inventoryItemId: string
  materialId: string
  materialCode: string
  materialName: string
  specification: string
  unit: string
  batchNo: string
  quantity: number
  unitPrice: number
  locationId: string
  remark: string
}

const formData = reactive({
  outboundType: isInk.value ? 'other' : 'sales',
  warehouseId: '',
  sourceType: '',
  sourceId: '' as string | number,
  sourceNo: '',
  disposal: '',
  remark: '',
  items: [
    {
      inventoryItemId: '',
      materialId: '',
      materialCode: '',
      materialName: '',
      specification: '',
      unit: '',
      batchNo: '',
      quantity: 1,
      unitPrice: 0,
      locationId: '',
      remark: '',
    } as OutboundItemRow,
  ],
})

const formRules = {
  outboundType: [{ required: true, message: '请选择出库类型', trigger: 'change' }],
  warehouseId: [{ required: true, message: '请选择仓库', trigger: 'change' }],
}

const warehouseList = ref<InventoryWarehouse[]>([])
const requirementOptions = ref<Array<{ requirementId: number; requirementNo: string; title?: string }>>([])
const requirementLoading = ref(false)

/** 工程变更单远程搜索（dev-20261213-030）：报废单必须能追到是哪张变更引起的 */
async function searchRequirements(keyword: string) {
  const query = (keyword || '').trim()
  if (!query) {
    requirementOptions.value = []
    return
  }
  requirementLoading.value = true
  try {
    const res: any = await pageRequirement({ pageNum: 1, pageSize: 20, keyword: query })
    requirementOptions.value = res.data?.records || []
  } catch {
    requirementOptions.value = []
  } finally {
    requirementLoading.value = false
  }
}

function onRequirementChange(requirementId: number) {
  const requirement = requirementOptions.value.find((r) => Number(r.requirementId) === Number(requirementId))
  formData.sourceNo = requirement?.requirementNo || ''
}

const orderOptions = ref<ProductionOrderVO[]>([])
const orderLoading = ref(false)

/** 生产工单远程搜索（dev-20261213-028）：领用类出库必须挂到真实工单，不再手填单号 */
async function searchWorkOrders(keyword: string) {
  const query = (keyword || '').trim()
  if (!query) {
    orderOptions.value = []
    return
  }
  orderLoading.value = true
  try {
    const res: any = await getProductionOrderPage({ pageNum: 1, pageSize: 20, orderNo: query })
    orderOptions.value = res.data?.records || []
  } catch {
    orderOptions.value = []
  } finally {
    orderLoading.value = false
  }
}

function onWorkOrderChange(orderId: string | number) {
  const order = orderOptions.value.find((o) => String(o.orderId) === String(orderId))
  formData.sourceNo = order?.orderNo || ''
}

function onSourceTypeChange() {
  formData.sourceId = ''
  formData.sourceNo = ''
}
const itemCount = computed(() => formData.items.length)
const totalQuantity = computed(() => formData.items.reduce((sum, item) => sum + Number(item.quantity || 0), 0))
const totalAmount = computed(() =>
  formData.items.reduce((sum, item) => sum + Number(item.quantity || 0) * Number(item.unitPrice || 0), 0),
)

onMounted(async () => {
  await loadWarehouses()
  if (isEdit.value) {
    await loadDetail()
  }
})

// 编辑模式：加载单头+明细回显
const loadDetail = async () => {
  try {
    const res: any = await outboundApi.getById(outboundId.value, apiScope.value)
    if (res.code === 200 || res.code === 0) {
      const d = res.data || {}
      formData.outboundType = d.outboundType || 'sales'
      formData.warehouseId = d.warehouseId ? String(d.warehouseId) : ''
      formData.sourceType = d.sourceType || ''
      formData.sourceId = d.sourceId ?? ''
      formData.sourceNo = d.sourceNo || ''
      formData.remark = d.remark || ''
      const items: any[] = d.items || []
      if (items.length > 0) {
        formData.items = items.map((it) => ({
          stockItemId: it.stockItemId ? String(it.stockItemId) : undefined,
          rollNo: it.rollNo || undefined,
          inventoryItemId: it.inventoryItemId ? String(it.inventoryItemId) : '',
          materialId: String(it.materialId ?? ''),
          materialCode: it.materialCode || '',
          materialName: it.materialName || '',
          specification: it.specification || '',
          unit: it.unit || '',
          batchNo: it.batchNo || '',
          quantity: Number(it.quantity ?? 1),
          unitPrice: Number(it.unitPrice ?? 0),
          locationId: it.locationId ? String(it.locationId) : '',
          remark: it.remark || '',
        }))
      }
    } else {
      ElMessage.error(res.msg || '加载出库单失败')
    }
  } catch (error) {
    console.error('加载出库单失败:', error)
    ElMessage.error('加载出库单失败')
  }
}


// 加载仓库列表
const loadWarehouses = async () => {
  try {
    const res = await warehouseApi.list({ current: 1, pageSize: 100 })
    warehouseList.value = isInk.value
      ? (res.data?.records || []).filter((warehouse: InventoryWarehouse) => warehouse.warehouseCode === 'WH-RAW')
      : (res.data?.records || [])
    if (isInk.value && warehouseList.value.length) {
      formData.warehouseId = String(warehouseList.value[0].warehouseId)
    }
  } catch (error) {
    console.error('加载仓库列表失败:', error)
    ElMessage.error('加载仓库列表失败')
  }
}

// 仓库变化：清空已有库位选择，末级库位由 LocationLeafSelect 按仓库远程搜索
const handleWarehouseChange = () => {
  formData.items.forEach((item) => {
    item.locationId = ''
    item.stockItemId = undefined
    item.rollNo = undefined
    item.rollOptions = []
  })
}

// 选择库存物品后回填（dev-20260930-038/041：库存物品ID 必须落库，确认时按它扣减）
// 注意：id 已由 v-model 交回（row.inventoryItemId），这里只回填展示字段，**不要**因取不到明细而清 id
const handleItemChange = (row: OutboundItemRow, item: any) => {
  if (!item) return
  row.stockItemId = undefined
  row.rollNo = undefined
  row.rollOptions = []
  row.inventoryItemId = String(item.inventoryItemId ?? row.inventoryItemId ?? '')
  row.materialId = item.materialId ? String(item.materialId) : ''
  row.materialCode = item.materialCode || ''
  row.materialName = item.materialName || ''
  row.specification = item.specification || ''
  row.unit = item.unit || ''
}

const loadRolls = async (row: OutboundItemRow, rollNo?: string) => {
  if (!row.inventoryItemId || !formData.warehouseId) return
  const res = await stockItemApi.list({ inventoryItemId: row.inventoryItemId, warehouseId: formData.warehouseId, current: 1, pageSize: 100, rollOnly: true, positiveOnly: true, rollNo })
  row.rollOptions = (res.data?.records || []).filter((roll) => roll.rollNo && Number(roll.availableQuantity) > 0)
}
const selectRoll = (row: OutboundItemRow) => {
  const roll = row.rollOptions?.find((r) => String(r.itemId) === String(row.stockItemId))
  row.rollNo = roll?.rollNo
  if (!roll) return
  row.quantity = Number(roll.quantity)
  row.batchNo = roll.batchNo
  row.locationId = roll.locationId ? String(roll.locationId) : ''
  row.unitPrice = Number(roll.unitCost || 0)
}

// 出库类型 → 库存物品类型：销售发货=成品；生产领料=原材料；其余不限
const itemTypeForOutbound = computed<'MATERIAL' | 'PRODUCT' | ''>(() => {
  if (isInk.value) return 'MATERIAL'
  if (formData.outboundType === 'sales') return 'PRODUCT'
  if (formData.outboundType === 'production') return 'MATERIAL'
  return ''
})

// 语义提示（2026-09-30 dev-20260930-040）：本页选的是「库存物品」，出库类型决定是成品还是原材料
const itemPlaceholder = computed(() => {
  if (formData.outboundType === 'sales') return '搜成品（产品名称或编码）'
  if (formData.outboundType === 'production') return '搜原材料（物料名称或编码）'
  return '搜成品或原材料（名称或编码）'
})

const itemTypeHint = computed(() => {
  if (formData.outboundType === 'sales') return '销售发货只能选成品（产品）'
  if (formData.outboundType === 'production') return '生产领料只能选原材料（物料）'
  return '请选成品或原材料'
})

// 切换出库类型 → 可选物品范围变了，清掉已选物品并提示（避免选到不属于该类型的库存物品）
watch(
  () => formData.outboundType,
  (val, old) => {
    if (!old || val === old) return
    const selected = formData.items.filter((it) => it.inventoryItemId)
    if (!selected.length) return
    formData.items.forEach((it) => {
      it.stockItemId = undefined
      it.rollNo = undefined
      it.rollOptions = []
      it.inventoryItemId = ''
      it.materialId = ''
      it.materialCode = ''
      it.materialName = ''
      it.specification = ''
      it.unit = ''
    })
    ElMessage.info(`出库类型已改为「${val === 'sales' ? '销售发货' : val === 'production' ? '生产领料' : '其他'}」，明细物品已重置，请重新选择`)
  }
)

// 添加物料行
const handleAddItem = () => {
  formData.items.push({
    inventoryItemId: '',
    materialId: '',
    materialCode: '',
    materialName: '',
    specification: '',
    unit: '',
    batchNo: '',
    quantity: 1,
    unitPrice: 0,
    locationId: '',
    remark: '',
  })
}

// 删除物料行
const handleRemoveItem = (index: number) => {
  if (formData.items.length > 1) {
    formData.items.splice(index, 1)
  }
}

// 提交
const handleSubmit = async () => {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  if (formData.outboundType === 'scrap' && !formData.disposal) {
    ElMessage.warning('报废出库必须选择处置去向')
    return
  }
  if (formData.items.length === 0) {
    ElMessage.warning('请至少添加一条物品明细')
    return
  }
  for (const [index, item] of formData.items.entries()) {
    if (!item.inventoryItemId) {
      ElMessage.warning(`第 ${index + 1} 行还没选物品：${itemTypeHint.value}`)
      return
    }
    if (!item.quantity || item.quantity <= 0) {
      ElMessage.warning(`第 ${index + 1} 行的数量必须大于 0`)
      return
    }
  }

  ElMessageBox.confirm('确认创建出库单吗？', '提示', { type: 'warning' })
    .then(async () => {
      loading.value = true
      try {
        const payload: any = {
          outboundId: isEdit.value ? outboundId.value : undefined,
          outboundType: formData.outboundType,
          warehouseId: formData.warehouseId,
          sourceType: formData.sourceType || undefined,
          sourceId: formData.sourceId || undefined,
          sourceNo: formData.sourceNo || undefined,
          remark: formData.outboundType === 'scrap'
            ? [formData.remark, `处置去向：${formData.disposal}`].filter(Boolean).join('；')
            : formData.remark || undefined,
          items: formData.items.map((item) => ({
            stockItemId: item.stockItemId || undefined,
            rollNo: item.rollNo || undefined,
            inventoryItemId: item.inventoryItemId || undefined,
            materialId: item.materialId,
            materialCode: item.materialCode,
            materialName: item.materialName,
            specification: item.specification,
            unit: item.unit,
            batchNo: item.batchNo || undefined,
            quantity: Number(item.quantity),
            unitPrice: Number(item.unitPrice || 0),
            locationId: item.locationId || undefined,
            remark: item.remark || undefined,
          })),
        }
        let res: any
        if (isEdit.value) {
          res = await outboundApi.update(payload, apiScope.value)
        } else {
          res = await outboundApi.create(payload, apiScope.value)
        }
        ElMessage.success(isEdit.value ? '出库单已更新' : '出库单创建成功')
        router.push(props.backPath)
      } catch (error) {
        console.error('创建出库单失败:', error)
        ElMessage.error('创建出库单失败')
      } finally {
        loading.value = false
      }
    })
    .catch(() => {})
}
</script>

<style scoped>
.form-tip {
  margin-top: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.4;
}
/* 只读展示字段（非输入框）：避免看着像要用户自己填（dev-20260930-041） */
.cell-text {
  color: var(--el-text-color-regular);
  word-break: break-all;
}
.outbound-create {
  padding: 20px;
}

.base-form {
  background: #fff;
  padding: 20px;
  border-radius: 8px;
  margin-bottom: 16px;
}

.item-section {
  background: #fff;
  padding: 20px;
  border-radius: 8px;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.section-header h3 {
  margin: 0;
  font-size: 16px;
  color: #303133;
}

.summary-section {
  margin-top: 16px;
  padding: 12px 16px;
  background: #f5f7fa;
  border-radius: 6px;
}

.summary-item {
  font-size: 14px;
}

.summary-item .label {
  color: #909399;
}

.summary-item .value {
  font-weight: 600;
  color: #303133;
}

.form-actions {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  background: #fff;
  padding: 16px 20px;
  border-radius: 8px;
}
</style>
