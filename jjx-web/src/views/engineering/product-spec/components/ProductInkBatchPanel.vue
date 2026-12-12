<template>
  <section class="ink-batch-panel">
    <el-alert
      type="info"
      :closable="false"
      class="tab-tip"
      title="数据来自「工程管理 → 油墨调配」；调配记录是执行记录，不随作业规范版本发布。新增、修改请到油墨调配维护。"
    />
    <el-alert
      v-if="!canView"
      type="warning"
      :closable="false"
      class="tab-tip"
      title="当前账号无油墨调配查看权限（engineering:film:view），请联系管理员授权。"
    />
    <template v-else>
      <div class="ink-toolbar">
        <span class="ink-total">共 {{ total }} 条记录</span>
        <div class="ink-actions">
          <el-button :disabled="loading" @click="goMaintain">去油墨调配维护</el-button>
        </div>
      </div>
      <el-alert v-if="error" type="error" :title="error" :closable="false" />
      <el-table :data="rows" v-loading="loading" border size="small" empty-text="该产品暂无油墨调配记录">
        <el-table-column prop="tankNo" label="罐号" width="120" show-overflow-tooltip />
        <el-table-column label="色号 / 色样" min-width="150">
          <template #default="{ row }">
            <span>{{ row.colorNo || '-' }}</span>
            <span
              v-if="isHex(row.colorSample)"
              class="ink-swatch"
              :style="{ backgroundColor: row.colorSample }"
              :title="row.colorSample"
            ></span>
            <span v-else-if="row.colorSample" class="ink-color-text">{{ row.colorSample }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="machineType" label="机种" min-width="120" show-overflow-tooltip />
        <el-table-column prop="worker" label="调墨员" width="90" />
        <el-table-column prop="mixedDate" label="调墨日期" width="110" />
        <el-table-column prop="solvent" label="溶剂" min-width="120" show-overflow-tooltip />
        <el-table-column prop="remainingGrams" label="剩余(g)" width="90" />
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag size="small" v-bind="InkBatchStatusEnum.getTagProps(row.status)">
              {{ InkBatchStatusEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="来源" min-width="140">
          <template #default="{ row }">
            <el-tag
              v-if="row.sourceType"
              size="small"
              v-bind="InkSourceTypeEnum.getTagProps(row.sourceType)"
            >
              {{ InkSourceTypeEnum.getLabel(row.sourceType) }}
            </el-tag>
            <span v-if="row.sourceNo"> {{ row.sourceNo }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-if="total > pageSize"
        v-model:current-page="page"
        :page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </template>

    <el-dialog
      v-model="detailVisible"
      title="油墨调配记录详情"
      width="min(860px, 96vw)"
      append-to-body
    >
      <div v-loading="detailLoading">
        <el-alert v-if="detailError" type="error" :title="detailError" :closable="false" />
        <template v-if="detail">
          <el-descriptions :column="3" border size="small">
            <el-descriptions-item label="罐号">{{ detail.tankNo || '-' }}</el-descriptions-item>
            <el-descriptions-item label="色号">{{ detail.colorNo || '-' }}</el-descriptions-item>
            <el-descriptions-item label="机种">{{ detail.machineType || '-' }}</el-descriptions-item>
            <el-descriptions-item label="调墨员">{{ detail.worker || '-' }}</el-descriptions-item>
            <el-descriptions-item label="调墨日期">{{ detail.mixedDate || '-' }}</el-descriptions-item>
            <el-descriptions-item label="剩余(g)">{{ detail.remainingGrams ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="溶剂">{{ detail.solvent || '-' }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag size="small" v-bind="InkBatchStatusEnum.getTagProps(detail.status)">
                {{ InkBatchStatusEnum.getLabel(detail.status) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="来源">
              <template v-if="detail.sourceType">
                <el-tag size="small" v-bind="InkSourceTypeEnum.getTagProps(detail.sourceType)">
                  {{ InkSourceTypeEnum.getLabel(detail.sourceType) }}
                </el-tag>
                <span v-if="detail.sourceNo"> {{ detail.sourceNo }}</span>
              </template>
              <span v-else>-</span>
            </el-descriptions-item>
            <el-descriptions-item label="色样说明" :span="3">
              {{ detail.colorSampleNote || '-' }}
            </el-descriptions-item>
          </el-descriptions>
          <h4 class="ink-detail-title">原料明细</h4>
          <el-table :data="detail.materials || []" border size="small" empty-text="暂无原料明细">
            <el-table-column prop="name" label="原料名称" min-width="180" show-overflow-tooltip />
            <el-table-column prop="weight" label="重量(g)" width="120" />
            <el-table-column label="百分比" width="110">
              <template #default="{ row }">
                {{ row.percentage == null ? '-' : Number(row.percentage).toFixed(2) + '%' }}
              </template>
            </el-table-column>
          </el-table>
          <template v-if="detail.history?.length">
            <h4 class="ink-detail-title">修改履历</h4>
            <el-table :data="detail.history" border size="small">
              <el-table-column prop="at" label="时间" width="170" />
              <el-table-column prop="by" label="操作人" width="110" />
              <el-table-column prop="reason" label="原因" min-width="220" show-overflow-tooltip />
            </el-table>
          </template>
        </template>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, getCurrentInstance, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { inkBatchApi, type InkBatch } from '@/api/engineering/inkBatch'
import { InkBatchStatusEnum, InkSourceTypeEnum } from '@/enums/product/inkBatch'
import { useUserStore } from '@/store/modules/user'

const props = defineProps<{
  productId: number
  productCode?: string
  productName?: string
}>()

// 任务码 dev-20261212-004：宿主（抽屉）要先关抽屉再跳转，否则 append-to-body 的抽屉会盖住目标页，
// 看起来“点了没反应”；所以跳转交给宿主监听 navigate 处理，没有监听者时再回落到本地 router.push。
const emit = defineEmits<{
  navigate: [path: string, query: Record<string, string | number>]
}>()
// 事件回调里 getCurrentInstance() 已为 null，实例引用必须在 setup 期间取。
const instance = getCurrentInstance()

const router = useRouter()
const user = useUserStore()
const canView = computed(() => user.hasPermission('engineering:film:view'))

const rows = ref<InkBatch[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = 20
const loading = ref(false)
const error = ref('')
let generation = 0

async function load(value = page.value) {
  if (!props.productId || !canView.value) return
  const current = ++generation
  page.value = value
  loading.value = true
  error.value = ''
  try {
    const response = await inkBatchApi.list({
      productId: props.productId,
      pageNum: value,
      pageSize,
    })
    if (current !== generation) return
    if (!response.data) throw new Error('查询未返回调配记录')
    rows.value = response.data.records || []
    total.value = response.data.total || 0
  } catch (cause) {
    if (current === generation) {
      error.value = cause instanceof Error ? cause.message : '加载失败，请重试'
    }
  } finally {
    if (current === generation) loading.value = false
  }
}

onMounted(() => {
  void load(1)
})

watch(
  () => props.productId,
  () => {
    if (canView.value) void load(1)
  }
)

/** 本面板只读展示；新增/修改都在油墨调配维护页完成，不再提供“发起调配”。 */
function goMaintain() {
  const query: Record<string, string | number> = { productId: props.productId }
  if (props.productName) query.productName = props.productName
  // 有宿主监听时由宿主先关抽屉（走离场校验）再跳转；单独使用时没有监听者，回落到本地路由。
  if (instance?.vnode.props?.onNavigate) {
    emit('navigate', '/engineering/ink-batch', query)
    return
  }
  void router.push({ path: '/engineering/ink-batch', query })
}

function isHex(value?: string | null) {
  return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value)
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const detail = ref<InkBatch>()
let detailGeneration = 0

async function openDetail(row: InkBatch) {
  const current = ++detailGeneration
  detailVisible.value = true
  detail.value = undefined
  detailError.value = ''
  detailLoading.value = true
  try {
    const response = await inkBatchApi.detail(row.batchId)
    if (current !== detailGeneration) return
    if (!response.data) throw new Error('调配记录不存在')
    detail.value = response.data
  } catch (cause) {
    if (current === detailGeneration) {
      detailError.value = cause instanceof Error ? cause.message : '读取失败'
    }
  } finally {
    if (current === detailGeneration) detailLoading.value = false
  }
}
</script>

<style scoped>
.ink-batch-panel {
  padding-top: 2px;
}
.ink-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 8px 0;
}
.ink-total {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.ink-actions {
  display: flex;
  gap: 8px;
}
.ink-swatch {
  display: inline-block;
  width: 14px;
  height: 14px;
  margin-left: 6px;
  border: 1px solid var(--el-border-color);
  vertical-align: middle;
}
.ink-color-text {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
}
.ink-detail-title {
  margin: 14px 0 8px;
  font-size: 14px;
}
</style>
