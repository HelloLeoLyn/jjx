<template>
  <div class="app-container film-center-page">
    <div class="ledger-layout">
      <el-card shadow="never" class="product-card" v-loading="productsLoading">
        <template #header>
          <div class="card-title">
            产品 <span class="muted">共 {{ productTotal }} 个</span>
            <span class="card-title-actions">
              <el-button link type="primary" size="small" @click="refreshStyles">刷新</el-button>
              <el-button link type="primary" size="small" @click="openCreate()">+ 新建菲林规范</el-button>
            </span>
          </div>
        </template>
        <div class="product-search">
          <el-input
            v-model="productKeyword"
            clearable
            placeholder="机种号 / 产品名称"
            @keyup.enter="searchProducts"
            @clear="searchProducts"
          >
            <template #append>
              <el-button :loading="productsLoading" @click="searchProducts">搜索</el-button>
            </template>
          </el-input>
        </div>
        <div class="product-list">
          <div
            v-for="item in products"
            :key="item.productId"
            class="product-item"
            :class="{ 'is-active': item.productId === selectedProductId }"
            @click="selectProduct(item.productId)"
          >
            <div class="product-code">{{ item.productCode }}</div>
            <div v-if="item.productName && item.productName !== item.productCode" class="product-name">
              {{ item.productName }}
            </div>
            <div class="product-meta">
              <template v-if="ledger && ledger.product.productId === item.productId">
                {{ ledger.hasArchive ? `菲林 ${ledger.filmNo || '—'} · ${ledger.summary.styleCount} 个色版行` : '未建档' }}
              </template>
              <template v-else>点击查看</template>
            </div>
          </div>
        </div>
        <el-empty
          v-if="!productsLoading && !products.length"
          :description="productKeyword.trim() ? '没有符合条件的产品' : '没有可展示的产品'"
          :image-size="70"
        />
        <div v-if="productTotal > 0" class="product-pagination">
          <el-pagination
            size="small"
            layout="prev, pager, next"
            :current-page="productPage"
            :page-size="productPageSize"
            :total="productTotal"
            @current-change="onProductPageChange"
          />
        </div>
        <p class="card-hint">产品与菲林规范主档来自后端；没有菲林规范的产品会显示空态，可直接新建菲林规范。</p>
      </el-card>

      <div v-if="selectedProductId" class="ledger-main" v-loading="ledgerLoading">
        <el-card v-if="ledger && !ledger.hasArchive && !styles.length" shadow="never" class="style-ledger-card">
          <el-empty description="该产品还没有菲林规范">
            <el-button type="primary" @click="openCreate(selectedProductId || undefined)">新建菲林规范</el-button>
          </el-empty>
        </el-card>

        <el-card v-else-if="ledger" shadow="never" class="style-ledger-card">
          <template #header>
            <div class="film-ledger-header">
              <div class="film-summary" :aria-label="mainTitle">
                <div class="film-summary-identity">
                  <strong>{{ ledger.product.productCode || ledger.product.productName || '—' }}</strong>
                  <span>菲林 {{ ledger.filmNo || '未建档' }}</span>
                  <span class="muted">共 {{ mainRowCount }} 行</span>
                </div>
                <div class="film-summary-version">
                  <template v-if="ledger.hasArchive && selectedVersionOption">
                    <el-tag size="small" :type="versionStatusEnum.getTagProps(selectedVersionStatus).type">
                      V{{ selectedVersionOption.versionNo }} · {{ versionStatusEnum.getLabel(selectedVersionStatus) }}
                    </el-tag>
                    <span v-if="!selectedVersionIsCurrent" class="muted">{{ selectedVersionOption.isDraft ? '草稿（只读）' : '历史只读' }}</span>
                    <span class="muted">{{ selectedVersionTimeText }}</span>
                    <span v-if="selectedVersionPublisher" class="muted">发布人 {{ selectedVersionPublisher }}</span>
                  </template>
                  <span v-else class="muted">{{ ledger.hasArchive ? '尚未发布' : '未建档' }}</span>
                  <FilmDesignPreviewButton
                    v-if="ledger.hasArchive"
                    :file-id="selectedVersionDesignId"
                    :context-key="designContextKey"
                    :title="designPreviewTitle"
                    :pending="designPending"
                    :unavailable="designUnavailable"
                  />
                  <el-tooltip
                    placement="top"
                    content="未入版本=尚无指针的草稿色版行；可用底片=状态可用的实体片，可用网版=状态已放行的网版；底片/网版数量为当前实时可用资源。"
                  >
                    <span class="table-help">说明</span>
                  </el-tooltip>
                </div>
              </div>
              <span class="card-title-actions">
                <el-button
                  v-if="canPublishDraft"
                  size="small"
                  type="primary"
                  :loading="headerPublishing"
                  @click="openPublishConfirm"
                >定版发布</el-button>
                <el-select
                  v-if="ledger.hasArchive"
                  v-model="selectedVersionId"
                  size="small"
                  class="version-select"
                  :loading="versionListLoading"
                  :disabled="versionListLoading"
                  :placeholder="versionListLoading ? '版本加载中' : '菲林版本'"
                  aria-label="菲林版本"
                  @change="onVersionChange"
                >
                  <el-option
                    v-for="option in versionOptions"
                    :key="option.versionId"
                    :label="option.label"
                    :value="option.versionId"
                  />
                </el-select>
                <el-button
                  v-if="ledger.hasArchive && !selectedVersionIsHistory"
                  size="small"
                  type="primary"
                  @click="openEditSpec"
                >编辑菲林规范</el-button>
                <el-button v-else-if="!ledger.hasArchive" size="small" type="primary" @click="openCreate(selectedProductId || undefined)">新建菲林规范</el-button>
                <el-button size="small" @click="refreshStyles">刷新</el-button>
                <el-button v-if="ledger.hasArchive" size="small" type="success" @click="openPrintSpec">查看印刷规范</el-button>
              </span>
            </div>
          </template>
          <el-alert
            v-if="!ledger.hasArchive"
            class="draft-orphan-alert"
            type="warning"
            :closable="false"
            show-icon
            title="该产品还没有菲林规范，以下草稿色版行尚未入版本；请先新建菲林规范档案，再编辑菲林规范并入版本。"
          />
          <el-alert
            v-if="versionListError"
            class="version-load-alert"
            type="error"
            :closable="false"
            show-icon
            :title="versionListError"
            description="版本选择器未加载，页面不会自动切换版本；请刷新重试。"
          />
          <template v-if="selectedVersionIsCurrent">
            <el-table
              :data="styles"
              border
              stripe
              size="small"
              row-key="styleId"
              class="style-ledger-table"
              @row-click="openStyleDetail"
            >
              <el-table-column label="缩略图" width="72" align="center">
                <template #default="{ row }">
                  <el-image
                    v-if="imageUrl(row)"
                    :src="imageUrl(row)"
                    :preview-src-list="[imageUrl(row)]"
                    preview-teleported
                    fit="cover"
                    class="thumb"
                  />
                  <span v-else class="muted">无</span>
                </template>
              </el-table-column>
              <el-table-column prop="styleNo" label="色版号" width="150" />
              <el-table-column label="名称" min-width="110">
                <template #default="{ row }">{{ row.name || '—' }}</template>
              </el-table-column>
              <el-table-column label="色号" width="100">
                <template #default="{ row }">{{ row.colorNo || '—' }}</template>
              </el-table-column>
              <el-table-column label="印法 / 要求" min-width="140">
                <template #default="{ row }">{{ printDescription(row) }}</template>
              </el-table-column>
              <el-table-column label="色版备注" width="100">
                <template #default="{ row }">{{ row.finish || '—' }}</template>
              </el-table-column>
              <el-table-column label="目数" width="76" align="center">
                <template #default="{ row }">{{ row.mesh ? `${row.mesh} 目` : '—' }}</template>
              </el-table-column>
              <el-table-column label="状态" width="90" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="styleStateEnum.getTagProps(row.status).type">
                    {{ styleStateEnum.getLabel(row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="当前可用底片" width="110" align="center">
                <template #default="{ row }">{{ row.availableCopyCount }}</template>
              </el-table-column>
              <el-table-column label="当前可用网版" width="110" align="center">
                <template #default="{ row }">{{ row.availablePlateCount }}</template>
              </el-table-column>
              <el-table-column label="操作" width="180" fixed="right">
                <template #default="{ row }">
                  <el-button v-if="isSelectableStyle(row)" link type="warning" @click.stop="openDisableImpact(row)">停用</el-button>
                  <el-button v-if="isDisabledStyle(row)" link type="primary" @click.stop="openActivate(row)">启用</el-button>
                  <el-button v-if="!isVoidStyle(row)" link type="danger" @click.stop="openVoidStyle(row)">作废</el-button>
                  <el-button link @click.stop="openDetail(row)">详情</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-if="!styles.length" description="该产品菲林规范还没有已发布的色版行" :image-size="70" />
          </template>
          <div v-else class="version-readonly" v-loading="versionDetailLoading">
            <el-alert
              v-if="versionDetailError"
              type="error"
              :closable="false"
              show-icon
              :title="versionDetailError"
            />
            <FilmVersionDetail
              v-else-if="versionDetail"
              :detail="versionDetail"
              :previous="versionPrevious"
              :compare-state="versionCompareState"
              :show-meta="false"
              :show-design="false"
            />
            <el-empty
              v-else-if="!versionDetailLoading"
              description="版本内容未加载"
              :image-size="70"
            />
          </div>
        </el-card>

        <el-card v-else shadow="never" class="style-ledger-card">
          <el-empty description="台账加载失败，请刷新重试" />
        </el-card>
      </div>

      <el-card v-else shadow="never" class="ledger-main">
        <el-empty description="先从左侧选择一个产品" />
      </el-card>
    </div>

    <FilmStyleDetailDrawer
      v-if="drawerStyle && drawerProduct"
      v-model="drawerVisible"
      :style-row="drawerStyle"
      :product="drawerProduct"
      :latest-version-no="drawerLatestVersionNo"
    />

    <AppDialog
      v-model="statusVisible"
      :title="statusTitle"
      width="min(560px, 94vw)"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close
    >
      <template v-if="statusTarget">
        <el-alert
          v-if="statusAction === styleActionEnum.VOID.value"
          type="warning"
          :closable="false"
          show-icon
          title="作废不可逆：作废后不能启用、不能编辑，记录与历史位置保留。"
          class="status-alert"
        />
        <p v-else class="table-note">启用后该色版行重新可用于新建路线与出片；历史记录不变。</p>
        <el-descriptions :column="2" border size="small" class="status-target">
          <el-descriptions-item label="色版号">{{ statusTarget.styleNo }}</el-descriptions-item>
          <el-descriptions-item label="名称">{{ statusTarget.name || '—' }}</el-descriptions-item>
        </el-descriptions>
        <el-form label-width="90px" class="status-form">
          <el-form-item
            :label="statusAction === styleActionEnum.ACTIVATE.value ? '启用原因' : '作废原因'"
            :required="statusAction === styleActionEnum.VOID.value"
          >
            <el-input
              v-model="statusReason"
              type="textarea"
              :rows="3"
              maxlength="300"
              show-word-limit
              :placeholder="statusAction === styleActionEnum.VOID.value ? '必填：写清楚为什么作废，作废后不可启用' : '可选：写清启用原因'"
            />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button :disabled="statusSaving" @click="statusVisible = false">取消</el-button>
        <el-button
          :type="statusAction === styleActionEnum.VOID.value ? 'danger' : 'primary'"
          :loading="statusSaving"
          @click="submitStyleStatus"
        >
          {{ statusConfirmLabel }}
        </el-button>
      </template>
    </AppDialog>

    <StyleDisableImpactDialog
      v-if="disableStyleId"
      v-model="disableVisible"
      :style-id="disableStyleId"
      @applied="onDisableApplied"
    />

    <FilmSpecEditorDialog
      v-model="createVisible"
      mode="create"
      :film-name="form.filmName"
      :design-image="form.designImage"
      :rows="form.rows"
      :product-code="form.productCode"
      :candidates="candidates"
      :candidates-loading="candidatesLoading"
      :archived-product="selectedArchivedProduct"
      :disabled="saving || !!selectedArchivedProduct"
      v-model:pickVisible="pickVisible"
      v-model:batchVisible="batchVisible"
      :cropVisible="cropVisible"
      :batch-images="batchImages"
      :selected-style-ids="pickedStyleIds"
      :picker-product-id="createPickerProductId"
      :crop-row-key="cropRowKey"
      :crop-row-label="cropRowLabel"
      @update:filmName="form.filmName = $event"
      @update:designImage="form.designImage = $event"
      @update:productCode="form.productCode = $event"
      @product-change="onProductChange"
      @add="addStyleRow"
      @copy="copyRow"
      @remove="removeStyleRow"
      @remove-image="removeStyleImage"
      @crop="openCrop"
      @color-change="loadInkHistory"
      @pick="pickStyles"
      @apply-batch="applyBatchImages"
      @update:cropVisible="onCropVisibility"
      @crop-confirm="applyCrop"
    >
      <template #note>
        建档后真实生成菲林规范档案、主档与首版 V1（PUBLISHED），所有色版行的生效指针都指向 V1；
        设计图与色版图案随单上传，任一步失败整单回滚。
      </template>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!!selectedArchivedProduct" @click="submitCreate">建档并发布 V1</el-button>
      </template>
    </FilmSpecEditorDialog>

    <FilmSpecEditorDialog
      v-model="editVisible"
      mode="edit"
      :film-name="editForm.filmName"
      :design-image="editForm.designImage"
      :rows="editForm.rows"
      :disabled="editSaving"
      v-model:pickVisible="pickVisible"
      v-model:batchVisible="batchVisible"
      :cropVisible="cropVisible"
      :batch-images="batchImages"
      :selected-style-ids="editSelectedStyleIds"
      :picker-product-id="selectedProductId"
      :crop-row-key="cropRowKey"
      :crop-row-label="cropRowLabel"
      @update:filmName="editForm.filmName = $event"
      @update:designImage="onEditDesign"
      @add="addEditRow"
      @copy="copyEditRow"
      @remove="removeEditRow"
      @remove-image="removeEditImage"
      @crop="openCrop"
      @color-change="loadInkHistory"
      @pick="pickStyles"
      @apply-batch="applyBatchImages"
      @update:cropVisible="onCropVisibility"
      @crop-confirm="applyCrop"
    >
      <template #note>
        所有修改只写入菲林规范草稿：连续加行/改行版本号不变；点「定版发布」版本号才 +1，
        且只更新内容变化行的生效指针；放弃草稿后回到最新发布版。
      </template>
      <template #footer>
        <el-button :disabled="editSaving" @click="editVisible = false">取消</el-button>
        <el-button v-if="hasDraft" :disabled="editSaving" @click="discardDraft">放弃草稿</el-button>
        <el-button :loading="editSaving" @click="saveDraft">保存草稿</el-button>
        <el-button type="primary" :loading="editSaving" @click="publishDraft">定版发布</el-button>
      </template>
    </FilmSpecEditorDialog>

  </div>
</template>

<script setup lang="ts">
import { printDescription } from '@/utils/printRequirements'
import { parseTime } from '@/utils/format'
import '../components/filmFormControls.css'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import FilmSpecEditorDialog from '../components/FilmSpecEditorDialog.vue'
import FilmVersionDetail from '../components/FilmVersionDetail.vue'
import FilmDesignPreviewButton from '../components/FilmDesignPreviewButton.vue'
import FilmStyleDetailDrawer from '../components/FilmStyleDetailDrawer.vue'
import type { FilmVersionDetailData, FilmVersionPrevious } from '../components/filmVersionDiff'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import StyleDisableImpactDialog from '@/components/printing/StyleDisableImpactDialog.vue'
import { listProductPage } from '@/api/product'
import { filmModelApi, filmVersionApi, loadStyleImage } from '@/api/product/film'
import type { FilmStyleLibraryRow } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'
import { FilmVersionStatusEnum as versionStatusEnum, StyleStatusEnum as styleStateEnum } from '@/enums/product/film'
import { hasPermi } from '@/directives'
import { FilmCenterStyleActionEnum as styleActionEnum } from '../enums'
import { applyFilmBatchImages, filmCenterStore } from '../mock'
import type { FilmBatchApplied, FilmBatchImage, FilmDraftStyle } from '../mock'
import type { FilmCropResult } from '../components/filmImageCrop'
import { useFilmCenterNav } from '../nav'
import {
  ARCHIVED_PRODUCT_MESSAGE,
  activeFilmStyleRows,
  copyFilmStyleRow,
  filmCoPlatePayload,
  filmStylePayload,
  filmStyleRowFromLibrary,
  newFilmStyleRow,
  validateFilmStyleRows,
} from '../components/filmSpecEditor'
import type { FilmEditStyleRow, FilmSpecProductCandidate, FilmStyleEditorRow } from '../components/filmSpecEditor'

interface ProductLite { productId: number; productCode: string; productName: string }
interface LedgerStyle {
  styleId: number
  styleNo: string
  name?: string | null
  colorNo?: string | null
  inkNo?: string | null
  printSide?: string | null
  printOptions?: string | null
  finish?: string | null
  mesh?: number | null
  status: string
  imageFileId?: number | null
  effectiveVersionId?: number | null
  effectiveVersionNo?: number | null
  availableCopyCount: number
  availablePlateCount: number
}
interface Ledger {
  product: ProductLite
  hasArchive: boolean
  filmNo?: string | null
  master: any
  currentVersion: any
  draftVersion?: any
  styles: LedgerStyle[]
  summary: { styleCount: number; availableCopyCount: number; availablePlateCount: number }
}
interface VersionOption {
  versionId: number
  versionNo: number
  status: string
  label: string
  isCurrent: boolean
  isDraft: boolean
  publishedBy?: string | null
  publishedTime?: string | null
  updateTime?: string | null
  revision?: number | null
}
interface PublishSummary {
  added?: string[]
  changed?: string[]
  removed?: string[]
  skippedVoid?: string[]
}
interface PublishCheck {
  draftVersionId?: number | null
  draftVersionNo?: number | null
  revision?: number | null
  publishable?: boolean
  blockers?: string[]
  summary?: PublishSummary
}

const { go } = useFilmCenterNav()
const products = ref<ProductLite[]>([])
const productsLoading = ref(false)
const productKeyword = ref('')
const productPage = ref(1)
const productPageSize = 10
const productTotal = ref(0)
const selectedProductId = ref<number | null>(null)
const ledger = ref<Ledger | null>(null)
const ledgerLoading = ref(false)
let productSeq = 0
let ledgerSeq = 0

const styles = computed(() => ledger.value?.styles ?? [])
const hasDraft = computed(() => Boolean(ledger.value?.draftVersion))
const versionOptions = ref<VersionOption[]>([])
const selectedVersionId = ref<number | null>(null)
const versionListLoading = ref(false)
const versionListError = ref('')
const versionDetail = ref<FilmVersionDetailData | null>(null)
const versionPrevious = ref<FilmVersionPrevious | null>(null)
const versionCompareState = ref<'first' | 'ready' | 'unavailable'>('first')
const versionDetailLoading = ref(false)
const versionDetailError = ref('')
const publishCheck = ref<PublishCheck | null>(null)
const headerPublishing = ref(false)
let versionListSeq = 0
let versionDetailSeq = 0
let publishCheckSeq = 0

const selectedVersionOption = computed(
  () => versionOptions.value.find((option) => option.versionId === selectedVersionId.value) || null,
)
const selectedVersionIsCurrent = computed(
  () => !selectedVersionOption.value || selectedVersionOption.value.isCurrent,
)
const selectedVersionIsHistory = computed(
  () => Boolean(selectedVersionOption.value && !selectedVersionOption.value.isCurrent && !selectedVersionOption.value.isDraft),
)
const mainTitle = computed(() => {
  if (!ledger.value?.hasArchive) return '菲林规范草稿色版明细'
  if (selectedVersionIsHistory.value) return `菲林规范 V${selectedVersionOption.value?.versionNo}（历史只读）`
  if (selectedVersionOption.value?.isDraft) return '菲林规范草稿（只读）'
  return '菲林规范色版明细'
})
const mainRowCount = computed(() => (
  selectedVersionIsCurrent.value
    ? styles.value.length
    : (versionDetail.value?.styles.length ?? 0)
))
const selectedVersionTimeText = computed(() => {
  const option = selectedVersionOption.value
  if (!option) return '—'
  const raw = option.isDraft ? option.updateTime : option.publishedTime
  const time = raw && !Number.isNaN(new Date(raw).getTime()) ? parseTime(raw) : ''
  if (option.isDraft) return time ? `未发布 · 最近保存 ${time}` : '未发布'
  return time ? `发布时间 ${time}` : '—'
})
const canPublishDraft = computed(
  () => hasDraft.value && Boolean(publishCheck.value?.publishable) && hasPermi('engineering:film:edit'),
)
const matchingVersionDetail = computed(() => (
  versionDetail.value?.versionId === selectedVersionId.value ? versionDetail.value : null
))
const selectedVersionStatus = computed(() => (
  !selectedVersionIsCurrent.value && matchingVersionDetail.value
    ? matchingVersionDetail.value.status
    : selectedVersionOption.value?.status || ''
))
const selectedVersionPublisher = computed(() => (
  selectedVersionOption.value?.isDraft ? ''
    : matchingVersionDetail.value?.publishedBy || selectedVersionOption.value?.publishedBy || ''
))
const designPending = computed(() => ledgerLoading.value || versionListLoading.value
  || (!selectedVersionIsCurrent.value && versionDetailLoading.value))
const designUnavailable = computed(() => Boolean(versionListError.value
  || (!selectedVersionIsCurrent.value && versionDetailError.value)))
const selectedVersionDesignId = computed(() => {
  if (Number(ledger.value?.product.productId) !== selectedProductId.value
      || !selectedVersionOption.value || designPending.value || designUnavailable.value) return null
  const raw = selectedVersionIsCurrent.value
    ? ledger.value?.currentVersion?.designFileId
    : matchingVersionDetail.value?.designFileId
  const id = Number(raw)
  return Number.isFinite(id) && id > 0 ? id : null
})
const designContextKey = computed(() => `${selectedProductId.value}:${selectedVersionId.value}`)
const designPreviewTitle = computed(() => (
  `${ledger.value?.product.productCode || '产品菲林'} · ${selectedVersionOption.value?.label || '未发布'} · 设计图`
))

async function loadProducts(preferredProductId?: number) {
  const seq = ++productSeq
  productsLoading.value = true
  try {
    const result: any = await listProductPage({
      pageNum: productPage.value,
      pageSize: productPageSize,
      keyword: productKeyword.value.trim() || undefined,
    })
    if (seq !== productSeq) return
    const rows = result?.data?.records || result?.data?.list || []
    products.value = rows
      .map((row: any) => ({
        productId: Number(row.productId),
        productCode: String(row.productCode || ''),
        productName: String(row.productName || ''),
      }))
      .filter((row: ProductLite) => row.productId > 0)
    const total = Number(result?.data?.total)
    productTotal.value = Number.isFinite(total) ? total : products.value.length
    const target = preferredProductId || selectedProductId.value || products.value[0]?.productId || null
    if (target) {
      const targetId = Number(target)
      const currentProductId = Number(ledger.value?.product?.productId)
      if (targetId !== selectedProductId.value || currentProductId !== targetId) {
        await selectProduct(targetId)
      }
    } else {
      resetVersionView()
      selectedProductId.value = null
      ledger.value = null
      ledgerLoading.value = false
    }
  } catch (error: any) {
    if (seq === productSeq) ElMessage.warning(error?.message || '产品列表加载失败')
  } finally {
    if (seq === productSeq) productsLoading.value = false
  }
}

function searchProducts() {
  productPage.value = 1
  void loadProducts()
}

function onProductPageChange(page: number) {
  productPage.value = page
  void loadProducts()
}

async function selectProduct(productId: number) {
  selectedProductId.value = productId
  filmCenterStore.ui.focusProductId = String(productId)
  resetVersionView()
  await loadLedger(productId)
  if (selectedProductId.value !== productId) return
  if (ledger.value?.hasArchive) await loadVersionOptions(productId)
  if (selectedProductId.value !== productId) return
  await loadPublishCheck(productId)
}

async function loadLedger(productId: number) {
  const seq = ++ledgerSeq
  ledgerLoading.value = true
  try {
    const result: any = await filmModelApi.productFilmLedger(productId)
    if (seq !== ledgerSeq) return
    ledger.value = (result?.data || null) as Ledger | null
  } catch (error: any) {
    if (seq !== ledgerSeq) return
    ledger.value = null
    ElMessage.warning(error?.message || '菲林台账加载失败')
  } finally {
    if (seq === ledgerSeq) ledgerLoading.value = false
  }
}

async function refreshStyles() {
  if (!selectedProductId.value) {
    await loadProducts()
    return
  }
  const productId = selectedProductId.value
  await loadLedger(productId)
  if (selectedProductId.value !== productId) return
  if (ledger.value?.hasArchive) await loadVersionOptions(productId, true)
  if (selectedProductId.value !== productId) return
  await loadPublishCheck(productId)
}

function imageUrl(row: LedgerStyle): string {
  return row.imageFileId ? attachmentApi.downloadUrl(Number(row.imageFileId)) : ''
}

function openPrintSpec() {
  if (!selectedProductId.value) {
    ElMessage.warning('请先选择产品')
    return
  }
  go(`/engineering/work-spec?productId=${selectedProductId.value}`)
}

function openChange(_row: LedgerStyle) { go('/biz/requirement') }

/* 色版行 启用 / 停用（影响预检）/ 作废（终态），任务码 dev-20261208-131：
   恢复 122 的三组行操作，接 130 的真实台账与既有生命周期接口，不再回退 mock。 */
const statusVisible = ref(false)
const statusTarget = ref<LedgerStyle | null>(null)
const statusAction = ref('')
const statusReason = ref('')
const statusSaving = ref(false)
const disableVisible = ref(false)
const disableStyleId = ref<number | null>(null)
const statusTitle = computed(() => (statusAction.value === styleActionEnum.VOID.value ? '作废色版行' : '启用色版行'))
const statusConfirmLabel = computed(() => (statusAction.value === styleActionEnum.VOID.value ? '确认作废（不可逆）' : '确认启用'))

/** 可见性只引用既有枚举：停用与作废都是终态，不再提供变更（编辑）入口。 */
function isVoidStyle(row: LedgerStyle): boolean { return row.status === styleStateEnum.VOID.value }
function isDisabledStyle(row: LedgerStyle): boolean { return row.status === styleStateEnum.DISABLED.value }
function isSelectableStyle(row: LedgerStyle): boolean { return !isVoidStyle(row) && !isDisabledStyle(row) }

/** 台账接口不返回行 revision，启用/作废都要 expectedRevision，提交前按行读取样式详情。 */
async function styleRevision(styleId: number): Promise<number> {
  const result: any = await filmModelApi.styleDetail(styleId)
  const revision = Number(result?.data?.revision)
  if (!Number.isInteger(revision)) throw new Error('色版行版本读取失败，请刷新重试')
  return revision
}

function openStyleStatus(row: LedgerStyle, action: string) {
  statusTarget.value = row
  statusAction.value = action
  statusReason.value = ''
  statusVisible.value = true
}

/** 启用只对停用态开放；成功后重拉台账，状态与按钮一起变。 */
function openActivate(row: LedgerStyle) { openStyleStatus(row, styleActionEnum.ACTIVATE.value) }

/** 作废是终态：必须填原因，作废后不能启用、不能编辑。 */
function openVoidStyle(row: LedgerStyle) { openStyleStatus(row, styleActionEnum.VOID.value) }

/** 停用先看影响预检：已出片/已晒版等关联项逐项确认，取消不改任何状态。 */
function openDisableImpact(row: LedgerStyle) {
  disableStyleId.value = row.styleId
  disableVisible.value = true
}

async function onDisableApplied() {
  disableVisible.value = false
  await refreshStyles()
}

async function submitStyleStatus() {
  const row = statusTarget.value
  if (!row || statusSaving.value) return
  const reason = statusReason.value.trim()
  const voiding = statusAction.value === styleActionEnum.VOID.value
  if (voiding && !reason) { ElMessage.warning('请填写作废原因'); return }
  if (reason.length > 300) { ElMessage.warning('原因不超过 300 字'); return }
  statusSaving.value = true
  try {
    const expectedRevision = await styleRevision(row.styleId)
    if (voiding) await filmModelApi.voidStyle(row.styleId, { expectedRevision, reason })
    else await filmModelApi.activateStyle(row.styleId, { expectedRevision, reason: reason || undefined })
    ElMessage.success(`${styleActionEnum.getLabel(statusAction.value)}成功：${row.styleNo}`)
    statusVisible.value = false
    statusTarget.value = null
    await refreshStyles()
  } catch (error: any) {
    ElMessage.warning(error?.message || '操作失败')
  } finally {
    statusSaving.value = false
  }
}

function openIssue(row: any) {
  const styleId = String(row.styleId ?? row.id ?? '')
  filmCenterStore.ui.pendingIssueStyleId = styleId
  filmCenterStore.ui.focusProductId = String(row.productId ?? selectedProductId.value ?? '')
  filmCenterStore.ui.focusStyleId = styleId
  go('/film-center/copies')
}

const drawerVisible = ref(false)
const drawerStyle = ref<LedgerStyle | null>(null)
const drawerProduct = ref<ProductLite | null>(null)
const drawerLatestVersionNo = ref<number | null>(null)
function openStyleDetail(row: LedgerStyle) {
  if (!ledger.value) return
  drawerStyle.value = { ...row }
  drawerProduct.value = { ...ledger.value.product }
  drawerLatestVersionNo.value = ledger.value.currentVersion?.versionNo ?? null
  drawerVisible.value = true
}

function openDetail(row: LedgerStyle) { openStyleDetail(row) }

/* 新建菲林规范：一次提交落真实档案、主档、首版 V1、色版行与附件。
   dev-20261208-134：打开弹窗时按后端批量返回的已建档产品过滤候选，不对全量产品逐条请求；
   强制带入已建档产品时立即红字提示并禁用录入区与提交，后端 409 仍作最终兜底。 */
type ProductCandidate = FilmSpecProductCandidate
const allCandidates = ref<ProductCandidate[]>([])
const archivedProductIds = ref<Set<number>>(new Set())
const candidates = computed(() => allCandidates.value.filter((item) => !archivedProductIds.value.has(item.productId)))
const candidatesLoading = ref(false)
const saving = ref(false)
const createVisible = ref(false)
const form = reactive({
  productCode: '',
  filmName: '',
  designImage: '',
  rows: [] as FilmDraftStyle[],
})
const selectedArchivedProduct = computed(() => {
  const candidate = allCandidates.value.find((item) => item.code === form.productCode)
  return candidate && archivedProductIds.value.has(candidate.productId) ? candidate : null
})
/** 新建时色版库按当前选中的产品机种过滤；未选产品时不传 productId。 */
const createPickerProductId = computed(() => {
  const candidate = allCandidates.value.find((item) => item.code === form.productCode)
  return candidate?.productId ?? null
})
let rowSeq = 0
const pickVisible = ref(false)
const batchVisible = ref(false)
const batchImages = ref<FilmBatchImage[]>([])
let batchApplied: FilmBatchApplied[] = []
const cropVisible = ref(false)
const cropRowKey = ref<number | string | null>(null)
const cropImageKeys = reactive<Record<string, string>>({})
watch(createVisible, (visible) => { if (!visible) onCropVisibility(false) })
watch(() => form.designImage, () => onCropVisibility(false))
watch(() => form.rows.some((row) => String(row.key) === String(cropRowKey.value)), (present) => {
  if (!present) onCropVisibility(false)
})
const cropRowLabel = computed(() => {
  const rows = editVisible.value ? editForm.rows : form.rows
  const row = rows.find((item) => String(item.key) === String(cropRowKey.value))
  return row?.name || (row ? `第 ${rows.indexOf(row) + 1} 行` : '当前行')
})
/* 任务码 dev-20261209-011：挑选用真实色版行，表单行按新建行提交。
   来源 styleId 只留在本映射里用于「已加入不能重复挑」，绝不写进表单行（后端非空 styleId = 复用本产品已有行）。 */
const sourceStyleIds = new Map<number, number>()
/** 编辑菲林规范时从色版库挑选的来源映射；与新建独立，避免两套表单串 key。 */
const editSourceStyleIds = new Map<number, number>()
/** 正在复制图案的行；提交前必须读完，避免把空图当已上传。 */
const patternLoading = new Set<number>()
const pickedStyleIds = computed(() => form.rows.flatMap((row) => {
  const sourceId = sourceStyleIds.get(row.key)
  return sourceId ? [sourceId] : []
}))
/** 编辑时表格中已有色版号与本次挑选来源都算已加入，色版库选择弹窗统一禁用。 */
const editSelectedStyleIds = computed(() => {
  const ids = new Set<number>()
  for (const row of editForm.rows) {
    if (row.styleId) ids.add(Number(row.styleId))
  }
  for (const sourceId of editSourceStyleIds.values()) ids.add(sourceId)
  return [...ids]
})

async function loadCandidates() {
  candidatesLoading.value = true
  try {
    const result: any = await listProductPage({ pageNum: 1, pageSize: 200 })
    const rows = result?.data?.records || result?.data?.list || []
    allCandidates.value = rows
      .map((row: any) => ({
        productId: Number(row.productId),
        code: String(row.productCode || ''),
        name: String(row.productName || ''),
      }))
      .filter((row: ProductCandidate) => row.productId > 0 && row.code)
    await loadArchivedProductIds()
  } catch (error: any) {
    ElMessage.warning(error?.message || '产品选项加载失败')
  } finally {
    candidatesLoading.value = false
  }
}

/** 已建档产品由后端一次批量返回；查询失败时保留全量候选，由建档接口 409 兜底，不逐产品补查。 */
async function loadArchivedProductIds() {
  try {
    const result: any = await filmModelApi.archivedProductIds()
    const ids = Array.isArray(result?.data) ? result.data.map(Number) : []
    archivedProductIds.value = new Set(ids.filter((id: number) => Number.isInteger(id) && id > 0))
  } catch {
    archivedProductIds.value = new Set()
  }
}

async function openCreate(prefillProductId?: number) {
  onCropVisibility(false)
  for (const key of Object.keys(cropImageKeys)) delete cropImageKeys[key]
  pickVisible.value = false
  batchVisible.value = false
  batchImages.value = []
  batchApplied = []
  form.productCode = ''
  form.filmName = ''
  form.designImage = ''
  sourceStyleIds.clear()
  form.rows = []
  addStyleRow()
  createVisible.value = true
  await loadCandidates()
  if (prefillProductId) {
    // 强制带入（如台账空态入口）也要识别已建档产品：候选里没有，仍要提示并锁住录入区。
    const candidate = allCandidates.value.find((item) => item.productId === prefillProductId)
    if (candidate) {
      form.productCode = candidate.code
      onProductChange(candidate.code)
    }
  }
}

function onProductChange(productCode: string) {
  const candidate = allCandidates.value.find((item) => item.code === productCode)
  form.filmName = candidate ? candidate.name : ''
}

function newDraftStyle(): FilmStyleEditorRow {
  rowSeq += 1
  return newFilmStyleRow(rowSeq)
}

function addStyleRow() {
  form.rows.push(newDraftStyle())
}

function copyRow(row: FilmStyleEditorRow) {
  rowSeq += 1
  form.rows.push(copyFilmStyleRow(row, rowSeq))
}

/** 历史油墨：按色号精确取最近 5 条；只读参考，不回填油墨；空色号不发请求、无记录不报错。 */
const inkRequestSeq = new Map<number, number>()

async function loadInkHistory(row: FilmDraftStyle) {
  const colorNo = (row.colorNo || '').trim()
  const seq = (inkRequestSeq.get(row.key) || 0) + 1
  inkRequestSeq.set(row.key, seq)
  row.inkHistory = []
  row.inkLoading = false
  if (!colorNo) return
  row.inkLoading = true
  try {
    const result: any = await filmModelApi.inkHistory(colorNo)
    if (inkRequestSeq.get(row.key) !== seq) return
    row.inkHistory = Array.isArray(result?.data) ? result.data : []
  } catch {
    if (inkRequestSeq.get(row.key) === seq) row.inkHistory = []
  } finally {
    if (inkRequestSeq.get(row.key) === seq) row.inkLoading = false
  }
}


/* 任务码 dev-20261208-132：删除某行色版图片（操作列删除或缩略图右上角 ×），
   清空该行 imageFileId 与本地图案，批量分配记录一并失效，提示后由用户重新上传。 */
function removeRowImage(row: FilmStyleEditorRow) {
  row.image = ''
  row.imageFileId = null
  row.imageRevision = (row.imageRevision || 0) + 1
  batchApplied = batchApplied.filter((item) => item.rowKey !== row.key)
  ElMessage.success('已删除该行色版图片，可重新上传')
}

function removeStyleImage(row: FilmStyleEditorRow) {
  removeRowImage(row)
}

function removeRowAt(rows: FilmStyleEditorRow[], index: number, sourceMap: Map<number, number>) {
  const removed = rows.splice(index, 1)[0]
  if (!removed) return
  sourceMap.delete(removed.key)
  for (const image of batchImages.value) image.rowKeys = image.rowKeys.filter((key) => key !== removed.key)
  batchApplied = batchApplied.filter((item) => item.rowKey !== removed.key)
  delete cropImageKeys[String(removed.key)]
  if (String(cropRowKey.value) === String(removed.key)) onCropVisibility(false)
}

function removeStyleRow(index: number) {
  removeRowAt(form.rows, index, sourceStyleIds)
}

function openCrop(row: FilmStyleEditorRow) {
  const editing = editVisible.value && editForm.rows.some((item) => item.key === row.key)
  const creating = createVisible.value && form.rows.some((item) => item.key === row.key)
  if ((!editing && !creating) || saving.value || editSaving.value) return
  const source = editing ? editForm.designImage : form.designImage
  if (!source) {
    ElMessage.warning('请先上传完整设计图')
    return
  }
  onCropVisibility(false)
  cropImageKeys[String(row.key)] = source
  cropRowKey.value = row.key
  cropVisible.value = true
}

/** 只允许回填当前目标行，且母图必须是打开裁剪时的同一张；旧结果与迟到读取都丢弃。 */
function applyCrop(result: FilmCropResult) {
  if ((!createVisible.value && !editVisible.value) || saving.value || editSaving.value || !cropVisible.value) return
  const editing = editVisible.value && editForm.rows.some((item) => String(item.key) === String(result.rowKey))
  const rows: any[] = editing ? editForm.rows : form.rows
  const row = rows.find((item) => String(item.key) === String(result.rowKey))
  const source = editing ? editForm.designImage : form.designImage
  const currentSource = cropRowKey.value !== null && String(cropRowKey.value) === String(result.rowKey)
    ? cropImageKeys[String(result.rowKey)]
    : undefined
  // 迟到或失效的结果完全忽略，不能关闭另一个色版正在使用的裁剪窗口。
  if (!row || currentSource !== source || result.source !== source || !result.image.startsWith('data:image/png;base64,')) return
  // 换 key 重挂载上传组件，作废裁剪前尚未读完的手动选图。
  const target = row as FilmDraftStyle & { imageRevision?: number }
  target.imageRevision = (target.imageRevision || 0) + 1
  row.image = result.image
  onCropVisibility(false)
}

function onCropVisibility(value: boolean) {
  cropVisible.value = value
  if (!value && cropRowKey.value !== null) {
    delete cropImageKeys[String(cropRowKey.value)]
    cropRowKey.value = null
  }
}

/** 从色版库加入：新建与编辑共用同一套复制规则；来源色版不改写，同一条不能重复加入。 */
async function pickStyles(picked: FilmStyleLibraryRow[]) {
  if (!picked.length) return
  const editing = editVisible.value
  const rows: FilmStyleEditorRow[] = editing ? editForm.rows : form.rows
  const sourceMap = editing ? editSourceStyleIds : sourceStyleIds
  const added = new Set(editing ? editSelectedStyleIds.value : pickedStyleIds.value)
  const copies: { row: FilmStyleEditorRow; source: FilmStyleLibraryRow }[] = []
  for (const source of picked) {
    if (!source.styleId || added.has(source.styleId)) continue
    const key = editing ? ++editRowSeq : ++rowSeq
    const row = filmStyleRowFromLibrary(source, key)
    sourceMap.set(row.key, source.styleId)
    rows.push(row)
    added.add(source.styleId)
    copies.push({ row, source })
  }
  await Promise.all(copies.map(async ({ row, source }) => {
    patternLoading.add(row.key)
    try {
      row.image = await loadStyleImage(source.imageFileId)
      if (!row.image && source.imageFileId) ElMessage.warning(`「${source.styleNo}」图案读取失败，请重新上传`)
    } catch {
      ElMessage.warning(`「${source.styleNo}」图案读取失败，请重新上传`)
    } finally {
      patternLoading.delete(row.key)
    }
  }))
}

function applyBatchImages(images: FilmBatchImage[]) {
  try {
    const rows: FilmStyleEditorRow[] = editVisible.value ? editForm.rows : form.rows
    batchApplied = applyFilmBatchImages(rows, images, batchApplied)
    batchImages.value = images.map((item) => ({ ...item, rowKeys: [...item.rowKeys] }))
    batchVisible.value = false
    ElMessage.success('已按指定行应用图片；可重新打开批量上传修改归属')
  } catch (error: any) {
    ElMessage.warning(error?.message || '分配失败')
  }
}

function fileFromDataUrl(dataUrl: string, name: string): File {
  const match = /^data:([^;,]+);base64,(.*)$/s.exec(dataUrl)
  if (!match) throw new Error('图片读取失败，请重新选择')
  const mime = match[1] || 'image/png'
  const binary = atob(match[2])
  const bytes = new Uint8Array(binary.length)
  for (let index = 0; index < binary.length; index += 1) bytes[index] = binary.charCodeAt(index)
  return new File([bytes], name, { type: mime })
}

async function submitCreate() {
  if (saving.value) return
  if (!form.productCode) { ElMessage.warning('请选择产品'); return }
  // 已建档产品在打开弹窗时就被过滤/锁定；这里再拦一次，提交被拒只给这一条提示。
  if (selectedArchivedProduct.value) { ElMessage.warning(ARCHIVED_PRODUCT_MESSAGE); return }
  const candidate = candidates.value.find((item) => item.code === form.productCode)
  if (!candidate) { ElMessage.warning('请选择产品'); return }
  if (!form.designImage) { ElMessage.warning('请上传完整设计图'); return }
  if (patternLoading.size) { ElMessage.warning('色版图案还在读取中，请稍候再提交'); return }
  const rows = activeFilmStyleRows(form.rows)
  const rowError = validateFilmStyleRows(form.rows, 'create')
  if (rowError) { ElMessage.warning(rowError); return }
  onCropVisibility(false)
  saving.value = true
  try {
    const body = new FormData()
    body.append('command', JSON.stringify({
      productId: candidate.productId,
      filmName: form.filmName.trim() || undefined,
      styles: rows.map((row, index) => ({
        ...filmStylePayload(row),
        ...filmCoPlatePayload(row, index, rows),
      })),
    }))
    body.append('design', fileFromDataUrl(form.designImage, 'design.png'))
    const slots: number[] = []
    rows.forEach((row, index) => {
      body.append('images', fileFromDataUrl(row.image, `style-${index + 1}.png`))
      slots.push(index)
    })
    body.append('imageSlots', JSON.stringify(slots))
    const result: any = await filmModelApi.createProductArchive(body)
    const data = result?.data || {}
    ElMessage.success(`已建档：${data.filmNo || ''}，首版 V1 已发布`)
    createVisible.value = false
    await loadProducts(Number(data.productId) || candidate.productId)
  } catch (error: any) {
    ElMessage.warning(error?.message || '建档失败')
  } finally {
    saving.value = false
  }
}

/* 编辑菲林规范（dev-20261208-137）：所有改动只写 film_version DRAFT，定版发布才 +1 版本。 */
type EditRow = FilmEditStyleRow
const editVisible = ref(false)
const editSaving = ref(false)
const editForm = reactive({
  versionId: 0,
  versionNo: 0,
  revision: 0,
  filmName: '',
  designFileId: null as number | null,
  designImage: '',
  designChanged: false,
  rows: [] as EditRow[],
})
let editRowSeq = 0

watch(editVisible, (visible) => { if (!visible) onCropVisibility(false) })
watch(() => editForm.designImage, () => onCropVisibility(false))

function editRowFromDraft(style: any): EditRow {
  const image = style.imageFileId ? attachmentApi.downloadUrl(Number(style.imageFileId)) : ''
  return {
    key: ++editRowSeq,
    styleId: String(style.styleId),
    styleNo: style.styleNo,
    name: style.name || '',
    colorNo: style.colorNo || '',
    inkNo: style.inkNo || '',
    printMethod: style.printSide || '',
    printOptions: style.printOptions,
    surface: style.finish || '',
    mesh: Number(style.mesh) || 0,
    image,
    originalImage: image,
    coPlateGroupId: style.coPlateGroupId ?? null,
    coPlateLabel: style.coPlateLabel || '',
  }
}

function applyDraft(data: any) {
  editForm.versionId = Number(data?.versionId) || 0
  editForm.versionNo = Number(data?.versionNo) || 0
  editForm.revision = Number(data?.revision) || 0
  editForm.filmName = String(data?.filmName || ledger.value?.product.productName || '')
  editForm.designFileId = data?.designFileId == null ? null : Number(data.designFileId)
  editForm.designImage = editForm.designFileId ? attachmentApi.downloadUrl(editForm.designFileId) : ''
  editForm.designChanged = false
  editForm.rows = (Array.isArray(data?.styles) ? data.styles : []).map((style: any) => editRowFromDraft(style))
}

/** 游离草稿色版：本产品 status=DRAFT 且尚无 film_style_current 生效版本。 */
function isUnversionedDraft(row: LedgerStyle): boolean {
  return row.status === styleStateEnum.DRAFT.value
    && (row.effectiveVersionId == null || row.effectiveVersionId === 0)
    && (row.effectiveVersionNo == null || row.effectiveVersionNo === 0)
}

/** 任务码 dev-20261217-017：编辑菲林规范时把本产品游离草稿带入可编辑列表，保存后由现有定版发布。 */
function appendUnversionedDraftRows() {
  if (!ledger.value || ledger.value.product.productId !== selectedProductId.value) return
  const present = new Set(
    editForm.rows.flatMap((row) => (row.styleId ? [Number(row.styleId)] : [])),
  )
  for (const row of ledger.value.styles || []) {
    if (!isUnversionedDraft(row) || present.has(row.styleId)) continue
    editForm.rows.push(editRowFromDraft(row))
    present.add(row.styleId)
  }
}

async function openEditSpec() {
  if (!selectedProductId.value) { ElMessage.warning('请先选择产品'); return }
  editSourceStyleIds.clear()
  pickVisible.value = false
  batchVisible.value = false
  batchImages.value = []
  batchApplied = []
  onCropVisibility(false)
  for (const key of Object.keys(cropImageKeys)) delete cropImageKeys[key]
  editSaving.value = true
  try {
    const result: any = await filmModelApi.ensureDraft(selectedProductId.value)
    applyDraft(result?.data || {})
    editVisible.value = true
    await refreshStyles()
    appendUnversionedDraftRows()
  } catch (error: any) {
    if (!apiErrorShown(error)) ElMessage.warning(error?.message || '草稿打开失败')
  } finally {
    editSaving.value = false
  }
}

function onEditDesign(value: string) {
  editForm.designImage = value
  editForm.designChanged = true
}

function addEditRow() {
  editRowSeq += 1
  editForm.rows.push(newFilmStyleRow(editRowSeq))
}

function copyEditRow(row: EditRow) {
  editRowSeq += 1
  editForm.rows.push(copyFilmStyleRow(row, editRowSeq))
}

function removeEditRow(index: number) {
  removeRowAt(editForm.rows, index, editSourceStyleIds)
}

function removeEditImage(row: EditRow) {
  removeRowImage(row)
}

function editImageChanged(row: EditRow): boolean {
  if (!row.styleId) return Boolean(row.image)
  return Boolean(row.image) && row.image !== row.originalImage
}

async function persistDraft() {
  if (!selectedProductId.value) throw new Error('请先选择产品')
  const rows = activeFilmStyleRows(editForm.rows)
  const rowError = validateFilmStyleRows(editForm.rows, 'edit')
  if (rowError) throw new Error(rowError)
  const body = new FormData()
  body.append('command', JSON.stringify({
    filmName: editForm.filmName.trim() || undefined,
    designFileId: editForm.designFileId,
    styles: rows.map((row, index) => ({
      ...filmStylePayload(row, { includeStyleId: true }),
      ...filmCoPlatePayload(row, index, rows),
    })),
    expectedRevision: editForm.revision,
  }))
  if (editForm.designChanged && editForm.designImage) {
    body.append('design', fileFromDataUrl(editForm.designImage, 'design.png'))
  }
  const slots: number[] = []
  rows.forEach((row, index) => {
    if (!editImageChanged(row)) return
    body.append('images', fileFromDataUrl(row.image, `row-${index + 1}.png`))
    slots.push(index)
  })
  body.append('imageSlots', JSON.stringify(slots))
  const result: any = await filmModelApi.saveDraft(selectedProductId.value, body)
  applyDraft(result?.data || {})
  editSourceStyleIds.clear()
  batchImages.value = []
  batchApplied = []
  await refreshStyles()
  return result?.data || {}
}

/** 请求层已统一弹过错误提示；这里只补客户端校验错误，避免同一次失败红、黄两条。 */
function apiErrorShown(error: any): boolean {
  return Boolean(error?.bizCode || error?.response || error?.isAxiosError)
}

async function saveDraft() {
  if (editSaving.value) return
  editSaving.value = true
  try {
    await persistDraft()
    ElMessage.success('菲林规范草稿已保存，版本号未变')
  } catch (error: any) {
    if (!apiErrorShown(error)) ElMessage.warning(error?.message || '草稿保存失败')
  } finally {
    editSaving.value = false
  }
}

async function publishDraft() {
  if (editSaving.value || !selectedProductId.value) return
  const productId = selectedProductId.value
  editSaving.value = true
  try {
    const saved = await persistDraft()
    const result: any = await filmModelApi.publishDraft(productId, { expectedRevision: saved.revision })
    await handlePublishSuccess(productId, result?.data || {})
  } catch (error: any) {
    if (!apiErrorShown(error)) ElMessage.warning(error?.message || '定版发布失败')
    if (selectedProductId.value === productId) await refreshStyles()
  } finally {
    editSaving.value = false
  }
}

async function discardDraft() {
  if (!selectedProductId.value || editSaving.value) return
  try {
    await ElMessageBox.confirm('放弃后所有未发布修改都会丢失，已发布版本与行级指针不变。', '放弃草稿', {
      type: 'warning', confirmButtonText: '放弃草稿', cancelButtonText: '继续编辑',
    })
  } catch { return }
  editSaving.value = true
  try {
    await filmModelApi.discardDraft(selectedProductId.value)
    ElMessage.success('草稿已放弃')
    editVisible.value = false
    await refreshStyles()
  } catch (error: any) {
    if (!apiErrorShown(error)) ElMessage.warning(error?.message || '放弃草稿失败')
  } finally {
    editSaving.value = false
  }
}

/* 版本选择器：当前生效、草稿、已发布历史都取真实版本；历史/草稿内容只读。 */
function resetVersionView() {
  versionListSeq += 1
  versionDetailSeq += 1
  publishCheckSeq += 1
  versionOptions.value = []
  selectedVersionId.value = null
  versionListLoading.value = false
  versionListError.value = ''
  versionDetail.value = null
  versionPrevious.value = null
  versionCompareState.value = 'first'
  versionDetailLoading.value = false
  versionDetailError.value = ''
  publishCheck.value = null
}

function buildVersionOptions(rows: any[], data: Ledger | null): VersionOption[] {
  const currentVersion = data?.currentVersion || null
  const draftVersion = data?.draftVersion || null
  const currentId = Number(currentVersion?.versionId) || null
  const draftId = Number(draftVersion?.versionId) || null
  const byId = new Map<number, VersionOption>()
  const put = (row: any) => {
    const versionId = Number(row?.versionId)
    if (!Number.isFinite(versionId) || versionId <= 0 || byId.has(versionId)) return
    const rawStatus = String(row?.status || '')
    const isDraft = rawStatus === versionStatusEnum.DRAFT.value || (draftId !== null && versionId === draftId)
    const isCurrent = !isDraft && (
      (currentId !== null && versionId === currentId)
      || (currentId === null && rawStatus === versionStatusEnum.PUBLISHED.value)
    )
    const versionNo = Number(row?.versionNo) || 0
    byId.set(versionId, {
      versionId,
      versionNo,
      status: rawStatus,
      label: isCurrent ? `V${versionNo}（当前生效）` : isDraft ? '草稿（未发布）' : `V${versionNo}（历史）`,
      isCurrent,
      isDraft,
      publishedBy: row?.publishedBy ?? (isCurrent ? currentVersion?.publishedBy : null) ?? null,
      publishedTime: row?.publishedTime ?? (isCurrent ? currentVersion?.publishedTime : null) ?? null,
      updateTime: row?.updateTime ?? (isDraft ? draftVersion?.updateTime : null) ?? null,
      revision: Number.isFinite(Number(row?.revision)) ? Number(row.revision) : null,
    })
  }
  rows.forEach(put)
  if (currentId !== null && !byId.has(currentId)) {
    put({ ...currentVersion, versionId: currentId, status: currentVersion?.status || versionStatusEnum.PUBLISHED.value })
  }
  if (draftId !== null && !byId.has(draftId)) {
    put({ ...draftVersion, versionId: draftId, status: versionStatusEnum.DRAFT.value })
  }
  return Array.from(byId.values()).sort((left, right) => {
    if (left.isCurrent !== right.isCurrent) return left.isCurrent ? -1 : 1
    if (left.isDraft !== right.isDraft) return left.isDraft ? -1 : 1
    return right.versionNo - left.versionNo
  })
}

async function loadVersionOptions(productId: number, preserveSelection = false) {
  const seq = ++versionListSeq
  const previousSelection = selectedVersionId.value
  versionListLoading.value = true
  versionListError.value = ''
  versionDetailError.value = ''
  versionDetail.value = null
  versionPrevious.value = null
  versionCompareState.value = 'first'
  try {
    const result: any = await filmVersionApi.versions(productId, { pageNum: 1, pageSize: 100 })
    if (seq !== versionListSeq || selectedProductId.value !== productId) return
    const records = Array.isArray(result?.data?.records) ? result.data.records : []
    const data = ledger.value && Number(ledger.value.product.productId) === productId ? ledger.value : null
    const options = buildVersionOptions(records, data)
    versionOptions.value = options
    const keep = preserveSelection && previousSelection !== null
      && options.some((option) => option.versionId === previousSelection)
    const current = options.find((option) => option.isCurrent)
    const draft = options.find((option) => option.isDraft)
    selectedVersionId.value = keep
      ? previousSelection
      : (current?.versionId ?? draft?.versionId ?? options[0]?.versionId ?? null)
    const selected = options.find((option) => option.versionId === selectedVersionId.value) || null
    if (selected && !selected.isCurrent) await loadSelectedVersionDetail(selected)
  } catch (error: any) {
    if (seq !== versionListSeq || selectedProductId.value !== productId) return
    versionOptions.value = []
    selectedVersionId.value = null
    versionDetail.value = null
    versionPrevious.value = null
    versionCompareState.value = 'first'
    versionDetailError.value = ''
    versionListError.value = error?.message || '版本列表加载失败'
  } finally {
    if (seq === versionListSeq) versionListLoading.value = false
  }
}

async function loadSelectedVersionDetail(option: VersionOption) {
  const productId = selectedProductId.value
  if (!productId) return
  const seq = ++versionDetailSeq
  versionDetailLoading.value = true
  versionDetailError.value = ''
  versionDetail.value = null
  versionPrevious.value = null
  versionCompareState.value = 'first'
  try {
    const result: any = await filmVersionApi.detail(productId, option.versionId)
    if (seq !== versionDetailSeq || selectedProductId.value !== productId
      || selectedVersionId.value !== option.versionId) return
    const data = result?.data || {}
    const version = data.version || {}
    const styles = Array.isArray(data.content?.styles) ? data.content.styles : []
    const designFileId = Number(data.content?.sourceFilm?.designFileId)
    versionDetail.value = {
      versionId: Number(version.versionId ?? option.versionId),
      versionNo: Number(version.versionNo ?? option.versionNo),
      status: String(version.status ?? option.status ?? ''),
      publishedBy: version.publishedBy ?? option.publishedBy ?? null,
      publishedTime: version.publishedTime ?? option.publishedTime ?? null,
      designFileId: Number.isFinite(designFileId) && designFileId > 0 ? designFileId : null,
      styles,
    }
    const previousOption = versionOptions.value
      .filter((item) => item.versionId !== option.versionId && item.versionNo < option.versionNo && !item.isDraft)
      .sort((left, right) => right.versionNo - left.versionNo)[0] || null
    if (!previousOption) {
      versionCompareState.value = option.versionNo > 1 ? 'unavailable' : 'first'
      return
    }
    try {
      const previousResult: any = await filmVersionApi.detail(productId, previousOption.versionId)
      if (seq !== versionDetailSeq || selectedProductId.value !== productId
        || selectedVersionId.value !== option.versionId) return
      const previousData = previousResult?.data || {}
      const previousStyles = previousData.content?.styles
      if (Array.isArray(previousStyles) && previousStyles.length) {
        versionPrevious.value = {
          versionNo: Number(previousData.version?.versionNo ?? previousOption.versionNo),
          styles: previousStyles,
        }
        versionCompareState.value = 'ready'
      } else {
        versionCompareState.value = 'unavailable'
      }
    } catch {
      if (seq !== versionDetailSeq || selectedProductId.value !== productId
        || selectedVersionId.value !== option.versionId) return
      versionCompareState.value = 'unavailable'
    }
  } catch (error: any) {
    if (seq !== versionDetailSeq || selectedProductId.value !== productId
      || selectedVersionId.value !== option.versionId) return
    versionDetail.value = null
    versionDetailError.value = error?.message || '版本内容加载失败'
  } finally {
    if (seq === versionDetailSeq) versionDetailLoading.value = false
  }
}

async function onVersionChange() {
  const option = versionOptions.value.find((item) => item.versionId === selectedVersionId.value) || null
  versionDetailSeq += 1
  versionDetailError.value = ''
  versionDetail.value = null
  versionPrevious.value = null
  versionCompareState.value = 'first'
  versionDetailLoading.value = false
  if (!option || option.isCurrent) return
  await loadSelectedVersionDetail(option)
}

async function loadPublishCheck(productId: number) {
  const seq = ++publishCheckSeq
  publishCheck.value = null
  const data = ledger.value
  if (!data || Number(data.product.productId) !== productId || !data.draftVersion) return
  try {
    const result: any = await filmVersionApi.publishPrecheck(productId)
    if (seq !== publishCheckSeq || selectedProductId.value !== productId) return
    publishCheck.value = (result?.data || null) as PublishCheck | null
  } catch {
    if (seq !== publishCheckSeq || selectedProductId.value !== productId) return
    publishCheck.value = null
  }
}

function summaryLine(label: string, items?: string[]): string {
  if (!items?.length) return ''
  return `${label} ${items.length} 行（${items.join('、')}）`
}

async function openPublishConfirm() {
  const check = publishCheck.value
  if (!check?.publishable || !selectedProductId.value) return
  const summary = check.summary || {}
  const parts = [
    summaryLine('新增', summary.added),
    summaryLine('修改', summary.changed),
    summaryLine('移除', summary.removed),
    summary.skippedVoid?.length ? `跳过已作废 ${summary.skippedVoid.length} 行` : '',
  ].filter(Boolean)
  const message = parts.length
    ? `确认将草稿定版发布：${parts.join('；')}。`
    : '草稿与当前生效版本无行级差异，确认仍发布新版本？'
  try {
    await ElMessageBox.confirm(message, '定版发布', {
      type: 'warning', confirmButtonText: '确认发布', cancelButtonText: '取消',
    })
  } catch {
    return
  }
  await publishDraftFromHeader()
}

async function publishDraftFromHeader() {
  const productId = selectedProductId.value
  const revision = Number(publishCheck.value?.revision)
  if (!productId || !Number.isFinite(revision)) {
    ElMessage.warning('请刷新草稿后重试')
    return
  }
  headerPublishing.value = true
  try {
    const result: any = await filmModelApi.publishDraft(productId, { expectedRevision: revision })
    await handlePublishSuccess(productId, result?.data || {})
  } catch (error: any) {
    if (!apiErrorShown(error)) ElMessage.warning(error?.message || '定版发布失败')
    if (selectedProductId.value === productId) await refreshStyles()
  } finally {
    headerPublishing.value = false
  }
}

async function handlePublishSuccess(productId: number, data: any) {
  const skipped = Number(data.skippedVoidCount) || 0
  ElMessage.success(`定版发布成功：V${data.versionNo || ''}，${data.changedRowCount || 0} 行换版${skipped > 0 ? `，已跳过 ${skipped} 行已作废色版` : ''}`)
  editVisible.value = false
  if (selectedProductId.value === productId) {
    await refreshStyles()
    const current = versionOptions.value.find((option) => option.isCurrent)
    if (current && selectedVersionId.value !== current.versionId) {
      selectedVersionId.value = current.versionId
      await onVersionChange()
    }
  }
  const routes = Array.isArray(data.affectedRoutes) ? data.affectedRoutes : []
  if (routes.length) {
    const text = routes
      .map((route: any) => `${route.routingCode || `#${route.routingId}`} ${route.routingName || ''}`.trim())
      .join('、')
    await ElMessageBox.alert(
      `以下已提交/已批准的路线引用了变化色版，历史快照不变，请按需重新提交审批：${text}`,
      '受影响路线',
      { confirmButtonText: '知道了' },
    )
  }
}

onMounted(() => { void loadProducts() })

defineExpose({
  selectProduct,
  openChange,
  openDisableImpact,
  openActivate,
  openVoidStyle,
  submitStyleStatus,
  onDisableApplied,
  isVoidStyle,
  isDisabledStyle,
  isSelectableStyle,
  openIssue,
  openDetail,
  openStyleDetail,
  openCreate,
  submitCreate,
  openEditSpec,
  saveDraft,
  publishDraft,
  discardDraft,
  onVersionChange,
  openPublishConfirm,
  loadVersionOptions,
  editForm,
  editVisible,
  refreshStyles,
  openPrintSpec,
  addStyleRow,
  copyRow,
  removeStyleRow,
  loadProducts,
  loadLedger,
})
</script>

<style scoped>
.ledger-layout {
  display: grid;
  grid-template-columns: 270px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}
.product-card {
  position: sticky;
  top: 12px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.card-title-actions {
  float: right;
  display: inline-flex;
  gap: 8px;
  font-weight: 400;
}
.card-title-actions .el-button + .el-button {
  margin-left: 0;
}
.version-text {
  margin-left: 10px;
  font-weight: 400;
}
.table-help {
  margin-left: 8px;
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 400;
  cursor: help;
}
.version-select {
  width: 176px;
}
.version-load-alert {
  margin-bottom: 12px;
}
.film-ledger-header { display: flex; align-items: flex-start; flex-wrap: wrap; gap: 12px 20px; }
.film-summary { flex: 1 1 340px; min-width: 0; display: flex; flex-direction: column; gap: 8px; }
.film-summary-identity, .film-summary-version { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 12px; line-height: 22px; }
.film-summary-identity strong { font-size: 16px; color: var(--el-text-color-primary); overflow-wrap: anywhere; }
.film-summary-identity > span, .film-summary-version { font-size: 12px; font-weight: 400; }
.film-ledger-header > .card-title-actions { float: none; flex-wrap: wrap; justify-content: flex-end; margin-left: auto; }
.version-readonly {
  min-height: 140px;
}
.create-style-table { width: 100%; min-width: 0; }
.ink-history-current { display: inline-block; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: middle; }
.ink-history-current.is-pickable { color: var(--el-color-primary); cursor: pointer; }
.create-style-table :deep(.el-input),
.create-style-table :deep(.el-select),
.create-style-table :deep(.el-input-number) { width: 100%; }
:deep(.el-form-item__content) { min-width: 0; }
:deep(.el-form-item__label) { flex-shrink: 0; }
.create-add-row {
  margin-top: 6px;
}
.archive-alert {
  margin-top: 8px;
}
.status-alert,
.status-target {
  margin-bottom: 12px;
}
.card-hint,
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.product-search {
  margin-bottom: 10px;
}
.product-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.product-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 10px;
}
.product-item {
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.15s;
}
.product-item:hover {
  border-color: #c6e2ff;
  background: #f5faff;
}
.product-item.is-active {
  border-color: #409eff;
  background: #ecf5ff;
}
.product-code {
  font-weight: 600;
  color: #303133;
}
.product-name {
  margin-top: 2px;
  color: #606266;
}
.product-meta {
  margin-top: 6px;
  color: #909399;
  font-size: 12px;
}
.ledger-main {
  min-width: 0;
}
.style-ledger-card {
  margin-bottom: 4px;
  min-height: 180px;
}
.style-ledger-card :deep(.el-table__row) {
  cursor: pointer;
}
.thumb {
  width: 44px;
  height: 44px;
  border-radius: 4px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
