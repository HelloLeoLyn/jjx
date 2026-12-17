<template>
  <div class="app-container film-center-page">
    <div class="ledger-layout">
      <el-card shadow="never" class="product-card" v-loading="productsLoading">
        <template #header>
          <div class="card-title">
            产品 <span class="muted">共 {{ products.length }} 个</span>
            <span class="card-title-actions">
              <el-button link type="primary" size="small" @click="refreshStyles">刷新</el-button>
              <el-button link type="primary" size="small" @click="openCreate()">+ 新建菲林</el-button>
            </span>
          </div>
        </template>
        <div class="product-list">
          <div
            v-for="item in products"
            :key="item.productId"
            class="product-item"
            :class="{ 'is-active': item.productId === selectedProductId }"
            @click="selectProduct(item.productId)"
          >
            <div class="product-code">{{ item.productCode }}</div>
            <div class="product-name">{{ item.productName }}</div>
            <div class="product-meta">
              <template v-if="ledger && ledger.product.productId === item.productId">
                {{ ledger.hasArchive ? `菲林 ${ledger.filmNo || '—'} · ${ledger.summary.styleCount} 个色版行` : '未建档' }}
              </template>
              <template v-else>点击查看</template>
            </div>
          </div>
        </div>
        <el-empty v-if="!productsLoading && !products.length" description="没有可展示的产品" :image-size="70" />
        <p class="card-hint">产品与菲林主档来自后端；没有规范的产品会显示空态，可直接新建菲林。</p>
      </el-card>

      <div v-if="selectedProductId" class="ledger-main" v-loading="ledgerLoading">
        <el-card v-if="ledger && !ledger.hasArchive && !styles.length" shadow="never" class="style-ledger-card">
          <el-empty description="该产品还没有菲林规范">
            <el-button type="primary" @click="openCreate(selectedProductId || undefined)">新建菲林</el-button>
          </el-empty>
        </el-card>

        <el-card v-else-if="ledger" shadow="never" class="style-ledger-card">
          <template #header>
            <div class="card-title">
              {{ ledger.hasArchive ? '色版明细' : '草稿色版明细' }}
              <span class="muted">共 {{ styles.length }} 行</span>
              <template v-if="ledger.hasArchive">
                <span class="muted version-text">{{ latestVersionText }}</span>
                <span v-if="hasDraft" class="muted version-text edit-text">编辑中（未发布）</span>
              </template>
              <span v-else class="muted version-text">未建档</span>
              <span class="card-title-actions">
                <el-button v-if="ledger.hasArchive" size="small" type="primary" @click="openEditSpec">编辑规范</el-button>
                <el-button v-if="ledger.hasArchive" size="small" @click="openVersions">版本</el-button>
                <el-button v-else size="small" type="primary" @click="openCreate(selectedProductId || undefined)">新建菲林</el-button>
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
            title="该产品还没有菲林规范，以下草稿色版行尚未入版本；请先新建菲林档案，再编辑规范并入版本。"
          />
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
            <el-table-column label="生效版本" width="90" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.effectiveVersionNo" size="small" :type="row.effectiveVersionNo > 1 ? 'warning' : 'info'">
                  V{{ row.effectiveVersionNo }}
                </el-tag>
                <el-tag v-else size="small" type="info">未入版本</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="可用底片" width="90" align="center">
              <template #default="{ row }">{{ row.availableCopyCount }}</template>
            </el-table-column>
            <el-table-column label="可用网版" width="90" align="center">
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
          <p v-if="styles.length" class="table-note">
            生效版本取 film_style_current 行级指针；未入版本=尚无指针的草稿色版行；可用底片=状态可用的实体片，可用网版=状态已放行的网版。
          </p>
        </el-card>

        <el-card v-else shadow="never" class="style-ledger-card">
          <el-empty description="台账加载失败，请刷新重试" />
        </el-card>
      </div>

      <el-card v-else shadow="never" class="ledger-main">
        <el-empty description="先从左侧选择一个产品" />
      </el-card>
    </div>

    <el-drawer v-model="drawerVisible" title="色版详情" size="520px" class="style-detail-drawer">
      <template v-if="drawerStyle">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="色版号">{{ drawerStyle.styleNo }}</el-descriptions-item>
          <el-descriptions-item label="名称">{{ drawerStyle.name || '—' }}</el-descriptions-item>
          <el-descriptions-item label="色号">{{ drawerStyle.colorNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="印法">{{ printDescription(drawerStyle) }}</el-descriptions-item>
          <el-descriptions-item label="色版备注">{{ drawerStyle.finish || '—' }}</el-descriptions-item>
          <el-descriptions-item label="目数">{{ drawerStyle.mesh || '—' }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="styleStateEnum.getTagProps(drawerStyle.status).type">
              {{ styleStateEnum.getLabel(drawerStyle.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="生效版本">
            <el-tag v-if="drawerStyle.effectiveVersionNo" size="small" :type="drawerStyle.effectiveVersionNo > 1 ? 'warning' : 'info'">
              V{{ drawerStyle.effectiveVersionNo }}
            </el-tag>
            <el-tag v-else size="small" type="info">未入版本</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="可用底片">{{ drawerStyle.availableCopyCount }}</el-descriptions-item>
          <el-descriptions-item label="可用网版">{{ drawerStyle.availablePlateCount }}</el-descriptions-item>
        </el-descriptions>

        <div class="style-history">
          <div class="style-history-title">状态记录</div>
          <div v-loading="styleHistoryLoading" class="style-history-body">
            <el-empty v-if="!styleHistory.length" description="暂无记录" :image-size="56" />
            <el-timeline v-else>
              <el-timeline-item
                v-for="record in styleHistory"
                :key="record.maintenanceId"
                :timestamp="styleHistoryTime(record)"
                placement="top"
              >
                <div class="style-history-line">
                  <el-tag size="small" effect="plain">{{ styleActionLabel(record.actionType) }}</el-tag>
                  <span class="style-history-operator">{{ record.operator || '—' }}</span>
                </div>
                <div v-if="record.description" class="style-history-desc">{{ record.description }}</div>
              </el-timeline-item>
            </el-timeline>
          </div>
        </div>
      </template>
    </el-drawer>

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

    <AppDialog
      class="film-input-dialog"
      v-model="createVisible"
      title="新建菲林"
      width="min(1180px, 96vw)"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form size="large" label-width="110px">
        <el-form-item label="产品" required>
          <el-select
            popper-class="film-input-options"
            v-model="form.productCode"
            filterable
            :loading="candidatesLoading"
            placeholder="选一个尚未建立菲林的产品"
            style="width: 100%"
            @change="onProductChange"
          >
            <el-option
              v-for="candidate in candidates"
              :key="candidate.code"
              :label="`${candidate.code} ${candidate.name}`"
              :value="candidate.code"
            />
          </el-select>
          <el-alert
            v-if="selectedArchivedProduct"
            class="archive-alert"
            type="error"
            :closable="false"
            show-icon
            :title="`${selectedArchivedProduct.code} ${selectedArchivedProduct.name}：${ARCHIVED_PRODUCT_MESSAGE}；请到右侧色版明细继续维护。`"
          />
        </el-form-item>
        <el-form-item label="菲林名称">
          <el-input v-model="form.filmName" maxlength="100" :disabled="!!selectedArchivedProduct" placeholder="默认取产品名称" />
        </el-form-item>
        <el-form-item label="完整设计图" required>
          <FilmImageUpload v-model="form.designImage" :disabled="!!selectedArchivedProduct" choose-label="选择设计图" replace-label="重新上传">
            <span class="muted">母图必填；可对每个色版从母图框选裁剪图案</span>
          </FilmImageUpload>
        </el-form-item>
        <el-form-item label="色版行" required>
          <FilmStyleRowsEditor
            :rows="form.rows"
            :design-image="form.designImage"
            :disabled="saving || !!selectedArchivedProduct"
            @copy="copyRow"
            @remove="removeStyleRow"
            @crop="openCrop"
            @remove-image="removeStyleImage"
            @color-change="loadInkHistory"
          />
          <div class="create-add-row">
            <el-button size="large" :disabled="!!selectedArchivedProduct" @click="addStyleRow">+ 加一行</el-button>
            <el-button size="large" :disabled="!!selectedArchivedProduct" @click="pickVisible = true">从色版库挑选</el-button>
            <el-button size="large" :disabled="!!selectedArchivedProduct" @click="batchVisible = true">批量上传图片</el-button>
          </div>
        </el-form-item>
      </el-form>
      <p class="table-note">
        建档后真实生成菲林档案、主档与首版 V1（PUBLISHED），所有色版行的生效指针都指向 V1；
        设计图与色版图案随单上传，任一步失败整单回滚。
      </p>
      <FilmStylePickerDialog v-model="pickVisible" :selected-ids="pickedStyleIds" @pick="pickStyles" />
      <FilmBatchImagesDialog v-model="batchVisible" :rows="form.rows" :images="batchImages" @apply="applyBatchImages" />
      <FilmImageCropDialog
        :model-value="cropVisible"
        :source="form.designImage"
        :row-key="cropRowKey"
        :row-label="cropRowLabel"
        @update:model-value="onCropVisibility"
        @confirm="applyCrop"
      />
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!!selectedArchivedProduct" @click="submitCreate">建档并发布 V1</el-button>
      </template>
    </AppDialog>

    <AppDialog
      class="film-input-dialog"
      v-model="editVisible"
      title="编辑规范"
      width="min(1180px, 96vw)"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form size="large" label-width="110px">
        <el-form-item label="菲林名称">
          <el-input v-model="editForm.filmName" maxlength="200" placeholder="默认取产品名称" />
        </el-form-item>
        <el-form-item label="完整设计图">
          <FilmImageUpload v-model="editForm.designImage" choose-label="选择设计图" replace-label="重新上传" @update:model-value="onEditDesign" />
        </el-form-item>
        <el-form-item label="色版行" required>
          <FilmStyleRowsEditor
            :rows="editForm.rows"
            :design-image="editForm.designImage"
            :disabled="editSaving"
            @copy="copyEditRow"
            @remove="removeEditRow"
            @crop="openCrop"
            @remove-image="removeEditImage"
            @color-change="loadInkHistory"
          />
          <div class="create-add-row">
            <el-button size="large" :disabled="editSaving" @click="addEditRow">+ 加一行</el-button>
          </div>
        </el-form-item>
      </el-form>
      <p class="table-note">
        所有修改只写入草稿：连续加行/改行版本号不变；点「定版发布」版本号才 +1，
        且只更新内容变化行的生效指针；放弃草稿后回到最新发布版。
      </p>
      <FilmImageCropDialog
        :model-value="cropVisible"
        :source="editForm.designImage"
        :row-key="cropRowKey"
        :row-label="cropRowLabel"
        @update:model-value="onCropVisibility"
        @confirm="applyCrop"
      />
      <template #footer>
        <el-button :disabled="editSaving" @click="editVisible = false">取消</el-button>
        <el-button v-if="hasDraft" :disabled="editSaving" @click="discardDraft">放弃草稿</el-button>
        <el-button :loading="editSaving" @click="saveDraft">保存草稿</el-button>
        <el-button type="primary" :loading="editSaving" @click="publishDraft">定版发布</el-button>
      </template>
    </AppDialog>

    <el-drawer v-model="versionVisible" title="版本" size="760px" class="version-drawer">
      <el-table :data="versionRows" size="small" border row-key="versionId">
        <el-table-column label="版本" width="100">
          <template #default="{ row }">V{{ row.versionNo }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="versionStatusEnum.getTagProps(row.status).type">
              {{ versionStatusEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="styleCount" label="行数" width="80" align="center" />
        <el-table-column label="发布时间" min-width="150">
          <template #default="{ row }">{{ row.publishedTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="viewVersion(row)">查看内容</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-dialog v-model="versionDetailVisible" title="版本内容" width="min(1100px, 96vw)" append-to-body>
      <FilmVersionDetail
        v-if="versionDetail"
        :detail="versionDetail"
        :previous="versionPrevious"
        :compare-state="versionCompareState"
      />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { printDescription } from '@/utils/printRequirements'
import '../components/filmFormControls.css'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import FilmImageUpload from '../components/FilmImageUpload.vue'
import FilmStylePickerDialog from '../components/FilmStylePickerDialog.vue'
import FilmBatchImagesDialog from '../components/FilmBatchImagesDialog.vue'
import FilmImageCropDialog from '../components/FilmImageCropDialog.vue'
import FilmStyleRowsEditor from '../components/FilmStyleRowsEditor.vue'
import type { FilmStyleEditorRow } from '../components/FilmStyleRowsEditor.vue'
import FilmVersionDetail from '../components/FilmVersionDetail.vue'
import type { FilmVersionDetailData, FilmVersionPrevious } from '../components/filmVersionDiff'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import StyleDisableImpactDialog from '@/components/printing/StyleDisableImpactDialog.vue'
import { listProductPage } from '@/api/product'
import { filmModelApi, filmVersionApi, loadStyleImage } from '@/api/product/film'
import type { FilmStyleLibraryRow } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'
import { FilmVersionStatusEnum as versionStatusEnum, StyleStatusEnum as styleStateEnum } from '@/enums/product/film'
import { FilmCenterStyleActionEnum as styleActionEnum } from '../enums'
import { applyFilmBatchImages, filmCenterStore } from '../mock'
import type { FilmBatchApplied, FilmBatchImage, FilmDraftStyle } from '../mock'
import type { FilmCropResult } from '../components/filmImageCrop'
import { useFilmCenterNav } from '../nav'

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

const { go } = useFilmCenterNav()
const products = ref<ProductLite[]>([])
const productsLoading = ref(false)
const selectedProductId = ref<number | null>(null)
const ledger = ref<Ledger | null>(null)
const ledgerLoading = ref(false)
let ledgerSeq = 0

const styles = computed(() => ledger.value?.styles ?? [])
const latestVersionText = computed(() => {
  const version = ledger.value?.currentVersion
  return version ? `最新版本 V${version.versionNo}（已发布）` : '尚未发布'
})
const hasDraft = computed(() => Boolean(ledger.value?.draftVersion))

async function loadProducts(preferredProductId?: number) {
  productsLoading.value = true
  try {
    const result: any = await listProductPage({ pageNum: 1, pageSize: 200 })
    const rows = result?.data?.records || result?.data?.list || []
    products.value = rows
      .map((row: any) => ({
        productId: Number(row.productId),
        productCode: String(row.productCode || ''),
        productName: String(row.productName || ''),
      }))
      .filter((row: ProductLite) => row.productId > 0)
    if (!products.value.length) {
      selectedProductId.value = null
      ledger.value = null
      return
    }
    const target = preferredProductId && products.value.some((row) => row.productId === preferredProductId)
      ? preferredProductId
      : selectedProductId.value && products.value.some((row) => row.productId === selectedProductId.value)
        ? selectedProductId.value
        : products.value[0].productId
    await selectProduct(target)
  } catch (error: any) {
    ElMessage.warning(error?.message || '产品列表加载失败')
  } finally {
    productsLoading.value = false
  }
}

async function selectProduct(productId: number) {
  selectedProductId.value = productId
  filmCenterStore.ui.focusProductId = String(productId)
  await loadLedger(productId)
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
  await loadLedger(selectedProductId.value)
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
/** 色版行操作记录（dev-20261208-154）：只读履历，不写库 */
const styleHistory = ref<Record<string, any>[]>([])
const styleHistoryLoading = ref(false)
const STYLE_ACTION_LABELS: Record<string, string> = {
  ACTIVATE: '启用',
  VOID: '作废',
  DISABLE: '停用',
  disableStyle: '停用',
  updateStyle: '编辑',
  deleteStyle: '删除',
}

function styleActionLabel(action: unknown): string {
  const key = String(action || '')
  return STYLE_ACTION_LABELS[key] || key || '操作'
}

function styleHistoryTime(row: Record<string, any>): string {
  return String(row.operateTime || '').replace('T', ' ').slice(0, 19)
}

async function loadStyleHistory(styleId: number): Promise<void> {
  styleHistory.value = []
  if (!styleId) return
  styleHistoryLoading.value = true
  try {
    const result: any = await filmModelApi.styleHistory(styleId, 1, 20)
    styleHistory.value = result?.data?.records || []
  } catch {
    styleHistory.value = []
  } finally {
    styleHistoryLoading.value = false
  }
}

function openStyleDetail(row: LedgerStyle) {
  drawerStyle.value = row
  drawerVisible.value = true
  void loadStyleHistory(Number(row.styleId))
}

function openDetail(row: LedgerStyle) { openStyleDetail(row) }

/* 新建菲林：一次提交落真实档案、主档、首版 V1、色版行与附件。
   dev-20261208-134：打开弹窗时按后端批量返回的已建档产品过滤候选，不对全量产品逐条请求；
   强制带入已建档产品时立即红字提示并禁用录入区与提交，后端 409 仍作最终兜底。 */
interface ProductCandidate { productId: number; code: string; name: string }
const ARCHIVED_PRODUCT_MESSAGE = '该产品已建立菲林规范，不能重复建档'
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
/** 正在复制图案的行；提交前必须读完，避免把空图当已上传。 */
const patternLoading = new Set<number>()
const pickedStyleIds = computed(() => form.rows.flatMap((row) => {
  const sourceId = sourceStyleIds.get(row.key)
  return sourceId ? [sourceId] : []
}))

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

function newDraftStyle(): FilmDraftStyle {
  rowSeq += 1
  return { key: rowSeq, name: '', colorNo: '', inkNo: '', printMethod: '丝印', surface: '', mesh: 300, image: '' }
}

function addStyleRow() {
  form.rows.push(newDraftStyle())
}

function copyRow(row: FilmDraftStyle) {
  rowSeq += 1
  form.rows.push({
    ...row,
    styleId: undefined,
    key: rowSeq,
    name: `${row.name || '色版'}副本`,
    inkHistory: row.inkHistory ? [...row.inkHistory] : undefined,
  })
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
function removeStyleImage(row: FilmDraftStyle) {
  row.image = ''
  row.imageFileId = null
  ;(row as any).imageRevision = ((row as any).imageRevision || 0) + 1
  batchApplied = batchApplied.filter((item) => item.rowKey !== row.key)
  ElMessage.success('已删除该行色版图片，可重新上传')
}

function removeStyleRow(index: number) {
  const removed = form.rows.splice(index, 1)[0]
  if (!removed) return
  sourceStyleIds.delete(removed.key)
  for (const image of batchImages.value) image.rowKeys = image.rowKeys.filter((key) => key !== removed.key)
  batchApplied = batchApplied.filter((item) => item.rowKey !== removed.key)
  delete cropImageKeys[String(removed.key)]
  if (String(cropRowKey.value) === String(removed.key)) onCropVisibility(false)
}

function openCrop(row: FilmDraftStyle) {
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

/** 从色版库加入：只复制主数据与图案，按新建行提交；来源色版不改写，同一条不能重复加入。 */
async function pickStyles(picked: FilmStyleLibraryRow[]) {
  if (!picked.length) return
  const added = new Set(pickedStyleIds.value)
  const copies: { row: FilmDraftStyle; source: FilmStyleLibraryRow }[] = []
  for (const source of picked) {
    if (!source.styleId || added.has(source.styleId)) continue
    rowSeq += 1
    const row: FilmDraftStyle = {
      key: rowSeq,
      name: source.name || '',
      colorNo: source.colorNo || '',
      inkNo: source.inkNo || '',
      printMethod: source.printSide || '',
      printOptions: source.printOptions,
      surface: source.finish || '',
      mesh: Number(source.mesh) > 0 ? Number(source.mesh) : 300,
      image: '',
    }
    sourceStyleIds.set(row.key, source.styleId)
    form.rows.push(row)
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
    batchApplied = applyFilmBatchImages(form.rows, images, batchApplied)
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
  const rows = form.rows.filter((row) => row.name.trim() || row.colorNo.trim() || row.image)
  if (!rows.length) { ElMessage.warning('至少录一个色版行'); return }
  for (let index = 0; index < rows.length; index += 1) {
    const row = rows[index]
    if (!row.name.trim()) { ElMessage.warning(`第 ${index + 1} 行请填写色版名称`); return }
    if (!row.colorNo.trim()) { ElMessage.warning(`第 ${index + 1} 行请填写色号`); return }
    if (!row.image) { ElMessage.warning(`第 ${index + 1} 行请上传色版图案`); return }
  }
  onCropVisibility(false)
  saving.value = true
  try {
    const body = new FormData()
    body.append('command', JSON.stringify({
      productId: candidate.productId,
      filmName: form.filmName.trim() || undefined,
      styles: rows.map((row) => ({
        name: row.name.trim(),
        colorNo: row.colorNo.trim(),
        inkNo: row.inkNo?.trim() || undefined,
        printSide: row.printMethod || undefined,
        printOptions: row.printOptions || undefined,
        finish: row.surface.trim() || undefined,
        mesh: Number(row.mesh) > 0 ? Number(row.mesh) : undefined,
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

/* 编辑规范（dev-20261208-137）：所有改动只写 film_version DRAFT，定版发布才 +1 版本。 */
type EditRow = FilmStyleEditorRow & { styleNo?: string; originalImage?: string }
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

/** 任务码 dev-20261217-017：编辑规范时把本产品游离草稿带入可编辑列表，保存后由现有定版发布。 */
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
  editForm.rows.push({ key: editRowSeq, name: '', colorNo: '', inkNo: '', printMethod: '丝印', surface: '', mesh: 300, image: '' })
}

function copyEditRow(row: EditRow) {
  editRowSeq += 1
  editForm.rows.push({ ...row, styleId: undefined, styleNo: undefined, key: editRowSeq, name: `${row.name || '色版'}副本`, imageRevision: undefined })
}

function removeEditRow(index: number) {
  const removed = editForm.rows.splice(index, 1)[0]
  if (!removed) return
  delete cropImageKeys[String(removed.key)]
  if (String(cropRowKey.value) === String(removed.key)) cropVisible.value = false
}

function removeEditImage(row: EditRow) {
  row.image = ''
  row.imageFileId = null
  row.imageRevision = (row.imageRevision || 0) + 1
  ElMessage.success('已删除该行色版图片，可重新上传')
}

function editImageChanged(row: EditRow): boolean {
  if (!row.styleId) return Boolean(row.image)
  return Boolean(row.image) && row.image !== row.originalImage
}

async function persistDraft() {
  if (!selectedProductId.value) throw new Error('请先选择产品')
  const rows = editForm.rows.filter((row) => row.name.trim() || row.colorNo.trim() || row.image)
  if (!rows.length) throw new Error('至少保留一个色版行')
  for (let index = 0; index < rows.length; index += 1) {
    const row = rows[index]
    if (!row.name.trim()) throw new Error(`第 ${index + 1} 行请填写色版名称`)
    if (!row.colorNo.trim()) throw new Error(`第 ${index + 1} 行请填写色号`)
    if (!row.styleId && !row.image) throw new Error(`第 ${index + 1} 行请上传色版图案`)
  }
  const body = new FormData()
  body.append('command', JSON.stringify({
    filmName: editForm.filmName.trim() || undefined,
    designFileId: editForm.designFileId,
    styles: rows.map((row) => ({
      styleId: row.styleId ? Number(row.styleId) : undefined,
      name: row.name.trim(),
      colorNo: row.colorNo.trim(),
      inkNo: row.inkNo?.trim() || undefined,
      printSide: row.printMethod || undefined,
        printOptions: row.printOptions || undefined,
      finish: row.surface.trim() || undefined,
      mesh: Number(row.mesh) > 0 ? Number(row.mesh) : undefined,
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
    ElMessage.success('草稿已保存，版本号未变')
  } catch (error: any) {
    if (!apiErrorShown(error)) ElMessage.warning(error?.message || '草稿保存失败')
  } finally {
    editSaving.value = false
  }
}

async function publishDraft() {
  if (editSaving.value || !selectedProductId.value) return
  editSaving.value = true
  try {
    const saved = await persistDraft()
    const result: any = await filmModelApi.publishDraft(selectedProductId.value, { expectedRevision: saved.revision })
    const data = result?.data || {}
    const skipped = Number(data.skippedVoidCount) || 0
    ElMessage.success(`定版发布成功：V${data.versionNo || ''}，${data.changedRowCount || 0} 行换版${skipped > 0 ? `，已跳过 ${skipped} 行已作废色版` : ''}`)
    editVisible.value = false
    await refreshStyles()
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
  } catch (error: any) {
    if (!apiErrorShown(error)) ElMessage.warning(error?.message || '定版发布失败')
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

/* 版本抽屉：已发布与草稿都列出，行数取版本快照 styles 长度。 */
const versionVisible = ref(false)
const versionLoading = ref(false)
const versionRows = ref<any[]>([])
const versionDetailVisible = ref(false)
const versionDetail = ref<FilmVersionDetailData | null>(null)
const versionPrevious = ref<FilmVersionPrevious | null>(null)
const versionCompareState = ref<'first' | 'ready' | 'unavailable'>('first')
let versionDetailSeq = 0

async function openVersions() {
  if (!selectedProductId.value) return
  versionVisible.value = true
  versionLoading.value = true
  try {
    const result: any = await filmVersionApi.versions(selectedProductId.value, { pageNum: 1, pageSize: 50 })
    versionRows.value = result?.data?.records || []
  } catch (error: any) {
    ElMessage.warning(error?.message || '版本列表加载失败')
  } finally {
    versionLoading.value = false
  }
}

/** 版本列表按版本号倒序；取当前版本之前最近的一版作为对比基准。 */
async function previousVersionRow(row: any): Promise<any | null> {
  if (!versionRows.value.length && selectedProductId.value) {
    const result: any = await filmVersionApi.versions(selectedProductId.value, { pageNum: 1, pageSize: 50 })
    versionRows.value = result?.data?.records || []
  }
  const versionNo = Number(row.versionNo)
  if (!Number.isFinite(versionNo)) return null
  return versionRows.value
    .filter((item) => Number(item.versionNo) < versionNo)
    .sort((left, right) => Number(right.versionNo) - Number(left.versionNo))[0] || null
}

/** 详情接口返回 { master, version, content }；发布人/时间详情缺省时回退版本列表行。 */
async function viewVersion(row: any) {
  if (!selectedProductId.value) return
  const productId = selectedProductId.value
  const seq = ++versionDetailSeq
  try {
    const result: any = await filmVersionApi.detail(productId, Number(row.versionId))
    if (seq !== versionDetailSeq) return
    const data = result?.data || {}
    const version = data.version || {}
    const styles = Array.isArray(data.content?.styles) ? data.content.styles : []
    versionDetail.value = {
      versionId: Number(version.versionId ?? row.versionId),
      versionNo: Number(version.versionNo ?? row.versionNo),
      status: String(version.status ?? row.status ?? ''),
      publishedBy: version.publishedBy ?? row.publishedBy ?? null,
      publishedTime: version.publishedTime ?? row.publishedTime ?? null,
      styles,
    }
    versionPrevious.value = null
    versionCompareState.value = 'first'
    let previous: any | null = null
    try {
      previous = await previousVersionRow(row)
    } catch {
      if (seq !== versionDetailSeq) return
      versionCompareState.value = 'unavailable'
      versionDetailVisible.value = true
      return
    }
    if (seq !== versionDetailSeq) return
    if (!previous) {
      // 版本号从 1 连续递增：V1 才是首版，取不到更早版本只能降级提示。
      versionCompareState.value = Number(row.versionNo) > 1 ? 'unavailable' : 'first'
      versionDetailVisible.value = true
      return
    }
    try {
      const previousResult: any = await filmVersionApi.detail(productId, Number(previous.versionId))
      if (seq !== versionDetailSeq) return
      const previousData = previousResult?.data || {}
      const previousStyles = previousData.content?.styles
      if (Array.isArray(previousStyles) && previousStyles.length) {
        versionPrevious.value = {
          versionNo: Number(previousData.version?.versionNo ?? previous.versionNo),
          styles: previousStyles,
        }
        versionCompareState.value = 'ready'
      } else {
        versionCompareState.value = 'unavailable'
      }
    } catch {
      if (seq !== versionDetailSeq) return
      versionCompareState.value = 'unavailable'
    }
    versionDetailVisible.value = true
  } catch (error: any) {
    if (seq !== versionDetailSeq) return
    ElMessage.warning(error?.message || '版本内容加载失败')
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
  openVersions,
  viewVersion,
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
.product-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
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
.style-history {
  margin-top: 14px;
}
.style-history-title {
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 600;
  color: #303133;
}
.style-history-body {
  min-height: 60px;
}
.style-history-line {
  display: flex;
  align-items: center;
  gap: 8px;
}
.style-history-operator {
  color: #606266;
  font-size: 12px;
}
.style-history-desc {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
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
