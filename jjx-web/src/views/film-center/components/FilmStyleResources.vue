<template>
  <section class="style-resources" :aria-label="label + '明细'">
    <p v-if="loading" role="status">正在加载{{ label }}…</p>
    <div v-else-if="error" role="alert">{{ error }} <el-button link type="primary" @click="load(page)">重试</el-button></div>
    <template v-else-if="data">
      <p class="muted">全部 {{ data.total }} 张 · 可用 {{ data.availableCount }} 张</p>
      <p v-if="!data.total" class="muted">尚无关联{{ label }}</p>
      <el-table v-else :data="data.records" size="small" border>
        <el-table-column prop="no" :label="label + '号'" min-width="150" />
        <el-table-column label="状态" width="105"><template #default="{ row }">
          <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) || row.status }}</el-tag>
        </template></el-table-column>
        <el-table-column v-if="kind === 'COPY'" label="存放位置" min-width="150"><template #default="{ row }">{{ locationText(row) }}</template></el-table-column>
        <el-table-column v-else prop="position" label="印刷位置" min-width="130"><template #default="{ row }">{{ row.position || '未填写' }}</template></el-table-column>
      </el-table>
      <el-pagination v-if="data.total > pageSize" size="small" :current-page="page" :page-size="pageSize" :total="data.total" layout="prev, pager, next, total" @current-change="load" />
    </template>
  </section>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { filmModelApi, type FilmStyleResourcePage } from '@/api/product/film'
import { FilmCopyStatusEnum } from '@/enums/product/film'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'
const props = defineProps<{ styleId: number; kind: 'COPY' | 'PLATE' }>()
const label = computed(() => props.kind === 'COPY' ? '底片' : '网版')
const statusEnum = computed(() => props.kind === 'COPY' ? FilmCopyStatusEnum : ScreenPlateStatusEnum)
const loading = ref(false)
const error = ref('')
const data = ref<FilmStyleResourcePage | null>(null)
const page = ref(1)
const pageSize = 10
let sequence = 0
async function load(target = 1) {
  const current = ++sequence
  page.value = target; data.value = null; error.value = ''; loading.value = true
  try {
    const result = await filmModelApi.styleResources(props.styleId, props.kind, target, pageSize)
    if (current !== sequence) return
    if (!result.data || !Array.isArray(result.data.records)) throw new Error('资源明细返回不完整')
    data.value = result.data
  } catch (cause: any) { if (current === sequence) error.value = cause?.message || `${label.value}加载失败` }
  finally { if (current === sequence) loading.value = false }
}
function locationText(row: FilmStyleResourcePage['records'][number]) {
  const base = [row.locationCode, row.locationName].filter(Boolean).join(' ') || row.location || (row.locationId ? `库位 #${row.locationId}` : '')
  return base ? `${base}${row.slotNo != null ? ` · 小格 ${row.slotNo}` : ''}` : '未登记存放位置'
}
watch(() => [props.styleId, props.kind], () => load(1), { immediate: true })
onBeforeUnmount(() => sequence++)
</script>
<style scoped>
.style-resources { margin-top: 10px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.el-pagination { margin-top: 10px; justify-content: flex-end; }
</style>
