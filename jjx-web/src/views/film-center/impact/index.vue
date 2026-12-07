<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="影响面"
      desc="选一张变更单，看它会波及哪些路线、在制工单和已晒网版；逐行判断旧片是继续用完还是必须重制。"
      active="impact"
    />

    <el-card shadow="never" class="selector-card">
      <div class="selector-line">
        <span class="selector-label">变更单</span>
        <el-select v-model="selectedChangeId" style="width: 360px" placeholder="选择变更单">
          <el-option
            v-for="change in changes"
            :key="change.id"
            :label="`${change.no} ${change.title}`"
            :value="change.id"
          />
        </el-select>
        <span class="muted">演示值：影响面按 mock 路线/工单/网版的覆盖样式关联</span>
      </div>
    </el-card>

    <template v-if="impact">
      <el-card shadow="never" class="summary-card">
        <div class="summary-head">
          <div>
            <div class="summary-title">{{ impact.change.no }} · {{ impact.change.title }}</div>
            <div class="summary-sub">{{ productLabel(impact.change.productId) }} · {{ impact.change.initiator }} · {{ impact.change.appliedAt || impact.change.createdAt }}</div>
          </div>
          <div class="summary-tags">
            <el-tag :type="changeStatusEnum.getTagProps(impact.change.status).type">
              {{ changeStatusEnum.getLabel(impact.change.status) }}
            </el-tag>
            <el-tag :type="effectiveModeEnum.getTagProps(impact.change.mode).type">
              {{ effectiveModeEnum.getLabel(impact.change.mode) }}
            </el-tag>
            <el-tag type="info">{{ impact.change.lines.length }} 行受影响</el-tag>
          </div>
        </div>
      </el-card>

      <el-row :gutter="14">
        <el-col :span="8">
          <el-card shadow="never" class="list-card">
            <template #header><div class="card-title">受影响路线 <span class="muted">{{ impact.routes.length }} 条</span></div></template>
            <el-table :data="impact.routes" size="small" border>
              <el-table-column prop="no" label="路线号" width="120" />
              <el-table-column prop="name" label="路线名称" show-overflow-tooltip />
              <el-table-column prop="line" label="产线" width="90" />
            </el-table>
          </el-card>
        </el-col>
        <el-col :span="8">
          <el-card shadow="never" class="list-card">
            <template #header><div class="card-title">在制 / 待产工单 <span class="muted">{{ impact.workOrders.length }} 张</span></div></template>
            <el-table :data="impact.workOrders" size="small" border>
              <el-table-column prop="no" label="工单号" width="124" />
              <el-table-column label="数量" width="80" align="right">
                <template #default="{ row }">{{ row.quantity.toLocaleString() }}</template>
              </el-table-column>
              <el-table-column label="状态" width="72" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="workOrderStateEnum.getTagProps(row.status).type">
                    {{ workOrderStateEnum.getLabel(row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="dueDate" label="交期" width="98" />
            </el-table>
          </el-card>
        </el-col>
        <el-col :span="8">
          <el-card shadow="never" class="list-card">
            <template #header><div class="card-title">已晒网版 <span class="muted">{{ impact.plates.length }} 块</span></div></template>
            <el-table :data="impact.plates" size="small" border>
              <el-table-column prop="no" label="网版号" width="124" />
              <el-table-column prop="copyId" label="来源片" width="124" />
              <el-table-column label="状态" width="84" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="plateStateEnum.getTagProps(row.status).type">
                    {{ plateStateEnum.getLabel(row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
            </el-table>
          </el-card>
        </el-col>
      </el-row>

      <el-card shadow="never">
        <template #header>
          <div class="card-title">
            逐行判定
            <span class="muted">旧片可用 / 需重制，由生效方式 + 旧片状态共同决定</span>
          </div>
        </template>
        <el-table :data="impact.judgments" border stripe size="small">
          <el-table-column label="样式行" width="150">
            <template #default="{ row }">{{ row.style?.styleNo || row.line.styleId }}</template>
          </el-table-column>
          <el-table-column label="名称" width="110">
            <template #default="{ row }">{{ row.style?.name || '—' }}</template>
          </el-table-column>
          <el-table-column label="色号变化" width="140">
            <template #default="{ row }">{{ row.line.oldColorNo }} → {{ row.line.newColorNo }}</template>
          </el-table-column>
          <el-table-column label="版本变化" width="120">
            <template #default="{ row }">V{{ row.line.oldVersion }} → V{{ row.line.newVersion }}</template>
          </el-table-column>
          <el-table-column label="判定" width="110" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="judgmentEnum.getTagProps(row.judgment).type">
                {{ judgmentEnum.getLabel(row.judgment) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="320" show-overflow-tooltip />
        </el-table>
        <p class="table-note">
          演示值：判定规则为「立即切换=需重制；旧料用完且有可用旧片=旧片可用；旧片报废=需重制」。
        </p>
      </el-card>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import {
  FilmCenterChangeStatusEnum as changeStatusEnum,
  FilmCenterEffectiveModeEnum as effectiveModeEnum,
  FilmCenterImpactJudgmentEnum as judgmentEnum,
  FilmCenterPlateStateEnum as plateStateEnum,
  FilmCenterWorkOrderStateEnum as workOrderStateEnum,
} from '../enums'
import { changeImpact, filmCenterStore, productById } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const changes = computed(() => filmCenterStore.changes)
const selectedChangeId = ref(filmCenterStore.ui.focusChangeId || filmCenterStore.changes[0]?.id || '')
const impact = computed(() => changeImpact(selectedChangeId.value))

function productLabel(productId: string): string {
  const product = productById(productId)
  return product ? `${product.code} ${product.name}` : productId
}

defineExpose({ selectedChangeId, impact, go })
</script>

<style scoped>
.selector-card {
  margin-bottom: 14px;
}
.selector-line {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.selector-label {
  font-weight: 600;
  color: #303133;
}
.muted {
  color: #909399;
  font-size: 12px;
  font-weight: 400;
}
.summary-card {
  margin-bottom: 14px;
}
.summary-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.summary-title {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}
.summary-sub {
  margin-top: 6px;
  color: #909399;
  font-size: 12px;
}
.summary-tags {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.list-card {
  margin-bottom: 14px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
</style>
