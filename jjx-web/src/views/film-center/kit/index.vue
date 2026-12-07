<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="齐套匹配"
      desc="选产品，按每个样式行的「生效版本」匹配网版。单候选直接放行；多候选按覆盖样式最少 + 登记最早；旧料用完的旧片可沿用，否则记缺口并说明原因。"
      active="kit"
    />

    <el-card shadow="never" class="selector-card">
      <div class="selector-line">
        <span class="selector-label">产品</span>
        <el-select v-model="selectedProductId" style="width: 280px" @change="onProductChange">
          <el-option
            v-for="product in products"
            :key="product.id"
            :label="`${product.code} ${product.name}`"
            :value="product.id"
          />
        </el-select>
        <div class="summary-tags">
          <el-tag v-for="item in summary" :key="item.kind" :type="item.type" effect="plain">
            {{ item.label }} {{ item.count }}
          </el-tag>
        </div>
      </div>
    </el-card>

    <el-alert type="info" :closable="false" class="rule-alert">
      <template #title>
        匹配口径：UNIQUE=唯一匹配；RULE=多候选（覆盖样式最少优先，其次登记最早）；旧片沿用=变更「旧料用完」且旧网版可用；缺口=无可用片/网版，需重出或重新晒版。
      </template>
    </el-alert>

    <el-card shadow="never">
      <template #header>
        <div class="card-title">
          匹配结果 <span class="muted">共 {{ matches.length }} 行 · 所需版本按各行 effectiveVersion</span>
        </div>
      </template>
      <el-table :data="matches" border stripe size="small">
        <el-table-column label="样式号" width="132">
          <template #default="{ row }">{{ row.style.styleNo }}</template>
        </el-table-column>
        <el-table-column label="名称" width="100">
          <template #default="{ row }">{{ row.style.name }}</template>
        </el-table-column>
        <el-table-column label="色号" width="86">
          <template #default="{ row }">{{ row.style.colorNo }}</template>
        </el-table-column>
        <el-table-column label="所需版本" width="92" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.requiredVersion > 1 ? 'warning' : 'info'">V{{ row.requiredVersion }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="匹配结果" width="150" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="kitMatchEnum.getTagProps(row.kind).type">
              {{ kitMatchEnum.getLabel(row.kind) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="选中网版" width="132">
          <template #default="{ row }">
            <span v-if="row.plate">{{ row.plate.no }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="候选" width="72" align="center">
          <template #default="{ row }">{{ row.candidates.length }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="具体原因" min-width="360" show-overflow-tooltip />
        <el-table-column label="操作" width="96" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openTrace(row)">追溯</el-button>
          </template>
        </el-table-column>
      </el-table>
      <p class="table-note">
        演示值：匹配基于 mock 网版、实体片与变更单；新出片晒版后会实时进入候选，「缺口」行会带上需重出的版本号。
      </p>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { FilmCenterKitMatchEnum as kitMatchEnum } from '../enums'
import { filmCenterStore, kitMatches } from '../mock'
import type { KitMatchRow } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')
const matches = computed(() => kitMatches(selectedProductId.value))
const summary = computed(() =>
  kitMatchEnum.items.map((item) => ({
    kind: item.value,
    label: item.label,
    type: item.tagProps.type,
    count: matches.value.filter((row) => row.kind === item.value).length,
  }))
)

function onProductChange() {
  filmCenterStore.ui.focusProductId = selectedProductId.value
}

function openTrace(row: KitMatchRow) {
  filmCenterStore.ui.focusProductId = row.style.productId
  filmCenterStore.ui.focusStyleId = row.style.id
  go('/film-center/trace')
}

defineExpose({ selectedProductId, matches, summary, onProductChange })
</script>

<style scoped>
.selector-card {
  margin-bottom: 12px;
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
.summary-tags {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rule-alert {
  margin-bottom: 12px;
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
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
