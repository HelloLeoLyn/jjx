<template>
  <div class="screen-plate-detail" v-loading="loading">
    <div class="detail-head">
      <span class="detail-no">{{ plate.plateNo || '—' }}</span>
      <el-tag :type="statusTag">{{ statusLabel }}</el-tag>
      <el-button v-if="showTraceLink" link type="primary" class="detail-trace-link" @click="$emit('trace')">
        在整链追溯中查看
      </el-button>
    </div>

    <el-descriptions :column="2" border size="small" class="detail-block">
      <el-descriptions-item label="网版号">{{ plate.plateNo || '—' }}</el-descriptions-item>
      <el-descriptions-item label="状态">{{ statusLabel }}</el-descriptions-item>
      <el-descriptions-item label="来源产品">{{ coveredProductLabel }}</el-descriptions-item>
      <el-descriptions-item label="网框">{{ plate.frameNo || plate.frameId || '—' }}</el-descriptions-item>
      <el-descriptions-item label="印刷位置">{{ plate.position || '—' }}</el-descriptions-item>
      <el-descriptions-item label="晒版时间">{{ plateTime(plate.createTime) }}</el-descriptions-item>
      <el-descriptions-item label="放行人">{{ plate.releasedBy || '—' }}</el-descriptions-item>
      <el-descriptions-item label="放行时间">{{ plateTime(plate.releasedTime) }}</el-descriptions-item>
      <el-descriptions-item label="洗版时间">{{ plateTime(plate.washedTime) }}</el-descriptions-item>
      <el-descriptions-item label="结束原因">{{ plate.endReason || '—' }}</el-descriptions-item>
      <el-descriptions-item label="使用情况">{{ plateUsageSummary(plate.usage) }}</el-descriptions-item>
      <el-descriptions-item label="异常原因">{{ plateUsageAnomalyText(plate.usage) }}</el-descriptions-item>
    </el-descriptions>

    <div class="detail-title">实际使用情况</div>
    <el-alert
      v-if="usageAnomalies.length"
      type="warning"
      :closable="false"
      :title="`异常原因：${plateUsageAnomalyText(plate.usage)}`"
      class="usage-anomaly"
    />
    <div v-if="usageDetails.length" class="usage-detail-list">
      <p v-for="(line, index) in usageDetails" :key="index" class="usage-detail-line">{{ line }}</p>
    </div>
    <p v-else-if="!usageAnomalies.length" class="muted">{{ plateUsageSummary(plate.usage) }}</p>

    <div class="detail-title">覆盖色版（本次实际覆盖 {{ covers.length }} 行）</div>
    <CoverageStyleTable :rows="covers" version-label="来源版本" empty-text="来源快照缺失，无法解析覆盖色版。" />

    <template v-if="plate.sharedStyles?.length">
      <div class="detail-title">共版关联（{{ plate.sharedStyles.length }} 行）</div>
      <el-table :data="plate.sharedStyles" border size="small">
        <el-table-column prop="styleNo" label="色版号" min-width="140" />
        <el-table-column prop="name" label="名称" min-width="110" />
        <el-table-column label="产品" min-width="170"><template #default="{ row }">{{ [row.productCode, row.productName !== row.productCode ? row.productName : ''].filter(Boolean).join(' ') || `#${row.productId}` }}</template></el-table-column>
      </el-table>
      <p class="muted">按当前共版关系展示；实际可用性仍需满足网版放行、网框绷网及工序要求。</p>
    </template>

    <div class="detail-title">来源底片</div>
    <el-table :data="sourceRows" border size="small">
      <el-table-column prop="copyNo" label="底片号" width="150" />
      <el-table-column label="来源档案" min-width="160">
        <template #default="{ row }">
          {{ row.impositionNo ? `拼版 ${row.impositionNo}${row.impositionName ? ' ' + row.impositionName : ''}` : [row.filmNo, row.filmName].filter(Boolean).join(' ') || '—' }}
        </template>
      </el-table-column>
      <el-table-column label="来源版本" width="110" align="center">
        <template #default="{ row }">{{ row.versionLabel }}</template>
      </el-table-column>
      <el-table-column label="实际覆盖色版" min-width="180">
        <template #default="{ row }">{{ row.styleLabels.join('、') || '—' }}</template>
      </el-table-column>
    </el-table>

    <div class="detail-title">追溯链（网版 → 底片 → 色版行 → 版本）</div>
    <div v-for="chain in traceChains" :key="chain.key" class="trace-chain">
      <el-tag type="success" effect="plain">{{ plate.plateNo }}</el-tag>
      <span class="arrow">→</span>
      <el-tag type="primary" effect="plain">{{ chain.copyNo }}</el-tag>
      <span class="arrow">→</span>
      <el-tag type="warning" effect="plain">{{ chain.styleNo }} {{ chain.styleName }}</el-tag>
      <span class="arrow">→</span>
      <el-tag effect="plain">{{ chain.versionLabel }}</el-tag>
    </div>

    <div class="detail-title">状态变更记录</div>
    <el-timeline>
      <el-timeline-item v-for="(item, index) in historyItems" :key="index" :timestamp="item.at" :type="item.type">
        {{ item.label }}
      </el-timeline-item>
    </el-timeline>
    <p v-if="!historyItems.length" class="muted">暂无状态变更记录。</p>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'
import CoverageStyleTable from './CoverageStyleTable.vue'
import {
  plateProductText,
  plateStyleVersionLabel,
  plateTime,
  plateUsageAnomalyText,
  plateUsageDetailLines,
  plateUsageSummary,
} from './screenPlateDisplay'

const props = withDefaults(defineProps<{
  plate: any
  loading?: boolean
  showTraceLink?: boolean
  productLabelFn?: (productId?: number) => string
}>(), {
  loading: false,
  showTraceLink: false,
  productLabelFn: undefined,
})

defineEmits<{ (event: 'trace'): void }>()

const statusLabel = computed(() =>
  ScreenPlateStatusEnum.getLabel(props.plate?.status) || props.plate?.status || '未知',
)
const statusTag = computed(() => ScreenPlateStatusEnum.getTagProps(props.plate?.status || '').type)

/** 兼容新旧来源：优先已解析的 sources；旧快照允许只有 filmId、没有 copyId。 */
function readPlateSources(plate: any): any[] {
  if (Array.isArray(plate?.sources) && plate.sources.length) return plate.sources
  if (!plate?.sourcesJson) return []
  try {
    const parsed = JSON.parse(plate.sourcesJson)
    return Array.isArray(parsed) ? parsed.filter(Boolean) : []
  } catch {
    return []
  }
}

const sourceRows = computed(() => readPlateSources(props.plate).map((source: any) => ({
  ...source,
  versionLabel: source.impositionNo ? '逐行版本' : source.filmVersionNo ? `V${source.filmVersionNo}` : '版本未记录',
  styleLabels: (source.styles || []).map((style: any) => style.styleNo || `#${style.styleId}`),
})))

function productLabel(productId?: number): string {
  const product = props.plate?.sourceProducts?.find((row: any) => Number(row.productId) === Number(productId))
  if (product) return plateProductText(product) || '—'
  if (props.productLabelFn) return props.productLabelFn(productId)
  return productId ? `#${productId}` : '—'
}

const covers = computed(() => {
  const rows: { key: string; productLabel: string; styleNo: string; name: string; colorNo: string; versionLabel: string }[] = []
  for (const source of sourceRows.value) {
    for (const style of source.styles || []) {
      rows.push({
        key: `${source.copyId || source.filmId || 'source'}-${style.styleId}`,
        productLabel: productLabel(style.productId ?? source.productId),
        styleNo: style.styleNo || `#${style.styleId}`,
        name: style.name || '—',
        colorNo: style.colorNo || style.inkColor || '—',
        versionLabel: plateStyleVersionLabel(source, style),
      })
    }
  }
  return rows
})

const coveredProductLabel = computed(() => {
  const ids = new Set<number>()
  for (const source of sourceRows.value) {
    if (source.productId) ids.add(Number(source.productId))
    for (const style of source.styles || []) if (style.productId) ids.add(Number(style.productId))
  }
  const labels = Array.from(ids).map((id) => productLabel(id)).filter((label) => label && label !== '—')
  return labels.length ? Array.from(new Set(labels)).join(' / ') : '—'
})

const traceChains = computed(() => {
  const chains: { key: string; copyNo: string; styleNo: string; styleName: string; versionLabel: string }[] = []
  for (const source of sourceRows.value) {
    for (const style of source.styles || []) {
      chains.push({
        key: `${source.copyId || source.filmId || 'source'}-${style.styleId}`,
        copyNo: source.copyNo || `#${source.copyId}`,
        styleNo: style.styleNo || `#${style.styleId}`,
        styleName: style.name || '',
        versionLabel: plateStyleVersionLabel(source, style),
      })
    }
  }
  return chains
})

const usageDetails = computed(() => plateUsageDetailLines(props.plate?.usage))
const usageAnomalies = computed(() => (props.plate?.usage?.anomalies || []).filter(Boolean))

const historyItems = computed(() => {
  const history = props.plate?.history || []
  return history.map((event: any) => ({
    at: plateTime(event.operateTime),
    label: `${event.actionLabel || event.actionType || '动作'}${event.description ? `：${event.description}` : ''}`,
    type: event.afterStatus === ScreenPlateStatusEnum.SCRAPPED.value
      ? 'danger'
      : event.afterStatus === ScreenPlateStatusEnum.WASHED.value ? 'info' : 'success',
  }))
})
</script>

<style scoped>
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
.usage-anomaly {
  margin-bottom: 8px;
}
.usage-detail-line {
  margin: 4px 0;
  color: #303133;
}
</style>
