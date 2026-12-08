<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="整链追溯"
      desc="产品 → 色版行 → 版本/变更 → 拼版 → 底片 → 网版，一条链点到底；点任一节点看该层摘要。"
      active="trace"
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
        <span class="muted">演示值：树由 mock 的版本、变更、底片、网版覆盖关系实时拼装</span>
      </div>
    </el-card>

    <el-row :gutter="14">
      <el-col :span="11">
        <el-card shadow="never" class="tree-card">
          <template #header><div class="card-title">追溯树 <span class="muted">点节点看摘要</span></div></template>
          <el-tree
            :key="treeKey"
            :data="tree"
            node-key="key"
            :props="{ label: 'label', children: 'children' }"
            default-expand-all
            highlight-current
            :expand-on-click-node="false"
            @node-click="onNodeClick"
          />
        </el-card>
      </el-col>
      <el-col :span="13">
        <el-card shadow="never" class="detail-card">
          <template #header>
            <div class="card-title">
              节点摘要
              <el-tag v-if="displayNode" size="small" type="info" class="kind-tag">{{ kindLabel(displayNode.kind) }}</el-tag>
            </div>
          </template>
          <template v-if="displayNode">
            <div class="node-title">{{ displayNode.label }}</div>
            <el-descriptions :column="1" border size="small">
              <el-descriptions-item v-for="item in displayNode.detail" :key="item.label" :label="item.label">
                {{ item.value }}
              </el-descriptions-item>
            </el-descriptions>
          </template>
          <p v-else class="muted">暂无节点</p>
        </el-card>

        <el-card shadow="never">
          <template #header><div class="card-title">变更时间线</div></template>
          <el-timeline>
            <el-timeline-item
              v-for="change in changes"
              :key="change.id"
              :timestamp="change.appliedAt || change.createdAt"
              placement="top"
              :type="change.appliedAt ? 'primary' : 'info'"
            >
              <div class="timeline-row">
                <span class="change-no">{{ change.no }}</span>
                <span>{{ change.title }}</span>
                <el-tag size="small" :type="changeStatusEnum.getTagProps(change.status).type">
                  {{ changeStatusEnum.getLabel(change.status) }}
                </el-tag>
                <el-tag size="small" :type="effectiveModeEnum.getTagProps(change.mode).type">
                  {{ effectiveModeEnum.getLabel(change.mode) }}
                </el-tag>
              </div>
              <div class="muted">
                {{ change.lines.length }} 行 · {{ change.initiator }}
              </div>
            </el-timeline-item>
          </el-timeline>
          <p v-if="!changes.length" class="muted">暂无变更单</p>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import {
  FilmCenterChangeStatusEnum as changeStatusEnum,
  FilmCenterEffectiveModeEnum as effectiveModeEnum,
} from '../enums'
import { buildTraceTree, filmCenterStore, productChanges } from '../mock'
import type { TraceNode, TraceNodeKind } from '../mock'

const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')
const tree = computed(() => buildTraceTree(selectedProductId.value))
const treeKey = computed(() => selectedProductId.value)
const selectedNode = ref<TraceNode | null>(null)
const displayNode = computed(() => selectedNode.value || tree.value[0])
const changes = computed(() => productChanges(selectedProductId.value))

const KIND_LABELS: Record<TraceNodeKind, string> = {
  product: '产品',
  film: '菲林',
  style: '色版行',
  version: '版本',
  change: '变更单',
  imposition: '拼版',
  copy: '底片',
  plate: '网版',
}

function kindLabel(kind: TraceNodeKind): string {
  return KIND_LABELS[kind]
}

function onNodeClick(node: TraceNode) {
  selectedNode.value = node
}

function onProductChange() {
  filmCenterStore.ui.focusProductId = selectedProductId.value
  selectedNode.value = null
}

defineExpose({ selectedProductId, tree, changes, displayNode, onNodeClick, onProductChange })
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
.card-title {
  font-weight: 600;
  color: #303133;
}
.tree-card,
.detail-card {
  margin-bottom: 14px;
}
.node-title {
  margin-bottom: 10px;
  font-size: 15px;
  font-weight: 600;
  color: #303133;
}
.kind-tag {
  margin-left: 8px;
}
.timeline-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.change-no {
  font-weight: 600;
  color: #303133;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
