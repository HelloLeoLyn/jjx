<template>
  <el-card shadow="never" class="wsv-card">
    <template #header>
      <div class="wsv-head">
        <span class="wsv-title">{{ draft.canWrite.value ? '作业规范定版' : '作业规范' }}</span>
        <div>
          <el-button
            v-if="draft.canWrite.value"
            v-hasPermi="['engineering:work-spec:edit']"
            type="primary"
            size="small"
            :loading="submitting"
            :disabled="blocked || draft.busy.value || !draft.ready.value || !draft.canWrite.value"
            :title="draft.isOwner.value ? '' : '只有当前制定负责人可以提交定版'"
            @click="openSubmit"
            >提交定版</el-button
          >
          <el-button size="small" :disabled="versions.length < 2" @click="openCompare"
            >版本比较</el-button
          >
          <el-button size="small" @click="load">刷新</el-button>
        </div>
      </div>
    </template>

    <el-alert
      v-if="draft.readOnlyReason.value"
      :title="draft.readOnlyReason.value"
      type="info"
      :closable="false"
      show-icon
      class="wsv-tip"
    />
    <el-alert
      v-if="pendingVersion"
      type="warning"
      :closable="false"
      show-icon
      class="wsv-tip"
      :title="`已提交定版 ${pendingVersion.versionNo}，等待审核；审核通过前规范不可修改。`"
    >
      <template v-if="canReview">
        <el-button size="small" type="primary" :loading="reviewing" @click="approvePending"
          >审核通过</el-button
        >
        <el-button size="small" type="danger" :loading="reviewing" @click="rejectPending"
          >驳回</el-button
        >
      </template>
    </el-alert>
    <el-alert
      v-if="draft.conflict.value"
      :title="draft.error.value"
      type="warning"
      :closable="false"
    >
      <el-button :disabled="draft.busy.value || publishing" @click="recover(false)"
        >比较并重新应用</el-button
      >
      <el-button :disabled="draft.busy.value || publishing" @click="recover(true)"
        >放弃并重读</el-button
      >
    </el-alert>
    <WorkSpecIssuesPanel
      :issues="publishIssues"
      :context="issueContext"
      title="定版未完成"
      :can-view="user.hasPermission('product:view')"
      :context-ready="contextReady"
      :blocked="publishing || draft.busy.value"
      :locatable="canLocate"
      @locate="emit('locateIssue', $event)"
    />
    <el-table :data="versions" size="small" border v-loading="loading">
      <el-table-column label="版本号" width="150">
        <template #default="{ row }">
          {{ row.versionNo }}
          <el-tag
            v-if="Number(row.id) === basisChangedVersionId"
            size="small"
            type="danger"
            effect="plain"
            style="margin-left: 4px"
            :title="`本版定版依据已变：${basisChangedLabels.join('、') || 'BOM / 工艺路线 / 图纸 / 菲林样式'}`"
            >依据已变</el-tag
          >
          <el-tag size="small" :type="specVersionTagType(row.status)">{{
            WorkSpecVersionStatus.getLabel(row.status)
          }}</el-tag>
        </template>
      </el-table-column>

      <el-table-column
        prop="changeSummary"
        label="修订说明"
        min-width="180"
        show-overflow-tooltip
      />
      <el-table-column prop="publishedBy" label="编制人" width="100" align="center" />
      <el-table-column prop="reviewedBy" label="审核人" width="100" align="center" />
      <el-table-column prop="reviewedAt" label="审核时间" width="160" align="center" />
      <el-table-column prop="publishedAt" label="生效时间" width="160" align="center" />
      <el-table-column label="操作" width="330" align="center">
        <template #default="{ row }">
          <template v-if="row.status === WorkSpecVersionStatus.DRAFT.value">
            <el-button link type="primary" @click="continueDraft(row)">继续编辑</el-button>
            <el-button
              v-hasPermi="['engineering:work-spec:edit']"
              link
              type="danger"
              :disabled="blocked || draft.busy.value || draft.dirty.value || publishing"
              @click="discardDraftRow(row)"
              >放弃草稿</el-button
            >
          </template>
          <template v-else>
            <el-button link type="primary" @click="openDetail(row)">快照</el-button>
            <el-button
              v-hasPermi="['engineering:work-spec:edit']"
              link
              type="primary"
              :disabled="
                blocked || draft.busy.value || draft.dirty.value || publishing || !canStartUpgrade
              "
              :title="canStartUpgrade ? '' : '只有当前制定负责人或工程主管可以升级'"
              @click="upgrade(row)"
              >从此版升级</el-button
            >
            <el-button v-if="showFullPage" link type="primary" @click="emit('openVersion', row.id)"
              >整页查看</el-button
            >
            <el-button
              v-if="row.status === WorkSpecVersionStatus.RETIRED.value"
              v-hasPermi="['engineering:work-spec:publish']"
              link
              type="primary"
              @click="restoreVersion(row)"
              >恢复</el-button
            >
            <el-button
              v-else
              v-hasPermi="['engineering:work-spec:publish']"
              link
              type="danger"
              @click="retireVersion(row)"
              >停用</el-button
            >
          </template>
        </template>
      </el-table-column>
      <template #empty>尚未定版</template>
    </el-table>

    <el-dialog
      v-model="detailVisible"
      :title="`版本详情 ${detailVersion?.versionNo || ''}`"
      width="820px"
      append-to-body
      destroy-on-close
    >
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="版本号">{{ detailVersion?.versionNo }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{
          detailVersion?.status ? WorkSpecVersionStatus.getLabel(detailVersion.status) : '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="定版人">{{
          detailVersion?.publishedBy || '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="定版时间">{{
          detailVersion?.publishedAt || '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="修订说明" :span="2">{{
          detailVersion?.changeSummary || '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="清单哈希" :span="2">{{
          detailVersion?.manifestHash || '-'
        }}</el-descriptions-item>
      </el-descriptions>
      <el-table :data="detailItems" size="small" border style="margin-top: 10px">
        <el-table-column label="条目" width="140">
          <template #default="{ row }">{{ resourceLabel(row.resourceType) }}</template>
        </el-table-column>
        <el-table-column label="图种 / 类别" width="120" show-overflow-tooltip>
          <template #default="{ row }">{{ row.operationRef || '-' }}</template>
        </el-table-column>
        <el-table-column label="内容 / 引用" min-width="320">
          <template #default="{ row }"
            ><span class="wsv-snap">{{ row.snapshotJson }}</span></template
          >
        </el-table-column>
        <el-table-column label="哈希" width="140" show-overflow-tooltip>
          <template #default="{ row }">{{
            row.contentHash ? row.contentHash.slice(0, 12) + '…' : '-'
          }}</template>
        </el-table-column>
      </el-table>
      <el-alert
        :type="detailDiff.changed ? 'warning' : 'success'"
        :closable="false"
        style="margin-top: 10px"
        :title="detailDiff.changed ? '当前工作态与本次发布已有差异' : '当前工作态与本次发布一致'"
      />
      <el-table
        v-if="detailDiff.changed"
        :data="detailDiff.fields"
        size="small"
        border
        style="margin-top: 8px"
      >
        <el-table-column prop="label" label="字段" width="190" show-overflow-tooltip />
        <el-table-column label="发布版本" min-width="180">
          <template #default="{ row }"
            ><span class="wsv-snap">{{ row.before || '（空）' }}</span></template
          >
        </el-table-column>
        <el-table-column label="当前工作态" min-width="180">
          <template #default="{ row }"
            ><span class="wsv-snap">{{ row.after || '（空）' }}</span></template
          >
        </el-table-column>
      </el-table>
      <!-- 依据新鲜度（dev-20261205-012）：只与当前在用版本比对，变化时才显示依据小表 -->
      <el-alert
        v-if="detailDiff.basis?.changed"
        type="error"
        :closable="false"
        show-icon
        style="margin-top: 10px"
        title="依据已变：本版定版时引用的依据已不是当前在用版本（快照内容不变）。"
      />
      <el-table
        v-if="detailDiff.basis?.changed"
        :data="detailDiff.basis.items"
        size="small"
        border
        style="margin-top: 8px"
      >
        <el-table-column prop="label" label="依据" min-width="190" show-overflow-tooltip />
        <el-table-column label="本版（定版时）" width="130" align="center">
          <template #default="{ row }">{{ row.thisVersion || '-' }}</template>
        </el-table-column>
        <el-table-column label="现行（当前在用）" width="140" align="center">
          <template #default="{ row }">{{ row.currentVersion || '-' }}</template>
        </el-table-column>
        <el-table-column prop="detail" label="变化" min-width="240" show-overflow-tooltip />
      </el-table>
      <div class="wsv-tip">
        定版后内容不可改；完整快照包含客供资料、BOM、工艺路线与工程图。旧版仅保留当时已收录的正文和引用，缺项不会自动补入。
      </div>
      <div class="wsv-tip">未纳入本次发布：{{ detailDiff.notIncluded.join('、') }}。</div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button
          v-if="showFullPage && detailVersion"
          type="primary"
          @click="emit('openVersion', detailVersion.id)"
          >整页查看</el-button
        >
        <el-button
          v-if="detailVersion && detailVersion.status === WorkSpecVersionStatus.RETIRED.value"
          v-hasPermi="['engineering:work-spec:publish']"
          @click="restoreVersion(detailVersion)"
          >恢复</el-button
        >
        <el-button
          v-else-if="detailVersion"
          v-hasPermi="['engineering:work-spec:publish']"
          type="danger"
          @click="retireVersion(detailVersion)"
          >停用</el-button
        >
      </template>
    </el-dialog>

    <el-dialog
      v-model="compareVisible"
      title="版本比较（已定版版本）"
      width="860px"
      append-to-body
      destroy-on-close
    >
      <div class="wsv-compare-bar">
        <el-select v-model="compareA" placeholder="版本A" style="width: 160px">
          <el-option v-for="v in versions" :key="v.id" :label="v.versionNo" :value="v.id" />
        </el-select>
        <span class="wsv-vs">对比</span>
        <el-select v-model="compareB" placeholder="版本B" style="width: 160px">
          <el-option v-for="v in versions" :key="v.id" :label="v.versionNo" :value="v.id" />
        </el-select>
        <el-button
          type="primary"
          :loading="comparing"
          :disabled="!compareA || !compareB || compareA === compareB"
          @click="runCompare"
          >比较</el-button
        >
      </div>
      <template v-if="compareResult">
        <el-alert
          :type="compareResult.changed ? 'warning' : 'success'"
          :closable="false"
          style="margin-top: 10px"
          :title="
            compareResult.changed
              ? `发现 ${compareResult.fields.length} 处字段差异`
              : '两个版本内容一致'
          "
        />
        <el-table
          v-if="compareResult.changed"
          :data="compareResult.fields"
          size="small"
          border
          style="margin-top: 8px"
        >
          <el-table-column prop="label" label="字段" width="190" show-overflow-tooltip />
          <el-table-column
            v-for="side in compareSides"
            :key="side.key"
            :label="side.label"
            min-width="220"
          >
            <template #default="{ row, $index }">
              <div
                v-if="isCompareJson(row.label, row[side.key])"
                class="wsv-compare-cell wsv-compare-json"
              >
                <div class="wsv-compare-summary">{{ compareJsonSummary(row[side.key]) }}</div>
                <el-button
                  link
                  type="primary"
                  size="small"
                  class="wsv-compare-toggle"
                  :aria-expanded="isCompareDetailOpen($index, side.key)"
                  @click="toggleCompareDetail($index, side.key)"
                  >{{
                    isCompareDetailOpen($index, side.key) ? '收起' : '展开'
                  }}技术详情（JSON）</el-button
                >
                <div
                  v-if="isCompareDetailOpen($index, side.key)"
                  class="wsv-compare-detail"
                  data-test="compare-json-detail"
                >
                  <div class="wsv-compare-detail-head">
                    <span>技术详情（JSON）</span>
                    <el-button
                      link
                      type="primary"
                      size="small"
                      class="wsv-compare-copy"
                      @click="copyCompareText(row[side.key])"
                      >复制原文</el-button
                    >
                  </div>
                  <pre class="wsv-compare-raw">{{ row[side.key] }}</pre>
                </div>
              </div>
              <span v-else class="wsv-snap wsv-compare-cell">{{ row[side.key] || '（空）' }}</span>
            </template>
          </el-table-column>
        </el-table>
        <el-alert
          v-if="compareResult.basis?.length"
          type="info"
          :closable="false"
          style="margin-top: 10px"
          title="依据对照（两版定版时引用的 BOM / 工艺路线 / 图纸 / 印刷行菲林样式）"
        />
        <el-table
          v-if="compareResult.basis?.length"
          :data="compareResult.basis"
          size="small"
          border
          style="margin-top: 8px"
        >
          <el-table-column prop="label" label="依据" width="190" show-overflow-tooltip />
          <el-table-column label="版本A" min-width="200">
            <template #default="{ row }">
              <span class="wsv-snap">{{ row.a || '未关联' }}</span>
              <el-tag
                v-if="row.aCurrentChanged"
                size="small"
                type="danger"
                effect="plain"
                style="margin-left: 6px"
                >与现行不一致</el-tag
              >
            </template>
          </el-table-column>
          <el-table-column label="版本B" min-width="200">
            <template #default="{ row }">
              <span class="wsv-snap">{{ row.b || '未关联' }}</span>
              <el-tag
                v-if="row.bCurrentChanged"
                size="small"
                type="danger"
                effect="plain"
                style="margin-left: 6px"
                >与现行不一致</el-tag
              >
            </template>
          </el-table-column>
          <el-table-column label="两版" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="row.changed ? 'warning' : 'success'" size="small">{{
                row.changed ? '不同' : '相同'
              }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
        <div class="wsv-tip">
          正文按字段比较，依据见上方对照表；未纳入：{{ (compareResult.notIncluded || []).join('、') }}。
        </div>
      </template>
      <div v-else class="wsv-tip">
        选择两个已定版版本后点「比较」。A 为基准（左），B 为对照（右）。
      </div>
    </el-dialog>
    <el-dialog
      v-model="submitVisible"
      title="提交定版"
      width="640px"
      append-to-body
      destroy-on-close
    >
      <el-alert v-if="precheckLoading" type="info" :closable="false" title="正在检查提交条件…" />
      <template v-else>
        <el-alert
          v-for="item in precheck.basis"
          :key="item.label"
          type="info"
          :closable="false"
          class="wsv-tip"
          :title="`本次依据：${item.label} ${item.value}`"
        />
        <el-alert
          v-if="precheck.blockers.length"
          type="error"
          :closable="false"
          class="wsv-tip"
          :title="`提交前还有 ${precheck.blockers.length} 项未满足`"
        >
          <div v-for="(item, index) in precheck.blockers" :key="index">
            {{ index + 1 }}）{{ item }}
          </div>
        </el-alert>
        <el-alert
          v-if="precheck.warnings.length"
          type="warning"
          :closable="false"
          class="wsv-tip"
          title="以下图片可补充，当前不阻断提交"
        >
          <div v-for="(item, index) in precheck.warnings" :key="index">{{ item }}</div>
        </el-alert>
        <el-form label-width="90px" style="margin-top: 10px">
          <el-form-item label="修订说明" required>
            <el-input
              v-model="submitForm.changeSummary"
              type="textarea"
              :rows="2"
              maxlength="200"
              show-word-limit
              placeholder="如：冲型压力 80→85"
            />
          </el-form-item>
          <el-form-item label="发行单位" required>
            <el-input v-model="submitForm.issueUnit" maxlength="100" />
          </el-form-item>
          <el-form-item label="发行日期" required>
            <el-date-picker v-model="submitForm.issueDate" type="date" value-format="YYYY-MM-DD" />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button :disabled="submitting" @click="submitVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="submitting"
          :disabled="
            precheckLoading || precheck.blockers.length > 0 || !submitForm.changeSummary.trim()
          "
          @click="confirmSubmit"
          >提交定版</el-button
        >
      </template>
    </el-dialog>
  </el-card>
</template>

<script setup lang="ts">
import {
  computed,
  getCurrentInstance,
  nextTick,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  toRef,
  watch,
} from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { productWorkSpecApi } from '@/api/product/workSpec'
import { WorkSpecVersionStatus } from '@/enums/product/workSpec'
import { specVersionTagType } from '@/utils/workSpecStateColor'
import { copyText } from '@/utils/clipboard'
import { useWorkSpecAttachmentSession } from './useWorkSpecAttachmentSession'
import { useUserStore } from '@/store/modules/user'
import { usePermission } from '@/composables/usePermission'
import WorkSpecIssuesPanel from './WorkSpecIssuesPanel.vue'
import {
  buildWorkSpecIssues,
  workSpecIssueMessage,
  type WorkSpecIssueContext,
  type WorkSpecIssueTarget,
} from './workSpecIssues'

const props = withDefaults(
  defineProps<{
    productId: number
    showFullPage?: boolean
    blocked?: boolean
    /** 抽屉「提交定版」入口打开时，加载完成后直接弹提交对话框（dev-20261211-038）。 */
    autoSubmit?: boolean
  }>(),
  {
    showFullPage: false,
    autoSubmit: false,
  }
)
// 整页查看（dev-20261011-029）：由父页打开作业规范抽屉并定位到该版本（只读）
const emit = defineEmits<{
  (e: 'openVersion', versionId: number): void
  (e: 'continueDraft', row: any): void
  (e: 'updated'): void
  (e: 'busy', value: boolean): void
  (e: 'locateIssue', target: WorkSpecIssueTarget): void
  (e: 'autoSubmitDone'): void
}>()
const draft = useWorkSpecAttachmentSession(toRef(props, 'productId'), ref(''))
const user = useUserStore()
const { hasRole } = usePermission()
const instance = getCurrentInstance()
const canLocate = computed(() => !!instance?.vnode.props?.onLocateIssue)
const failureMessages = ref<string[]>([])
const issueContext = ref<WorkSpecIssueContext>({ productId: props.productId })
const contextReady = ref(false)
const publishIssues = computed(() => buildWorkSpecIssues(failureMessages.value, issueContext.value))
let issueGeneration = 0
async function showPublishFailure(cause: unknown) {
  const generation = ++issueGeneration
  const productId = props.productId
  failureMessages.value = [workSpecIssueMessage(cause)]
  contextReady.value = false
  issueContext.value = { productId }
  if (!user.hasPermission('product:view')) return
  try {
    const response = await productWorkSpecApi.get(productId)
    if (generation !== issueGeneration || productId !== props.productId) return
    if (!response.data) throw new Error('未取得作业规范资料')
    const source = response.data.sourceData || {}
    issueContext.value = {
      productId,
      productCode: source.product?.productCode,
      productName: source.product?.productName,
      bom: source.bom,
      routing: source.routing,
      files: response.data.draftFiles || [],
    }
    contextReady.value = true
  } catch (error) {
    if (generation === issueGeneration && productId === props.productId)
      failureMessages.value.push('问题对象资料读取失败：' + workSpecIssueMessage(error))
  }
}
// 制定任务锁（dev-20261020-013）：定版仅负责人；升级由负责人或工程主管发起。
const canStartUpgrade = computed(
  () =>
    draft.isOwner.value ||
    (user.hasPermission('engineering:work-spec:edit') && hasRole('engineering:all'))
)

const RESOURCE_LABELS: Record<string, string> = {
  SPEC_JSON: '规范正文快照',
  BOM: 'BOM',
  ROUTING: '工艺路线',
  DRAWING: '工程图/结构图',
  DOCSET_JSON: '完整快照',
  DOCSET_FILE: '快照文件保留',
}

const versions = ref<any[]>([])
const loading = ref(false)
const publishing = ref(false)
const detailVisible = ref(false)
const detailVersion = ref<any>(null)
const detailItems = ref<any[]>([])
const detailDiff = ref<{
  changed: boolean
  fields: any[]
  notIncluded: string[]
  basis: { changed: boolean; items: any[] } | null
}>({
  changed: false,
  fields: [],
  notIncluded: [],
  basis: null,
})

// 依据新鲜度（dev-20261205-012）：最新已发布版本的依据状态，版本行显示「依据已变」；依据明细按需读版本 diff。
const basisChangedVersionId = ref<number | null>(null)
const basisChangedLabels = ref<string[]>([])
async function loadBasisStatus() {
  if (!props.productId) return
  try {
    const res: any = await productWorkSpecApi.batchStatus([props.productId])
    const info = (res?.data || [])[0]
    const latestVersionId = Number(info?.latestVersionId || 0)
    if (!latestVersionId) {
      basisChangedVersionId.value = null
      basisChangedLabels.value = []
      return
    }
    const diff: any = await productWorkSpecApi.versionDiff(latestVersionId)
    const basis = diff?.data?.basis
    const changed = !!basis?.changed
    basisChangedVersionId.value = changed ? latestVersionId : null
    basisChangedLabels.value =
      changed && Array.isArray(basis?.items)
        ? basis.items
            .filter((item: any) => item?.changed)
            .map((item: any) => String(item?.label || ''))
            .filter(Boolean)
        : []
  } catch {
    basisChangedVersionId.value = null
    basisChangedLabels.value = []
  }
}

// 版本比较（dev-20261011-028）：任意两个已定版版本
const compareVisible = ref(false)
const compareA = ref<number | null>(null)
const compareB = ref<number | null>(null)
const comparing = ref(false)
const compareResult = ref<any>(null)

// 版本比较（dev-20261217-009）：结构化/JSON 字段默认只显示摘要，原文放入可折叠技术详情。
const compareSides = [
  { key: 'before', label: '版本A' },
  { key: 'after', label: '版本B' },
] as const
type CompareSide = (typeof compareSides)[number]['key']
const compareDetailOpen = ref<Record<string, boolean>>({})
function hasCompareText(value: unknown) {
  return value !== null && value !== undefined && String(value).trim() !== ''
}
function isCompareJson(label: unknown, value: unknown) {
  if (!hasCompareText(value)) return false
  if (String(label ?? '').trim() === '印刷版本与工艺要求') return true
  if (typeof value === 'object') return true
  const text = String(value).trim()
  return text.startsWith('[') || text.startsWith('{')
}
function compareJsonSummary(value: unknown) {
  const text = value === null || value === undefined ? '' : String(value)
  const trimmed = text.trim()
  if (!trimmed) return '（空）'
  try {
    const parsed = JSON.parse(trimmed)
    if (Array.isArray(parsed)) return `结构化内容：数组 ${parsed.length} 项，共 ${text.length} 字符`
    if (parsed && typeof parsed === 'object') {
      const keys = Object.keys(parsed)
      const preview = keys.slice(0, 4).join('、')
      return `结构化内容：对象 ${keys.length} 个字段${preview ? `（${preview}${keys.length > 4 ? '…' : ''}）` : ''}，共 ${text.length} 字符`
    }
    return `结构化内容：共 ${text.length} 字符`
  } catch {
    return `结构化文本：共 ${text.length} 字符`
  }
}
function compareDetailKey(index: number, side: CompareSide) {
  return `${index}:${side}`
}
function isCompareDetailOpen(index: number, side: CompareSide) {
  return compareDetailOpen.value[compareDetailKey(index, side)] === true
}
function toggleCompareDetail(index: number, side: CompareSide) {
  const key = compareDetailKey(index, side)
  compareDetailOpen.value = { ...compareDetailOpen.value, [key]: !compareDetailOpen.value[key] }
}
async function copyCompareText(value: unknown) {
  const text = value === null || value === undefined ? '' : String(value)
  const copied = await copyText(text)
  if (copied) ElMessage.success('已复制原文')
  else ElMessage.error('复制失败，请手动选择原文复制')
}

function openCompare() {
  compareA.value = versions.value[0]?.id ?? null
  compareB.value = versions.value[1]?.id ?? null
  compareResult.value = null
  compareDetailOpen.value = {}
  compareVisible.value = true
}

async function runCompare() {
  if (!compareA.value || !compareB.value) return
  comparing.value = true
  try {
    const res: any = await productWorkSpecApi.compareVersions(compareA.value, compareB.value)
    if (res?.code === 200) {
      compareResult.value = res.data
      compareDetailOpen.value = {}
    }
  } catch (e: any) {
    ElMessage.error(e?.message || '版本比较失败')
  } finally {
    comparing.value = false
  }
}

function resourceLabel(code: string) {
  return RESOURCE_LABELS[code] || code
}

async function load() {
  if (!props.productId) return
  loading.value = true
  try {
    const res: any = await productWorkSpecApi.listVersions(props.productId)
    versions.value = res?.data || []
    await loadBasisStatus()
  } catch {
    versions.value = []
    basisChangedVersionId.value = null
    basisChangedLabels.value = []
  } finally {
    loading.value = false
  }
}

const submitVisible = ref(false)
const precheckLoading = ref(false)
const submitting = ref(false)
const reviewing = ref(false)
const precheck = ref<{
  blockers: string[]
  warnings: string[]
  basis: { label: string; value: string }[]
}>({
  blockers: [],
  warnings: [],
  basis: [],
})
const submitForm = reactive({ changeSummary: '', issueUnit: '工程部', issueDate: '' })
// 两步审核（任务码 dev-20261205-014）：待审核版本与审核入口。
const pendingVersion = computed(
  () =>
    versions.value.find((row: any) => row.status === WorkSpecVersionStatus.PENDING.value) || null
)
const canReview = computed(
  () => hasRole('engineering:review') || hasRole('product:review') || hasRole('admin')
)
function todayText() {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}
async function openSubmit() {
  if (props.blocked || submitting.value || draft.busy.value || !draft.ready.value) return
  if (!draft.canWrite.value) {
    ElMessage.warning(draft.readOnlyReason.value + '；只有当前制定负责人可以提交定版')
    await showPublishFailure(draft.readOnlyReason.value + '；只有当前制定负责人可以提交定版')
    return
  }
  const spec = draft.spec.value
  submitForm.changeSummary = ''
  submitForm.issueUnit = spec.issueUnit || '工程部'
  submitForm.issueDate = spec.issueDate || todayText()
  submitVisible.value = true
  precheckLoading.value = true
  try {
    const res: any = await productWorkSpecApi.precheckSubmit(props.productId)
    precheck.value = {
      blockers: res?.data?.blockers || [],
      warnings: res?.data?.warnings || [],
      basis: res?.data?.basis || [],
    }
  } catch (error: any) {
    precheck.value = { blockers: [error?.message || '提交前检查失败'], warnings: [], basis: [] }
  } finally {
    precheckLoading.value = false
  }
}
async function confirmSubmit() {
  if (submitting.value || precheck.value.blockers.length) return
  if (!submitForm.changeSummary.trim()) {
    ElMessage.warning('请填写修订说明')
    return
  }
  submitting.value = true
  try {
    // 发行单位/日期属于规范正文，先随草稿保存，再用最新 revision 提交，避免两套口径。
    await draft.save({
      ...draft.spec.value,
      issueUnit: submitForm.issueUnit.trim(),
      issueDate: submitForm.issueDate,
    })
    const res: any = await productWorkSpecApi.submitVersion(
      props.productId,
      submitForm.changeSummary.trim(),
      draft.spec.value.revision
    )
    if (res?.code === 200) {
      issueGeneration++
      failureMessages.value = []
      ElMessage.success(`已提交定版 ${res.data?.versionNo || ''}，等待审核`)
      submitVisible.value = false
      await load()
      await draft.load()
      emit('updated')
    }
  } catch (error: any) {
    if (/revision|冲突|其他入口修改|草稿已变化/i.test(error?.message || '')) {
      draft.conflict.value = true
      draft.error.value = '草稿已被其他入口修改，请比较后重新应用或放弃重读。'
    }
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(error?.message || '提交定版失败')
      await showPublishFailure(error)
    }
  } finally {
    submitting.value = false
  }
}
async function approvePending() {
  if (!pendingVersion.value || reviewing.value) return
  try {
    await ElMessageBox.confirm(
      `审核通过 ${pendingVersion.value.versionNo} 后立即生效，工单可绑定该版本。确认通过？`,
      '审核通过',
      { type: 'warning', confirmButtonText: '审核通过', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  reviewing.value = true
  try {
    const res: any = await productWorkSpecApi.approveVersion(pendingVersion.value.id)
    if (res?.code === 200) {
      ElMessage.success('已审核通过')
      await load()
      await draft.load()
      emit('updated')
    }
  } catch (error: any) {
    ElMessage.error(error?.message || '审核失败')
  } finally {
    reviewing.value = false
  }
}
async function rejectPending() {
  if (!pendingVersion.value || reviewing.value) return
  let reason = ''
  try {
    const result = await ElMessageBox.prompt(
      '驳回后草稿回到可编辑状态，请填写理由（必填）。',
      '驳回定版',
      {
        inputPlaceholder: '如：BOM 尚未设为现行',
        inputValidator: (value: string) => (value && value.trim() ? true : '请填写驳回理由'),
        confirmButtonText: '驳回',
        cancelButtonText: '取消',
      }
    )
    reason = result.value.trim()
  } catch {
    return
  }
  reviewing.value = true
  try {
    const res: any = await productWorkSpecApi.rejectVersion(pendingVersion.value.id, reason)
    if (res?.code === 200) {
      ElMessage.success('已驳回')
      await load()
      await draft.load()
      emit('updated')
    }
  } catch (error: any) {
    ElMessage.error(error?.message || '驳回失败')
  } finally {
    reviewing.value = false
  }
}

async function recover(discard: boolean) {
  try {
    await draft.recover(discard)
    emit('updated')
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close')
      ElMessage.error(cause instanceof Error ? cause.message : '冲突恢复失败，改动已保留')
  }
}
watch([publishing, submitting, reviewing], (values) => emit('busy', values.some(Boolean)), {
  flush: 'sync',
})

async function upgrade(row: any) {
  if (props.blocked || publishing.value || draft.busy.value || draft.dirty.value) return
  try {
    await ElMessageBox.confirm(
      `从 ${row.versionNo} 复制正文、附件和负责人为新草稿？`,
      '升级作业规范'
    )
    await draft.upgrade(row.id)
    // 升级后与其它动作同口径：重拉版本列表与工作态，避免要手动点「刷新」才出数据（dev-20261211-032）。
    await load()
    await draft.load()
    ElMessage.success('已生成可编辑草稿')
    emit('updated')
  } catch (error) {
    if (error !== 'cancel' && error !== 'close')
      ElMessage.error(error instanceof Error ? error.message : '升级失败')
  }
}

// 停用 / 恢复（dev-20261011-033）：只改 status、不硬删；停用后新工单/订单不能再绑该版，已绑工单不受影响
async function retireVersion(row: any) {
  try {
    await ElMessageBox.confirm(
      `停用版本 ${row.versionNo}？停用后新工单/新订单不能再绑定该版本；已绑定工单仍按原版本读取。`,
      '停用版本',
      { type: 'warning', confirmButtonText: '停用', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    const res: any = await productWorkSpecApi.retireVersion(row.id)
    if (res?.code === 200) {
      ElMessage.success('已停用')
      detailVisible.value = false
      await load()
    }
  } catch (e: any) {
    ElMessage.error(e?.message || '停用失败')
  }
}

async function restoreVersion(row: any) {
  try {
    const res: any = await productWorkSpecApi.restoreVersion(row.id)
    if (res?.code === 200) {
      ElMessage.success('已恢复')
      detailVisible.value = false
      await load()
    }
  } catch (e: any) {
    ElMessage.error(e?.message || '恢复失败')
  }
}

// 草稿行（dev-20261210-003）：草稿与定版同构，继续编辑由父页打开作业规范抽屉。
function continueDraft(row: any) {
  emit('continueDraft', row)
}

async function discardDraftRow(row: any) {
  try {
    await ElMessageBox.confirm(
      `放弃草稿 ${row.versionNo}？草稿内容与未提交的修改会删除，已发布版本不受影响。`,
      '放弃草稿',
      { type: 'warning', confirmButtonText: '放弃', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    const res: any = await productWorkSpecApi.discardDraft(props.productId)
    if (res?.code === 200) {
      ElMessage.success('草稿已放弃')
      await load()
      emit('updated')
    }
  } catch (e: any) {
    ElMessage.error(e?.message || '放弃草稿失败')
  }
}

async function openDetail(row: any) {
  const res: any = await productWorkSpecApi.getVersion(row.id)
  if (res?.code === 200) {
    detailVersion.value = res.data?.version
    detailItems.value = res.data?.items || []
    const complete = detailItems.value.some((item) => item.resourceType === 'DOCSET_JSON')
    detailDiff.value = {
      changed: false,
      fields: [],
      notIncluded: [...(complete ? [] : ['客供资料']), '领料单', '油墨', '实际检测记录'],
      basis: null,
    }
    detailVisible.value = true
  }
  try {
    const dres: any = await productWorkSpecApi.versionDiff(row.id)
    if (dres?.code === 200 && dres.data) {
      detailDiff.value = {
        changed: !!dres.data.changed,
        fields: dres.data.fields || [],
        notIncluded: dres.data.notIncluded || detailDiff.value.notIncluded,
        basis:
          dres.data.basis && Array.isArray(dres.data.basis.items)
            ? { changed: !!dres.data.basis.changed, items: dres.data.basis.items }
            : null,
      }
    }
  } catch {
    /* 差异预览失败不阻塞版本详情 */
  }
}

/** 版本发布/定版进行中为 busy（dev-20261021-025）；发布没有本地草稿态。 */
const guardDetails = computed(() => ({
  busy: publishing.value,
  dirty: false,
  reasons: publishing.value ? ['版本正在发布/定版'] : [],
}))
defineExpose({
  guardState: () => guardDetails.value,
  saveIfDirty: async () => !publishing.value,
  discardIfDirty: () => {},
})

onMounted(load)
// 抽屉入口传入 autoSubmit：等草稿就绪后只消费一次，避免关闭再打开被反复弹出（dev-20261211-038）。
const autoSubmitPending = ref(false)
watch(
  () => props.autoSubmit,
  (value) => {
    if (value) autoSubmitPending.value = true
  },
  { immediate: true }
)
watch(
  [autoSubmitPending, () => draft.ready.value],
  () => {
    if (autoSubmitPending.value && draft.ready.value) void consumeAutoSubmit()
  },
  { immediate: true, flush: 'post' }
)
async function consumeAutoSubmit() {
  if (!autoSubmitPending.value) return
  autoSubmitPending.value = false
  emit('autoSubmitDone')
  await nextTick()
  if (!draft.canWrite.value) return
  await openSubmit()
}
onBeforeUnmount(() => {
  issueGeneration++
})
watch(
  () => props.productId,
  () => {
    issueGeneration++
    failureMessages.value = []
    contextReady.value = false
    issueContext.value = { productId: props.productId }
    void load()
  }
)
</script>

<style scoped>
.wsv-card {
  margin-bottom: 12px;
}
.wsv-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.wsv-title {
  font-weight: 600;
}
.wsv-snap {
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
  color: #555;
}
.wsv-compare-cell {
  display: block;
  max-height: 120px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
}
.wsv-compare-json {
  white-space: normal;
}
.wsv-compare-summary {
  color: #606266;
  font-size: 12px;
  line-height: 1.6;
  white-space: normal;
}
.wsv-compare-toggle {
  height: auto;
  margin-top: 2px;
  padding: 0;
}
.wsv-compare-detail {
  margin-top: 4px;
  padding: 6px 8px;
  border-radius: 4px;
  background: #f5f7fa;
}
.wsv-compare-detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: #909399;
}
.wsv-compare-raw {
  margin: 4px 0 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
  line-height: 1.5;
  color: #303133;
}
.wsv-tip {
  margin-top: 10px;
  font-size: 12px;
  color: #909399;
}
.wsv-compare-bar {
  display: flex;
  align-items: center;
  gap: 10px;
}
.wsv-vs {
  color: #909399;
  font-size: 13px;
}
</style>
