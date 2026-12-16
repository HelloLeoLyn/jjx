<template>
  <div class="ink-location-page">
    <aside class="ink-location-tree">
      <div class="tree-toolbar">
        <span class="tree-title">WH-INK 库位</span>
        <el-button link :class="{ active: locationId == null }" @click="clearSelection"
          >全部</el-button
        >
      </div>
      <el-alert v-if="warehouseError" title="油墨仓库位加载失败" type="error" :closable="false" />
      <el-tree
        v-else-if="warehouseId"
        ref="treeRef"
        class="location-tree"
        :props="treeProps"
        :load="loadNode"
        lazy
        node-key="locationId"
        highlight-current
        :expand-on-click-node="false"
        @node-click="onNodeClick"
      >
        <template #default="{ data }">
          <span v-if="data" class="tree-node">
            <span>{{ data.locationName }}</span>
            <span class="tree-code">{{ data.locationCode }}</span>
          </span>
        </template>
      </el-tree>
      <div v-else class="tree-placeholder">加载油墨仓库位中…</div>
    </aside>
    <section class="ink-location-content">
      <InkLocationPanel :location-id="locationId" />
    </section>
  </div>
</template>
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import InkLocationPanel from '@/views/ink/stock/components/InkLocationPanel.vue'
import { inkLocationApi } from '@/api/engineering/inkLocation'
import type { LocationNode } from '@/types/inventory/location'

defineOptions({ name: 'InkLocation' })

type LocationTreeNode = LocationNode & { leaf: boolean }

const warehouseId = ref<number | null>(null)
const warehouseError = ref(false)
const locationId = ref<number | null>(null)
const treeRef = ref<{ setCurrentKey: (key?: number | null) => void } | null>(null)
const treeProps = { label: 'locationName', children: 'children', isLeaf: 'leaf' }

function treeNode(node: LocationNode): LocationTreeNode {
  return { ...node, leaf: !node.hasChildren }
}

async function loadNode(
  node: { level: number; data?: { locationId?: number } },
  resolve: (data: LocationTreeNode[]) => void
) {
  if (!warehouseId.value) {
    resolve([])
    return
  }
  const parentId = node.level === 0 ? null : (node.data?.locationId ?? null)
  try {
    const result = await inkLocationApi.treeChildren(warehouseId.value, parentId)
    resolve((result.data || []).map(treeNode))
  } catch (e: any) {
    ElMessage.error(e?.message || '库位树加载失败')
    resolve([])
  }
}

function onNodeClick(node: LocationNode) {
  locationId.value = node.locationId
}

function clearSelection() {
  locationId.value = null
  treeRef.value?.setCurrentKey(undefined)
}

onMounted(async () => {
  try {
    const result = await inkLocationApi.warehouse()
    warehouseId.value = Number(result.data) || null
  } catch {
    warehouseError.value = true
  }
})
</script>
<style scoped>
.ink-location-page {
  padding: 20px;
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.ink-location-tree {
  width: 300px;
  flex: 0 0 300px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}
.tree-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.tree-title {
  font-weight: 600;
}
.tree-toolbar .active {
  font-weight: 600;
}
.tree-node {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  min-width: 0;
}
.tree-node > span:first-child {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tree-code {
  flex: 0 0 auto;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.tree-placeholder {
  padding: 8px 0;
  color: var(--el-text-color-secondary);
}
.ink-location-content {
  flex: 1;
  min-width: 0;
}
@media (max-width: 900px) {
  .ink-location-page {
    flex-direction: column;
  }
  .ink-location-tree {
    width: 100%;
    flex-basis: auto;
  }
}
</style>
