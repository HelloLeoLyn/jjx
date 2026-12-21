<template>
  <div class="ink-demand-page">
    <el-alert
      title="消耗需求按克计算；有效覆盖 = 有效调配计划(PLANNED) + 有效库存预占(ACTIVE) + 有效实际领用(POSTED)，与生产工单开工门禁同一口径。可任选库存分配（预占现有罐）、合并调墨、关联领用流水处理；备货仅跟踪入库完成，预占不扣量，不重复记账。"
      type="info"
      :closable="false"
    />
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="需求单号 / 来源单号"
        clearable
        @keyup.enter="search"
      /><el-button @click="search">查询</el-button
      ><el-button v-hasPermi="['ink:edit']" type="primary" @click="openCreate">新建需求</el-button
      ><el-button v-hasPermi="['ink:edit']" @click="openMix()">合并调墨</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-tabs v-model="tab">
      <el-tab-pane label="需求列表" name="list">
        <el-table v-loading="loading" :data="rows" row-key="demandId">
          <el-table-column type="expand" width="48">
            <template #default="{ row: demand }">
              <div class="demand-lines">
                <el-table :data="demand.lines || []" size="small" border row-key="lineId">
                  <el-table-column prop="colorNo" label="色号" min-width="100" />
                  <el-table-column prop="demandGrams" label="需求(g)" width="100" />
                  <template v-if="demand.nature === InkDemandNatureEnum.CONSUME.value">
                    <el-table-column prop="effectivePlannedGrams" label="调配计划(g)" width="110" />
                    <el-table-column prop="effectiveReservedGrams" label="库存预占(g)" width="110" />
                    <el-table-column prop="effectivePostedGrams" label="实际领用(g)" width="110" />
                    <el-table-column prop="effectiveCoveredGrams" label="有效覆盖(g)" width="110" />
                    <el-table-column prop="uncoveredGrams" label="剩余未覆盖(g)" width="120" />
                    <el-table-column label="覆盖状态" width="120">
                      <template #default="{ row: line }">
                        <el-tag
                          v-bind="
                            InkCoverageStatusEnum.getTagProps(
                              line.coverageStatus || InkCoverageStatusEnum.NONE.value
                            )
                          "
                          >{{
                            InkCoverageStatusEnum.getLabel(
                              line.coverageStatus || InkCoverageStatusEnum.NONE.value
                            )
                          }}</el-tag
                        >
                      </template>
                    </el-table-column>
                  </template>
                  <template v-else>
                    <el-table-column prop="receivedGrams" label="关联入库(g)" width="110" />
                    <el-table-column prop="remainingGrams" label="剩余(g)" width="100" />
                  </template>
                  <el-table-column label="操作" min-width="280">
                    <template #default="{ row: line }">
                      <template
                        v-if="
                          demand.status !== InkDemandStatusEnum.CLOSED.value &&
                          line.remainingGrams > 0
                        "
                      >
                        <template v-if="demand.nature === InkDemandNatureEnum.CONSUME.value">
                          <el-button
                            v-hasPermi="['ink:edit']"
                            link
                            type="primary"
                            @click="openOperation(line, 'reserve')"
                            >库存分配（预占现有罐）</el-button
                          >
                          <el-button
                            v-hasPermi="['ink:edit']"
                            link
                            type="primary"
                            @click="openMix(line.colorNo)"
                            >合并调墨</el-button
                          >
                          <el-button
                            v-hasPermi="['ink:edit']"
                            link
                            type="primary"
                            @click="openOperation(line, 'consume')"
                            >关联领用流水</el-button
                          >
                        </template>
                        <el-button
                          v-else
                          v-hasPermi="['ink:edit']"
                          link
                          type="primary"
                          @click="openOperation(line, 'receive')"
                          >关联入库罐</el-button
                        >
                      </template>
                    </template>
                  </el-table-column>
                </el-table>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="demandNo" label="需求单号" min-width="180" />
          <el-table-column label="来源"
            ><template #default="{ row }"
              >{{ InkDemandSourceEnum.getLabel(row.sourceType) }} {{ row.sourceNo }}</template
            ></el-table-column
          >
          <el-table-column label="性质" width="90"
            ><template #default="{ row }">{{
              InkDemandNatureEnum.getLabel(row.nature)
            }}</template></el-table-column
          >
          <el-table-column label="状态" width="110"
            ><template #default="{ row }"
              ><el-tag v-bind="InkDemandStatusEnum.getTagProps(row.status)">{{
                InkDemandStatusEnum.getLabel(row.status)
              }}</el-tag></template
            ></el-table-column
          >
          <el-table-column prop="createBy" label="创建人" width="100" />
          <el-table-column label="操作" width="150"
            ><template #default="{ row }"
              ><el-button link type="primary" @click="show(row)">查看</el-button
              ><el-button
                v-hasPermi="['ink:edit']"
                link
                :disabled="busy || row.status === InkDemandStatusEnum.CLOSED.value"
                @click="close(row)"
                >关闭</el-button
              ></template
            ></el-table-column
          >
        </el-table>
        <el-pagination
          v-model:current-page="page"
          :page-size="20"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </el-tab-pane>
      <el-tab-pane label="消耗缺口" name="gaps">
        <el-table :data="gaps"
          ><el-table-column prop="colorNo" label="色号" /><el-table-column
            prop="needGrams"
            label="消耗未领用量(g)" /><el-table-column
            prop="availableGrams"
            label="账本可用量(g)" /><el-table-column prop="gapGrams" label="缺口(g)"
        /></el-table>
      </el-tab-pane>
      <el-tab-pane label="当前预占" name="reservations">
        <el-table :data="reservations"
          ><el-table-column prop="demandNo" label="需求单" /><el-table-column
            prop="batchId"
            label="罐/批次ID" /><el-table-column prop="colorNo" label="色号" /><el-table-column
            prop="grams"
            label="预占(g)" /><el-table-column prop="createBy" label="操作人"
        /></el-table>
      </el-tab-pane>
    </el-tabs>
    <AppDialog v-model="creating" title="新建油墨需求" width="1000px" :close-on-click-modal="false">
      <el-form label-width="110px">
        <el-form-item label="来源"
          ><EnumSelect
            v-model="form.sourceType"
            :enum-obj="InkDemandSourceEnum"
            :disabled="workOrderEntryOrderId != null"
            @change="sourceChanged"
        /></el-form-item>
        <el-form-item label="性质"
          ><EnumSelect v-model="form.nature" :enum-obj="InkDemandNatureEnum" :disabled="workOrderEntryOrderId != null"
        /></el-form-item>
        <el-form-item v-if="isOrder" label="生产工单" required
          ><ProductionOrderSelector
            v-model="form.sourceId"
            :disabled="workOrderEntryOrderId != null"
            width="360px"
            @change="onOrderSelected"
          /><el-button :loading="colorsLoading" @click="loadColors"
            >读取冻结色号</el-button
          ></el-form-item
        >
        <el-form-item
          v-else
          label="来源单号"
          :required="form.sourceType === InkDemandSourceEnum.ENGINEERING_SAMPLE.value"
          ><el-input v-model="form.sourceNo" maxlength="100"
        /></el-form-item>
        <el-alert
          v-if="isOrder"
          title="色号只能从该工单冻结规范读取，逐行填写克数；更换工单后必须重新读取。"
          type="info"
          :closable="false"
        />
        <el-form-item>
          <el-table :data="form.lines" border>
            <el-table-column label="色号" min-width="240">
              <template #header
                >色号
                <el-button
                  v-if="!isOrder"
                  type="primary"
                  text
                  @click="form.lines.push({ colorNo: '', grams: 0 })"
                  ><el-icon class="el-icon--right"><Plus /></el-icon>增加色号</el-button
                >
              </template>
              <template #default="{ row }"
                ><span v-if="isOrder">{{ row.colorNo }}</span
                ><ColorCodePicker v-else v-model="row.colorNo" /></template
            ></el-table-column>
            <el-table-column label="需求量(g)" width="180"
              ><template #default="{ row }"
                ><el-input-number
                  v-model="row.grams"
                  :min="0.001"
                  :precision="3"
                  :controls="false" /></template
            ></el-table-column>
            <el-table-column v-if="!isOrder" label="操作" width="70"
              ><template #default="{ $index }"
                ><el-button link @click="form.lines.splice($index, 1)" type="danger"
                  >删除</el-button
                ></template
              ></el-table-column
            >
          </el-table>
        </el-form-item>

        <el-form-item label="备注"
          ><el-input v-model="form.remark" type="textarea" maxlength="500"
        /></el-form-item>
      </el-form>
      <template #footer
        ><el-button :disabled="busy" @click="creating = false">取消</el-button
        ><el-button
          type="primary"
          :disabled="colorsLoading || (isOrder && loadedOrderId !== form.sourceId)"
          :loading="busy"
          @click="create"
          >创建</el-button
        ></template
      >
    </AppDialog>
    <AppDialog v-model="detailVisible" :title="`需求 · ${detail?.demandNo || ''}`" width="1000px">
      <template v-if="detail">
        <p>
          {{ InkDemandNatureEnum.getLabel(detail.nature) }} ·
          {{ InkDemandStatusEnum.getLabel(detail.status) }} {{ detail.closeReason }}
        </p>
        <el-table :data="detail.lines">
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="allocation-detail">
                <el-table
                  v-if="row.allocations?.length"
                  :data="row.allocations"
                  size="small"
                  border
                >
                  <el-table-column label="调配单/罐" min-width="150">
                    <template #default="{ row: allocation }">
                      {{ allocation.batchNo || '-' }} · {{ allocation.tankNo || '-' }}
                    </template>
                  </el-table-column>
                  <el-table-column prop="grams" label="分配(g)" width="110" />
                  <el-table-column label="状态" width="100">
                    <template #default="{ row: allocation }">
                      <el-tag v-bind="InkAllocationStatusEnum.getTagProps(allocation.status)">
                        {{ InkAllocationStatusEnum.getLabel(allocation.status) }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="领用流水" width="110">
                    <template #default="{ row: allocation }">{{
                      allocation.ledgerId || '-'
                    }}</template>
                  </el-table-column>
                  <el-table-column label="过账时间" width="180">
                    <template #default="{ row: allocation }">{{
                      allocation.postedTime || '-'
                    }}</template>
                  </el-table-column>
                  <el-table-column label="红冲" width="80">
                    <template #default="{ row: allocation }">
                      <el-tag v-if="allocation.reversed" type="danger" size="small">已红冲</el-tag>
                      <span v-else>-</span>
                    </template>
                  </el-table-column>
                </el-table>
                <span v-else class="allocation-empty">暂无调配/领用分配</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="colorNo" label="色号" />
          <el-table-column prop="demandGrams" label="需求(g)" />
          <template v-if="detail.nature === InkDemandNatureEnum.CONSUME.value">
            <el-table-column prop="effectivePlannedGrams" label="调配计划(g)" />
            <el-table-column prop="effectiveReservedGrams" label="库存预占(g)" />
            <el-table-column prop="effectivePostedGrams" label="实际领用(g)" />
            <el-table-column prop="effectiveCoveredGrams" label="有效覆盖(g)" />
            <el-table-column prop="uncoveredGrams" label="剩余未覆盖(g)" />
            <el-table-column label="覆盖状态">
              <template #default="{ row }">
                <el-tag
                  v-bind="
                    InkCoverageStatusEnum.getTagProps(
                      row.coverageStatus || InkCoverageStatusEnum.NONE.value
                    )
                  "
                  >{{
                    InkCoverageStatusEnum.getLabel(
                      row.coverageStatus || InkCoverageStatusEnum.NONE.value
                    )
                  }}</el-tag
                >
              </template>
            </el-table-column>
            <el-table-column prop="availableGrams" label="账本可用(g)" />
            <el-table-column prop="gapGrams" label="账本缺口(g)" />
          </template>
          <el-table-column v-else prop="receivedGrams" label="关联入库(g)" />
        </el-table>
      </template>
    </AppDialog>
    <AppDialog
      v-model="operating"
      :title="
        operation === 'reserve'
          ? '库存分配（预占现有罐）'
          : operation === 'receive'
            ? '关联备货入库'
            : '关联实际领用流水'
      "
      width="1000px"
      :close-on-click-modal="false"
    >
      <p>
        色号：{{ activeLine?.colorNo }}。{{
          operation === 'consume'
            ? '先在工单齐套登记用墨，再选择对应OUT流水；关联不会再次扣量，有效领用计入开工覆盖。'
            : operation === 'reserve'
              ? '按账本下钻罐，预占现有罐；下方列出其他需求的预占，有效预占计入开工覆盖但不扣账。'
              : '按账本下钻罐；下方列出其他需求的预占。'
        }}
      </p>
      <el-table v-loading="batchLoading" :data="batches">
        <el-table-column prop="batchNo" label="批次" /><el-table-column
          prop="tankNo"
          label="位置"
        /><el-table-column prop="balanceGrams" label="账本结存(g)" /><el-table-column
          prop="reservedGrams"
          label="已预占(g)"
        /><el-table-column prop="freeGrams" label="未预占(g)" />
        <el-table-column label="占用需求" min-width="180"
          ><template #default="{ row }">{{
            row.reservations
              .map((item: InkReservation) => `${item.demandNo}: ${item.grams}g`)
              .join('；')
          }}</template></el-table-column
        >
        <el-table-column label="选择" width="90"
          ><template #default="{ row }"
            ><el-button
              link
              :disabled="
                busy ||
                (operation === 'reserve' &&
                  (row.status !== InkBatchStatusEnum.AVAILABLE.value || row.freeGrams <= 0))
              "
              @click="chooseBatch(row)"
              >{{ operation === 'consume' ? '查流水' : '选择' }}</el-button
            ></template
          ></el-table-column
        >
      </el-table>
      <el-table v-if="operation === 'consume'" v-loading="flowLoading" :data="flows"
        ><el-table-column prop="ledgerId" label="流水ID" /><el-table-column
          prop="grams"
          label="实际领用(g)"
        /><el-table-column prop="orderId" label="工单ID" /><el-table-column
          prop="occurredAt"
          label="领用时间"
        /><el-table-column label="选择"
          ><template #default="{ row }"
            ><el-button link @click="selectedLedger = row.ledgerId">{{
              selectedLedger === row.ledgerId ? '已选择' : '选择'
            }}</el-button></template
          ></el-table-column
        ></el-table
      >
      <el-pagination
        v-if="operation === 'consume' && selectedBatch"
        v-model:current-page="flowPage"
        :page-size="20"
        :total="flowTotal"
        layout="total, prev, next"
        @current-change="loadFlows"
      />
      <el-form inline
        ><el-form-item label="已选罐">{{ selectedBatch?.batchNo || '未选择' }}</el-form-item
        ><el-form-item v-if="operation === 'consume'" label="领用流水">{{
          selectedLedger || '未选择'
        }}</el-form-item
        ><el-form-item label="本次量(g)"
          ><el-input-number
            v-model="operationGrams"
            :min="0.001"
            :precision="3"
            :controls="false" /></el-form-item
      ></el-form>
      <template #footer
        ><el-button :disabled="busy" @click="operating = false">取消</el-button
        ><el-button type="primary" :loading="busy" @click="submitOperation"
          >{{
            operation === 'reserve'
              ? '确认库存分配'
              : operation === 'consume'
                ? '确认关联领用流水'
                : '确认关联入库'
          }}</el-button
        ></template
      >
    </AppDialog>
    <DemandLinePicker v-model="mixVisible" :color-no="mixColorNo" @confirm="startMix" />
  </div>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { hasPermi } from '@/directives'
import { newRequestId } from '@/utils/requestId'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import EnumSelect from '@/components/EnumSelect.vue'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import DemandLinePicker from '@/components/printing/DemandLinePicker.vue'
import ProductionOrderSelector from '@/components/Selector/ProductionOrderSelector.vue'
import {
  inkDemandApi,
  type InkDemand,
  type InkDemandLine,
  type InkDemandCreate,
  type InkGap,
  type InkReservation,
  type DemandBatch,
  type DemandLineSelection,
} from '@/api/engineering/inkDemand'
import { inkLedgerApi, type InkLedgerRow } from '@/api/engineering/inkLedger'
import {
  InkDemandSourceEnum,
  InkDemandNatureEnum,
  InkDemandStatusEnum,
  InkCoverageStatusEnum,
  InkAllocationStatusEnum,
} from '@/enums/product/inkDemand'
import { InkBatchStatusEnum } from '@/enums/product/inkBatch'
import { InkLedgerTypeEnum } from '@/enums/product/inkLedger'
import type { ProductionOrderVO } from '@/types/production/order'
defineOptions({ name: 'InkDemand' })
const route = useRoute()
const router = useRouter()
const key = () => `demand-${newRequestId()}`
const tab = ref('list'),
  keyword = ref(''),
  page = ref(1),
  total = ref(0),
  loading = ref(false),
  error = ref(''),
  busy = ref(false)
const rows = ref<InkDemand[]>([]),
  gaps = ref<InkGap[]>([]),
  reservations = ref<InkReservation[]>([])
const workOrderEntryOrderId = ref<number>()
let handoffGeneration = 0
const creating = ref(false),
  colorsLoading = ref(false),
  loadedOrderId = ref<number>()
const empty = (): InkDemandCreate => ({
  sourceType: InkDemandSourceEnum.MANUAL.value,
  nature: InkDemandNatureEnum.CONSUME.value,
  sourceNo: '',
  requestId: key(),
  remark: '',
  lines: [{ colorNo: '', grams: 0 }],
})
const form = reactive(empty()),
  isOrder = computed(() => form.sourceType === InkDemandSourceEnum.PRODUCTION_ORDER.value)
const detailVisible = ref(false),
  detail = ref<InkDemand>(),
  operating = ref(false),
  operation = ref<'reserve' | 'consume' | 'receive'>('reserve'),
  activeLine = ref<InkDemandLine>()
const batches = ref<DemandBatch[]>([]),
  batchLoading = ref(false),
  selectedBatch = ref<DemandBatch>(),
  selectedLedger = ref<number>(),
  operationGrams = ref(0),
  operationKey = ref('')
const flows = ref<InkLedgerRow[]>([]),
  flowLoading = ref(false),
  flowPage = ref(1),
  flowTotal = ref(0)
const mixVisible = ref(false),
  mixColorNo = ref('')
function openMix(colorNo = '') {
  if (busy.value) return
  mixColorNo.value = colorNo
  mixVisible.value = true
}
/** 共用选择器只输出同色号的一批需求行；跳转参数与 009 一致，调配页保存仍走 mixCreate。 */
async function startMix(selection: DemandLineSelection) {
  if (!selection.lineIds.length) return
  await router.push({
    path: '/ink/ink-batch',
    query: {
      create: '1',
      colorNo: selection.colorNo,
      suggestedGrams: String(selection.suggestedGrams),
      mixRequestId: key(),
      demandLineIds: selection.lineIds.join(','),
    },
  })
}
let generation = 0,
  colorGeneration = 0,
  operationGeneration = 0,
  flowGeneration = 0,
  detailGeneration = 0
async function load() {
  const current = ++generation
  loading.value = true
  error.value = ''
  try {
    const [list, gap, held] = await Promise.all([
      inkDemandApi.list({
        keyword: keyword.value.trim() || undefined,
        pageNum: page.value,
        pageSize: 20,
      }),
      inkDemandApi.gaps(),
      inkDemandApi.reservations(),
    ])
    if (current === generation) {
      rows.value = list.data?.records || []
      total.value = list.data?.total || 0
      gaps.value = gap.data || []
      reservations.value = held.data || []
    }
  } catch (e: any) {
    if (current === generation) error.value = e?.message || '需求加载失败'
  } finally {
    if (current === generation) loading.value = false
  }
}
function search() {
  page.value = 1
  void load()
}
function openCreate() {
  if (busy.value) return
  colorGeneration++
  workOrderEntryOrderId.value = undefined
  Object.assign(form, empty())
  loadedOrderId.value = undefined
  creating.value = true
}
function sourceChanged() {
  colorGeneration++
  loadedOrderId.value = undefined
  colorsLoading.value = false
  form.sourceId = undefined
  form.sourceNo = ''
  form.lines = isOrder.value ? [] : [{ colorNo: '', grams: 0 }]
}
function invalidateColors() {
  colorGeneration++
  loadedOrderId.value = undefined
  form.lines = []
  colorsLoading.value = false
}
function onOrderSelected(order: ProductionOrderVO | null) {
  if (!order) {
    invalidateColors()
    return
  }
  form.sourceId = Number(order.orderId)
  invalidateColors()
  void loadColors()
}
async function loadColors() {
  if (!form.sourceId || !isOrder.value) return ElMessage.warning('请先选择生产工单')
  const id = form.sourceId,
    current = ++colorGeneration
  form.lines = []
  loadedOrderId.value = undefined
  colorsLoading.value = true
  try {
    const result = await inkDemandApi.orderColors(id)
    if (current === colorGeneration && isOrder.value && form.sourceId === id) {
      form.lines = (result.data || []).map((colorNo) => ({ colorNo, grams: 0 }))
      loadedOrderId.value = id
    }
  } catch (e: any) {
    if (current === colorGeneration) ElMessage.error(e?.message || '冻结色号读取失败')
  } finally {
    if (current === colorGeneration) colorsLoading.value = false
  }
}
async function create() {
  if (busy.value || colorsLoading.value) return
  if (isOrder.value && loadedOrderId.value !== form.sourceId)
    return ElMessage.warning('请重新读取该工单冻结色号')
  if (
    !form.lines.length ||
    form.lines.some((row) => !row.colorNo || !Number.isFinite(row.grams) || row.grams <= 0)
  )
    return ElMessage.warning('请填写每行色号和需求克数')
  busy.value = true
  try {
    const input = { ...form, lines: form.lines.map((row) => ({ ...row })) }
    if (workOrderEntryOrderId.value != null) {
      const response = await inkDemandApi.createForOrder(workOrderEntryOrderId.value, input)
      if (!response.data?.demand) throw new Error('需求结果未返回，请重试核对原单')
      creating.value = false
      ElMessage.success(response.data.reused ? '该工单已有未关闭需求，已复用原单' : '工单油墨需求已创建')
      await load()
      await show(response.data.demand)
    } else {
      await inkDemandApi.create(input)
      creating.value = false
      ElMessage.success('需求已创建')
      await load()
    }
  } catch (e: any) {
    ElMessage.error(e?.message || '创建失败')
  } finally {
    busy.value = false
  }
}
async function show(row: InkDemand) {
  const current = ++detailGeneration
  detail.value = undefined
  detailVisible.value = true
  try {
    const result = await inkDemandApi.detail(row.demandId)
    if (current === detailGeneration) detail.value = result.data || undefined
  } catch (e: any) {
    if (current === detailGeneration) ElMessage.error(e?.message || '需求详情读取失败')
  }
}
async function close(row: InkDemand) {
  if (busy.value) return
  busy.value = true
  try {
    const result = await ElMessageBox.prompt(`关闭 ${row.demandNo} 并释放全部预占`, '关闭需求', {
      inputPattern: /\S/,
      inputErrorMessage: '请填写关闭原因',
    })
    await inkDemandApi.close(row.demandId, result.value.trim())
    await load()
    if (detail.value?.demandId === row.demandId) await show(row)
  } catch (e: any) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e?.message || '关闭失败')
  } finally {
    busy.value = false
  }
}
async function openOperation(line: InkDemandLine, mode: 'reserve' | 'consume' | 'receive') {
  if (busy.value) return
  const current = ++operationGeneration
  flowGeneration++
  operation.value = mode
  activeLine.value = line
  batches.value = []
  flows.value = []
  selectedBatch.value = undefined
  selectedLedger.value = undefined
  operationGrams.value = line.remainingGrams
  operationKey.value = key()
  operating.value = true
  batchLoading.value = true
  try {
    const result = await inkDemandApi.batches(line.lineId)
    if (current === operationGeneration) batches.value = result.data || []
  } catch (e: any) {
    if (current === operationGeneration) ElMessage.error(e?.message || '油墨罐读取失败')
  } finally {
    if (current === operationGeneration) batchLoading.value = false
  }
}
async function chooseBatch(batch: DemandBatch) {
  selectedBatch.value = batch
  selectedLedger.value = undefined
  flows.value = []
  flowPage.value = 1
  if (operation.value === 'consume') await loadFlows()
}
async function loadFlows() {
  if (!selectedBatch.value) return
  const current = ++flowGeneration
  flowLoading.value = true
  try {
    const result = await inkLedgerApi.list({
      batchId: selectedBatch.value.batchId,
      pageNum: flowPage.value,
      pageSize: 20,
    })
    if (current === flowGeneration) {
      flows.value = (result.data?.records || []).filter(
        (row) => row.transactionType === InkLedgerTypeEnum.OUT.value
      )
      flowTotal.value = result.data?.total || 0
    }
  } catch (e: any) {
    if (current === flowGeneration) ElMessage.error(e?.message || '流水读取失败')
  } finally {
    if (current === flowGeneration) flowLoading.value = false
  }
}
async function submitOperation() {
  if (busy.value || !activeLine.value || !selectedBatch.value) return
  if (!(operationGrams.value > 0)) return ElMessage.warning('请填写本次克数')
  if (operation.value === 'consume' && !selectedLedger.value)
    return ElMessage.warning('请选择实际领用流水')
  busy.value = true
  try {
    const input = {
      batchId: selectedBatch.value.batchId,
      grams: operationGrams.value,
      requestId: operationKey.value,
    }
    if (operation.value === 'reserve') await inkDemandApi.reserve(activeLine.value.lineId, input)
    else
      await inkDemandApi.allocate(activeLine.value.lineId, {
        ...input,
        ledgerId: operation.value === 'consume' ? selectedLedger.value : undefined,
      })
    operating.value = false
    ElMessage.success('已处理')
    await load()
    if (detail.value) await show(detail.value)
  } catch (e: any) {
    ElMessage.error(e?.message || '处理失败，请刷新罐信息')
  } finally {
    busy.value = false
  }
}
async function openOrderHandoff() {
  const current = ++handoffGeneration
  if (busy.value) return
  colorGeneration++
  const id = Number(route.query.orderId)
  if (route.query.create !== '1' || !Number.isSafeInteger(id) || id <= 0) return
  if (!hasPermi('ink:edit')) return ElMessage.warning('没有创建油墨需求权限')
  try {
    const response = await inkDemandApi.orderDemands(id)
    if (current !== handoffGeneration) return
    if (response.data?.length) {
      creating.value = false
      workOrderEntryOrderId.value = undefined
      keyword.value = response.data[0].sourceNo || ''
      ElMessage.info(`该工单已有 ${response.data.length} 张未关闭消耗需求，请沿用原单`)
      await load()
      await show(response.data[0])
      return
    }
  } catch (error: any) {
    if (current === handoffGeneration) ElMessage.error(error?.message || '已有需求检查失败，请重试')
    return
  }
  if (current !== handoffGeneration) return
  openCreate()
  workOrderEntryOrderId.value = id
  form.sourceType = InkDemandSourceEnum.PRODUCTION_ORDER.value
  form.nature = InkDemandNatureEnum.CONSUME.value
  form.sourceId = id
  form.lines = []
  await loadColors()
}
onMounted(() => { void load() })
watch(() => [route.query.create, route.query.orderId], () => { void openOrderHandoff() }, { immediate: true })
onBeforeUnmount(() => {
  handoffGeneration++
  generation++
  colorGeneration++
  operationGeneration++
  flowGeneration++
  detailGeneration++
})
</script>
<style scoped>
.ink-demand-page {
  padding: 20px;
}
.toolbar {
  display: flex;
  gap: 12px;
  margin: 16px 0;
}
.toolbar .el-input {
  width: 320px;
}
.el-pagination {
  margin-top: 16px;
}
.allocation-detail {
  padding: 4px 16px;
}
.demand-lines {
  padding: 4px 16px;
}
.allocation-empty {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
