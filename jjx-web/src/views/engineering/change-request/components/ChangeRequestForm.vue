<template>
  <div class="cr-form">
    <el-card shadow="never" class="cr-section">
      <template #header>
        <div class="cr-section-head">
          <span class="cr-section-title">需求单信息（系统带出，只读）</span>
          <el-tag type="warning" effect="plain">原型 · 演示数据</el-tag>
        </div>
      </template>
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="样品需求单">{{ requirement.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="客户">{{ requirement.customer }}</el-descriptions-item>
        <el-descriptions-item label="产品">
          {{ requirement.productCode }} {{ requirement.productName }}
        </el-descriptions-item>
        <el-descriptions-item label="数量">{{ requirement.quantity }}</el-descriptions-item>
        <el-descriptions-item label="期望交期">{{ requirement.dueDate }}</el-descriptions-item>
        <el-descriptions-item label="派单">已派单给 张工（演示）</el-descriptions-item>
      </el-descriptions>

      <div class="cr-block">
        <div class="cr-sub-title">客供资料</div>
        <div class="cr-tags">
          <el-tag v-for="doc in requirement.customerDocs" :key="doc.id" effect="plain" type="info">
            {{ doc.typeLabel }} · {{ doc.name }} · {{ doc.version }}
          </el-tag>
        </div>
      </div>

      <div class="cr-block">
        <div class="cr-sub-title">技术要求</div>
        <p class="cr-text">{{ requirement.techRequirement }}</p>
      </div>

      <div class="cr-block">
        <div class="cr-sub-title">现行工程资料（只读带出）</div>
        <div class="cr-tags">
          <el-tag effect="plain">BOM {{ engineering.bomVersion }}</el-tag>
          <el-tag effect="plain">工艺路线 {{ engineering.routingVersion }}</el-tag>
          <el-tag effect="plain">菲林 {{ engineering.filmVersion }}</el-tag>
          <el-tag effect="plain">图纸 {{ engineering.drawingVersion }}</el-tag>
          <el-tag effect="plain">作业规范 {{ engineering.specVersion }}</el-tag>
        </div>
      </div>
    </el-card>

    <el-card shadow="never" class="cr-section">
      <template #header>
        <div class="cr-section-head">
          <span class="cr-section-title">要变更哪些工程资料</span>
          <span class="cr-muted">勾选后才展开录入区；网版归菲林域，不单列</span>
        </div>
      </template>
      <el-checkbox-group v-model="picked" class="cr-modules">
        <el-checkbox-button v-for="module in CHANGE_MODULE_ORDER" :key="module" :value="module">
          {{ ChangeModuleEnum.getLabel(module) }}
        </el-checkbox-button>
      </el-checkbox-group>
    </el-card>

    <el-card v-for="module in activeModules" :key="module" shadow="never" class="cr-section">
      <template #header>
        <div class="cr-section-head">
          <span class="cr-section-title">
            <el-tag :type="ChangeModuleEnum.getTagProps(module).type" size="small">
              {{ ChangeModuleEnum.getLabel(module) }}
            </el-tag>
          </span>
          <el-button link type="primary" @click="addRow(module)">+ 添加一行</el-button>
        </div>
      </template>
      <el-table :data="rowsOf(module)" size="small" border row-key="key" empty-text="还没有录入，点右上「添加一行」">
        <el-table-column label="动作" width="110">
          <template #default="{ row }">
            <el-select v-model="row.action" size="small">
              <el-option
                v-for="item in ChangeActionEnum.items"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="变更对象" width="190">
          <template #default="{ row }">
            <el-select
              v-model="row.target"
              size="small"
              filterable
              allow-create
              default-first-option
              placeholder="选择或输入"
            >
              <el-option v-for="target in MODULE_TARGETS[module]" :key="target" :label="target" :value="target" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="字段" width="120">
          <template #default="{ row }">
            <el-select v-model="row.field" size="small" filterable allow-create placeholder="字段">
              <el-option v-for="field in MODULE_FIELDS[module]" :key="field" :label="field" :value="field" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="变更内容" min-width="220">
          <template #default="{ row }">
            <el-input v-model="row.value" size="small" placeholder="填新值，例如：用量 1、位置 P2" />
          </template>
        </el-table-column>
        <el-table-column label="备注" width="180">
          <template #default="{ row }">
            <el-input v-model="row.remark" size="small" placeholder="依据或说明" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="70" align="center">
          <template #default="{ row }">
            <el-button link type="danger" size="small" @click="removeRow(row.key)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="cr-section">
      <template #header>
        <div class="cr-section-head">
          <span class="cr-section-title">影响提示（自动带出，不阻断）</span>
        </div>
      </template>
      <div v-if="!hints.length" class="cr-muted">勾选模块并录入变更后，这里显示会影响到的下游。</div>
      <div v-else class="cr-hints">
        <div v-for="hint in hints" :key="hint.key" class="cr-hint">
          <el-tag :type="ImpactLevelEnum.getTagProps(hint.level).type" size="small" effect="plain">
            {{ ImpactLevelEnum.getLabel(hint.level) }}
          </el-tag>
          <span>{{ hint.text }}</span>
        </div>
      </div>
    </el-card>

    <div class="cr-actions">
      <el-button @click="emit('back')">返回</el-button>
      <el-button @click="save('draft')">保存草稿</el-button>
      <el-button type="primary" @click="save('submit')">提交（进待执行）</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  CHANGE_MODULE_ORDER,
  ChangeActionEnum,
  ChangeModuleEnum,
  ImpactLevelEnum,
  type ChangeModule,
} from '../enums'
import {
  MODULE_FIELDS,
  MODULE_TARGETS,
  demoChangeRows,
  impactHints,
  nextRowKey,
  type ChangeRow,
  type CurrentEngineering,
  type ImpactHint,
  type SampleRequirement,
} from '../mock'

defineProps<{
  requirement: SampleRequirement
  engineering: CurrentEngineering
}>()

const emit = defineEmits<{
  back: []
  saved: [payload: { action: 'draft' | 'submit'; modules: ChangeModule[]; rows: ChangeRow[] }]
}>()

const picked = ref<ChangeModule[]>(['BOM', 'ROUTING', 'FILM'])
const rows = ref<ChangeRow[]>(demoChangeRows())

const activeModules = computed<ChangeModule[]>(() =>
  CHANGE_MODULE_ORDER.filter((module) => picked.value.includes(module))
)
const hints = computed<ImpactHint[]>(() => impactHints(picked.value, rows.value))

function rowsOf(module: ChangeModule): ChangeRow[] {
  return rows.value.filter((row) => row.module === module)
}

function addRow(module: ChangeModule) {
  rows.value.push({ key: nextRowKey(), module, action: 'ADD', target: '', field: '', value: '', remark: '' })
}

function removeRow(key: string) {
  rows.value = rows.value.filter((row) => row.key !== key)
}

function save(action: 'draft' | 'submit') {
  if (!picked.value.length) {
    ElMessage.warning('请至少勾选一个变更模块')
    return
  }
  if (!rows.value.length) {
    ElMessage.warning('请至少录入一条变更明细')
    return
  }
  emit('saved', {
    action,
    modules: [...picked.value],
    rows: rows.value.map((row) => ({ ...row })),
  })
  ElMessage.success(action === 'draft' ? '已保存草稿（演示）' : '已提交，进入待执行（演示）')
}
</script>

<style scoped>
.cr-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cr-section :deep(.el-card__header) {
  padding: 10px 14px;
}
.cr-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.cr-section-title {
  font-size: 14px;
  font-weight: 600;
  color: #303133;
}
.cr-muted {
  color: #909399;
  font-size: 12px;
}
.cr-block {
  margin-top: 12px;
}
.cr-sub-title {
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #606266;
}
.cr-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.cr-text {
  margin: 0;
  padding: 8px 10px;
  color: #303133;
  font-size: 13px;
  line-height: 20px;
  background: #f5f7fa;
  border-radius: 4px;
}
.cr-modules {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.cr-hints {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.cr-hint {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  font-size: 13px;
  line-height: 20px;
  color: #303133;
}
.cr-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding: 4px 0 12px;
}
</style>
