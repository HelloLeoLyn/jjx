<template>
  <div class="codegen-page">
    <div class="page-head">
      <div>
        <div class="page-title">
          代码生成汇总
          <el-tag type="warning" size="small" effect="plain">前端原型</el-tag>
        </div>
        <div class="page-desc">
          选择数据表 → 配置字段、页面和接口 → 预览生成结果。本页为演示数据，不会连接后端、写入文件或数据库。
        </div>
      </div>
    </div>

    <el-tabs v-model="activeTab" class="codegen-tabs">
      <el-tab-pane label="代码生成" name="generator">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="page-alert"
          title="原型说明：下方所有勾选项、字段配置、页面清单、接口清单都可以操作，预览与生成记录会跟随变化；只演示页面形态与交互，真实实现后续再定。"
        />

        <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">选择数据表</span>
          <span class="card-hint">切换数据表会重置接口和页面配置</span>
        </div>
      </template>
      <el-form :inline="true" class="select-form">
        <el-form-item label="数据表">
          <el-select v-model="selectedTableName" filterable style="width: 320px" @change="handleTableChange">
            <el-option
              v-for="table in mockTables"
              :key="table.name"
              :label="`${table.comment}（${table.name}）`"
              :value="table.name"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="模块名">
          <el-input v-model="moduleName" placeholder="如 sales" style="width: 150px" />
        </el-form-item>
        <el-form-item label="实体类">
          <el-input v-model="entityClass" placeholder="如 SalesOrder" style="width: 180px" />
        </el-form-item>
      </el-form>
      <div class="table-meta">
        <span>表名：<code>{{ selectedTable.name }}</code></span>
        <span>注释：{{ selectedTable.comment }}</span>
        <span>字段数：{{ selectedTable.fields.length }}</span>
        <span>对象：<code>{{ currentContext.object }}</code></span>
        <span>权限前缀：<code>{{ currentContext.permBase }}</code></span>
      </div>
    </el-card>

    <el-card v-if="selectedTable.masterDetail" shadow="never" class="block-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">
            主子表配置（{{ selectedTable.comment }} → {{ selectedTable.masterDetail.detail.comment }}）
          </span>
          <span class="card-hint">版本 = 主表行 + 版本字段，不另建版本表；汇总 = 读模型 QueryMapper 返回，不另建汇总表</span>
        </div>
      </template>
      <el-form label-width="110px" class="md-form">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="明细表">
              <code>{{ selectedTable.masterDetail.detail.tableName }}</code>
              <span class="muted"> （{{ selectedTable.masterDetail.detail.comment }}）</span>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="外键">
              <el-input v-model="selectedTable.masterDetail.detail.foreignKey" style="width: 220px" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="树形明细">
              <el-switch v-model="selectedTable.masterDetail.detail.tree" />
              <el-input
                v-model="selectedTable.masterDetail.detail.treeField"
                :disabled="!selectedTable.masterDetail.detail.tree"
                placeholder="父字段"
                style="width: 200px; margin-left: 12px"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="版本化">
              <el-switch v-model="selectedTable.masterDetail.versioned" />
              <el-input
                v-model="selectedTable.masterDetail.versionField"
                :disabled="!selectedTable.masterDetail.versioned"
                placeholder="版本字段"
                style="width: 160px; margin-left: 12px"
              />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="明细汇总">
              <el-checkbox v-model="selectedTable.masterDetail.summaryCount">明细行数</el-checkbox>
              <el-checkbox v-model="selectedTable.masterDetail.summaryQuantity">数量合计</el-checkbox>
              <el-select
                v-if="selectedTable.masterDetail.summaryQuantity"
                v-model="selectedTable.masterDetail.quantityField"
                style="width: 220px; margin-left: 12px"
              >
                <el-option
                  v-for="item in quantityFieldOptions"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <div class="md-hint">
          版本筛选/版本列由读模型按版本字段返回；明细行数/数量合计由 QueryMapper 汇总，前端只展示。
        </div>
      </el-form>
    </el-card>

    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">字段配置</span>
          <span class="card-hint">点「配置」设置控件、字典、查询方式、唯一校验、默认值、只读/隐藏条件</span>
        </div>
      </template>
      <div v-if="selectedTable.masterDetail" class="field-target">
        <el-radio-group v-model="fieldTarget" size="small">
          <el-radio-button value="master">主表字段</el-radio-button>
          <el-radio-button value="detail">明细字段</el-radio-button>
        </el-radio-group>
        <span class="card-hint">字段配置按表分开；明细字段用于明细表格。</span>
      </div>
      <el-table :data="currentFields" border size="small" max-height="320">
        <el-table-column prop="name" label="字段" width="150" />
        <el-table-column prop="type" label="类型" width="120" />
        <el-table-column prop="comment" label="注释" min-width="110" />
        <el-table-column label="控件" width="150">
          <template #default="{ row }">
            <el-tag size="small" type="info" effect="plain">{{ controlLabel(row.control) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="字典/枚举" min-width="140">
          <template #default="{ row }">
            <code v-if="row.dict">{{ row.dict }}</code>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="必填" width="64" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.required" />
          </template>
        </el-table-column>
        <el-table-column label="查询" width="64" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.inQuery" />
          </template>
        </el-table-column>
        <el-table-column label="列表" width="64" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.inList" />
          </template>
        </el-table-column>
        <el-table-column label="表单" width="64" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.inForm" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openFieldDialog(row)">配置</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">前端页面（页面清单）</span>
          <div class="card-actions">
            <el-button size="small" @click="resetPages">恢复默认</el-button>
            <el-button type="primary" size="small" @click="openPageDialog()">新增页面</el-button>
          </div>
        </div>
      </template>
      <div class="option-line">
        <el-checkbox v-model="frontendEnabled">生成前端页面</el-checkbox>
        <el-checkbox v-model="permissionConfig">是否权限系统配置（菜单与按钮权限）</el-checkbox>
        <span class="card-hint">默认 index（查询条件 / 工具栏 / 主列表 / 行操作 / 分页）和 add、edit 表单页；表单页的形态可切路由页面或弹窗。</span>
      </div>
      <el-table :data="pages" border size="small" row-key="key">
        <el-table-column label="页面" min-width="150">
          <template #default="{ row }">
            <div class="page-key">{{ row.key }}</div>
            <div class="muted">{{ row.title }}</div>
          </template>
        </el-table-column>
        <el-table-column label="模板" width="100">
          <template #default="{ row }">
            <el-tag size="small" type="info" effect="plain">{{ pageTemplateLabel(row.template) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="形态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.display === 'dialog' ? 'warning' : 'success'" effect="plain">
              {{ pageDisplayLabel(row.display) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="路由 path" min-width="170">
          <template #default="{ row }">
            <code v-if="row.display === 'route'" class="path-code">{{ row.routePath }}</code>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="菜单" width="66" align="center">
          <template #default="{ row }">
            <el-switch v-model="row.menu" :disabled="row.display !== 'route'" />
          </template>
        </el-table-column>
        <el-table-column label="权限码" min-width="160">
          <template #default="{ row }">
            <code class="path-code">{{ pagePermissionCode(row) }}</code>
          </template>
        </el-table-column>
        <el-table-column label="组件化" width="70" align="center">
          <template #default="{ row }">
            <el-switch v-model="row.componentized" :disabled="row.template !== 'form'" />
          </template>
        </el-table-column>
        <el-table-column label="绑定接口" min-width="180">
          <template #default="{ row }">
            <div v-if="row.boundOps.length" class="tag-list">
              <el-tag
                v-for="key in row.boundOps"
                :key="key"
                size="small"
                type="info"
                effect="plain"
              >
                {{ operationLabel(key) }}
              </el-tag>
            </div>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="布局块" min-width="200">
          <template #default="{ row }">
            <div v-if="row.blocks.length" class="tag-list">
              <el-tag
                v-for="block in row.blocks"
                :key="block.type"
                size="small"
                :type="block.enabled ? 'success' : 'info'"
                effect="plain"
              >
                {{ pageBlockLabel(block.type) }}{{ block.enabled ? '' : '（停用）' }}
              </el-tag>
            </div>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" align="center">
          <template #default="{ row, $index }">
            <el-button
              v-if="row.template === 'form' || row.template === 'masterDetail'"
              link
              type="primary"
              size="small"
              @click="openPagePreview($index)"
            >
              预览
            </el-button>
            <el-button link type="primary" size="small" @click="openPageDialog($index)">编辑</el-button>
            <el-button link size="small" :disabled="$index === 0" @click="movePage($index, -1)">上移</el-button>
            <el-button link size="small" :disabled="$index === pages.length - 1" @click="movePage($index, 1)">下移</el-button>
            <el-button link type="danger" size="small" @click="removePage($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">后端接口（接口清单）</span>
          <div class="card-actions">
            <el-button size="small" @click="resetOperations">恢复默认</el-button>
            <el-button type="primary" size="small" @click="openInterfaceDialog()">新增接口</el-button>
          </div>
        </div>
      </template>
      <div class="option-line">
        <el-checkbox v-model="backendEnabled">生成后端接口</el-checkbox>
        <el-checkbox-group v-model="backendLayers" :disabled="!backendEnabled">
          <el-checkbox value="controller">Controller</el-checkbox>
          <el-checkbox value="service">Service</el-checkbox>
          <el-checkbox value="mapper">Mapper / DAO</el-checkbox>
          <el-checkbox value="query">读模型 QueryMapper</el-checkbox>
        </el-checkbox-group>
      </div>
      <el-table :data="operationRows" border size="small">
        <el-table-column label="Operation" width="150">
          <template #default="{ row }">
            <el-checkbox v-model="row.enabled" :disabled="!backendEnabled">{{ row.label }}</el-checkbox>
            <div class="op-key">{{ row.key }}</div>
          </template>
        </el-table-column>
        <el-table-column label="Mapping" width="110">
          <template #default="{ row }">
            <el-select
              v-model="row.method"
              size="small"
              :disabled="!backendEnabled || !row.enabled"
              style="width: 92px"
            >
              <el-option v-for="method in METHODS" :key="method" :label="method" :value="method" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="接口路径" min-width="180">
          <template #default="{ row }">
            <code class="path-code">{{ operationPath(row) }}</code>
          </template>
        </el-table-column>
        <el-table-column label="权限" width="220">
          <template #default="{ row }">
            <el-checkbox v-model="row.permissionEnabled" :disabled="!backendEnabled || !row.enabled">
              权限码
            </el-checkbox>
            <div class="perm-code">{{ operationPermission(row) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="日志" width="120">
          <template #default="{ row }">
            <el-select
              v-model="row.logType"
              size="small"
              :disabled="!backendEnabled || !row.enabled"
              style="width: 100px"
            >
              <el-option :value="0" label="不记录" />
              <el-option
                v-for="item in logTypeItems"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="事务" width="70" align="center">
          <template #default="{ row }">
            <el-switch
              v-model="row.transaction"
              :disabled="!backendEnabled || !row.enabled || row.method === 'GET'"
            />
          </template>
        </el-table-column>
        <el-table-column label="事件" width="220">
          <template #default="{ row }">
            <el-select
              v-model="row.eventType"
              size="small"
              :disabled="!backendEnabled || !row.enabled"
              style="width: 110px"
            >
              <el-option
                v-for="item in EVENT_TYPE_OPTIONS"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
            <div v-if="row.eventType !== 'none'" class="event-code">
              {{ eventCodeFor(row, currentContext.module, currentContext.object) }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100" align="center">
          <template #default="{ $index }">
            <el-button link type="primary" size="small" @click="openInterfaceDialog($index)">编辑</el-button>
            <el-button link type="danger" size="small" @click="removeInterface($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="eventList.length" class="event-ready">
        <div class="event-ready__title">
          事件待配清单（接收人/模板/看板在「系统 → 事件配置」维护，这里只生成触发代码）
        </div>
        <div class="event-ready__list">
          <el-tag
            v-for="item in eventList"
            :key="`${item.code}-${item.label}`"
            type="warning"
            effect="plain"
          >
            {{ item.code }} · {{ item.typeLabel }} · {{ item.label }}
          </el-tag>
        </div>
      </div>
    </el-card>

    <el-alert v-if="validationIssues.length" type="warning" :closable="false" show-icon class="page-alert">
      <template #title>生成前校验发现 {{ validationIssues.length }} 项问题</template>
      <ul class="issue-list">
        <li v-for="(issue, index) in validationIssues" :key="index">{{ issue }}</li>
      </ul>
    </el-alert>

    <el-row :gutter="16" class="stats-row">
      <el-col :span="8">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">生成记录</div>
          <div class="stat-value">{{ records.length }}</div>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">涉及数据表</div>
          <div class="stat-value">{{ tableCount }}</div>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">生成成功</div>
          <div class="stat-value">{{ successCount }}</div>
        </el-card>
      </el-col>
    </el-row>

    <div class="section-head">
      <span class="section-title">生成记录（汇总）</span>
      <div class="section-actions">
        <el-tag v-if="validationIssues.length" type="warning" effect="plain">
          {{ validationIssues.length }} 项校验提醒
        </el-tag>
        <el-tag v-else type="success" effect="plain">校验通过</el-tag>
        <el-button :icon="View" @click="openPreview">预览</el-button>
        <el-button type="primary" :icon="Download" @click="handleGenerate">生成并下载</el-button>
      </div>
    </div>

    <SearchForm
      v-model="recordFilter"
      :fields="recordSearchFields"
      @search="handleRecordSearch"
      @reset="handleRecordReset"
    />

    <DataTable
      :data="pagedRecords"
      :total="filteredRecords.length"
      :columns="recordColumns"
      :show-selection="false"
      :model-value="recordPage"
      @page-change="handleRecordPageChange"
      @size-change="handleRecordSizeChange"
    >
      <template #options="{ row }">
        <span class="options-text">{{ row.options }}</span>
      </template>
      <template #status="{ row }">
        <el-tag :type="CodeGenRecordStatusEnum.getTagProps(row.status).type" size="small">
          {{ CodeGenRecordStatusEnum.getLabel(row.status) }}
        </el-tag>
      </template>
      <template #action="{ row }">
        <el-button link type="primary" size="small" @click="openRecordPreview(row)">预览</el-button>
        <el-button link type="primary" size="small" @click="handleRecordDownload(row)">下载</el-button>
      </template>
    </DataTable>
      </el-tab-pane>

      <el-tab-pane label="公共实现" name="common">
        <CommonImplementationPanel />
      </el-tab-pane>
    </el-tabs>

    <FieldConfigDialog
      v-model="fieldDialogVisible"
      :field="editingField"
      @save="handleFieldSaved"
    />
    <InterfaceDialog
      v-model="interfaceDialogVisible"
      :operation="editingInterface"
      :context="interfaceDialogContext"
      :existing-keys="existingOperationKeys"
      @save="handleInterfaceSaved"
    />
    <PageDialog
      v-model="pageDialogVisible"
      :page="editingPage"
      :context="pageDialogContext"
      :operations="operationRows"
      :existing-keys="existingPageKeys"
      :master-detail-available="Boolean(selectedTable.masterDetail)"
      @save="handlePageSaved"
    />
    <PagePreviewDialog
      v-model="pagePreviewVisible"
      :page="previewingPage"
      :fields="selectedTable.fields"
      :master-detail="selectedTable.masterDetail ?? null"
    />
    <PreviewDialog v-model="previewVisible" :files="previewFiles" @generate="handlePreviewGenerate" />
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Download, View } from '@element-plus/icons-vue'
import DataTable from '@/components/common-ui/DataTable.vue'
import SearchForm from '@/components/common-ui/SearchForm.vue'
import type { SearchOptions, TableOptions } from '@/components/common-ui/type'
import { CodeGenRecordStatusEnum } from '@/enums/system/CodeGenEnum'
import { BusinessTypeEnum } from '@/enums/system/LogEnum'
import CommonImplementationPanel from './components/CommonImplementationPanel.vue'
import FieldConfigDialog from './components/FieldConfigDialog.vue'
import InterfaceDialog from './components/InterfaceDialog.vue'
import PageDialog from './components/PageDialog.vue'
import PagePreviewDialog from './components/PagePreviewDialog.vue'
import PreviewDialog from './components/PreviewDialog.vue'
import { createDefaultOperations, createDefaultPages, createMockTables } from './mockData'
import { buildPreviewFiles } from './preview'
import type {
  BackendLayer,
  FieldControl,
  GeneratedFile,
  GenerationRecord,
  OperationRow,
  PageConfig,
  TableField,
} from './types'
import {
  CONTROL_OPTIONS,
  EVENT_TYPE_OPTIONS,
  LOG_TYPE_VALUES,
  METHODS,
  PAGE_BLOCK_OPTIONS,
  PAGE_DISPLAY_OPTIONS,
  PAGE_TEMPLATE_OPTIONS,
  eventCodeFor,
  optionLabel,
} from './types'

const activeTab = ref('generator')
const mockTables = reactive(createMockTables())
const selectedTableName = ref('sales_order')
const selectedTable = computed(
  () => mockTables.find((table) => table.name === selectedTableName.value) ?? mockTables[0],
)
const moduleName = ref(mockTables[0].module)
const entityClass = ref(mockTables[0].entity)

const currentContext = computed(() => {
  const table = selectedTable.value
  const entity = entityClass.value.trim() || table.entity
  const module = moduleName.value.trim() || table.module
  const prefix = `${module}_`
  const object = table.name.startsWith(prefix) ? table.name.slice(prefix.length) : table.name
  return {
    tableName: table.name,
    tableComment: table.comment,
    module,
    object,
    entity,
    variable: entity.charAt(0).toLowerCase() + entity.slice(1),
    apiBase: `/${module}/${object}`,
    permBase: `${module}:${object}`,
    fields: table.fields,
  }
})

const frontendEnabled = ref(true)
const permissionConfig = ref(true)
const backendEnabled = ref(true)
const backendLayers = ref<BackendLayer[]>(['controller', 'service', 'mapper', 'query'])

const operationRows = reactive<OperationRow[]>(createDefaultOperations())
const pages = ref<PageConfig[]>(
  createDefaultPages({
    module: currentContext.value.module,
    object: currentContext.value.object,
    tableComment: currentContext.value.tableComment,
    masterDetail: Boolean(selectedTable.value.masterDetail),
  }),
)

function resetOperations() {
  operationRows.splice(0, operationRows.length, ...createDefaultOperations())
}

function resetPages() {
  pages.value = createDefaultPages({
    module: currentContext.value.module,
    object: currentContext.value.object,
    tableComment: currentContext.value.tableComment,
    masterDetail: Boolean(selectedTable.value.masterDetail),
  })
}

function handleTableChange() {
  const table = selectedTable.value
  moduleName.value = table.module
  entityClass.value = table.entity
  fieldTarget.value = 'master'
  resetOperations()
  resetPages()
}

function operationLabel(key: string) {
  return operationRows.find((op) => op.key === key)?.label ?? key
}

function operationPath(row: OperationRow) {
  return `${currentContext.value.apiBase}${row.pathSuffix}`
}

function operationPermission(row: OperationRow) {
  return `${currentContext.value.permBase}:${row.permissionAction}`
}

const logTypeItems = computed(() =>
  BusinessTypeEnum.items.filter((item) => LOG_TYPE_VALUES.has(Number(item.value))),
)

const eventList = computed(() =>
  operationRows
    .filter((op) => op.enabled && op.eventType !== 'none')
    .map((op) => ({
      code: eventCodeFor(op, currentContext.value.module, currentContext.value.object),
      label: op.label,
      typeLabel: optionLabel(EVENT_TYPE_OPTIONS, op.eventType),
    })),
)

const validationIssues = computed(() => {
  const issues: string[] = []
  const duplicate = (values: string[]) =>
    Array.from(new Set(values.filter((value, index) => values.indexOf(value) !== index)))
  const base = currentContext.value.apiBase
  const permBase = currentContext.value.permBase
  const ops = operationRows.filter((op) => op.enabled)

  const dupOps = duplicate(ops.map((op) => op.key))
  if (dupOps.length) issues.push(`接口标识重复：${dupOps.join('、')}`)
  const dupPaths = duplicate(ops.map((op) => `${op.method} ${base}${op.pathSuffix}`))
  if (dupPaths.length) issues.push(`接口路径重复：${dupPaths.join('、')}`)
  const dupPerms = duplicate(
    ops.filter((op) => op.permissionEnabled).map((op) => `${permBase}:${op.permissionAction}`),
  )
  if (dupPerms.length) issues.push(`接口权限码重复：${dupPerms.join('、')}`)

  if (frontendEnabled.value) {
    if (!pages.value.length) issues.push('已勾选生成前端页面，但页面清单为空')
    const dupPages = duplicate(pages.value.map((page) => page.key))
    if (dupPages.length) issues.push(`页面标识重复：${dupPages.join('、')}`)
    const dupRoutes = duplicate(
      pages.value.filter((page) => page.display === 'route').map((page) => page.routePath),
    )
    if (dupRoutes.length) issues.push(`页面路由重复：${dupRoutes.join('、')}`)
    const dupPagePerms = duplicate(
      pages.value.map((page) => `${permBase}:${page.permissionAction || page.key}`),
    )
    if (dupPagePerms.length) issues.push(`页面权限码重复：${dupPagePerms.join('、')}`)
  }

  if (backendEnabled.value && backendLayers.value.length === 0) {
    issues.push('已勾选生成后端接口，但没有选择生成层')
  }

  const md = selectedTable.value.masterDetail
  if (md) {
    if (md.versioned && !selectedTable.value.fields.some((field) => field.name === md.versionField)) {
      issues.push(`版本字段不存在：${md.versionField}`)
    }
    if (md.summaryQuantity && !md.detail.fields.some((field) => field.name === md.quantityField)) {
      issues.push(`汇总数量字段不存在：${md.quantityField}`)
    }
  }
  return issues
})

/* ---------- 字段配置 ---------- */
const fieldDialogVisible = ref(false)
const editingField = ref<TableField | null>(null)
const fieldTarget = ref<'master' | 'detail'>('master')
const editingFieldTarget = ref<'master' | 'detail'>('master')
const currentFields = computed<TableField[]>(() => {
  const masterDetail = selectedTable.value.masterDetail
  return fieldTarget.value === 'detail' && masterDetail
    ? masterDetail.detail.fields
    : selectedTable.value.fields
})
const quantityFieldOptions = computed(() => {
  const masterDetail = selectedTable.value.masterDetail
  if (!masterDetail) return []
  return masterDetail.detail.fields
    .filter((field) => /^(bigint|int|tinyint|smallint|decimal|numeric|double|float)/i.test(field.type))
    .map((field) => ({ value: field.name, label: `${field.comment}（${field.name}）` }))
})

function openFieldDialog(row: TableField) {
  editingField.value = row
  editingFieldTarget.value = fieldTarget.value
  fieldDialogVisible.value = true
}

function handleFieldSaved(field: TableField) {
  const masterDetail = selectedTable.value.masterDetail
  const fields =
    editingFieldTarget.value === 'detail' && masterDetail
      ? masterDetail.detail.fields
      : selectedTable.value.fields
  const index = fields.findIndex((item) => item.name === field.name)
  if (index >= 0) fields.splice(index, 1, field)
  fieldDialogVisible.value = false
}

function controlLabel(control: FieldControl) {
  return optionLabel(CONTROL_OPTIONS, control)
}

/* ---------- 接口新增/编辑 ---------- */
const interfaceDialogVisible = ref(false)
const editingInterfaceIndex = ref<number | null>(null)
const editingInterface = computed(() =>
  editingInterfaceIndex.value === null ? null : operationRows[editingInterfaceIndex.value] ?? null,
)
const existingOperationKeys = computed(() =>
  operationRows
    .filter((_, index) => index !== editingInterfaceIndex.value)
    .map((op) => op.key),
)
const interfaceDialogContext = computed(() => ({
  module: currentContext.value.module,
  object: currentContext.value.object,
  permBase: currentContext.value.permBase,
  apiBase: currentContext.value.apiBase,
  tableComment: currentContext.value.tableComment,
}))

function openInterfaceDialog(index?: number) {
  editingInterfaceIndex.value = index ?? null
  interfaceDialogVisible.value = true
}

function handleInterfaceSaved(op: OperationRow) {
  if (editingInterfaceIndex.value === null) operationRows.push(op)
  else operationRows.splice(editingInterfaceIndex.value, 1, op)
  interfaceDialogVisible.value = false
}

function removeInterface(index: number) {
  const key = operationRows[index]?.key
  operationRows.splice(index, 1)
  if (key) {
    pages.value.forEach((page) => {
      page.boundOps = page.boundOps.filter((item) => item !== key)
    })
  }
}

/* ---------- 页面新增/编辑 ---------- */
const pageDialogVisible = ref(false)
const editingPageIndex = ref<number | null>(null)
const editingPage = computed(() =>
  editingPageIndex.value === null ? null : pages.value[editingPageIndex.value] ?? null,
)
const pagePreviewVisible = ref(false)
const previewingPageIndex = ref<number | null>(null)
const previewingPage = computed(() =>
  previewingPageIndex.value === null ? null : pages.value[previewingPageIndex.value] ?? null,
)

function openPagePreview(index: number) {
  previewingPageIndex.value = index
  pagePreviewVisible.value = true
}
const existingPageKeys = computed(() =>
  pages.value.filter((_, index) => index !== editingPageIndex.value).map((page) => page.key),
)
const pageDialogContext = computed(() => ({
  module: currentContext.value.module,
  object: currentContext.value.object,
  tableComment: currentContext.value.tableComment,
  permBase: currentContext.value.permBase,
}))

function openPageDialog(index?: number) {
  editingPageIndex.value = index ?? null
  pageDialogVisible.value = true
}

function handlePageSaved(page: PageConfig) {
  if (editingPageIndex.value === null) pages.value.push(page)
  else pages.value.splice(editingPageIndex.value, 1, page)
  pageDialogVisible.value = false
}

function removePage(index: number) {
  pages.value.splice(index, 1)
}

function movePage(index: number, direction: -1 | 1) {
  const target = index + direction
  const list = pages.value
  if (target < 0 || target >= list.length) return
  const item = list[index]
  if (!item) return
  list.splice(index, 1)
  list.splice(target, 0, item)
}

function pageTemplateLabel(template: PageConfig['template']) {
  return optionLabel(PAGE_TEMPLATE_OPTIONS, template)
}

function pageDisplayLabel(display: PageConfig['display']) {
  return optionLabel(PAGE_DISPLAY_OPTIONS, display)
}

function pagePermissionCode(page: PageConfig) {
  return `${currentContext.value.permBase}:${page.permissionAction.trim() || page.key}`
}

function pageBlockLabel(type: PageConfig['blocks'][number]['type']) {
  return optionLabel(PAGE_BLOCK_OPTIONS, type)
}

/* ---------- 生成记录 ---------- */
interface RecordFilter {
  keyword: string
  status: string | null
}

const records = ref<GenerationRecord[]>([
  {
    id: 1,
    tableName: 'sales_order',
    module: 'sales',
    options: '页面 index/add/edit · 菜单权限 · 后端接口（查询/详情/新增/修改/删除） · 事件 2',
    operator: '管理员',
    generatedAt: '2026-12-17 22:41:10',
    status: CodeGenRecordStatusEnum.SUCCESS.value,
    fileCount: 12,
  },
  {
    id: 2,
    tableName: 'inventory_material',
    module: 'inventory',
    options: '页面 index/add/edit · 后端接口（查询/详情/新增/修改/删除）',
    operator: '管理员',
    generatedAt: '2026-12-17 21:58:03',
    status: CodeGenRecordStatusEnum.SUCCESS.value,
    fileCount: 10,
  },
  {
    id: 3,
    tableName: 'quality_inspection',
    module: 'quality',
    options: '页面 index · 仅预览',
    operator: '管理员',
    generatedAt: '2026-12-17 20:12:47',
    status: CodeGenRecordStatusEnum.PREVIEW.value,
    fileCount: 6,
  },
  {
    id: 4,
    tableName: 'product',
    module: 'product',
    options: '页面 index/add/edit · 权限/日志/事务',
    operator: '管理员',
    generatedAt: '2026-12-16 17:05:22',
    status: CodeGenRecordStatusEnum.FAILED.value,
    fileCount: 0,
  },
])

const recordFilter = reactive<RecordFilter>({ keyword: '', status: null })
const recordPage = reactive({ pageNum: 1, pageSize: 10 })

const recordSearchFields = computed<SearchOptions[]>(() => [
  { prop: 'keyword', label: '表名', type: 'input' },
  {
    prop: 'status',
    label: '状态',
    type: 'select',
    options: CodeGenRecordStatusEnum.items.map((item) => ({ value: item.value, label: item.label })),
  },
])

const filteredRecords = computed(() => {
  const keyword = recordFilter.keyword.trim().toLowerCase()
  return records.value.filter((record) => {
    const matchKeyword =
      !keyword ||
      record.tableName.toLowerCase().includes(keyword) ||
      record.module.toLowerCase().includes(keyword)
    const matchStatus = !recordFilter.status || record.status === recordFilter.status
    return matchKeyword && matchStatus
  })
})

const pagedRecords = computed(() => {
  const start = (recordPage.pageNum - 1) * recordPage.pageSize
  return filteredRecords.value.slice(start, start + recordPage.pageSize)
})

watch(
  () => [recordFilter.keyword, recordFilter.status],
  () => {
    recordPage.pageNum = 1
  },
)

const tableCount = computed(() => new Set(records.value.map((record) => record.tableName)).size)
const successCount = computed(
  () => records.value.filter((record) => record.status === CodeGenRecordStatusEnum.SUCCESS.value).length,
)

const recordColumns: TableOptions[] = [
  { label: '数据表', prop: 'tableName', minWidth: 170 },
  { label: '模块', prop: 'module', width: 100 },
  { label: '生成选项', slot: 'options', minWidth: 260 },
  { label: '文件数', prop: 'fileCount', width: 80, align: 'center' },
  { label: '操作人', prop: 'operator', width: 90 },
  { label: '生成时间', prop: 'generatedAt', width: 170 },
  { label: '状态', slot: 'status', width: 110, align: 'center' },
]

function handleRecordSearch() {
  recordPage.pageNum = 1
}

function handleRecordReset() {
  recordPage.pageNum = 1
}

function handleRecordPageChange(page: number) {
  recordPage.pageNum = page
}

function handleRecordSizeChange(size: number) {
  recordPage.pageSize = size
  recordPage.pageNum = 1
}

/* ---------- 预览与生成 ---------- */
const previewVisible = ref(false)

const previewFiles = computed<GeneratedFile[]>(() =>
  buildPreviewFiles({
    module: currentContext.value.module,
    object: currentContext.value.object,
    entity: currentContext.value.entity,
    variable: currentContext.value.variable,
    tableName: currentContext.value.tableName,
    tableComment: currentContext.value.tableComment,
    permBase: currentContext.value.permBase,
    apiBase: currentContext.value.apiBase,
    fields: currentContext.value.fields,
    operations: operationRows,
    pages: pages.value,
    masterDetail: selectedTable.value.masterDetail ?? null,
    frontendEnabled: frontendEnabled.value,
    permissionConfig: permissionConfig.value,
    backendEnabled: backendEnabled.value,
    backendLayers: backendLayers.value,
  }),
)

function formatNow() {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())} ${pad(now.getHours())}:${pad(
    now.getMinutes(),
  )}:${pad(now.getSeconds())}`
}

function buildOptionSummary() {
  const parts: string[] = []
  if (frontendEnabled.value) {
    const pageKeys = pages.value.map((page) => page.key).join('/')
    parts.push(pageKeys ? `页面 ${pageKeys}` : '前端页面')
    if (permissionConfig.value) parts.push('菜单权限')
  }
  if (backendEnabled.value) {
    const ops = operationRows.filter((op) => op.enabled)
    parts.push(ops.length ? `后端接口（${ops.map((op) => op.label).join('/')}）` : '后端接口')
  }
  const eventCount = operationRows.filter((op) => op.enabled && op.eventType !== 'none').length
  if (eventCount) parts.push(`事件 ${eventCount} 个`)
  const md = selectedTable.value.masterDetail
  if (md) {
    parts.push('主子表')
    if (md.versioned) parts.push('版本读模型')
    if (md.summaryCount || md.summaryQuantity) parts.push('汇总读模型')
  }
  return parts.length ? parts.join(' · ') : '未选择生成项'
}

function addGenerationRecord(fileCount: number) {
  const record: GenerationRecord = {
    id: Math.max(...records.value.map((item) => item.id), 0) + 1,
    tableName: selectedTable.value.name,
    module: currentContext.value.module,
    options: buildOptionSummary(),
    operator: '管理员',
    generatedAt: formatNow(),
    status: CodeGenRecordStatusEnum.SUCCESS.value,
    fileCount,
  }
  records.value.unshift(record)
  recordPage.pageNum = 1
}

function openPreview() {
  if (!previewFiles.value.length) {
    ElMessage.warning('请至少勾选一个生成项')
    return
  }
  previewVisible.value = true
}

function handleGenerate() {
  if (!previewFiles.value.length) {
    ElMessage.warning('请至少勾选一个生成项')
    return
  }
  const count = previewFiles.value.length
  addGenerationRecord(count)
  ElMessage.success(`原型演示：已生成 ${count} 个文件（演示数据，未写盘）`)
}

function handlePreviewGenerate(payload: { count: number; strategy: string }) {
  addGenerationRecord(payload.count)
  previewVisible.value = false
  ElMessage.success(`原型演示：已生成 ${payload.count} 个文件（冲突策略 ${payload.strategy}，演示数据，未写盘）`)
}

function openRecordPreview(record: GenerationRecord) {
  if (mockTables.some((table) => table.name === record.tableName)) {
    selectedTableName.value = record.tableName
    handleTableChange()
  }
  openPreview()
}

function handleRecordDownload(record: GenerationRecord) {
  ElMessage.info(`原型演示：${record.tableName} 共 ${record.fileCount} 个文件，尚未实现真实下载`)
}
</script>

<style scoped lang="scss">
.codegen-page {
  .page-head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    margin-bottom: 12px;
  }

  .page-title {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 20px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  .page-desc {
    margin-top: 4px;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  .page-alert {
    margin-bottom: 16px;
  }

  .block-card {
    margin-bottom: 16px;
  }

  .card-header-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }

  .card-title {
    font-weight: 600;
  }

  .card-hint {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .card-actions {
    display: flex;
    gap: 8px;
  }

  .muted {
    color: var(--el-text-color-secondary);
  }

  .select-form {
    margin-bottom: 4px;
  }

  .table-meta {
    display: flex;
    flex-wrap: wrap;
    gap: 24px;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  .md-form {
    margin-bottom: 0;
  }

  .md-hint {
    padding-left: 110px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .field-target {
    display: flex;
    align-items: center;
    gap: 12px;
    margin-bottom: 10px;
  }

  .option-line {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px 20px;
    margin-bottom: 12px;
  }

  .page-key {
    font-size: 13px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  .op-key {
    margin-left: 22px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .path-code {
    font-size: 12px;
    color: var(--el-text-color-regular);
  }

  .perm-code,
  .event-code {
    margin-top: 2px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .tag-list {
    display: flex;
    flex-wrap: wrap;
    gap: 4px;
  }

  .event-ready {
    margin-top: 12px;
    padding: 10px 12px;
    background: var(--el-fill-color-lighter);
    border-radius: 6px;

    &__title {
      margin-bottom: 8px;
      font-size: 12px;
      color: var(--el-text-color-secondary);
    }

    &__list {
      display: flex;
      flex-wrap: wrap;
      gap: 6px;
    }
  }

  .issue-list {
    margin: 4px 0 0;
    padding-left: 18px;
    font-size: 13px;
    line-height: 1.7;
  }

  .stats-row {
    margin-bottom: 16px;
  }

  .stat-card {
    :deep(.el-card__body) {
      padding: 14px 18px;
    }

    .stat-label {
      font-size: 13px;
      color: var(--el-text-color-secondary);
    }

    .stat-value {
      margin-top: 4px;
      font-size: 22px;
      font-weight: 600;
      color: var(--el-text-color-primary);
    }
  }

  .section-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin: 4px 0 12px;
  }

  .section-title {
    font-size: 15px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  .section-actions {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .options-text {
    font-size: 12px;
    color: var(--el-text-color-regular);
  }
}
</style>
