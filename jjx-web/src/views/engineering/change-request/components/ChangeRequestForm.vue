<template>
  <div class="cr-form">
    <el-card shadow="never" class="cr-section">
      <template #header>
        <div class="cr-section-head">
          <span class="cr-section-title">需求单信息（系统带出，只读）</span>
        </div>
      </template>
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="样品需求单">{{ head.order_no || '—' }}</el-descriptions-item>
        <el-descriptions-item label="客户">{{ head.customer_name || '—' }}</el-descriptions-item>
        <el-descriptions-item label="产品">
          {{ head.product_code || '—' }} {{ head.product_name || '' }}
        </el-descriptions-item>
        <el-descriptions-item label="数量">{{ head.sample_qty ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="派单">
          {{ head.dispatch_to_name || '未派单' }}
          <span v-if="head.dispatch_by" class="cr-muted">（{{ head.dispatch_by }}）</span>
        </el-descriptions-item>
        <el-descriptions-item label="客户">{{ head.customer_name || '—' }}</el-descriptions-item>
      </el-descriptions>

      <div class="cr-block">
        <div class="cr-sub-title">客供资料</div>
        <div v-if="context.customerDocs?.length" class="cr-tags">
          <el-tag v-for="doc in context.customerDocs" :key="doc.id" effect="plain" type="info">
            {{ doc.drawing_no || doc.file_name || doc.display_name }} {{ doc.version || '' }}
          </el-tag>
        </div>
        <div v-else class="cr-muted">该样品单还没有挂客供资料</div>
      </div>

      <div class="cr-block">
        <div class="cr-sub-title">技术要求</div>
        <p class="cr-text">{{ head.engineering_note || '（未填写）' }}</p>
      </div>

      <div class="cr-block">
        <div class="cr-sub-title">现行工程资料（只读带出）</div>
        <div class="cr-tags">
          <el-tag effect="plain">BOM {{ context.bom?.version || '无现行版本' }}</el-tag>
          <el-tag effect="plain">工艺路线 {{ context.routing?.version || '无现行版本' }}</el-tag>
          <el-tag effect="plain">菲林 {{ context.film?.version || '无已发布版本' }}</el-tag>
          <el-tag effect="plain">图纸 {{ drawingVersion }}</el-tag>
          <el-tag effect="plain">作业规范 {{ context.spec?.version_no || '无现行版本' }}</el-tag>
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
        <el-table-column label="动作" width="100">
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
              v-model="row.targetLabel"
              size="small"
              filterable
              allow-create
              default-first-option
              placeholder="选择或输入"
            >
              <el-option v-for="target in targetsOf(module)" :key="target" :label="target" :value="target" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="字段" width="110">
          <template #default="{ row }">
            <el-select v-model="row.field" size="small" filterable allow-create placeholder="字段">
              <el-option v-for="field in fieldsOf(module)" :key="field" :label="field" :value="field" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="变更内容" min-width="220">
          <template #default="{ row }">
            <el-input v-model="row.newValue" size="small" placeholder="填新值，例如：用量 1、位置 P2" />
          </template>
        </el-table-column>
        <el-table-column label="备注" width="160">
          <template #default="{ row }">
            <el-input v-model="row.remark" size="small" placeholder="依据或说明" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="64" align="center">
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
      <el-button :loading="saving" @click="save('draft')">保存草稿</el-button>
      <el-button type="primary" :loading="saving" @click="save('submit')">提交</el-button>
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
import { impactHints, nextRowKey } from '../impact'
import type { ChangeContext, ChangeRow } from '../types'

const props = defineProps<{
  context: ChangeContext
  initialRows?: ChangeRow[]
  saving?: boolean
}>()

const emit = defineEmits<{
  back: []
  save: [payload: { mode: 'draft' | 'submit'; modules: ChangeModule[]; rows: ChangeRow[] }]
}>()

const head = computed(() => props.context?.sampleOrder || {})
const drawingVersion = computed(() => {
  const drawings = props.context?.drawings || []
  const current = drawings.find((row) => Number(row.is_current) === 1) || drawings[0]
  return current?.version || '无现行版本'
})

const picked = ref<ChangeModule[]>(defaultModules())
const rows = ref<ChangeRow[]>(props.initialRows ? props.initialRows.map((row) => ({ ...row })) : [])

const activeModules = computed<ChangeModule[]>(() =>
  CHANGE_MODULE_ORDER.filter((module) => picked.value.includes(module))
)
const hints = computed(() => impactHints(picked.value, rows.value))

function defaultModules(): ChangeModule[] {
  const seen = new Set((props.initialRows || []).map((row) => row.module))
  if (seen.size) return CHANGE_MODULE_ORDER.filter((module) => seen.has(module))
  return ['BOM', 'ROUTING', 'FILM']
}

function targetsOf(module: ChangeModule): string[] {
  const context = props.context
  if (module === 'BOM') {
    const names = (context.bom?.items || []).map((item) => item.material_name || item.material_code || '')
    return [...names.filter(Boolean), '新增物料']
  }
  if (module === 'ROUTING') {
    const names = (context.routing?.steps || []).map((step) => step.process_name || '')
    return [...names.filter(Boolean), '新增工序']
  }
  if (module === 'FILM') {
    const names = (context.film?.styles || []).map((style) => style.name || style.styleNo || '')
    return [...names.filter(Boolean), '新增样式']
  }
  if (module === 'DRAWING') {
    return [
      ...(context.drawings || []).map((drawing) => `${drawing.drawing_no || ''} ${drawing.drawing_name || ''}`.trim()),
      '新增图纸',
    ]
  }
  return ['材料表', '加工要求', '印刷参数', '检验要求']
}

function fieldsOf(module: ChangeModule): string[] {
  if (module === 'BOM') return ['数量', '位置', '物料']
  if (module === 'ROUTING') return ['步骤', '参数', '顺序']
  if (module === 'FILM') return ['色号', '印法', '目数', '表面效果', '图片']
  if (module === 'DRAWING') return ['版本', '附件']
  return ['内容']
}

function rowsOf(module: ChangeModule): ChangeRow[] {
  return rows.value.filter((row) => row.module === module)
}

function addRow(module: ChangeModule) {
  rows.value.push({
    key: nextRowKey(),
    module,
    action: 'ADD',
    targetLabel: '',
    field: '',
    newValue: '',
    remark: '',
  })
}

function removeRow(key: string) {
  rows.value = rows.value.filter((row) => row.key !== key)
}

function save(mode: 'draft' | 'submit') {
  if (!picked.value.length) {
    ElMessage.warning('请至少勾选一个变更模块')
    return
  }
  const filled = rows.value.filter((row) => row.targetLabel && row.targetLabel.trim())
  if (!filled.length) {
    ElMessage.warning('请至少录入一条变更明细（变更对象必填）')
    return
  }
  emit('save', {
    mode,
    modules: [...picked.value],
    rows: filled.map((row) => ({ ...row })),
  })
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
