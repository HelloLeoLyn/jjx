<template>
  <el-table :data="rows" size="large" border row-key="key" class="create-style-table">
    <el-table-column label="预览" width="76" align="center">
      <template #default="{ row }">
        <div v-if="row.image" class="style-image-preview">
          <el-image
            :src="row.image"
            :preview-src-list="[row.image]"
            preview-teleported
            fit="contain"
            class="style-thumb"
          />
        </div>
        <span v-else class="muted">未上传</span>
      </template>
    </el-table-column>
    <el-table-column label="名称" min-width="165">
      <template #default="{ row }">
        <el-tag v-if="row.styleId" size="large" type="info">库中复制</el-tag>
        <el-input
          v-model="row.name"
          size="large"
          :disabled="disabled"
          placeholder="必填，例如：覆黑"
        />
      </template>
    </el-table-column>
    <el-table-column label="色号" min-width="110">
      <template #default="{ row }">
        <el-input
          v-model="row.colorNo"
          size="large"
          :disabled="disabled"
          placeholder="如 9001"
          @change="emit('color-change', row)"
        />
      </template>
    </el-table-column>
    <el-table-column label="历史油墨记录" width="115">
      <template #default="{ row }">
        <el-dropdown
          v-if="row.inkHistory?.length"
          trigger="click"
          :disabled="disabled"
          popper-class="film-ink-history-popover"
          @command="emit('ink', row, $event)"
        >
          <span class="ink-history-current is-pickable" :title="row.inkNo || ''">
            {{ row.inkNo || '选择' }}
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-for="item in row.inkHistory"
                :key="`${item.batchId}-${item.inkNo}`"
                :command="item.inkNo"
              >
                <span class="ink-history-name">{{ item.inkNo }}</span>
                <span class="ink-history-meta">{{ item.usedAt }}</span>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <span v-else-if="row.inkLoading" class="muted">…</span>
        <span v-else class="ink-history-current" :title="row.inkNo || ''">{{
          row.inkNo || '—'
        }}</span>
      </template>
    </el-table-column>
    <el-table-column label="印法" min-width="110">
      <template #default="{ row }">
        <el-select
          popper-class="film-input-options"
          v-model="row.printMethod"
          size="large"
          :disabled="disabled"
        >
          <el-option label="丝印" value="丝印" />
          <el-option label="柯印" value="柯印" />
          <el-option label="烫金" value="烫金" />
        </el-select>
      </template>
    </el-table-column>
    <el-table-column label="表面效果" min-width="120">
      <template #default="{ row }">
        <el-input v-model="row.surface" size="large" :disabled="disabled" placeholder="哑光/亮光" />
      </template>
    </el-table-column>
    <el-table-column label="目数" min-width="120">
      <template #default="{ row }">
        <el-input-number
          v-model="row.mesh"
          size="large"
          :min="0"
          :max="10000"
          :disabled="disabled"
          controls-position="right"
          style="width: 100%"
        />
      </template>
    </el-table-column>
    <el-table-column label="操作" width="200" align="center">
      <template #default="{ row, $index }">
        <FilmStyleImageActions
          :key="`image-${row.key}-${row.imageRevision || 0}`"
          :model-value="row.image"
          :disabled="disabled"
          :can-crop="showCrop && Boolean(designImage)"
          @update:model-value="row.image = $event"
          @preview="previewImage = row.image"
          @remove="emit('remove-image', row)"
          @crop="emit('crop', row)"
        />
        <template v-if="showActions">
          <el-button
            link
            type="primary"
            size="small"
            :disabled="disabled"
            @click="emit('copy', row)"
            >复制</el-button
          >
          <el-button
            link
            type="danger"
            size="small"
            :disabled="disabled"
            @click="emit('remove', $index)"
            >删行</el-button
          >
        </template>
      </template>
    </el-table-column>
  </el-table>
  <el-image-viewer
    v-if="previewImage"
    :url-list="[previewImage]"
    teleported
    @close="previewImage = ''"
  />
</template>

<script setup lang="ts">
import { ref } from 'vue'
import FilmStyleImageActions from './FilmStyleImageActions.vue'
import type { FilmDraftStyle } from '../mock'

/** imageRevision 只用于换 key 重挂载图片操作组件，跟随页面既有写法存在行对象上。 */
export type FilmStyleEditorRow = FilmDraftStyle & { imageRevision?: number }

/**
 * 新建菲林 / 新建色版行共用的色版行编辑表格（任务码 dev-20261208-135）。
 * 任务码 dev-20261208-141：图片预览列只读；上传/换图/预览/删除/裁剪收进「图片」单入口菜单，
 * 操作列只保留 图片 / 复制 / 删行。行字段与操作全部交给父级处理，不在这里落库。
 */
withDefaults(
  defineProps<{
    rows: FilmStyleEditorRow[]
    designImage?: string
    disabled?: boolean
    showActions?: boolean
    showCrop?: boolean
  }>(),
  { designImage: '', disabled: false, showActions: true, showCrop: true }
)

const emit = defineEmits<{
  copy: [row: FilmStyleEditorRow]
  remove: [index: number]
  'remove-image': [row: FilmStyleEditorRow]
  crop: [row: FilmStyleEditorRow]
  'color-change': [row: FilmStyleEditorRow]
  ink: [row: FilmStyleEditorRow, inkNo: string]
}>()

const previewImage = ref('')
</script>

<style scoped>
.create-style-table {
  width: 100%;
  min-width: 0;
}
/* 操作列的图片菜单浮层不能被单元格裁掉。 */
.create-style-table :deep(.el-table__cell),
.create-style-table :deep(.cell) {
  overflow: visible;
}
.create-style-table :deep(.el-input),
.create-style-table :deep(.el-select),
.create-style-table :deep(.el-input-number) {
  width: 100%;
}
.ink-history-current {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}
.ink-history-current.is-pickable {
  color: var(--el-color-primary);
  cursor: pointer;
}
.style-image-preview {
  position: relative;
  width: 48px;
  height: 48px;
  margin: 0 auto;
}
.style-thumb {
  width: 48px;
  height: 48px;
  border-radius: 4px;
  border: 1px solid var(--el-border-color-light);
}
.style-thumb-remove {
  position: absolute;
  top: -7px;
  right: -7px;
  width: 18px;
  height: 18px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: var(--el-color-danger);
  color: #fff;
  font-size: 13px;
  line-height: 18px;
  cursor: pointer;
}
.style-thumb-remove:hover {
  background: var(--el-color-danger-dark-2);
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
