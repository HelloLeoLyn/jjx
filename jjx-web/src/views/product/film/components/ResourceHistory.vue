<template>
  <div class="resource-history">
    <el-table :data="rows" v-loading="loading" size="small" border>
      <el-table-column prop="operateTime" label="时间" width="165" />
      <el-table-column prop="actionType" label="动作" width="140" />
      <el-table-column label="状态变化" width="150" align="center">
        <template #default="{ row }">{{ row.beforeStatus || '-' }} → {{ row.afterStatus || '-' }}</template>
      </el-table-column>
      <el-table-column prop="operator" label="操作人" width="110" />
      <el-table-column prop="description" label="说明" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">{{ row.description || '未记录说明' }}</template>
      </el-table-column>
    </el-table>
    <div v-if="total > pageSize" class="pager">
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="prev, pager, next"
        small
        @current-change="load"
      />
    </div>
    <el-empty v-if="!loading && !rows.length" description="暂无操作记录" :image-size="50" />
  </div>
</template>

<script setup lang="ts">
/** 单对象局部操作记录（dev-20261129-007）：按资源类型 + 资源ID 分页读取，不做全链聚合。 */
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { printingHistoryApi } from '@/api/product/film'

const props = defineProps<{ resourceType: string; resourceId?: number | null }>()

const rows = ref<any[]>([])
const loading = ref(false)
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(20)

async function load() {
  if (!props.resourceId) {
    rows.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const result: any = await printingHistoryApi.list({
      resourceType: props.resourceType,
      resourceId: props.resourceId,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    rows.value = []
    total.value = 0
    ElMessage.error(error?.message || '操作记录加载失败')
  } finally {
    loading.value = false
  }
}

watch(() => [props.resourceType, props.resourceId], () => { pageNum.value = 1; void load() }, { immediate: true })
</script>

<style scoped>
.pager { display: flex; justify-content: flex-end; margin-top: 8px; }
</style>
