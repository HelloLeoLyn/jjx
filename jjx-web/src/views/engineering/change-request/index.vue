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
            工程人员看样品需求单的客供资料与技术要求，勾选要变更的工程资料并录入变更内容；先出原型看效果，不接后端。
          </p>
        </div>
        <el-tag type="warning" effect="plain" class="cr-proto-tag">原型 · 演示数据</el-tag>
      </div>
    </el-card>

    <template v-if="view === 'list'">
      <el-card shadow="never">
        <template #header>
          <div class="cr-list-head">
            <span class="cr-title">变更需求单</span>
            <el-button type="primary" @click="startCreate">发起变更需求</el-button>
          </div>
        </template>
        <p class="cr-muted">
          演示：真实入口在「样品需求单」列表操作栏；只有被派单的工程人员可见，后端同样校验。
        </p>
        <el-table :data="rqSamples" border size="small" row-key="code">
          <el-table-column prop="code" label="变更需求单" width="140" />
          <el-table-column prop="sourceOrder" label="来源样品需求单" width="170" />
          <el-table-column prop="product" label="产品" min-width="200" />
          <el-table-column label="变更模块" width="260">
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
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="ChangeRequestStatusEnum.getTagProps(row.status).type">
                {{ ChangeRequestStatusEnum.getLabel(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="applicant" label="申请人" width="90" />
          <el-table-column prop="createdAt" label="创建时间" width="150" />
          <el-table-column label="操作" width="120" align="center">
            <template #default>
              <el-button link type="primary" size="small" @click="openDetail">查看（演示）</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <template v-else>
      <div class="cr-backline">
        <el-button link type="primary" @click="backToList">← 返回列表</el-button>
        <span class="cr-muted">发起变更需求 · 来源 {{ sourceOrderNo || demoRequirement.orderNo }}</span>
      </div>
      <ChangeRequestForm
        :requirement="demoRequirement"
        :engineering="demoEngineering"
        @back="backToList"
        @saved="onSaved"
      />
    </template>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useRoute } from 'vue-router'
import ChangeRequestForm from './components/ChangeRequestForm.vue'
import { ChangeModuleEnum, ChangeRequestStatusEnum, type ChangeModule } from './enums'
import { demoEngineering, demoRequirement, rqSamples, type ChangeRow } from './mock'

const route = useRoute() as unknown as { query?: Record<string, any> } | undefined
const sourceOrderNo = ref(String(route?.query?.orderNo || ''))
const view = ref<'list' | 'create'>(sourceOrderNo.value ? 'create' : 'list')

function startCreate() {
  view.value = 'create'
}

function backToList() {
  view.value = 'list'
}

function openDetail() {
  ElMessage.info('原型：详情页未实现，先看列表与发起录入页')
}

function onSaved(payload: { action: 'draft' | 'submit'; modules: ChangeModule[]; rows: ChangeRow[] }) {
  ElMessage.success(
    `${payload.action === 'draft' ? '已保存草稿' : '已提交，进入待执行'}（演示）：${payload.modules.length} 个模块 / ${payload.rows.length} 行`
  )
  view.value = 'list'
}
</script>

<style scoped>
.cr-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cr-header {
  margin-bottom: 0;
}
.cr-head-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.cr-head-main {
  min-width: 0;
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
.cr-proto-tag {
  flex: none;
  margin-top: 4px;
}
.cr-list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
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
</style>
