<template>
  <div class="app-container work-item-page">
    <el-card shadow="never">
      <div class="page-head">
        <div>
          <h2 class="page-title">工程任务</h2>
          <p class="page-desc">
            规范准备按产品派发，工程出图按订单明细派发；规范版本是唯一交付物，任务只承载需求、派工与复评。
          </p>
        </div>
        <div class="tools">
          <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width: 130px" @change="handleSearch">
            <el-option
              v-for="item in WorkItemStatusEnum.items"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-select v-model="typeFilter" placeholder="全部类型" clearable style="width: 130px" @change="handleSearch">
            <el-option
              v-for="item in WorkItemTypeEnum.items"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-checkbox v-model="overdueOnly" @change="handleSearch">只看逾期</el-checkbox>
          <el-input
            v-model="keyword"
            placeholder="订单号 / 产品编码或名称"
            clearable
            style="width: 220px"
            @keyup.enter="handleSearch"
            @clear="handleSearch"
          />
          <el-button @click="handleSearch">查询</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="rows" border size="small" row-key="id">
        <el-table-column label="任务" width="76">
          <template #default="{ row }">#{{ row.id }}</template>
        </el-table-column>
        <el-table-column label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="WorkItemTypeEnum.getTagProps(row.type).type">
              {{ WorkItemTypeEnum.getLabel(row.type) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="产品" min-width="160">
          <template #default="{ row }">
            <div>{{ row.productCode || '—' }}</div>
            <div class="sub-line">{{ row.productName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="规范版本" width="110" align="center">
          <template #default="{ row }">{{ row.specVersionNo || '—' }}</template>
        </el-table-column>
        <el-table-column label="订单 / 需求" min-width="150">
          <template #default="{ row }">
            <el-link v-if="row.orderNo" type="primary" :underline="false" @click="openOrder(row)">
              {{ row.orderNo }}
            </el-link>
            <span v-else>—</span>
            <div class="sub-line">关联明细 {{ row.demandCount }} 条</div>
          </template>
        </el-table-column>
        <el-table-column label="工程组 / 负责人" min-width="150">
          <template #default="{ row }">
            <div>{{ row.assigneeName || '组队列' }}</div>
            <div class="sub-line">{{ row.groupKey || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="期望时间" width="110" align="center">
          <template #default="{ row }">
            <span :class="{ overdue: row.overdue }">{{ row.expectDate || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="WorkItemStatusEnum.getTagProps(row.status).type">
              {{ WorkItemStatusEnum.getLabel(row.status) }}
            </el-tag>
            <el-tooltip v-if="row.closeReason" :content="row.closeReason" placement="top">
              <div class="sub-line">原因</div>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="催办" width="100" align="center">
          <template #default="{ row }">
            <span v-if="row.urgeCount">{{ row.urgeCount }} 次</span>
            <span v-else>—</span>
            <div v-if="row.lastUrgeTime" class="sub-line">{{ formatTime(row.lastUrgeTime) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="250" align="center">
          <template #default="{ row }">
            <template v-if="row.status === WorkItemStatusEnum.PENDING.value">
              <el-button v-if="row.type === WorkItemTypeEnum.SPEC_PREP.value" type="primary" link @click="openSpec(row)"
                >去制定规范</el-button
              >
              <el-button v-if="row.type === WorkItemTypeEnum.DRAWING.value && canEdit" type="primary" link @click="openComplete(row)"
                >上传并完成</el-button
              >
              <el-button v-if="canManage" type="warning" link @click="openReassign(row)">改派</el-button>
              <el-button v-if="canManage" type="warning" link @click="doUrge(row)">催办</el-button>
              <el-button v-if="canManage" type="danger" link @click="doWithdraw(row)">撤回</el-button>
              <el-button link @click="openDetail(row)">详情</el-button>
            </template>
            <template v-else>
              <el-button v-if="row.attachmentId" type="primary" link @click="openImage(row)">查看图片</el-button>
              <el-button v-if="row.type === WorkItemTypeEnum.DRAWING.value && canEdit" link @click="doReopen(row)"
                >重开</el-button
              >
              <el-button link @click="openDetail(row)">详情</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>

      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="pageNum"
        v-model:limit="pageSize"
        @pagination="loadList"
      />
    </el-card>

    <el-dialog v-model="detailVisible" title="工程任务详情" width="760px" destroy-on-close>
      <el-descriptions v-if="currentTask" :column="2" size="small" border>
        <el-descriptions-item label="类型">{{ WorkItemTypeEnum.getLabel(currentTask.type) }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ WorkItemStatusEnum.getLabel(currentTask.status) }}</el-descriptions-item>
        <el-descriptions-item label="产品">{{ currentTask.productCode }} {{ currentTask.productName }}</el-descriptions-item>
        <el-descriptions-item label="工程组">{{ currentTask.groupKey || '—' }}</el-descriptions-item>
        <el-descriptions-item label="负责人">{{ currentTask.assigneeName || '组队列' }}</el-descriptions-item>
        <el-descriptions-item label="期望时间">{{ currentTask.expectDate || '—' }}</el-descriptions-item>
        <el-descriptions-item label="规范版本">{{ currentTask.specVersionNo || '—' }}</el-descriptions-item>
        <el-descriptions-item label="关闭原因">{{ currentTask.closeReason || '—' }}</el-descriptions-item>
      </el-descriptions>
      <el-table v-if="currentTask?.demands?.length" :data="currentTask.demands" border size="small" class="demand-table">
        <el-table-column label="订单" prop="orderNo" width="130" />
        <el-table-column label="明细" prop="orderItemId" width="80" />
        <el-table-column label="客户版本" prop="customerVersion" width="110" />
        <el-table-column label="变化项" prop="changeDescription" min-width="140" show-overflow-tooltip />
        <el-table-column label="复评" width="130">
          <template #default="{ row }">{{ demandLabel(row) }}</template>
        </el-table-column>
        <el-table-column label="关闭原因" prop="closeReason" min-width="140" show-overflow-tooltip />
      </el-table>
    </el-dialog>

    <el-dialog v-model="completeVisible" title="上传工厂确认图并完成" width="560px" destroy-on-close>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="图片归属自动锁定为本订单明细；作业规范里的标准确认图只是模板，不能代替本单工厂确认图。"
        class="complete-tip"
      />
      <el-descriptions v-if="currentTask" :column="1" size="small" border>
        <el-descriptions-item label="产品">{{ currentTask.productCode }} {{ currentTask.productName }}</el-descriptions-item>
        <el-descriptions-item label="订单 / 明细">{{ currentTask.orderNo }} / #{{ currentTask.orderItemId }}</el-descriptions-item>
        <el-descriptions-item label="作业规范版本">{{ currentTask.specVersionNo || '—' }}</el-descriptions-item>
      </el-descriptions>
      <div class="upload-block">
        <AttachmentUploader
          v-if="currentTask && completeVisible"
          biz-type="order_confirmation_item"
          :biz-id="currentTask.orderItemId || 0"
          :multiple="false"
          :accept="['.png', '.jpg', '.jpeg', '.webp']"
          :max-size-mb="10"
          button-text="上传确认图"
          tip="支持 PNG / JPG / WEBP，单张不超过 10MB；上传后点「确认完成」回写齐套。"
          @success="onUploaded"
        />
        <div v-if="pendingAttachmentId" class="sub-line">已上传附件 #{{ pendingAttachmentId }}</div>
      </div>
      <template #footer>
        <el-button @click="completeVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="!pendingAttachmentId" @click="submitComplete">
          确认完成
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reassignVisible" title="改派工程任务" width="420px" destroy-on-close>
      <UserSelect v-model="reassignUserId" placeholder="选择新的责任人" />
      <template #footer>
        <el-button @click="reassignVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="!reassignUserId" @click="submitReassign">
          确认改派
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import UserSelect from '@/components/system/UserSelect.vue'
import { attachmentApi } from '@/api/system/attachment'
import { workItemApi } from '@/api/engineering/workItem'
import { WorkItemDemandStatusEnum, WorkItemStatusEnum, WorkItemTypeEnum } from '@/enums/engineering/WorkItemEnum'
import { useUserStore } from '@/store/modules/user'
import type { WorkItemDemandVO, WorkItemVO } from '@/types/engineering/workItem'

defineOptions({ name: 'EngineeringWorkItem' })

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const rows = ref<WorkItemVO[]>([])
const total = ref(0)
const loading = ref(false)
const pageNum = ref(1)
const pageSize = ref(20)
const statusFilter = ref('')
const typeFilter = ref('')
const overdueOnly = ref(false)
const keyword = ref('')

const detailVisible = ref(false)
const completeVisible = ref(false)
const reassignVisible = ref(false)
const submitting = ref(false)
const currentTask = ref<WorkItemVO | null>(null)
const pendingAttachmentId = ref<number | null>(null)
const reassignUserId = ref<number | null>(null)

const canEdit = computed(() => userStore.hasPermission('engineering:work-item:edit'))
const canManage = computed(() => userStore.hasPermission('engineering:work-item:manage'))

function formatTime(value?: string | null) {
  return value ? value.replace('T', ' ').slice(0, 16) : ''
}

function demandLabel(row: WorkItemDemandVO) {
  if (row.status === WorkItemDemandStatusEnum.CLOSED.value) {
    if (row.reassessResult === 'READY') return '复评通过'
    if (row.reassessResult === 'DRAWING') return '转工程出图'
    if (row.reassessResult === 'DONE') return '出图完成'
    return WorkItemDemandStatusEnum.getLabel(row.status)
  }
  return WorkItemDemandStatusEnum.getLabel(row.status)
}

async function loadList() {
  loading.value = true
  try {
    const res = await workItemApi.page({
      status: statusFilter.value || undefined,
      type: typeFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      overdue: overdueOnly.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    rows.value = res.data?.records ?? []
    total.value = res.data?.total ?? 0
  } catch (error) {
    console.error('加载工程任务失败', error)
    ElMessage.error('加载工程任务失败')
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  pageNum.value = 1
  loadList()
}

function openOrder(row: WorkItemVO) {
  if (row.orderId) router.push(`/dashboard/order/detail/${row.orderId}`)
}

function openSpec(row: WorkItemVO) {
  router.push(`/engineering/work-spec?productId=${row.productId}`)
}

async function openDetail(row: WorkItemVO) {
  currentTask.value = (await workItemApi.detail(row.id)).data ?? row
  detailVisible.value = true
}

function openComplete(row: WorkItemVO) {
  currentTask.value = row
  pendingAttachmentId.value = null
  completeVisible.value = true
}

function openReassign(row: WorkItemVO) {
  currentTask.value = row
  reassignUserId.value = row.assigneeId
  reassignVisible.value = true
}

function onUploaded(attachmentId: number) {
  pendingAttachmentId.value = Number(attachmentId)
}

async function submitComplete() {
  if (!currentTask.value) return
  if (!pendingAttachmentId.value) {
    ElMessage.warning('请先上传工厂确认图')
    return
  }
  submitting.value = true
  try {
    const res = await workItemApi.complete(currentTask.value.id, pendingAttachmentId.value)
    const task = res.data
    if (task?.status === WorkItemStatusEnum.DONE.value) {
      ElMessage.success('工程任务已完成，订单确认资料已回写齐套')
      completeVisible.value = false
    } else {
      ElMessage.warning(task?.closeReason || '工程任务已失效，请重新发起')
      completeVisible.value = false
    }
    await loadList()
  } catch (error) {
    console.error('完成工程出图失败', error)
    ElMessage.error('完成工程出图失败')
  } finally {
    submitting.value = false
  }
}

async function submitReassign() {
  if (!currentTask.value || !reassignUserId.value) return
  submitting.value = true
  try {
    await workItemApi.reassign(currentTask.value.id, reassignUserId.value)
    ElMessage.success('已改派工程任务')
    reassignVisible.value = false
    await loadList()
  } catch (error) {
    console.error('改派工程任务失败', error)
    ElMessage.error('改派工程任务失败')
  } finally {
    submitting.value = false
  }
}

async function doUrge(row: WorkItemVO) {
  try {
    await workItemApi.urge(row.id)
    ElMessage.success('已催办工程任务')
    await loadList()
  } catch (error) {
    console.error('催办工程任务失败', error)
    ElMessage.error('催办工程任务失败')
  }
}

async function doWithdraw(row: WorkItemVO) {
  try {
    const { value } = await ElMessageBox.prompt('撤回后需重新发起工程任务，请填写撤回原因', '撤回工程任务', {
      confirmButtonText: '撤回',
      cancelButtonText: '取消',
      inputValidator: (input: string) => (input && input.trim() ? true : '必须填写撤回原因'),
    })
    await workItemApi.withdraw(row.id, value)
    ElMessage.success('已撤回工程任务')
    await loadList()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      console.error('撤回工程任务失败', error)
      ElMessage.error('撤回工程任务失败')
    }
  }
}

async function doReopen(row: WorkItemVO) {
  try {
    await ElMessageBox.confirm('按当前确认结论重新发起一条出图任务？原任务保留。', '重开工程出图', {
      confirmButtonText: '重开',
      cancelButtonText: '取消',
      type: 'warning',
    })
    await workItemApi.reopen(row.id)
    ElMessage.success('已重新发起出图任务')
    await loadList()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      console.error('重开工程出图失败', error)
      ElMessage.error('重开工程出图失败')
    }
  }
}

function openImage(row: WorkItemVO) {
  if (!row.attachmentId) return
  window.open(attachmentApi.downloadUrl(row.attachmentId), '_blank')
}

onMounted(async () => {
  await loadList()
  const taskId = Number(route?.query?.taskId)
  if (!Number.isInteger(taskId) || taskId <= 0) return
  try {
    const task = (await workItemApi.detail(taskId)).data
    if (!task) return
    rows.value = [task, ...rows.value.filter((row) => row.id !== taskId)]
    if (task.status === WorkItemStatusEnum.PENDING.value && task.type === WorkItemTypeEnum.DRAWING.value && canEdit.value)
      openComplete(task)
  } catch (error) {
    console.error('打开工程任务失败', error)
    ElMessage.error('打开工程任务失败')
  }
})

defineExpose({
  rows,
  total,
  loading,
  pageNum,
  pageSize,
  statusFilter,
  typeFilter,
  overdueOnly,
  keyword,
  detailVisible,
  completeVisible,
  reassignVisible,
  currentTask,
  pendingAttachmentId,
  reassignUserId,
  canEdit,
  canManage,
  loadList,
  handleSearch,
  openSpec,
  openDetail,
  openComplete,
  onUploaded,
  submitComplete,
  submitReassign,
  doUrge,
  doWithdraw,
  doReopen,
  demandLabel,
})
</script>

<style scoped lang="scss">
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 12px;
}

.page-title {
  margin: 0 0 4px;
  font-size: 18px;
  font-weight: 600;
}

.page-desc {
  margin: 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}

.tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.sub-line {
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}

.overdue {
  color: #f56c6c;
  font-weight: 600;
}

.complete-tip {
  margin-bottom: 12px;
}

.upload-block {
  margin-top: 12px;
}

.demand-table {
  margin-top: 12px;
}
</style>
