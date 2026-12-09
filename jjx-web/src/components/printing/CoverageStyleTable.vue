<template>
  <div class="coverage-style-table">
    <el-table :data="rows" size="small" border>
      <el-table-column prop="productLabel" label="产品" min-width="130" />
      <el-table-column prop="styleNo" label="色版号" width="120" />
      <el-table-column prop="name" label="名称" width="110" />
      <el-table-column prop="colorNo" label="色号" width="90" />
      <el-table-column prop="versionLabel" :label="versionLabel" width="90" align="center" />
    </el-table>
    <p v-if="!rows.length" class="muted">{{ emptyText }}</p>
  </div>
</template>

<script setup lang="ts">
import type { CoverageStyleRow } from './coverageStyles'

/**
 * 覆盖色版行只读表：底片详情与网版详情共用同一份列定义（任务码 dev-20261209-032）。
 * 取数与版本回退仍在各自页面完成：底片按 film_copy_style 行版本，网版按 sources[] 快照行版本。
 */
withDefaults(defineProps<{
  rows: CoverageStyleRow[]
  /** 版本列表头：底片详情用「版本」，网版详情用「来源版本」。 */
  versionLabel?: string
  emptyText?: string
}>(), {
  versionLabel: '版本',
  emptyText: '未记录覆盖色版（历史片缺少来源快照）。',
})
</script>

<style scoped>
.muted {
  color: #909399;
  font-size: 12px;
  margin: 6px 0 0;
}
</style>
