<template>
  <div class="ink-input">
    <el-autocomplete
      :model-value="inkNo || ''" :fetch-suggestions="search" :disabled="disabled"
      :aria-label="label" placeholder="选择油墨物料或手工录入" clearable maxlength="300"
      @input="manual" @select="select" @clear="manual('')"
    >
      <template #default="{ item }"><span>{{ item.value }}</span><small>{{ item.specification }}</small></template>
    </el-autocomplete>
    <small v-if="failed" role="alert">查询失败，请重新输入重试</small>
    <small v-else>{{ inkMaterialId ? '已关联油墨物料' : inkNo ? '手工录入' : '未填写油墨，可选择物料或手工补录' }}</small>
  </div>
</template>
<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import { materialApi } from '@/api/inventory/material'
import type { AutocompleteFetchSuggestions } from 'element-plus'
export interface InkValue { inkNo: string; inkMaterialId: number | null }
withDefaults(defineProps<{ inkNo?: string | null; inkMaterialId?: number | null; disabled?: boolean; label?: string }>(), { label: '油墨' })
const emit = defineEmits<{ change: [value: InkValue] }>()
const failed = ref(false)
let generation = 0
const search: AutocompleteFetchSuggestions = (keyword, done) => { void load(keyword, done) }
async function load(keyword: string, done: (items: Record<string, any>[]) => void) {
  const current = ++generation
  failed.value = false
  try {
    const response = await materialApi.search({ keyword, materialMeta: 'INK', pageNum: 1, pageSize: 20 })
    if (current !== generation) return
    done((response.data?.records || []).map(item => ({ ...item, value: `${item.materialName}（${item.materialCode}）` })))
  } catch {
    if (current === generation) { failed.value = true; done([]) }
  }
}
function manual(value: string | number) { emit('change', { inkNo: String(value), inkMaterialId: null }) }
function select(item: Record<string, any>) { emit('change', { inkNo: String(item.value), inkMaterialId: Number(item.materialId) }) }
onBeforeUnmount(() => generation++)
</script>
<style scoped>
.ink-input { min-width: 150px; }
.el-autocomplete { width: 100%; }
small { display: block; font-size: 12px; color: var(--el-text-color-secondary); }
</style>
