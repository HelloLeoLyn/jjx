<template>
  <section v-if="entries.length" class="history-section">
    <el-collapse>
      <el-collapse-item :title="`修改履历 · ${entries.length} 条`" name="history">
        <ol class="history-list">
          <li v-for="(entry, index) in displayEntries" :key="index" class="history-entry">
            <div class="history-meta">
              <strong>{{ entry.by || '未记录操作人' }}</strong
              ><time>{{ entry.at?.replace('T', ' ').replace(/\.\d+$/, '') || '未记录时间' }}</time>
            </div>
            <p class="history-reason">
              {{ entry.reason || (!entry.before && entry.after ? '新建调配' : '未填写原因') }}
            </p>
            <div
              v-if="entry.changes.length"
              class="history-diff"
              role="table"
              aria-label="变更前后"
            >
              <div class="diff-row diff-heading" role="row">
                <span>变更项</span><span>变更前</span><span>变更后</span>
              </div>
              <div
                v-for="(change, changeIndex) in entry.changes"
                :key="changeIndex"
                class="diff-row"
                role="row"
              >
                <strong>{{ change.field }}</strong
                ><span>{{ change.before }}</span
                ><span>{{ change.after }}</span>
              </div>
            </div>
            <p v-else class="history-empty">
              {{ entry.before || entry.after ? '本次记录无字段变化' : '此历史记录未保存变更快照' }}
            </p>
          </li>
        </ol>
      </el-collapse-item>
    </el-collapse>
  </section>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import type { InkBatch } from '@/api/engineering/inkBatch'
import { batchHistoryChanges } from '../batchPresentation'
const props = defineProps<{ entries: NonNullable<InkBatch['history']> }>()
const displayEntries = computed(() =>
  [...props.entries]
    .reverse()
    .map((entry) => ({ ...entry, changes: batchHistoryChanges(entry.before, entry.after) }))
)
</script>
<style scoped>
.history-section {
  margin-top: 20px;
}
.history-list {
  list-style: none;
  margin: 0;
  padding: 0;
}
.history-entry {
  padding: 16px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.history-entry:last-child {
  border-bottom: 0;
}
.history-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.history-meta time,
.history-empty {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.history-reason {
  color: var(--el-text-color-regular);
  margin: 8px 0 12px;
  white-space: pre-wrap;
}
.history-diff {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  overflow: hidden;
}
.diff-row {
  display: grid;
  grid-template-columns: minmax(90px, 1fr) minmax(0, 3fr) minmax(0, 3fr);
  border-top: 1px solid var(--el-border-color-lighter);
}
.diff-row:first-child {
  border-top: 0;
}
.diff-row > * {
  padding: 8px 12px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.diff-heading {
  background: var(--el-fill-color-light);
  color: var(--el-text-color-secondary);
}
@media (max-width: 600px) {
  .diff-row {
    grid-template-columns: 80px minmax(0, 1fr) minmax(0, 1fr);
  }
  .diff-row > * {
    padding: 6px;
  }
}
</style>
