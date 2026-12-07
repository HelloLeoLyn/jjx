<template>
  <el-dialog
    :model-value="modelValue"
    title="从样式加载"
    width="980px"
    append-to-body
    destroy-on-close
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
    @open="open"
  >
    <div class="load-toolbar">
      <el-input
        v-model="keyword"
        clearable
        placeholder="搜索样式号 / 名称 / 色号 / 菲林号"
        style="width: 320px"
        @keyup.enter="load"
        @clear="load"
      />
      <el-button :loading="loading" @click="load">查询</el-button>
      <el-button :disabled="loading" @click="selectAll">全选可选</el-button>
      <span class="load-hint">勾选后每个样式生成一道印刷工序；已存在的样式不可选，无档案样式提交时按样式冻结版本</span>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" style="margin-bottom: 8px" />
    <el-alert
      v-if="total > options.length"
      :title="`产品下共 ${total} 个样式，当前最多显示 ${options.length} 个，请用关键字缩小范围`"
      type="info"
      :closable="false"
      style="margin-bottom: 8px"
    />
    <el-table
      ref="tableRef"
      v-loading="loading"
      :data="options"
      border
      size="small"
      max-height="420"
      @selection-change="onSelection"
    >
      <el-table-column type="selection" width="42" :selectable="canSelect" />
      <el-table-column label="样式" min-width="230">
        <template #default="{ row }">
          <span>{{ row.styleNo }} {{ row.name || '' }}</span>
          <el-tag v-if="row.status === StyleStatusEnum.DRAFT.value" size="small" type="info" style="margin-left: 6px"
            >草稿</el-tag
          >
        </template>
      </el-table-column>
      <el-table-column label="菲林档案" min-width="160">
        <template #default="{ row }">{{
          row.filmId ? row.filmNo || `档案#${row.filmId}` : '未挂档案'
        }}</template>
      </el-table-column>
      <el-table-column label="网版" min-width="180">
        <template #default="{ row }">{{ plateText(row) }}</template>
      </el-table-column>
      <el-table-column label="色号 / 目数" width="150">
        <template #default="{ row }">{{ row.colorNo || '-' }} / {{ row.mesh ? row.mesh + '目' : '-' }}</template>
      </el-table-column>
      <el-table-column label="提示" min-width="150">
        <template #default="{ row }">
          <span v-if="isExisting(row)" class="load-warn">路线已有该样式</span>
          <span v-else-if="!row.filmId" class="load-warn">未挂档案（提交时按样式冻结版本）</span>
          <span v-else-if="!row.plateId" class="load-warn">未晒版（可先加载）</span>
        </template>
      </el-table-column>
    </el-table>
    <template #footer>
      <div class="load-footer">
        <span>已选 {{ selected.length }} 个样式</span>
        <div>
          <el-button @click="emit('update:modelValue', false)">取消</el-button>
          <el-button type="primary" :disabled="!selected.length || loading" @click="confirm">加载</el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { filmModelApi } from '@/api/product/film'
import { StyleStatusEnum } from '@/enums/product/film'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'
import { pickChainPerStyle, sortChainsByStyleNo, type PrintChainRow } from './printChain'

const props = defineProps<{
  modelValue: boolean
  productId?: number | null
  existingStyleIds?: number[]
}>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; load: [rows: PrintChainRow[]] }>()

const keyword = ref('')
const loading = ref(false)
const error = ref('')
const options = ref<PrintChainRow[]>([])
const selected = ref<PrintChainRow[]>([])
const total = ref(0)
const tableRef = ref<any>()
const existing = computed(() => props.existingStyleIds || [])

function isExisting(row: PrintChainRow) {
  return existing.value.some((id) => Number(id) === Number(row.styleId))
}

function canSelect(row: PrintChainRow) {
  return !!row.styleId && !isExisting(row)
}

function plateText(row: PrintChainRow) {
  if (!row.plateId) return '未晒版'
  const pending =
    row.plateStatus && row.plateStatus !== ScreenPlateStatusEnum.RELEASED.value
      ? `（${ScreenPlateStatusEnum.getLabel(row.plateStatus)}）`
      : ''
  return `${row.plateNo || `网版#${row.plateId}`}${pending}`
}

function onSelection(rows: PrintChainRow[]) {
  selected.value = rows
}

/** 全选当前可加载行；已存在/缺少样式ID的行不可选。 */
function selectAll() {
  const target = options.value.filter(canSelect)
  target.forEach((row) => tableRef.value?.toggleRowSelection(row, true))
  selected.value = target
}

function open() {
  selected.value = []
  void load()
}

async function load() {
  if (!props.productId) {
    error.value = '请先选择产品'
    return
  }
  loading.value = true
  error.value = ''
  try {
    const response: any = await filmModelApi.styleChains({
      productId: props.productId,
      keyword: keyword.value.trim() || undefined,
      pageNum: 1,
      pageSize: 200,
    })
    const data = response?.data || {}
    total.value = Number(data.total) || 0
    options.value = sortChainsByStyleNo(pickChainPerStyle(data.records || []))
    selected.value = []
  } catch (reason: any) {
    error.value = reason?.message || '样式链查询失败'
  } finally {
    loading.value = false
  }
}

function confirm() {
  if (!selected.value.length) {
    ElMessage.warning('请先勾选要加载的样式')
    return
  }
  emit('load', [...selected.value])
  emit('update:modelValue', false)
}
</script>

<style scoped>
.load-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.load-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.load-warn {
  color: var(--el-color-warning);
  font-size: 12px;
}
.load-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
