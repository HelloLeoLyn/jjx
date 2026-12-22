<template>
  <el-image
    v-if="url"
    :src="url"
    :preview-src-list="[url]"
    preview-teleported
    fit="contain"
    :class="['style-preview', { 'style-preview-large': large }]"
  >
    <template #error><span class="preview-empty">图片加载失败</span></template>
  </el-image>
  <span v-else class="preview-empty" :title="error">{{
    loading ? '加载中' : error || (styleId ? '无图片' : '未关联')
  }}</span>
</template>
<script lang="ts">
const detailRequests = new Map<number, Promise<number>>()
</script>
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi } from '@/api/product/film'
const props = defineProps<{
  styleId?: number
  imageFileId?: number | null
  snapshot?: string | null
  frozen?: boolean
  large?: boolean
}>()
const fileId = ref(0)
const loading = ref(false)
const error = ref('')
const url = computed(() => (fileId.value ? attachmentApi.downloadUrl(fileId.value) : ''))
let generation = 0
watch(
  () => [props.styleId, props.imageFileId, props.snapshot, props.frozen],
  async () => {
    const current = ++generation
    fileId.value = 0
    loading.value = false
    error.value = ''
    let snapshotImage = 0
    let snapshotImageKnown = false
    try {
      const styles = JSON.parse(props.snapshot || '{}')?.styles || []
      const style = styles.find((style: any) => Number(style.styleId) === props.styleId)
      snapshotImageKnown = !!style && Object.prototype.hasOwnProperty.call(style, 'imageFileId')
      snapshotImage = Number(style?.imageFileId) || 0
    } catch {
      /* 历史无图片快照保持占位，不修改记录。 */
    }
    if (props.frozen) {
      fileId.value = snapshotImage
      return
    }
    if (props.imageFileId !== undefined) {
      fileId.value = Number(props.imageFileId) || 0
      return
    }
    fileId.value = snapshotImage
    if (snapshotImageKnown) return
    if (fileId.value || !props.styleId) return
    const id = props.styleId
    loading.value = true
    try {
      if (!detailRequests.has(id))
        detailRequests.set(
          id,
          filmModelApi
            .styleDetail(id)
            .then((result) => Number(result.data?.imageFileId) || 0)
            .finally(() => {
              detailRequests.delete(id)
            })
        )
      const image = await detailRequests.get(id)!
      if (current === generation) fileId.value = image
    } catch {
      if (current === generation) error.value = '预览加载失败'
    } finally {
      if (current === generation) loading.value = false
    }
  },
  { immediate: true }
)
</script>
<style scoped>
.style-preview {
  width: 54px;
  height: 48px;
  vertical-align: middle;
  background: var(--el-fill-color-lighter);
  border-radius: 4px;
}
.style-preview-large { width: 100%; height: 210px; }
.preview-empty {
  color: var(--el-text-color-placeholder);
  font-size: 12px;
  line-height: 16px;
}
</style>
