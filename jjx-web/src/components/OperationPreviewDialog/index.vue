<template>
  <el-dialog
    :title="operation?.name || '操作确认'"
    v-model="visible"
    :width="operation?.dialogWidth || '1200px'"
    style="max-width: calc(100vw - 32px)"
    append-to-body
    destroy-on-close
  >
    <div v-if="operation" class="op-preview">
      <!-- ① 操作头：单据号 + 状态跳转（不展示内部动作编码） -->
      <div class="op-header">
        <div class="op-biz">
          <el-icon><Document /></el-icon>
          <span class="op-biz-no">{{ bizNo || '-' }}</span>
        </div>
        <div v-if="operation.toStatus !== undefined" class="op-status-flow">
          <template v-for="(from, idx) in fromStatuses" :key="from">
            <el-tag v-if="idx > 0" class="status-or" type="info" effect="plain">或</el-tag>
            <el-tag :type="statusTagType(from)" effect="plain">{{ statusText(from) }}</el-tag>
          </template>
          <el-icon class="status-arrow"><Right /></el-icon>
          <el-tag :type="statusTagType(operation.toStatus)" effect="dark">{{
            statusText(operation.toStatus)
          }}</el-tag>
        </div>
      </div>

      <!-- ①.5 自然语言业务影响（impact 配置，替代技术事件预告区） -->
      <el-alert
        v-if="operation.impact"
        type="info"
        :closable="false"
        show-icon
        :title="operation.impact"
      />

      <!-- ①.6 业务预览（由业务页面通过 slot 注入，通用组件不感知业务类型） -->
      <slot name="preview" />

      <!-- ② 操作内容：动态表单 -->
      <div v-if="operation.fields?.length" class="op-section">
        <div class="op-section-title">操作内容</div>
        <el-form label-width="90px" label-position="left">
          <el-form-item
            v-for="field in operation.fields"
            :key="field.key"
            :label="field.label"
            :required="field.required"
          >
            <el-input
              v-if="field.type === 'input'"
              v-model="formValues[field.key]"
              :placeholder="field.placeholder || `请输入${field.label}`"
            />
            <el-input
              v-else-if="field.type === 'textarea'"
              v-model="formValues[field.key]"
              type="textarea"
              :rows="field.rows || 3"
              :maxlength="field.maxLength"
              :placeholder="field.placeholder || `请输入${field.label}`"
            />
            <el-input-number
              v-else-if="field.type === 'number'"
              v-model="formValues[field.key]"
              :min="1"
              style="width: 100%"
            />
            <el-select
              v-else-if="field.type === 'select'"
              v-model="formValues[field.key]"
              :placeholder="field.placeholder || `请选择${field.label}`"
              style="width: 100%"
            >
              <el-option
                v-for="opt in field.options || []"
                :key="opt.value"
                :label="opt.label"
                :value="opt.value"
              />
            </el-select>
          </el-form-item>
        </el-form>
      </div>

      <!-- ③ 证据：截图/文件/文档（走公共附件组件；来源按调用方 operation.bizType 透传，不写死） -->
      <div v-if="operation.evidence" class="op-section">
        <div class="op-section-title">
          <template v-if="operation.evidenceCollapsed">
            <el-button link type="primary" :aria-expanded="evidenceExpanded" @click="evidenceExpanded = !evidenceExpanded">
              {{ evidenceExpanded ? '收起' : '添加' }}{{ operation.evidenceTitle || '操作附件' }}（选填）
              <span v-if="uploadedIds.length"> · {{ uploadedIds.length }} 份</span>
            </el-button>
          </template>
          <template v-else>证据 <span class="op-section-tip">截图 / 文件 / 文档，作为本次操作的依据（选填）</span></template>
        </div>
        <div v-show="!operation.evidenceCollapsed || evidenceExpanded">
        <AttachmentCenter
          v-if="evidenceSourceType && bizId"
          :key="`${evidenceSourceType}-${bizId}-${operationGroupId || ''}`"
          ref="evidenceCenter"
          :source-type="evidenceSourceType"
          :source-id="bizId"
          :operation-group-id="operationGroupId"
          variant="upload-compact"
          :ref-ids-filter="visibleEvidenceRefIds"
          :view-perm="evidenceViewPerm"
          :edit-perm="evidenceEditPerm"
          :default-document-type="operation.evidenceDefaultDocumentType"
          editable-document-type
          @uploaded="onEvidenceUploaded"
          @bound="onEvidenceBound"
        />
        <div v-else class="op-section-tip">当前操作的附件来源未登记，暂不支持上传。</div>
        </div>
      </div>

      <!-- ④ 事件预告：通知谁 / 派什么任务（配置了 impact 自然语言说明时隐藏，避免技术信息） -->
      <div
        v-if="!operation?.impact && !operation?.suppressEventPreview && previewEvents.length"
        class="op-section"
      >
        <div class="op-section-title">本次操作将触发</div>
        <div class="op-events">
          <div v-for="evt in previewEvents" :key="evt.eventCode" class="op-event-item">
            <div class="op-event-head">
              <el-icon class="op-event-icon"><Bell /></el-icon>
              <span class="op-event-name">{{ evt.eventName }}</span>
              <el-tag
                size="small"
                :type="evt.kanbanModule === 'dev' ? 'warning' : 'info'"
                effect="plain"
              >
                {{ kanbanLabel(evt.kanbanModule) }}
              </el-tag>
            </div>
            <div class="op-event-body">
              <div class="op-event-row">
                <span class="op-event-label">通知</span>
                <template v-if="evt.roleNames.length">
                  <el-tag
                    v-for="rn in evt.roleNames"
                    :key="rn"
                    size="small"
                    type="success"
                    effect="light"
                    >{{ rn }}</el-tag
                  >
                </template>
                <span v-else class="op-event-empty">无角色通知</span>
              </div>
              <div class="op-event-row">
                <span class="op-event-label">任务</span>
                <span class="op-event-task">{{ evt.title || evt.content || '-' }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="confirmDisabled" @click="confirm">
        {{ operation?.confirmText || `确认${operation?.name || ''}` }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Document, Right, Bell } from '@element-plus/icons-vue'
import { eventConfigApi } from '@/api/system/event-config'
import { roleApi } from '@/api/system/role'
import AttachmentCenter from '@/components/attachment/AttachmentCenter.vue'
import {
  ATTACHMENT_SOURCE_PERMISSION,
  canonicalAttachmentSource,
} from '@/enums/system/AttachmentEnum'
import type { SysEventConfig } from '@/types/system'
import type { OperationDef } from './registry'

const props = defineProps<{
  modelValue: boolean
  operation?: OperationDef | null
  bizId?: number | null
  /** 单据号（展示用） */
  bizNo?: string
  /** 状态文本映射 { 状态码: '状态名' } */
  statusTextMap?: Record<number, string>
  confirmDisabled?: boolean
  currentStatus?: number
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  success: [
    payload?: { values: Record<string, any>; attachmentIds: number[]; attachmentRefIds: number[] },
  ]
  /** 业务接口实际调用失败时触发（表单校验失败/用户取消/预览数据加载失败均不触发） */
  error: [error: any]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (val: boolean) => emit('update:modelValue', val),
})

const fromStatuses = computed(() => props.currentStatus === undefined ? props.operation?.fromStatus || [] : [props.currentStatus])
const submitting = ref(false)
const evidenceExpanded = ref(false)
const operationGroupId = ref<string>()
const formValues = ref<Record<string, any>>({})
const uploadedIds = ref<number[]>([])
/** 本次弹窗内成功绑定的引用 ID：证据区只展示这些，避免把单据已有附件误当成本次证据 */
const visibleEvidenceRefIds = ref<number[]>([])
// 新通道（附件双写收口 dev-20261014-028）：已绑定成功的附件引用 ID，随操作提交，替代老字段 file id
const boundRefIds: number[] = []
const evidenceCenter = ref<InstanceType<typeof AttachmentCenter> | null>(null)

// ===== 状态文本 =====
function statusText(status: number): string {
  return props.statusTextMap?.[status] || String(status)
}
function statusTagType(status: number): any {
  // 粗略映射：0 草稿 info / 流转中 warning / 成功类 success / 拒绝失败 danger
  if ([2, 9].includes(status)) return 'success'
  if ([3].includes(status)) return 'danger'
  if ([0].includes(status)) return 'info'
  return 'warning'
}

// ===== 事件预告数据（缓存） =====
let eventCache: SysEventConfig[] | null = null
let roleMapCache: Record<number, string> | null = null

async function loadEventsAndRoles() {
  if (!eventCache) {
    try {
      const res: any = await eventConfigApi.list()
      eventCache = res?.data || []
    } catch {
      eventCache = []
    }
  }
  if (!roleMapCache) {
    try {
      const res: any = await roleApi.list({})
      const roles: any[] = res?.data || []
      roleMapCache = Object.fromEntries(roles.map((r) => [Number(r.roleId), r.roleName]))
    } catch {
      roleMapCache = {}
    }
  }
}

const previewEvents = computed(() => {
  const op = props.operation
  if (!op?.events?.length || !eventCache) return []
  return op.events
    .map((code) => eventCache?.find((e) => e.eventCode === code))
    .filter(Boolean)
    .map((evt: any) => {
      let roleIds: number[] = []
      try {
        roleIds = JSON.parse(evt.targetRole || '[]')
      } catch {
        roleIds = []
      }
      const roleNames = roleIds.map((id: number) => roleMapCache?.[id] || `角色${id}`)
      // 标题模板 {bizId} → 单据号
      const title = (evt.title || '')
        .replace(/\{bizId\}/g, props.bizNo || '')
        .replace(/\{bizNo\}/g, props.bizNo || '')
      return { ...evt, roleNames, title }
    })
})

function kanbanLabel(module?: string): string {
  const map: Record<string, string> = {
    office: '办公看板',
    dev: '开发看板',
    emergency: '紧急看板',
    production: '生产看板',
  }
  return module ? map[module] || module : '看板'
}

// ===== 证据上传（公共附件组件）=====
// 来源由调用方传入的操作决定：operation.bizType 按白名单别名归一（如 sample_order→sample）。
// 该弹窗被多个调用方复用，来源逐个来源透传给 AttachmentCenter，不写死。
const evidenceSourceType = computed(() => canonicalAttachmentSource(props.operation?.bizType || ''))
const evidenceViewPerm = computed(() => {
  const prefix = ATTACHMENT_SOURCE_PERMISSION[evidenceSourceType.value]
  return prefix ? `${prefix}:view` : ''
})
const evidenceEditPerm = computed(() => {
  const prefix = ATTACHMENT_SOURCE_PERMISSION[evidenceSourceType.value]
  return prefix ? `${prefix}:edit` : ''
})

// 上传成功的附件 ID 作为本次操作的证据留痕随确认提交（旧通道行为保持一致）
function onEvidenceUploaded(payload: { attachmentId: number }) {
  const id = Number(payload?.attachmentId)
  if (id && !uploadedIds.value.includes(id)) uploadedIds.value.push(id)
}

// 绑定成功的附件引用 ID（新通道：业务侧改收 attachmentRefIds 的操作读它）
function onEvidenceBound(payload: { refId: number }) {
  const id = Number(payload?.refId)
  if (id && !boundRefIds.includes(id)) boundRefIds.push(id)
  if (id && !visibleEvidenceRefIds.value.includes(id)) visibleEvidenceRefIds.value.push(id)
}

// ===== 确认执行 =====
async function confirm() {
  if (submitting.value || props.confirmDisabled) return
  const op = props.operation
  if (!op || !props.bizId) return

  // 必填校验
  for (const field of op.fields || []) {
    const v = formValues.value[field.key]
    if (field.required && (v === undefined || v === null || v === '')) {
      ElMessage.warning(`请填写${field.label}`)
      return
    }
  }

  // 证据正在上传时不允许提交，避免本次证据留痕丢失
  if (evidenceCenter.value?.uploading) {
    ElMessage.warning('请等待证据上传完成')
    return
  }
  const pendingEvidence = evidenceCenter.value?.getPendingEntries?.() || []
  if (pendingEvidence.length) {
    const missingType = pendingEvidence.some((entry: any) => !entry.documentType)
    ElMessage.warning(missingType
      ? '请先补全证据的二级资料类型'
      : '仍有证据未绑定，请在附件列表中重试绑定后再确认')
    return
  }

  submitting.value = true
  try {
    await op.api({
      bizId: props.bizId,
      values: { ...formValues.value },
      attachmentIds: [...uploadedIds.value],
      attachmentRefIds: [...boundRefIds],
      operationGroupId: operationGroupId.value,
    })
    ElMessage.success(op.successText || `${op.name}成功`)
    emit('success', {
      values: { ...formValues.value },
      attachmentIds: [...uploadedIds.value],
      attachmentRefIds: [...boundRefIds],
    })
    visible.value = false
  } catch (e: any) {
    ElMessage.error(e?.message || `${op.name}失败`)
    // 业务接口已实际调用并失败：通知页面刷新列表恢复后端最新状态（如状态冲突）
    emit('error', e)
  } finally {
    submitting.value = false
  }
}

// 打开时初始化
watch(
  () => [props.modelValue, props.operation?.key, props.bizId] as const,
  async ([val]) => {
    if (val) {
      evidenceExpanded.value = !props.operation?.evidenceCollapsed
      operationGroupId.value = props.operation?.groupEvidence
        ? globalThis.crypto?.randomUUID?.() || `op-${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}-${Math.random().toString(36).slice(2)}`
        : undefined
      formValues.value = {}
      for (const field of props.operation?.fields || []) {
        formValues.value[field.key] =
          field.defaultValue ?? (field.type === 'number' ? undefined : '')
      }
      uploadedIds.value.length = 0
      boundRefIds.length = 0
      visibleEvidenceRefIds.value = []
      await loadEventsAndRoles()
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.op-preview {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.op-header {
  background: #f5f7fa;
  border-radius: 6px;
  padding: 12px 14px;
}

.op-biz {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  color: #303133;
  font-weight: 600;
}

.op-status-flow {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.status-or {
  font-size: 12px;
}

.status-arrow {
  color: #909399;
}

.op-section {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 12px 14px;
}

.op-section-title {
  font-weight: 600;
  font-size: 14px;
  color: #303133;
  margin-bottom: 10px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.op-section-tip {
  font-weight: 400;
  font-size: 12px;
  color: #909399;
}

.op-events {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.op-event-item {
  border: 1px dashed #dcdfe6;
  border-radius: 6px;
  padding: 10px 12px;
}

.op-event-head {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
}

.op-event-icon {
  color: #e6a23c;
}

.op-event-name {
  font-weight: 600;
  font-size: 13px;
  flex: 1;
}

.op-event-body {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.op-event-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.op-event-label {
  color: #909399;
  width: 40px;
  flex-shrink: 0;
}

.op-event-task {
  color: #303133;
}

.op-event-empty {
  color: #c0c4cc;
  font-size: 12px;
}
</style>
