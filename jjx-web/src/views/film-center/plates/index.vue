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
          <el-select v-model="selectedProductId" clearable filterable placeholder="全部产品" style="width: 220px" @change="searchPlates">
            <el-option v-for="product in products" :key="product.productId" :label="`${product.productCode} ${product.productName}`" :value="product.productId" />
          </el-select>
          <el-button type="primary" @click="searchPlates">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </div>
      </template>
      <el-table :data="filtered" border row-key="plateId">
        <el-table-column prop="plateNo" label="网版号" width="150" />
        <el-table-column label="覆盖产品" min-width="150">
          <template #default="{ row }">{{ plateProductLabel(row) }}</template>
        </el-table-column>
        <el-table-column label="覆盖色版" min-width="260">
          <template #default="{ row }">
            <div class="cover-list">
              <el-tag v-for="cover in row.coverTags" :key="cover.key" size="small" class="cover-tag">{{ cover.label }}</el-tag>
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
            <el-button v-if="canInspect(row.status)" v-hasPermi="['engineering:screen-resource:release']" link type="warning" @click="openInspect(row)">检验</el-button>
            <el-button v-if="canRetire(row.status)" link @click="changePlate(row, 'wash')">洗版</el-button>
            <el-button v-if="canRetire(row.status)" link type="danger" @click="changePlate(row, 'scrap')">报废</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination class="list-pagination" :current-page="pageNum" :page-size="pageSize" :page-sizes="[20, 50, 100]" :total="platesTotal" layout="total, sizes, prev, pager, next, jumper" @current-change="changePage" @size-change="changePageSize" />
      <p v-if="!loading && !filtered.length" class="muted empty">暂无网版；请切到「网框与绷网」页签，在网框行「制版」生成。</p>
    </el-card>

      </el-tab-pane>
      <el-tab-pane label="网框与绷网" name="frame" lazy>
        <PrintResources v-if="activeTab === 'frame'" />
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

    <el-dialog v-model="inspectVisible" title="网版检验 / 放行" width="560px" append-to-body destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="网版">{{ inspectForm.plateNo }}（{{ plateStatusEnum.getLabel(inspectForm.status) }}）</el-form-item>
        <el-form-item label="检验结果">
          <el-radio-group v-model="inspectForm.passed">
            <el-radio :value="true">合格，放行</el-radio>
            <el-radio :value="false">不合格</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="检验记录" required>
          <el-input v-model="inspectForm.inspection" type="textarea" :rows="4" maxlength="500" placeholder="填写实际检验结果" />
        </el-form-item>
      </el-form>
      <p class="muted">制版人不能放行本人制版，放行须由另一位有检验放行权限的操作员完成。</p>
      <template #footer>
        <el-button @click="inspectVisible = false">取消</el-button>
        <el-button type="primary" :loading="inspecting" @click="submitInspect">确认检验结果</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listProductPage } from '@/api/product'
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

const RETIRABLE_PLATE_STATUSES: readonly string[] = [
  plateStatusEnum.PENDING.value,
  plateStatusEnum.FAILED.value,
  plateStatusEnum.RELEASED.value,
]
const { go } = useFilmCenterNav()
const route = useRoute()
const router = useRouter()
const pageNum = ref(1)
const pageSize = ref(20)
const platesTotal = ref(0)
let listSequence = 0
/** 网版/网框合并入口：默认网版页签，?tab=frame 直达网框与绷网。 */
const activeTab = ref(route.query.tab === 'frame' ? 'frame' : 'plates')
const products = ref<ProductLite[]>([])
const plates = ref<PlateWithSources[]>([])
const loading = ref(false)

const selectedProductId = ref<number | ''>(routeProductId())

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

function plateProductLabel(plate: PlateWithSources): string {
  const ids = Array.from(new Set(plate.sources.flatMap((source) => [
    ...(source.productId ? [source.productId] : []),
    ...source.styles.map((style) => style.productId).filter((id): id is number => Number(id) > 0),
  ])))
  const labels = ids.map((id) => productLabelOf(id)).filter((label) => label && label !== '—')
  return labels.length ? Array.from(new Set(labels)).join(' / ') : '—'
}

function canRetire(status: string): boolean {
  return RETIRABLE_PLATE_STATUSES.includes(status)
}

/** 检验放行（dev-20261208-164）：待检验/检验不合格可由有释放权限的另一位操作员办理。 */
const INSPECTABLE_PLATE_STATUSES: readonly string[] = [plateStatusEnum.PENDING.value, plateStatusEnum.FAILED.value]
function canInspect(status: string): boolean {
  return INSPECTABLE_PLATE_STATUSES.includes(status)
}

const inspectVisible = ref(false)
const inspecting = ref(false)
const inspectForm = reactive({ plateId: 0, plateNo: '', status: '', revision: 0, passed: true, inspection: '' })

function openInspect(row: PlateWithSources) {
  Object.assign(inspectForm, {
    plateId: Number(row.plateId),
    plateNo: row.plateNo,
    status: row.status,
    revision: Number(row.revision ?? 0),
    passed: true,
    inspection: '',
  })
  inspectVisible.value = true
}

async function submitInspect() {
  if (inspecting.value) return
  const inspection = inspectForm.inspection.trim()
  if (!inspection) {
    ElMessage.warning('请填写实际检验记录')
    return
  }
  inspecting.value = true
  try {
    const command = { requestId: newOperationId(), expectedRevision: inspectForm.revision, inspection }
    if (inspectForm.passed) await engineeringResourceApi.releasePrintPlate(inspectForm.plateId, command)
    else await engineeringResourceApi.failPrintPlate(inspectForm.plateId, command)
    ElMessage.success(inspectForm.passed ? '网版已检验放行' : '已登记检验不合格')
    inspectVisible.value = false
    await loadPlates()
    if (detailPlate.value?.plateId === inspectForm.plateId) await loadDetail(inspectForm.plateId)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '检验保存失败')
  } finally {
    inspecting.value = false
  }
}

function newOperationId(): string {
  return 'fp-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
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

async function loadPlates() {
  const current = ++listSequence
  loading.value = true
  try {
    const result: any = await filmModelApi.plates({
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      productId: selectedProductId.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    if (current !== listSequence) return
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

async function changePlate(plate: PlateWithSources, action: 'wash' | 'scrap') {
  const label = action === 'wash' ? '洗版' : '报废网版'
  let impact: any = null
  try {
    const result: any = await engineeringResourceApi.printPlateImpact(plate.plateId)
    impact = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '处置影响读取失败')
    return
  }
  if (impact?.plateRevision != null && Number(impact.plateRevision) !== Number(plate.revision)) {
    ElMessage.error('网版资料已变化，请刷新后重新预览')
    await loadPlates()
    return
  }
  const orderNos = Array.from(new Set((impact?.gaps || []).map((gap: any) => gap.orderNo))).join('、')
  const summary = `计入合格备用版后，新增缺版工单 ${impact?.orderIds?.length || 0} 张${orderNos ? `（${orderNos}）` : ''}；${impact?.unverified?.length || 0} 道工序要求无法核对。`
  let reason = ''
  try {
    const { value } = await ElMessageBox.prompt(`${summary} 请填写${label}原因`, label, {
      inputPlaceholder: `${label}原因（必填）`,
      inputValidator: (value: string) => (value && value.trim() ? true : '原因不能为空'),
    })
    reason = value.trim()
  } catch {
    return
  }
  try {
    const request = engineeringResourceApi[action === 'wash' ? 'washPrintPlate' : 'scrapPrintPlate']
    await request(plate.plateId, {
      requestId: newOperationId(),
      expectedRevision: Number(plate.revision ?? 0),
      impactToken: impact?.impactToken,
      reason,
    })
    ElMessage.success(`${label}已办理，历史来源与放行时间保持不变`)
    await loadPlates()
    if (detailPlate.value?.plateId === plate.plateId) await loadDetail(plate.plateId)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || `${label}失败，请重新预览`)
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
  await Promise.all([loadProducts(), loadPlates()])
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
  changePlate,
  openTrace,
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
