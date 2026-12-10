<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="820px"
    append-to-body
    destroy-on-close
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
  >
    <div class="die-picker-current">
      <span class="die-picker-current-label">已选刀模</span>
      <template v-if="selected">
        <span class="die-picker-current-no">{{ selected.dieNo }}</span>
        <span v-if="selected.dieName" class="die-picker-current-name">{{ selected.dieName }}</span>
        <span class="die-picker-current-location">{{ selected.location || '未填写位置' }}</span>
        <el-tag :type="DieStatusEnum.getTagProps(selected.status ?? '').type" size="small">{{
          DieStatusEnum.getLabel(selected.status ?? '')
        }}</el-tag>
      </template>
      <span v-else class="die-picker-hint">未选择，在下方列表点选一把刀模</span>
    </div>

    <div class="die-picker-head">
      <el-input
        v-model="keyword"
        placeholder="刀模编号 / 名称 / 位置"
        clearable
        style="width: 300px"
        @keyup.enter="onSearch"
        @clear="onSearch"
      >
        <template #append><el-button @click="onSearch">搜索</el-button></template>
      </el-input>
      <span v-if="loading" class="die-picker-hint">正在加载刀模…</span>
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
      <el-table-column width="52" align="center">
        <template #default="{ row }">
          <el-radio
            class="die-picker-radio"
            :model-value="selectedDieNo"
            :value="row.dieNo"
            @change="onPick(row)"
          />
        </template>
      </el-table-column>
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
    <el-pagination
      v-model:current-page="pageNum"
      v-model:page-size="pageSize"
      :total="total"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next"
      size="small"
      class="die-picker-pagination"
      @current-change="search"
      @size-change="onSizeChange"
    />
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :disabled="!selected" @click="confirm">确定</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { engineeringResourceApi } from '@/api/engineering/resource'
import { DieStatusEnum } from '@/enums/engineering/resource'
import { normalizeDieOption, type DieOption } from './diePicker'

const props = withDefaults(
  defineProps<{ modelValue: boolean; title?: string; current?: DieOption | null }>(),
  { title: '关联刀模', current: null }
)
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'pick', die: DieOption): void
}>()

const keyword = ref('')
const rows = ref<DieOption[]>([])
const total = ref(0)
const loading = ref(false)
const selected = ref<DieOption | null>(null)
const selectedDieNo = computed(() => selected.value?.dieNo || '')
const pageNum = ref(1)
const pageSize = ref(20)
let request = 0

async function search() {
  const current = ++request
  loading.value = true
  try {
    const response: any = await engineeringResourceApi.dies({
      keyword: keyword.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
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

function onSearch() {
  pageNum.value = 1
  void search()
}

function onSizeChange() {
  pageNum.value = 1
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

// 打开时带入当前已选刀模（行级或批量的公共值），并回到第一页重新查询。
watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    keyword.value = ''
    selected.value = props.current || null
    pageNum.value = 1
    rows.value = []
    total.value = 0
    void search()
  },
  { immediate: true }
)

// 批量场景下所选行的刀模变化时同步已选值。
watch(
  () => props.current,
  (value) => {
    if (props.modelValue) selected.value = value || null
  }
)
</script>

<style scoped>
.die-picker-current {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  margin-bottom: 12px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
}
.die-picker-current-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.die-picker-current-no {
  font-weight: 600;
}
.die-picker-current-name,
.die-picker-current-location {
  color: var(--el-text-color-regular);
  font-size: 13px;
}
.die-picker-head {
  display: flex;
  align-items: center;
  gap: 12px;
}
.die-picker-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.die-picker-pagination {
  margin-top: 10px;
  justify-content: flex-end;
}
</style>
