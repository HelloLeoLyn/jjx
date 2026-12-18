<template>
  <AppDialog v-model="visible" title="生成结果预览（原型）" width="min(1120px, 95vw)" maximizable>
    <div class="preview-toolbar">
      <div class="preview-toolbar__left">
        <el-checkbox v-model="checkAll" :indeterminate="indeterminate">全选</el-checkbox>
        <span class="preview-count">已选 {{ selectedPaths.length }} / {{ files.length }} 个文件</span>
      </div>
      <div class="preview-toolbar__right">
        <span class="preview-label">同名文件处理</span>
        <el-select v-model="conflictStrategy" size="small" style="width: 130px">
          <el-option value="skip" label="跳过" />
          <el-option value="overwrite" label="覆盖" />
          <el-option value="rename" label="另存" />
        </el-select>
      </div>
    </div>
    <div class="preview-hint">原型未做真实文件冲突检测，这里只演示勾选文件与冲突处理选项。</div>
    <div class="preview-layout">
      <div class="preview-files">
        <div class="preview-files__head">生成文件（{{ files.length }}）</div>
        <div
          v-for="file in files"
          :key="file.path"
          class="file-row"
          :class="{ active: file.path === activeFile?.path }"
        >
          <el-checkbox
            :model-value="selectedPaths.includes(file.path)"
            @change="toggleFile(file.path, $event)"
          />
          <button type="button" class="file-item" @click="activePath = file.path">
            <el-icon><Document /></el-icon>
            <span class="file-item__name">{{ file.name }}</span>
            <el-tag size="small" type="info" effect="plain">{{ file.tag }}</el-tag>
          </button>
        </div>
      </div>
      <div class="preview-code">
        <div class="preview-code__head">
          <code>{{ activeFile?.path }}</code>
        </div>
        <pre v-if="activeFile" class="preview-code__body">{{ activeFile.code }}</pre>
        <el-empty v-else description="暂无可预览文件" />
      </div>
    </div>
    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button
        type="primary"
        :icon="Download"
        :disabled="selectedPaths.length === 0"
        @click="handleGenerate"
      >
        生成并下载（{{ selectedPaths.length }}）
      </el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Document, Download } from '@element-plus/icons-vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import type { GeneratedFile } from '../types'

type ConflictStrategy = 'skip' | 'overwrite' | 'rename'

const props = defineProps<{
  modelValue: boolean
  files: GeneratedFile[]
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'generate', payload: { count: number; strategy: ConflictStrategy }): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const selectedPaths = ref<string[]>([])
const activePath = ref('')
const conflictStrategy = ref<ConflictStrategy>('skip')

const allSelected = computed(
  () => props.files.length > 0 && selectedPaths.value.length === props.files.length,
)
const indeterminate = computed(
  () => selectedPaths.value.length > 0 && selectedPaths.value.length < props.files.length,
)
const checkAll = computed({
  get: () => allSelected.value,
  set: (value: boolean) => {
    selectedPaths.value = value ? props.files.map((file) => file.path) : []
  },
})
const activeFile = computed(
  () => props.files.find((file) => file.path === activePath.value) ?? props.files[0],
)

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    selectedPaths.value = props.files.map((file) => file.path)
    conflictStrategy.value = 'skip'
    const preferred = props.files.find((file) => file.tag === 'Controller') ?? props.files[0]
    activePath.value = preferred?.path ?? ''
  },
)

watch(
  () => props.files,
  (files) => {
    if (!props.modelValue) return
    const valid = new Set(files.map((file) => file.path))
    selectedPaths.value = selectedPaths.value.filter((path) => valid.has(path))
    if (!activeFile.value) activePath.value = files[0]?.path ?? ''
  },
)

function toggleFile(path: string, checked: unknown) {
  if (Boolean(checked)) {
    if (!selectedPaths.value.includes(path)) {
      selectedPaths.value = [...selectedPaths.value, path]
    }
  } else {
    selectedPaths.value = selectedPaths.value.filter((item) => item !== path)
  }
}

function handleGenerate() {
  if (!selectedPaths.value.length) return
  emit('generate', { count: selectedPaths.value.length, strategy: conflictStrategy.value })
}
</script>

<style scoped>
.preview-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 8px;
}

.preview-toolbar__left,
.preview-toolbar__right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.preview-count,
.preview-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.preview-hint {
  margin-bottom: 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.preview-layout {
  display: flex;
  gap: 16px;
  min-height: 460px;
}

.preview-files {
  flex: none;
  width: 330px;
  max-height: 60vh;
  padding-right: 12px;
  overflow: auto;
  border-right: 1px solid var(--el-border-color-lighter);

  &__head {
    margin-bottom: 8px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }
}

.file-row {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 2px 4px;
  border-radius: 6px;

  &.active {
    background: var(--el-color-primary-light-9);
  }
}

.file-item {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 6px;
  min-width: 0;
  padding: 6px 6px;
  font-size: 13px;
  color: var(--el-text-color-regular);
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 6px;

  &:hover {
    background: var(--el-fill-color-light);
  }

  &__name {
    flex: 1;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.preview-code {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;

  &__head {
    margin-bottom: 8px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  &__body {
    flex: 1;
    max-height: 60vh;
    padding: 12px;
    margin: 0;
    overflow: auto;
    font-size: 12px;
    line-height: 1.6;
    white-space: pre;
    background: var(--el-fill-color-lighter);
    border-radius: 6px;
  }
}
</style>
