<template>
  <AppDialog v-model="visible" :title="isEdit ? '编辑接口（原型）' : '新增接口（原型）'" width="min(780px, 92vw)">
    <el-form label-width="120px" class="dialog-form">
      <el-form-item v-if="!isEdit" label="接口模板">
        <el-select v-model="templateKey" style="width: 100%" @change="handleTemplateChange">
          <el-option
            v-for="item in OPERATION_TEMPLATES"
            :key="item.value"
            :label="item.name"
            :value="item.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="接口标识">
        <el-input v-model="form.key" :disabled="isEdit" placeholder="如 approve / stats / batchDelete" />
        <div class="form-hint">字母开头，英文/数字/下划线；用于方法名、文件名和默认事件编码。</div>
      </el-form-item>
      <el-form-item label="显示名称">
        <el-input v-model="form.label" placeholder="如 审批 / 统计" />
      </el-form-item>
      <el-form-item label="Mapping 类型">
        <el-select v-model="form.method" style="width: 100%">
          <el-option v-for="method in METHODS" :key="method" :label="method" :value="method" />
        </el-select>
      </el-form-item>
      <el-form-item label="路径后缀">
        <el-input v-model="form.pathSuffix" placeholder="如 /page、/{id}/approve；新增可为空" />
      </el-form-item>
      <el-form-item label="权限动作">
        <el-input v-model="form.permissionAction" placeholder="如 approve / stats" />
        <div class="form-hint">权限码：{{ permissionCode }}</div>
      </el-form-item>
      <el-form-item label="权限校验">
        <el-checkbox v-model="form.permissionEnabled">生成权限码与后端校验</el-checkbox>
      </el-form-item>
      <el-form-item label="日志">
        <el-select v-model="form.logType" style="width: 100%">
          <el-option :value="0" label="不记录" />
          <el-option
            v-for="item in logTypeItems"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="事务">
        <el-switch v-model="form.transaction" :disabled="form.method === 'GET'" />
        <div class="form-hint">写操作默认开启；事务加在 Service 写方法上，不加 Controller。</div>
      </el-form-item>
      <el-form-item label="前端">
        <div class="inline-checks">
          <el-checkbox v-model="form.frontendApi">生成前端 API</el-checkbox>
          <el-checkbox v-model="form.pageButton">生成页面按钮</el-checkbox>
        </div>
      </el-form-item>
      <el-divider content-position="left">事件</el-divider>
      <el-form-item label="事件类型">
        <el-select v-model="form.eventType" style="width: 100%">
          <el-option
            v-for="item in EVENT_TYPE_OPTIONS"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
      </el-form-item>
      <template v-if="form.eventType !== 'none'">
        <el-form-item label="事件编码">
          <el-input v-model="form.eventCode" :placeholder="autoEventCode" />
        </el-form-item>
        <el-form-item label="事件参数">
          <el-input v-model="form.eventParams" placeholder="如 bizNo=#result.orderNo；多个用逗号分隔" />
        </el-form-item>
        <div class="form-hint event-hint">
          通知/任务的接收人、模板、看板由「系统 → 事件配置」维护，这里只生成触发代码（@Event）。
        </div>
      </template>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="handleSave">保存</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import { BusinessTypeEnum } from '@/enums/system/LogEnum'
import type { OperationRow } from '../types'
import { EVENT_TYPE_OPTIONS, LOG_TYPE_VALUES, METHODS, eventCodeFor } from '../types'

interface InterfaceDialogContext {
  module: string
  object: string
  permBase: string
  apiBase: string
  tableComment: string
}

interface OperationTemplate {
  value: string
  name: string
  defaults: Partial<OperationRow>
}

const props = defineProps<{
  modelValue: boolean
  operation: OperationRow | null
  context: InterfaceDialogContext
  existingKeys: string[]
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'save', value: OperationRow): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const OPERATION_TEMPLATES: OperationTemplate[] = [
  {
    value: 'list',
    name: '分页查询',
    defaults: {
      key: 'list',
      label: '查询',
      method: 'GET',
      pathSuffix: '/page',
      permissionAction: 'list',
      logType: 0,
      transaction: false,
      pageButton: false,
    },
  },
  {
    value: 'detail',
    name: '详情',
    defaults: {
      key: 'detail',
      label: '详情',
      method: 'GET',
      pathSuffix: '/{id}',
      permissionAction: 'query',
      logType: 0,
      transaction: false,
      pageButton: false,
    },
  },
  {
    value: 'create',
    name: '新增',
    defaults: {
      key: 'create',
      label: '新增',
      method: 'POST',
      pathSuffix: '',
      permissionAction: 'add',
      logType: 1,
      transaction: true,
      pageButton: true,
    },
  },
  {
    value: 'update',
    name: '修改',
    defaults: {
      key: 'update',
      label: '修改',
      method: 'PUT',
      pathSuffix: '/{id}',
      permissionAction: 'edit',
      logType: 2,
      transaction: true,
      pageButton: true,
    },
  },
  {
    value: 'delete',
    name: '删除',
    defaults: {
      key: 'delete',
      label: '删除',
      method: 'DELETE',
      pathSuffix: '/{id}',
      permissionAction: 'remove',
      logType: 3,
      transaction: true,
      pageButton: true,
    },
  },
  {
    value: 'export',
    name: '导出',
    defaults: {
      key: 'export',
      label: '导出',
      method: 'POST',
      pathSuffix: '/export',
      permissionAction: 'export',
      logType: 4,
      transaction: false,
      pageButton: true,
    },
  },
  {
    value: 'import',
    name: '导入',
    defaults: {
      key: 'import',
      label: '导入',
      method: 'POST',
      pathSuffix: '/import',
      permissionAction: 'import',
      logType: 5,
      transaction: true,
      pageButton: true,
    },
  },
  {
    value: 'approve',
    name: '审批 / 状态流转',
    defaults: {
      key: 'approve',
      label: '审批',
      method: 'POST',
      pathSuffix: '/{id}/approve',
      permissionAction: 'approve',
      logType: 6,
      transaction: true,
      pageButton: true,
    },
  },
  {
    value: 'batchDelete',
    name: '批量删除',
    defaults: {
      key: 'batchDelete',
      label: '批量删除',
      method: 'POST',
      pathSuffix: '/batch-delete',
      permissionAction: 'remove',
      logType: 3,
      transaction: true,
      pageButton: true,
    },
  },
  {
    value: 'custom',
    name: '自定义接口',
    defaults: {
      key: '',
      label: '',
      method: 'POST',
      pathSuffix: '',
      permissionAction: '',
      logType: 9,
      transaction: true,
      pageButton: true,
    },
  },
]

const isEdit = ref(false)
const templateKey = ref('custom')

function emptyForm(): OperationRow {
  return {
    key: '',
    label: '',
    enabled: true,
    method: 'POST',
    pathSuffix: '',
    permissionAction: '',
    permissionEnabled: true,
    logType: 9,
    transaction: true,
    eventType: 'none',
    eventCode: '',
    eventParams: '',
    frontendApi: true,
    pageButton: true,
  }
}

const form = reactive<OperationRow>(emptyForm())

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    if (props.operation) {
      isEdit.value = true
      Object.assign(form, props.operation)
    } else {
      isEdit.value = false
      templateKey.value = 'custom'
      Object.assign(form, emptyForm())
    }
  },
)

watch(
  () => form.method,
  (method) => {
    if (method === 'GET') form.transaction = false
  },
)

const logTypeItems = computed(() =>
  BusinessTypeEnum.items.filter((item) => LOG_TYPE_VALUES.has(Number(item.value))),
)

const permissionCode = computed(() => {
  const action = form.permissionAction.trim()
  return action ? `${props.context.permBase}:${action}` : '-'
})

const autoEventCode = computed(() =>
  eventCodeFor(
    { key: form.key.trim() || 'action', eventCode: '' },
    props.context.module,
    props.context.object,
  ),
)

function handleTemplateChange(value: string) {
  const template = OPERATION_TEMPLATES.find((item) => item.value === value)
  if (!template) return
  Object.assign(form, template.defaults, {
    eventType: 'none',
    eventCode: '',
    eventParams: '',
    frontendApi: true,
    permissionEnabled: true,
  })
}

function handleSave() {
  const key = form.key.trim()
  const label = form.label.trim()
  if (!/^[A-Za-z][A-Za-z0-9_]*$/.test(key)) {
    ElMessage.warning('接口标识需为字母开头的英文、数字或下划线')
    return
  }
  if (!label) {
    ElMessage.warning('请填写显示名称')
    return
  }
  if (props.existingKeys.includes(key)) {
    ElMessage.warning(`接口标识 ${key} 已存在`)
    return
  }
  const payload: OperationRow = {
    ...form,
    key,
    label,
    pathSuffix: form.pathSuffix.trim(),
    permissionAction: form.permissionAction.trim() || key,
    permissionEnabled: form.permissionEnabled,
    eventCode: form.eventCode.trim(),
    eventParams: form.eventParams.trim(),
    transaction: form.method !== 'GET' && form.transaction,
  }
  emit('save', payload)
  emit('update:modelValue', false)
}
</script>

<style scoped>
.dialog-form {
  max-height: 65vh;
  padding-right: 4px;
  overflow-y: auto;
}

.form-hint {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.event-hint {
  padding-left: 120px;
}

.inline-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 16px;
}
</style>
