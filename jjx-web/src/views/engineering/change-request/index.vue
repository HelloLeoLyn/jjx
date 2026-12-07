<template>
  <div class="app-container cr-page">
    <el-card shadow="never" class="cr-header">
      <div class="cr-head-row">
        <div class="cr-head-main">
          <el-breadcrumb separator="/">
            <el-breadcrumb-item>工程管理</el-breadcrumb-item>
            <el-breadcrumb-item>变更需求</el-breadcrumb-item>
          </el-breadcrumb>
          <h2 class="cr-page-title">变更需求</h2>
          <p class="cr-page-desc">
            工程人员按样品需求单的客供资料与技术要求，勾选要变更的工程资料并录入变更内容；入口在样品需求单操作栏，被派单的工程人员才可发起。
          </p>
        </div>
      </div>
    </el-card>

    <template v-if="view === 'list'">
      <el-card shadow="never">
        <template #header>
          <div class="cr-list-head">
            <span class="cr-title">变更需求单</span>
            <div class="cr-tools">
              <el-input
                v-model="keyword"
                size="small"
                placeholder="单号 / 样品单号 / 标题"
                clearable
                style="width: 220px"
                @keyup.enter="loadList"
              />
              <el-button size="small" @click="loadList">查询</el-button>
            </div>
          </div>
        </template>
        <p class="cr-muted">发起入口在样品需求单列表操作栏的「发起变更需求」；这里只做查询与草稿编辑。</p>
        <el-table v-loading="loading" :data="records" border size="small" row-key="requirementId">
          <el-table-column prop="requirementNo" label="变更需求单" width="150" />
          <el-table-column prop="sourceOrderNo" label="来源样品需求单" width="160" />
          <el-table-column label="变更模块" min-width="220">
            <template #default="{ row }">
              <el-tag
                v-for="module in row.modules"
                :key="module"
                size="small"
                effect="plain"
                :type="ChangeModuleEnum.getTagProps(module).type"
                class="cr-module-tag"
              >
                {{ ChangeModuleEnum.getLabel(module) }}
              </el-tag>
              <span class="cr-muted">{{ row.itemCount }} 行</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="RequirementStatusEnum.getTagProps(row.status).type">
                {{ RequirementStatusEnum.getLabel(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="applicantName" label="申请人" width="100" />
          <el-table-column prop="createTime" label="创建时间" width="170" />
          <el-table-column label="操作" width="90" align="center">
            <template #default="{ row }">
              <el-button
                v-if="Number(row.status) === RequirementStatusEnum.DRAFT.value"
                link
                type="primary"
                size="small"
                @click="openEdit(row)"
              >
                编辑
              </el-button>
              <span v-else class="cr-muted">—</span>
            </template>
          </el-table-column>
        </el-table>
        <div class="cr-pager">
          <el-pagination
            v-model:current-page="pageNum"
            :page-size="pageSize"
            :total="total"
            layout="total, prev, pager, next"
            small
            @current-change="loadList"
          />
        </div>
      </el-card>
    </template>

    <template v-else>
      <div class="cr-backline">
        <el-button link type="primary" @click="backToList">← 返回列表</el-button>
        <span class="cr-muted">
          发起变更需求 · 来源 {{ context?.sampleOrder?.order_no || '' }}
          <span v-if="editingId">（编辑 {{ editingId }}）</span>
        </span>
      </div>
      <ChangeRequestForm
        v-if="context"
        :context="context"
        :initial-rows="initialRows"
        :saving="saving"
        @back="backToList"
        @save="handleSave"
      />
    </template>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useRoute } from 'vue-router'
import ChangeRequestForm from './components/ChangeRequestForm.vue'
import { ChangeModuleEnum, RequirementStatusEnum, type ChangeModule } from './enums'
import { changeRequestApi } from '@/api/engineering/changeRequest'
import type { ChangeContext, ChangeRow } from './types'

const route = useRoute() as unknown as { query?: Record<string, any> } | undefined

const view = ref<'list' | 'create'>('list')
const loading = ref(false)
const saving = ref(false)
const records = ref<Record<string, any>[]>([])
const total = ref(0)
const keyword = ref('')
const pageNum = ref(1)
const pageSize = ref(20)
const context = ref<ChangeContext | null>(null)
const initialRows = ref<ChangeRow[]>([])
const editingId = ref<number | null>(null)
const orderId = ref<number>(Number(route?.query?.orderId || 0))

async function loadList() {
  loading.value = true
  try {
    const result: any = await changeRequestApi.page({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
    })
    records.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    ElMessage.error(error?.message || '加载变更需求失败')
  } finally {
    loading.value = false
  }
}

async function startCreate() {
  if (!orderId.value) {
    ElMessage.warning('请从样品需求单操作栏的「发起变更需求」进入')
    return
  }
  loading.value = true
  try {
    const result: any = await changeRequestApi.context(orderId.value)
    context.value = result?.data || null
    initialRows.value = []
    editingId.value = null
    view.value = 'create'
  } catch (error: any) {
    ElMessage.error(error?.message || '读取现行工程资料失败')
  } finally {
    loading.value = false
  }
}

async function openEdit(row: Record<string, any>) {
  loading.value = true
  try {
    const detail: any = await changeRequestApi.detail(Number(row.requirementId))
    const requirement = detail?.data?.requirement || {}
    orderId.value = Number(requirement.bizId || 0)
    const ctx: any = await changeRequestApi.context(orderId.value)
    context.value = ctx?.data || null
    initialRows.value = (detail?.data?.items || []).map((item: Record<string, any>) => ({
      key: `item-${item.itemId}`,
      module: item.module as ChangeModule,
      action: item.action,
      targetLabel: item.targetLabel || '',
      field: item.field || '',
      newValue: item.newValue || '',
      remark: item.remark || '',
    }))
    editingId.value = Number(row.requirementId)
    view.value = 'create'
  } catch (error: any) {
    ElMessage.error(error?.message || '读取变更需求失败')
  } finally {
    loading.value = false
  }
}

function backToList() {
  view.value = 'list'
  void loadList()
}

async function handleSave(payload: {
  mode: 'draft' | 'submit'
  modules: ChangeModule[]
  rows: ChangeRow[]
  remark: string
}) {
  if (!orderId.value) return
  saving.value = true
  try {
    const body = {
      orderId: orderId.value,
      remark: payload.remark || undefined,
      rows: payload.rows.map((row) => ({
        module: row.module,
        action: row.action,
        targetLabel: row.targetLabel,
        newValue: row.newValue,
        remark: row.remark,
      })),
    }
    let requirementId = editingId.value
    if (requirementId) {
      await changeRequestApi.update(requirementId, body as never)
    } else {
      const created: any = await changeRequestApi.create(body as never)
      requirementId = Number(created?.data || 0)
      editingId.value = requirementId || null
    }
    if (payload.mode === 'submit' && requirementId) {
      await changeRequestApi.submit(requirementId)
    }
    ElMessage.success(payload.mode === 'submit' ? '已提交' : '已保存草稿')
    view.value = 'list'
    await loadList()
  } catch (error: any) {
    ElMessage.error(error?.message || '保存变更需求失败')
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  if (orderId.value) {
    void startCreate()
  } else {
    void loadList()
  }
})
</script>

<style scoped>
.cr-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cr-head-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.cr-page-title {
  margin: 8px 0 4px;
  font-size: 20px;
  font-weight: 600;
  color: #303133;
}
.cr-page-desc {
  margin: 0;
  color: #909399;
  font-size: 12px;
  line-height: 20px;
}
.cr-list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.cr-tools {
  display: flex;
  gap: 8px;
}
.cr-title {
  font-size: 15px;
  font-weight: 600;
  color: #303133;
}
.cr-muted {
  color: #909399;
  font-size: 12px;
}
.cr-module-tag {
  margin: 0 4px 2px 0;
}
.cr-backline {
  display: flex;
  align-items: center;
  gap: 10px;
}
.cr-pager {
  display: flex;
  justify-content: flex-end;
  padding-top: 10px;
}
</style>
