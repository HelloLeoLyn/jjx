<template>
  <div class="app-container requirement-plan">
    <el-card shadow="never">
      <template #header>
        <div class="head">
          <span class="title">需求计划（多层净需求试算）</span>
          <el-tag type="info" effect="plain">{{
            confirmation ? RequirementStatusEnum.getLabel(confirmation.request.status) : '试算'
          }}</el-tag>
        </div>
      </template>

      <el-form :inline="true" @submit.prevent>
        <el-form-item label="产品" required>
          <el-select
            v-model="form.productId"
            filterable
            remote
            reserve-keyword
            :remote-method="searchProducts"
            :loading="searching"
            placeholder="输入编码/名称搜索"
            style="width: 260px"
          >
            <el-option
              v-for="item in products"
              :key="item.productId"
              :label="productLabel(item)"
              :value="item.productId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="需求数量" required>
          <el-input-number
            v-model="form.quantity"
            :min="0.0001"
            :precision="4"
            style="width: 150px"
          />
        </el-form-item>
        <el-form-item label="需求日期">
          <el-date-picker
            v-model="form.demandDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="默认当天"
            style="width: 160px"
          />
        </el-form-item>
        <el-form-item label="仓库">
          <el-select
            v-model="form.warehouseId"
            clearable
            placeholder="全部仓库"
            style="width: 190px"
          >
            <el-option
              v-for="item in warehouses"
              :key="item.warehouseId"
              :label="item.warehouseName"
              :value="item.warehouseId"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="runPreview">试算</el-button>
        </el-form-item>
      </el-form>

      <div class="head actions">
        <el-button
          v-if="summary?.confirmSupported && !confirmation && canConfirm"
          type="success"
          :loading="confirming"
          @click="confirmPlan"
          >确认需求并分配供给</el-button
        >
        <el-button
          v-if="
            confirmation &&
            confirmation.request.status === RequirementStatusEnum.CONFIRMED.value &&
            canExecute
          "
          type="primary"
          @click="executionDialog?.open()"
          >生成采购 / 生产单</el-button
        >
        <el-button
          v-if="
            confirmation &&
            confirmation.request.status === RequirementStatusEnum.CONFIRMED.value &&
            canCancel
          "
          @click="revalidatePlan"
          >核查供给有效性</el-button
        >
        <el-button
          v-if="
            confirmation &&
            confirmation.request.status === RequirementStatusEnum.CONFIRMED.value &&
            canCancel
          "
          type="danger"
          plain
          @click="cancelPlan"
          >取消需求并释放余量</el-button
        >
        <el-select
          v-if="savedPlans.length"
          v-model="selectedPlanId"
          placeholder="查看已确认需求"
          style="width: 330px"
          @change="loadPlan"
        >
          <el-option
            v-for="plan in savedPlans"
            :key="plan.id"
            :value="plan.id"
            :label="`${plan.requestNo} · ${RequirementStatusEnum.getLabel(plan.status)}`"
          />
        </el-select>
        <el-button v-if="summary?.confirmSupported && canView" link @click="loadSavedPlans"
          >刷新已确认需求</el-button
        >
      </div>
      <el-alert v-if="summary" :title="notice" type="info" :closable="false" show-icon />

      <div v-if="summary" class="totals">
        <div class="total">
          <span>需求</span>
          <b>{{ formatQty(summary.requestedQuantity) }} {{ summary.productUnit || '' }}</b>
        </div>
        <div class="total">
          <span>缺口物料</span><b>{{ totals.gapLineCount }}</b>
        </div>
        <div class="total">
          <span>成品新增生产</span
          ><b
            >{{ formatQty(summary.productRequirement?.productionQtyApprox) }}
            {{ summary.productUnit }}</b
          >
        </div>
        <div v-for="group in totals.byUnit" :key="group.unit" class="total">
          <span>物料处理（{{ group.unit }}）</span>
          <b>生产 {{ formatQty(group.productionQty) }} / 采购 {{ formatQty(group.purchaseQty) }}</b>
        </div>
      </div>

      <el-table v-if="summary" :data="rows" border size="small" row-key="rowKey" class="plan-table">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="notes">
              <p>
                本需求试算抵扣：现货 {{ formatQty(row.allocatedStock) }} / 在制
                {{ formatQty(row.allocatedProduction) }} / 在途
                {{ formatQty(row.allocatedPurchase) }} {{ row.unit
                }}{{ confirmation ? '（查看下方实际分配记录）' : '（确认前尚未占用）' }}。
              </p>
              <p>
                安全库存：{{ formatQty(row.safeStock) }}
                {{ row.unit }}；单仓未有分摊依据时不重复扣减。
              </p>
              <p>待审批采购：{{ formatQty(row.plannedPurchaseSupply) }} {{ row.unit }}，不抵扣。</p>
              <el-table v-if="row.supplies?.length" :data="row.supplies" size="small" border>
                <el-table-column label="供给类型" width="100"
                  ><template #default="{ row: supply }">{{
                    RequirementSupplyTypeEnum.getLabel(supply.type)
                  }}</template></el-table-column
                >
                <el-table-column prop="sourceNo" label="来源单号 / 批次" min-width="170" />
                <el-table-column prop="warehouseName" label="仓库" width="100" />
                <el-table-column prop="locationName" label="库位" width="100" />
                <el-table-column prop="rollNo" label="卷号" min-width="130" />
                <el-table-column label="候选可用量" width="130"
                  ><template #default="{ row: supply }"
                    >{{ formatQty(supply.availableQty) }} {{ supply.unit }}</template
                  ></el-table-column
                >
              </el-table>
              <el-table v-if="row.sources?.length" :data="row.sources" size="small" border>
                <el-table-column prop="sourceBomCode" label="来源BOM" width="120" />
                <el-table-column prop="path" label="需求路径" min-width="300" />
                <el-table-column
                  prop="appliedQtyInStockUnitExact"
                  label="需求（精确比例）"
                  width="160"
                />
                <el-table-column prop="gapQtyExact" label="缺口（精确比例）" width="160" />
              </el-table>
              <p
                v-for="(text, i) in [...(row.warnings || []), ...(row.limitations || [])]"
                :key="i"
              >
                {{ text }}
              </p>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="kind" label="层级类型" width="100" />
        <el-table-column prop="code" label="编码" width="130" />
        <el-table-column prop="name" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="unit" label="单位" width="70" />
        <el-table-column
          v-for="column in quantityColumns"
          :key="column.prop"
          :label="column.label"
          width="110"
          align="right"
        >
          <template #default="{ row }">{{ formatQty(row[column.prop]) }}</template>
        </el-table-column>
        <el-table-column label="新增生产" width="110" align="right">
          <template #default="{ row }"
            ><span :class="{ gap: row.productionQty > 0 }">{{
              formatQty(row.productionQty)
            }}</span></template
          >
        </el-table-column>
        <el-table-column label="新增采购" width="110" align="right">
          <template #default="{ row }"
            ><span :class="{ gap: row.purchaseQty > 0 }">{{
              formatQty(row.purchaseQty)
            }}</span></template
          >
        </el-table-column>
      </el-table>

      <template v-if="confirmation">
        <p>
          需求单：{{ confirmation.request.requestNo }} ·
          {{ RequirementStatusEnum.getLabel(confirmation.request.status) }}
          {{ confirmation.request.reason || '' }}
        </p>
        <el-table :data="confirmation.allocations" border size="small">
          <el-table-column prop="nodeKey" label="需求节点" width="130" />
          <el-table-column label="供给类型" width="110"
            ><template #default="{ row }">{{
              RequirementSupplyTypeEnum.getLabel(row.supplyType)
            }}</template></el-table-column
          >
          <el-table-column prop="sourceId" label="来源编号" width="110" />
          <el-table-column label="覆盖需求"
            ><template #default="{ row }"
              >{{ formatQty(row.coveredQty) }} {{ row.unit }}</template
            ></el-table-column
          >
          <el-table-column label="占用 / 已消费 / 已释放" min-width="180"
            ><template #default="{ row }"
              >{{ formatQty(row.occupiedQty) }} / {{ formatQty(row.consumedQty) }} /
              {{ formatQty(row.releasedQty) }} {{ row.unit }}</template
            ></el-table-column
          >
          <el-table-column label="分配状态" width="150"
            ><template #default="{ row }">{{
              RequirementAllocationStatusEnum.getLabel(row.status)
            }}</template></el-table-column
          >
        </el-table>
        <p>执行单据</p>
        <el-table :data="confirmation.executions" border size="small">
          <el-table-column label="类型" width="120"
            ><template #default="{ row }">{{
              RequirementDocumentTypeEnum.getLabel(row.documentType)
            }}</template></el-table-column
          >
          <el-table-column prop="documentNo" label="单号" min-width="180" />
          <el-table-column prop="nodeKey" label="需求节点" width="120" />
          <el-table-column label="数量"
            ><template #default="{ row }"
              >{{ formatQty(row.quantity) }} {{ row.unit }}</template
            ></el-table-column
          >
        </el-table>
        <RequirementExecutionDialog
          ref="executionDialog"
          :detail="confirmation"
          @created="refreshPlan"
        />
      </template>

      <div v-if="summary?.warnings?.length" class="notes">
        <div class="notes-title">提示</div>
        <ul>
          <li v-for="(item, index) in summary.warnings" :key="`w-${index}`">{{ item }}</li>
        </ul>
      </div>
      <div v-if="summary?.limitations?.length" class="notes">
        <div class="notes-title">限制</div>
        <ul>
          <li v-for="(item, index) in summary.limitations" :key="`l-${index}`">{{ item }}</li>
        </ul>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { searchProduct } from '@/api/product'
import { warehouseApi } from '@/api/inventory/warehouse'
import {
  previewRequirement,
  confirmRequirement,
  cancelRequirement,
  getRequirement,
  listRequirements,
  revalidateRequirement,
} from '@/api/production/requirementPlan'
import type {
  RequirementSummary,
  RequirementDetail,
  RequirementRecord,
} from '@/types/production/requirementPlan'
import { requestKey, formatQty, planRows, readOnlyNotice, summarizePlan } from './planModel'
import {
  RequirementStatusEnum,
  RequirementAllocationStatusEnum,
  RequirementDocumentTypeEnum,
  RequirementSupplyTypeEnum,
} from '@/enums/production/requirementPlan'
import { ProductStatusEnum } from '@/enums/product'
import { useUserStore } from '@/store/modules/user'
import RequirementExecutionDialog from './RequirementExecutionDialog.vue'

interface ProductOption {
  productId: number
  productCode?: string
  productName?: string
  productStatus?: number | null
}

const user = useUserStore()
const canConfirm = computed(() => user.hasPermission('production:order:add'))
const canView = computed(() => user.hasPermission('production:order:view'))
const canCancel = computed(() => user.hasPermission('production:order:edit'))
const canExecute = computed(() => canConfirm.value || user.hasPermission('purchase:order:add'))
const confirmation = ref<RequirementDetail | null>(null)
const confirming = ref(false)
const savedPlans = ref<RequirementRecord[]>([])
const selectedPlanId = ref<number>()
const executionDialog = ref<InstanceType<typeof RequirementExecutionDialog>>()
let previewVersion = 0
let confirmKey = ''
const products = ref<ProductOption[]>([])
const warehouses = ref<Array<{ warehouseId: number; warehouseName: string }>>([])
const searching = ref(false)
const loading = ref(false)
const summary = ref<RequirementSummary | null>(null)

const form = reactive({
  productId: undefined as number | undefined,
  quantity: 1,
  demandDate: undefined as string | undefined,
  warehouseId: undefined as number | undefined,
})

const totals = computed(() => summarizePlan(summary.value?.lines || []))
const rows = computed(() => planRows(summary.value))
const quantityColumns = [
  { prop: 'demand', label: '本层需求（含损耗）' },
  { prop: 'stockOnHand', label: '库存实有' },
  { prop: 'stockReserved', label: '他需占用' },
  { prop: 'available', label: '可用现货' },
  { prop: 'productionSupply', label: '候选在制' },
  { prop: 'purchaseSupply', label: '候选在途' },
]
const notice = computed(() =>
  confirmation.value
    ? '本页显示已确认需求的冻结结果；实际占用、消费、释放与执行单据见下方记录。'
    : readOnlyNotice(summary.value)
)
watch(
  form,
  () => {
    previewVersion++
    summary.value = null
    confirmation.value = null
    confirmKey = ''
    selectedPlanId.value = undefined
    loading.value = false
  },
  { flush: 'sync' }
)

/** 需求计划允许开发中产品备料：与 BOM/路线页面一致使用 active 口径，并显示产品状态。 */
function productLabel(item: ProductOption) {
  const base = `${item.productCode || ''} ${item.productName || ''}`.trim()
  const status = item.productStatus == null ? '' : ProductStatusEnum.getLabel(Number(item.productStatus))
  return status ? `${base}（${status}）` : base
}

async function searchProducts(keyword: string) {
  if (!keyword) return
  searching.value = true
  try {
    const response = await searchProduct(keyword, undefined, 'active')
    products.value = ((response.data || []) as ProductOption[]).slice(0, 20)
  } catch {
    products.value = []
  } finally {
    searching.value = false
  }
}

async function loadWarehouses() {
  try {
    const response = await warehouseApi.list({ current: 1, pageSize: 200 })
    warehouses.value = (
      (response.data?.records || []) as Array<{ warehouseId: number; warehouseName: string }>
    ).map((item) => ({ warehouseId: item.warehouseId, warehouseName: item.warehouseName }))
  } catch {
    warehouses.value = []
  }
}

async function runPreview() {
  if (!form.productId) return void ElMessage.warning('请选择产品')
  if (!form.quantity || form.quantity <= 0) return void ElMessage.warning('需求数量必须大于 0')
  const version = ++previewVersion
  confirmation.value = null
  loading.value = true
  try {
    const response = await previewRequirement({
      productId: form.productId,
      quantity: form.quantity,
      demandDate: form.demandDate || null,
      warehouseId: form.warehouseId || null,
    })
    if (version !== previewVersion) return
    summary.value = response.data || null
    confirmKey = requestKey()
    if (summary.value?.confirmSupported && canView.value) await loadSavedPlans()
  } catch (error) {
    if (version !== previewVersion) return
    summary.value = null
    ElMessage.error(error instanceof Error ? error.message : '试算失败，请稍后重试')
  } finally {
    if (version === previewVersion) loading.value = false
  }
}

async function confirmPlan() {
  const current = summary.value
  if (!current?.previewToken || !confirmKey || confirming.value) return
  confirming.value = true
  const version = previewVersion
  try {
    const response = await confirmRequirement({
      productId: current.productId!,
      bomId: null,
      quantity: current.requestedQuantity!,
      demandDate: current.demandDate,
      warehouseId: current.warehouseId || null,
      previewToken: current.previewToken,
      idempotencyKey: confirmKey,
    })
    if (version !== previewVersion) return
    if (!response.data) throw new Error('确认结果为空，请查询已确认需求后重试')
    confirmation.value = response.data
    selectedPlanId.value = response.data.request.id
    ElMessage.success('需求已确认，供给分配已保存')
    await loadSavedPlans()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '确认失败，请核对后重试')
  } finally {
    confirming.value = false
  }
}
async function loadSavedPlans() {
  try {
    savedPlans.value = (await listRequirements()).data || []
  } catch (error) {
    ElMessage.warning(error instanceof Error ? error.message : '已确认需求未读取')
  }
}
async function loadPlan(id: number) {
  const version = ++previewVersion
  try {
    const detail = (await getRequirement(id)).data
    if (version !== previewVersion) return
    if (!detail) throw new Error('需求不存在')
    Object.assign(form, {
      productId: detail.summary.productId,
      quantity: detail.summary.requestedQuantity || 1,
      demandDate: detail.summary.demandDate,
      warehouseId: detail.summary.warehouseId,
    })
    confirmation.value = detail
    summary.value = detail.summary
    selectedPlanId.value = id
    confirmKey = ''
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '需求读取失败')
  }
}
async function refreshPlan() {
  if (confirmation.value) await loadPlan(confirmation.value.request.id)
}
async function revalidatePlan() {
  if (!confirmation.value) return
  try {
    const result = (await revalidateRequirement(confirmation.value.request.id)).data
    if (!result) throw new Error('核查结果为空')
    confirmation.value = result
    ElMessage.info(
      result.request.status === RequirementStatusEnum.CONFIRMED.value
        ? '供给仍有效'
        : '供给已失效，未消费余量已释放，请重新试算'
    )
    await loadSavedPlans()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '核查失败')
  }
}
async function cancelPlan() {
  if (!confirmation.value) return
  const id = confirmation.value.request.id
  let reason: string
  try {
    reason = (
      await ElMessageBox.prompt(
        '请输入取消原因；只释放尚未消费的供给，已执行单据按原流程处理。',
        '取消需求',
        {
          inputValidator: (value) =>
            (Boolean(value?.trim()) && value.length <= 500) || '请填写500字以内的原因',
        }
      )
    ).value
  } catch {
    return
  }
  try {
    confirmation.value = (await cancelRequirement(id, reason.trim())).data
    await loadSavedPlans()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '取消失败')
  }
}

onMounted(loadWarehouses)
</script>

<style scoped>
.head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.actions {
  margin: 12px 0;
  flex-wrap: wrap;
}
.title {
  font-weight: 600;
}
.totals {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin: 12px 0;
}
.total {
  min-width: 140px;
  padding: 8px 12px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  background: #fafcff;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.total span {
  font-size: 12px;
  color: #909399;
}
.plan-table {
  margin-top: 8px;
}
.gap {
  color: var(--el-color-danger);
  font-weight: 600;
}
.muted {
  color: #909399;
}
.notes {
  margin-top: 12px;
  font-size: 13px;
  color: #606266;
}
.notes-title {
  font-weight: 600;
  margin-bottom: 4px;
}
.notes ul {
  margin: 0;
  padding-left: 18px;
}
</style>
