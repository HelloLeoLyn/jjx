<template>
  <div class="ink-availability" aria-live="polite">
    <span v-if="!colorNo.trim()">请先填写色号，才能核验可用油墨</span>
    <span v-else-if="loading">正在查询可用油墨…</span>
    <div v-else-if="error" role="alert">{{ error }} <el-button link type="primary" @click="load">重试</el-button></div>
    <template v-else>
      <span v-if="!total">色号 {{ colorNo }} 暂无可用油墨罐</span>
      <template v-else>
        <span>色号 {{ colorNo }} 有 {{ total }} 个可用罐（只读核验）</span>
        <ul><li v-for="batch in batches" :key="batch.batchId">{{ batch.tankNo }} · 剩余 {{ batch.remainingGrams }}g</li></ul>
        <small v-if="total > batches.length">当前显示前 {{ batches.length }} 罐，完整清单请到油墨调配查看。</small>
      </template>
    </template>
  </div>
</template>
<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
import { inkBatchApi, type InkBatch } from '@/api/engineering/inkBatch'
const props = defineProps<{ colorNo: string }>()
const batches = ref<InkBatch[]>([]), total = ref(0), loading = ref(false), error = ref('')
let generation = 0
async function load() {
  const current = ++generation, color = props.colorNo.trim()
  batches.value = []; total.value = 0; error.value = ''; loading.value = false
  if (!color) return
  loading.value = true
  try {
    const response = await inkBatchApi.list({ colorNo: color, available: true, pageNum: 1, pageSize: 20 })
    if (current !== generation) return
    if (!response.data) throw new Error('查询未返回可用罐清单')
    batches.value = response.data.records; total.value = response.data.total
  } catch (cause) { if (current === generation) error.value = cause instanceof Error ? cause.message : '油墨核验失败，请重试' }
  finally { if (current === generation) loading.value = false }
}
watch(() => props.colorNo, () => void load(), { immediate: true })
onBeforeUnmount(() => generation++)
</script>
<style scoped>
.ink-availability { flex-basis: 100%; color: var(--el-text-color-secondary); font-size: 12px; }
ul { margin: 4px 0; padding-left: 18px; }
</style>
