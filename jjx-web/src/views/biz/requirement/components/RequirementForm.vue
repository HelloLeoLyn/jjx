<template>
  <div class="req-form">
    <el-card shadow="never" class="req-block">
      <template #header>
        <div class="req-head">
          <span class="req-title">{{ headerReadonly ? '需求单（业务填写，只读）' : '需求信息' }}</span>
          <span v-if="initial?.requirementNo" class="req-muted">
            {{ initial.requirementNo }} · {{ statusLabel }}
          </span>
        </div>
      </template>

      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px" :disabled="headerReadonly || !canEditDraft">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="类型" prop="requirementType">
              <el-select v-model="form.requirementType" :disabled="headerReadonly" style="width: 100%">
                <el-option v-for="t in typeOptions" :key="t.value" :label="t.label" :value="t.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="紧急度">
              <el-select v-model="form.urgency" style="width: 100%">
                <el-option label="普通" value="normal" />
                <el-option label="高" value="high" />
                <el-option label="紧急" value="urgent" />
                <el-option label="低" value="low" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="标题">
          <el-input v-model="form.title" maxlength="200" show-word-limit placeholder="不填则按来源单号自动生成" />
        </el-form-item>

        <el-form-item v-if="form.requirementType === 'CHANGE'" label="业务类型" prop="bizCategory">
          <el-select v-model="form.bizCategory" clearable style="width: 100%" placeholder="这次是哪类业务先变：产品规格/包装/价格/交期/工程资料">
            <el-option
              v-for="d in bizCategoryOptions"
              :key="d.itemValue"
              :label="d.label || d.itemValue"
              :value="d.itemValue"
            />
          </el-select>
        </el-form-item>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="来源类型" prop="sourceType">
              <el-select v-model="form.sourceType" style="width: 100%">
                <el-option
                  v-for="d in sourceTypeOptions"
                  :key="d.itemValue"
                  :label="d.label || d.itemValue"
                  :value="d.itemValue"
                />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="来源单" prop="bizId">
              <RequirementSourcePicker
                v-model="form.bizId"
                :type="form.sourceType"
                :initial-no="form.bizNo"
                :disabled="headerReadonly"
                @selected="onSourceSelected"
              />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="产品">
          <ProductPicker
            v-model="form.productId"
            :disabled="!canEditDraft || form.sourceType === 'product' || sourceProductId != null"
            value-type="productId"
            :placeholder="productHint"
          />
          <div class="req-hint">{{ productHint }}</div>
        </el-form-item>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="客户">
              <el-input :model-value="form.customerName || ''" readonly placeholder="按来源单带出" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="指派给" prop="assigneeId">
              <UserSelect v-model="form.assigneeId" @change="onAssigneeChange" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="期望完成">
              <el-date-picker
                v-model="form.expectDate"
                type="date"
                value-format="YYYY-MM-DD"
                style="width: 100%"
                placeholder="期望完成日期"
              />
            </el-form-item>
          </el-col>
          <el-col v-if="form.requirementType === 'CHANGE'" :span="12">
            <el-form-item label="是否需要打样">
              <el-radio-group v-model="form.needResample">
                <el-radio :value="1">是</el-radio>
                <el-radio :value="0">否</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="资料">
          <AttachmentUploader
            ref="uploaderRef"
            :biz-id="localId"
            biz-type="biz_requirement"
            tip="图纸、客诉、照片等，可多选；新建时先选好，保存后自动上传"
          />
        </el-form-item>

        <el-form-item label="要求" prop="description">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="4"
            maxlength="2000"
            show-word-limit
            placeholder="要解决什么：变更前是什么、要改成什么、为什么"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
    </el-card>

    <el-card v-if="showEngineeringBlock" shadow="never" class="req-block">
      <template #header>
        <div class="req-head">
          <span class="req-title">工程处理</span>
          <span class="req-muted">勾选要改的工程资料，按模块逐行录入</span>
        </div>
      </template>

      <el-form label-width="100px" :disabled="!canEditDraft">
        <el-form-item label="切入方式">
          <el-select v-model="form.cutoverMode" clearable style="width: 240px" placeholder="立即切入 / 按批切换">
            <el-option label="立即切入" value="IMMEDIATE" />
            <el-option label="按批切换" value="BATCH" />
          </el-select>
        </el-form-item>
      </el-form>

      <el-checkbox-group v-model="picked" class="req-modules" :disabled="!itemsEditable">
        <el-checkbox-button v-for="m in CHANGE_MODULE_ORDER" :key="m" :value="m">
          {{ ChangeModuleEnum.getLabel(m) }}
        </el-checkbox-button>
      </el-checkbox-group>

      <el-card v-for="m in activeModules" :key="m" shadow="never" class="req-module">
        <template #header>
          <div class="req-head">
            <span class="req-title">{{ ChangeModuleEnum.getLabel(m) }}</span>
            <el-button v-if="itemsEditable" link type="primary" @click="addRow(m)">+ 添加一行</el-button>
          </div>
        </template>
        <el-table :data="rowsOf(m)" size="small" border row-key="key" empty-text="还没有录入，点右上「添加一行」">
          <el-table-column label="动作" width="110">
            <template #default="{ row }">
              <el-select v-model="row.action" size="small" :disabled="rowReadonly(row)">
                <el-option v-for="a in ChangeActionEnum.items" :key="a.value" :label="a.label" :value="a.value" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column :label="targetColumnLabel" min-width="160">
            <template #default="{ row }">
              <el-input v-model="row.targetLabel" size="small" :disabled="rowReadonly(row)" placeholder="对象名称（可空）" />
            </template>
          </el-table-column>
          <el-table-column v-if="hasOldColumn" label="原值" min-width="140">
            <template #default="{ row }">
              <el-input v-model="row.oldValue" size="small" :disabled="rowReadonly(row)" placeholder="变更前" />
            </template>
          </el-table-column>
          <el-table-column label="改成" min-width="180">
            <template #default="{ row }">
              <el-input v-model="row.newValue" size="small" :disabled="rowReadonly(row)" placeholder="写清楚改成什么" />
            </template>
          </el-table-column>
          <el-table-column label="依据" width="150">
            <template #default="{ row }">
              <el-input v-model="row.remark" size="small" :disabled="rowReadonly(row)" placeholder="依据/说明" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="64" align="center">
            <template #default="{ row }">
              <el-button v-if="!rowReadonly(row)" link type="danger" @click="removeRow(row.key)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </el-card>

    <div v-if="canEditDraft && missingFields.length" class="req-hint">还差：{{ missingFields.join('、') }}</div>
    <div v-if="canEditDraft && submitHint" class="req-hint">{{ submitHint }}</div>
    <div v-if="canSupplement" class="req-hint">评审中已有明细只读；仅本单指派人可补录新明细，保存后仍保持评审中。</div>
    <div class="req-actions">
      <el-button @click="emit('cancel')">取消</el-button>
      <el-button v-if="canEditDraft" :loading="saving" @click="save('draft')">保存草稿</el-button>
      <el-button v-if="canEditDraft && (scene === 'biz' || showEngineeringBlock)" type="primary" :loading="saving" :disabled="!!submitHint" @click="save('submit')">提交</el-button>
      <el-button v-if="canSupplement" type="primary" :loading="saving" :disabled="!pendingRows.length || itemsLoading || itemsLoadFailed" @click="save('draft')">保存补录</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import RequirementSourcePicker from './RequirementSourcePicker.vue'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import UserSelect from '@/components/system/UserSelect.vue'
import ProductPicker from '@/components/Selector/ProductPicker.vue'
import { useDict } from '@/composables/useDict'
import { useUserStore } from '@/store/modules/user'
import { RequirementStatusEnum } from '@/enums/biz/RequirementEnum'
import {
  ChangeActionEnum,
  ChangeModuleEnum,
  CHANGE_MODULE_ORDER,
  type ChangeModule,
} from '@/views/engineering/change-request/enums'
import {
  createRequirement,
  listRequirementItems,
  listRequirementTypes,
  saveRequirementItems,
  submitRequirement,
  updateRequirement,
} from '@/api/biz/requirement'

defineOptions({ name: 'RequirementForm' })

const props = withDefaults(
  defineProps<{
    scene?: 'biz' | 'engineering'
    requirementId?: number | null
    initial?: Record<string, any> | null
    initialItems?: Record<string, any>[]
    saving?: boolean
  }>(),
  { scene: 'biz', requirementId: null, initial: null, initialItems: () => [], saving: false }
)

const emit = defineEmits<{
  saved: [payload: { requirementId: number; mode: 'draft' | 'submit' }]
  cancel: []
}>()

const { options: sourceTypeOptions } = useDict('requirement_source_type')
const { options: bizCategoryOptions } = useDict('requirement_biz_category')

const userStore = useUserStore()
const formRef = ref<FormInstance>()
const uploaderRef = ref<{ flushPending: (bizId: number) => Promise<void> } | null>(null)
const savingInner = ref(false)
const saving = computed(() => props.saving || savingInner.value)
const localId = ref<number | null>(props.requirementId ?? null)
const typeOptions = ref<{ value: string; label: string }[]>([])

const form = reactive<Record<string, any>>({
  requirementType: 'CHANGE',
  title: '',
  bizCategory: '',
  sourceType: '',
  bizId: null as number | null,
  bizNo: '',
  productId: null as number | null,
  customerName: '',
  assigneeId: null as number | null,
  assigneeName: '',
  urgency: 'normal',
  expectDate: '',
  needResample: 0,
  description: '',
  remark: '',
  cutoverMode: '',
})

const rules: FormRules = {
  requirementType: [{ required: true, message: '请选择类型', trigger: 'change' }],
  sourceType: [{ required: true, message: '请选择来源类型', trigger: 'change' }],
  bizId: [{ required: true, message: '请选择来源单', trigger: 'change' }],
  assigneeId: [{ required: true, message: '请选择指派给谁', trigger: 'change' }],
  description: [{ required: true, message: '请填写要求', trigger: 'blur' }],
  bizCategory: [
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (form.requirementType === 'CHANGE' && !value) callback(new Error('请选择业务类型'))
        else callback()
      },
      trigger: 'change',
    },
  ],
}

const statusLabel = computed(() => {
  const st = props.initial?.requirementStatus
  return st == null ? '' : RequirementStatusEnum.getLabel(Number(st))
})

const headerReadonly = computed(() => props.scene === 'engineering' && props.requirementId != null)
const showEngineeringBlock = computed(() => props.scene === 'engineering' && localId.value != null)
const requirementStatus = computed(() => Number(props.initial?.requirementStatus ?? RequirementStatusEnum.DRAFT.value))
const canEditDraft = computed(() =>
  requirementStatus.value === RequirementStatusEnum.DRAFT.value ||
  requirementStatus.value === RequirementStatusEnum.REJECTED.value
)
const canSupplement = computed(() =>
  props.scene === 'engineering' &&
  requirementStatus.value === RequirementStatusEnum.REVIEWING.value &&
  userStore.userId != null && form.assigneeId != null &&
  String(userStore.userId) === String(form.assigneeId)
)
const itemsEditable = computed(() => props.scene === 'engineering' && (canEditDraft.value || canSupplement.value))
const itemsLoading = ref(false)
const itemsLoadFailed = ref(false)
const picked = ref<ChangeModule[]>([])
interface Row {
  key: string
  persisted: boolean
  module: ChangeModule
  action: string
  targetLabel: string
  oldValue: string
  newValue: string
  remark: string
}
const rows = ref<Row[]>([])
let rowSeq = 0
const pendingRows = computed(() => rows.value.filter((row) => !row.persisted))
const sourceProductId = ref<number | null>(null)
const productHint = computed(() => {
  if (!form.bizId) return '先选来源单，产品会自动带出'
  if (form.sourceType === 'product' || sourceProductId.value != null) return '已按来源单带出产品'
  return '来源单含多个产品，请手动选择'
})
const missingFields = computed(() => {
  const list: string[] = []
  if (!form.sourceType || form.bizId == null) list.push('来源单')
  if (form.requirementType === 'CHANGE' && !form.bizCategory) list.push('业务类型')
  if (form.assigneeId == null) list.push('指派给')
  if (!(form.description || '').trim()) list.push('要求')
  return list
})
const submitHint = computed(() => {
  if (form.requirementType !== 'CHANGE') return ''
  if (props.scene === 'engineering' && localId.value == null) return '先保存草稿，再到「待我处理」录入工程明细后提交'
  if (itemsLoading.value) return '正在加载变更明细，请稍后提交'
  if (itemsLoadFailed.value) return '明细加载失败，请重新打开需求后再提交'
  if (!rows.value.length) {
    return props.scene === 'engineering'
      ? '请先录明细再提交：“要求”不算变更明细，至少录入一条变更明细。'
      : '请先录明细再提交：“要求”不算变更明细，请先保存草稿，由指派人在工程处理页录入明细。'
  }
  return ''
})

function rowReadonly(row: Row) {
  return !itemsEditable.value || (canSupplement.value && row.persisted)
}

const activeModules = computed(() => CHANGE_MODULE_ORDER.filter((m) => picked.value.includes(m)))
const hasOldColumn = computed(() => rows.value.some((row) => row.action !== 'ADD'))
const targetColumnLabel = computed(() => (rows.value.some((row) => row.action === 'REPLACE') ? '对象/被替换对象' : '对象'))

function rowsOf(module: ChangeModule) {
  return rows.value.filter((row) => row.module === module)
}

function addRow(module: ChangeModule) {
  if (!itemsEditable.value) return
  rowSeq += 1
  rows.value.push({ key: `row-${rowSeq}`, persisted: false, module, action: 'ADD', targetLabel: '', oldValue: '', newValue: '', remark: '' })
}

function removeRow(key: string) {
  rows.value = rows.value.filter((row) => row.key !== key || rowReadonly(row))
}

function onSourceSelected(row: Record<string, any> | null) {
  form.bizNo = row?.no || ''
  form.customerName = row?.label || ''
  const productId = row?.product_id == null ? null : Number(row.product_id)
  sourceProductId.value = productId
  form.productId = productId
}

function onAssigneeChange(user: Record<string, any> | null) {
  form.assigneeName = user ? user.nickName || user.userName || '' : ''
}

function initFromInitial() {
  const r = props.initial || {}
  form.requirementType = r.requirementType || 'CHANGE'
  form.bizCategory = r.bizCategory || ''
  form.title = r.title || ''
  form.sourceType = r.bizType || ''
  form.bizId = r.bizId ?? null
  form.bizNo = r.bizNo || ''
  form.productId = r.productId ?? null
  sourceProductId.value = r.productId ?? null
  form.assigneeId = r.assigneeId ?? null
  form.assigneeName = r.assigneeName || ''
  form.urgency = r.urgency || 'normal'
  form.expectDate = r.expectDate || ''
  form.needResample = Number(r.needResample || 0)
  form.description = r.description || ''
  form.remark = r.remark || ''
  form.cutoverMode = r.cutoverMode || ''
  localId.value = r.requirementId ?? props.requirementId ?? null
}

function initRows(items: Record<string, any>[]) {
  rows.value = (items || []).map((item, index) => ({
    key: `item-${index}`,
    persisted: true,
    module: item.module as ChangeModule,
    action: item.action || 'ADD',
    targetLabel: item.targetLabel || '',
    oldValue: item.oldValue || '',
    newValue: item.newValue || '',
    remark: item.remark || '',
  }))
  const modules = Array.from(new Set(rows.value.map((row) => row.module)))
  picked.value = modules.length ? modules : ['BOM', 'ROUTING', 'FILM']
}

async function loadItems(requirementId: number) {
  itemsLoading.value = true
  itemsLoadFailed.value = false
  try {
    const res: any = await listRequirementItems(requirementId)
    initRows(Array.isArray(res?.data) ? res.data : [])
  } catch {
    initRows([])
    itemsLoadFailed.value = true
    ElMessage.error('明细加载失败，请重新打开需求')
  } finally {
    itemsLoading.value = false
  }
}

function autoTitle() {
  const prefix = form.bizNo || '需求'
  const text = (form.description || '').trim().slice(0, 30)
  return text ? `${prefix} ${text}` : prefix
}

function itemPayload(row: Row) {
  return {
    module: row.module,
    action: row.action,
    targetLabel: row.targetLabel || null,
    oldValue: row.oldValue || null,
    newValue: row.newValue || null,
    remark: row.remark || null,
  }
}

async function save(mode: 'draft' | 'submit') {
  if (!canEditDraft.value && !canSupplement.value) {
    ElMessage.error('当前状态不可保存；评审中仅指派人可补录明细')
    return
  }
  if (canSupplement.value) {
    if (mode !== 'draft' || !localId.value || !pendingRows.value.length || itemsLoading.value || itemsLoadFailed.value) return
  } else {
    if (mode === 'submit' && submitHint.value) {
      ElMessage.warning(submitHint.value)
      return
    }
    const valid = await formRef.value?.validate().catch(() => false)
    if (valid === false) return
  }
  savingInner.value = true
  try {
    if (canSupplement.value && localId.value) {
      const appendedRows = [...pendingRows.value]
      await saveRequirementItems(localId.value, appendedRows.map(itemPayload))
      appendedRows.forEach((row) => { row.persisted = true })
      ElMessage.success('已保存补录，仍处于评审中')
      emit('saved', { requirementId: localId.value, mode: 'draft' })
      return
    }
    const payload: Record<string, unknown> = {
      requirementType: form.requirementType,
      title: form.title?.trim() || autoTitle(),
      description: form.description,
      urgency: form.urgency,
      expectDate: form.expectDate || null,
      needResample: form.needResample,
      bizCategory: form.requirementType === 'CHANGE' ? form.bizCategory : null,
      bizType: form.sourceType,
      bizId: form.bizId,
      bizNo: form.bizNo || null,
      productId: form.productId,
      assigneeId: form.assigneeId,
      assigneeName: form.assigneeName || null,
      cutoverMode: form.cutoverMode || null,
      remark: form.remark || null,
    }
    let requirementId = localId.value
    const isNew = !requirementId
    if (requirementId) {
      await updateRequirement({ ...payload, requirementId })
    } else {
      const created: any = await createRequirement(payload)
      requirementId = Number(created?.data || 0)
      localId.value = requirementId || null
    }
    if (isNew && requirementId) {
      await uploaderRef.value?.flushPending?.(requirementId)
    }
    if (!requirementId) throw new Error('保存失败：未返回需求单号')
    if (props.scene === 'engineering') {
      const rowsPayload = rows.value.map(itemPayload)
      await saveRequirementItems(requirementId, rowsPayload)
    }
    if (mode === 'submit') {
      await submitRequirement(requirementId)
    }
    ElMessage.success(mode === 'submit' ? '已提交' : '已保存草稿')
    emit('saved', { requirementId, mode })
  } catch (error: any) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    savingInner.value = false
  }
}

watch(
  () => props.initial,
  () => initFromInitial(),
  { immediate: true }
)

watch(
  () => props.requirementId,
  (id) => {
    localId.value = id ?? null
    if (id) void loadItems(id)
  },
  { immediate: true }
)

watch(
  () => props.initialItems,
  (items) => {
    if (items && items.length) initRows(items)
  },
  { immediate: true }
)

onMounted(async () => {
  try {
    const res: any = await listRequirementTypes()
    typeOptions.value = Array.isArray(res?.data) ? res.data : []
  } catch {
    typeOptions.value = []
  }
  if (!rows.value.length) initRows([])
})

defineExpose({ form, rows, save })
</script>

<style scoped>
.req-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.req-block {
  border: 1px solid #ebeef5;
}
.req-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.req-title {
  font-size: 15px;
  font-weight: 600;
  color: #303133;
}
.req-muted {
  color: #909399;
  font-size: 12px;
}
.req-hint {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.req-modules {
  margin: 4px 0 12px;
}
.req-module {
  margin-bottom: 12px;
}
.req-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
