<template>
  <div ref="root" class="sample-ink-panel">
    <el-alert
      v-if="!canView"
      type="info"
      :closable="false"
      title="当前账号没有油墨查看权限（ink:view），无法查看打样用墨。"
    />
    <template v-else>
      <div class="panel-bar">
        <span class="panel-hint">
          来源为本单当前轮次印刷工序；罐结存/可用量由账本和全部有效预占计算，同色号多工序共用同一口径，不重复累计。
        </span>
        <el-button size="small" :loading="loading" @click="load()">刷新</el-button>
      </div>
      <el-alert
        v-if="!canOperate"
        type="info"
        :closable="false"
        title="当前样品状态或权限不可登记用墨；历史领用与退回记录只读。"
        class="readonly-alert"
      />

      <el-empty v-if="!loading && !cards.length" description="本单尚无印刷工序" />
      <el-card
        v-for="card in cards"
        :key="card.key"
        class="ink-card"
        :class="{ focused: focusProcessId != null && focusProcessId === card.processId }"
        :data-process-id="card.processId || ''"
        shadow="never"
      >
        <template #header>
          <div class="ink-card-head">
            <strong>{{ card.row.printName || '未命名印刷工序' }}</strong>
            <el-tag v-if="card.color" size="small" effect="plain">{{ card.color }}</el-tag>
            <el-tag v-else type="warning" size="small">未设置色号</el-tag>
            <el-tag v-if="card.demand" size="small" :type="demandTagType(card.demand.status)">
              {{ InkDemandStatusEnum.getLabel(card.demand.status) }}
            </el-tag>
            <span v-else class="muted">未发起油墨需求</span>
            <span class="muted">Round {{ roundNo }}</span>
          </div>
        </template>

        <el-alert
          v-if="!card.processId"
          type="info"
          :closable="false"
          title="请先在方案编制保存印刷工序，再发起油墨需求；无油墨使用不阻断工序执行。"
        />
        <el-alert
          v-else-if="!card.color"
          type="info"
          :closable="false"
          title="该印刷工序未设置色号，不能发起油墨需求；不影响工序执行。"
        />

        <div v-if="canCreateDemand(card)" class="create-row">
          <span>需求量</span>
          <el-input-number
            v-model="createGrams[card.processId]"
            :min="0.001"
            :step="1"
            :precision="3"
            size="small"
            placeholder="人工填写克数"
            :disabled="!canOperate || saving"
          />
          <span class="muted">克，必填</span>
          <el-button
            type="primary"
            size="small"
            :disabled="!canOperate || saving || !(Number(createGrams[card.processId]) > 0)"
            :loading="saving"
            @click="submitCreate(card)"
          >发起油墨需求</el-button>
        </div>

        <template v-if="card.demand && card.line">
          <div class="demand-line">
            <span>{{ card.demand.demandNo }}</span>
            <span>需求 {{ grams(card.line.demandGrams) }}g</span>
            <span>净消耗 {{ grams(card.line.fulfilledGrams) }}g</span>
            <span>剩余 {{ grams(card.line.remainingGrams) }}g</span>
            <span>已退回 {{ grams(card.returnedGrams) }}g</span>
          </div>
          <div class="line-ops">
            <el-button v-if="canWriteDemand(card.demand)" size="small" :loading="saving" @click="openTankAction(card, 'reserve')">
              预占罐
            </el-button>
            <el-button v-if="canWriteDemand(card.demand)" size="small" type="primary" :loading="saving" @click="openTankAction(card, 'use')">
              记用墨
            </el-button>
            <el-button v-if="canWriteDemand(card.demand)" size="small" :loading="saving" @click="closeCardDemand(card)">
              关闭需求
            </el-button>
            <el-button size="small" link type="primary" @click="toggleBatches(card)">
              {{ batchExpanded[card.line.lineId] ? '收起罐与占用' : '查看罐与占用' }}
            </el-button>
          </div>

          <div v-if="batchExpanded[card.line.lineId]" class="batch-box" v-loading="batchLoading[card.line.lineId]">
            <el-table :data="batchCache[card.line.lineId] || []" size="small" border>
              <el-table-column prop="tankNo" label="油墨罐" min-width="100" />
              <el-table-column label="罐结存(g)" width="110">
                <template #default="{ row }">{{ grams(row.balanceGrams ?? row.remainingGrams) }}</template>
              </el-table-column>
              <el-table-column label="全部预占(g)" width="120">
                <template #default="{ row }">{{ grams(row.reservedGrams) }}</template>
              </el-table-column>
              <el-table-column label="全局可用(g)" width="120">
                <template #default="{ row }">{{ grams(row.freeGrams) }}</template>
              </el-table-column>
              <el-table-column label="占用明细（全员可见）" min-width="240">
                <template #default="{ row }">
                  <div v-for="reserve in row.reservations || []" :key="reserve.reservationId" class="reserve-row">
                    {{ reserve.demandNo }} · {{ reserve.createBy || '-' }} · {{ grams(reserve.grams) }}g
                  </div>
                  <span v-if="!(row.reservations || []).length" class="muted">无预占</span>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div v-if="card.uses.length || card.returns.length" class="usage-box">
            <div v-for="usage in card.uses" :key="usage.usageId" class="usage-row">
              <span>
                {{ formatTime(usage.usedAt) }} · {{ usage.tankNo }} · 领用 {{ grams(usage.grams) }}g ·
                {{ usage.usedBy || '-' }}
              </span>
              <span v-if="Number(usage.returnedGrams) > 0" class="muted">
                已退回 {{ grams(usage.returnedGrams) }}g
              </span>
              <el-button
                v-if="canOperate && Number(usage.returnableGrams) > 0"
                link
                type="primary"
                size="small"
                :disabled="saving"
                @click="openReturn(usage)"
              >退回</el-button>
            </div>
            <div v-for="ret in card.returns" :key="ret.usageId" class="usage-row muted">
              退回 {{ grams(ret.grams) }}g · {{ formatTime(ret.usedAt) }} · {{ ret.usedBy || '-' }}
            </div>
          </div>
          <span v-if="!card.uses.length" class="muted">尚未登记用墨</span>
        </template>
      </el-card>
    </template>

    <el-dialog
      v-model="actionVisible"
      :title="actionMode === 'reserve' ? '预占油墨罐' : '记用墨'"
      width="min(860px, 96vw)"
      append-to-body
      destroy-on-close
    >
      <div v-if="actionCard" class="dialog-head">
        <strong>{{ actionCard.row.printName || '印刷工序' }} · {{ actionCard.color }}</strong>
        <span class="muted">
          需求 {{ grams(actionCard.line?.demandGrams) }}g，剩余 {{ grams(actionCard.line?.remainingGrams) }}g
        </span>
      </div>
      <el-table
        :data="actionBatches"
        v-loading="actionBatchLoading"
        size="small"
        border
        highlight-current-row
        @current-change="(row: any) => (actionBatchId = row?.batchId ?? undefined)"
      >
        <el-table-column width="44" align="center">
          <template #default="{ row }">
            <el-radio :model-value="actionBatchId" :value="row.batchId" @change="actionBatchId = row.batchId" />
          </template>
        </el-table-column>
        <el-table-column prop="tankNo" label="油墨罐" min-width="100" />
        <el-table-column label="罐结存(g)" width="110">
          <template #default="{ row }">{{ grams(row.balanceGrams ?? row.remainingGrams) }}</template>
        </el-table-column>
        <el-table-column label="全部预占(g)" width="120">
          <template #default="{ row }">{{ grams(row.reservedGrams) }}</template>
        </el-table-column>
        <el-table-column label="全局可用(g)" width="120">
          <template #default="{ row }">{{ grams(row.freeGrams) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">{{ row.status || '-' }}</template>
        </el-table-column>
      </el-table>
      <el-form label-width="96px" class="action-form">
        <el-form-item :label="actionMode === 'reserve' ? '预占克数' : '记用克数'">
          <el-input-number v-model="actionGrams" :min="0.001" :step="1" :precision="3" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="actionRemark" maxlength="300" placeholder="可填领用/预占说明" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="actionVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="actionSaving"
          :disabled="!actionBatchId || !(Number(actionGrams) > 0)"
          @click="submitTankAction"
        >确定</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="returnVisible" title="按原记录退回" width="min(520px, 96vw)" append-to-body destroy-on-close>
      <el-alert
        v-if="returnUsageRow"
        :closable="false"
        type="info"
        :title="`原领用 ${grams(returnUsageRow.grams)}g，当前可退 ${grams(returnUsageRow.returnableGrams)}g；退回会新增退回入库流水，原领用保留。`"
      />
      <el-form label-width="90px" class="action-form">
        <el-form-item label="退回克数">
          <el-input-number v-model="returnGrams" :min="0.001" :step="1" :precision="3" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="returnRemark" maxlength="300" placeholder="可填退还未使用油墨说明" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="returnVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!(Number(returnGrams) > 0)" @click="submitReturn">
          确定退回
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, reactive, ref, toRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/store/modules/user'
import { SampleOrderStatusEnum } from '@/enums/sales'
import { InkDemandStatusEnum } from '@/enums/product/inkDemand'
import { inkDemandApi, type DemandBatch, type InkDemandLine } from '@/api/engineering/inkDemand'
import type { InkUsage } from '@/api/engineering/inkUsage'
import { inkColor, useSampleInk } from '../composables/useSampleInk'

interface InkCard {
  key: string
  row: any
  processId: number
  color: string
  demand: any
  line: InkDemandLine | null
  uses: InkUsage[]
  returns: InkUsage[]
  returnedGrams: number
}

const props = defineProps<{
  orderId: number
  roundNo: number
  printList: any[]
  sampleStatus?: number | null
  readonly?: boolean
  focusProcessId?: number | null
}>()

const user = useUserStore()
const root = ref<HTMLElement>()
const canView = computed(() => user.hasPermission('ink:view'))
const canOperate = computed(
  () =>
    canView.value &&
    user.hasPermission('ink:edit') &&
    !props.readonly &&
    (props.sampleStatus == null || props.sampleStatus === SampleOrderStatusEnum.ENGINEERING.value)
)

const {
  loading,
  saving,
  load,
  demandFor,
  useRowsFor,
  returnRowsFor,
  createDemand,
  reserve,
  recordUsage,
  returnUsage,
  closeDemand,
} = useSampleInk({ orderId: toRef(props, 'orderId'), roundNo: toRef(props, 'roundNo') })

const createGrams = reactive<Record<number, number | undefined>>({})
const batchCache = reactive<Record<number, DemandBatch[]>>({})
const batchExpanded = reactive<Record<number, boolean>>({})
const batchLoading = reactive<Record<number, boolean>>({})

const actionVisible = ref(false)
const actionMode = ref<'reserve' | 'use'>('reserve')
const actionCard = ref<InkCard | null>(null)
const actionBatches = ref<DemandBatch[]>([])
const actionBatchLoading = ref(false)
const actionBatchId = ref<number | undefined>(undefined)
const actionGrams = ref<number | undefined>(undefined)
const actionRemark = ref('')
const actionSaving = ref(false)

const returnVisible = ref(false)
const returnUsageRow = ref<InkUsage | null>(null)
const returnGrams = ref<number | undefined>(undefined)
const returnRemark = ref('')

function requirementObject(row: any): Record<string, any> {
  try {
    const value = JSON.parse(row?.printRequirements || '{}')
    return value && typeof value === 'object' && !Array.isArray(value) ? value : {}
  } catch {
    return {}
  }
}

function rowColor(row: any): string {
  const styles = requirementObject(row).styles
  if (Array.isArray(styles) && styles.length === 1 && Object.prototype.hasOwnProperty.call(styles[0], 'inkColor'))
    return inkColor(styles[0].inkColor)
  return inkColor(row?.colorNo)
}

const cards = computed<InkCard[]>(() =>
  (props.printList || []).map((row) => {
    const processId = row?.processId ? Number(row.processId) : 0
    const color = rowColor(row)
    const match = processId && color ? demandFor(processId, color) : null
    const line = match?.line || null
    const uses = line ? useRowsFor(line.lineId) : []
    const returns = line ? returnRowsFor(line.lineId) : []
    return {
      key: String(row?.uid ?? row?.processId ?? row?.printName ?? Math.random()),
      row,
      processId,
      color,
      demand: match?.demand || null,
      line,
      uses,
      returns,
      returnedGrams: uses.reduce((sum, usage) => sum + (Number(usage.returnedGrams) || 0), 0),
    }
  })
)

function grams(value: any): string {
  const number = Number(value)
  if (!Number.isFinite(number)) return '0'
  return String(Math.round(number * 1000) / 1000)
}

function formatTime(value?: string | null): string {
  return String(value || '').replace('T', ' ').slice(0, 16)
}

function demandTagType(status: string): any {
  return InkDemandStatusEnum.getTagProps(status).type || 'info'
}

/** 已关闭需求不再提供预占/领用/关闭写入口；历史领用与退回仍可查看。 */
function canWriteDemand(demand: any): boolean {
  return canOperate.value && demand?.status !== InkDemandStatusEnum.CLOSED.value
}

/** 无需求或原需求已关闭时，可在当前样品轮次重新发起需求；旧关闭需求只读保留。 */
function canCreateDemand(card: InkCard): boolean {
  return (
    canOperate.value &&
    !!card.processId &&
    !!card.color &&
    (!card.demand || card.demand.status === InkDemandStatusEnum.CLOSED.value)
  )
}

function rememberBatches(lineId: number, rows: DemandBatch[]) {
  batchCache[lineId] = rows
}

async function loadBatches(card: InkCard) {
  const lineId = card.line?.lineId
  if (!lineId || batchLoading[lineId]) return
  batchLoading[lineId] = true
  try {
    const response = await inkDemandApi.batches(lineId)
    rememberBatches(lineId, response.data || [])
  } catch (error: any) {
    ElMessage.error(error?.message || '油墨罐读取失败')
  } finally {
    batchLoading[lineId] = false
  }
}

async function toggleBatches(card: InkCard) {
  const lineId = card.line?.lineId
  if (!lineId) return
  batchExpanded[lineId] = !batchExpanded[lineId]
  if (batchExpanded[lineId]) await loadBatches(card)
}

async function submitCreate(card: InkCard) {
  if (!card.processId || !card.color) return
  const created = await createDemand({
    processId: card.processId,
    colorNo: card.color,
    grams: Number(createGrams[card.processId]),
  })
  if (created) {
    createGrams[card.processId] = undefined
    if (card.line?.lineId) {
      delete batchCache[card.line.lineId]
      batchExpanded[card.line.lineId] = false
    }
  }
}

async function openTankAction(card: InkCard, mode: 'reserve' | 'use') {
  const lineId = card.line?.lineId
  if (!lineId || !canOperate.value) return
  actionCard.value = card
  actionMode.value = mode
  actionBatchId.value = undefined
  actionGrams.value = undefined
  actionRemark.value = ''
  actionBatches.value = []
  actionVisible.value = true
  actionBatchLoading.value = true
  try {
    const response = await inkDemandApi.batches(lineId)
    actionBatches.value = response.data || []
    rememberBatches(lineId, actionBatches.value)
  } catch (error: any) {
    ElMessage.error(error?.message || '油墨罐读取失败')
  } finally {
    actionBatchLoading.value = false
  }
}

async function submitTankAction() {
  const card = actionCard.value
  const lineId = card?.line?.lineId
  if (!card || !lineId || !actionBatchId.value || !(Number(actionGrams) > 0)) return
  actionSaving.value = true
  try {
    const ok =
      actionMode.value === 'reserve'
        ? await reserve(lineId, actionBatchId.value, Number(actionGrams))
        : await recordUsage({
            processId: card.processId,
            lineId,
            batchId: actionBatchId.value,
            grams: Number(actionGrams),
            remark: actionRemark.value,
          })
    if (!ok) return
    actionVisible.value = false
    delete batchCache[lineId]
    batchExpanded[lineId] = false
  } finally {
    actionSaving.value = false
  }
}

function openReturn(usage: InkUsage) {
  if (!canOperate.value || !(Number(usage.returnableGrams) > 0)) return
  returnUsageRow.value = usage
  returnGrams.value = undefined
  returnRemark.value = ''
  returnVisible.value = true
}

async function submitReturn() {
  const usage = returnUsageRow.value
  if (!usage || !(Number(returnGrams) > 0)) return
  const ok = await returnUsage(usage.usageId, Number(returnGrams), returnRemark.value)
  if (ok) {
    returnVisible.value = false
    delete batchCache[usage.demandLineId ?? -1]
  }
}

async function closeCardDemand(card: InkCard) {
  const demand = card.demand
  const lineId = card.line?.lineId
  if (!demand || !canOperate.value) return
  try {
    const result = await ElMessageBox.prompt(`关闭 ${demand.demandNo} 并释放未使用预占`, '关闭油墨需求', {
      inputPattern: /\S/,
      inputErrorMessage: '请填写关闭原因',
    })
    const ok = await closeDemand(demand.demandId, String(result.value || '').trim())
    if (ok && lineId) {
      delete batchCache[lineId]
      batchExpanded[lineId] = false
    }
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error?.message || '关闭需求失败')
  }
}

watch(
  () => [props.orderId, props.roundNo, canView.value],
  () => {
    if (canView.value) void load()
  },
  { immediate: true }
)
watch(
  () => props.printList.map((row) => `${row?.processId ?? ''}:${rowColor(row)}`).join('|'),
  () => {
    if (canView.value) void load(true)
  }
)
watch(
  () => [props.focusProcessId, cards.value.length],
  async () => {
    if (!props.focusProcessId) return
    await nextTick()
    const target = root.value?.querySelector(
      `[data-process-id="${props.focusProcessId}"]`
    ) as HTMLElement | null
    target?.scrollIntoView?.({ block: 'nearest', behavior: 'smooth' })
  },
  { immediate: true }
)

defineExpose({ load })
</script>

<style scoped>
.sample-ink-panel {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.panel-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.panel-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.readonly-alert {
  margin-bottom: 2px;
}
.ink-card {
  border-color: var(--el-border-color-lighter);
}
.ink-card.focused {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 1px var(--el-color-primary-light-7);
}
.ink-card-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.create-row,
.line-ops,
.demand-line {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 8px;
}
.dialog-head {
  display: flex;
  gap: 10px;
  align-items: baseline;
  margin-bottom: 10px;
}
.action-form {
  margin-top: 12px;
}
.batch-box {
  margin-top: 10px;
}
.reserve-row {
  font-size: 12px;
  line-height: 1.6;
}
.usage-box {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid var(--el-border-color-lighter);
}
.usage-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  line-height: 1.8;
}
</style>
