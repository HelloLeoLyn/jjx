<template>
  <div class="app-container cr-page">
    <template v-if="view === 'list'">
      <el-card shadow="never">
        <div class="cr-head">
          <div>
            <h2 class="cr-page-title">变更需求</h2>
            <p class="cr-page-desc">
              业务提的需求在「待我处理」里；点处理进入工程处理页，填产品与要改的工程资料后提交。
            </p>
          </div>
          <div class="cr-tools">
            <el-input
              v-model="keyword"
              size="small"
              placeholder="单号 / 标题"
              clearable
              style="width: 200px"
              @keyup.enter="handleSearch"
            />
            <el-button size="small" @click="handleSearch">查询</el-button>
            <el-button size="small" type="primary" v-hasPermi="['biz:requirement:add']" @click="startCreate">+ 新增变更</el-button>
          </div>
        </div>

        <el-radio-group v-model="tab" size="small" class="cr-tabs" @change="handleSearch">
          <el-radio-button value="mine">待我处理</el-radio-button>
          <el-radio-button value="all">全部变更</el-radio-button>
        </el-radio-group>

        <el-table v-loading="loading" :data="rows" border size="small" row-key="requirementId">
          <el-table-column prop="requirementNo" label="单号" width="150" />
          <el-table-column prop="title" label="标题" min-width="240" show-overflow-tooltip />
          <el-table-column label="来源" width="190">
            <template #default="{ row }">{{ sourceLabel(row) }}</template>
          </el-table-column>
          <el-table-column label="产品" min-width="150">
            <template #default="{ row }">{{ productLabel(row.productId) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="92" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="statusTag(row.requirementStatus)">
                {{ statusLabel(row.requirementStatus) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="assigneeName" label="指派给" width="100" align="center" />
          <el-table-column prop="createTime" label="创建时间" width="160" align="center" />
          <el-table-column label="操作" width="90" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="openProcess(row)">
                {{ editable(row) ? '处理' : '查看' }}
              </el-button>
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
    </template>

    <template v-else-if="view === 'create'">
      <div class="cr-backline">
        <el-button link type="primary" @click="backToList">← 返回列表</el-button>
        <span class="cr-muted">新增变更（工程自提）</span>
      </div>
      <RequirementForm
        scene="engineering"
        :initial="createInitial"
        @saved="backToList"
        @cancel="backToList"
      />
    </template>

    <template v-else>
      <div class="cr-backline">
        <el-button link type="primary" @click="backToList">← 返回列表</el-button>
        <span class="cr-muted">{{ current?.requirementNo }} {{ current?.title }}</span>
      </div>
      <RequirementForm
        v-if="current"
        :key="current.requirementId"
        scene="engineering"
        :requirement-id="current.requirementId"
        :initial="current"
        @saved="backToList"
        @cancel="backToList"
      />
    </template>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/modules/user'
import RequirementForm from '@/views/biz/requirement/components/RequirementForm.vue'
import { RequirementStatusEnum } from '@/enums/biz/RequirementEnum'
import { getRequirement, pageRequirement } from '@/api/biz/requirement'
import { ensureProductLabels, productLabel } from '@/composables/useProductLabel'

defineOptions({ name: 'ChangeRequest' })

const userStore = useUserStore()
const route = useRoute()
const router = useRouter()
let processRequest = 0

const view = ref<'list' | 'process' | 'create'>('list')
const tab = ref<'mine' | 'all'>('mine')
const loading = ref(false)
const rows = ref<Record<string, any>[]>([])
const total = ref(0)
const keyword = ref('')
const pageNum = ref(1)
const pageSize = ref(20)
const current = ref<Record<string, any> | null>(null)
const createInitial = ref<Record<string, any> | null>(null)

const SOURCE_LABELS: Record<string, string> = {
  product: '产品',
  quotation: '报价单',
  sales_order: '销售订单',
  sample_order: '打样单',
}

function sourceLabel(row: Record<string, any>) {
  const type = row.bizType || ''
  return row.bizNo ? `${SOURCE_LABELS[type] || type}: ${row.bizNo}` : '-'
}

function statusLabel(value?: number) {
  return value == null ? '-' : RequirementStatusEnum.getLabel(Number(value))
}

function statusTag(value?: number) {
  return value == null ? 'info' : RequirementStatusEnum.getTagProps(Number(value)).type
}

function editable(row: Record<string, any>) {
  return (
    row.requirementStatus === RequirementStatusEnum.DRAFT.value ||
    row.requirementStatus === RequirementStatusEnum.REJECTED.value
  )
}

async function loadList() {
  loading.value = true
  try {
    const params: Record<string, unknown> = {
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      requirementType: 'CHANGE',
      title: keyword.value || undefined,
    }
    if (tab.value === 'mine') {
      params.assigneeId = userStore.userId
    }
    const res: any = await pageRequirement(params)
    rows.value = res?.data?.records || []
    total.value = Number(res?.data?.total || 0)
    void ensureProductLabels(rows.value.map((row) => row.productId))
  } catch (error: any) {
    ElMessage.error(error?.message || '加载变更需求失败')
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  pageNum.value = 1
  void loadList()
}

function startCreate() {
  resetProcess()
  createInitial.value = {
    requirementType: 'CHANGE',
    assigneeId: userStore.userId ?? null,
    assigneeName: userStore.nickName || userStore.userName || null,
  }
  view.value = 'create'
}

function openProcess(row: Record<string, any>) {
  resetProcess()
  current.value = { ...row }
  view.value = 'process'
}

function resetProcess() {
  processRequest += 1
  view.value = 'list'
  current.value = null
  createInitial.value = null
}

async function backToList() {
  resetProcess()
  if ('requirementId' in route.query) {
    const query = { ...route.query }
    delete query.requirementId
    await router.replace({ path: route.path, query, hash: route.hash })
  } else {
    void loadList()
  }
}

watch(
  () => [route.path, route.query.requirementId] as const,
  async ([path, requirementId], _previous, onCleanup) => {
    let cancelled = false
    onCleanup(() => { cancelled = true })
    resetProcess()
    if (path !== '/engineering/change-request') return
    if (requirementId == null) {
      void loadList()
      return
    }
    const request = processRequest
    try {
      if (
        typeof requirementId !== 'string' ||
        !/^[1-9]\d*$/.test(requirementId) ||
        !Number.isSafeInteger(Number(requirementId))
      ) {
        throw new Error('需求单号无效')
      }
      const res: any = await getRequirement(Number(requirementId))
      if (cancelled || request !== processRequest) return
      if (res?.code !== 200 || !res.data?.requirementId) {
        throw new Error(res?.msg || '加载需求失败，需求不存在或无权访问')
      }
      current.value = res.data
      view.value = 'process'
    } catch (error: any) {
      if (cancelled || request !== processRequest) return
      ElMessage.error(error?.message || '加载需求失败')
      await backToList()
    }
  },
  { immediate: true },
)

onBeforeUnmount(resetProcess)

</script>

<style scoped>
.cr-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cr-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.cr-page-title {
  margin: 0 0 4px;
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
.cr-tools {
  display: flex;
  gap: 8px;
}
.cr-tabs {
  margin: 10px 0;
}
.cr-backline {
  display: flex;
  align-items: center;
  gap: 10px;
}
.cr-muted {
  color: #909399;
  font-size: 12px;
}
</style>
