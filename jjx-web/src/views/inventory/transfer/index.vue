<template>
  <div class="transfer-list">
    <!-- 搜索栏 -->
    <el-card class="search-card">
      <el-form :model="queryParams" :inline="true">
        <el-form-item label="调拨单号">
          <el-input
            v-model="queryParams.transferNo"
            placeholder="请输入调拨单号"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item label="调拨类型">
          <el-select
            v-model="queryParams.transferType"
            placeholder="请选择"
            clearable
            style="width: 120px"
          >
            <el-option label="普通调拨" value="normal" />
            <el-option label="库位调拨" value="location" />
            <el-option label="紧急调拨" value="urgent" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select
            v-model="queryParams.orderStatus"
            placeholder="请选择"
            clearable
            style="width: 120px"
          >
            <el-option label="草稿" :value="TransferOrderStatusEnum.DRAFT.value" />
            <el-option label="待审批" :value="TransferOrderStatusEnum.PENDING.value" />
            <el-option label="已批准" :value="TransferOrderStatusEnum.APPROVED.value" />
            <el-option label="已出库" :value="TransferOrderStatusEnum.OUT_CONFIRM.value" />
            <el-option label="已完成" :value="TransferOrderStatusEnum.COMPLETED.value" />
            <el-option label="已取消" :value="TransferOrderStatusEnum.CANCELLED.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 操作栏 -->
    <el-card class="operation-card">
      <el-row :gutter="10">
        <el-col :span="1.5">
          <el-button v-hasPermi="['inventory:transfer:add']" type="primary" @click="handleCreate">
            <el-icon><Plus /></el-icon>新建调拨单
          </el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button @click="handleRefresh">
            <el-icon><Refresh /></el-icon>刷新
          </el-button>
        </el-col>
      </el-row>
    </el-card>

    <!-- 表格 -->
    <el-card class="table-card">
      <el-table v-loading="loading" :data="transferList" border style="width: 100%">
        <el-table-column label="调拨单号" prop="transferNo" width="160" />
        <el-table-column label="调拨类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="getTransferTypeTag(row.transferType)" size="small">
              {{ getTransferTypeName(row.transferType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="源仓库" prop="fromWarehouseName" width="120" />
        <el-table-column label="目标仓库" prop="toWarehouseName" width="120" />
        <el-table-column label="总数量" width="100" align="right">
          <template #default="{ row }">
            {{ row.totalQuantity == null ? '—' : formatNumber(row.totalQuantity) }}
          </template>
        </el-table-column>
        <el-table-column label="总金额" width="120" align="right">
          <template #default="{ row }">
            {{ row.totalAmount == null ? '—' : '¥ ' + formatCurrency(row.totalAmount) }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="getStatusTag(row.orderStatus)" size="small">
              {{ getStatusName(row.orderStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建人" prop="createBy" width="100" />
        <el-table-column label="创建时间" prop="createTime" width="150" align="center" />
        <el-table-column label="操作" width="280" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="handleView(row)">详情</el-button>
            <el-button link type="info" @click="handlePrint(row)">打印</el-button>
            <el-button
              v-if="row.orderStatus === TransferOrderStatusEnum.DRAFT.value"
              link
              type="primary"
              @click="handleSubmitApprove(row)"
              >提交审批</el-button
            >
            <el-button
              v-hasPermi="['inventory:transfer:approve']"
              v-if="
                row.approveStatus === TransferOrderStatusEnum.PENDING.value &&
                row.orderStatus === TransferOrderStatusEnum.PENDING.value
              "
              link
              type="success"
              @click="handleApprove(row)"
              >审批</el-button
            >
            <el-button
              v-if="row.orderStatus === TransferOrderStatusEnum.APPROVED.value"
              link
              type="warning"
              v-hasPermi="['inventory:transfer:approve']"
              @click="handleConfirmOut(row)"
              >确认调出</el-button
            >
            <el-button
              v-if="row.orderStatus === TransferOrderStatusEnum.OUT_CONFIRM.value"
              link
              type="success"
              v-hasPermi="['inventory:transfer:approve']"
              @click="handleConfirmIn(row)"
              >确认调入</el-button
            >
            <el-button
              v-if="
                row.orderStatus === TransferOrderStatusEnum.DRAFT.value ||
                row.orderStatus === TransferOrderStatusEnum.PENDING.value
              "
              link
              type="danger"
              @click="handleCancel(row)"
              >取消</el-button
            >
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

    <!-- 新建调拨单弹窗 -->
    <el-dialog
      v-model="createVisible"
      title="新建调拨单"
      width="980px"
      destroy-on-close
      @closed="clearSelection"
    >
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="110px">
        <el-form-item label="调拨类型" prop="transferType">
          <el-select v-model="createForm.transferType" style="width: 100%">
            <el-option label="普通调拨" value="normal" />
            <el-option label="库位调拨" value="location" />
            <el-option label="紧急调拨" value="urgent" />
          </el-select>
        </el-form-item>
        <el-form-item label="调出仓库" prop="fromWarehouseId">
          <el-select
            v-model="createForm.fromWarehouseId"
            placeholder="请选择"
            style="width: 100%"
            @change="handleFromWarehouseChange"
          >
            <el-option
              v-for="w in warehouseOptions"
              :key="w.warehouseId"
              :label="w.warehouseName"
              :value="String(w.warehouseId)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="调入仓库" prop="toWarehouseId">
          <el-select
            v-model="createForm.toWarehouseId"
            placeholder="请选择"
            style="width: 100%"
            @change="handleToWarehouseChange"
          >
            <el-option
              v-for="w in warehouseOptions"
              :key="w.warehouseId"
              :label="w.warehouseName"
              :value="String(w.warehouseId)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="源末级库位" prop="fromLocationId">
          <el-select
            v-model="createForm.fromLocationId"
            :loading="sourceLoading"
            @change="handleSourceLocationChange"
            placeholder="选择源仓库内的末级库位"
          >
            <el-option
              v-for="node in sourceLeaves"
              :key="node.locationId"
              :label="node.path"
              :value="String(node.locationId)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="目标末级库位" prop="toLocationId">
          <LocationLeafSelect
            v-model="createForm.toLocationId"
            :warehouse-id="createForm.toWarehouseId"
            :placement="{ incoming: transferIncoming }"
            :disabled="creating"
            placeholder="查看目标库位占用与容量"
          />
          <div v-if="placementProblem" style="color: var(--el-color-danger); font-size: 12px">
            {{ placementProblem }}
          </div>
        </el-form-item>
        <el-form-item label="调拨日期" prop="transferDate">
          <el-date-picker
            v-model="createForm.transferDate"
            type="date"
            value-format="YYYY-MM-DD"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input
            v-model="createForm.remark"
            type="textarea"
            :rows="2"
            placeholder="请输入备注"
          />
        </el-form-item>
        <el-form-item label="调拨明细">
          <el-table :data="createForm.items" border size="small" style="width: 100%">
            <el-table-column label="源库存批次（物品 / 批号 / 卷号 / 库存行）" min-width="430">
              <template #default="{ row }">
                <el-select
                  v-model="row.sourceStockItemId"
                  :loading="batchesLoading"
                  filterable
                  placeholder="选择具体库存批次"
                  style="width: 100%"
                >
                  <el-option
                    v-for="batch in batchOptions"
                    :key="batch.item_id"
                    :value="String(batch.item_id)"
                    :label="`${batch.material_code} ${batch.material_name} / ${batch.batch_no} / ${batch.roll_no || '非卷'} / #${batch.item_id} / 可用${Number(batch.quantity) - Number(batch.reserved_quantity)}${batch.unit}`"
                  />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="数量" width="120">
              <template #default="{ row }">
                <el-input-number
                  v-model="row.quantity"
                  :min="0"
                  :precision="4"
                  style="width: 100%"
                />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="60" align="center">
              <template #default="{ $index }">
                <el-button link type="danger" @click="createForm.items.splice($index, 1)"
                  >删</el-button
                >
              </template>
            </el-table-column>
          </el-table>
          <el-button
            size="small"
            type="primary"
            plain
            style="margin-top: 8px"
            @click="addMaterialRow"
            >+ 添加物料</el-button
          >
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="handleCreateSubmit"
          >确定创建</el-button
        >
      </template>
    </el-dialog>

    <!-- 确认调入 · 目标格格内序号（dev-20261213-017） -->
    <el-dialog
      v-model="inSlotVisible"
      title="确认调入 · 目标格格内序号"
      width="900px"
      destroy-on-close
    >
      <el-alert
        title="格内序号 1-99 只做找货标识，同格唯一；不写库存流水、不改批次与成本。留空则按目标格最小空闲号顺延取号。"
        type="info"
        :closable="false"
        show-icon
      />
      <el-table :data="inSlotRows" border size="small" style="margin-top: 12px" max-height="420">
        <el-table-column prop="materialCode" label="物料编码" width="120" />
        <el-table-column
          prop="materialName"
          label="物料名称"
          min-width="150"
          show-overflow-tooltip
        />
        <el-table-column prop="batchNo" label="批次" width="140" />
        <el-table-column prop="quantity" label="调入数量" width="100" align="right" />
        <el-table-column label="目标格已用序号" width="140" align="center">
          <template #default="{ row }">{{
            row.usedSlots?.length ? row.usedSlots.join('、') : '无'
          }}</template>
        </el-table-column>
        <el-table-column label="本次序号" width="120" align="center">
          <template #default="{ row }">
            <el-input-number
              v-model="row.slotNo"
              :min="1"
              :max="99"
              :controls="false"
              style="width: 80px"
            />
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="inSlotVisible = false">取消</el-button>
        <el-button type="primary" :loading="inSlotSubmitting" @click="submitConfirmIn"
          >确认调入</el-button
        >
      </template>
    </el-dialog>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="调拨单详情" size="640px">
      <template v-if="currentDetail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="调拨单号">{{
            currentDetail.transferNo
          }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{
            getTransferTypeName(currentDetail.transferType)
          }}</el-descriptions-item>
          <el-descriptions-item label="源仓库">{{
            currentDetail.fromWarehouseName || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="目标仓库">{{
            currentDetail.toWarehouseName || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="源库位">{{
            currentDetail.fromLocationName || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="目标库位">{{
            currentDetail.toLocationName || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{
            getStatusName(currentDetail.orderStatus)
          }}</el-descriptions-item>
          <el-descriptions-item label="审批状态">{{
            getApproveStatusName(currentDetail.approveStatus)
          }}</el-descriptions-item>
          <el-descriptions-item label="调拨日期">{{
            currentDetail.transferDate || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="创建人">{{
            currentDetail.createBy || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{
            currentDetail.createTime || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{
            currentDetail.remark || '-'
          }}</el-descriptions-item>
        </el-descriptions>
        <el-divider content-position="left">调拨明细</el-divider>
        <el-table :data="currentDetail.items || []" border size="small" style="width: 100%">
          <el-table-column label="物料编码" prop="materialCode" width="110" />
          <el-table-column
            label="物料名称"
            prop="materialName"
            min-width="140"
            show-overflow-tooltip
          />
          <el-table-column label="数量" prop="quantity" width="80" align="right" />
          <el-table-column label="单位" prop="unit" width="60" align="center" />
          <el-table-column label="批次" prop="batchNo" width="100" />
          <el-table-column label="源库存行" prop="sourceStockItemId" width="100" />
          <el-table-column label="已调出" prop="outQuantity" width="90" />
          <el-table-column label="已调入" prop="inQuantity" width="90" />
        </el-table>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
defineOptions({
  name: 'TransferList',
})

import { ref, reactive, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { transferApi, type TransferVO } from '@/api/inventory/transfer'
import { warehouseApi } from '@/api/inventory/warehouse'
import { TransferOrderStatusEnum, LocationStatusEnum } from '@/enums/inventory'
import type { LocationNode, LocationBatch } from '@/types/inventory/location'
import { formatCurrency, formatNumber } from '@/utils/format'
import LocationLeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import { locationApi } from '@/api/inventory/location'
import type { LocationIncoming } from '@/types/inventory/location'
import { firstSlotConflict } from '@/utils/inventorySlot'

// 查询参数
const queryParams = reactive({
  current: 1,
  pageSize: 10,
  transferNo: '',
  transferType: '',
  orderStatus: '',
})

// 响应式数据
const loading = ref(false)
const transferList = ref<TransferVO[]>([])
const total = ref(0)

// 新建弹窗
const createVisible = ref(false)
const creating = ref(false)
const createFormRef = ref()
const warehouseOptions = ref<any[]>([])
const sourceLeaves = ref<LocationNode[]>([])
const targetLeaves = ref<LocationNode[]>([])
const batchOptions = ref<LocationBatch[]>([])
const sourceLoading = ref(false)
const targetLoading = ref(false)
const batchesLoading = ref(false)
let sourceRequest = 0
let targetRequest = 0
let batchRequest = 0
const availableLeaves = (nodes: LocationNode[], enabled = true): LocationNode[] =>
  nodes.flatMap((node) => {
    const active = enabled && node.status === LocationStatusEnum.NORMAL.value
    if (!active) return []
    return node.leaf ? [node] : availableLeaves(node.children || [], active)
  })
const clearSelection = () => {
  sourceRequest++
  targetRequest++
  batchRequest++
  sourceLeaves.value = []
  targetLeaves.value = []
  batchOptions.value = []
  sourceLoading.value = false
  targetLoading.value = false
  batchesLoading.value = false
}

const createForm = reactive({
  transferType: 'normal',
  fromWarehouseId: '',
  toWarehouseId: '',
  fromLocationId: '',
  toLocationId: '',
  transferDate: '',
  remark: '',
  items: [] as any[],
})

const createRules = {
  transferType: [{ required: true, message: '请选择调拨类型', trigger: 'change' }],
  fromWarehouseId: [{ required: true, message: '请选择调出仓库', trigger: 'change' }],
  toWarehouseId: [{ required: true, message: '请选择调入仓库', trigger: 'change' }],
  fromLocationId: [{ required: true, message: '请选择源末级库位', trigger: 'change' }],
  toLocationId: [{ required: true, message: '请选择目标末级库位', trigger: 'change' }],
}

// 详情抽屉
const detailVisible = ref(false)
const currentDetail = ref<TransferVO | null>(null)

// 获取调拨单列表
const getList = async () => {
  loading.value = true
  try {
    const res = await transferApi.list({
      current: queryParams.current,
      pageSize: queryParams.pageSize,
      transferNo: queryParams.transferNo || undefined,
      transferType: queryParams.transferType || undefined,
      orderStatus: queryParams.orderStatus === '' ? undefined : String(queryParams.orderStatus),
    })
    transferList.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (error) {
    console.error('获取调拨单列表失败:', error)
    ElMessage.error('获取调拨单列表失败')
  } finally {
    loading.value = false
  }
}

// 搜索/重置/刷新
const handleQuery = () => {
  queryParams.current = 1
  getList()
}
const handleReset = () => {
  queryParams.current = 1
  queryParams.transferNo = ''
  queryParams.transferType = ''
  queryParams.orderStatus = ''
  getList()
}
const handleRefresh = () => {
  getList()
  ElMessage.success('数据已刷新')
}

// 新建
const handleCreate = async () => {
  createForm.transferType = 'normal'
  createForm.fromWarehouseId = ''
  createForm.toWarehouseId = ''
  createForm.transferDate = ''
  createForm.remark = ''
  clearSelection()
  createForm.fromLocationId = ''
  createForm.toLocationId = ''
  createForm.items = [{ sourceStockItemId: '', quantity: 0 }]
  if (warehouseOptions.value.length === 0) {
    await loadWarehouseOptions()
  }
  createVisible.value = true
}

const loadWarehouseOptions = async () => {
  try {
    const res = await warehouseApi.getAllEnabled()
    warehouseOptions.value = res.data || []
  } catch (error) {
    console.error('加载仓库失败:', error)
  }
}

const handleFromWarehouseChange = async () => {
  const request = ++sourceRequest
  batchRequest++
  batchOptions.value = []
  sourceLeaves.value = []
  createForm.fromLocationId = ''
  createForm.items = []
  batchesLoading.value = false
  if (!createForm.fromWarehouseId) return
  sourceLoading.value = true
  try {
    const res = await transferApi.locations(createForm.fromWarehouseId)
    if (request === sourceRequest) sourceLeaves.value = availableLeaves(res.data || [])
  } catch {
    if (request === sourceRequest) ElMessage.error('加载源库位失败')
  } finally {
    if (request === sourceRequest) sourceLoading.value = false
  }
}
const handleToWarehouseChange = async () => {
  targetRequest++
  targetLeaves.value = []
  createForm.toLocationId = ''
  placementProblem.value = ''
}
const placementProblem = ref('')
const transferIncoming = computed<LocationIncoming[]>(() =>
  createForm.items.flatMap((row, index) => {
    const batch = batchOptions.value.find(
      (item) => String(item.item_id) === String(row.sourceStockItemId)
    )
    return batch && Number(row.quantity) > 0 && createForm.toWarehouseId
      ? [
          {
            key: `transfer:${index}`,
            warehouseId: Number(createForm.toWarehouseId),
            locationId: createForm.toLocationId ? Number(createForm.toLocationId) : undefined,
            materialCode: batch.material_code,
            unit: batch.unit,
            quantity: Number(row.quantity),
            fromWarehouseId: Number(createForm.fromWarehouseId),
            fromLocationId: Number(createForm.fromLocationId),
          },
        ]
      : []
  })
)
const handleSourceLocationChange = async () => {
  const request = ++batchRequest
  batchOptions.value = []
  createForm.items = []
  if (!createForm.fromLocationId) return
  batchesLoading.value = true
  try {
    const res = await transferApi.stockOptions(createForm.fromLocationId)
    if (request === batchRequest) {
      batchOptions.value = (res.data || []).filter(
        (row) => Number(row.quantity) > Number(row.reserved_quantity)
      )
      addMaterialRow()
    }
  } catch {
    if (request === batchRequest) ElMessage.error('加载库存批次失败')
  } finally {
    if (request === batchRequest) batchesLoading.value = false
  }
}
const addMaterialRow = () => createForm.items.push({ sourceStockItemId: '', quantity: 0 })

const handleCreateSubmit = async () => {
  const valid = await createFormRef.value.validate().catch(() => false)
  if (!valid) return
  if (
    createForm.items.length === 0 ||
    createForm.items.some((i) => !i.sourceStockItemId || !(i.quantity > 0))
  ) {
    ElMessage.warning('请填写完整的调拨明细')
    return
  }
  creating.value = true
  try {
    placementProblem.value = ''
    const checked = await locationApi.checkPlacement(transferIncoming.value)
    if (!checked.data?.valid || transferIncoming.value.length !== createForm.items.length) {
      placementProblem.value =
        checked.data?.rows
          .filter((row) => !row.valid)
          .map((row) => row.message)
          .join('；') || '目标库位预检失败，请核对已选批次和数量'
      return
    }
    const data = {
      transferType: createForm.transferType,
      fromWarehouseId: createForm.fromWarehouseId,
      toWarehouseId: createForm.toWarehouseId,
      fromLocationId: createForm.fromLocationId,
      toLocationId: createForm.toLocationId,
      transferDate: createForm.transferDate || undefined,
      remark: createForm.remark || undefined,
      items: createForm.items.map((i: any) => ({
        sourceStockItemId: i.sourceStockItemId,
        quantity: i.quantity,
      })),
    }
    await transferApi.create(data)
    ElMessage.success('调拨单创建成功')
    createVisible.value = false
    getList()
  } catch (error) {
    console.error('创建调拨单失败:', error)
    ElMessage.error('创建调拨单失败')
  } finally {
    creating.value = false
  }
}

// 详情
const handleView = async (row: TransferVO) => {
  try {
    const res = await transferApi.getById(row.transferId)
    currentDetail.value = res.data
    detailVisible.value = true
  } catch (error) {
    console.error('获取调拨单详情失败:', error)
    ElMessage.error('获取调拨单详情失败')
  }
}

// 打印调拨单（跳转独立打印页）
const handlePrint = (row: TransferVO) => {
  window.open(`/print/transfer/${row.transferId}`, '_blank')
}

// 状态流转
const handleSubmitApprove = (row: TransferVO) => {
  ElMessageBox.confirm(`确定提交调拨单 ${row.transferNo} 审批吗？`, '提示', { type: 'warning' })
    .then(async () => {
      const result = await transferApi.submitApprove(row.transferId)
      if (result.data !== true) {
        ElMessage.warning('单据状态已变化，本次未执行；请刷新后核对')
        getList()
        return
      }
      ElMessage.success('已提交审批')
      getList()
    })
    .catch(() => {})
}

const handleApprove = (row: TransferVO) => {
  ElMessageBox.confirm(`确定审批通过调拨单 ${row.transferNo} 吗？`, '提示', { type: 'warning' })
    .then(async () => {
      const result = await transferApi.approve(row.transferId, '审批通过')
      if (result.data !== true) {
        ElMessage.warning('单据状态已变化，本次未执行；请刷新后核对')
        getList()
        return
      }
      ElMessage.success('审批通过')
      getList()
    })
    .catch(() => {})
}

const handleConfirmOut = (row: TransferVO) => {
  ElMessageBox.confirm(
    `确认调出将扣减源仓库库存，确定对调拨单 ${row.transferNo} 确认调出吗？`,
    '确认调出',
    { type: 'warning' }
  )
    .then(async () => {
      const result = await transferApi.confirmOut(row.transferId)
      if (result.data !== true) {
        ElMessage.warning('单据状态已变化，本次未执行；请刷新后核对')
        getList()
        return
      }
      ElMessage.success('调出确认成功')
      getList()
    })
    .catch(() => {})
}

/** 确认调入：先取后端预览（目标格已用序号 + 建议序号），允许逐行微调后再过账 */
const inSlotVisible = ref(false)
const inSlotSubmitting = ref(false)
const inSlotTransferId = ref('')
const inSlotRows = ref<
  Array<{
    transferItemId: string
    toLocationId?: string
    materialCode?: string
    materialName?: string
    batchNo?: string
    quantity?: number
    usedSlots?: number[]
    slotNo?: number | null
  }>
>([])

const handleConfirmIn = async (row: TransferVO) => {
  try {
    const res = await transferApi.slotPreview(row.transferId)
    inSlotRows.value = (res.data || []).map((item) => ({
      ...item,
      slotNo: item.suggestedSlot ?? undefined,
    }))
    inSlotTransferId.value = row.transferId
    inSlotVisible.value = true
  } catch (error) {
    console.error('读取调入取号预览失败:', error)
    ElMessage.error('读取调入取号预览失败')
  }
}

const submitConfirmIn = async () => {
  const usedByLocation: Record<string, number[]> = {}
  inSlotRows.value.forEach((item) => {
    usedByLocation[String(item.toLocationId)] = item.usedSlots || []
  })
  const conflict = firstSlotConflict(
    inSlotRows.value.map((item) => ({ locationId: item.toLocationId, slotNo: item.slotNo })),
    usedByLocation
  )
  if (conflict) {
    ElMessage.warning(conflict)
    return
  }
  inSlotSubmitting.value = true
  try {
    const slots = inSlotRows.value.map((item) => ({
      transferItemId: item.transferItemId,
      slotNo: item.slotNo ?? null,
    }))
    const result = await transferApi.confirmIn(inSlotTransferId.value, slots)
    if (result.data !== true) {
      ElMessage.warning('单据状态已变化，本次未执行；请刷新后核对')
      inSlotVisible.value = false
      getList()
      return
    }
    ElMessage.success('调入确认成功，目标格格内序号已生成')
    inSlotVisible.value = false
    getList()
  } finally {
    inSlotSubmitting.value = false
  }
}

const handleCancel = (row: TransferVO) => {
  ElMessageBox.confirm(`确定取消调拨单 ${row.transferNo} 吗？`, '取消确认', { type: 'warning' })
    .then(async () => {
      const result = await transferApi.cancel(row.transferId, '用户取消')
      if (result.data !== true) {
        ElMessage.warning('单据状态已变化，本次未执行；请刷新后核对')
        getList()
        return
      }
      ElMessage.success('已取消')
      getList()
    })
    .catch(() => {})
}

// 类型/状态映射
const getTransferTypeName = (type?: string) => {
  const map: Record<string, string> = {
    normal: '普通调拨',
    location: '库位调拨',
    urgent: '紧急调拨',
  }
  return type ? map[type] || type : '-'
}

const getTransferTypeTag = (
  type?: string
): 'success' | 'warning' | 'info' | 'danger' | undefined => {
  const map: Record<string, any> = { normal: 'success', location: 'warning', urgent: 'danger' }
  return type ? map[type] : undefined
}

const getStatusName = (status?: number) =>
  status === undefined ? '-' : TransferOrderStatusEnum.getLabel(status)
const getStatusTag = (status?: number) =>
  status === undefined ? undefined : TransferOrderStatusEnum.getTagProps(status).type
const getApproveStatusName = getStatusName

onBeforeUnmount(clearSelection)
onMounted(() => {
  getList()
})
</script>

<style scoped>
.transfer-list {
  padding: 20px;
}

.search-card,
.operation-card,
.table-card {
  margin-bottom: 16px;
}
</style>
