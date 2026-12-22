<template>
  <div class="app-container film-center-page">
    <div class="page-actions">
      <el-button type="primary" class="issue-button" :loading="issueLoading" @click="openIssue"
        >出片申请</el-button
      >
    </div>
    <FilmSplitDialog v-model="splitVisible" :copy="splitCopy" @split="onSplitDone" />
    <AppDialog v-model="issueVisible" title="出片申请" width="min(1180px, 96vw)" destroy-on-close>
      <div v-loading="issueLoading">
        <el-form label-width="96px" class="issue-form">
          <el-form-item label="产品" required>
            <el-select
              v-model="issueProductIds"
              multiple
              filterable
              placeholder="可多选；选多个产品即为拼版"
              style="width: 100%"
              @change="onIssueProductsChange"
            >
              <el-option
                v-for="product in archivedProducts"
                :key="product.productId"
                :label="`${product.productCode} ${product.productName}`"
                :value="product.productId"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="出片数量">
            <el-input-number
              v-model="issueQuantity"
              :min="1"
              :max="5000"
              controls-position="right"
            />
            <span class="muted unit">张</span>
          </el-form-item>
          <el-form-item label="底片图" required>
            <div v-if="issueDesignAuto" class="issue-design-auto">
              <el-tag type="success">使用档案设计图</el-tag>
              <span class="muted"
                >单产品且当前生效版本行全选，直接使用该产品菲林档案的完整设计图。</span
              >
            </div>
            <div v-else class="issue-design-upload">
              <FilmImageUpload
                v-model="issueDesignImage"
                choose-label="上传本次底片图"
                replace-label="重新上传"
              />
              <p class="muted">多产品或未全选时，必须上传本次出片的底片图。</p>
            </div>
          </el-form-item>
          <el-form-item label="说明">
            <el-input
              v-model="issueRemark"
              maxlength="500"
              show-word-limit
              placeholder="选填"
              style="width: 420px"
            />
          </el-form-item>
        </el-form>

        <div v-for="group in issueGroups" :key="group.productId" class="issue-product-group">
          <div class="cover-title">
            {{ group.productCode }} {{ group.productName }}
            <span class="muted">（{{ group.rows.length }} 行，当前生效版本）</span>
          </div>
          <el-checkbox-group
            v-model="issueSelected[group.productId]"
            @change="onIssueSelectionChange"
          >
            <el-checkbox v-for="style in group.rows" :key="style.styleId" :value="style.styleId">
              {{ style.styleNo }} {{ style.name }}
              <span class="muted">{{ style.colorNo }} · V{{ style.effectiveVersionNo }}</span>
            </el-checkbox>
          </el-checkbox-group>
        </div>
        <p v-if="!issueGroups.length && !issueLoading" class="muted">
          请选择已建档产品，并按产品勾选色版行；生成后覆盖行与各自版本写入底片。
        </p>
      </div>
      <template #footer>
        <el-button :disabled="issueSubmitting" @click="issueVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="issueSubmitting"
          :disabled="!canIssue"
          @click="submitIssue"
          >提交申请</el-button
        >
      </template>
    </AppDialog>

    <AppDialog v-model="receiveVisible" title="回片登记" width="min(560px, 96vw)" destroy-on-close>
      <el-form label-width="96px" class="receive-form">
        <el-form-item label="片号">
          <span>{{ receiveTarget?.copyNo }}</span>
          <span class="muted">申请时已确定，回片不改片号</span>
        </el-form-item>
        <el-form-item label="尺寸" required>
          <FilmSizeInput v-model="receiveForm.size" :disabled="receiving" />
        </el-form-item>
        <el-form-item label="材质">
          <el-input v-model="receiveForm.material" maxlength="200" placeholder="如 PET" />
        </el-form-item>
        <el-form-item label="厚度(mm)">
          <el-input-number
            v-model="receiveForm.thicknessMm"
            :min="0.001"
            :max="9999999.999"
            :precision="3"
            :step="0.001"
            controls-position="right"
          />
        </el-form-item>
        <el-form-item label="位置" required>
          <FilmLocationPicker
            v-model="receiveForm.locationId"
            v-model:slotNo="receiveForm.slotNo"
            :disabled="receiving"
          />
          <span class="muted">仅可选菲林仓 WH-FLM 的启用末级格；小格号 1-99 可留空（空=整个大格）。</span>
        </el-form-item>
        <p class="muted">
          回片登记后这张底片转「可用」，才能用于晒版与齐套；出片/回片时间与操作人进追溯。
        </p>
      </el-form>
      <template #footer>
        <el-button :disabled="receiving" @click="receiveVisible = false">取消</el-button>
        <el-button type="primary" :loading="receiving" @click="submitReceive">确认回片</el-button>
      </template>
    </AppDialog>

    <el-card shadow="never" class="filter-card">
      <el-form inline>
        <el-form-item label="产品">
          <el-select
            v-model="productFilter"
            clearable
            filterable
            placeholder="全部产品"
            style="width: 240px"
            @change="searchCopies"
          >
            <el-option
              v-for="product in products"
              :key="product.productId"
              :label="`${product.productCode} ${product.productName}`"
              :value="product.productId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 150px" @change="searchCopies">
            <el-option
              v-for="item in copyStatusEnum.items"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="keyword"
            clearable
            placeholder="片号 / 色版号 / 请求单"
            style="width: 220px"
            @keyup.enter="searchCopies"
            @clear="searchCopies"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="searchCopies">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="card-title">
          底片列表
          <span class="muted">共 {{ copiesTotal }} 张</span>
        </div>
      </template>
      <el-table :data="filtered" border stripe size="small" row-key="copyId">
        <el-table-column prop="copyNo" label="片号" width="150" />
        <el-table-column label="产品" width="150">
          <template #default="{ row }">{{ coveredProductLabel(row.covers) }}</template>
        </el-table-column>
        <el-table-column label="档案" width="190">
          <template #default="{ row }">
            <template v-if="row.impositionNo">
              <span>{{ row.impositionNo }}</span>
              <el-tag size="small" type="primary" class="source-tag">拼版</el-tag>
              <span v-if="row.impositionName" class="muted block">{{ row.impositionName }}</span>
            </template>
            <template v-else-if="row.filmNo || row.filmName">
              <span>{{ row.filmNo || '—' }}</span>
              <span v-if="row.filmName" class="muted block">{{ row.filmName }}</span>
            </template>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="覆盖色版" min-width="290">
          <template #default="{ row }">
            <div class="cover-list">
              <el-tag
                v-for="cover in row.covers"
                :key="`${row.copyId}-${cover.styleId}`"
                size="small"
                class="cover-tag"
              >
                {{ cover.styleNo || `#${cover.styleId}` }}
                <template v-if="row.filmVersionNo"> · V{{ row.filmVersionNo }}</template>
              </el-tag>
              <span v-if="!row.covers.length" class="muted">未记录覆盖色版</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="来源版本" width="100" align="center">
          <template #default="{ row }">
            <template v-if="row.impositionNo">拼版</template>
            <template v-else>{{ row.filmVersionNo ? `V${row.filmVersionNo}` : '—' }}</template>
          </template>
        </el-table-column>
        <el-table-column label="请求单" width="160">
          <template #default="{ row }">{{ row.requestNo || '—' }}</template>
        </el-table-column>
        <el-table-column label="存放位置" min-width="220">
          <template #default="{ row }">{{ copyLocationLabel(row) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="copyStatusEnum.getTagProps(row.status).type">
              {{ copyStatusEnum.getLabel(row.status) || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="登记时间" width="160">
          <template #default="{ row }">{{ row.createTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === copyStatusEnum.REQUESTED.value">
              <el-button
                link
                type="primary"
                :disabled="actingCopyId === row.copyId"
                @click="issueCopy(row)"
                >出片</el-button
              >
            </template>
            <template v-else-if="row.status === copyStatusEnum.ISSUED.value">
              <el-button
                link
                type="warning"
                :disabled="actingCopyId === row.copyId"
                @click="openReceive(row)"
                >回片</el-button
              >
            </template>
            <template v-else>
              <el-button v-if="canSplit(row)" link type="warning" @click="openSplit(row)"
                >拆片</el-button
              >
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination class="list-pagination" :current-page="pageNum" :page-size="pageSize" :page-sizes="[20, 50, 100]" :total="copiesTotal" layout="total, sizes, prev, pager, next, jumper" @current-change="changePage" @size-change="changePageSize" />
      <p v-if="!loading && !filtered.length" class="muted empty">
        没有符合条件的底片；可用「出片申请」按产品与色版行提交申请，再按状态出片、回片。
      </p>
    </el-card>

    <el-drawer
      v-model="detailVisible"
      title="底片详情"
      size="640px"
      append-to-body
      destroy-on-close
    >
      <template v-if="activeCopy">
        <el-descriptions :column="2" border size="small" v-loading="detailLoading">
          <el-descriptions-item label="片号">{{ activeCopy.copyNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="copyStatusEnum.getTagProps(activeCopy.status).type">
              {{ copyStatusEnum.getLabel(activeCopy.status) || activeCopy.status }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="来源版本">{{ detailVersionLabel }}</el-descriptions-item>
          <el-descriptions-item label="来源">
            <el-tag size="small" :type="detailSourceLabel === '拼版' ? 'primary' : 'info'">{{
              detailSourceLabel
            }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="底片图来源">
            <el-tag size="small" :type="detailDesignSourceType">{{
              detailDesignSourceLabel
            }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item v-if="detailDesignUrl" label="设计图 / 拼版图">
            <el-image
              :src="detailDesignUrl"
              :preview-src-list="[detailDesignUrl]"
              preview-teleported
              fit="contain"
              class="detail-design-image"
            />
          </el-descriptions-item>
          <el-descriptions-item label="所属档案">{{ detailFilmLabel }}</el-descriptions-item>
          <el-descriptions-item label="请求单">{{
            activeCopy.requestNo || '—'
          }}</el-descriptions-item>
          <el-descriptions-item label="登记时间">{{
            activeCopy.createTime || '—'
          }}</el-descriptions-item>
          <el-descriptions-item label="回片时间">{{
            activeCopy.receivedTime || '—'
          }}</el-descriptions-item>
          <el-descriptions-item label="存放位置">{{ copyLocationLabel(activeCopy) }}</el-descriptions-item>
        </el-descriptions>

        <div v-if="activeCopy.parentCopyId" class="copy-design-edit">
          <h4>子片图</h4>
          <p class="muted">
            换图会新增附件并保留旧图，旧/新附件 ID、操作人、时间与原因记入维护履历。
          </p>
          <el-input
            v-if="hasCopyDesign"
            v-model="copyDesignReason"
            maxlength="200"
            show-word-limit
            placeholder="换图原因（换图必填）"
            class="copy-design-reason"
          />
          <AttachmentUploader
            :key="`${activeCopy.copyId}-${detail?.designFileId || 'none'}`"
            biz-type="film_copy"
            :biz-id="activeCopy.copyId"
            :multiple="false"
            :accept="['.png', '.jpg', '.jpeg', '.tiff', '.tif']"
            :disabled="hasCopyDesign && !copyDesignReason.trim()"
            :button-text="hasCopyDesign ? '更换子片图' : '上传子片图'"
            tip="只收 PNG/JPG/TIFF，大小沿用附件上限 10MB"
            @success="onCopyDesignUploaded"
          />
        </div>

        <h4>覆盖色版行</h4>
        <CoverageStyleTable :rows="detailCovers" />

        <h4>已晒网版</h4>
        <el-table :data="copyPlates" size="small" border v-loading="platesLoading">
          <el-table-column prop="plateNo" label="网版号" width="150" />
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="plateStatusEnum.getTagProps(row.status).type">
                {{ plateStatusEnum.getLabel(row.status) || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="拼版号" width="140">
            <template #default="{ row }">{{ row.impositionNos.join('、') || '—' }}</template>
          </el-table-column>
          <el-table-column label="实际覆盖色版" min-width="180">
            <template #default="{ row }">{{ row.coveredStyleLabels.join('、') || '—' }}</template>
          </el-table-column>
        </el-table>
        <p v-if="!platesLoading && !copyPlates.length" class="muted">尚未用这张片晒版。</p>

        <div class="drawer-actions">
          <el-button type="primary" plain @click="openTrace">整链追溯</el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import CoverageStyleTable from '@/components/printing/CoverageStyleTable.vue'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import FilmSplitDialog from '../components/FilmSplitDialog.vue'
import FilmImageUpload from '../components/FilmImageUpload.vue'
import FilmLocationPicker from '@/components/FilmLocationPicker.vue'
import FilmSizeInput from '@/components/FilmSizeInput.vue'
import { FILM_SIZE_REQUIRED_MESSAGE } from '@/components/filmSize'
import { attachmentApi } from '@/api/system/attachment'
import { listProductPage } from '@/api/product'
import { filmModelApi, filmVersionApi, parseFilmPlateSources } from '@/api/product/film'
import type { FilmPlateRow, FilmPlateSource } from '@/api/product/film'
import {
  FilmCopyStatusEnum as copyStatusEnum,
  FilmVersionStatusEnum as versionStatusEnum,
} from '@/enums/product/film'
import { ScreenPlateStatusEnum as plateStatusEnum } from '@/enums/engineering/resource'
import { filmCenterStore } from '../mock'
import { useFilmCenterNav } from '../nav'

interface ProductLite {
  productId: number
  productCode: string
  productName: string
}
interface CopyCover {
  styleId: number
  styleNo?: string
  name?: string | null
  colorNo?: string | null
  productId?: number
  productCode?: string | null
  productName?: string | null
}
interface CopyRow {
  copyId: number
  copyNo: string
  status: string
  location?: string | null
  locationId?: number | null
  locationCode?: string | null
  locationName?: string | null
  slotNo?: number | null
  filmId?: number | null
  filmNo?: string | null
  filmName?: string | null
  parentCopyId?: number | null
  filmVersionId?: number | null
  filmVersionNo?: number | null
  impositionId?: number | null
  impositionNo?: string | null
  impositionName?: string | null
  designFileId?: number | null
  designSourceJson?: any
  requestId?: number | null
  requestNo?: string | null
  revision: number
  createTime?: string | null
  receivedTime?: string | null
  covers: CopyCover[]
}
interface IssueStyleRow {
  styleId: number
  styleNo: string
  name: string
  colorNo: string
  effectiveVersionNo: number
}
interface IssueProductGroup {
  productId: number
  productCode: string
  productName: string
  rows: IssueStyleRow[]
}
interface PlateWithSources extends FilmPlateRow {
  sources: FilmPlateSource[]
  coveredStyleLabels: string[]
  impositionNos: string[]
}

const route = useRoute()
const router = useRouter()
const pageNum = ref(1)
const pageSize = ref(20)
let listSequence = 0
const { go } = useFilmCenterNav()

const products = ref<ProductLite[]>([])
const copies = ref<CopyRow[]>([])
const copiesTotal = ref(0)
const loading = ref(false)
const productFilter = ref<number | ''>(routeProductId())
const statusFilter = ref('')
const keyword = ref('')
const pendingStyleId = ref(Number(filmCenterStore.ui.pendingIssueStyleId || 0) || 0)
filmCenterStore.ui.pendingIssueStyleId = ''

// 产品/状态/关键字由后端在分页前筛选，不再二次过滤当前页。
const filtered = computed(() => copies.value)
function routeProductId(): number | '' {
  const value = typeof route.query.productId === 'string' ? Number(route.query.productId) : NaN
  return Number.isSafeInteger(value) && value > 0 ? value : ''
}

function productLabelOf(productId?: number): string {
  if (!productId) return '—'
  const product = products.value.find((row) => row.productId === productId)
  return product ? `${product.productCode} ${product.productName}` : `#${productId}`
}

function coverProductLabel(cover: CopyCover): string {
  if (cover.productCode || cover.productName)
    return [cover.productCode, cover.productName].filter(Boolean).join(' ')
  return productLabelOf(cover.productId)
}

function coveredProductLabel(covers: CopyCover[]): string {
  const labels = Array.from(
    new Set(
      covers.map((cover) => coverProductLabel(cover)).filter((label) => label && label !== '—')
    )
  )
  return labels.length ? labels.join(' / ') : '—'
}

function normalizeCopy(row: any): CopyRow {
  return {
    ...row,
    copyId: Number(row.copyId),
    locationId: row.locationId != null ? Number(row.locationId) : null,
    locationCode: row.locationCode || null,
    locationName: row.locationName || null,
    slotNo: row.slotNo != null && row.slotNo !== '' ? Number(row.slotNo) : null,
    filmId: row.filmId != null ? Number(row.filmId) : null,
    parentCopyId: row.parentCopyId != null ? Number(row.parentCopyId) : null,
    filmVersionId: row.filmVersionId != null ? Number(row.filmVersionId) : null,
    filmVersionNo:
      row.filmVersionNo != null && row.filmVersionNo !== '' ? Number(row.filmVersionNo) : null,
    impositionId: row.impositionId != null ? Number(row.impositionId) : null,
    impositionNo: row.impositionNo || null,
    impositionName: row.impositionName || null,
    designFileId: row.designFileId != null ? Number(row.designFileId) : null,
    designSourceJson: row.designSourceJson || null,
    revision: Number(row.revision ?? 0),
    covers: Array.isArray(row.covers)
      ? row.covers.map((cover: any) => ({
          ...cover,
          styleId: Number(cover.styleId),
          productId: cover.productId != null ? Number(cover.productId) : undefined,
        }))
      : [],
  }
}

async function loadProducts() {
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
  } catch (error: any) {
    ElMessage.warning(error?.message || '产品列表加载失败')
  }
}

async function loadCopies() {
  const current = ++listSequence
  loading.value = true
  try {
    const result: any = await filmModelApi.copies({
      productId: productFilter.value || undefined,
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value, pageSize: pageSize.value,
    })
    if (current !== listSequence) return
    copies.value = (result?.data?.records || []).map(normalizeCopy)
    copiesTotal.value = Number(result?.data?.total || 0)
    if (!copies.value.length && copiesTotal.value > 0 && pageNum.value > 1) {
      const lastPage = Math.max(1, Math.ceil(copiesTotal.value / pageSize.value))
      if (lastPage !== pageNum.value) { pageNum.value = lastPage; return await loadCopies() }
    }
  } catch (error: any) {
    if (current !== listSequence) return
    copies.value = []; copiesTotal.value = 0
    ElMessage.warning(error?.message || '底片列表加载失败')
  } finally { if (current === listSequence) loading.value = false }
}
function searchCopies() { pageNum.value = 1; return loadCopies() }
function changePage(page: number) { if (page === pageNum.value) return; pageNum.value = page; void loadCopies() }
function changePageSize(size: number) { if (size === pageSize.value) return; pageSize.value = size; void searchCopies() }
watch(() => [route.path, route.query.productId], () => {
  if (route.path !== '/film-center/copies') return
  const id = routeProductId()
  if (id !== productFilter.value) { productFilter.value = id; void searchCopies() }
})
onBeforeUnmount(() => listSequence++)

/* ---------- 出片：多产品 + 按产品勾选色版行（dev-20261208-165） ---------- */
const issueVisible = ref(false)
const issueLoading = ref(false)
const issueSubmitting = ref(false)
const issueProductIds = ref<number[]>([])
const issueSelected = ref<Record<number, number[]>>({})
const issueGroups = ref<IssueProductGroup[]>([])
const issueDesignImage = ref('')
const issueQuantity = ref(1)
const issueRemark = ref('')
const archivedProductIds = ref<number[]>([])

const archivedProducts = computed(() =>
  products.value.filter((product) => archivedProductIds.value.includes(product.productId))
)
const issueSelectedIds = computed(() =>
  issueGroups.value.flatMap((group) => issueSelected.value[group.productId] || [])
)
/** 单产品且该产品当前生效版本的行全选时，后端直接用档案设计图；其余必须上传。 */
const issueDesignAuto = computed(() => {
  if (issueGroups.value.length !== 1) return false
  const group = issueGroups.value[0]
  if (!group.rows.length) return false
  const selected = new Set(issueSelected.value[group.productId] || [])
  return group.rows.every((row) => selected.has(row.styleId))
})
const canIssue = computed(() => {
  if (!issueGroups.value.length || !issueSelectedIds.value.length) return false
  if (!issueDesignAuto.value && !issueDesignImage.value) return false
  const quantity = Number(issueQuantity.value)
  return Number.isInteger(quantity) && quantity >= 1 && quantity <= 5000
})

function fileFromDataUrl(dataUrl: string, name: string): File {
  const match = /^data:([^;,]+);base64,(.*)$/s.exec(dataUrl)
  if (!match) throw new Error('底片图读取失败，请重新上传')
  const mime = match[1] || 'image/png'
  const binary = atob(match[2])
  const bytes = new Uint8Array(binary.length)
  for (let index = 0; index < binary.length; index += 1) bytes[index] = binary.charCodeAt(index)
  return new File([bytes], name, { type: mime })
}

function newOperationId(): string {
  return 'fc-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
}

async function openIssue() {
  issueVisible.value = true
  issueLoading.value = true
  try {
    if (!products.value.length) await loadProducts()
    const result: any = await filmModelApi.archivedProductIds()
    archivedProductIds.value = (Array.isArray(result?.data) ? result.data : []).map(Number)
    issueProductIds.value = []
    issueSelected.value = {}
    issueGroups.value = []
    issueDesignImage.value = ''
    issueQuantity.value = 1
    issueRemark.value = ''
    const focus = Number(filmCenterStore.ui.focusProductId || 0)
    const preset = pendingStyleId.value
    pendingStyleId.value = 0
    if (focus && archivedProductIds.value.includes(focus)) {
      issueProductIds.value = [focus]
      await loadIssueGroups(preset)
    }
  } catch (error: any) {
    ElMessage.warning(error?.message || '出片数据加载失败')
  } finally {
    issueLoading.value = false
  }
}

async function onIssueProductsChange() {
  issueLoading.value = true
  try {
    await loadIssueGroups(0)
  } catch (error: any) {
    ElMessage.warning(error?.message || '色版行加载失败')
  } finally {
    issueLoading.value = false
  }
}

/** 每个产品只列当前生效版本且有生效指针的行；作废/停用不出现。 */
async function loadIssueGroups(presetStyleId = 0) {
  const productIds = [...issueProductIds.value]
  const groups: IssueProductGroup[] = []
  const selected: Record<number, number[]> = {}
  for (const productId of productIds) {
    const ledgerResult: any = await filmModelApi.productFilmLedger(productId)
    const ledger = ledgerResult?.data || null
    if (!ledger?.hasArchive) continue
    const product = products.value.find((row) => row.productId === productId)
    const rows: IssueStyleRow[] = (Array.isArray(ledger.styles) ? ledger.styles : [])
      .filter((row: any) => row.status === 'ACTIVE' && row.effectiveVersionId)
      .map((row: any) => ({
        styleId: Number(row.styleId),
        styleNo: String(row.styleNo || ''),
        name: String(row.name || ''),
        colorNo: String(row.colorNo || ''),
        effectiveVersionNo: Number(row.effectiveVersionNo || 0),
      }))
    if (!rows.length) continue
    groups.push({
      productId,
      productCode: String(product?.productCode || ''),
      productName: String(product?.productName || ''),
      rows,
    })
    selected[productId] =
      presetStyleId && rows.some((row) => row.styleId === presetStyleId)
        ? [presetStyleId]
        : rows.map((row) => row.styleId)
  }
  issueGroups.value = groups
  issueSelected.value = selected
}

function onIssueSelectionChange() {
  // v-model 已更新；这里只触发依赖 selected 的计算（模板中 issueDesignAuto/canIssue 自动响应）。
}

async function submitIssue() {
  if (!issueGroups.value.length || !issueSelectedIds.value.length) {
    ElMessage.warning('请至少选择一个色版行')
    return
  }
  if (!issueDesignAuto.value && !issueDesignImage.value) {
    ElMessage.warning('请上传本次出片的底片图')
    return
  }
  const quantity = Number(issueQuantity.value)
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > 5000) {
    ElMessage.warning('出片数量必须为 1 至 5000 的整数张')
    return
  }
  issueSubmitting.value = true
  try {
    const body = new FormData()
    body.append(
      'command',
      JSON.stringify({
        products: issueGroups.value.map((group) => ({
          productId: group.productId,
          styleIds: [...(issueSelected.value[group.productId] || [])],
        })),
        quantity,
        unit: '张',
        remark: issueRemark.value.trim() || undefined,
        operationId: newOperationId(),
      })
    )
    if (!issueDesignAuto.value)
      body.append('design', fileFromDataUrl(issueDesignImage.value, 'film-copy-design.png'))
    const result: any = await filmModelApi.applyIssue(body)
    const data = result?.data || {}
    const copyIds: number[] = Array.isArray(data.copyIds) ? data.copyIds.map(Number) : []
    ElMessage.success(
      `已提交出片申请 ${copyIds.length || quantity} 张（${data.styleCount ?? 0} 个色版行），待出片`
    )
    issueVisible.value = false
    await loadCopies()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '出片申请失败')
  } finally {
    issueSubmitting.value = false
  }
}

/* ---------- 拆片（dev-20261209-002）：实物层，历史拼版片也可拆 ---------- */
const splitVisible = ref(false)
const splitCopy = ref<CopyRow | null>(null)

function canSplit(row: CopyRow): boolean {
  return [copyStatusEnum.AVAILABLE.value, copyStatusEnum.REMAINING.value].some(
    (status) => status === row.status
  )
}

function openSplit(row: CopyRow) {
  splitCopy.value = row
  splitVisible.value = true
}

async function onSplitDone(result: any) {
  const childIds = Array.isArray(result?.childCopyIds) ? result.childCopyIds.map(Number) : []
  await loadCopies()
  const first = copies.value.find((row) => childIds.includes(row.copyId))
  if (first) await openDetail(first)
}

/* ---------- 列表详情 ---------- */
const detailVisible = ref(false)
const activeCopyId = ref<number | null>(null)
const detail = ref<any>(null)
const detailLoading = ref(false)
const receiving = ref(false)
const copyDesignReason = ref('')
const copyPlates = ref<PlateWithSources[]>([])
const platesLoading = ref(false)
const activeCopy = computed(
  () => copies.value.find((row) => row.copyId === activeCopyId.value) || null
)
const detailImpositionLabel = computed(() => {
  const impositionNo = detail.value?.impositionNo || activeCopy.value?.impositionNo
  if (!impositionNo) return ''
  const name = detail.value?.impositionName || activeCopy.value?.impositionName
  return [impositionNo, name].filter(Boolean).join(' ')
})
const detailVersionLabel = computed(() => {
  if (detailImpositionLabel.value) return '拼版（各行自带版本）'
  const versionNo = detail.value?.filmVersionNo ?? activeCopy.value?.filmVersionNo
  return versionNo
    ? `V${versionNo}`
    : detail.value?.versionSource === 'FILM'
      ? '历史档案（无版本）'
      : '—'
})
const detailFilmLabel = computed(() => {
  // 拼版片 film_id 为空属正常：所属档案位置显示拼版号，来源另标「拼版」。
  if (detailImpositionLabel.value) return detailImpositionLabel.value
  const film = detail.value?.film
  const filmNo = film?.filmNo || activeCopy.value?.filmNo
  const filmName = film?.filmName || film?.name || activeCopy.value?.filmName
  return [filmNo, filmName].filter(Boolean).join(' ') || '—'
})
const detailSourceLabel = computed(() => (detailImpositionLabel.value ? '拼版' : '档案'))
const detailDesignSourceLabel = computed(() => {
  const source = detail.value?.designSource || activeCopy.value?.designSourceJson
  const code = source?.source
  if (code === 'ARCHIVE') return '档案设计图'
  if (code === 'UPLOAD') return '本次上传'
  if (code === 'CROP') return '母图裁剪'
  return code ? String(code) : '—'
})
const detailDesignSourceType = computed<'success' | 'primary' | 'info'>(() => {
  if (detailDesignSourceLabel.value === '档案设计图') return 'success'
  if (detailDesignSourceLabel.value === '—') return 'info'
  return 'primary'
})
const hasCopyDesign = computed(() =>
  Boolean(detail.value?.designFileId ?? activeCopy.value?.designFileId)
)
/** 实体片自己的设计图/拼版图（film_copy.design_file_id）：出片时由拼版图写入。 */
const detailDesignUrl = computed(() => {
  const fileId = detail.value?.designFileId ?? activeCopy.value?.designFileId
  return fileId ? attachmentApi.downloadUrl(Number(fileId)) : ''
})
const detailCovers = computed(() => {
  const copy = activeCopy.value
  if (!copy) return []
  const styles =
    Array.isArray(detail.value?.styles) && detail.value.styles.length
      ? detail.value.styles
      : copy.covers
  return styles.map((style: any) => {
    const styleId = Number(style.styleId)
    const cover = copy.covers.find((row) => row.styleId === styleId)
    // 拼版片每行版本不同：优先用详情快照里的行版本号，单产品片沿用整片版本。
    const versionNo = style.versionNo != null ? Number(style.versionNo) : copy.filmVersionNo
    return {
      key: String(styleId),
      styleId,
      styleNo: style.styleNo || cover?.styleNo || `#${styleId}`,
      name: style.name || cover?.name || '—',
      colorNo: style.colorNo || style.inkColor || cover?.colorNo || '—',
      productLabel: cover ? coverProductLabel(cover) : '—',
      versionLabel: versionNo ? `V${versionNo}` : '—',
    }
  })
})

async function openDetail(row: CopyRow) {
  activeCopyId.value = row.copyId
  copyDesignReason.value = ''
  detailVisible.value = true
  await Promise.all([loadCopyDetail(row.copyId), loadCopyPlates(row.copyId)])
}

async function loadCopyDetail(copyId: number) {
  detailLoading.value = true
  detail.value = null
  try {
    const result: any = await filmModelApi.copyEngineering(copyId)
    if (activeCopyId.value !== copyId) return
    detail.value = result?.data || null
  } catch (error: any) {
    if (activeCopyId.value === copyId) ElMessage.warning(error?.message || '底片详情加载失败')
  } finally {
    if (activeCopyId.value === copyId) detailLoading.value = false
  }
}

async function loadCopyPlates(copyId: number) {
  platesLoading.value = true
  try {
    const result: any = await filmModelApi.plates({ pageNum: 1, pageSize: 200 })
    copyPlates.value = ((result?.data?.records || []) as FilmPlateRow[])
      .map((row) => {
        const sources = parseFilmPlateSources(row)
        const matched = sources.filter((source) => source.copyId === copyId)
        const coveredStyleLabels = Array.from(
          new Set(
            matched.flatMap((source) =>
              source.styles.map((style) => style.styleNo || `#${style.styleId}`)
            )
          )
        )
        const impositionNos = Array.from(
          new Set(matched.map((source) => source.impositionNo).filter((no): no is string => !!no))
        )
        return { ...row, sources, coveredStyleLabels, impositionNos }
      })
      .filter((row) => row.sources.some((source) => source.copyId === copyId))
  } catch {
    copyPlates.value = []
  } finally {
    platesLoading.value = false
  }
}

/* ---------- 出片登记 / 回片登记（dev-20261209-013） ---------- */
const actingCopyId = ref<number | null>(null)
const receiveVisible = ref(false)
const receiveTarget = ref<CopyRow | null>(null)
const receiveForm = ref<{
  size: string
  material: string
  thicknessMm: number | undefined
  locationId: string | undefined
  slotNo: number | null
}>({ size: '', material: '', thicknessMm: undefined, locationId: '', slotNo: null })

/** 存放位置展示：`编码 · 标准名-序号`；空序号到格；历史记录仅有旧文本时回退显示旧文本。 */
function copyLocationLabel(
  row: Pick<CopyRow, 'locationId' | 'locationCode' | 'locationName' | 'slotNo' | 'location'>,
): string {
  const code = (row.locationCode || '').trim()
  const name = (row.locationName || '').trim()
  const base = code && name ? `${code} · ${name}` : code || name
  if (base) return row.slotNo != null ? `${base}-${row.slotNo}` : base
  return row.location || '—'
}

const USABLE_COPY_STATUSES: readonly string[] = [
  copyStatusEnum.AVAILABLE.value,
  copyStatusEnum.REMAINING.value,
]

function isUsable(row: CopyRow): boolean {
  return USABLE_COPY_STATUSES.includes(row.status)
}

/** 出片是纯登记动作：确认片子已做出来，状态待出片 → 待回片，不驱动外部系统。 */
async function issueCopy(row: CopyRow) {
  if (!row.requestId) {
    ElMessage.warning('该底片没有关联出片申请，无法登记出片')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认 ${row.copyNo} 已经做出来？登记后状态转「待回片」，回片登记后才可用。`,
      '出片登记',
      { type: 'warning', confirmButtonText: '确认出片', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  actingCopyId.value = row.copyId
  try {
    await filmModelApi.issueCopy(row.copyId, {
      expectedRevision: row.revision,
      operationId: newOperationId(),
    })
    ElMessage.success('已登记出片，等待回片')
    await loadCopies()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '出片登记失败')
  } finally {
    actingCopyId.value = null
  }
}

function openReceive(row: CopyRow) {
  receiveTarget.value = row
  receiveForm.value = { size: '', material: '', thicknessMm: undefined, locationId: '', slotNo: null }
  receiveVisible.value = true
}

/** 回片登记：字段与 005 一致（片号/尺寸/材质/厚度/位置），登记后转「可用」。 */
async function submitReceive() {
  const copy = receiveTarget.value
  if (!copy) return
  if (!receiveForm.value.size) {
    ElMessage.warning(FILM_SIZE_REQUIRED_MESSAGE)
    return
  }
  const locationId = Number(receiveForm.value.locationId)
  if (!receiveForm.value.locationId || !Number.isFinite(locationId) || locationId <= 0) {
    ElMessage.warning('请选择菲林仓（WH-FLM）的末级库位')
    return
  }
  const slotNo = receiveForm.value.slotNo
  if (slotNo != null && (!Number.isInteger(slotNo) || slotNo < 1 || slotNo > 99)) {
    ElMessage.warning('小格号须为 1-99 的整数，或留空')
    return
  }
  const thickness = receiveForm.value.thicknessMm
  if (thickness != null && (!Number.isFinite(thickness) || thickness <= 0)) {
    ElMessage.warning('厚度必须大于0（单位 mm）')
    return
  }
  receiving.value = true
  try {
    await filmModelApi.receiveCopy(copy.copyId, {
      copyNo: copy.copyNo,
      size: receiveForm.value.size.trim() || undefined,
      material: receiveForm.value.material.trim() || undefined,
      thicknessMm: thickness,
      locationId,
      slotNo: slotNo ?? null,
      expectedRevision: copy.revision,
      operationId: newOperationId(),
    })
    ElMessage.success('回片已登记，这张底片现在可用')
    receiveVisible.value = false
    await loadCopies()
    if (activeCopyId.value === copy.copyId) await loadCopyDetail(copy.copyId)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '回片登记失败')
  } finally {
    receiving.value = false
  }
}

/** 拆片子片换图（dev-20261209-003）：附件已上传，按附件ID绑定并刷新详情。 */
async function onCopyDesignUploaded(attachmentId: number) {
  const copy = activeCopy.value
  if (!copy) return
  const reason = copyDesignReason.value.trim()
  if (hasCopyDesign.value && !reason) {
    ElMessage.warning('换图必须填写原因')
    return
  }
  try {
    await filmModelApi.bindCopyDesign(copy.copyId, {
      attachmentId: Number(attachmentId),
      expectedRevision: Number(detail.value?.revision ?? copy.revision),
      reason: reason || undefined,
    })
    copyDesignReason.value = ''
    ElMessage.success('子片图已更新，旧图保留')
    await loadCopies()
    await loadCopyDetail(copy.copyId)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '子片图更换失败')
  }
}

function reset() {
  productFilter.value = ''
  statusFilter.value = ''
  keyword.value = ''
  if (route.query.productId !== undefined) {
    const { productId, ...query } = route.query
    void router.replace({ query })
  }
  void searchCopies()
}

function openTrace() {
  const copy = activeCopy.value
  if (!copy) return
  filmCenterStore.ui.focusProductId = String(copy.covers[0]?.productId || '')
  filmCenterStore.ui.focusCopyId = String(copy.copyId)
  detailVisible.value = false
  go('/film-center/trace')
}

onMounted(async () => {
  await Promise.all([loadProducts(), loadCopies()])
  if (pendingStyleId.value) await openIssue()
})

defineExpose({
  pageNum, pageSize, copiesTotal, searchCopies, changePage, changePageSize, reset,
  products,
  copies,
  productFilter,
  statusFilter,
  keyword,
  filtered,
  issueVisible,
  issueProductIds,
  issueGroups,
  issueSelected,
  issueQuantity,
  issueDesignImage,
  issueDesignAuto,
  archivedProducts,
  canIssue,
  splitVisible,
  splitCopy,
  detailVisible,
  detail,
  detailVersionLabel,
  detailFilmLabel,
  detailImpositionLabel,
  detailSourceLabel,
  detailDesignSourceLabel,
  hasCopyDesign,
  copyDesignReason,
  activeCopy,
  detailCovers,
  copyPlates,
  copyLocationLabel,
  openIssue,
  onIssueProductsChange,
  loadIssueGroups,
  canSplit,
  isUsable,
  openSplit,
  onSplitDone,
  submitIssue,
  issueCopy,
  openReceive,
  submitReceive,
  actingCopyId,
  receiveVisible,
  receiveTarget,
  receiveForm,
  openDetail,
  onCopyDesignUploaded,
  detailDesignUrl,
})
</script>

<style scoped>
.list-pagination { margin-top: 16px; justify-content: flex-end; }
.page-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.issue-button {
  margin-bottom: 16px;
}
.issue-design {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.issue-design-image {
  width: 132px;
  height: 96px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
}
.issue-design-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.issue-design-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.detail-design-image {
  width: 120px;
  height: 86px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
}
.danger-text {
  width: 100%;
  margin: 4px 0 0;
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 18px;
}
.issue-form {
  margin-bottom: 8px;
}
/* 产品分组与表单内容列对齐（label-width 96px）；窄屏只换行，不横向滚动。 */
.issue-product-group {
  margin-left: 96px;
  margin-bottom: 18px;
  min-width: 0;
}
.issue-product-group:last-child {
  margin-bottom: 0;
}
.issue-product-group .el-checkbox-group {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
}
.issue-product-group :deep(.el-checkbox) {
  margin-right: 0;
}
.unit {
  margin-left: 8px;
}
.cover-title {
  margin: 6px 0 10px;
  font-weight: 600;
  color: #303133;
}
.issue-covers {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
}
.receive-form .muted {
  margin-left: 8px;
}
.filter-card {
  margin-bottom: 14px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.cover-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.block {
  display: block;
}
.imposition-lines {
  margin-bottom: 8px;
}
.cover-tag {
  margin: 0;
}
.source-tag {
  margin-left: 6px;
}
.copy-design-edit {
  margin-top: 14px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
}
.copy-design-reason {
  max-width: 360px;
  margin-bottom: 8px;
}
h4 {
  margin: 18px 0 8px;
  font-weight: 600;
  color: #303133;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.empty {
  margin: 12px 0 0;
}
.drawer-actions {
  display: flex;
  gap: 8px;
  margin-top: 18px;
}
</style>
