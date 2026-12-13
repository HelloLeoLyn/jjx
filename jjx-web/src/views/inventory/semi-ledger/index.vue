<template>
  <div class="semi-ledger">
    <el-card class="filter-card">
      <el-form :inline="true">
        <el-form-item label="期间">
          <el-date-picker
            v-model="range"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            style="width: 260px"
          />
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="keyword"
            placeholder="半成品编码 / 名称"
            clearable
            style="width: 220px"
            @keyup.enter="load"
          />
        </el-form-item>
        <el-form-item label="库龄预警">
          <el-switch v-model="agedOnly" active-text="只看超龄批次" />
          <el-input-number
            v-model="agedDays"
            :min="1"
            :max="3650"
            :controls="false"
            style="width: 90px; margin-left: 8px"
          />
          <span class="ledger-hint" style="margin-left: 6px">天</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="load">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="ledger-hint">
        结存按库存行、收发按流水派生，期初 = 结存 − 收 + 发；半成品不核算金额，报表口径为「未核算」。
      </div>
    </el-card>

    <el-card class="table-card">
      <el-table v-loading="loading" :data="rows" border>
        <el-table-column prop="productCode" label="机种" width="120" show-overflow-tooltip />
        <el-table-column prop="materialCode" label="半成品编码" width="210" show-overflow-tooltip />
        <el-table-column prop="materialName" label="名称" min-width="200" show-overflow-tooltip />
        <el-table-column prop="unit" label="单位" width="70" align="center" />
        <el-table-column label="期初" width="110" align="right">
          <template #default="{ row }">{{ formatNumber(row.opening) }}</template>
        </el-table-column>
        <el-table-column label="收" width="110" align="right">
          <template #default="{ row }">{{ formatNumber(row.inboundQuantity) }}</template>
        </el-table-column>
        <el-table-column label="发" width="110" align="right">
          <template #default="{ row }">{{ formatNumber(row.outboundQuantity) }}</template>
        </el-table-column>
        <el-table-column label="结存" width="120" align="right">
          <template #default="{ row }">
            <strong>{{ formatNumber(row.closing) }}</strong>
          </template>
        </el-table-column>
        <el-table-column label="最近变动" width="170" align="center">
          <template #default="{ row }">{{ row.lastMovementTime || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="openBatches(row)">批次</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty
        v-if="!loading && !rows.length"
        description="暂无半成品：先在入库单里办理半成品入库，这里才会出现台账"
        :image-size="70"
      />
    </el-card>

    <el-card v-if="agedOnly" class="table-card aged-card">
      <div class="aged-head">
        <strong>超龄批次（库龄 ≥ {{ agedDays }} 天，共 {{ agedRows.length }} 批）</strong>
        <span class="ledger-hint">只读派生，不写预警表；用于月末清理与报废决策</span>
      </div>
      <el-table v-loading="agedLoading" :data="agedRows" border size="small">
        <el-table-column prop="materialCode" label="半成品编码" width="210" show-overflow-tooltip />
        <el-table-column prop="materialName" label="名称" min-width="180" show-overflow-tooltip />
        <el-table-column prop="batchNo" label="批次" min-width="170" show-overflow-tooltip />
        <el-table-column prop="locationName" label="库位" width="130" show-overflow-tooltip />
        <el-table-column label="数量" width="100" align="right">
          <template #default="{ row }">{{ formatNumber(row.quantity) }}</template>
        </el-table-column>
        <el-table-column prop="lastInboundTime" label="入库时间" width="160" align="center" />
        <el-table-column label="库龄" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="ageTagType(row.ageDays)" size="small">{{ row.ageDays }} 天</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!agedLoading && !agedRows.length" description="没有超龄批次" :image-size="60" />
    </el-card>

    <el-drawer
      v-model="drawerVisible"
      :title="`批次明细 · ${currentRow?.materialName || ''}`"
      size="660px"
    >
      <el-table v-loading="batchLoading" :data="batches" border size="small">
        <el-table-column prop="batchNo" label="批次" min-width="180" show-overflow-tooltip />
        <el-table-column prop="locationName" label="库位" width="140" show-overflow-tooltip />
        <el-table-column label="数量" width="100" align="right">
          <template #default="{ row }">{{ formatNumber(row.quantity) }}</template>
        </el-table-column>
        <el-table-column prop="lastInboundTime" label="入库时间" width="170" align="center" />
        <el-table-column label="库龄" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="ageTagType(row.ageDays)" size="small">
              {{ row.ageDays == null ? '-' : `${row.ageDays} 天` }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="openBatchLabel(row)">标签</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!batchLoading && !batches.length" description="该半成品暂无批次库存" :image-size="60" />
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
/** 半成品台账（dev-20261213-026）：收/发/结存三栏 + 批次与库龄，全部只读。 */
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { formatNumber } from '@/utils/format'
import { semiLedgerApi, type SemiBatchRow, type SemiLedgerRow } from '@/api/inventory/semiLedger'

const loading = ref(false)
const rows = ref<SemiLedgerRow[]>([])
const keyword = ref('')
const range = ref<[string, string] | null>(defaultRange())

const agedOnly = ref(false)
const agedDays = ref(180)
const agedRows = ref<SemiBatchRow[]>([])
const agedLoading = ref(false)

const drawerVisible = ref(false)
const batchLoading = ref(false)
const batches = ref<SemiBatchRow[]>([])
const currentRow = ref<SemiLedgerRow | null>(null)

function defaultRange(): [string, string] {
  const now = new Date()
  const first = new Date(now.getFullYear(), now.getMonth(), 1)
  return [fmt(first), fmt(now)]
}

function fmt(date: Date): string {
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${m}-${d}`
}

function ageTagType(days?: number) {
  if (days == null) return 'info'
  if (days >= 365) return 'danger'
  if (days >= 180) return 'warning'
  return 'success'
}

async function load() {
  loading.value = true
  try {
    const res = await semiLedgerApi.list({
      start: range.value?.[0],
      end: range.value?.[1],
      keyword: keyword.value || undefined,
    })
    rows.value = res.data || []
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '半成品台账加载失败')
    rows.value = []
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  range.value = defaultRange()
  load()
}

/** 批次标签打印（dev-20261213-035）：参数全部来自台账行与批次行，不额外查库 */
function openBatchLabel(row: SemiBatchRow) {
  const params = new URLSearchParams({
    code: currentRow.value?.materialCode || '',
    name: currentRow.value?.materialName || '',
    batch: row.batchNo || '',
    qty: String(row.quantity ?? ''),
    unit: currentRow.value?.unit || '',
    location: row.locationName || '',
    date: row.lastInboundTime || '',
  })
  window.open(`/print/semi-batch?${params.toString()}`, '_blank')
}

async function openBatches(row: SemiLedgerRow) {
  currentRow.value = row
  drawerVisible.value = true
  batchLoading.value = true
  batches.value = []
  try {
    const res = await semiLedgerApi.batches(row.materialId)
    batches.value = res.data || []
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '批次明细加载失败')
  } finally {
    batchLoading.value = false
  }
}

async function loadAged() {
  agedLoading.value = true
  try {
    const res = await semiLedgerApi.aged(agedDays.value)
    agedRows.value = res.data || []
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '超龄批次加载失败')
    agedRows.value = []
  } finally {
    agedLoading.value = false
  }
}

watch(agedOnly, (on) => {
  if (on) loadAged()
})
watch(agedDays, () => {
  if (agedOnly.value) loadAged()
})

onMounted(load)
</script>

<style scoped>
.filter-card {
  margin-bottom: 12px;
}
.ledger-hint {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
</style>
