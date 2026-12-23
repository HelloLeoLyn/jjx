<template>
  <span class="design-preview-entry">
    <span v-if="pending" class="design-placeholder">设计图加载中…</span>
    <span v-else-if="unavailable" class="design-placeholder">设计图暂不可用</span>
    <template v-else-if="imageId">
      <el-button link type="primary" :loading="loading" @click="openDesign">查看设计图</el-button>
      <span v-if="error" role="alert" class="design-error">
        {{ error }}
        <el-button link type="primary" @click="openDesign">重试</el-button>
      </span>
    </template>
    <span v-else class="design-placeholder">暂无设计图</span>
  </span>
  <el-image-viewer
    v-if="viewerVisible"
    :url-list="viewerList"
    :initial-index="viewerIndex"
    :infinite="false"
    :aria-label="title"
    teleported
    @close="closePreview"
  >
    <template #default><div class="design-preview-title">{{ title }}</div></template>
    <template #viewer-error>
      <div role="alert" class="design-viewer-error">
        设计图加载失败
        <el-button @click="openDesign">重试</el-button>
      </div>
    </template>
  </el-image-viewer>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useAttachmentPreview } from '@/components/attachment/useAttachmentPreview'
import { renderFile, type FileImage } from '@/components/product/productFilePreviewUtils'
import { styleImageId } from './filmVersionDiff'

const props = withDefaults(defineProps<{
  fileId?: number | null
  contextKey: string
  title?: string
  pending?: boolean
  unavailable?: boolean
}>(), { title: '设计图', pending: false, unavailable: false })
const imageId = computed(() => styleImageId(props.fileId))
const loading = ref(false)
const error = ref('')
const { viewerVisible, viewerList, viewerIndex, preview, close } = useAttachmentPreview()
let generation = 0
let images: FileImage[] = []

function release(pages: FileImage[]) {
  pages.forEach((page) => URL.revokeObjectURL(page.url))
}
function closePreview() {
  generation += 1
  close()
  viewerList.value = []
  release(images)
  images = []
  loading.value = false
}
function reset() {
  closePreview()
  error.value = ''
}
watch(() => [props.contextKey, props.fileId, props.pending, props.unavailable], reset, { flush: 'sync' })
onBeforeUnmount(reset)

async function openDesign() {
  const id = imageId.value
  if (!id || props.pending || props.unavailable) return
  reset()
  const current = ++generation
  loading.value = true
  try {
    const pages = await renderFile({ id, kind: 'image' })
    if (current !== generation) { release(pages); return }
    if (!pages.length) throw new Error('设计图内容为空')
    images = pages
    const row = { id, fileType: 'image/*' }
    preview([row], row, () => pages[0].url)
  } catch {
    if (current === generation) error.value = '设计图加载失败，请重试'
  } finally {
    if (current === generation) loading.value = false
  }
}
</script>

<style scoped>
.design-preview-entry { display: inline-flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.design-placeholder { color: var(--el-text-color-secondary); }
.design-error { color: var(--el-color-danger); font-size: 12px; }
.design-preview-title { position: absolute; top: 20px; left: 50%; transform: translateX(-50%); max-width: calc(100% - 140px); color: #fff; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; pointer-events: none; }
.design-viewer-error { color: #fff; display: flex; align-items: center; gap: 12px; }
</style>
