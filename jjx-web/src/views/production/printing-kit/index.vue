<template>
  <div class="app-container printing-kit">
    <!-- 产品级预检 -->
    <el-card shadow="never" class="card">
      <template #header>
        <div class="card-head">
          <span>产品级预检</span>
          <span class="tip">只做资料预检，不代表工单齐套确认</span>
        </div>
      </template>
      <el-form inline>
        <el-form-item label="产品">
          <div style="width: 300px">
            <ProductSelector v-model="productId" value-type="productId" placeholder="搜索并选择产品" />
          </div>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" :disabled="!productId" @click="runProductPrecheck">
            预检
          </el-button>
        </el-form-item>
      </el-form>
      <template v-if="productKit">
        <el-alert
          :type="productKit.ok ? 'success' : 'warning'"
          :closable="false"
          :title="productKit.verified === false ? productKit.verificationMessage || '网版需求未核验' : productKit.inkVerified === false ? productKit.inkMessage || '油墨需求未核验' : productKit.ok ? '印刷资料预检齐全' : `印刷资料尚未齐全，共 ${productKit.gaps?.length || 0} 项缺口`"
        />
        <el-alert v-if="productKit.inkVerified === false" :title="productKit.inkMessage || '油墨需求未核验'" type="warning" :closable="false" />
        <el-alert v-for="warning in productKit.warnings || []" :key="warning" :title="warning" type="warning" :closable="false" />
        <el-table :data="productKit.items || []" size="small" border style="margin-top: 10px">
          <el-table-column label="资源编号/色号" width="160"><template #default="{ row }">{{ row.resourceCode || row.artworkNo }}</template></el-table-column>
          <el-table-column label="名称" min-width="160" show-overflow-tooltip><template #default="{ row }">{{ row.resourceName || row.artworkName }}</template></el-table-column>
          <el-table-column label="生效版本" prop="versionNo" width="110" align="center" />
          <el-table-column label="需要" prop="need" width="80" align="center" />
          <el-table-column label="可用" width="100" align="center"><template #default="{ row }">{{ row.available }} {{ row.resourceType === InkKitResourceTypeEnum.INK.value ? '罐' : '张' }}</template></el-table-column>
          <el-table-column label="缺口" width="80" align="center">
            <template #default="{ row }">
              <el-tag :type="row.gap ? 'danger' : 'success'" size="small">
                {{ row.gap ? row.gap : '齐' }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-card>

    <!-- 工单齐套 -->
    <el-card shadow="never" class="card">
      <template #header>
        <div class="card-head">
          <span>工单齐套</span>
          <span class="tip">按工单绑定的规范快照逐工序核对；物料沿用现有缺料预检</span>
        </div>
      </template>
      <el-form inline>
        <el-form-item label="工单ID">
          <el-input-number v-model="orderId" :min="1" :controls="false" style="width: 160px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" :disabled="!orderId" @click="loadOrder">核对</el-button>
          <el-button :disabled="!orderId" :loading="rechecking" @click="recheckOrder">复查并更新台账</el-button>
          <el-button v-hasPermi="['ink:edit']" :disabled="!orderId" @click="openInkDemand">发起油墨需求</el-button>
        </el-form-item>
      </el-form>
      <template v-if="orderKit">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="工单">{{ orderKit.orderNo || orderKit.orderId }}</el-descriptions-item>
          <el-descriptions-item label="产品">{{ orderKit.productId || '-' }}</el-descriptions-item>
          <el-descriptions-item label="结论">
            <el-tag :type="orderKit.ok ? 'success' : 'warning'" size="small">
              {{ orderKit.verified === false || orderKit.inkVerified === false ? '未核验' : orderKit.ok ? '印刷资料齐套' : '缺口 ' + (orderKit.gaps?.length || 0) + ' 项' }}
            </el-tag>
          </el-descriptions-item>
        </el-descriptions>
        <el-alert v-if="orderKit.verified === false" :title="orderKit.verificationMessage || '网版需求未核验'" type="warning" :closable="false" />
        <el-alert v-if="orderKit.inkMessage" :title="orderKit.inkMessage" type="warning" :closable="false" />
        <el-alert v-for="warning in orderKit.warnings || []" :key="warning" :title="warning" type="warning" :closable="false" />
        <el-alert v-if="orderKit.materialsWarning" :title="orderKit.materialsWarning" type="warning" :closable="false" />
        <el-table :data="orderKit.checks || []" size="small" border style="margin-top: 10px">
          <el-table-column label="工序" min-width="180"><template #default="{ row }"><div v-for="(reference, i) in row.processRefs || [{ routingItemId: row.routingItemId, processName: row.processName }]" :key="i">{{ reference.processName }}<small v-if="reference.routingItemId">（{{ reference.routingItemId }}）</small></div></template></el-table-column>
          <el-table-column label="资源编号/色号" prop="resourceCode" width="160" />
          <el-table-column label="资源" prop="resourceName" width="150" />
          <el-table-column label="需要" prop="need" width="90" align="center" />
          <el-table-column label="可用" prop="available" width="80" align="center" />
          <el-table-column label="冻结版本" width="100" align="center"><template #default="{ row }">{{ row.filmVersionNo ? `V${row.filmVersionNo}` : row.versionSource === 'LEGACY_BINDING' ? '历史绑定' : '-' }}</template></el-table-column>
          <el-table-column label="匹配网版" min-width="170" show-overflow-tooltip>
            <template #default="{ row }">
              <template v-if="row.resourceType === 'SCREEN_PLATE'">
                <span v-if="row.plateNo">{{ row.plateNo }}<small v-if="row.selection === 'RULE'">（多候选采用）</small></span>
                <span v-else class="tip">{{ row.reason || '无可用网版' }}</span>
              </template>
              <span v-else class="tip">-</span>
            </template>
          </el-table-column>
          <el-table-column label="缺口" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="row.gap ? 'danger' : 'success'" size="small">
                {{ row.gap ? row.gap + ' ' + (row.unit || '项') : '齐' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="油墨罐" width="170" align="center">
            <template #default="{ row }">
              <template v-if="row.resourceType === InkKitResourceTypeEnum.INK.value">
                <el-button link type="primary" size="small" @click="openCans(row)">可用罐</el-button>
                <el-button link type="success" size="small" :disabled="!row.available" @click="openUsage(row)">记用墨</el-button>
              </template>
              <span v-else class="tip">-</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-card>

    <!-- 工单用墨记录 -->
    <el-card shadow="never" class="card">
      <template #header>
        <div class="card-head">
          <span>工单用墨记录</span>
          <span class="tip">{{ usageOrderNo ? `工单 ${usageOrderNo} · 合计 ${usageTotal} g` : '先在上方核对工单' }}</span>
        </div>
      </template>
      <el-table :data="usages" v-loading="usageLoading" size="small" border>
        <el-table-column label="产品" min-width="150" show-overflow-tooltip><template #default="{ row }">{{ row.productName || '-' }}</template></el-table-column>
        <el-table-column label="机种" width="120"><template #default="{ row }">{{ row.machineType || '-' }}</template></el-table-column>
        <el-table-column label="罐号" prop="tankNo" width="160" />
        <el-table-column label="色号" prop="colorNo" width="130" />
        <el-table-column label="用量(g)" prop="grams" width="110" align="right" />
        <el-table-column label="登记人" prop="usedBy" width="110" />
        <el-table-column label="时间" prop="usedAt" width="180" />
        <el-table-column label="备注" prop="remark" min-width="160" show-overflow-tooltip />
      </el-table>
      <el-button style="margin-top: 8px" :disabled="!usages.length" @click="printVisible = true">打印用墨清单</el-button>
    </el-card>

    <!-- 缺口台账 -->
    <el-card shadow="never" class="card">
      <template #header>
        <div class="card-head">
          <span>缺口台账</span>
          <el-radio-group v-model="statusFilter" size="small" @change="loadShortages">
            <el-radio-button :value="PrintKitShortageStatusEnum.OPEN.value">待处理</el-radio-button>
            <el-radio-button :value="PrintKitShortageStatusEnum.CLOSED.value">已关闭</el-radio-button>
            <el-radio-button :value="undefined">全部</el-radio-button>
          </el-radio-group>
        </div>
      </template>
      <el-table :data="shortages" v-loading="loading" size="small" border>
        <el-table-column label="工单" prop="orderNo" width="150" />
        <el-table-column label="工序" min-width="180"><template #default="{ row }"><div v-for="(reference, i) in row.processRefs || [{ routingItemId: row.routingItemId, processName: row.processName }]" :key="i">{{ reference.processName }}<small v-if="reference.routingItemId">（{{ reference.routingItemId }}）</small></div></template></el-table-column>
        <el-table-column label="资源/色号" min-width="170">
          <template #default="{ row }">{{ row.resourceCode }} {{ row.resourceName }}</template>
        </el-table-column>
        <el-table-column label="需要" prop="needQty" width="70" align="center" />
        <el-table-column label="可用" prop="availableQty" width="70" align="center" />
        <el-table-column label="缺口" prop="gapQty" width="70" align="center" />
        <el-table-column label="首次发现" prop="firstFoundAt" width="160" />
        <el-table-column label="最近复查" prop="lastCheckAt" width="160" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="PrintKitShortageStatusEnum.getTagProps(row.status).type" size="small">
              {{ PrintKitShortageStatusEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="170" align="center">
          <template #default="{ row }">
            <el-button
              v-if="row.status === PrintKitShortageStatusEnum.OPEN.value"
              link
              type="primary"
              size="small"
              @click="goMakePlate(row)"
            >
              {{ row.resourceType === InkKitResourceTypeEnum.INK.value ? '去调墨' : '去制版' }}
            </el-button>
            <el-button
              v-if="row.status === PrintKitShortageStatusEnum.OPEN.value"
              link
              type="danger"
              size="small"
              @click="closeShortage(row)"
            >
              关闭
            </el-button>
            <span v-else class="tip">{{ row.closedReason || '-' }}</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="cansVisible" :title="`色号 ${cansColor} 的可用罐`" width="640px" append-to-body>
      <el-table :data="cans" v-loading="cansLoading" size="small" border>
        <el-table-column label="罐号" prop="tankNo" width="160" />
        <el-table-column label="机种"><template #default="{ row }">{{ row.machineType || '-' }}</template></el-table-column>
        <el-table-column label="剩余(g)" prop="remainingGrams" width="110" align="right" />
      </el-table>
    </el-dialog>

    <el-dialog v-model="usageVisible" title="登记用墨" width="640px" append-to-body>
      <el-form label-width="90px">
        <el-form-item label="工单">{{ orderKit?.orderNo || orderId }}</el-form-item>
        <el-form-item label="色号">{{ usageColor }}</el-form-item>
        <el-form-item label="油墨罐" required>
          <el-select v-model="usageBatchId" style="width: 100%" placeholder="选择可用罐" :loading="cansLoading">
            <el-option v-for="can in cans" :key="can.batchId" :value="can.batchId" :label="`${can.tankNo} · ${can.machineType || '未填机种'} · 剩余 ${can.remainingGrams}g`" />
          </el-select>
        </el-form-item>
        <el-form-item label="用量(g)" required>
          <el-input-number v-model="usageGrams" :min="0.001" :precision="3" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="usageRemark" maxlength="300" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="usageVisible = false">取消</el-button>
        <el-button type="primary" :loading="usageSaving" @click="saveUsage">确认登记</el-button>
      </template>
    </el-dialog>

    <PrintDialog v-model="printVisible" title="工单用墨清单">
      <template #content>
        <div class="usage-print">
          <h3>工单用墨清单</h3>
          <p>工单：{{ usageOrderNo || orderId }}</p>
          <table>
            <thead><tr><th>产品</th><th>机种</th><th>罐号</th><th>色号</th><th>用量(g)</th><th>登记人</th><th>时间</th><th>备注</th></tr></thead>
            <tbody><tr v-for="row in usages" :key="row.usageId"><td>{{ row.productName || '-' }}</td><td>{{ row.machineType || '-' }}</td><td>{{ row.tankNo }}</td><td>{{ row.colorNo }}</td><td>{{ row.grams }}</td><td>{{ row.usedBy }}</td><td>{{ row.usedAt }}</td><td>{{ row.remark || '' }}</td></tr></tbody>
          </table>
          <p>合计：{{ usageTotal }} g</p>
        </div>
      </template>
    </PrintDialog>
  </div>
</template>

<script setup lang="ts">
/** 印刷多资源齐套（dev-20261126-002）。 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { PrintKitShortageStatusEnum } from '@/enums/engineering/resource'
import { InkKitResourceTypeEnum, InkSourceTypeEnum } from '@/enums/product/inkBatch'
import ProductSelector from '@/components/Selector/ProductSelector.vue'
import {
  printingKitApi,
  type KitResult,
  type KitShortage,
} from '@/api/production/printingKit'
import { inkBatchApi, type InkBatch } from '@/api/engineering/inkBatch'
import { inkUsageApi, type InkUsage } from '@/api/engineering/inkUsage'
import PrintDialog from '@/components/PrintDialog/index.vue'
import { filmCenterStore } from '@/views/film-center/mock'

defineOptions({ name: 'PrintingKit' })

const router = useRouter()
const productId = ref<number | null>(null)
const productKit = ref<KitResult | null>(null)
const orderId = ref<number>()
function openInkDemand() {
  if (orderId.value) void router.push({ path: '/ink/demand', query: { create: '1', orderId: String(orderId.value) } })
}
const orderKit = ref<KitResult | null>(null)
const shortages = ref<KitShortage[]>([])
const statusFilter = ref<number | undefined>(PrintKitShortageStatusEnum.OPEN.value)
const loading = ref(false)
const rechecking = ref(false)

/** 工单用墨读模型：后端 byOrder 已补工单产品与机种（单表 IN 组装）。 */
type InkUsageRow = InkUsage & { productId?: number | null; productName?: string | null; machineType?: string | null }
const usages = ref<InkUsageRow[]>([])
const usageLoading = ref(false)
const usageOrderNo = ref('')
const usageTotal = computed(() => usages.value.reduce((sum, row) => sum + Number(row.grams || 0), 0).toFixed(3))
const cans = ref<InkBatch[]>([])
const cansLoading = ref(false)
const cansVisible = ref(false)
const cansColor = ref('')
const usageVisible = ref(false)
const usageColor = ref('')
const usageBatchId = ref<number>()
const usageGrams = ref(1)
const usageRemark = ref('')
const usageSaving = ref(false)
const printVisible = ref(false)
let usageRequestId = ''

function newUsageRequestId() {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `ink-usage-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

async function loadAvailableCans(colorNo: string) {
  const res: any = await inkBatchApi.list({ colorNo, available: true, pageNum: 1, pageSize: 50 })
  return (res?.data?.records || []) as InkBatch[]
}

async function openCans(row: any) {
  cansColor.value = row.resourceCode || ''
  cans.value = []
  cansVisible.value = true
  cansLoading.value = true
  try {
    cans.value = await loadAvailableCans(cansColor.value)
  } catch {
    cans.value = []
  } finally {
    cansLoading.value = false
  }
}

async function openUsage(row: any) {
  usageColor.value = row.resourceCode || ''
  usageBatchId.value = undefined
  usageGrams.value = 1
  usageRemark.value = ''
  usageRequestId = newUsageRequestId()
  usageVisible.value = true
  cansLoading.value = true
  try {
    cans.value = await loadAvailableCans(usageColor.value)
  } catch {
    cans.value = []
  } finally {
    cansLoading.value = false
  }
}

async function saveUsage() {
  const targetOrderId = orderKit.value?.orderId || orderId.value
  if (!targetOrderId) return ElMessage.warning('请先核对工单')
  if (!usageBatchId.value) return ElMessage.warning('请选择油墨罐')
  if (!usageGrams.value || usageGrams.value <= 0) return ElMessage.warning('请填写用量')
  usageSaving.value = true
  try {
    const res: any = await inkUsageApi.record({
      requestId: usageRequestId,
      orderId: Number(targetOrderId),
      batchId: usageBatchId.value,
      grams: usageGrams.value,
      remark: usageRemark.value.trim() || undefined,
    })
    // 009：服务端同事务回填工单需求；有回填量时提示，否则保持原提示。
    const backfilled = Number(res?.data?.demandBackfill?.backfilledGrams || 0)
    ElMessage.success(
      backfilled > 0
        ? `用墨已登记，需求已回填 ${backfilled.toFixed(3)} g`
        : '用墨已登记，罐剩余量已扣减'
    )
    usageVisible.value = false
    await loadUsages()
    await loadOrder()
  } catch {
    /* 拦截器已提示 */
  } finally {
    usageSaving.value = false
  }
}

async function loadUsages() {
  const targetOrderId = orderKit.value?.orderId || orderId.value
  usageOrderNo.value = orderKit.value?.orderNo || ''
  if (!targetOrderId) {
    usages.value = []
    return
  }
  usageLoading.value = true
  try {
    const res: any = await inkUsageApi.list(Number(targetOrderId))
    usages.value = res?.data || []
  } catch {
    usages.value = []
  } finally {
    usageLoading.value = false
  }
}

async function runProductPrecheck() {
  if (!productId.value) return
  try {
    const res: any = await printingKitApi.productPrecheck(productId.value)
    productKit.value = res?.data || null
  } catch {
    productKit.value = null
  }
}

async function loadOrder() {
  if (!orderId.value) return
  try {
    const res: any = await printingKitApi.orderKit(orderId.value)
    orderKit.value = res?.data || null
    await loadUsages()
  } catch {
    orderKit.value = null
  }
}

async function recheckOrder() {
  if (!orderId.value) return
  rechecking.value = true
  try {
    const res: any = await printingKitApi.recheck(orderId.value)
    orderKit.value = res?.data || null
    ElMessage.success('复查完成，台账已同步')
    await loadShortages()
  } catch {
    /* 拦截器已提示 */
  } finally {
    rechecking.value = false
  }
}

async function loadShortages() {
  loading.value = true
  try {
    const res: any = await printingKitApi.shortages({ status: statusFilter.value })
    shortages.value = res?.data || []
  } catch {
    shortages.value = []
  } finally {
    loading.value = false
  }
}

async function closeShortage(row: KitShortage) {
  let reason = ''
  try {
    const { value } = await ElMessageBox.prompt('请填写关闭原因', '关闭缺口', {
      inputPlaceholder: '例如：已用同版本备用版替代',
      inputValidator: (v: string) => (v && v.trim() ? true : '原因不能为空'),
    })
    reason = value.trim()
  } catch {
    return
  }
  try {
    await printingKitApi.close(row.id, reason)
    ElMessage.success('已关闭')
    await loadShortages()
  } catch {
    /* 拦截器已提示 */
  }
}

function goMakePlate(row: KitShortage) {
  if (row.resourceType === InkKitResourceTypeEnum.INK.value) {
    router.push({
      path: '/ink/ink-batch',
      query: {
        create: '1',
        colorNo: row.resourceCode || undefined,
        productId: row.productId || undefined,
        sourceType: InkSourceTypeEnum.PRODUCTION_ORDER.value,
        sourceId: row.orderId || undefined,
        sourceNo: row.orderNo || undefined,
        sourceProcess: row.processName || undefined,
      },
    })
    return
  }
  if (!/^(SCREEN_PLATE|FILM_COPY):STYLE:\d+$/.test(row.resourceKey || '')) {
    // 旧印刷模型的图案版本缺口已随模型退役（任务码 dev-20261204-005）。
    ElMessage.warning('该缺口来自旧印刷模型（图案版本），已退役；请在工艺路线印刷工序按样式重新绑定网版')
    return
  }
  // 制版/晒版已归菲林中心「网版」（任务码 dev-20261208-164）：带上档案号预选可用底片。
  filmCenterStore.ui.focusFilmNo = row.resourceCode || ''
  router.push({ path: '/engineering/plates' })
}

onMounted(() => {
  loadShortages()
})
</script>

<style scoped>
.printing-kit .card { margin-bottom: 16px; }
.card-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.usage-print h3 { margin: 0 0 8px; font-size: 16px; }
.usage-print p { margin: 4px 0; font-size: 12px; }
.usage-print table { width: 100%; border-collapse: collapse; font-size: 12px; }
.usage-print th, .usage-print td { border: 1px solid #999; padding: 4px 6px; text-align: left; }
.tip { color: #909399; font-size: 12px; }
</style>
