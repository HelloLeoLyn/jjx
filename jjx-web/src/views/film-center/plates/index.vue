<template>
  <div class="app-container film-center-page">
    <el-tabs v-model="activeTab" class="screen-tabs">
      <el-tab-pane label="网版" name="plates">
    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="list-head">
          <strong>网版列表 · {{ platesTotal }} 块</strong>
          <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 150px" @change="searchPlates">
            <el-option v-for="item in plateStatusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-input v-model="keyword" clearable placeholder="网版号 / 来源底片" style="width: 220px" @keyup.enter="searchPlates" @clear="searchPlates" />
          <ProductPicker :model-value="selectedProductOption" value-type="productId" @update:model-value="selectedProductId = $event" :page-method="engineeringResourceApi.screenProducts" :resolve-method="engineeringResourceApi.screenProduct" placeholder="搜索产品 / 机种" style="width:220px" @change="searchPlates" />
          <el-button type="primary" @click="searchPlates">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </div>
      </template>
      <el-table :data="filtered" border row-key="plateId">
        <el-table-column prop="plateNo" label="网版号" width="150" />
        <el-table-column label="来源 / 共版产品" min-width="150">
          <template #default="{ row }">
            <div>{{ plateProductLabel(row) }}</div>
            <div v-if="row.sharedProducts?.length" class="muted">共版：{{ row.sharedProducts.map(productText).join(' / ') }}</div>
          </template>
        </el-table-column>
        <el-table-column label="覆盖色版" min-width="260">
          <template #default="{ row }">
            <div class="cover-list">
              <el-tag v-for="cover in row.coverTags" :key="cover.key" size="small" class="cover-tag">{{ cover.label }}</el-tag>
              <el-tag v-for="style in row.sharedStyles || []" :key="`shared-${style.styleId}`" type="success" effect="plain" size="small">共版 {{ style.styleNo }} · {{ style.productCode }}</el-tag>
              <span v-if="!row.coverTags.length" class="muted">来源缺失</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="来源底片" width="170">
          <template #default="{ row }">{{ row.sourceCopyNos.join('、') || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="plateStatusEnum.getTagProps(row.status).type">
              {{ plateStatusEnum.getLabel(row.status) || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="放行时间" width="170">
          <template #default="{ row }">{{ row.releasedTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button v-if="canOperateFrame(row.status)" link type="primary" @click="openFrameOperations(row)">网框操作</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination class="list-pagination" :current-page="pageNum" :page-size="pageSize" :page-sizes="[20, 50, 100]" :total="platesTotal" layout="total, sizes, prev, pager, next, jumper" @current-change="changePage" @size-change="changePageSize" />
      <p v-if="!loading && !filtered.length" class="muted empty">暂无网版；请切到「网框与绷网」页签，在网框行「制版」生成。</p>
    </el-card>

      </el-tab-pane>
      <el-tab-pane label="网框与绷网" name="frame" lazy>
        <PrintResources v-if="activeTab === 'frame'" :focus-frame-no="focusFrameNo" @changed="loadPlates" />
      </el-tab-pane>
    </el-tabs>

    <el-drawer v-model="detailVisible" title="网版详情" size="720px" destroy-on-close append-to-body>
      <ScreenPlateDetail
        v-if="detailPlate"
        :plate="detailPlate"
        :loading="detailLoading"
        :product-label-fn="productLabelOf"
        show-trace-link
        @trace="openTrace"
      />
    </el-drawer>


  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import ProductPicker from '@/components/Selector/ProductPicker.vue'
import { filmModelApi, parseFilmPlateSources } from '@/api/product/film'
import type { FilmPlateRow, FilmPlateSource } from '@/api/product/film'
import { engineeringResourceApi } from '@/api/engineering/resource'
import { ScreenPlateStatusEnum as plateStatusEnum } from '@/enums/engineering/resource'
import { filmCenterStore } from '../mock'
import { useFilmCenterNav } from '../nav'
import PrintResources from '@/views/engineering/print-resources/index.vue'
import ScreenPlateDetail from '@/components/printing/ScreenPlateDetail.vue'

interface ProductLite { productId: number; productCode: string; productName: string }
interface CoverTag { key: string; label: string; styleId: number; productId?: number; versionNo?: number }
interface PlateWithSources extends FilmPlateRow {
  sources: FilmPlateSource[]
  coverTags: CoverTag[]
  sourceCopyNos: string[]
}

const { go } = useFilmCenterNav()
const route = useRoute()
const router = useRouter()
const pageNum = ref(1)
const pageSize = ref(20)
const platesTotal = ref(0)
let listSequence = 0
/** 网版/网框合并入口：默认网版页签，?tab=frame 直达网框与绷网。 */
const focusFrameNo = ref('')
function canOperateFrame(status: string) { return [plateStatusEnum.PENDING.value, plateStatusEnum.FAILED.value, plateStatusEnum.RELEASED.value].some(item => item === status) }
function openFrameOperations(row: PlateWithSources) { focusFrameNo.value = row.frameNo || ''; activeTab.value = 'frame' }
const activeTab = ref(route.query.tab === 'frame' ? 'frame' : 'plates')
watch(activeTab, tab => { if (tab === 'plates') void loadPlates() })
const products = ref<ProductLite[]>([])
const plates = ref<PlateWithSources[]>([])
const loading = ref(false)

const selectedProductId = ref<number | string | null>(routeProductId())
const selectedProductOption = computed(() => products.value.find(product => product.productId === Number(selectedProductId.value)) || selectedProductId.value)

const statusFilter = ref('')
const keyword = ref('')

const filtered = computed(() => plates.value)
function routeProductId(): number | '' {
  const value = typeof route.query.productId === 'string' ? Number(route.query.productId) : NaN
  return Number.isSafeInteger(value) && value > 0 ? value : ''
}
function searchPlates() { pageNum.value = 1; return loadPlates() }
function changePage(page: number) { if (page === pageNum.value) return; pageNum.value = page; void loadPlates() }
function changePageSize(size: number) { if (size === pageSize.value) return; pageSize.value = size; void searchPlates() }
function reset() {
  selectedProductId.value = ''; statusFilter.value = ''; keyword.value = ''
  if (route.query.productId !== undefined) {
    const { productId, ...query } = route.query
    void router.replace({ query })
  }
  void searchPlates()
}
watch(() => [route.path, route.query.productId], () => {
  if (route.path !== '/film-center/plates') return
  const id = routeProductId()
  if (id !== selectedProductId.value) { selectedProductId.value = id; void searchPlates() }
})
onBeforeUnmount(() => listSequence++)

function productLabelOf(productId?: number): string {
  if (!productId) return '—'
  const product = products.value.find((row) => row.productId === productId)
  return product ? `${product.productCode} ${product.productName}` : `#${productId}`
}

function productText(product: ProductLite): string { return product.productName && product.productName !== product.productCode ? `${product.productCode} ${product.productName}` : product.productCode }
function plateProductLabel(plate: PlateWithSources): string {
  if (plate.sourceProducts?.length) return plate.sourceProducts.map(productText).join(' / ')
  const ids = Array.from(new Set(plate.sources.flatMap((source) => [
    ...(source.productId ? [source.productId] : []),
    ...source.styles.map((style) => style.productId).filter((id): id is number => Number(id) > 0),
  ])))
  const labels = ids.map((id) => productLabelOf(id)).filter((label) => label && label !== '—')
  return labels.length ? Array.from(new Set(labels)).join(' / ') : '—'
}

async function loadPlates() {
  const current = ++listSequence
  loading.value = true
  try {
    const result: any = await filmModelApi.plates({
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      productId: selectedProductId.value ? Number(selectedProductId.value) : undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    if (current !== listSequence) return
    products.value = (result?.data?.records || []).flatMap((row: FilmPlateRow) => [...(row.sourceProducts || []), ...(row.sharedProducts || [])])
    platesTotal.value = Number(result?.data?.total || 0)
    plates.value = ((result?.data?.records || []) as FilmPlateRow[]).map((row) => {
      const sources = parseFilmPlateSources(row)
      const coverTags: CoverTag[] = []
      const sourceCopyNos: string[] = []
      for (const source of sources) {
        if (source.copyNo) sourceCopyNos.push(source.copyNo)
        for (const style of source.styles) {
          coverTags.push({
            key: `${source.copyId}-${style.styleId}`,
            label: `${style.styleNo || `#${style.styleId}`}${source.filmVersionNo ? ` · V${source.filmVersionNo}` : ''}`,
            styleId: style.styleId,
            productId: style.productId ?? source.productId,
            versionNo: source.filmVersionNo,
          })
        }
      }
      return { ...row, sources, coverTags, sourceCopyNos: Array.from(new Set(sourceCopyNos)) }
    })
    if (!plates.value.length && platesTotal.value > 0 && pageNum.value > 1) {
      const lastPage = Math.max(1, Math.ceil(platesTotal.value / pageSize.value))
      if (lastPage !== pageNum.value) { pageNum.value = lastPage; return await loadPlates() }
    }
  } catch (error: any) {
    if (current !== listSequence) return
    plates.value = []; platesTotal.value = 0
    ElMessage.warning(error?.message || '网版列表加载失败')
  } finally { if (current === listSequence) loading.value = false }
}

/* ---------- 详情 ---------- */
const detailVisible = ref(false)
const detailPlate = ref<PlateWithSources | null>(null)
const activePlate = ref<PlateWithSources | null>(null)
const detailLoading = ref(false)

async function openDetail(row: PlateWithSources) {
  activePlate.value = row
  detailVisible.value = true
  await loadDetail(row.plateId)
}

async function loadDetail(plateId: number) {
  detailLoading.value = true
  try {
    const result: any = await engineeringResourceApi.getPrintPlate(plateId)
    const row = result?.data
    if (!row) return
    const sources = parseFilmPlateSources(row)
    const coverTags: CoverTag[] = []
    for (const source of sources) {
      for (const style of source.styles) {
        coverTags.push({
          key: `${source.copyId}-${style.styleId}`,
          label: style.styleNo || `#${style.styleId}`,
          styleId: style.styleId,
          productId: style.productId ?? source.productId,
          versionNo: source.filmVersionNo,
        })
      }
    }
    detailPlate.value = { ...(activePlate.value as FilmPlateRow), ...row, sources, coverTags, sourceCopyNos: [] }
  } catch (error: any) {
    ElMessage.warning(error?.message || '网版详情加载失败')
  } finally {
    detailLoading.value = false
  }
}

function openTrace() {
  const plate = detailPlate.value
  if (!plate) return
  const productId = plate.sources.flatMap((source) => [
    ...(source.productId ? [source.productId] : []),
    ...source.styles.map((style) => style.productId),
  ]).find((id) => Number(id) > 0)
  filmCenterStore.ui.focusProductId = productId ? String(productId) : ''
  filmCenterStore.ui.focusCopyId = plate.sources[0]?.copyId ? String(plate.sources[0].copyId) : ''
  detailVisible.value = false
  go('/film-center/trace')
}

onMounted(async () => {
  await loadPlates()
})

defineExpose({
  pageNum, pageSize, platesTotal, searchPlates, changePage, changePageSize, reset,
  activeTab,
  products,
  selectedProductId,
  filtered,
  detailVisible,
  detailPlate,
  loadPlates,
  openDetail,
  openTrace, openFrameOperations,
})
</script>

<style scoped>
.list-pagination { margin-top: 16px; justify-content: flex-end; }
.screen-tabs { margin-bottom: 4px; }
.list-head {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
}
.cover-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.cover-tag {
  margin: 0;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.empty {
  margin: 12px 0 0;
}
</style>
