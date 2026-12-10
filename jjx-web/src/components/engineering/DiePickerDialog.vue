<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="760px"
    append-to-body
    destroy-on-close
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
    @open="onOpen"
  >
    <div class="die-picker-head">
      <el-input
        v-model="keyword"
        placeholder="刀模编号 / 名称 / 位置"
        clearable
        style="width: 300px"
        @keyup.enter="search"
        @clear="search"
      >
        <template #append><el-button @click="search">搜索</el-button></template>
      </el-input>
      <span v-if="loading" class="die-picker-hint">正在加载刀模…</span>
      <span v-else-if="total > rows.length" class="die-picker-hint"
        >共 {{ total }} 条，仅显示前 {{ rows.length }} 条，请用搜索缩小范围</span
      >
    </div>
    <el-table
      :data="rows"
      size="small"
      border
      highlight-current-row
      style="margin-top: 8px"
      @current-change="onPick"
      @row-dblclick="onPickAndConfirm"
    >
      <el-table-column prop="dieNo" label="编号" width="150" show-overflow-tooltip />
      <el-table-column prop="dieName" label="名称" min-width="180" show-overflow-tooltip />
      <el-table-column prop="location" label="位置" min-width="150" show-overflow-tooltip />
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          <el-tag :type="DieStatusEnum.getTagProps(row.status).type" size="small">{{
            DieStatusEnum.getLabel(row.status)
          }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :disabled="!selected" @click="confirm">确定</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { engineeringResourceApi } from '@/api/engineering/resource'
import { DieStatusEnum } from '@/enums/engineering/resource'
import { normalizeDieOption, type DieOption } from './diePicker'

withDefaults(defineProps<{ modelValue: boolean; title?: string }>(), { title: '关联刀模' })
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'pick', die: DieOption): void
}>()

const keyword = ref('')
const rows = ref<DieOption[]>([])
const total = ref(0)
const loading = ref(false)
const selected = ref<DieOption | null>(null)
let request = 0

async function search() {
  const current = ++request
  loading.value = true
  try {
    const response: any = await engineeringResourceApi.dies({
      keyword: keyword.value || undefined,
      pageNum: 1,
      pageSize: 50,
    })
    if (current !== request) return
    const records = response?.data?.records
    total.value = Number(response?.data?.total || 0)
    rows.value = Array.isArray(records)
      ? records.map(normalizeDieOption).filter((row): row is DieOption => !!row)
      : []
  } catch (error) {
    if (current === request) {
      rows.value = []
      total.value = 0
      ElMessage.error(error instanceof Error ? error.message : '刀模加载失败')
    }
  } finally {
    if (current === request) loading.value = false
  }
}

function onOpen() {
  keyword.value = ''
  rows.value = []
  total.value = 0
  selected.value = null
  void search()
}

function onPick(row: DieOption | null) {
  selected.value = row
}

function onPickAndConfirm(row: DieOption | null) {
  if (!row) return
  selected.value = row
  confirm()
}

function confirm() {
  if (!selected.value) return
  emit('pick', { ...selected.value })
  emit('update:modelValue', false)
}
</script>

<style scoped>
.die-picker-head {
  display: flex;
  align-items: center;
  gap: 12px;
}
.die-picker-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
