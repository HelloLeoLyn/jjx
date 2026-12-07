<template>
  <!-- 作业规范详情 -->
  <el-drawer
    v-model="specVisible"
    :title="`产品作业规范 - ${detail?.product?.productCode || ''}`"
    size="82%"
    destroy-on-close
    append-to-body
    :before-close="closeSpec"
  >
    <div v-loading="detailLoading" class="spec-body">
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

      <ProductSpecHeader
        :meta="specMeta"
        :version-id="selectedVersionId"
        @update:version-id="selectVersion"
        :detail="detail"
        :product-id="productId"
        :versions="versionOptions"
        :loading="detailLoading"
        @preview="openExport"
      />

      <ProductWorkSpecVersionPanel
        ref="versionPanelRef"
        v-if="!selectedVersionId && productId"
        :key="productId"
        :product-id="productId"
        :blocked="workSpecBusy || colorCheckBusy || specViewOnly"
        @updated="versionSaved"
        @busy="versionBusy = $event"
        @locate-issue="locateWorkSpecIssue"
      />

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
              <el-alert
                type="info"
                :closable="false"
                class="tab-tip"
                title="客供资料在产品资料统一维护；这里只读展示，上传与删除请回产品资料入口。"
              >
                <el-button link type="primary" @click="goProductDoc">去产品资料维护</el-button>
              </el-alert>
              <CustomerDocPanel :product-id="productId" :product-code="productCode" readonly />
            </template>
          </template>

          <!-- ② 样品：需求单与实物/确认资料统一入口 -->
          <template v-else-if="tab.name === 'sample'">
            <h3 class="sample-section-title">样品需求单</h3>
            <el-table :data="sampleOrders" v-loading="sampleLoading" border size="small">
              <el-table-column
                label="样品单号"
                prop="orderNo"
                min-width="150"
                show-overflow-tooltip
              />
              <el-table-column label="轮次" width="70">
                <template #default="{ row }">{{ row.sampleRound ?? '-' }}</template>
              </el-table-column>
              <el-table-column label="状态" width="120">
                <template #default="{ row }">
                  <el-tag size="small" v-bind="SampleOrderStatus.getTagProps(row.sampleStatus)">{{
                    SampleOrderStatus.getLabel(row.sampleStatus)
                  }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="打样数量" width="90">
                <template #default="{ row }">{{ row.sampleQty ?? '-' }}</template>
              </el-table-column>
              <el-table-column label="送样" min-width="170">
                <template #default="{ row }">
                  <span v-if="row.sampleSendDate || row.sampleTrackingNo"
                    >{{ row.sampleSendDate || '-'
                    }}<span v-if="row.sampleTrackingNo"> · {{ row.sampleTrackingNo }}</span></span
                  >
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <el-table-column label="客户确认" min-width="170">
                <template #default="{ row }">
                  <span v-if="row.sampleConfirmDate || row.sampleClientName"
                    >{{ row.sampleConfirmDate || '-'
                    }}<span v-if="row.sampleClientName"> · {{ row.sampleClientName }}</span></span
                  >
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="120" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" @click="printSampleRequisition(row)"
                    >打印 QR-065</el-button
                  >
                </template>
              </el-table-column>
              <template #empty
                ><el-empty description="该产品暂无样品需求单" :image-size="60"
              /></template>
            </el-table>
            <h3 class="sample-section-title">样品资料</h3>
            <el-alert
              type="info"
              :closable="false"
              class="tab-tip"
              title="样品实物照片 + 客户确认样品在产品资料统一维护；这里只读展示，上传与删除请回产品资料入口。"
            >
              <el-button link type="primary" @click="goProductDoc">去产品资料维护</el-button>
            </el-alert>
            <ProductDocPanel
              v-if="productId"
              :product-id="productId"
              title="样品资料"
              readonly
              view-perm="product:view"
              edit-perm="engineering:spec:edit"
            />
          </template>

          <!-- ④ 领料单（只读执行记录） -->
          <template v-else-if="tab.name === 'pick-order'">
            <el-alert
              type="info"
              :closable="false"
              class="tab-tip"
              title="只读执行记录：打样领料（来源样品单）与生产领料（来源工单）；不纳入发布版本。"
            />
            <el-table :data="pickRecords" v-loading="pickLoading" border size="small">
              <el-table-column
                label="出库单号"
                prop="outboundNo"
                min-width="150"
                show-overflow-tooltip
              />
              <el-table-column label="类型" width="110">
                <template #default="{ row }">
                  <el-tag size="small" v-bind="OutboundTypeEnum.getTagProps(row.outboundType)">{{
                    OutboundTypeEnum.getLabel(row.outboundType)
                  }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column
                label="来源单号"
                prop="sourceNo"
                min-width="150"
                show-overflow-tooltip
              />
              <el-table-column label="出库日期" prop="outboundDate" width="120" />
              <el-table-column label="数量" prop="totalQuantity" width="90" />
              <el-table-column label="状态" width="110">
                <template #default="{ row }">
                  <el-tag
                    size="small"
                    v-bind="OutboundOrderStatusEnum.getTagProps(row.orderStatus)"
                    >{{ OutboundOrderStatusEnum.getLabel(row.orderStatus) }}</el-tag
                  >
                </template>
              </el-table-column>
              <template #empty
                ><el-empty description="该产品暂无领料记录" :image-size="60"
              /></template>
            </el-table>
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
              v-if="!selectedVersionId && productCode"
              :key="`${productId}-atlas`"
              :fixed-product-id="productId"
              :view-only="true"
              @busy="drawingBusy = $event"
            />
            <el-button v-if="!selectedVersionId && productId" link type="primary" @click="goImages">
              去工程图片维护
            </el-button>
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
import { ref, computed, watch, onBeforeUnmount, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getFullProduct } from '@/api/product'
import ProductDocPanel from '@/components/product/ProductDocPanel.vue'
import ProductSpecHeader from '@/components/product/ProductSpecHeader.vue'
import CustomerDocPanel from '@/components/product/customer-doc/CustomerDocPanel.vue'
import EngineeringImages from '@/views/engineering/images/index.vue'
import ProductSpecPreview from '@/views/engineering/product-spec/components/ProductSpecPreview.vue'
import ProductWorkSpecPanel from '@/views/engineering/product-spec/components/ProductWorkSpecPanel.vue'
import ProductWorkSpecVersionPanel from '@/views/engineering/product-spec/components/ProductWorkSpecVersionPanel.vue'
import type { WorkSpecIssueTarget } from '@/views/engineering/product-spec/components/workSpecIssues'
import { useWorkSpecAttachmentSession } from '@/views/engineering/product-spec/components/useWorkSpecAttachmentSession'
import ProductPrintSpecPanel from '@/views/engineering/product-spec/components/ProductPrintSpecPanel.vue'
import ProductColorCheckPanel from '@/views/engineering/product-spec/components/ProductColorCheckPanel.vue'
import ProductInkBatchPanel from '@/views/engineering/product-spec/components/ProductInkBatchPanel.vue'
import { PRODUCT_SPEC_TABS } from '@/components/product/productSpecTabs'
import type { ProductFullVO } from '@/types/product'
import { sampleOrderApi } from '@/api/sales/sampleOrder'
import { outboundApi } from '@/api/inventory/outbound'
import { SampleOrderStatus } from '@/enums/sales'
import { OutboundTypeEnum, OutboundOrderStatusEnum } from '@/enums/inventory'
import type { SampleOrder } from '@/types/sales/sampleOrder'
import type { ProductPickRow } from '@/types/inventory/outbound'
import { productWorkSpecApi, normalizeWorkSpec, embossFields } from '@/api/product/workSpec'
import { WorkSpecDraftState, WorkSpecVersionStatus } from '@/enums/product/workSpec'
import { productRouteApi } from '@/api/product/routing'
import { useUserStore } from '@/store/modules/user'
import { useRouter } from 'vue-router'
const user = useUserStore()
const router = useRouter()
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
  return {
    state: WorkSpecDraftState.getLabel(state),
    stateType: (WorkSpecDraftState.getTagProps(state).type || 'info') as
      | 'success'
      | 'primary'
      | 'info'
      | 'warning'
      | 'danger',
    owner: info.preparedByName || '未指定',
    finalizedBy: published[0]?.publishedBy || '-',
    finalizedAt: published[0]?.publishedAt || '-',
    basis,
    basisChanged: latestBasisChanged.value,
    basisLabels: latestBasisLabels.value,
  }
})
/** 产品资料在产品列表维护。 */
function goProductDoc() {
  router.push({ path: '/product/list', query: { productCode: productCode.value } })
}
function goImages() {
  router.push({ path: '/engineering/images', query: { productId: String(productId.value) } })
}

function dieText(spec: any): string {
  const values = Object.values(spec?.dieLocation || {}).filter(Boolean)
  return values.length ? values.join('；') : spec?.dieLocationText || '-'
}
const specVisible = ref(false)
// 子面板守卫（dev-20261021-025）：切换/关闭时按需查询未保存来源
const versionPanelRef = ref<any>()
const workSpecPanelRef = ref<any>()
const colorCheckPanelRef = ref<any>()
/** 列表「作业规范」以只读查看打开；只有「制定规范/继续制定」进入可编辑态（dev-20261020-018）。 */
const specViewOnly = ref(false)
const versionBusy = ref(false)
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
    ['版本', versionPanelRef.value],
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
async function closeSpec(done: () => void) {
  if (!(await confirmSpecLeave())) return
  requestVersion++
  resetVersionSnapshot()
  exportVisible.value = false
  done()
}
async function beforeSpecTabLeave() {
  return await confirmSpecLeave()
}
const detailLoading = ref(false)
const detail = ref<ProductFullVO | null>(null)
const activeTab = ref('customer')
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
    if (version === requestVersion && specVisible.value) detail.value = response.data
  } catch (e) {
    if (version === requestVersion && specVisible.value)
      ElMessage.error(e instanceof Error ? e.message : '产品资料刷新失败')
  }
}

async function open(id: number, versionId?: number, options?: { readOnly?: boolean }) {
  if (!Number.isFinite(id) || id <= 0) return
  if (
    versionBusy.value ||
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
  selectedVersionId.value = 0
  latestBasisChanged.value = false
  latestBasisLabels.value = []
  resetVersionSnapshot()
  sampleOrders.value = []
  pickRecords.value = []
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

// ② 样品需求单 / ④ 领料单：只读执行记录（dev-20261011-026）
const sampleOrders = ref<SampleOrder[]>([])
const sampleLoading = ref(false)
const pickRecords = ref<ProductPickRow[]>([])
const pickLoading = ref(false)

async function loadSampleOrders() {
  if (!productId.value) {
    sampleOrders.value = []
    return
  }
  sampleLoading.value = true
  try {
    const response: any = await sampleOrderApi.list({ productId: productId.value })
    sampleOrders.value = response?.data || []
  } catch (e) {
    sampleOrders.value = []
    ElMessage.error(e instanceof Error ? e.message : '样品需求单加载失败')
  } finally {
    sampleLoading.value = false
  }
}

async function loadPickRecords() {
  if (!productId.value) {
    pickRecords.value = []
    return
  }
  pickLoading.value = true
  try {
    const response: any = await outboundApi.listPickByProduct(productId.value)
    pickRecords.value = response?.data || []
  } catch (e) {
    pickRecords.value = []
    ElMessage.error(e instanceof Error ? e.message : '领料记录加载失败')
  } finally {
    pickLoading.value = false
  }
}

function printSampleRequisition(row: SampleOrder) {
  window.open(
    `/print/sample-order/${row.orderId}?layout=requisition`,
    '_blank',
    'noopener,noreferrer'
  )
}

watch(activeTab, (tab) => {
  if (tab === 'sample') void loadSampleOrders()
  else if (tab === 'pick-order') void loadPickRecords()
})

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

/** 列表最新已发布版本的依据状态（工作态红条与页签红点用）。 */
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
    latestBasisChanged.value = !!info?.basisChanged
    latestBasisLabels.value = Array.isArray(info?.basisLabels) ? info.basisLabels : []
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
async function versionSaved() {
  await refreshSpecSources()
  await loadVersionOptions()
  await loadLatestBasis()
}

// Header只发出选择意图；守卫通过前不改变v-if，避免卸载正文局部输入。
function selectVersion(versionId: number) {
  if (versionId === selectedVersionId.value) return
  if (versionBusy.value || draftSession.busy.value || workSpecBusy.value || colorCheckBusy.value) {
    ElMessage.warning('请先保存或取消正在编辑的内容，并等待上传、保存或定版结束')
    return
  }
  if (draftSession.dirty.value || drawingBusy.value) {
    ElMessage.warning('请先保存或明确取消工程附件草稿改动')
    return
  }
  selectedVersionId.value = versionId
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
    void applyVersionSelection()
  },
  { flush: 'sync' }
)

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

onBeforeUnmount(() => {
  requestVersion++
  resetVersionSnapshot()
})
defineExpose({ open })
</script>

<style scoped>
.spec-tabs {
  margin-top: 10px;
}
.spec-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.spec-tab-dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--el-color-danger);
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
</style>
