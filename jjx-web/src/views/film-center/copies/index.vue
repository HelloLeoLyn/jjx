<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="底片"
      desc="按版本 + 所选色版行出片；覆盖色版写入实体片来源，列表与详情可追溯来源版本、请求单与已晒网版。"
      active="copies"
    />

    <div class="page-actions">
      <el-button type="primary" class="issue-button" :loading="issueLoading" @click="openIssue">新建底片 / 出片</el-button>
      <el-button class="issue-button" @click="openMaintenance">拼版维护</el-button>
    </div>
    <FilmImpositionMaintenanceDialog
      v-model="maintenanceVisible"
      :products="products"
      @changed="onImpositionChanged"
    />
    <FilmSplitDialog v-model="splitVisible" :copy="splitCopy" @split="onSplitDone" />
    <AppDialog v-model="issueVisible" title="底片出片" width="min(1180px, 96vw)" destroy-on-close>
      <div v-loading="issueLoading">
        <el-form label-width="96px" class="issue-form">
          <el-form-item label="出片方式">
            <el-radio-group v-model="issueMode" @change="onIssueModeChange">
              <el-radio-button value="version">按产品版本</el-radio-button>
              <el-radio-button value="imposition">按拼版</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <template v-if="issueMode === 'version'">
            <el-form-item label="产品">
              <el-select v-model="issueProductId" filterable placeholder="选择产品" style="width: 320px" @change="onIssueProductChange">
                <el-option
                  v-for="product in products"
                  :key="product.productId"
                  :label="`${product.productCode} ${product.productName}`"
                  :value="product.productId"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="来源版本">
              <el-select v-model="issueVersionId" placeholder="选择已发布版本" style="width: 320px" :disabled="!issueVersions.length" @change="onIssueVersionChange">
                <el-option
                  v-for="version in issueVersions"
                  :key="version.versionId"
                  :label="`V${version.versionNo} · ${versionStatusEnum.getLabel(version.status)}`"
                  :value="version.versionId"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="出片数量">
              <el-input-number v-model="issueQuantity" :min="1" :max="5000" controls-position="right" />
              <span class="muted unit">张</span>
            </el-form-item>
            <el-form-item label="说明">
              <el-input v-model="issueRemark" maxlength="500" show-word-limit placeholder="选填" style="width: 420px" />
            </el-form-item>
          </template>
          <template v-else>
            <el-form-item label="拼版">
              <el-select v-model="issueImpositionId" filterable placeholder="选择启用中的拼版" style="width: 420px" @change="onIssueImpositionChange">
                <el-option
                  v-for="item in impositions"
                  :key="item.impositionId"
                  :label="impositionLabel(item)"
                  :value="item.impositionId"
                />
              </el-select>
            </el-form-item>
            <el-form-item v-if="issueImposition" label="拼版图">
              <div class="issue-design">
                <el-image
                  v-if="issueImpositionDesignUrl"
                  :src="issueImpositionDesignUrl"
                  :preview-src-list="[issueImpositionDesignUrl]"
                  preview-teleported
                  fit="contain"
                  class="issue-design-image"
                />
                <div v-else class="issue-design-image issue-design-empty">{{ issueImpositionDesignLabel }}</div>
                <div class="issue-design-meta">
                  <el-tag size="small" :type="designStatusEnum.getTagProps(issueImpositionDesignStatus).type">
                    {{ issueImpositionDesignLabel }}
                  </el-tag>
                  <span v-if="issueImposition?.designWidth" class="muted">
                    {{ issueImposition.designWidth }} × {{ issueImposition.designHeight }} px（仅供核对，不阻断）
                  </span>
                  <span v-if="issueImposition?.designName" class="muted">{{ issueImposition.designName }}</span>
                </div>
              </div>
              <p v-if="issueImpositionDesignStatus === designStatusEnum.NONE.value" class="danger-text">
                该拼版还没有拼版图，已禁止出片；请到「拼版维护」上传与当前版式一致的 PNG/JPG/TIFF 图片。
              </p>
              <p v-else-if="issueImpositionDesignStatus === designStatusEnum.STALE.value" class="danger-text">
                拼版图与当前版式不一致（待更新），已禁止出片；请到「拼版维护」重新上传后再出片。
              </p>
              <p v-else class="muted">将使用这张拼版图出片，并写入实体片自己的设计图。</p>
            </el-form-item>
            <el-form-item label="出片数量">
              <el-input-number v-model="issueQuantity" :min="1" :max="5000" controls-position="right" />
              <span class="muted unit">张</span>
            </el-form-item>
            <el-form-item label="说明">
              <el-input v-model="issueRemark" maxlength="500" show-word-limit placeholder="选填" style="width: 420px" />
            </el-form-item>
          </template>
        </el-form>
        <template v-if="issueMode === 'version'">
          <template v-if="issueStyles.length">
            <div class="cover-title">本次覆盖色版（按实际选择写入实体片来源，未勾选的不出片）</div>
            <el-checkbox-group v-model="issueSelectedStyles" class="issue-covers">
              <el-checkbox v-for="style in issueStyles" :key="style.styleId" :value="style.styleId">
                {{ style.styleNo }} {{ style.name }}
                <span class="muted">{{ style.colorNo }}</span>
              </el-checkbox>
            </el-checkbox-group>
          </template>
          <p v-else-if="!issueLoading" class="muted">
            {{ issueProductId ? '该产品暂无可出片的已发布版本，请先在产品菲林页建档发布。' : '请选择产品。' }}
          </p>
        </template>
        <template v-else>
          <div v-if="issueImposition" class="cover-title">
            拼版覆盖（{{ issueImpositionLines.length }} 行 / {{ issueImposition.productCount || 0 }} 个产品）：出片时每行按自己的版本冻结，之后改色/升版不改写已出片
          </div>
          <el-table v-if="issueImpositionLines.length" :data="issueImpositionLines" size="small" border class="imposition-lines">
            <el-table-column label="产品" min-width="150">
              <template #default="{ row }">{{ [row.productCode, row.productName].filter(Boolean).join(' ') || '—' }}</template>
            </el-table-column>
            <el-table-column prop="styleNo" label="色版号" width="120" />
            <el-table-column prop="name" label="名称" width="110" />
            <el-table-column prop="colorNo" label="色号" width="110" />
            <el-table-column label="版本" width="80" align="center">
              <template #default="{ row }">V{{ row.versionNo }}</template>
            </el-table-column>
            <el-table-column label="版面位置" width="140">
              <template #default="{ row }">x{{ row.x }} / y{{ row.y }} / {{ row.rotation }}°</template>
            </el-table-column>
          </el-table>
          <p v-else-if="!issueLoading" class="muted">
            {{ issueImpositionId ? '该拼版暂无可出片的色版行。' : '请选择拼版；拼版把多个产品的色版行组合成一张底片。' }}
          </p>
        </template>
      </div>
      <template #footer>
        <el-button :disabled="issueSubmitting" @click="issueVisible = false">取消</el-button>
        <el-button
          v-if="issueMode === 'version'"
          type="primary"
          :loading="issueSubmitting"
          :disabled="!issueFilmId || !issueSelectedStyles.length"
          @click="submitIssue"
        >
          按版本出片
        </el-button>
        <el-button
          v-else
          type="primary"
          :loading="issueSubmitting"
          :disabled="!issueImpositionCanIssue"
          @click="submitImpositionIssue"
        >
          按拼版出片
        </el-button>
      </template>
    </AppDialog>

    <el-card shadow="never" class="filter-card">
      <el-form inline>
        <el-form-item label="产品">
          <el-select v-model="productFilter" clearable filterable placeholder="全部产品" style="width: 240px">
            <el-option
              v-for="product in products"
              :key="product.productId"
              :label="`${product.productCode} ${product.productName}`"
              :value="product.productId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 150px">
            <el-option v-for="item in copyStatusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="片号 / 色版号 / 请求单" style="width: 220px" />
        </el-form-item>
        <el-form-item>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="card-title">
          底片列表 <span class="muted">共 {{ filtered.length }} 张<span v-if="copiesTotal > copies.length">（最近 {{ copies.length }} / {{ copiesTotal }}）</span></span>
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
              <el-tag v-for="cover in row.covers" :key="`${row.copyId}-${cover.styleId}`" size="small" class="cover-tag">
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
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button v-if="canSplit(row)" link type="warning" @click="openSplit(row)">拆片</el-button>
          </template>
        </el-table-column>
      </el-table>
      <p v-if="!loading && !filtered.length" class="muted empty">
        没有符合条件的底片；可用「新建底片 / 出片」按版本与所选色版行出片。
      </p>
    </el-card>

    <el-drawer v-model="detailVisible" title="底片详情" size="640px" append-to-body destroy-on-close>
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
            <el-tag size="small" :type="detailSourceLabel === '拼版' ? 'primary' : 'info'">{{ detailSourceLabel }}</el-tag>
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
          <el-descriptions-item label="请求单">{{ activeCopy.requestNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="登记时间">{{ activeCopy.createTime || '—' }}</el-descriptions-item>
          <el-descriptions-item label="回片时间">{{ activeCopy.receivedTime || '—' }}</el-descriptions-item>
          <el-descriptions-item label="存放位置">{{ activeCopy.location || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div v-if="activeCopy.parentCopyId" class="copy-design-edit">
          <h4>子片图</h4>
          <p class="muted">换图会新增附件并保留旧图，旧/新附件 ID、操作人、时间与原因记入维护履历。</p>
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
        <el-table :data="detailCovers" size="small" border>
          <el-table-column prop="productLabel" label="产品" min-width="130" />
          <el-table-column prop="styleNo" label="色版号" width="120" />
          <el-table-column prop="name" label="名称" width="110" />
          <el-table-column prop="colorNo" label="色号" width="90" />
          <el-table-column prop="versionLabel" label="版本" width="76" align="center" />
        </el-table>
        <p v-if="!detailCovers.length" class="muted">未记录覆盖色版（历史片缺少来源快照）。</p>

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
          <el-button v-if="activeCopy.status === copyStatusEnum.REQUESTED.value" type="primary" :loading="receiving" @click="receiveCopy">
            确认回片
          </el-button>
          <el-button type="primary" plain @click="openTrace">整链追溯</el-button>
          <el-button @click="goPlates">去晒版</el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import FilmImpositionMaintenanceDialog from '../components/FilmImpositionMaintenanceDialog.vue'
import FilmSplitDialog from '../components/FilmSplitDialog.vue'
import { attachmentApi } from '@/api/system/attachment'
import { listProductPage } from '@/api/product'
import { filmModelApi, filmVersionApi, parseFilmPlateSources } from '@/api/product/film'
import type { FilmImpositionRow, FilmPlateRow, FilmPlateSource } from '@/api/product/film'
import {
  FilmCopyStatusEnum as copyStatusEnum,
  FilmImpositionDesignStatusEnum as designStatusEnum,
  FilmImpositionStatusEnum as impositionStatusEnum,
  FilmVersionStatusEnum as versionStatusEnum,
} from '@/enums/product/film'
import { ScreenPlateStatusEnum as plateStatusEnum } from '@/enums/engineering/resource'
import { filmCenterStore } from '../mock'
import { useFilmCenterNav } from '../nav'

interface ProductLite { productId: number; productCode: string; productName: string }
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
  requestId?: number | null
  requestNo?: string | null
  revision: number
  createTime?: string | null
  receivedTime?: string | null
  covers: CopyCover[]
}
interface IssueVersion { versionId: number; versionNo: number; status: string }
interface IssueStyle { styleId: number; styleNo: string; name: string; colorNo: string }
interface IssueImposition {
  impositionId: number
  impositionNo: string
  name?: string | null
  productCount?: number
  productLabels?: string
  lines?: any[]
}
interface PlateWithSources extends FilmPlateRow {
  sources: FilmPlateSource[]
  coveredStyleLabels: string[]
  impositionNos: string[]
}

const PAGE_SIZE = 100
const { go } = useFilmCenterNav()

const products = ref<ProductLite[]>([])
const copies = ref<CopyRow[]>([])
const copiesTotal = ref(0)
const loading = ref(false)
const productFilter = ref<number | ''>('')
const statusFilter = ref('')
const keyword = ref('')
const pendingStyleId = ref(Number(filmCenterStore.ui.pendingIssueStyleId || 0) || 0)
filmCenterStore.ui.pendingIssueStyleId = ''

const filtered = computed(() =>
  copies.value.filter((row) => {
    if (productFilter.value && !row.covers.some((cover) => cover.productId === productFilter.value)) return false
    if (statusFilter.value && row.status !== statusFilter.value) return false
    const text = keyword.value.trim().toLowerCase()
    if (!text) return true
    const styleText = row.covers.map((cover) => cover.styleNo || '').join(' ')
    return `${row.copyNo} ${row.requestNo || ''} ${row.impositionNo || ''} ${styleText}`.toLowerCase().includes(text)
  })
)

function productLabelOf(productId?: number): string {
  if (!productId) return '—'
  const product = products.value.find((row) => row.productId === productId)
  return product ? `${product.productCode} ${product.productName}` : `#${productId}`
}

function coverProductLabel(cover: CopyCover): string {
  if (cover.productCode || cover.productName) return [cover.productCode, cover.productName].filter(Boolean).join(' ')
  return productLabelOf(cover.productId)
}

function coveredProductLabel(covers: CopyCover[]): string {
  const labels = Array.from(new Set(covers.map((cover) => coverProductLabel(cover)).filter((label) => label && label !== '—')))
  return labels.length ? labels.join(' / ') : '—'
}

function normalizeCopy(row: any): CopyRow {
  return {
    ...row,
    copyId: Number(row.copyId),
    filmId: row.filmId != null ? Number(row.filmId) : null,
    parentCopyId: row.parentCopyId != null ? Number(row.parentCopyId) : null,
    filmVersionId: row.filmVersionId != null ? Number(row.filmVersionId) : null,
    filmVersionNo: row.filmVersionNo != null && row.filmVersionNo !== '' ? Number(row.filmVersionNo) : null,
    impositionId: row.impositionId != null ? Number(row.impositionId) : null,
    impositionNo: row.impositionNo || null,
    impositionName: row.impositionName || null,
    designFileId: row.designFileId != null ? Number(row.designFileId) : null,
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
  loading.value = true
  try {
    const result: any = await filmModelApi.copies({ pageNum: 1, pageSize: PAGE_SIZE })
    copies.value = (result?.data?.records || []).map(normalizeCopy)
    copiesTotal.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    copies.value = []
    copiesTotal.value = 0
    ElMessage.warning(error?.message || '底片列表加载失败')
  } finally {
    loading.value = false
  }
}

/* ---------- 出片：版本 + 所选色版行 ---------- */
const issueVisible = ref(false)
const issueLoading = ref(false)
const issueSubmitting = ref(false)
const issueMode = ref<'version' | 'imposition'>('version')
const issueProductId = ref<number | null>(null)
const issueVersions = ref<IssueVersion[]>([])
const issueVersionId = ref<number | null>(null)
const issueStyles = ref<IssueStyle[]>([])
const issueSelectedStyles = ref<number[]>([])
const issueQuantity = ref(1)
const issueRemark = ref('')
const issueFilmId = ref<number | null>(null)

/* ---------- 出片：按拼版（dev-20261208-160） ---------- */
const impositions = ref<FilmImpositionRow[]>([])
const issueImpositionId = ref<number | null>(null)
const issueImposition = ref<any>(null)
const issueImpositionLines = computed<any[]>(() =>
  Array.isArray(issueImposition.value?.lines) ? issueImposition.value!.lines : [],
)
/** 拼版图状态（dev-20261209-001）：无图 / 待更新时禁止出片，后端同样 409 拦截。 */
const issueImpositionDesignStatus = computed(() =>
  String(issueImposition.value?.designStatus || designStatusEnum.NONE.value),
)
const issueImpositionDesignLabel = computed(() => designStatusEnum.getLabel(issueImpositionDesignStatus.value))
const issueImpositionDesignUrl = computed(() => {
  const fileId = issueImposition.value?.designFileId
  if (!fileId) return ''
  const name = String(issueImposition.value?.designName || '')
  const type = String(issueImposition.value?.designContentType || '')
  // 浏览器不渲染 TIFF：只显示状态与文件名，不伪造预览。
  if (name && !/\.(png|jpe?g)$/i.test(name)) return ''
  if (type && !['image/png', 'image/jpeg', 'image/jpg'].includes(type)) return ''
  return attachmentApi.downloadUrl(Number(fileId))
})
const issueImpositionCanIssue = computed(() =>
  !!issueImpositionId.value
  && issueImpositionLines.value.length > 0
  && issueImpositionDesignStatus.value === designStatusEnum.OK.value,
)

/* ---------- 拼版维护（dev-20261209-001） ---------- */
const maintenanceVisible = ref(false)

function openMaintenance() {
  maintenanceVisible.value = true
}

/* ---------- 拆片（dev-20261209-002）：实物层，拼版片也可拆 ---------- */
const splitVisible = ref(false)
const splitCopy = ref<CopyRow | null>(null)

function canSplit(row: CopyRow): boolean {
  return [copyStatusEnum.AVAILABLE.value, copyStatusEnum.REMAINING.value].some((status) => status === row.status)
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

function impositionLabel(row: FilmImpositionRow): string {
  const name = row.name ? ` ${row.name}` : ''
  const status = String(row.designStatus || designStatusEnum.NONE.value)
  const designHint = status === designStatusEnum.OK.value ? '' : ` · ${designStatusEnum.getLabel(status)}`
  return `${row.impositionNo}${name} · ${row.productCount ?? 0} 产品 / ${row.lineCount ?? 0} 行${designHint}`
}

function newOperationId(): string {
  return 'fc-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
}

async function openIssue() {
  issueVisible.value = true
  issueLoading.value = true
  try {
    if (!products.value.length) await loadProducts()
    const focus = Number(filmCenterStore.ui.focusProductId || 0)
    const preferred = products.value.some((row) => row.productId === focus) ? focus : products.value[0]?.productId ?? null
    issueProductId.value = preferred
    const preset = pendingStyleId.value
    pendingStyleId.value = 0
    if (preset) issueMode.value = 'version'
    await Promise.all([loadIssueVersions(preferred, preset), loadImpositions()])
  } catch (error: any) {
    ElMessage.warning(error?.message || '出片数据加载失败')
  } finally {
    issueLoading.value = false
  }
}

/** 出片方式切换：按拼版时只依赖拼版候选，不再要求产品版本。 */
async function onIssueModeChange() {
  issueLoading.value = true
  try {
    if (issueMode.value === 'imposition' && !impositions.value.length) await loadImpositions()
  } catch (error: any) {
    ElMessage.warning(error?.message || '拼版候选加载失败')
  } finally {
    issueLoading.value = false
  }
}

/** 拼版候选：只取启用中的拼版；出片时每行按自己的版本冻结。 */
async function loadImpositions() {
  const result: any = await filmModelApi.impositions({
    status: impositionStatusEnum.ACTIVE.value,
    pageNum: 1,
    pageSize: 100,
  })
  impositions.value = (result?.data?.records || []).map((row: any) => ({
    ...row,
    impositionId: Number(row.impositionId),
    impositionNo: String(row.impositionNo || ''),
    revision: Number(row.revision ?? 0),
    lineCount: Number(row.lineCount ?? 0),
    productCount: Number(row.productCount ?? 0),
    designStatus: String(row.designStatus || designStatusEnum.NONE.value),
    designFileId: row.designFileId != null ? Number(row.designFileId) : null,
    designFingerprint: row.designFingerprint ?? null,
  }))
  if (!impositions.value.some((row) => row.impositionId === issueImpositionId.value)) {
    issueImpositionId.value = null
    issueImposition.value = null
  }
}

/** 拼版维护返回后刷新候选；当前选中的拼版重新取详情（图片/指纹可能已变）。 */
async function onImpositionChanged() {
  try {
    await loadImpositions()
    if (issueImpositionId.value) await onIssueImpositionChange()
  } catch (error: any) {
    ElMessage.warning(error?.message || '拼版候选刷新失败')
  }
}

async function onIssueImpositionChange() {
  issueImposition.value = null
  if (!issueImpositionId.value) return
  issueLoading.value = true
  try {
    const result: any = await filmModelApi.impositionDetail(issueImpositionId.value)
    issueImposition.value = result?.data || null
  } catch (error: any) {
    ElMessage.warning(error?.message || '拼版明细加载失败')
  } finally {
    issueLoading.value = false
  }
}

async function loadIssueVersions(productId: number | null, presetStyleId = 0) {
  issueVersions.value = []
  issueVersionId.value = null
  issueStyles.value = []
  issueSelectedStyles.value = []
  issueFilmId.value = null
  if (!productId) return
  const ledgerResult: any = await filmModelApi.productFilmLedger(productId)
  const ledger = ledgerResult?.data || null
  if (!ledger?.hasArchive) return
  const versionResult: any = await filmVersionApi.versions(productId, { pageNum: 1, pageSize: 50 })
  const versions = (versionResult?.data?.records || []).filter((row: any) => row.status !== versionStatusEnum.DRAFT.value)
  issueVersions.value = versions.map((row: any) => ({
    versionId: Number(row.versionId),
    versionNo: Number(row.versionNo),
    status: String(row.status),
  }))
  const current = ledger.currentVersion?.versionId != null ? Number(ledger.currentVersion.versionId) : null
  const target = current && issueVersions.value.some((row) => row.versionId === current) ? current : issueVersions.value[0]?.versionId ?? null
  issueVersionId.value = target
  await loadIssueStyles(presetStyleId)
}

async function loadIssueStyles(presetStyleId = 0) {
  issueStyles.value = []
  issueSelectedStyles.value = []
  issueFilmId.value = null
  if (!issueProductId.value || !issueVersionId.value) return
  const result: any = await filmVersionApi.detail(issueProductId.value, issueVersionId.value)
  const content = result?.data?.content || {}
  const sourceFilmId = Number(content?.sourceFilm?.filmId || 0)
  issueFilmId.value = sourceFilmId > 0 ? sourceFilmId : null
  issueStyles.value = (content.styles || []).map((row: any) => ({
    styleId: Number(row.styleId),
    styleNo: String(row.styleNo || ''),
    name: String(row.name || ''),
    colorNo: String(row.colorNo || row.inkColor || ''),
  }))
  issueSelectedStyles.value =
    presetStyleId && issueStyles.value.some((row) => row.styleId === presetStyleId)
      ? [presetStyleId]
      : issueStyles.value.map((row) => row.styleId)
}

async function onIssueProductChange() {
  issueLoading.value = true
  try {
    await loadIssueVersions(issueProductId.value)
  } catch (error: any) {
    ElMessage.warning(error?.message || '版本加载失败')
  } finally {
    issueLoading.value = false
  }
}

async function onIssueVersionChange() {
  issueLoading.value = true
  try {
    await loadIssueStyles()
  } catch (error: any) {
    ElMessage.warning(error?.message || '版本色版行加载失败')
  } finally {
    issueLoading.value = false
  }
}

async function submitIssue() {
  if (!issueFilmId.value || !issueVersionId.value) {
    ElMessage.warning('请选择可出片的已发布版本')
    return
  }
  const styleIds = [...issueSelectedStyles.value].sort((left, right) => left - right)
  if (!styleIds.length) {
    ElMessage.warning('请至少选择一个色版行')
    return
  }
  const quantity = Number(issueQuantity.value)
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > 5000) {
    ElMessage.warning('出片数量必须为 1 至 5000 的整数张')
    return
  }
  issueSubmitting.value = true
  try {
    const copyIds = await sendIssue(styleIds, quantity, false)
    issueVisible.value = false
    issueQuantity.value = 1
    issueRemark.value = ''
    await loadCopies()
    const first = copies.value.find((row) => copyIds.includes(row.copyId))
    if (first) await openDetail(first)
  } catch (error: any) {
    const message = error?.response?.data?.message || error?.message || ''
    // 重复出片（dev-20261208-160）：同版本同色版已有可用底片，确认原因后强制出片
    if (String(message).includes('已存在可用底片')) {
      try {
        const { value } = await ElMessageBox.prompt(message, '已存在可用底片', {
          confirmButtonText: '仍要出片',
          cancelButtonText: '取消',
          inputPlaceholder: '填重出原因（必填，200 字内）',
          inputValidator: (text: string) => (String(text || '').trim() ? true : '请填写重出原因'),
        })
        const copyIds = await sendIssue(styleIds, quantity, true, String(value || '').trim())
        issueVisible.value = false
        issueQuantity.value = 1
        issueRemark.value = ''
        await loadCopies()
        const first = copies.value.find((row) => copyIds.includes(row.copyId))
        if (first) await openDetail(first)
      } catch (inner: any) {
        if (inner !== 'cancel' && inner !== 'close') {
          ElMessage.error(inner?.response?.data?.message || inner?.message || '出片失败')
        }
      }
    } else {
      ElMessage.error(message || '出片失败')
    }
  } finally {
    issueSubmitting.value = false
  }
}

/** 调出片接口；force=true 时带原因强制重出，返回新片ID。 */
async function sendIssue(
  styleIds: number[],
  quantity: number,
  force: boolean,
  forceReason?: string
): Promise<number[]> {
  if (!issueFilmId.value || !issueVersionId.value) return []
  const result: any = await filmModelApi.issueVersion(issueFilmId.value, issueVersionId.value, {
    quantity,
    styleIds,
    operationId: newOperationId(),
    remark: issueRemark.value.trim() || undefined,
    force,
    forceReason,
  })
  const data = result?.data || {}
  const copyIds: number[] = Array.isArray(data.copyIds) ? data.copyIds.map(Number) : []
  ElMessage.success(`已出片 ${copyIds.length || quantity} 张${data.requestNo ? `（${data.requestNo}）` : ''}`)
  return copyIds
}

/** 按拼版出片（dev-20261208-160）：一次生成 quantity 张，每张覆盖拼版全部行。 */
async function submitImpositionIssue() {
  if (!issueImpositionId.value) {
    ElMessage.warning('请选择拼版')
    return
  }
  if (!issueImpositionLines.value.length) {
    ElMessage.warning('该拼版没有可出片的色版行')
    return
  }
  if (issueImpositionDesignStatus.value !== designStatusEnum.OK.value) {
    ElMessage.warning(issueImpositionDesignStatus.value === designStatusEnum.NONE.value
      ? '该拼版还没有拼版图，不能出片；请先上传拼版图'
      : '拼版图与当前版式不一致（待更新），不能出片；请重新上传后再出片')
    return
  }
  const quantity = Number(issueQuantity.value)
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > 5000) {
    ElMessage.warning('出片数量必须为 1 至 5000 的整数张')
    return
  }
  issueSubmitting.value = true
  try {
    const copyIds = await sendImpositionIssue(quantity, false)
    await afterIssued(copyIds)
  } catch (error: any) {
    const message = error?.response?.data?.message || error?.message || ''
    // 重复出片：同拼版同版本组合已有可用底片，确认原因后强制出片
    if (String(message).includes('已存在可用底片')) {
      try {
        const { value } = await ElMessageBox.prompt(message, '已存在可用底片', {
          confirmButtonText: '仍要出片',
          cancelButtonText: '取消',
          inputPlaceholder: '填重出原因（必填，200 字内）',
          inputValidator: (text: string) => (String(text || '').trim() ? true : '请填写重出原因'),
        })
        const copyIds = await sendImpositionIssue(quantity, true, String(value || '').trim())
        await afterIssued(copyIds)
      } catch (inner: any) {
        if (inner !== 'cancel' && inner !== 'close') {
          ElMessage.error(inner?.response?.data?.message || inner?.message || '出片失败')
        }
      }
    } else {
      ElMessage.error(message || '出片失败')
    }
  } finally {
    issueSubmitting.value = false
  }
}

async function sendImpositionIssue(quantity: number, force: boolean, forceReason?: string): Promise<number[]> {
  if (!issueImpositionId.value) return []
  const result: any = await filmModelApi.issueImposition(issueImpositionId.value, {
    quantity,
    operationId: newOperationId(),
    remark: issueRemark.value.trim() || undefined,
    force,
    forceReason,
  })
  const data = result?.data || {}
  const copyIds: number[] = Array.isArray(data.copyIds) ? data.copyIds.map(Number) : []
  ElMessage.success(
    `已按拼版 ${data.impositionNo || ''} 出片 ${copyIds.length || quantity} 张（覆盖 ${data.styleCount ?? 0} 个色版行）`,
  )
  return copyIds
}

async function afterIssued(copyIds: number[]) {
  issueVisible.value = false
  issueQuantity.value = 1
  issueRemark.value = ''
  await loadCopies()
  const first = copies.value.find((row) => copyIds.includes(row.copyId))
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
const activeCopy = computed(() => copies.value.find((row) => row.copyId === activeCopyId.value) || null)
const detailImpositionLabel = computed(() => {
  const impositionNo = detail.value?.impositionNo || activeCopy.value?.impositionNo
  if (!impositionNo) return ''
  const name = detail.value?.impositionName || activeCopy.value?.impositionName
  return [impositionNo, name].filter(Boolean).join(' ')
})
const detailVersionLabel = computed(() => {
  if (detailImpositionLabel.value) return '拼版（各行自带版本）'
  const versionNo = detail.value?.filmVersionNo ?? activeCopy.value?.filmVersionNo
  return versionNo ? `V${versionNo}` : detail.value?.versionSource === 'FILM' ? '历史档案（无版本）' : '—'
})
const detailFilmLabel = computed(() => {
  // 拼版片 film_id 为空属正常：所属档案位置显示拼版号，来源另标「拼版」。
  if (detailImpositionLabel.value) return detailImpositionLabel.value
  const film = detail.value?.film
  const filmNo = film?.filmNo || activeCopy.value?.filmNo
  const filmName = film?.filmName || film?.name || activeCopy.value?.filmName
  return [filmNo, filmName].filter(Boolean).join(' ') || '—'
})
const detailSourceLabel = computed(() => detailImpositionLabel.value ? '拼版' : '档案')
const hasCopyDesign = computed(() => Boolean(detail.value?.designFileId ?? activeCopy.value?.designFileId))
/** 实体片自己的设计图/拼版图（film_copy.design_file_id）：出片时由拼版图写入。 */
const detailDesignUrl = computed(() => {
  const fileId = detail.value?.designFileId ?? activeCopy.value?.designFileId
  return fileId ? attachmentApi.downloadUrl(Number(fileId)) : ''
})
const detailCovers = computed(() => {
  const copy = activeCopy.value
  if (!copy) return []
  const styles = Array.isArray(detail.value?.styles) && detail.value.styles.length ? detail.value.styles : copy.covers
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
          new Set(matched.flatMap((source) => source.styles.map((style) => style.styleNo || `#${style.styleId}`))),
        )
        const impositionNos = Array.from(
          new Set(matched.map((source) => source.impositionNo).filter((no): no is string => !!no)),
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

async function receiveCopy() {
  const copy = activeCopy.value
  if (!copy) return
  if (!copy.requestId) {
    ElMessage.warning('该底片没有关联出片申请，无法回片')
    return
  }
  if (!copy.filmId) {
    ElMessage.warning('拼版片出片即实物可用，不走单产品回片流程')
    return
  }
  receiving.value = true
  try {
    await filmModelApi.receive(copy.filmId, Number(copy.requestId), {
      operationId: newOperationId(),
      copies: [{ copyId: copy.copyId, expectedRevision: copy.revision }],
    })
    ElMessage.success('已确认回片，可通过晒版使用这张底片')
    await loadCopies()
    await loadCopyDetail(copy.copyId)
    await loadCopyPlates(copy.copyId)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '回片失败')
  } finally {
    receiving.value = false
  }
}

function reset() {
  productFilter.value = ''
  statusFilter.value = ''
  keyword.value = ''
}

function openTrace() {
  const copy = activeCopy.value
  if (!copy) return
  filmCenterStore.ui.focusProductId = String(copy.covers[0]?.productId || '')
  filmCenterStore.ui.focusCopyId = String(copy.copyId)
  detailVisible.value = false
  go('/film-center/trace')
}

function goPlates() {
  const copy = activeCopy.value
  if (!copy) return
  filmCenterStore.ui.focusProductId = String(copy.covers[0]?.productId || '')
  filmCenterStore.ui.focusCopyId = String(copy.copyId)
  detailVisible.value = false
  go('/film-center/plates')
}

onMounted(async () => {
  const focus = Number(filmCenterStore.ui.focusProductId || 0)
  if (focus) productFilter.value = focus
  await Promise.all([loadProducts(), loadCopies()])
  if (pendingStyleId.value) await openIssue()
})

defineExpose({
  products,
  copies,
  productFilter,
  statusFilter,
  keyword,
  filtered,
  issueVisible,
  issueMode,
  issueProductId,
  issueVersions,
  issueVersionId,
  issueStyles,
  issueSelectedStyles,
  issueFilmId,
  impositions,
  issueImpositionId,
  issueImposition,
  issueImpositionLines,
  issueImpositionDesignStatus,
  issueImpositionDesignLabel,
  issueImpositionCanIssue,
  maintenanceVisible,
  splitVisible,
  splitCopy,
  detailVisible,
  detail,
  detailVersionLabel,
  detailFilmLabel,
  detailImpositionLabel,
  detailSourceLabel,
  hasCopyDesign,
  copyDesignReason,
  activeCopy,
  detailCovers,
  copyPlates,
  openIssue,
  openMaintenance,
  canSplit,
  openSplit,
  onSplitDone,
  loadIssueVersions,
  loadImpositions,
  onIssueImpositionChange,
  onImpositionChanged,
  submitIssue,
  submitImpositionIssue,
  openDetail,
  receiveCopy,
  onCopyDesignUploaded,
  detailDesignUrl,
})
</script>

<style scoped>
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
