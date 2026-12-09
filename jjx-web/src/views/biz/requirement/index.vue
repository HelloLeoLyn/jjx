<template>
  <div class="app-container">
    <!-- 统计/头部 -->
    <el-card shadow="never" class="head-card">
      <div class="head-row">
        <div>
          <span class="page-title">需求管理</span>
          <span class="page-desc">业务需求统一入口：变更(ECN) / 新增 / 改善 / 问题</span>
        </div>
        <div>
          <el-button type="primary" icon="Plus" v-hasPermi="['biz:requirement:add']" @click="handleAdd">
            新增需求
          </el-button>
        </div>
      </div>

      <!-- 类型 tab -->
      <el-tabs v-model="typeTab" @tab-change="handleSearch">
        <el-tab-pane label="全部" name="" />
        <el-tab-pane v-for="t in typeOptions" :key="t.value" :label="t.label" :name="t.value" />
      </el-tabs>

      <!-- 搜索 -->
      <el-form inline class="search-form">
        <el-form-item label="单号">
          <el-input v-model="queryParams.requirementNo" placeholder="RQ-xxx" clearable style="width: 140px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="queryParams.title" placeholder="标题关键字" clearable style="width: 160px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="queryParams.requirementStatus" placeholder="全部" clearable style="width: 110px">
            <el-option v-for="s in statusOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="业务类型">
          <el-select v-model="queryParams.bizCategory" placeholder="全部" clearable style="width: 130px">
            <el-option
              v-for="d in bizCategoryOptions"
              :key="d.itemValue"
              :label="d.label || d.itemValue"
              :value="d.itemValue"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="handleSearch">搜索</el-button>
          <el-button icon="Refresh" @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 列表 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="list" border stripe>
        <el-table-column label="单号" prop="requirementNo" width="130" fixed="left">
          <template #default="{ row }">
            <el-link type="primary" underline="never" @click="handleView(row)">{{ row.requirementNo }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.requirementType)" size="small">{{ typeLabel(row.requirementType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标题" prop="title" min-width="220" show-overflow-tooltip />
        <el-table-column label="业务类型" width="110" align="center">
          <template #default="{ row }">
            <span v-if="row.requirementType === 'CHANGE' && row.bizCategory">{{ bizCategoryLabel(row.bizCategory) }}</span>
            <span v-else style="color:#c0c4cc">-</span>
          </template>
        </el-table-column>
        <el-table-column label="来源单据" width="190">
          <template #default="{ row }">
            <span v-if="row.bizNo">{{ sourceDocLabel(row) }}</span>
            <span v-else style="color:#c0c4cc">-</span>
          </template>
        </el-table-column>
        <el-table-column label="产品" min-width="150">
          <template #default="{ row }">{{ productLabel(row.productId) }}</template>
        </el-table-column>
        <el-table-column label="指派给" width="100" align="center">
          <template #default="{ row }">{{ row.assigneeName || '-' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.requirementStatus)">{{ statusLabel(row.requirementStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="申请人" prop="applicantName" width="90" align="center" />
        <el-table-column label="创建时间" prop="createTime" width="160" align="center" />
        <el-table-column label="操作" width="340" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" icon="DocumentCopy" @click="handleCopy(row)">复制</el-button>
            <el-button v-if="canProcess(row)" link type="primary" @click="handleProcess(row)">处理</el-button>
            <el-button v-if="canEdit(row)" link type="primary" icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button v-if="row.requirementStatus === RequirementStatusEnum.DRAFT.value" link type="warning" icon="Upload" @click="handleSubmit(row)">提交</el-button>
            <el-button v-if="row.requirementStatus === RequirementStatusEnum.REVIEWING.value" link type="warning" icon="Stamp" @click="openApproval(row)">审核</el-button>
            <el-button v-if="row.requirementStatus === RequirementStatusEnum.APPROVED.value" link type="primary" icon="CaretRight" @click="handleExecute(row)">执行</el-button>
            <el-button v-if="row.requirementStatus === RequirementStatusEnum.EXECUTING.value" link type="success" icon="Select" @click="handleEffective(row)">生效</el-button>
            <el-button v-if="row.requirementStatus === RequirementStatusEnum.EXECUTING.value" link type="info" icon="Finished" @click="handleClose(row)">关闭</el-button>
            <el-button v-if="canDelete(row)" link type="danger" icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" @pagination="getList" />
    </el-card>

    <!-- 新增/编辑弹窗：业务只提需求，工程内容在被派人处理页 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="900px" append-to-body destroy-on-close>
      <RequirementForm
        v-if="dialogVisible"
        scene="biz"
        :requirement-id="editingId"
        :initial="editingRow"
        @saved="onSaved"
        @cancel="dialogVisible = false"
      />
    </el-dialog>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="需求详情" width="640px" append-to-body>
      <el-descriptions :column="2" border v-if="detail">
        <el-descriptions-item label="单号">{{ detail.requirementNo }}</el-descriptions-item>
        <el-descriptions-item label="类型">{{ typeLabel(detail.requirementType) }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTag(detail.requirementStatus)" size="small">{{ statusLabel(detail.requirementStatus) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="业务类型">{{ bizCategoryLabel(detail.bizCategory) }}</el-descriptions-item>
        <el-descriptions-item label="来源单据">{{ detail.bizNo ? sourceDocLabel(detail) : '-' }}</el-descriptions-item>
        <el-descriptions-item label="产品">{{ productLabel(detail.productId) }}</el-descriptions-item>
        <el-descriptions-item label="指派给">{{ detail.assigneeName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="标题" :span="2">{{ detail.title }}</el-descriptions-item>
        <el-descriptions-item label="描述" :span="2">{{ detail.description || '-' }}</el-descriptions-item>
        <template v-if="detail.requirementType === 'CHANGE'">
          <el-descriptions-item label="是否需要打样">{{ detail.needResample === 1 ? '是' : '否' }}</el-descriptions-item>
          <el-descriptions-item label="切入方式">{{ detail.cutoverMode === 'IMMEDIATE' ? '立即切入' : detail.cutoverMode === 'BATCH' ? '按批切换' : '-' }}</el-descriptions-item>
        </template>
        <el-descriptions-item label="申请人">{{ detail.applicantName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="期望完成">{{ detail.expectDate || '-' }}</el-descriptions-item>
        <el-descriptions-item label="审批意见" :span="2">{{ detail.reviewRemark || '-' }}</el-descriptions-item>
        <el-descriptions-item label="执行人">{{ detail.executeBy || '-' }}</el-descriptions-item>
        <el-descriptions-item label="开始执行">{{ detail.executeTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="执行结果" :span="2">{{ detail.executeResult || '-' }}</el-descriptions-item>
        <el-descriptions-item label="关闭时间">{{ detail.closeTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="备注" :span="2">{{ detail.remark || '-' }}</el-descriptions-item>
      </el-descriptions>
      <el-table
        v-if="detail?.requirementType === 'CHANGE'"
        :data="detailItems"
        border
        size="small"
        style="margin-top: 12px"
        empty-text="工程还没录变更明细"
      >
        <el-table-column label="模块" width="90">
          <template #default="{ row }">{{ moduleLabel(row.module) }}</template>
        </el-table-column>
        <el-table-column label="动作" width="70">
          <template #default="{ row }">{{ actionLabel(row.action) }}</template>
        </el-table-column>
        <el-table-column label="对象" prop="targetLabel" min-width="120" />
        <el-table-column label="原值" prop="oldValue" min-width="90" />
        <el-table-column label="改成" prop="newValue" min-width="140" />
        <el-table-column label="依据" prop="remark" min-width="100" />
      </el-table>
      <el-divider content-position="left">附件</el-divider>
      <el-table v-if="attachments.length" :data="attachments" size="small" border>
        <el-table-column label="文件" min-width="220">
          <template #default="{ row }">
            <el-link type="primary" underline="never" @click="downloadAttachment(row)">{{ row.fileName }}</el-link>
          </template>
        </el-table-column>
        <el-table-column prop="createBy" label="上传人" width="100" align="center" />
        <el-table-column prop="createTime" label="上传时间" width="160" align="center" />
        <el-table-column label="操作" width="80" align="center">
          <template #default="{ row }">
            <el-button v-hasPermi="['biz:requirement:edit']" link type="danger" @click="removeAttachment(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <p v-else class="req-empty">暂无附件</p>

      <template #footer>
        <el-button v-if="detail?.requirementType === 'CHANGE'" type="primary" icon="Printer" @click="handlePrint(detail)">打印变更通知</el-button>
        <el-button
          v-if="canUpgrade(detail)"
          type="warning"
          icon="RefreshRight"
          @click="handleUpgrade(detail)"
          >升版 BOM/工艺</el-button
        >
        <el-button @click="detailVisible = false">关 闭</el-button>
      </template>
    </el-dialog>

    <!-- 四部门会签弹窗 -->
    <ApprovalDialog v-model:visible="approvalVisible" :requirement="approvalRow" @signed="getList" />
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: 'Requirement' })

import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '@/store/modules/user'
import { ElMessage, ElMessageBox } from 'element-plus'
import ApprovalDialog from './components/ApprovalDialog.vue'
import { RequirementStatusEnum } from '@/enums/biz/RequirementEnum'
import { useDict } from '@/composables/useDict'
import {
  pageRequirement, getRequirement,
  removeRequirement, submitRequirement, executeRequirement, closeRequirement, upgradeRequirement,
  markRequirementEffective, listRequirementItems, listRequirementTypes, listRequirementStatuses,
} from '@/api/biz/requirement'
import RequirementForm from './components/RequirementForm.vue'
import { attachmentApi } from '@/api/system/attachment'
import { ensureProductLabels, productLabel } from '@/composables/useProductLabel'
import { ChangeActionEnum, ChangeModuleEnum } from '@/views/engineering/change-request/enums'

const router = useRouter()
const userStore = useUserStore()

// ===== 状态选项 =====
const typeOptions = ref<{ value: string; label: string }[]>([])
const statusOptions = ref<{ value: number; label: string }[]>([])
const typeTab = ref('')
const { options: bizCategoryOptions } = useDict('requirement_biz_category')

type TagType = 'danger' | 'success' | 'warning' | 'info' | 'primary'
function typeLabel(v?: string) { return typeOptions.value.find(t => t.value === v)?.label || v || '-' }
function typeTag(v?: string): TagType {
  return ({ CHANGE: 'danger', ADD: 'success', IMPROVE: 'warning', ISSUE: 'info' } as Record<string, TagType>)[v || ''] || 'info'
}
function statusLabel(v?: number) { return statusOptions.value.find(s => s.value === v)?.label || '-' }
function statusTag(v?: number): TagType {
  return ({ 1: 'info', 2: 'warning', 3: 'success', 4: 'primary', 5: 'info', 6: 'danger', 7: 'success' } as Record<number, TagType>)[v || 0] || 'info'
}
const SOURCE_DOC_LABELS: Record<string, string> = {
  product: '产品',
  quotation: '报价单',
  sales_order: '销售订单',
  sample_order: '打样单',
}
function sourceDocLabel(row: Record<string, any>) {
  const type = row?.bizType || ''
  return row?.bizNo ? `${SOURCE_DOC_LABELS[type] || type}: ${row.bizNo}` : '-'
}
function bizCategoryLabel(v?: string) {
  if (!v) return '-'
  const item = bizCategoryOptions.value.find((d) => d.itemValue === v)
  return item?.label || v
}
function moduleLabel(v?: string) { return v ? ChangeModuleEnum.getLabel(v as never) : '-' }
function actionLabel(v?: string) { return v ? ChangeActionEnum.getLabel(v as never) : '-' }

// ===== 列表 =====
const loading = ref(false)
const list = ref<any[]>([])
const total = ref(0)
const queryParams = reactive({
  pageNum: 1, pageSize: 10,
  requirementNo: '', title: '', requirementStatus: undefined as number | undefined,
  bizCategory: undefined as string | undefined,
})

async function getList() {
  loading.value = true
  try {
    const params: Record<string, unknown> = { ...queryParams }
    if (typeTab.value) params.requirementType = typeTab.value
    else delete params.requirementType
    const res: any = await pageRequirement(params)
    if (res.code === 200) {
      list.value = res.data?.records || []
      total.value = Number(res.data?.total || 0)
      void ensureProductLabels(list.value.map((row) => row.productId))
    }
  } finally {
    loading.value = false
  }
}
function handleSearch() { queryParams.pageNum = 1; getList() }
function handleReset() {
  Object.assign(queryParams, { pageNum: 1, pageSize: 10, requirementNo: '', title: '', requirementStatus: undefined, bizCategory: undefined })
  typeTab.value = ''
  getList()
}

// ===== 新增/编辑（共用 RequirementForm，scene=biz） =====
const dialogVisible = ref(false)
const dialogTitle = ref('新增需求')
const editingId = ref<number | null>(null)
const editingRow = ref<Record<string, any> | null>(null)
const detailVisible = ref(false)
const detail = ref<any>(null)
const detailItems = ref<Record<string, any>[]>([])
const attachments = ref<Record<string, any>[]>([])

function handleAdd() {
  editingId.value = null
  editingRow.value = null
  dialogTitle.value = '新增需求'
  dialogVisible.value = true
}

function handleCopy(row: any) {
  editingId.value = null
  editingRow.value = {
    ...row,
    requirementId: undefined,
    requirementNo: undefined,
    requirementStatus: undefined,
    reviewerName: undefined,
    reviewRemark: undefined,
    executeBy: undefined,
    executeResult: undefined,
  }
  dialogTitle.value = `复制需求（源 ${row.requirementNo}）`
  dialogVisible.value = true
}

function handleEdit(row: any) {
  editingId.value = Number(row.requirementId)
  editingRow.value = { ...row }
  dialogTitle.value = `编辑需求【${row.requirementNo}】`
  dialogVisible.value = true
}

function onSaved() {
  dialogVisible.value = false
  getList()
}

// ===== 详情 =====
async function handleView(row: any) {
  const res: any = await getRequirement(row.requirementId)
  detail.value = res.data
  void ensureProductLabels([detail.value?.productId])
  detailItems.value = []
  detailVisible.value = true
  try {
    const items: any = await listRequirementItems(row.requirementId)
    detailItems.value = Array.isArray(items?.data) ? items.data : []
  } catch {
    detailItems.value = []
  }
  await loadAttachments(row.requirementId)
}

async function loadAttachments(requirementId: number) {
  attachments.value = []
  try {
    const res: any = await attachmentApi.list('biz_requirement', requirementId)
    attachments.value = Array.isArray(res?.data) ? res.data : []
  } catch {
    attachments.value = []
  }
}

function downloadAttachment(row: any) {
  window.open(attachmentApi.downloadUrl(Number(row.id || row.attachmentId)), '_blank')
}

function removeAttachment(row: any) {
  ElMessageBox.confirm(`确认删除附件「${row.fileName}」？`, '删除附件', { type: 'warning' })
    .then(() => attachmentApi.remove(Number(row.id)))
    .then(() => {
      ElMessage.success('已删除')
      if (detail.value?.requirementId) void loadAttachments(detail.value.requirementId)
    })
    .catch(() => {})
}

// ===== 操作 =====
function canProcess(row: any) {
  return canEdit(row) && row.assigneeId != null && userStore.userId != null &&
    String(row.assigneeId) === String(userStore.userId)
}
function handleProcess(row: any) {
  void router.push({
    path: '/engineering/change-request',
    query: { requirementId: String(row.requirementId) },
  })
}
function canEdit(row: any) { return row.requirementStatus === RequirementStatusEnum.DRAFT.value || row.requirementStatus === RequirementStatusEnum.REJECTED.value }
function canDelete(row: any) { return row.requirementStatus === RequirementStatusEnum.DRAFT.value }

function handleSubmit(row: any) {
  ElMessageBox.confirm(`确认提交需求「${row.requirementNo}」进入评审？`, '提交确认', { type: 'warning' })
    .then(async () => {
      await submitRequirement(row.requirementId)
      ElMessage.success('已提交评审，等待四部门会签')
      getList()
    }).catch(() => {})
}

// ===== 四部门会签 =====
const approvalVisible = ref(false)
const approvalRow = ref<any>(null)
function openApproval(row: any) {
  approvalRow.value = row
  approvalVisible.value = true
}

function handleExecute(row: any) {
  ElMessageBox.confirm(`确认开始执行「${row.requirementNo}」？`, '开始执行', { type: 'warning' })
    .then(() => executeRequirement(row.requirementId))
    .then(() => { ElMessage.success('已开始执行'); getList() })
    .catch(() => {})
}

function handleEffective(row: any) {
  ElMessageBox.confirm(`确认「${row.requirementNo}」的变更已落到业务表并置为已生效？`, '确认生效', { type: 'warning' })
    .then(() => markRequirementEffective(row.requirementId))
    .then(() => { ElMessage.success('已置为已生效'); getList() })
    .catch(() => {})
}

function handleClose(row: any) {
  ElMessageBox.prompt('请输入执行结果（可留空）', '关闭需求单', {
    inputPlaceholder: '执行结果/完成情况',
    inputValidator: () => true,
  })
    .then(({ value }) => closeRequirement(row.requirementId, value || undefined))
    .then(() => { ElMessage.success('已关闭'); getList() })
    .catch(() => {})
}

function handleDelete(row: any) {
  ElMessageBox.confirm(`确认删除「${row.requirementNo}」？`, '警告', { type: 'warning' })
    .then(() => removeRequirement(row.requirementId))
    .then(() => { ElMessage.success('删除成功'); getList() })
    .catch(() => {})
}

// 打印变更通知（QR-030）
function handlePrint(row: any) {
  window.open(`/print/requirement/${row.requirementId}`, '_blank')
}

// ===== 变更升版（复制 BOM/工艺路线新版本） =====
function canUpgrade(d: any) {
  return (
    d?.requirementType === 'CHANGE' &&
    (d.requirementStatus === RequirementStatusEnum.APPROVED.value || d.requirementStatus === RequirementStatusEnum.EXECUTING.value) &&
    d.bizType === 'product' &&
    !!d.bizId
  )
}
function handleUpgrade(d: any) {
  ElMessageBox.prompt('请输入新版本号（如 V2.0，不能与现有版本重复）', '变更升版', {
    inputPlaceholder: '新版本号，如 V2.0',
    inputValidator: (v: string) => (v && v.trim() ? true : '版本号不能为空'),
  })
    .then(async ({ value }) => {
      const res: any = await upgradeRequirement(d.requirementId, value.trim())
      const logs: string[] = res?.data?.logs || []
      ElMessageBox.alert(
        `<div style="text-align:left;line-height:1.9">${logs.map((l) => '· ' + l).join('<br>')}</div>`,
        '升版结果',
        { dangerouslyUseHTMLString: true, confirmButtonText: '知道了' },
      )
    })
    .catch(() => {})
}

onMounted(async () => {
  const [t, s] = await Promise.all([listRequirementTypes(), listRequirementStatuses()])
  typeOptions.value = (t as any).data || []
  statusOptions.value = (s as any).data || []
  getList()
})
</script>

<style scoped>
.req-empty { color: #909399; font-size: 12px; margin: 4px 0 0; }
.head-card { margin-bottom: 12px; }
.head-row { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.page-title { font-size: 16px; font-weight: 600; }
.page-desc { margin-left: 12px; color: #909399; font-size: 12px; }
.search-form { margin-top: 4px; }
.table-card { margin-bottom: 16px; }
</style>
