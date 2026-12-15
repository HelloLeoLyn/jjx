<template>
  <!-- 作业规范详情 -->
  <el-drawer
    v-model="specVisible"
    :title="`工程作业规范 - ${detail?.product?.productCode || ''}`"
    size="82%"
    destroy-on-close
    append-to-body
    :before-close="closeSpec"
    @opened="setupCompactObserver"
    @closed="teardownCompactObserver"
  >
    <div
      ref="specBodyRef"
      v-loading="detailLoading"
      class="spec-body"
      :class="{ 'is-compact': compactStuck }"
    >
      <div v-if="attachmentDraftDirty" class="draft-bar">
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          title="工程附件草稿有未保存修改：保存后才会随规范生效，也可以放弃改动。"
        >
          <el-button
            type="primary"
            size="small"
            :loading="attachmentSaving"
            :disabled="attachmentSaving"
            @click="saveAttachmentDraft"
            >保存草稿</el-button
          >
          <el-button size="small" :disabled="attachmentSaving" @click="discardAttachmentDraft"
            >放弃改动</el-button
          >
        </el-alert>
      </div>

      <el-alert
        v-if="globalReadiness.length"
        type="error"
        :closable="false"
        class="tab-tip"
        :title="`提交定版前需先处理：${globalReadiness.map((check) => check.message).join('；')}`"
      />

      <div class="spec-compact-slot">
        <div v-if="compactStuck" class="spec-compact-bar">
          <div class="spec-compact-main">
            <span class="spec-compact-code">{{ productCode }}</span>
            <span v-if="detail?.product?.productName" class="spec-compact-name">
              {{ detail.product.productName }}
            </span>
            <el-tag size="small" :type="specMeta.stateType || 'info'">{{ specMeta.state }}</el-tag>
            <el-tag v-if="specMeta.basisChanged" size="small" type="danger" effect="plain"
              >依据已变</el-tag
            >
            <span v-if="globalReadiness.length" class="spec-compact-blockers"
              >{{ globalReadiness.length }} 项未就绪</span
            >
          </div>
          <div class="spec-compact-actions">
            <el-button size="small" :disabled="detailLoading || !productId" @click="openExport"
              >预览</el-button
            >
            <el-button
              v-if="showSubmit"
              size="small"
              type="primary"
              :disabled="submitDisabled"
              :title="submitTitle"
              @click="requestFinalize"
              >提交定版</el-button
            >
          </div>
        </div>
      </div>

      <ProductSpecHeader
        :meta="specMeta"
        :version-id="selectedVersionId"
        @update:version-id="selectVersion"
        :detail="detail"
        :product-id="productId"
        :versions="versionOptions"
        :loading="detailLoading"
        :show-submit="showSubmit"
        :submit-disabled="submitDisabled"
        :submit-title="submitTitle"
        hide-version-select
        @preview="openExport"
        @submit="requestFinalize"
      />
      <div ref="headSentinelRef" class="spec-head-sentinel" aria-hidden="true"></div>

      <el-tabs v-model="activeTab" class="spec-tabs" :before-leave="beforeSpecTabLeave">
        <el-tab-pane
          v-for="tab in PRODUCT_SPEC_TABS"
          :key="tab.name"
          :name="tab.name"
        >
          <template #label>
            <span class="spec-tab-label">
              {{ tab.label }}
              <span
                v-if="tab.name === 'spec' && basisChanged"
                class="spec-tab-dot"
                :title="`定版依据已变：${changedBasisLabels.join('、') || 'BOM / 工艺路线 / 图纸 / 菲林样式'}`"
              ></span>
              <span
                v-if="tabSignal(tab.name)"
                class="spec-tab-status"
                :class="'is-' + tabSignal(tab.name)!.status"
                :title="tabSignal(tab.name)!.tip"
              ></span>
            </span>
          </template>
          <!-- 未纳入本次发布：由注册表 notIncluded 统一渲染 -->
          <el-alert
            v-if="selectedVersionId && tab.notIncluded"
            type="warning"
            :closable="false"
            class="tab-tip"
            :title="tab.notIncluded"
          />
          <!-- 页签内直接列出本页阻断项（dev-20261211-005）：圆点只有悬停提示，不够看。 -->
          <el-alert
            v-if="activeTabChecks.length"
            type="error"
            :closable="false"
            show-icon
            class="tab-tip"
            :title="`本页签未就绪：${activeTabChecks.map((check) => check.message).join('；')}`"
          />
          <el-alert
            v-if="activeTabWarnings.length"
            type="warning"
            :closable="false"
            show-icon
            class="tab-tip"
            :title="`本页签提示：${activeTabWarnings.map((check) => check.message).join('；')}`"
          />

          <!-- ① 客供资料 -->
          <template v-if="tab.name === 'customer'">
            <ProductSpecPreview
              v-if="selectedVersionId && productId && activeTab === 'customer'"
              :key="`${productId}-customer-${selectedVersionId}`"
              :product-id="productId"
              :version-id="selectedVersionId"
              :product-code="productCode"
              :product-name="detail?.product?.productName || ''"
              :initial-sections="['customer']"
              paper-only
            />
            <template v-else-if="!selectedVersionId && productId && productCode">
              <!-- 客供资料：本页可直接上传/移除（dev-20261209-034），不再要求回产品资料入口 -->
              <CustomerDocPanel
                :product-id="productId"
                :product-code="productCode"
                :read-only="specViewOnly || !draftSession.canWrite.value"
                :print-editable="user.hasPermission('engineering:work-spec:edit')"
                @updated="refreshSpecSources"
              />
            </template>
          </template>

          <!-- ⑤ 作业规范：产品作业规范 + 印刷规范 -->
          <template v-else-if="tab.name === 'spec'">
            <ProductWorkSpecPanel
              ref="workSpecPanelRef"
              v-if="!selectedVersionId && productId && activeTab === 'spec'"
              :key="productId"
              :product-id="productId"
              :product-code="productCode"
              :product-name="detail?.product?.productName || ''"
              :view-only="specViewOnly"
              :basis-changed="latestBasisChanged"
              :basis-labels="latestBasisLabels"
              @busy="workSpecBusy = $event"
              @updated="refreshSpecSources"
              @locate-issue="locateWorkSpecIssue"
            />
            <div v-else-if="selectedVersionId" v-loading="versionLoading" class="version-snapshot">
              <el-alert
                v-if="versionLoading"
                type="info"
                :closable="false"
                class="tab-tip"
                title="正在加载版本快照…"
              />
              <el-alert
                v-else-if="versionError"
                type="error"
                :closable="false"
                class="tab-tip"
                :title="versionError"
              />
              <el-button
                v-if="!versionLoading && (versionError || specError)"
                link
                type="primary"
                @click="applyVersionSelection"
                >重新加载版本</el-button
              >
              <el-alert
                v-if="versionSnapshot"
                type="info"
                :closable="false"
                class="tab-tip"
                :title="`正在查看发布版本 ${versionSnapshot?.version?.versionNo || ''}（只读快照，不可编辑）；客供资料请查看同名页签，旧版未收录时会明确提示。领料单、油墨、实际检测记录不属于规范快照。`"
              />
              <!-- 依据新鲜度（dev-20261205-012）：只与「当前在用」版本比对，变化时红条 + 依据小表 -->
              <el-alert
                v-if="versionBasis?.changed"
                type="error"
                :closable="false"
                show-icon
                class="tab-tip"
                title="依据已变：本版定版时引用的依据已不是当前在用版本（本页仍按定版快照只读展示）。"
              />
              <el-table
                v-if="versionBasis?.changed"
                :data="versionBasis.items"
                size="small"
                border
                class="basis-table"
                :row-class-name="basisRowClass"
              >
                <el-table-column prop="label" label="依据" min-width="190" show-overflow-tooltip />
                <el-table-column label="本版（定版时）" width="130" align="center">
                  <template #default="{ row }">{{ row.thisVersion || '-' }}</template>
                </el-table-column>
                <el-table-column label="现行（当前在用）" width="140" align="center">
                  <template #default="{ row }">{{ row.currentVersion || '-' }}</template>
                </el-table-column>
                <el-table-column prop="detail" label="变化" min-width="260" show-overflow-tooltip />
              </el-table>
              <el-descriptions v-if="versionSnapshot?.version" :column="2" border size="small">
                <el-descriptions-item label="版本号">{{
                  versionSnapshot.version.versionNo
                }}</el-descriptions-item>
                <el-descriptions-item label="发布人">{{
                  versionSnapshot.version.publishedBy || '-'
                }}</el-descriptions-item>
                <el-descriptions-item label="发布时间">{{
                  versionSnapshot.version.publishedAt || '-'
                }}</el-descriptions-item>
                <el-descriptions-item label="清单哈希">{{
                  versionSnapshot.version.manifestHash || '-'
                }}</el-descriptions-item>
                <el-descriptions-item label="修订说明" :span="2">{{
                  versionSnapshot.version.changeSummary || '-'
                }}</el-descriptions-item>
              </el-descriptions>
              <el-descriptions
                v-if="versionSnapshot?.spec"
                :column="1"
                border
                size="small"
                style="margin-top: 10px"
              >
                <el-descriptions-item label="制定负责人">{{
                  versionSnapshot.spec.preparedByName || '-'
                }}</el-descriptions-item>
                <el-descriptions-item label="备注">{{
                  versionSnapshot.spec.engineeringRequirements || '-'
                }}</el-descriptions-item>
                <el-descriptions-item label="刀模位置">{{
                  dieText(versionSnapshot.spec)
                }}</el-descriptions-item>
                <el-descriptions-item label="结构图ID">{{
                  versionSnapshot.spec.structureFileId ?? '-'
                }}</el-descriptions-item>
                <el-descriptions-item label="凹凸条件">
                  <div v-for="f in embossFields" :key="f.key">
                    {{ f.label }}：{{ versionSnapshot.spec.emboss[f.key] || '-' }}
                  </div>
                </el-descriptions-item>
                <el-descriptions-item label="变更">
                  <template v-if="versionSnapshot.spec.changes.length">
                    <div v-for="(c, i) in versionSnapshot.spec.changes" :key="i">
                      {{ c.date || '-' }}　{{ c.text || '-'
                      }}<span v-if="c.reason">（{{ c.reason }}）</span>
                    </div>
                  </template>
                  <span v-else>-</span>
                </el-descriptions-item>
              </el-descriptions>
              <el-alert
                v-else-if="specError"
                type="error"
                :closable="false"
                style="margin-top: 10px"
                :title="specError"
              />
              <el-alert
                v-else-if="versionSnapshot && !versionLoading"
                type="warning"
                :closable="false"
                style="margin-top: 10px"
                title="该版本无规范正文快照"
              />
              <el-table
                v-if="versionSnapshot"
                :data="versionSnapshot?.drawings || []"
                size="small"
                border
                style="margin-top: 10px"
                empty-text="该版本未纳入工程图 / 样品资料"
              >
                <el-table-column label="图种 / 类别" width="140">
                  <template #default="{ row }">{{ row.ref || '-' }}</template>
                </el-table-column>
                <el-table-column label="文件" min-width="200" show-overflow-tooltip>
                  <template #default="{ row }">{{ row.fileName || '附件#' + row.id }}</template>
                </el-table-column>
                <el-table-column label="SHA-256" min-width="240" show-overflow-tooltip>
                  <template #default="{ row }">{{ row.hash || '-' }}</template>
                </el-table-column>
              </el-table>
            </div>
            <el-alert
              v-if="selectedVersionId && versionSnapshot?.routingError"
              :title="versionSnapshot.routingError"
              type="warning"
              :closable="false"
              class="tab-tip"
            />
            <ProductPrintSpecPanel
              v-if="selectedVersionId && versionSnapshot?.spec && productId && activeTab === 'spec'"
              :key="`${productId}-${selectedVersionId}-print`"
              :product-id="productId"
              :work-spec="versionSnapshot.spec"
              :routing-items="versionSnapshot.routingItems"
              read-only
            />
          </template>

          <!-- ⑦ 油墨调配记录表：执行记录，只读关联工程管理/油墨调配；不随版本发布 -->
          <template v-else-if="tab.name === 'ink'">
            <ProductInkBatchPanel
              v-if="!selectedVersionId && productId && activeTab === 'ink'"
              :key="`${productId}-ink`"
              :product-id="productId"
              :product-code="productCode"
              :product-name="detail?.product?.productName || ''"
              @navigate="onInkBatchNavigate"
            />
          </template>

          <!-- ⑧ 工程图片 -->
          <template v-else-if="tab.name === 'atlas'">
            <el-alert
              type="info"
              :closable="false"
              class="tab-tip"
              :title="
                selectedVersionId
                  ? '旧版附件只读，来自当时定版快照。'
                  : '整理工程附件并保存草稿，随作业规范统一定版。'
              "
            />
            <ProductSpecPreview
              v-if="selectedVersionId && productId && activeTab === 'atlas'"
              :key="`${productId}-atlas-${selectedVersionId}`"
              :product-id="productId"
              :version-id="selectedVersionId"
              :initial-sections="['atlas', 'print']"
            />
            <EngineeringImages
              ref="atlasPanelRef"
              v-if="!selectedVersionId && productCode"
              :key="`${productId}-atlas`"
              :fixed-product-id="productId"
              :view-only="!canMaintainImages"
              :maintenance-mode="imageMaintenanceMode"
              :available-groups="imageAvailableGroups"
              hide-check-alert
              :maintain-blocked-reason="
                draftSession.dirty.value ? '请先保存或取消当前改动，再维护工程图片' : ''
              "
              @busy="drawingBusy = $event"
              @updated="onAtlasImagesUpdated"
              @checks="onAtlasChecks"
            />
          </template>

          <!-- ⑨ 分色检查表 -->
          <template v-else-if="tab.name === 'color'">
            <ProductColorCheckPanel
              ref="colorCheckPanelRef"
              v-if="productId && activeTab === 'color'"
              :key="`${productId}-color`"
              :product-id="productId"
              :read-only="specViewOnly || !draftSession.canWrite.value"
              @busy="colorCheckBusy = $event"
              @updated="refreshSpecSources"
            />
          </template>
        </el-tab-pane>
      </el-tabs>
    </div>
  </el-drawer>

  <!-- 在线纸张预览：目录选择与打印共用同一版式 -->
  <el-dialog
    v-model="exportVisible"
    title="产品电子文档集 · 在线预览"
    width="94%"
    top="4vh"
    append-to-body
    destroy-on-close
  >
    <ProductSpecPreview
      v-if="exportVisible && productId"
      :product-id="productId"
      :version-id="selectedVersionId || undefined"
      :product-code="productCode"
      :product-name="detail?.product?.productName || ''"
    />
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, shallowRef, computed, watch, onBeforeUnmount, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getFullProduct } from '@/api/product'
import ProductDocPanel from '@/components/product/ProductDocPanel.vue'
import ProductSpecHeader from '@/components/product/ProductSpecHeader.vue'
import CustomerDocPanel from '@/components/product/customer-doc/CustomerDocPanel.vue'
import EngineeringImages from '@/views/engineering/images/index.vue'
import { availableImageGroupsFromRouting } from '@/components/engineering/engineeringImageTypeGroups'
import ProductSpecPreview from '@/views/engineering/product-spec/components/ProductSpecPreview.vue'
import ProductWorkSpecPanel from '@/views/engineering/product-spec/components/ProductWorkSpecPanel.vue'
import type { WorkSpecIssueTarget } from '@/views/engineering/product-spec/components/workSpecIssues'
import { useWorkSpecAttachmentSession } from '@/views/engineering/product-spec/components/useWorkSpecAttachmentSession'
import ProductPrintSpecPanel from '@/views/engineering/product-spec/components/ProductPrintSpecPanel.vue'
import ProductColorCheckPanel from '@/views/engineering/product-spec/components/ProductColorCheckPanel.vue'
import ProductInkBatchPanel from '@/views/engineering/product-spec/components/ProductInkBatchPanel.vue'
import { PRODUCT_SPEC_TABS } from '@/components/product/productSpecTabs'
import type { ProductFullVO } from '@/types/product'
import { productWorkSpecApi, normalizeWorkSpec, embossFields } from '@/api/product/workSpec'
import { WorkSpecDraftState, WorkSpecVersionStatus } from '@/enums/product/workSpec'
import { specStateTagType } from '@/utils/workSpecStateColor'
import { productRouteApi } from '@/api/product/routing'
import { useUserStore } from '@/store/modules/user'
import { useRouter } from 'vue-router'
const user = useUserStore()
const router = useRouter()
const emit = defineEmits<{
  (e: 'finalize', payload: { productId: number; productCode: string }): void
}>()
// 页头展示（任务码 dev-20261205-016）：状态/负责人/定版信息/依据摘要，数据来自 batchStatus 与版本列表。
const latestStatusInfo = ref<any>({})
const specMeta = computed(() => {
  const info = latestStatusInfo.value || {}
  let state: string = WorkSpecDraftState.UNPREPARED.value
  if (info.pendingVersionNo) state = WorkSpecDraftState.PENDING_REVIEW.value
  else if (info.finalizedVersionId) state = WorkSpecDraftState.FINALIZED.value
  else if (info.preparedById) state = WorkSpecDraftState.PREPARING.value
  if (latestBasisChanged.value && state === WorkSpecDraftState.FINALIZED.value)
    state = WorkSpecDraftState.BASIS_CHANGED.value
  const published = (versionOptions.value || []).filter(
    (version: any) => version.status === WorkSpecVersionStatus.PUBLISHED.value
  )
  const bom = detail.value?.bom
    ? `${detail.value.bom.bomCode || ''} ${detail.value.bom.bomVersion || ''}`.trim()
    : ''
  const route = detail.value?.routing
    ? `${detail.value.routing.routingCode || ''} ${detail.value.routing.routingVersion || ''}`.trim()
    : ''
  const basis =
    [bom ? `BOM ${bom}` : '', route ? `工艺路线 ${route}` : ''].filter(Boolean).join(' · ') || '-'
  const versions = versionOptions.value || []
  const currentVersion = Number(selectedVersionId.value)
    ? versions.find((version: any) => Number(version.id) === Number(selectedVersionId.value))
    : versions.find((version: any) => version.status === WorkSpecVersionStatus.PENDING.value) ||
      versions.find((version: any) => version.status === WorkSpecVersionStatus.DRAFT.value) ||
      published[0]
  const version = currentVersion
    ? `${currentVersion.versionNo || ''}（${WorkSpecVersionStatus.getLabel(currentVersion.status)}）`
    : '-'
  return {
    state: WorkSpecDraftState.getLabel(state),
    stateType: specStateTagType(state),
    version,
    owner: info.preparedByName || '未指定',
    finalizedBy: published[0]?.publishedBy || '-',
    finalizedAt: published[0]?.publishedAt || '-',
    basis,
    basisChanged: latestBasisChanged.value,
    basisLabels: latestBasisLabels.value,
  }
})
/** 工程图片就地维护（dev-20261210-013）：drawing:edit 直接维护；制定人用 spec:edit 走负责人路径。 */
const canMaintainImages = computed(
  () =>
    !specViewOnly.value &&
    (draftSession.canWrite.value || user.hasPermission('engineering:drawing:edit'))
)
const imageMaintenanceMode = computed<'owner' | 'drawing'>(() =>
  user.hasPermission('engineering:drawing:edit') ? 'drawing' : 'owner'
)
// 工程图片资料类型按产品工艺路线现有部位过滤（dev-20261211-015）；空数组交给下拉=不过滤。
const imageAvailableGroups = computed(() =>
  availableImageGroupsFromRouting(detail.value?.routing?.items || [])
)
/** 工程图片单项保存的增量检查项（dev-20261212-006）：只替换 atlas 页签的项，不跑全量 precheck。 */
function onAtlasChecks(checks: { key: string; severity: string; message: string }[]) {
  if (!Array.isArray(checks)) return
  readinessChecks.value = [
    ...readinessChecks.value.filter((check) => check.tab !== 'atlas'),
    ...checks.map((check) => ({
      tab: 'atlas',
      key: check.key,
      severity: check.severity,
      message: check.message,
    })),
  ]
}

async function onAtlasImagesUpdated() {
  // 图片库保存后重读草稿，避免抽屉里的旧附件清单在下一次保存时把新图片覆盖掉。
  if (draftSession.dirty.value) {
    ElMessage.warning('工程图片已保存；当前规范有未保存改动，请先保存后再刷新附件清单')
    return
  }
  await draftSession.load()
  await refreshSpecSources()
}

function dieText(spec: any): string {
  const values = Object.values(spec?.dieLocation || {}).filter(Boolean)
  return values.length ? values.join('；') : spec?.dieLocationText || '-'
}
const specVisible = ref(false)
// 紧凑吸顶条（dev-20261211-038）：滚过完整页头后固定为 48px 操作条，避免整块表格占满视口。
const specBodyRef = ref<HTMLElement | null>(null)
const headSentinelRef = ref<HTMLElement | null>(null)
const compactStuck = ref(false)
let compactObserver: IntersectionObserver | null = null
// 子面板守卫（dev-20261021-025）：切换/关闭时按需查询未保存来源
const workSpecPanelRef = ref<any>()
const colorCheckPanelRef = ref<any>()
/** 列表「作业规范」以只读查看打开；只有「制定规范/继续制定」进入可编辑态（dev-20261020-018）。 */
const specViewOnly = ref(false)
const drawingBusy = ref(false)
const workSpecBusy = ref(false)
const colorCheckBusy = ref(false)
interface SpecGuardState {
  area: string
  dirty: boolean
  busy: boolean
  /** 无法自动保存/放弃的阻断（如工程附件草稿），只能留在原处处理。 */
  hardBlock?: boolean
  reasons: string[]
  saveIfDirty?: () => Promise<boolean>
  discardIfDirty?: () => void
}
/** 汇总当前所有未保存/忙碌来源（dev-20261021-025）：按需查询子面板，不长期镜像布尔。 */
function collectSpecGuardStates(): SpecGuardState[] {
  const states: SpecGuardState[] = []
  if (draftSession.busy.value) {
    states.push({
      area: '工程附件草稿',
      dirty: false,
      busy: true,
      reasons: ['工程附件草稿正在上传/保存'],
    })
  } else if (draftSession.dirty.value) {
    // 任务码 dev-20261207-007：附件草稿可保存也可放弃，不再硬拦。
    states.push({
      area: '工程附件草稿',
      dirty: true,
      busy: false,
      reasons: ['工程附件草稿有未保存修改'],
      saveIfDirty: async () => {
        await saveAttachmentDraft()
        return !draftSession.dirty.value
      },
      discardIfDirty: () => {
        draftSession.session.pending.value = []
        void draftSession.load(true)
      },
    })
  }
  if (drawingBusy.value) {
    states.push({
      area: '图纸维护',
      dirty: false,
      busy: true,
      reasons: ['图纸维护正在上传/保存'],
    })
  }
  const panelRefs: Array<[string, any]> = [
    ['作业规范', workSpecPanelRef.value],
    ['分色检查表', colorCheckPanelRef.value],
  ]
  // 页签在v-for中渲染，模板ref可能是数组；逐个读取现有守卫，不能漏掉未保存正文。
  const panels = panelRefs.flatMap(([area, value]) =>
    (Array.isArray(value) ? value : [value]).map((panel) => [area, panel] as [string, any])
  )
  for (const [area, panel] of panels) {
    const state = panel?.guardState?.()
    if (!state || (!state.dirty && !state.busy)) continue
    states.push({
      area,
      dirty: !!state.dirty,
      busy: !!state.busy,
      reasons: (state.reasons || []).map((reason: string) => `${area}：${reason}`),
      saveIfDirty: panel.saveIfDirty ? () => panel.saveIfDirty() : undefined,
      discardIfDirty: panel.discardIfDirty ? () => panel.discardIfDirty() : undefined,
    })
  }
  return states
}
/** 离开当前 tab/关闭抽屉前统一判定：请求中只等待；有未保存改动时三选一。 */
async function confirmSpecLeave(): Promise<boolean> {
  const states = collectSpecGuardStates()
  if (!states.length) return true
  const hard = states.filter((state) => state.busy || state.hardBlock)
  if (hard.length) {
    ElMessage.warning(`请先处理：${hard.flatMap((state) => state.reasons).join('；')}`)
    return false
  }
  const reasons = states.flatMap((state) => state.reasons)
  try {
    await ElMessageBox.confirm(`以下内容有未保存修改：\n${reasons.join('；')}`, '未保存提醒', {
      distinguishCancelAndClose: true,
      confirmButtonText: '保存并离开',
      cancelButtonText: '放弃修改',
      type: 'warning',
      closeOnClickModal: false,
      closeOnPressEscape: false,
    })
  } catch (action) {
    if (action === 'cancel') {
      states.forEach((state) => state.discardIfDirty?.())
      return true
    }
    return false
  }
  for (const state of states) {
    if (state.saveIfDirty && !(await state.saveIfDirty())) return false
  }
  return true
}
/** 关闭前的统一处理（任务码 dev-20261212-004）：离场校验通过才算关闭，跳转油墨调配也复用这里。 */
async function prepareSpecClose(): Promise<boolean> {
  if (!(await confirmSpecLeave())) return false
  requestVersion++
  resetVersionSnapshot()
  exportVisible.value = false
  return true
}
async function closeSpec(done: () => void) {
  if (!(await prepareSpecClose())) return
  done()
}
/**
 * 去油墨调配维护（任务码 dev-20261212-004）：抽屉 append-to-body，不先关抽屉就路由跳转会被遮罩盖住，
 * 看起来“点了没反应”。先复用离场校验（忙碌/未保存照旧拦截并提示），关闭成功后再按原参数跳转。
 */
async function onInkBatchNavigate(path: string, query: Record<string, string | number>) {
  if (!(await prepareSpecClose())) return
  specVisible.value = false
  await router.push({ path, query })
}
async function beforeSpecTabLeave() {
  return await confirmSpecLeave()
}
const detailLoading = ref(false)
const detail = ref<ProductFullVO | null>(null)
const activeTab = ref('customer')
// 详情视图：快照 / 预览（dev-20261210-003）；只在选中历史版本时出现。
const detailView = ref<'snapshot' | 'preview'>('snapshot')
async function locateWorkSpecIssue(target: WorkSpecIssueTarget) {
  // 定位只切换当前产品页签；不触发离场“保存”动作，也不接管草稿。
  if (collectSpecGuardStates().some((state) => state.dirty || state.busy || state.hardBlock)) {
    ElMessage.warning('请先在当前入口处理未保存修改，再定位问题资料')
    return
  }
  if (selectedVersionId.value || !productId.value || !user.hasPermission('product:view')) return
  activeTab.value = target === 'attachments' ? 'atlas' : target === 'customer' ? 'customer' : 'spec'
  await nextTick()
  if (activeTab.value === 'spec') {
    const panels = Array.isArray(workSpecPanelRef.value) ? workSpecPanelRef.value : [workSpecPanelRef.value]
    panels.forEach((panel) => panel?.locateIssue?.(target))
  }
}

const productCode = computed(() => detail.value?.product?.productCode || '')

const productId = computed(() => Number(detail.value?.product?.productId || 0))
const draftSession = useWorkSpecAttachmentSession(productId, productCode)
// 附件草稿未保存时（任务码 dev-20261207-007）：允许进入抽屉，在顶部直接保存或放弃，不再靠离场守卫死锁。
const attachmentDraftDirty = computed(() => !!draftSession?.dirty?.value)
// 就绪校验（任务码 dev-20261210-015）：页签圆点与提交拦截共用服务端 precheck.checks，不再前端各算一套。
interface ReadinessCheck {
  key: string
  tab?: string
  severity: 'blocker' | 'warning' | 'na' | 'ok'
  message: string
}
const readinessChecks = ref<ReadinessCheck[]>([])
const readinessReady = ref(false)
const globalReadiness = computed(() =>
  readinessChecks.value.filter((check) => !check.tab && check.severity === 'blocker')
)
/** 提交定版入口（dev-20261211-038）：仅工作态、制定负责人、有编辑权限时显示。 */
const showSubmit = computed(
  () =>
    !specViewOnly.value &&
    !selectedVersionId.value &&
    draftSession.canWrite.value &&
    draftSession.isOwner.value &&
    user.hasPermission('engineering:work-spec:edit')
)
const submitDisabled = computed(
  () =>
    detailLoading.value ||
    !productId.value ||
    draftSession.busy.value ||
    !draftSession.ready.value ||
    globalReadiness.value.length > 0
)
const submitTitle = computed(() => {
  if (!showSubmit.value) return ''
  if (detailLoading.value) return '产品资料加载中'
  if (!draftSession.ready.value) return '作业规范加载中'
  if (draftSession.busy.value) return '工程附件正在上传/保存，请稍候'
  if (globalReadiness.value.length)
    return `提交定版前需先处理：${globalReadiness.value.map((check) => check.message).join('；')}`
  return ''
})
const activeTabChecks = computed(() =>
  readinessChecks.value.filter((check) => check.tab === activeTab.value && check.severity === 'blocker')
)
// 警示项只影响圆点颜色时用户看不到原因（dev-20261211-036），页签内一并列出。
const activeTabWarnings = computed(() =>
  readinessChecks.value.filter((check) => check.tab === activeTab.value && check.severity === 'warning')
)
type TabSignal = { status: 'ok' | 'missing' | 'warn' | 'na'; tip: string }
function tabSignal(name: string): TabSignal | null {
  if (!readinessReady.value) return null
  const own = readinessChecks.value.filter((check) => check.tab === name)
  // 没有校验项：客供/作业规范/工程图片的规则恒定存在，缺 check 即已满足；油墨/分色才按“未开始”给灰（dev-20261211-037）。
  if (!own.length)
    return ['customer', 'spec', 'atlas'].includes(name)
      ? { status: 'ok', tip: '内容完整' }
      : { status: 'na', tip: '暂无校验项' }
  const blockers = own.filter((check) => check.severity === 'blocker')
  if (blockers.length)
    return { status: 'missing', tip: `阻断：${blockers.map((check) => check.message).join('；')}` }
  const warnings = own.filter((check) => check.severity === 'warning')
  if (warnings.length)
    return { status: 'warn', tip: `提示：${warnings.map((check) => check.message).join('；')}` }
  const na = own.filter((check) => check.severity === 'na')
  if (na.length === own.length)
    return { status: 'na', tip: na.map((check) => check.message).join('；') }
  return { status: 'ok', tip: '内容完整' }
}
let readinessRequest = 0
async function loadReadiness() {
  const id = productId.value
  const versionId = Number(selectedVersionId.value || 0)
  if (!id) {
    readinessChecks.value = []
    readinessReady.value = false
    return
  }
  // 切换产品/版本先清空旧结论，避免旧颜色闪一下（dev-20261210-026）。
  const token = ++readinessRequest
  readinessChecks.value = []
  readinessReady.value = false
  try {
    const response: any = versionId
      ? await productWorkSpecApi.versionReadiness(versionId)
      : await productWorkSpecApi.precheckSubmit(id)
    if (token !== readinessRequest) return
    if (versionId !== Number(selectedVersionId.value || 0)) return
    if (!versionId && id !== productId.value) return
    readinessChecks.value = Array.isArray(response?.data?.checks) ? response.data.checks : []
    readinessReady.value = true
  } catch {
    if (token === readinessRequest) {
      readinessChecks.value = []
      readinessReady.value = false
    }
  }
}
const attachmentSaving = ref(false)
async function saveAttachmentDraft() {
  if (attachmentSaving.value) return
  attachmentSaving.value = true
  try {
    await draftSession.save()
    ElMessage.success('工程附件草稿已保存')
  } catch (error: any) {
    ElMessage.error(error?.message || '保存失败，请稍后重试')
  } finally {
    attachmentSaving.value = false
  }
}
async function discardAttachmentDraft() {
  try {
    await ElMessageBox.confirm('放弃未保存的附件增删、排序与类型改动？', '放弃改动', {
      type: 'warning',
      confirmButtonText: '放弃',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  draftSession.session.pending.value = []
  await draftSession.load(true)
}
let requestVersion = 0
async function refreshSpecSources() {
  if (!productId.value) return
  const version = ++requestVersion
  const id = productId.value
  try {
    const response = await getFullProduct(id)
    if (version === requestVersion && specVisible.value) {
      detail.value = response.data
      await loadReadiness()
    }
  } catch (e) {
    if (version === requestVersion && specVisible.value)
      ElMessage.error(e instanceof Error ? e.message : '产品资料刷新失败')
  }
}

async function open(id: number, versionId?: number, options?: { readOnly?: boolean }) {
  if (!Number.isFinite(id) || id <= 0) return
  if (
    draftSession.busy.value ||
    drawingBusy.value ||
    workSpecBusy.value ||
    colorCheckBusy.value
  ) {
    ElMessage.warning('请先完成或关闭工程规范、印刷备注、分色检查表、图纸维护窗口')
    return
  }
  specViewOnly.value = options?.readOnly === true
  const version = ++requestVersion
  activeTab.value = 'customer'
  detailView.value = 'snapshot'
  selectedVersionId.value = 0
  latestBasisChanged.value = false
  latestBasisLabels.value = []
  resetVersionSnapshot()
  detail.value = null
  exportVisible.value = false
  specVisible.value = true
  detailLoading.value = true
  try {
    const response = await getFullProduct(id)
    if (version === requestVersion && specVisible.value) {
      detail.value = response.data
      await loadVersionOptions()
      await loadLatestBasis()
      await loadReadiness()
      // 带版本号打开：定位到该发布版本只读（dev-20261011-029）
      if (versionId && version === requestVersion && specVisible.value) {
        selectedVersionId.value = versionId
        activeTab.value = 'spec'
      }
    }
  } catch (e) {
    if (version === requestVersion && specVisible.value)
      ElMessage.error(e instanceof Error ? e.message : '加载作业规范失败')
  } finally {
    if (version === requestVersion) detailLoading.value = false
  }
}

const exportVisible = ref(false)



// ⑤ 产品作业规范：版本切换（只读快照；dev-20261011-027）
const versionOptions = ref<any[]>([])
const selectedVersionId = ref(0)
const versionSnapshot = ref<{
  version: any
  spec: any
  drawings: any[]
  routingItems: any[]
  routingError: string
} | null>(null)
const versionLoading = ref(false)
const versionError = ref('')
const specError = ref('')
let snapshotRequest = 0
// 依据新鲜度（dev-20261205-012）：版本快照引用与「当前在用」版本的对照结果。
const versionBasis = ref<{ changed: boolean; items: any[] } | null>(null)
const latestBasisChanged = ref(false)
const latestBasisLabels = ref<string[]>([])
const basisChanged = computed(
  () => !!versionBasis.value?.changed || (!selectedVersionId.value && latestBasisChanged.value)
)
const changedBasisLabels = computed(() => {
  if (!selectedVersionId.value) return latestBasisLabels.value
  return (versionBasis.value?.items || [])
    .filter((item: any) => item?.changed)
    .map((item: any) => String(item?.label || ''))
    .filter(Boolean)
})
function basisRowClass({ row }: { row: any }) {
  return row?.changed ? 'basis-row-changed' : ''
}

function resetVersionSnapshot() {
  snapshotRequest++
  versionSnapshot.value = null
  versionBasis.value = null
  versionLoading.value = false
  versionError.value = ''
  specError.value = ''
}

/** 最新已发布版本的依据状态：列表接口只返回版本号，依据明细按需读版本 diff。 */
async function loadLatestBasis() {
  const id = productId.value
  if (!id) {
    latestBasisChanged.value = false
    latestBasisLabels.value = []
    return
  }
  try {
    const res: any = await productWorkSpecApi.batchStatus([id])
    const info = (res?.data || [])[0]
    if (id !== productId.value) return
    latestStatusInfo.value = info || {}
    const latestVersionId = Number(info?.latestVersionId || 0)
    if (!latestVersionId) {
      latestBasisChanged.value = false
      latestBasisLabels.value = []
      return
    }
    const diff: any = await productWorkSpecApi.versionDiff(latestVersionId)
    if (id !== productId.value) return
    const basis = diff?.data?.basis
    latestBasisChanged.value = !!basis?.changed
    latestBasisLabels.value = Array.isArray(basis?.items)
      ? basis.items
          .filter((item: any) => item?.changed)
          .map((item: any) => String(item?.label || ''))
          .filter(Boolean)
      : []
  } catch {
    latestBasisChanged.value = false
    latestBasisLabels.value = []
  }
}

/** 某版本的依据对照（只读；失败不阻塞快照展示）。 */
async function loadVersionBasis(versionId: number, request: number) {
  try {
    const res: any = await productWorkSpecApi.versionDiff(versionId)
    if (request !== snapshotRequest) return
    const basis = res?.data?.basis
    versionBasis.value =
      basis && Array.isArray(basis.items) ? { changed: !!basis.changed, items: basis.items } : null
  } catch {
    if (request === snapshotRequest) versionBasis.value = null
  }
}

async function loadVersionOptions() {
  versionOptions.value = []
  selectedVersionId.value = 0
  resetVersionSnapshot()
  if (!productId.value) return
  try {
    const res: any = await productWorkSpecApi.listVersions(productId.value)
    versionOptions.value = res?.data || []
  } catch {
    versionOptions.value = []
  }
}
// Header只发出选择意图；守卫通过前不改变v-if，避免卸载正文局部输入。
function selectVersion(versionId: number) {
  if (versionId === selectedVersionId.value) return
  if (draftSession.busy.value || workSpecBusy.value || colorCheckBusy.value) {
    ElMessage.warning('请先保存或取消正在编辑的内容，并等待上传、保存或定版结束')
    return
  }
  if (draftSession.dirty.value || drawingBusy.value) {
    ElMessage.warning('请先保存或明确取消工程附件草稿改动')
    return
  }
  selectedVersionId.value = versionId
  detailView.value = 'snapshot'
}

async function applyVersionSelection() {
  resetVersionSnapshot()
  if (!selectedVersionId.value) return
  versionLoading.value = true
  const request = snapshotRequest
  const requestedVersionId = selectedVersionId.value
  void loadVersionBasis(requestedVersionId, request)
  try {
    const res: any = await productWorkSpecApi.getVersion(requestedVersionId)
    if (request !== snapshotRequest) return
    if (res?.code !== 200 || !res.data?.version || !Array.isArray(res.data.items)) {
      throw new Error(res?.msg || '版本详情返回不完整')
    }
    const items = res.data.items
    // 新发布版本：统一读完整快照（dev-20261013-011），不再分别请求 SPEC_JSON/路线/图纸。
    const docsetItem = items.find((i: any) => i.resourceType === 'DOCSET_JSON')
    if (docsetItem) {
      let snapshot: any = null
      try {
        snapshot = JSON.parse(docsetItem.snapshotJson || '{}')
      } catch {
        snapshot = null
      }
      if (!snapshot || typeof snapshot !== 'object' || Array.isArray(snapshot))
        throw new Error('该版本完整快照解析失败')
      versionSnapshot.value = {
        version: res.data.version,
        spec: normalizeWorkSpec(snapshot.spec || {}),
        drawings: (snapshot.files || []).map((f: any) => ({
          id: f.attachmentId,
          ref: f.category || '',
          hash: f.sha256 || '',
          fileName: f.fileName || null,
        })),
        routingItems: snapshot.routing?.items || [],
        routingError: '',
      }
      versionLoading.value = false
      return
    }
    const specItem = items.find((i: any) => i.resourceType === 'SPEC_JSON')
    let spec: any = null
    if (specItem?.snapshotJson != null && specItem.snapshotJson !== '') {
      try {
        const parsed = JSON.parse(specItem.snapshotJson)
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed))
          throw new Error('规范正文应为 JSON 对象')
        spec = normalizeWorkSpec(parsed)
      } catch (error) {
        console.error('解析发布版本规范正文失败', { versionId: requestedVersionId, error })
        specError.value = '该版本规范正文解析失败，请重试或联系管理员'
      }
    }
    // 正文已就绪，不等待独立的工艺路线接口；路线失败不影响正文。
    const snapshot = {
      version: res.data.version,
      spec,
      drawings: drawingItems(items),
      routingItems: [] as any[],
      routingError: '',
    }
    versionSnapshot.value = snapshot
    versionLoading.value = false
    const routingItem = items.find((item: any) => item.resourceType === 'ROUTING')
    try {
      const routingId = JSON.parse(routingItem?.snapshotJson || '{}').routingId
      if (routingId) {
        const routing = await productRouteApi.getProductRouteInfo(Number(routingId))
        if (request !== snapshotRequest) return
        versionSnapshot.value!.routingItems = routing.data?.items || []
      }
    } catch (error) {
      if (request !== snapshotRequest) return
      console.error('读取发布版本印刷工序失败', error)
      versionSnapshot.value!.routingError = '该版本的印刷工序读取失败，请重新选择版本重试'
    }
  } catch (e) {
    if (request !== snapshotRequest) return
    console.error('加载发布版本快照失败', { versionId: requestedVersionId, error: e })
    versionError.value = `版本快照加载失败：${e instanceof Error ? e.message : '请重试'}`
  } finally {
    if (request === snapshotRequest) versionLoading.value = false
  }
}

watch(
  selectedVersionId,
  () => {
    void loadReadiness()
    void applyVersionSelection()
  },
  { flush: 'sync' }
)

const atlasPanelRef = ref<any>()
watch(activeTab, (tab) => {
  if (tab === 'atlas') void atlasPanelRef.value?.reload?.()
})

/** 该版本的 DRAWING 条目（工程图 / 样品资料；多条目；dev-20261011-034）。 */
function drawingItems(items: any[]) {
  return items
    .filter((i) => i?.resourceType === 'DRAWING')
    .map((i) => {
      let fileName: string | null = null
      try {
        fileName = JSON.parse(i.snapshotJson || '{}')?.fileName ?? null
      } catch {
        fileName = null
      }
      return { id: i.sourceId, ref: i.operationRef || '', hash: i.contentHash || '', fileName }
    })
}

function openExport() {
  exportVisible.value = true
}

function teardownCompactObserver() {
  compactObserver?.disconnect()
  compactObserver = null
  compactStuck.value = false
}
/** 滚过完整页头后显示紧凑条；用 IntersectionObserver，不做滚动轮询（dev-20261211-038）。 */
function setupCompactObserver() {
  teardownCompactObserver()
  const sentinel = headSentinelRef.value
  const body = specBodyRef.value
  if (!sentinel || !body || typeof IntersectionObserver === 'undefined') return
  const root = body.closest('.el-drawer__body') as HTMLElement | null
  compactObserver = new IntersectionObserver(
    (entries) => {
      compactStuck.value = !entries[0]?.isIntersecting
    },
    { root, threshold: 0 }
  )
  compactObserver.observe(sentinel)
}

/** 提交定版前收口各页签未保存内容；有忙碌/无法保存的项时不打开版本弹窗。 */
async function prepareForFinalize(): Promise<boolean> {
  const states = collectSpecGuardStates()
  const hard = states.filter((state) => state.busy || state.hardBlock)
  if (hard.length) {
    ElMessage.warning(`请先处理：${hard.flatMap((state) => state.reasons).join('；')}`)
    return false
  }
  if (!states.length) return true
  try {
    await ElMessageBox.confirm(
      `以下内容有未保存修改：\n${states.flatMap((state) => state.reasons).join('；')}`,
      '提交前保存',
      {
        distinguishCancelAndClose: true,
        confirmButtonText: '保存并提交',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
  } catch {
    return false
  }
  for (const state of states) {
    if (!state.saveIfDirty) {
      ElMessage.warning(`请先处理：${state.reasons.join('；')}`)
      return false
    }
    if (!(await state.saveIfDirty())) return false
  }
  return true
}

async function requestFinalize() {
  if (submitDisabled.value || !showSubmit.value) return
  if (!(await prepareForFinalize())) return
  emit('finalize', { productId: productId.value, productCode: productCode.value })
}

/** 父页打开版本维护弹窗前关闭抽屉，避免两个草稿会话同时写同一份规范。 */
function closeForFinalize() {
  specVisible.value = false
}

onBeforeUnmount(() => {
  requestVersion++
  resetVersionSnapshot()
  teardownCompactObserver()
})
defineExpose({ open, closeForFinalize })
</script>

<style scoped>
.spec-tabs {
  margin-top: 10px;
}
/* 详情视图切换：快照 / 预览（dev-20261210-003） */
.detail-switch {
  margin-top: 8px;
}
.spec-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.spec-tab-dot {
  display: inline-block;
  width: 5px;
  height: 5px;
  border: 2px solid var(--el-color-danger);
  border-radius: 50%;
  background: transparent;
}
.basis-table {
  margin-bottom: 10px;
}
.basis-table :deep(.el-table__row.basis-row-changed) {
  color: var(--el-color-danger);
}
.tab-tip {
  margin-bottom: 10px;
}
.sample-section-title {
  margin: 16px 0 10px;
  font-size: 14px;
  color: var(--el-text-color-primary);
}
.sec-note {
  color: #909399;
  font-size: 12px;
  margin: 6px 0 2px;
}
.draft-bar {
  margin: 8px 0;
}
.spec-tab-status {
  display: inline-block;
  width: 7px;
  height: 7px;
  margin-left: 4px;
  border-radius: 50%;
  vertical-align: middle;
  background: var(--el-color-info);
}
.spec-tab-status.is-ok {
  background: var(--el-color-success);
}
.spec-tab-status.is-missing {
  background: var(--el-color-danger);
}
.spec-tab-status.is-warn {
  background: var(--el-color-warning);
}
.spec-tab-status.is-na {
  background: var(--el-color-info);
}
.na-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 6px 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
/* 紧凑吸顶条（dev-20261211-038）：slot 高度 0，不占正文布局；滚过完整页头后覆盖显示。 */
.spec-head-sentinel {
  height: 1px;
}
.spec-compact-slot {
  position: sticky;
  top: 0;
  z-index: 20;
  height: 0;
}
.spec-compact-bar {
  position: absolute;
  top: 0;
  right: -20px;
  left: -20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  height: 48px;
  padding: 0 20px;
  background: #fff;
  border-bottom: 1px solid var(--el-border-color-light);
  box-shadow: 0 2px 8px rgb(0 0 0 / 6%);
}
.spec-compact-main {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.spec-compact-code {
  font-weight: 600;
  white-space: nowrap;
}
.spec-compact-name {
  overflow: hidden;
  font-size: 13px;
  color: var(--el-text-color-regular);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.spec-compact-blockers {
  font-size: 12px;
  color: var(--el-color-danger);
  white-space: nowrap;
}
.spec-compact-actions {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 8px;
}
.spec-body.is-compact :deep(.color-bar) {
  top: 49px;
}
</style>
