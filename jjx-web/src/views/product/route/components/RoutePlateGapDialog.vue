<template>
  <el-dialog
    :model-value="modelValue"
    title="待晒版汇总"
    width="1080px"
    append-to-body
    destroy-on-close
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
    @open="load"
  >
    <div class="gap-toolbar">
      <el-input
        v-model="keyword"
        clearable
        placeholder="搜索产品编码/名称/路线编码"
        style="width: 320px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-button :loading="loading" @click="load">查询</el-button>
      <span class="gap-hint">只统计当前已批准路线；有档案但无可用网版的样式会列出</span>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" style="margin-bottom: 8px" />
    <el-table v-loading="loading" :data="rows" border size="small" max-height="440">
      <el-table-column label="产品" min-width="180">
        <template #default="{ row }">{{ row.productCode }} {{ row.productName || '' }}</template>
      </el-table-column>
      <el-table-column label="路线" min-width="180">
        <template #default="{ row }"
          >{{ row.routingCode }}<span v-if="row.routingVersion"> / {{ row.routingVersion }}</span></template
        >
      </el-table-column>
      <el-table-column label="工序" min-width="150" prop="processName" />
      <el-table-column label="样式" min-width="220">
        <template #default="{ row }">{{ row.styleNo }} {{ row.styleName || '' }}</template>
      </el-table-column>
      <el-table-column label="菲林档案" min-width="150">
        <template #default="{ row }">{{ row.filmNo || '—' }}</template>
      </el-table-column>
      <el-table-column label="缺口" width="140">
        <template #default="{ row }">
          <el-tag :type="row.state === 'NO_PLATE' ? 'danger' : 'warning'" size="small">{{
            stateLabel(row.state)
          }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
    <p v-if="total > rows.length" class="gap-more">
      共 {{ total }} 项，当前显示 {{ rows.length }} 项，请用关键字缩小范围。
    </p>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { filmModelApi } from '@/api/product/film'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()

const keyword = ref('')
const loading = ref(false)
const error = ref('')
const rows = ref<any[]>([])
const total = ref(0)

function stateLabel(state: string) {
  return state === 'NO_PLATE' ? '未晒版' : '有版未放行'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const response: any = await filmModelApi.routePlateGaps({
      keyword: keyword.value.trim() || undefined,
      pageNum: 1,
      pageSize: 100,
    })
    const data = response?.data || {}
    rows.value = data.records || []
    total.value = Number(data.total) || 0
  } catch (reason: any) {
    error.value = reason?.message || '待晒版汇总查询失败'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.gap-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.gap-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.gap-more {
  margin-top: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
