<template>
  <el-dialog v-model="visible" title="从油墨调配选择" width="min(900px, 95vw)" append-to-body @closed="generation++">
    <el-form inline @submit.prevent="load(1)">
      <el-form-item label="色号"><el-input v-model="colorNo" clearable /></el-form-item>
      <el-form-item label="罐号"><el-input v-model="keyword" clearable /></el-form-item>
      <el-button :loading="loading" @click="load(1)">查询</el-button>
    </el-form>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-table :data="records" v-loading="loading" border>
      <el-table-column prop="tankNo" label="罐号" /><el-table-column prop="colorNo" label="色号" />
      <el-table-column prop="worker" label="调墨员" /><el-table-column prop="mixedDate" label="日期" />
      <el-table-column prop="remainingGrams" label="剩余(g)" />
      <el-table-column label="操作"><template #default="{ row }"><el-button link :disabled="loading" @click="choose(row)">选择</el-button></template></el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :page-size="20" :total="total" layout="prev, pager, next" @current-change="load" />
  </el-dialog>
</template>
<script setup lang="ts">
import { ref, onBeforeUnmount } from 'vue'
import { inkBatchApi, type InkBatch } from '@/api/engineering/inkBatch'
import { InkBatchStatusEnum } from '@/enums/product/inkBatch'
const emit = defineEmits<{ select: [value: InkBatch] }>()
const visible = ref(false), loading = ref(false), error = ref(''), colorNo = ref(''), keyword = ref('')
const records = ref<InkBatch[]>([]), total = ref(0), page = ref(1)
let generation = 0
async function load(value = 1) {
  page.value = value
  const current = ++generation
  loading.value = true; error.value = ''; records.value = []
  try {
    const response = await inkBatchApi.list({ colorNo: colorNo.value, keyword: keyword.value, available: true, pageNum: value, pageSize: 20 })
    if (current !== generation || !visible.value) return
    if (!response.data) throw new Error('查询未返回调配清单')
    records.value = response.data.records; total.value = response.data.total
  } catch (cause) { if (current === generation) error.value = cause instanceof Error ? cause.message : '查询失败，请重试' }
  finally { if (current === generation) loading.value = false }
}
async function choose(row: InkBatch) {
  const current = ++generation; loading.value = true
  try {
    const response = await inkBatchApi.detail(row.batchId)
    if (current !== generation || !visible.value) return
    if (!response.data || response.data.status !== InkBatchStatusEnum.AVAILABLE.value || Number(response.data.remainingGrams) <= 0) throw new Error('该罐已不可用，请重新查询后选择')
    emit('select', response.data); visible.value = false
  } catch (cause) { if (current === generation) error.value = cause instanceof Error ? cause.message : '读取失败，请重试' }
  finally { if (current === generation) loading.value = false }
}
function open(color = '') { colorNo.value = color; keyword.value = ''; visible.value = true; void load(1) }
onBeforeUnmount(() => generation++)
defineExpose({ open })
</script>
