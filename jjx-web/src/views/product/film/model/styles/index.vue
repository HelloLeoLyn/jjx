<template>
  <div class="app-container film-styles">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="样式编号 / 名称 / 色号" style="width: 240px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button type="success" :icon="Plus" @click="openCreate">新增样式</el-button>
          <el-button
            v-hasPermi="['engineering:film:edit']"
            type="primary"
            plain
            :loading="batchEnabling"
            :disabled="!selectedRows.length || batchEnabling"
            @click="batchEnable"
          >
            批量启用{{ selectedRows.length ? `（已选 ${selectedRows.length}）` : '' }}
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table
        ref="tableRef"
        :data="rows"
        v-loading="loading"
        border
        stripe
        size="small"
        row-key="styleId"
        @selection-change="onSelectionChange"
      >
        <el-table-column type="selection" width="44" align="center" :selectable="canEnable" />
        <el-table-column label="图片" width="80" align="center">
          <template #default="{ row }">
            <el-image
              v-if="row.imageFileId"
              :src="attachmentApi.downloadUrl(row.imageFileId)"
              :preview-src-list="[attachmentApi.downloadUrl(row.imageFileId)]"
              preview-teleported
              fit="cover"
              style="width: 44px; height: 44px"
            />
            <span v-else class="muted">无</span>
          </template>
        </el-table-column>
        <el-table-column prop="styleNo" label="样式编号" width="150" />
        <el-table-column prop="name" label="名称" min-width="140" show-overflow-tooltip />
        <el-table-column prop="colorNo" label="色号" width="110" />
        <el-table-column label="印法 / 要求" min-width="140"><template #default="{ row }">{{ printDescription(row) }}</template></el-table-column>
        <el-table-column prop="finish" label="色版备注" width="120" show-overflow-tooltip />
        <el-table-column prop="mesh" label="目数" width="80" align="center" />
        <el-table-column label="产品" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.productName || '-' }}</template>
        </el-table-column>
        <el-table-column label="所属菲林" width="100" align="center">
          <template #default="{ row }">{{ row.filmRefCount ?? 0 }} 张</template>
        </el-table-column>
        <el-table-column label="片覆盖" width="80" align="center">
          <template #default="{ row }">{{ row.copyRefCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="网版引用" width="90" align="center">
          <template #default="{ row }">{{ row.plateRefCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" align="center">
          <template #default="{ row }">
            <el-button v-if="row.status !== statusEnum.DISABLED.value" link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status === statusEnum.DRAFT.value || row.status === statusEnum.DISABLED.value"
              v-hasPermi="['engineering:film:edit']"
              link
              type="success"
              size="small"
              @click="changeStatus(row, statusEnum.ACTIVE.value)"
            >
              {{ row.status === statusEnum.DISABLED.value ? '重新启用' : '启用' }}
            </el-button>
            <el-button
              v-if="row.status === statusEnum.ACTIVE.value || row.status === statusEnum.DRAFT.value"
              v-hasPermi="['engineering:film:edit']"
              link
              type="warning"
              size="small"
              @click="changeStatus(row, statusEnum.DISABLED.value)"
            >
              停用
            </el-button>
            <el-button
              v-if="canDelete(row)"
              v-hasPermi="['engineering:film:edit']"
              link type="danger" size="small"
              :loading="removingId === row.styleId" :disabled="removingId !== null"
              @click="removeStyle(row)"
            >删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        style="margin-top: 12px; justify-content: flex-end"
        @current-change="load"
      />
    </el-card>

    <StyleFormDialog ref="styleEditor" @saved="load" />
    <StyleDisableImpactDialog v-model="disableDialog" :style-id="disableStyleId" @applied="load" />
  </div>
</template>

<script setup lang="ts">
import { printDescription } from '@/utils/printRequirements'
/** 印刷样式列表（dev-20261202-003 / 013）：样式是独立对象，可被多张菲林复用；可挂图片、产品与菲林。 */
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { filmModelApi } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'
import { StyleStatusEnum } from '@/enums/product/film'
import StyleFormDialog from '../components/StyleFormDialog.vue'
import StyleDisableImpactDialog from '@/components/printing/StyleDisableImpactDialog.vue'

defineOptions({ name: 'FilmStyles' })

const statusEnum = StyleStatusEnum
const keyword = ref('')
const loading = ref(false)
const removingId = ref<number | null>(null)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)

const styleEditor = ref<InstanceType<typeof StyleFormDialog> | null>(null)
const disableDialog = ref(false)
const disableStyleId = ref<number | null>(null)
const tableRef = ref<any>(null)
const selectedRows = ref<any[]>([])
const batchEnabling = ref(false)

async function load() {
  loading.value = true
  try {
    const result: any = await filmModelApi.styles({ keyword: keyword.value.trim() || undefined, pageNum: pageNum.value, pageSize: pageSize.value })
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
    tableRef.value?.clearSelection()
  } catch (error: any) {
    rows.value = []
    ElMessage.error(error?.message || '样式加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  pageNum.value = 1
  load()
}

function openCreate() { styleEditor.value?.openCreate() }
function copyAsNew(row: any) { styleEditor.value?.copyAsNew(row) }
async function openEdit(row: any) { await styleEditor.value?.openEdit(row) }

async function changeStatus(row: any, target: 'ACTIVE' | 'DISABLED') {
  if (target === statusEnum.DISABLED.value) {
    // 停用前先出影响确认（dev-20261202-017）：五组关联对象逐项处置。
    disableStyleId.value = Number(row.styleId)
    disableDialog.value = true
    return
  }
  try {
    await ElMessageBox.confirm(`启用后将锁定样式内容，确定启用「${row.styleNo} ${row.name}」？`, '启用样式', {
      type: 'warning', confirmButtonText: '启用', cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await filmModelApi.activateStyle(Number(row.styleId), { expectedRevision: Number(row.revision) })
    ElMessage.success('已启用')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '启用失败')
  }
}

/** 只有草稿和已停用的样式可启用，已启用的行不可勾选（批量入口同口径）。 */
function canEnable(row: any) {
  return row.status === statusEnum.DRAFT.value || row.status === statusEnum.DISABLED.value
}

function onSelectionChange(selection: any[]) {
  selectedRows.value = selection
}

/** 批量启用：逐条串行调用单条启用接口，单条失败不影响其他条目。 */
async function batchEnable() {
  const rows = [...selectedRows.value]
  if (!rows.length || batchEnabling.value) return
  try {
    await ElMessageBox.confirm(
      `将启用选中的 ${rows.length} 个样式；启用后样式内容锁定，单条失败不影响其他条目。`,
      '批量启用',
      { type: 'warning', confirmButtonText: '批量启用', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  batchEnabling.value = true
  const failed: string[] = []
  try {
    for (const row of rows) {
      try {
        await filmModelApi.activateStyle(Number(row.styleId), { expectedRevision: Number(row.revision) })
      } catch (error: any) {
        failed.push(`${row.styleNo || row.styleId}：${error?.message || '启用失败'}`)
      }
    }
  } finally {
    batchEnabling.value = false
  }
  if (failed.length) {
    ElMessage.warning(`批量启用完成：成功 ${rows.length - failed.length} 条，失败 ${failed.length} 条（${failed.slice(0, 3).join('；')}${failed.length > 3 ? ' 等' : ''}）`)
  } else {
    ElMessage.success(`已启用 ${rows.length} 个样式`)
  }
  selectedRows.value = []
  await load()
}

function canDelete(row: any) {
  return row.status === statusEnum.DRAFT.value
    && Number(row.filmRefCount || 0) === 0
    && Number(row.copyRefCount || 0) === 0
    && Number(row.plateRefCount || 0) === 0
}

async function removeStyle(row: any) {
  if (removingId.value !== null || !canDelete(row)) return
  removingId.value = Number(row.styleId)
  try {
    try {
      await ElMessageBox.confirm(`确定删除草稿样式“${row.styleNo} ${row.name}”？删除后无法恢复。`, '删除样式', { type: 'warning' })
    } catch {
      return
    }
    try {
      await filmModelApi.deleteStyle(Number(row.styleId), Number(row.revision))
      ElMessage.success('样式已删除')
      if (rows.value.length === 1 && pageNum.value > 1) pageNum.value--
      await load()
    } catch (error: any) {
      ElMessage.error(error?.message || '样式删除失败')
    }
  } finally {
    removingId.value = null
  }
}


onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.muted { color: #c0c4cc; font-size: 12px; }
</style>
