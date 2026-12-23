<template>
  <div class="version-detail">
    <el-descriptions :column="3" border size="small" class="version-meta">
      <el-descriptions-item label="菲林版本">V{{ detail.versionNo }}</el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag size="small" :type="versionStatusEnum.getTagProps(detail.status).type">
          {{ versionStatusEnum.getLabel(detail.status) }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="行数">{{ detail.styles.length }}</el-descriptions-item>
      <el-descriptions-item label="发布人">{{ publishedByText }}</el-descriptions-item>
      <el-descriptions-item label="发布时间">{{ publishedTimeText }}</el-descriptions-item>
      <el-descriptions-item label="对比基准">{{ compareBaseText }}</el-descriptions-item>
    </el-descriptions>

    <section v-if="designImageId" class="version-design">
      <span class="version-design-label">设计图</span>
      <el-image
        :src="imageUrl(designImageId)"
        :preview-src-list="[imageUrl(designImageId)]"
        preview-teleported
        fit="contain"
        class="version-design-image"
      />
    </section>

    <el-alert
      v-if="compareState === 'first'"
      class="compare-alert"
      type="info"
      :closable="false"
      show-icon
      title="首版，无对比"
      description="该版本是菲林规范的第一个版本，没有上一版可比较。"
    />
    <el-alert
      v-else-if="compareState === 'unavailable'"
      class="compare-alert"
      type="warning"
      :closable="false"
      show-icon
      title="仅显示本版内容"
      description="未取到上一版本内容，本次未做版本差异对比。"
    />
    <section v-else-if="diff && previous" class="version-compare">
      <h4 class="compare-title">相对上一版本 V{{ previous.versionNo }} 的变化</h4>
      <p class="compare-summary">
        新增 {{ diff.added.length }} 行 · 变更 {{ diff.changed.length }} 行 · 移除 {{ diff.removed.length }} 行
      </p>
      <el-alert
        v-if="diffEmpty"
        class="compare-alert"
        type="success"
        :closable="false"
        show-icon
        title="与上一版本一致，无行级变化"
      />

      <div v-if="diff.added.length" class="compare-group" data-group="added">
        <div class="compare-group-title">新增行（{{ diff.added.length }}）</div>
        <el-table :data="diff.added" size="small" border class="compare-table">
          <el-table-column label="色版号" width="140">
            <template #default="{ row }">{{ row.styleNo || '—' }}</template>
          </el-table-column>
          <el-table-column label="名称" min-width="110">
            <template #default="{ row }">{{ row.name || '—' }}</template>
          </el-table-column>
          <el-table-column label="色号" width="90">
            <template #default="{ row }">{{ row.colorNo || '—' }}</template>
          </el-table-column>
          <el-table-column label="印法 / 要求" min-width="140">
            <template #default="{ row }">{{ printDescription(row) }}</template>
          </el-table-column>
          <el-table-column label="色版备注" width="100">
            <template #default="{ row }">{{ row.finish || '—' }}</template>
          </el-table-column>
          <el-table-column label="目数" width="70" align="center">
            <template #default="{ row }">{{ row.mesh ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="图片" width="80" align="center">
            <template #default="{ row }">
              <el-image
                v-if="styleImageId(row.imageFileId)"
                :src="imageUrl(styleImageId(row.imageFileId))"
                :preview-src-list="[imageUrl(styleImageId(row.imageFileId))]"
                preview-teleported
                fit="cover"
                class="style-thumb"
              />
              <span v-else class="muted">无图</span>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div v-if="diff.changed.length" class="compare-group" data-group="changed">
        <div class="compare-group-title">变更行（{{ diff.changed.length }}）</div>
        <div v-for="row in diff.changed" :key="row.styleId" class="changed-row">
          <div class="changed-row-head">
            {{ row.styleNo || `#${row.styleId}` }}<span v-if="row.name"> · {{ row.name }}</span>
          </div>
          <ul class="change-list">
            <li v-for="change in row.changes" :key="change.field" class="change-item">
              <span class="change-label">{{ change.label }}</span>
              <template v-if="change.field === 'imageFileId'">
                <span class="change-images">
                  <el-image
                    v-if="change.beforeImageFileId"
                    :src="imageUrl(change.beforeImageFileId)"
                    :preview-src-list="[imageUrl(change.beforeImageFileId)]"
                    :title="change.before"
                    :alt="`旧图片 ${change.before}`"
                    preview-teleported
                    fit="cover"
                    class="change-thumb"
                  />
                  <span v-else class="muted">无图</span>
                  <span class="change-arrow">→</span>
                  <el-image
                    v-if="change.afterImageFileId"
                    :src="imageUrl(change.afterImageFileId)"
                    :preview-src-list="[imageUrl(change.afterImageFileId)]"
                    :title="change.after"
                    :alt="`新图片 ${change.after}`"
                    preview-teleported
                    fit="cover"
                    class="change-thumb"
                  />
                  <span v-else class="muted">无图</span>
                </span>
              </template>
              <template v-else>
                <span class="change-old">{{ change.before }}</span>
                <span class="change-arrow">→</span>
                <span class="change-new">{{ change.after }}</span>
              </template>
            </li>
          </ul>
        </div>
      </div>

      <div v-if="diff.removed.length" class="compare-group" data-group="removed">
        <div class="compare-group-title">移除行（{{ diff.removed.length }}）</div>
        <el-table :data="diff.removed" size="small" border class="compare-table">
          <el-table-column label="色版号" width="140">
            <template #default="{ row }">{{ row.styleNo || '—' }}</template>
          </el-table-column>
          <el-table-column label="名称" min-width="110">
            <template #default="{ row }">{{ row.name || '—' }}</template>
          </el-table-column>
          <el-table-column label="色号" width="90">
            <template #default="{ row }">{{ row.colorNo || '—' }}</template>
          </el-table-column>
          <el-table-column label="印法 / 要求" min-width="140">
            <template #default="{ row }">{{ printDescription(row) }}</template>
          </el-table-column>
          <el-table-column label="色版备注" width="100">
            <template #default="{ row }">{{ row.finish || '—' }}</template>
          </el-table-column>
          <el-table-column label="目数" width="70" align="center">
            <template #default="{ row }">{{ row.mesh ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="130" align="center">
            <template #default>
              <el-tag size="small" type="danger">已移除/已作废</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </section>

    <h4 class="content-title">本版行清单（{{ detail.styles.length }} 行）</h4>
    <el-table :data="detail.styles" size="small" border class="version-content-table">
      <el-table-column prop="styleNo" label="色版号" width="150" />
      <el-table-column prop="name" label="名称" min-width="120" />
      <el-table-column prop="colorNo" label="色号" width="100" />
      <el-table-column label="印法 / 要求" min-width="140"><template #default="{ row }">{{ printDescription(row) }}</template></el-table-column>
      <el-table-column prop="finish" label="色版备注" width="110" />
      <el-table-column prop="mesh" label="目数" width="80" align="center" />
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { printDescription } from '@/utils/printRequirements'
import { computed } from 'vue'
import { attachmentApi } from '@/api/system/attachment'
import { FilmVersionStatusEnum as versionStatusEnum } from '@/enums/product/film'
import { diffFilmVersionStyles, styleImageId } from './filmVersionDiff'
import type { FilmVersionDetailData, FilmVersionPrevious } from './filmVersionDiff'

/**
 * 版本内容弹窗正文（任务码 dev-20261208-147）。
 * 字段按详情接口 { version, content } 归一后展示；差异由 filmVersionDiff 在前端按 styleId 计算。
 */
const props = defineProps<{
  detail: FilmVersionDetailData
  previous?: FilmVersionPrevious | null
  compareState: 'first' | 'ready' | 'unavailable'
}>()

const isDraft = computed(() => props.detail.status === versionStatusEnum.DRAFT.value)
const designImageId = computed(() => styleImageId(props.detail.designFileId))
const publishedByText = computed(() => (isDraft.value ? '—' : props.detail.publishedBy || '—'))
const publishedTimeText = computed(() => {
  if (isDraft.value) return '未发布'
  return props.detail.publishedTime || '—'
})
const compareBaseText = computed(() => {
  if (props.compareState === 'ready') return `V${props.previous?.versionNo ?? ''}`
  if (props.compareState === 'unavailable') return '上一版内容读取失败'
  return '无（首版）'
})
const diff = computed(() => (props.compareState === 'ready' && props.previous
  ? diffFilmVersionStyles(props.previous.styles, props.detail.styles)
  : null))
const diffEmpty = computed(() => {
  const value = diff.value
  return !!value && value.added.length === 0 && value.changed.length === 0 && value.removed.length === 0
})

function imageUrl(imageFileId: number | null): string {
  const id = styleImageId(imageFileId)
  return id ? attachmentApi.downloadUrl(id) : ''
}
</script>

<style scoped>
.version-detail {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.version-design {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.version-design-label {
  flex: none;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 22px;
}
.version-design-image {
  width: min(520px, 100%);
  max-height: 180px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
}
.compare-alert {
  margin: 0;
}
.version-compare {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.compare-title,
.content-title {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.compare-summary {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.compare-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.compare-group-title {
  font-weight: 600;
  color: var(--el-text-color-regular);
}
.compare-table {
  width: 100%;
}
.changed-row {
  padding: 8px 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
}
.changed-row + .changed-row {
  margin-top: 6px;
}
.changed-row-head {
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.change-list {
  margin: 6px 0 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
}
.change-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}
.change-label {
  color: var(--el-text-color-secondary);
}
.change-old {
  color: var(--el-text-color-secondary);
  text-decoration: line-through;
}
.change-new {
  color: var(--el-color-primary);
}
.change-arrow {
  color: var(--el-text-color-placeholder);
}
.change-images {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.change-thumb {
  width: 36px;
  height: 36px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
}
.style-thumb {
  width: 40px;
  height: 40px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
