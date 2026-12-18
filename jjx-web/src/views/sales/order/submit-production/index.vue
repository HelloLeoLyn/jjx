<template>
  <div class="submit-production-preview">
    <header class="page-heading">
      <div class="heading-main">
        <el-button link @click="router.back()">← 返回</el-button>
        <h1>提交生产</h1>
        <p>独立预览页面：读取真实订单与排产前校验，展示提交生产前的档案与资源信息。</p>
      </div>
      <div class="heading-actions">
        <el-tag type="info" effect="plain">预览模式</el-tag>
        <el-tooltip
          content="第一版仅预览：提交功能尚未接入，不调用提交/生成计划/写库存接口"
          placement="top"
        >
          <span>
            <el-button type="primary" disabled>提交生产</el-button>
          </span>
        </el-tooltip>
      </div>
    </header>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="page-alert"
      title="本页为只读预览：不预占库存、不固定最终生产数量，也不会调用提交、生成计划或写库存接口。"
    />

    <el-alert
      v-if="paramError"
      type="error"
      :closable="false"
      show-icon
      class="page-alert"
      :title="paramError"
    />

    <template v-else>
      <el-alert
        v-if="loading"
        type="info"
        :closable="false"
        show-icon
        class="page-alert"
        title="正在读取订单与排产前校验数据…"
      />
      <el-alert
        v-if="orderError"
        type="error"
        :closable="false"
        show-icon
        class="page-alert"
        :title="orderError"
      />
      <el-alert
        v-if="precheckError"
        type="error"
        :closable="false"
        show-icon
        class="page-alert"
        :title="precheckError"
      />

      <section class="panel">
        <h2 class="panel-title">订单摘要</h2>
        <el-skeleton v-if="loading" :rows="3" animated />
        <template v-else-if="order">
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="订单号">{{ order.orderNo || '-' }}</el-descriptions-item>
            <el-descriptions-item label="客户">{{ order.customerName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="交货日期">{{ fmtDate(order.deliveryDate) }}</el-descriptions-item>
            <el-descriptions-item label="订单总数量">{{ fmtQty(order.totalQuantity) }}</el-descriptions-item>
          </el-descriptions>
          <el-table
            v-if="productRows.length"
            :data="productRows"
            size="small"
            border
            class="product-table"
          >
            <el-table-column prop="productCode" label="产品编码" min-width="120" show-overflow-tooltip />
            <el-table-column prop="productName" label="产品名称" min-width="160" show-overflow-tooltip />
            <el-table-column label="规格" min-width="140" show-overflow-tooltip>
              <template #default="{ row }">{{ row.specification || '-' }}</template>
            </el-table-column>
            <el-table-column label="数量" min-width="90">
              <template #default="{ row }">{{ fmtQty(row.quantity) }}</template>
            </el-table-column>
            <el-table-column label="单位" min-width="80">
              <template #default="{ row }">{{ row.unitDesc || '-' }}</template>
            </el-table-column>
          </el-table>
          <div v-else class="placeholder">订单暂无产品明细。</div>
        </template>
        <div v-else class="placeholder">未读取到订单信息，无法展示订单摘要。</div>
      </section>

      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">档案资料：工程规范</h2>
          <el-button link type="primary" @click="specCheckVisible = true"
            >规范关联项检查</el-button
          >
        </div>
        <el-skeleton v-if="loading" :rows="2" animated />
        <template v-else-if="precheck">
          <div class="status-line">
            <span class="status-label">作业规范版本校验状态</span>
            <el-tag v-if="workSpecCheck" :type="workSpecTagType" size="small">
              {{ workSpecStatusText }}
            </el-tag>
            <el-tag v-else type="info" size="small">未读取</el-tag>
          </div>
          <p v-if="workSpecCheck" class="hint">{{ workSpecCheck.message }}</p>
          <p v-else class="hint">预检结果中未返回 WORK_SPEC_VERSION 校验项，作业规范版本状态未读取。</p>
          <p class="hint">
            说明：BOM、工艺路线属于工程作业规范版本内容；只有作业规范版本未定版/未发布时才阻断提交生产。
          </p>
        </template>
        <div v-else class="placeholder">预检数据未读取，作业规范版本状态未读取。</div>
      </section>

      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">用料提醒</h2>
          <el-button link type="primary" @click="materialCalcVisible = true">用料计算</el-button>
        </div>
        <el-skeleton v-if="loading" :rows="2" animated />
        <template v-else-if="precheck">
          <p class="hint">以下资源校验只做提醒，不阻断提交生产。</p>
          <div v-if="warnings.length" class="check-list">
            <div v-for="item in warnings" :key="item.code" class="check-row">
              <el-tag :type="item.passed ? 'success' : 'warning'" size="small">
                {{ item.passed ? '正常' : '提醒' }}
              </el-tag>
              <span class="check-label">{{ item.label }}</span>
              <span class="check-message">{{ item.message }}</span>
            </div>
          </div>
          <div v-else class="placeholder">预检未返回资源提醒项。</div>
        </template>
        <div v-else class="placeholder">预检数据未读取，资源提醒未加载。</div>
      </section>

      <section class="panel">
        <h2 class="panel-title">半成品项目组合</h2>
        <el-skeleton v-if="loading" :rows="3" animated />
        <template v-else-if="precheck">
          <p class="hint">
            按项目组合展示半成品需求、库存可用、抵扣与缺口；数据来自制造需求试算，无数据时不虚构。
          </p>
          <el-alert
            v-if="semiErrors.length"
            type="warning"
            :closable="false"
            show-icon
            class="semi-alert"
            :title="'制造需求试算未完整：' + semiErrors.join('；')"
          />
          <el-table v-if="semiRows.length" :data="semiRows" size="small" border class="semi-table">
            <el-table-column label="项目组合" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">{{ projectText(row) }}</template>
            </el-table-column>
            <el-table-column label="半成品" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">
                <span>{{ row.materialCode || '-' }}</span>
                <span v-if="row.materialName" class="semi-name">{{ row.materialName }}</span>
              </template>
            </el-table-column>
            <el-table-column label="需求" min-width="90">
              <template #default="{ row }">
                {{ fmtQty(row.demandQty) }} {{ row.unit || '' }}
              </template>
            </el-table-column>
            <el-table-column label="库存可用" min-width="90">
              <template #default="{ row }">{{ fmtQty(row.stockAvailable) }}</template>
            </el-table-column>
            <el-table-column label="抵扣" min-width="90">
              <template #default="{ row }">{{ fmtQty(row.allocatedQty) }}</template>
            </el-table-column>
            <el-table-column label="缺口" min-width="90">
              <template #default="{ row }">{{ fmtQty(row.gapQty) }}</template>
            </el-table-column>
          </el-table>
          <div v-else class="placeholder">{{ semiEmptyText }}</div>
        </template>
        <div v-else class="placeholder">预检数据未读取，半成品项目组合未加载。</div>
      </section>

      <section class="panel">
        <h2 class="panel-title">提交说明</h2>
        <ul class="notes">
          <li>提交生产不预占库存，也不固定最终生产数量。</li>
          <li>预占与最终生产数量由后续「工单用料计算」/工单开始执行决定。</li>
          <li>默认扣减顺序为 成品 → 半成品 → 物料，由后续页面处理。</li>
          <li>本页面为第一版独立预览，仅调用订单详情与排产前校验只读接口，不调用提交、生成计划或写库存接口。</li>
        </ul>
      </section>
    </template>

    <el-dialog v-model="specCheckVisible" title="规范关联项检查" width="720px" append-to-body>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="BOM、工艺路线属于工程规范版本内容；只有作业规范版本未定版/未发布才阻断提交生产。"
      />
      <el-empty v-if="!relatedChecks.length" description="预检未返回规范关联项" />
      <el-table v-else :data="relatedChecks" border size="small" class="relation-table">
        <el-table-column prop="label" label="关联项" width="170" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.passed ? 'success' : row.requiresConfirmation ? 'warning' : 'danger'" size="small">
              {{ row.passed ? (row.requiresConfirmation ? '需确认' : '通过') : '未通过' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="260" />
      </el-table>
    </el-dialog>

    <el-dialog v-model="materialCalcVisible" title="用料计算" width="720px" append-to-body>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="提交生产阶段只做用料提醒；预占和最终生产数量由后续「工单用料计算」/生产工单开始执行决定。"
      />
      <p class="hint">当前可用的用料提醒如下，正式计算页面后续接入。</p>
      <div v-if="warnings.length" class="check-list">
        <div v-for="item in warnings" :key="`calc-${item.code}`" class="check-row">
          <el-tag :type="item.passed ? 'success' : 'warning'" size="small">
            {{ item.passed ? '正常' : '提醒' }}
          </el-tag>
          <span class="check-label">{{ item.label }}</span>
          <span class="check-message">{{ item.message }}</span>
        </div>
      </div>
      <div v-else class="placeholder">预检未返回用料提醒项。</div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { orderApi } from '@/api/sales/order'
import { getPlanPrecheck, type PlanCheckItem, type PlanPrecheck } from '@/api/production/planEntry'
import type { SalesOrderProductVO, SalesOrderVO } from '@/types/sales/order'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const order = ref<SalesOrderVO | null>(null)
const precheck = ref<PlanPrecheck | null>(null)
const orderError = ref('')
const precheckError = ref('')
const specCheckVisible = ref(false)
const materialCalcVisible = ref(false)
let loadSeq = 0

const orderId = computed<number | null>(() => {
  const raw = Array.isArray(route.params.orderId) ? route.params.orderId[0] : route.params.orderId
  const id = Number(raw)
  return Number.isInteger(id) && id > 0 ? id : null
})

const paramError = computed(() =>
  orderId.value === null ? '订单参数无效：URL 中的订单 ID 缺失或不是有效的正整数。' : ''
)

const productRows = computed<SalesOrderProductVO[]>(() => {
  const items = order.value?.items
  return Array.isArray(items) ? items : []
})

const warnings = computed<PlanCheckItem[]>(() => {
  const items = precheck.value?.warnings
  return Array.isArray(items) ? items : []
})

const workSpecCheck = computed<PlanCheckItem | null>(() => {
  const checks = precheck.value?.hardChecks
  if (!Array.isArray(checks)) return null
  return checks.find((item) => item.code === 'WORK_SPEC_VERSION') ?? null
})
const relatedChecks = computed<PlanCheckItem[]>(() => {
  const checks = precheck.value?.hardChecks
  if (!Array.isArray(checks)) return []
  return checks.filter((item) => ['WORK_SPEC_VERSION', 'BOM_ROUTING'].includes(item.code))
})

const workSpecTagType = computed<'success' | 'warning' | 'danger' | 'info'>(() => {
  const check = workSpecCheck.value
  if (!check) return 'info'
  if (!check.passed) return 'danger'
  return check.requiresConfirmation ? 'warning' : 'success'
})

const workSpecStatusText = computed(() => {
  const check = workSpecCheck.value
  if (!check) return '未读取'
  if (!check.passed) return '未定版/未发布（阻断）'
  return check.requiresConfirmation ? '已发布（需二次确认）' : '已定版/已发布'
})

const semiRows = computed<Record<string, any>[]>(() => {
  const rows = precheck.value?.semiPreview?.semiRows
  return Array.isArray(rows) ? rows : []
})

const semiErrors = computed<string[]>(() => {
  const errors = precheck.value?.semiPreview?.errors
  if (!Array.isArray(errors)) return []
  return errors.map((item: any) => (typeof item === 'string' ? item : String(item?.message ?? item)))
})

const semiEmptyText = computed(() => {
  if (!precheck.value) return '预检数据未读取，无法展示半成品项目组合。'
  if (!precheck.value.semiPreview) return '预检结果未返回半成品预览（semiPreview）数据，待接入。'
  if (semiErrors.value.length) return '制造需求试算未完成，暂不能给出半成品项目组合。'
  return '本次预检未返回半成品项目组合（semiRows 为空）：可能本订单产品没有可抵扣的机种+项目集合半成品库存，或该数据尚未接入；页面不虚构数据。'
})

function fmtDate(value?: string | null): string {
  if (!value) return '-'
  return String(value).slice(0, 10)
}

function fmtQty(value: any): string {
  if (value === null || value === undefined || value === '') return '-'
  const number = Number(value)
  if (!Number.isFinite(number)) return String(value)
  return String(Number(number.toFixed(4)))
}

function projectText(row: Record<string, any>): string {
  const names = row.projectNames
  if (Array.isArray(names) && names.length) return names.filter(Boolean).join('、')
  return '-'
}

function errorMessage(error: any, fallback: string): string {
  // 仅用于区分 HTTP/业务错误码（403/401），不是订单状态
  const httpCode = error?.response?.status
  const bizCode = error?.bizCode
  if (httpCode === 403 || bizCode === 403) return `${fallback}：无权限访问该订单（权限不足）`
  if (httpCode === 401 || bizCode === 401) return `${fallback}：未登录或登录已失效，请重新登录`
  const msg = error?.msg || error?.message
  return msg ? `${fallback}：${msg}` : fallback
}

async function load(): Promise<void> {
  const id = orderId.value
  orderError.value = ''
  precheckError.value = ''
  order.value = null
  precheck.value = null
  if (id === null) {
    loading.value = false
    return
  }
  const seq = ++loadSeq
  loading.value = true
  const tasks = [
    orderApi
      .getOrder(id)
      .then((response: any) => {
        if (seq !== loadSeq) return
        if (response?.data) order.value = response.data as SalesOrderVO
        else orderError.value = '订单信息读取失败：接口未返回订单数据'
      })
      .catch((error: any) => {
        if (seq !== loadSeq) return
        orderError.value = errorMessage(error, '订单信息读取失败')
      }),
    getPlanPrecheck(id)
      .then((response: any) => {
        if (seq !== loadSeq) return
        if (response?.data) precheck.value = response.data as PlanPrecheck
        else precheckError.value = '排产前校验读取失败：接口未返回预检数据'
      })
      .catch((error: any) => {
        if (seq !== loadSeq) return
        precheckError.value = errorMessage(error, '排产前校验读取失败')
      }),
  ]
  await Promise.allSettled(tasks)
  if (seq === loadSeq) loading.value = false
}

watch(orderId, load, { immediate: true })
</script>

<style scoped>
.submit-production-preview {
  max-width: 1200px;
  margin: 0 auto;
  padding: 20px;
}
.page-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.heading-main h1 {
  margin: 8px 0 4px;
  font-size: 22px;
}
.heading-main p {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.heading-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}
.page-alert + .page-alert {
  margin-top: 8px;
}
.panel {
  margin-top: 16px;
  padding: 16px;
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.panel-head .panel-title {
  margin: 0;
}
.panel-title {
  margin: 0 0 12px;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.relation-table {
  margin-top: 12px;
}
.product-table,
.semi-table {
  margin-top: 12px;
}
.hint {
  margin: 6px 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}
.status-line {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.status-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.check-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 8px;
}
.check-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  line-height: 1.5;
}
.check-label {
  min-width: 92px;
  color: var(--el-text-color-regular);
}
.check-message {
  flex: 1;
  color: var(--el-text-color-secondary);
  word-break: break-word;
}
.semi-name {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
}
.semi-alert {
  margin: 8px 0;
}
.placeholder {
  padding: 8px 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}
.notes {
  margin: 0;
  padding-left: 20px;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.8;
}
</style>
