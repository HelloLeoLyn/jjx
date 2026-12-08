<template>
  <el-table :data="rows" size="large" border row-key="key" class="create-style-table">
    <el-table-column label="名称" min-width="165">
      <template #default="{ row }">
        <el-tag v-if="row.styleId" size="large" type="info">库中复制</el-tag>
        <el-input v-model="row.name" size="large" placeholder="必填，例如：覆黑" />
      </template>
    </el-table-column>
    <el-table-column label="色号" min-width="110">
      <template #default="{ row }">
        <el-input v-model="row.colorNo" size="large" placeholder="如 9001" @change="emit('color-change', row)" />
      </template>
    </el-table-column>
    <el-table-column label="历史油墨记录" width="115">
      <template #default="{ row }">
        <el-dropdown
          v-if="row.inkHistory?.length"
          trigger="click"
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
        <span v-else class="ink-history-current" :title="row.inkNo || ''">{{ row.inkNo || '—' }}</span>
      </template>
    </el-table-column>
    <el-table-column label="印法" min-width="110">
      <template #default="{ row }">
        <el-select popper-class="film-input-options" v-model="row.printMethod" size="large">
          <el-option label="丝印" value="丝印" />
          <el-option label="柯印" value="柯印" />
          <el-option label="烫金" value="烫金" />
        </el-select>
      </template>
    </el-table-column>
    <el-table-column label="表面效果" min-width="120">
      <template #default="{ row }">
        <el-input v-model="row.surface" size="large" placeholder="哑光/亮光" />
      </template>
    </el-table-column>
    <el-table-column label="目数" min-width="120">
      <template #default="{ row }">
        <el-input-number v-model="row.mesh" size="large" :min="0" :max="10000" controls-position="right" style="width: 100%" />
      </template>
    </el-table-column>
    <el-table-column label="色版图片" width="140" align="center">
      <template #default="{ row }">
        <FilmImageUpload :key="`upload-${row.key}-${row.imageRevision || 0}`" v-model="row.image" compact />
        <el-button v-if="showCrop" link type="primary" size="small" :disabled="!designImage || disabled" @click="emit('crop', row)">从母图裁剪</el-button>
      </template>
    </el-table-column>
    <el-table-column v-if="showActions" label="操作" width="130" align="center">
      <template #default="{ row, $index }">
        <el-button link type="primary" size="large" @click="emit('copy', row)">复制</el-button>
        <el-button link type="danger" size="large" @click="emit('remove', $index)">删除</el-button>
      </template>
    </el-table-column>
  </el-table>
</template>

<script setup lang="ts">
import FilmImageUpload from './FilmImageUpload.vue'
import type { FilmDraftStyle } from '../mock'

/** imageRevision 只用于换 key 重挂载上传组件，跟随页面既有写法存在行对象上。 */
export type FilmStyleEditorRow = FilmDraftStyle & { imageRevision?: number }

/**
 * 新建菲林 / 新建色版行共用的色版行编辑表格（任务码 dev-20261208-135）。
 * 行字段与操作全部交给父级处理：图片读取、历史油墨、母图裁剪、复制删除都不在这里落库。
 */
withDefaults(defineProps<{
  rows: FilmStyleEditorRow[]
  designImage?: string
  disabled?: boolean
  showActions?: boolean
  showCrop?: boolean
}>(), { designImage: '', disabled: false, showActions: true, showCrop: true })

const emit = defineEmits<{
  copy: [row: FilmStyleEditorRow]
  remove: [index: number]
  crop: [row: FilmStyleEditorRow]
  'color-change': [row: FilmStyleEditorRow]
  ink: [row: FilmStyleEditorRow, inkNo: string]
}>()
</script>

<style scoped>
.create-style-table { width: 100%; min-width: 0; }
.create-style-table :deep(.el-input),
.create-style-table :deep(.el-select),
.create-style-table :deep(.el-input-number) { width: 100%; }
.ink-history-current { display: inline-block; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: middle; }
.ink-history-current.is-pickable { color: var(--el-color-primary); cursor: pointer; }
.muted { color: #909399; font-size: 12px; }
</style>
