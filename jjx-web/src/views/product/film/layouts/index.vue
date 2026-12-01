<template>
  <div class="app-container film-layouts">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="菲林号 / 备注" style="width: 220px" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 140px">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="已出片" value="ISSUED" />
            <el-option label="已停用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-switch v-model="showSample" active-text="显示示例行" @change="applyFilter" />
        </el-form-item>
      </el-form>
      <div class="tip">
        拼版数据后端尚未建表（任务 dev-20261201-005）；本页先确认列表形态，示例行仅用于看效果。
      </div>
    </el-card>

    <el-card shadow="never">
      <el-table :data="filtered" border stripe size="small" v-loading="loading">
        <el-table-column prop="filmNo" label="菲林号" width="160" />
        <el-table-column prop="name" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="含图案数" width="100" align="center">
          <template #default="{ row }">{{ row.patternCount }}</template>
        </el-table-column>
        <el-table-column label="已出片数" width="100" align="center">
          <template #default="{ row }">{{ row.copyCount }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作" width="160" align="center">
          <template #default>
            <el-button link type="primary" size="small" disabled>编辑</el-button>
            <el-button link type="success" size="small" disabled>出片</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!filtered.length" description="暂无拼版数据（后端未建表）" />
    </el-card>
  </div>
</template>

<script setup lang="ts">
/** 菲林拼版列表（dev-20261201-003，前端先行预览版）。 */
import { computed, ref } from 'vue'

defineOptions({ name: 'FilmLayouts' })

const keyword = ref('')
const status = ref('')
const showSample = ref(false)
const loading = ref(false)

const sampleRows = [
  { filmNo: 'FLM-2612-001', name: 'YL1025 拼版（示例）', patternCount: 9, copyCount: 2, status: 'ISSUED', remark: '示例数据，仅看形态' },
  { filmNo: 'FLM-2612-002', name: 'YL001 拼版（示例）', patternCount: 4, copyCount: 0, status: 'DRAFT', remark: '示例数据，仅看形态' },
]

const filtered = computed(() => {
  const rows = showSample.value ? sampleRows : []
  const kw = keyword.value.trim().toLowerCase()
  return rows.filter((row) => {
    if (status.value && row.status !== status.value) return false
    if (!kw) return true
    return [row.filmNo, row.name, row.remark].some((v) => String(v).toLowerCase().includes(kw))
  })
})

function applyFilter() {
  // 计算属性自动刷新
}

function statusLabel(value?: string) {
  if (value === 'DRAFT') return '草稿'
  if (value === 'ISSUED') return '已出片'
  if (value === 'DISABLED') return '已停用'
  return value || '-'
}
function statusTag(value?: string) {
  if (value === 'ISSUED') return 'success'
  if (value === 'DISABLED') return 'info'
  return 'warning'
}
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.tip { color: #909399; font-size: 12px; }
</style>
