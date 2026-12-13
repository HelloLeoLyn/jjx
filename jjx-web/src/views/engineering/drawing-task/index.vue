<template>
  <div class="app-container drawing-task-page">
    <el-card shadow="never">
      <div class="page-head">
        <div>
          <h2 class="page-title">工程出图任务</h2>
          <p class="page-desc">
            订单审核结论为「新出图」时自动派任务；从任务上传工厂确认图并完成，图片归属锁定到订单明细，回写订单确认齐套。
          </p>
        </div>
        <div class="tools">
          <el-select
            v-model="statusFilter"
            placeholder="全部状态"
            clearable
            style="width: 130px"
            @change="handleSearch"
          >
            <el-option
              v-for="item in DrawingTaskStatusEnum.items"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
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
        <el-table-column label="任务" width="80">
          <template #default="{ row }">#{{ row.id }}</template>
        </el-table-column>
        <el-table-column label="订单" width="150">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openOrder(row)">{{ row.orderNo }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="产品" min-width="170">
          <template #default="{ row }">
            <div>{{ row.productCode || '—' }}</div>
            <div class="sub-line">{{ row.productName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="作业规范版本" width="120" align="center">
          <template #default="{ row }">{{ row.specVersionNo || `#${row.specVersionId}` }}</template>
        </el-table-column>
        <el-table-column label="变化项" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.changeDescription || '—' }}</template>
        </el-table-column>
        <el-table-column label="历史参考" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.historyLabel || '—' }}</template>
        </el-table-column>
        <el-table-column label="期望时间" width="110" align="center">
          <template #default="{ row }">{{ row.expectDate || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="DrawingTaskStatusEnum.getTagProps(row.status).type">
              {{ DrawingTaskStatusEnum.getLabel(row.status) }}
            </el-tag>
            <el-tooltip v-if="row.closeReason" :content="row.closeReason" placement="top">
              <div class="sub-line">原因</div>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="催办" width="110" align="center">
          <template #default="{ row }">
            <span v-if="row.urgeCount">{{ row.urgeCount }} 次</span>
            <span v-else>—</span>
            <div v-if="row.lastUrgeTime" class="sub-line">{{ formatTime(row.lastUrgeTime) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" align="center">
          <template #default="{ row }">
            <template v-if="row.status === DrawingTaskStatusEnum.PENDING.value">
              <el-button
                v-if="canEdit"
                type="primary"
                link
                @click="openComplete(row)"
                >上传并完成</el-button
              >
              <el-button v-if="canManage" type="warning" link @click="doUrge(row)">催办</el-button>
              <el-button v-if="canManage" type="danger" link @click="doWithdraw(row)">撤回</el-button>
            </template>
            <template v-else>
              <el-button v-if="row.attachmentId" type="primary" link @click="openImage(row)"
                >查看图片</el-button
              >
              <el-button v-if="canEdit" link @click="doReopen(row)">重开</el-button>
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

    <el-dialog v-model="completeVisible" title="上传工厂确认图并完成" width="560px" destroy-on-close>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="图片归属自动锁定为本订单明细；作业规范里的标准确认图只是模板，不能代替本单工厂确认图。"
        class="complete-tip"
      />
      <el-descriptions v-if="currentTask" :column="1" size="small" border>
        <el-descriptions-item label="订单">{{ currentTask.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="产品">
          {{ currentTask.productCode }} {{ currentTask.productName }}
        </el-descriptions-item>
        <el-descriptions-item label="作业规范版本">
          {{ currentTask.specVersionNo || `#${currentTask.specVersionId}` }}
        </el-descriptions-item>
        <el-descriptions-item label="订单明细">#{{ currentTask.orderItemId }}</el-descriptions-item>
        <el-descriptions-item v-if="currentTask.changeDescription" label="变化项">
          {{ currentTask.changeDescription }}
        </el-descriptions-item>
      </el-descriptions>

      <div class="upload-block">
        <AttachmentUploader
          v-if="currentTask && completeVisible"
          biz-type="order_confirmation_item"
          :biz-id="currentTask.orderItemId"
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
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import { attachmentApi } from '@/api/system/attachment'
import { drawingTaskApi } from '@/api/sales/drawingTask'
import { DrawingTaskStatusEnum } from '@/enums/sales/DrawingTaskEnum'
import { useUserStore } from '@/store/modules/user'
import type { DrawingTaskStatus, DrawingTaskVO } from '@/types/sales/drawingTask'

defineOptions({ name: 'EngineeringDrawingTask' })

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const rows = ref<DrawingTaskVO[]>([])
const total = ref(0)
const loading = ref(false)
const pageNum = ref(1)
const pageSize = ref(20)
const statusFilter = ref<DrawingTaskStatus | ''>('')
const keyword = ref('')

const completeVisible = ref(false)
const submitting = ref(false)
const currentTask = ref<DrawingTaskVO | null>(null)
const pendingAttachmentId = ref<number | null>(null)

const canEdit = computed(() => userStore.hasPermission('sales:order:confirmation:drawing:edit'))
const canManage = computed(() => userStore.hasPermission('sales:order:confirmation:drawing:manage'))

function formatTime(value?: string | null) {
  return value ? value.replace('T', ' ').slice(0, 16) : ''
}

async function loadList() {
  loading.value = true
  try {
    const res = await drawingTaskApi.page({
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    rows.value = res.data?.records ?? []
    total.value = res.data?.total ?? 0
  } catch (error) {
    console.error('加载工程出图任务失败', error)
    ElMessage.error('加载工程出图任务失败')
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  pageNum.value = 1
  loadList()
}

function openOrder(row: DrawingTaskVO) {
  router.push(`/dashboard/order/detail/${row.orderId}`)
}

function openComplete(row: DrawingTaskVO) {
  currentTask.value = row
  pendingAttachmentId.value = null
  completeVisible.value = true
}

function onUploaded(attachmentId: number) {
  pendingAttachmentId.value = Number(attachmentId)
}

/** 完成：后端可能把任务置失效（基准/结论变化），此时按返回状态提示重新发起。 */
async function submitComplete() {
  if (!currentTask.value) return
  if (!pendingAttachmentId.value) {
    ElMessage.warning('请先上传工厂确认图')
    return
  }
  submitting.value = true
  try {
    const res = await drawingTaskApi.complete(currentTask.value.id, pendingAttachmentId.value)
    const task = res.data
    if (task?.status === 'DONE') {
      ElMessage.success('出图任务已完成，订单确认资料已回写齐套')
      completeVisible.value = false
    } else {
      ElMessage.warning(task?.closeReason || '出图任务已失效，请重新发起')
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

async function doUrge(row: DrawingTaskVO) {
  try {
    await drawingTaskApi.urge(row.id)
    ElMessage.success('已催办工程出图')
    await loadList()
  } catch (error) {
    console.error('催办工程出图失败', error)
    ElMessage.error('催办工程出图失败')
  }
}

async function doWithdraw(row: DrawingTaskVO) {
  try {
    const { value } = await ElMessageBox.prompt('撤回后需重新发起出图任务，请填写撤回原因', '撤回出图任务', {
      confirmButtonText: '撤回',
      cancelButtonText: '取消',
      inputValidator: (input: string) => (input && input.trim() ? true : '必须填写撤回原因'),
    })
    await drawingTaskApi.withdraw(row.id, value)
    ElMessage.success('已撤回出图任务')
    await loadList()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      console.error('撤回出图任务失败', error)
      ElMessage.error('撤回出图任务失败')
    }
  }
}

async function doReopen(row: DrawingTaskVO) {
  try {
    await ElMessageBox.confirm('按当前确认结论重新发起一条出图任务？原任务保留。', '重开工程出图', {
      confirmButtonText: '重开',
      cancelButtonText: '取消',
      type: 'warning',
    })
    await drawingTaskApi.reopen(row.id)
    ElMessage.success('已重新发起出图任务')
    await loadList()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      console.error('重开工程出图失败', error)
      ElMessage.error('重开工程出图失败')
    }
  }
}

function openImage(row: DrawingTaskVO) {
  if (!row.attachmentId) return
  window.open(attachmentApi.downloadUrl(row.attachmentId), '_blank')
}

onMounted(async () => {
  await loadList()
  const taskId = Number(route?.query?.taskId)
  if (!Number.isInteger(taskId) || taskId <= 0) return
  try {
    const task = (await drawingTaskApi.detail(taskId)).data
    if (!task) return
    rows.value = [task, ...rows.value.filter(row => row.id !== taskId)]
    if (task.status === DrawingTaskStatusEnum.PENDING.value && canEdit.value) openComplete(task)
  } catch (error) {
    console.error('打开工程出图任务失败', error)
    ElMessage.error('打开工程出图任务失败')
  }
})

defineExpose({
  rows,
  total,
  loading,
  pageNum,
  pageSize,
  statusFilter,
  keyword,
  completeVisible,
  currentTask,
  pendingAttachmentId,
  canEdit,
  canManage,
  loadList,
  handleSearch,
  openComplete,
  onUploaded,
  submitComplete,
  doUrge,
  doWithdraw,
  doReopen,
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

.complete-tip {
  margin-bottom: 12px;
}

.upload-block {
  margin-top: 12px;
}
</style>
