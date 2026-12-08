<template>
  <div class="app-container film-center-page">
    <FilmPageHeader title="网版" desc="从可用底片晒版，勾选本次实际覆盖的色版；支持跨产品共版。洗版与报废只改状态，来源底片、覆盖色版与放行时间保持不变。" active="plates" />

    <el-card shadow="never" class="expose-card">
      <template #header><strong>从底片晒版</strong></template>
      <el-form inline>
        <el-form-item label="产品筛选">
          <el-select v-model="selectedProductId" clearable placeholder="全部产品" style="width: 240px" @change="onProductChange">
            <el-option v-for="product in products" :key="product.id" :label="`${product.code} ${product.name}`" :value="product.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="可用底片">
          <el-select v-model="selectedCopyId" style="width: 360px" placeholder="选择可用底片">
            <el-option v-for="copy in availableCopies" :key="copy.id" :value="copy.id" :label="`${copy.no} · ${coveredProductLabel(copy.covers)} · ${copyVersionLabel(copy)}`" />
          </el-select>
        </el-form-item>
      </el-form>
      <template v-if="selectedCopy">
        <p>本次实际覆盖色版（仅允许选择来源底片中的色版）</p>
        <el-checkbox-group v-model="actualStyleIds" class="actual-covers">
          <el-checkbox v-for="cover in selectedCopy.covers" :key="cover.styleId" :value="cover.styleId">{{ productById(styleById(cover.styleId)?.productId || '')?.name }} · {{ styleLabel(cover.styleId) }} · V{{ cover.versionNo }}</el-checkbox>
        </el-checkbox-group>
        <el-button type="primary" :disabled="!actualStyleIds.length" @click="expose">晒版并记录实际覆盖</el-button>
      </template>
      <p v-else>暂无可用底片，请在底片页出片。</p>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="list-head">
          <strong>网版列表 · {{ filtered.length }} 块</strong>
          <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 150px">
            <el-option v-for="item in plateEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-input v-model="keyword" clearable placeholder="网版号 / 来源底片" style="width: 240px" />
        </div>
      </template>
      <el-table :data="filtered" border row-key="id">
        <el-table-column prop="no" label="网版号" width="150" />
        <el-table-column label="覆盖产品" min-width="140"><template #default="{ row }">{{ coveredProductLabel(row.covers) }}</template></el-table-column>
        <el-table-column label="覆盖色版" min-width="250">
          <template #default="{ row }">
            <div v-for="cover in row.covers" :key="cover.styleId">{{ styleLabel(cover.styleId) }} · V{{ cover.versionNo }} <span v-if="cover.sourceChangeNo">· {{ cover.sourceChangeNo }}</span></div>
          </template>
        </el-table-column>
        <el-table-column prop="copyId" label="来源底片" width="150" />
        <el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="plateEnum.getTagProps(row.status).type">{{ plateEnum.getLabel(row.status) }}</el-tag></template></el-table-column>
        <el-table-column label="放行时间" width="170"><template #default="{ row }">{{ row.releasedAt || '—' }}</template></el-table-column>
        <el-table-column label="操作历史" min-width="230">
          <template #default="{ row }">
            <div>晒版 {{ row.createdAt }}</div>
            <div v-for="(event, index) in row.history || []" :key="index">{{ plateEnum.getLabel(event.from) }} → {{ plateEnum.getLabel(event.to) }} {{ event.at }}</div>
            <div v-if="row.washedAt && !row.history?.length">洗版 {{ row.washedAt }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button v-if="row.status === plateEnum.RELEASED.value" link @click="changePlate(row, plateEnum.WASHED.value)">洗版</el-button>
            <el-button v-if="row.status !== plateEnum.SCRAPPED.value" link type="danger" @click="changePlate(row, plateEnum.SCRAPPED.value)">报废</el-button>
          </template>
        </el-table-column>
      </el-table>
      <p class="hint">原型：晒版、洗版、报废仅写 mock；已洗版或报废的网版不参与可用匹配，历史覆盖色版与放行时间不删除。</p>
    </el-card>

    <el-drawer v-model="detailVisible" title="网版详情" size="720px" destroy-on-close>
      <template v-if="detailPlate">
        <div class="detail-head">
          <span class="detail-no">{{ detailPlate.no }}</span>
          <el-tag :type="plateEnum.getTagProps(detailPlate.status).type">{{ plateEnum.getLabel(detailPlate.status) }}</el-tag>
          <el-tag type="warning" effect="plain">原型 · 演示数据</el-tag>
          <el-button link type="primary" class="detail-trace-link" @click="openTrace">在整链追溯中查看</el-button>
        </div>

        <el-descriptions :column="2" border size="small" class="detail-block">
          <el-descriptions-item label="网版号">{{ detailPlate.no }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ plateEnum.getLabel(detailPlate.status) }}</el-descriptions-item>
          <el-descriptions-item label="覆盖产品">{{ coveredProductLabel(detailPlate.covers) }}</el-descriptions-item>
          <el-descriptions-item label="来源底片">{{ detailPlate.copyId }}</el-descriptions-item>
          <el-descriptions-item label="晒版时间">{{ detailPlate.createdAt }}</el-descriptions-item>
          <el-descriptions-item label="放行时间">{{ detailPlate.releasedAt || '—' }}</el-descriptions-item>
          <el-descriptions-item label="洗版时间">{{ detailPlate.washedAt || '—' }}</el-descriptions-item>
          <el-descriptions-item label="报废时间">{{ detailPlate.scrappedAt || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-title">覆盖色版（本次实际覆盖 {{ detailCovers.length }} 行）</div>
        <el-table :data="detailCovers" border size="small">
          <el-table-column prop="productLabel" label="产品" min-width="130" />
          <el-table-column prop="styleNo" label="色版号" width="120" />
          <el-table-column prop="styleName" label="名称" width="90" />
          <el-table-column prop="colorNo" label="色号" width="80" />
          <el-table-column prop="versionLabel" label="版本" width="70" />
          <el-table-column label="变更单" min-width="170">
            <template #default="{ row }">
              <div>{{ row.changeLabel }}</div>
              <div v-if="row.changeTitle" class="muted">{{ row.changeTitle }}</div>
            </template>
          </el-table-column>
        </el-table>

        <div class="detail-title">来源底片与版本</div>
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="底片号">{{ detailCopy?.no || detailPlate.copyId }}</el-descriptions-item>
          <el-descriptions-item label="底片状态">{{ detailCopy ? copyEnum.getLabel(detailCopy.status) : '—' }}</el-descriptions-item>
          <el-descriptions-item label="来源">{{ detailCopy?.sourceLabel || '—' }}</el-descriptions-item>
          <el-descriptions-item label="登记时间">{{ detailCopy?.createdAt || '—' }}</el-descriptions-item>
        </el-descriptions>
        <div class="copy-covers">
          <el-tag v-for="cover in detailCopy?.covers || []" :key="`${cover.styleId}-${cover.versionNo}`" size="small" effect="plain">
            {{ styleLabel(cover.styleId) }} · V{{ cover.versionNo }}
          </el-tag>
        </div>

        <div class="detail-title">追溯链（网版 → 底片 → 色版行 → 版本/变更单）</div>
        <div v-for="chain in traceChains" :key="chain.key" class="trace-chain">
          <el-tag type="success" effect="plain">{{ detailPlate.no }}</el-tag>
          <span class="arrow">→</span>
          <el-tag type="primary" effect="plain">{{ chain.copyNo }}</el-tag>
          <span class="arrow">→</span>
          <el-tag type="warning" effect="plain">{{ chain.styleNo }} {{ chain.styleName }}</el-tag>
          <span class="arrow">→</span>
          <el-tag effect="plain">{{ chain.versionLabel }}</el-tag>
          <span class="arrow">→</span>
          <el-tag type="info" effect="plain">{{ chain.changeLabel }}</el-tag>
        </div>

        <div class="detail-title">状态变更记录</div>
        <el-timeline>
          <el-timeline-item v-for="(item, index) in historyItems" :key="index" :timestamp="item.at" :type="item.type">
            {{ item.label }}
          </el-timeline-item>
        </el-timeline>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { FilmCenterCopyStateEnum as copyEnum, FilmCenterPlateStateEnum as plateEnum } from '../enums'
import {
  changeNoForStyle,
  copyById,
  copyVersionLabel,
  coveredProductIds,
  coveredProductLabel,
  filmCenterStore,
  plateFromCopy,
  productById,
  scrapFilmPlate,
  styleById,
  styleLabel,
  washFilmPlate,
} from '../mock'
import type { FilmPlate } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref('')
const availableCopies = computed(() =>
  filmCenterStore.copies.filter(
    (copy) =>
      copy.status === copyEnum.AVAILABLE.value &&
      (!selectedProductId.value || coveredProductIds(copy.covers).includes(selectedProductId.value))
  )
)
const selectedCopyId = ref(
  availableCopies.value.find((row) => row.id === filmCenterStore.ui.focusCopyId)?.id || availableCopies.value[0]?.id || ''
)
const selectedCopy = computed(() => availableCopies.value.find((copy) => copy.id === selectedCopyId.value))
const actualStyleIds = ref<string[]>([])
watch(
  selectedCopy,
  (copy) => {
    actualStyleIds.value = copy?.covers.map((cover) => cover.styleId) || []
  },
  { immediate: true }
)
const statusFilter = ref('')
const keyword = ref('')
const filtered = computed(() =>
  filmCenterStore.plates.filter((plate) => {
    if (selectedProductId.value && !coveredProductIds(plate.covers).includes(selectedProductId.value)) return false
    if (statusFilter.value && plate.status !== statusFilter.value) return false
    return `${plate.no} ${plate.copyId}`.toLowerCase().includes(keyword.value.trim().toLowerCase())
  })
)

const detailVisible = ref(false)
const detailPlateId = ref('')
const detailPlate = computed(() => filmCenterStore.plates.find((plate) => plate.id === detailPlateId.value))
const detailCopy = computed(() => (detailPlate.value ? copyById(detailPlate.value.copyId) : undefined))

interface PlateCoverRow {
  key: string
  productLabel: string
  styleNo: string
  styleName: string
  colorNo: string
  versionLabel: string
  changeLabel: string
  changeTitle: string
  copyNo: string
}

const detailCovers = computed<PlateCoverRow[]>(() => {
  const plate = detailPlate.value
  if (!plate) return []
  return plate.covers.map((cover) => {
    const style = styleById(cover.styleId)
    const product = style ? productById(style.productId) : undefined
    const changeNo = cover.sourceChangeNo || (style ? changeNoForStyle(style.id, cover.versionNo) : '')
    const change = changeNo ? filmCenterStore.changes.find((row) => row.no === changeNo) : undefined
    return {
      key: `${cover.styleId}-${cover.versionNo}`,
      productLabel: product ? `${product.code} ${product.name}` : '—',
      styleNo: style?.styleNo || cover.styleId,
      styleName: style?.name || '—',
      colorNo: style?.colorNo || '—',
      versionLabel: `V${cover.versionNo}`,
      changeLabel: changeNo || '初始发布',
      changeTitle: change?.title || '',
      copyNo: plate.copyId,
    }
  })
})
const traceChains = computed(() => detailCovers.value)

interface PlateHistoryItem {
  at: string
  label: string
  type: 'success' | 'info' | 'danger'
}

const historyItems = computed<PlateHistoryItem[]>(() => {
  const plate = detailPlate.value
  if (!plate) return []
  const items: PlateHistoryItem[] = [
    { at: plate.createdAt, label: `晒版放行（${plateEnum.getLabel(plateEnum.RELEASED.value)}）`, type: 'success' },
  ]
  for (const event of plate.history || []) {
    items.push({
      at: event.at,
      label: `${plateEnum.getLabel(event.from)} → ${plateEnum.getLabel(event.to)}`,
      type: event.to === plateEnum.SCRAPPED.value ? 'danger' : 'info',
    })
  }
  return items
})

function onProductChange() {
  selectedCopyId.value = availableCopies.value[0]?.id || ''
}
function expose() {
  if (!selectedCopy.value) return ElMessage.warning('请选择可用底片')
  try {
    const plate = plateFromCopy(selectedCopy.value.id, actualStyleIds.value)
    ElMessage.success(`已晒版 ${plate.no}，实际覆盖 ${plate.covers.length} 行`)
  } catch (error: any) {
    ElMessage.warning(error.message)
  }
}
function changePlate(plate: FilmPlate, target: string) {
  try {
    target === plateEnum.WASHED.value ? washFilmPlate(plate.id) : scrapFilmPlate(plate.id)
    ElMessage.success('网版状态及历史已记录')
  } catch (error: any) {
    ElMessage.warning(error.message)
  }
}
function openDetail(plate: FilmPlate) {
  detailPlateId.value = plate.id
  detailVisible.value = true
}
function openTrace() {
  const plate = detailPlate.value
  if (!plate) return
  filmCenterStore.ui.focusProductId = coveredProductIds(plate.covers)[0] || ''
  filmCenterStore.ui.focusCopyId = plate.copyId
  detailVisible.value = false
  go('/film-center/trace')
}

defineExpose({
  selectedProductId,
  selectedCopyId,
  availableCopies,
  filtered,
  expose,
  onProductChange,
  detailVisible,
  detailPlate,
  detailCovers,
  traceChains,
  openDetail,
  openTrace,
})
</script>

<style scoped>
.expose-card {
  margin-bottom: 16px;
}
.actual-covers {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}
.list-head {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  align-items: center;
}
.hint {
  color: var(--el-text-color-secondary);
  line-height: 24px;
}
.detail-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.detail-no {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}
.detail-trace-link {
  margin-left: auto;
}
.detail-block {
  margin-bottom: 14px;
}
.detail-title {
  margin: 16px 0 8px;
  font-weight: 600;
  color: #303133;
}
.copy-covers {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
.trace-chain {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.arrow {
  color: #c0c4cc;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
