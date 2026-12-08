<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="网版"
      desc="从可用底片晒版，勾选本次实际覆盖的色版；洗版与报废只改状态，来源底片、覆盖色版与放行时间保持不变。"
      active="plates"
    />

    <el-card shadow="never" class="expose-card">
      <template #header><strong>从底片晒版</strong></template>
      <el-form inline>
        <el-form-item label="产品筛选">
          <el-select v-model="selectedProductId" clearable filterable placeholder="全部产品" style="width: 240px" @change="onProductChange">
            <el-option
              v-for="product in products"
              :key="product.productId"
              :label="`${product.productCode} ${product.productName}`"
              :value="product.productId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="可用底片">
          <el-select v-model="selectedCopyId" style="width: 380px" placeholder="选择可用底片">
            <el-option
              v-for="copy in availableCopies"
              :key="copy.copyId"
              :value="copy.copyId"
              :label="`${copy.copyNo} · ${coveredProductLabel(copy.covers)} · ${copy.impositionNo ? `拼版 ${copy.impositionNo}` : copy.filmVersionNo ? `V${copy.filmVersionNo}` : '历史片'}`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="空闲网框">
          <el-select v-model="selectedFrameId" style="width: 340px" placeholder="选择空闲且绷网合格的网框">
            <el-option
              v-for="frame in frames"
              :key="frame.frameId"
              :value="frame.frameId"
              :label="`${frame.frameNo} · ${frame.frameType || '网框'} · ${frame.currentStretch?.mesh ?? '-'}目 / ${frame.currentStretch?.tensionNcm ?? '-'} N/cm`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="印刷位置">
          <el-input v-model="position" maxlength="100" placeholder="默认居中" style="width: 180px" />
        </el-form-item>
        <el-form-item label="版号">
          <el-input v-model="plateNo" maxlength="80" placeholder="留空自动生成" style="width: 180px" />
        </el-form-item>
      </el-form>
      <template v-if="selectedCopy">
        <p class="cover-title">本次实际覆盖色版（仅允许选择来源底片中的色版，未勾选的不计入网版）</p>
        <el-checkbox-group v-model="actualStyleIds" class="actual-covers">
          <el-checkbox v-for="cover in selectedCopy.covers" :key="cover.styleId" :value="cover.styleId">
            {{ cover.styleNo || `#${cover.styleId}` }}
            <span class="muted">{{ productLabelOf(cover.productId) }} · {{ cover.colorNo || '—' }}</span>
          </el-checkbox>
        </el-checkbox-group>
        <el-button type="primary" :loading="exposing" :disabled="!actualStyleIds.length || !selectedFrameId" @click="expose">
          晒版并记录实际覆盖
        </el-button>
      </template>
      <p v-else class="muted">
        {{ availableCopies.length ? '请选择可用底片。' : '暂无可用底片；请先在底片页出片并确认回片。' }}
      </p>
      <p v-if="!frames.length" class="muted">暂无可用的空网框；请先在「工程管理 → 网框与绷网」新建网框并绷网。</p>
    </el-card>

    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="list-head">
          <strong>网版列表 · {{ filtered.length }} 块</strong>
          <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 150px" @change="loadPlates">
            <el-option v-for="item in plateStatusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-input v-model="keyword" clearable placeholder="网版号 / 来源底片" style="width: 220px" @keyup.enter="loadPlates" @clear="loadPlates" />
          <el-button @click="loadPlates">查询</el-button>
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
      <p v-if="!loading && !filtered.length" class="muted empty">暂无网版；可用上方「从底片晒版」生成。</p>
    </el-card>

    <el-drawer v-model="detailVisible" title="网版详情" size="720px" destroy-on-close append-to-body>
      <template v-if="detailPlate">
        <div class="detail-head">
          <span class="detail-no">{{ detailPlate.plateNo }}</span>
          <el-tag :type="plateStatusEnum.getTagProps(detailPlate.status).type">
            {{ plateStatusEnum.getLabel(detailPlate.status) || detailPlate.status }}
          </el-tag>
          <el-button link type="primary" class="detail-trace-link" @click="openTrace">在整链追溯中查看</el-button>
        </div>

        <el-descriptions :column="2" border size="small" class="detail-block" v-loading="detailLoading">
          <el-descriptions-item label="网版号">{{ detailPlate.plateNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ plateStatusEnum.getLabel(detailPlate.status) || detailPlate.status }}</el-descriptions-item>
          <el-descriptions-item label="覆盖产品">{{ plateProductLabel(detailPlate) }}</el-descriptions-item>
          <el-descriptions-item label="网框">{{ detailPlate.frameNo || detailPlate.frameId }}</el-descriptions-item>
          <el-descriptions-item label="印刷位置">{{ detailPlate.position || '—' }}</el-descriptions-item>
          <el-descriptions-item label="晒版时间">{{ detailPlate.createTime || activePlate?.createTime || '—' }}</el-descriptions-item>
          <el-descriptions-item label="放行人">{{ detailPlate.releasedBy || '—' }}</el-descriptions-item>
          <el-descriptions-item label="放行时间">{{ detailPlate.releasedTime || '—' }}</el-descriptions-item>
          <el-descriptions-item label="洗版时间">{{ detailPlate.washedTime || '—' }}</el-descriptions-item>
          <el-descriptions-item label="结束原因">{{ detailPlate.endReason || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-title">覆盖色版（本次实际覆盖 {{ detailCovers.length }} 行）</div>
        <el-table :data="detailCovers" border size="small">
          <el-table-column prop="productLabel" label="产品" min-width="140" />
          <el-table-column prop="styleNo" label="色版号" width="120" />
          <el-table-column prop="name" label="名称" width="100" />
          <el-table-column prop="colorNo" label="色号" width="90" />
          <el-table-column prop="versionLabel" label="来源版本" width="90" align="center" />
        </el-table>
        <p v-if="!detailCovers.length" class="muted">来源快照缺失，无法解析覆盖色版。</p>

        <div class="detail-title">来源底片</div>
        <el-table :data="detailSources" border size="small">
          <el-table-column prop="copyNo" label="底片号" width="150" />
          <el-table-column label="来源档案" min-width="160">
            <template #default="{ row }">
              {{ row.impositionNo ? `拼版 ${row.impositionNo}${row.impositionName ? ' ' + row.impositionName : ''}` : [row.filmNo, row.filmName].filter(Boolean).join(' ') || '—' }}
            </template>
          </el-table-column>
          <el-table-column label="来源版本" width="90" align="center">
            <template #default="{ row }">{{ row.impositionNo ? '逐行版本' : row.filmVersionNo ? `V${row.filmVersionNo}` : '历史片' }}</template>
          </el-table-column>
          <el-table-column label="实际覆盖色版" min-width="180">
            <template #default="{ row }">{{ row.styleLabels.join('、') || '—' }}</template>
          </el-table-column>
        </el-table>

        <div class="detail-title">追溯链（网版 → 底片 → 色版行 → 版本）</div>
        <div v-for="chain in traceChains" :key="chain.key" class="trace-chain">
          <el-tag type="success" effect="plain">{{ detailPlate.plateNo }}</el-tag>
          <span class="arrow">→</span>
          <el-tag type="primary" effect="plain">{{ chain.copyNo }}</el-tag>
          <span class="arrow">→</span>
          <el-tag type="warning" effect="plain">{{ chain.styleNo }} {{ chain.styleName }}</el-tag>
          <span class="arrow">→</span>
          <el-tag effect="plain">{{ chain.versionLabel }}</el-tag>
        </div>

        <div class="detail-title">状态变更记录</div>
        <el-timeline>
          <el-timeline-item v-for="(item, index) in historyItems" :key="index" :timestamp="item.at" :type="item.type">
            {{ item.label }}
          </el-timeline-item>
        </el-timeline>
        <p v-if="!historyItems.length" class="muted">暂无状态变更记录。</p>
      </template>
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
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { listProductPage } from '@/api/product'
import { filmModelApi, parseFilmPlateSources } from '@/api/product/film'
import type { FilmPlateRow, FilmPlateSource } from '@/api/product/film'
import { engineeringResourceApi } from '@/api/engineering/resource'
import { FilmCopyStatusEnum as copyStatusEnum } from '@/enums/product/film'
import { ScreenPlateStatusEnum as plateStatusEnum } from '@/enums/engineering/resource'
import { filmCenterStore } from '../mock'
import { useFilmCenterNav } from '../nav'

interface ProductLite { productId: number; productCode: string; productName: string }
interface CopyCover { styleId: number; styleNo?: string; name?: string | null; colorNo?: string | null; productId?: number; productCode?: string | null; productName?: string | null }
interface CopyRow {
  copyId: number
  copyNo: string
  status: string
  filmId: number
  filmNo?: string | null
  filmVersionNo?: number | null
  /** 拼版片来源（dev-20261208-163）：filmId 为空，以拼版号标识来源。 */
  impositionNo?: string | null
  covers: CopyCover[]
}
interface CoverTag { key: string; label: string; styleId: number; productId?: number; versionNo?: number }
interface PlateWithSources extends FilmPlateRow {
  sources: FilmPlateSource[]
  coverTags: CoverTag[]
  sourceCopyNos: string[]
}
interface IssueSourceRow extends FilmPlateSource { styleLabels: string[] }

const RETIRABLE_PLATE_STATUSES: readonly string[] = [
  plateStatusEnum.PENDING.value,
  plateStatusEnum.FAILED.value,
  plateStatusEnum.RELEASED.value,
]
const USABLE_COPY_STATUSES: readonly string[] = [copyStatusEnum.AVAILABLE.value, copyStatusEnum.REMAINING.value]

const { go } = useFilmCenterNav()
const products = ref<ProductLite[]>([])
const copies = ref<CopyRow[]>([])
const frames = ref<any[]>([])
const plates = ref<PlateWithSources[]>([])
const loading = ref(false)
const exposing = ref(false)

const selectedProductId = ref<number | ''>('')
const selectedCopyId = ref<number | ''>('')
const selectedFrameId = ref<number | ''>('')
const actualStyleIds = ref<number[]>([])
const position = ref('')
const plateNo = ref('')

const statusFilter = ref('')
const keyword = ref('')

const availableCopies = computed(() =>
  copies.value.filter(
    (copy) =>
      USABLE_COPY_STATUSES.includes(copy.status) &&
      (!selectedProductId.value || copy.covers.some((cover) => cover.productId === selectedProductId.value)),
  ),
)
const selectedCopy = computed(() => availableCopies.value.find((copy) => copy.copyId === selectedCopyId.value) || null)
const filtered = computed(() =>
  plates.value.filter((plate) => !selectedProductId.value || plate.sources.some((source) => source.productId === selectedProductId.value)),
)

watch(selectedCopy, (copy) => {
  actualStyleIds.value = copy ? copy.covers.map((cover) => cover.styleId) : []
})

function productLabelOf(productId?: number): string {
  if (!productId) return '—'
  const product = products.value.find((row) => row.productId === productId)
  return product ? `${product.productCode} ${product.productName}` : `#${productId}`
}

function coveredProductLabel(covers: CopyCover[]): string {
  const labels = Array.from(
    new Set(
      covers.map((cover) =>
        cover.productCode || cover.productName
          ? [cover.productCode, cover.productName].filter(Boolean).join(' ')
          : productLabelOf(cover.productId),
      ),
    ),
  ).filter((label) => label && label !== '—')
  return labels.length ? labels.join(' / ') : '—'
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

function normalizeCopy(row: any): CopyRow {
  return {
    ...row,
    copyId: Number(row.copyId),
    filmId: Number(row.filmId),
    filmNo: row.filmNo ? String(row.filmNo) : null,
    filmVersionNo: row.filmVersionNo != null && row.filmVersionNo !== '' ? Number(row.filmVersionNo) : null,
    impositionNo: row.impositionNo ? String(row.impositionNo) : null,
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
  try {
    const result: any = await filmModelApi.copies({ pageNum: 1, pageSize: 100 })
    copies.value = (result?.data?.records || []).map(normalizeCopy)
    const focusCopyId = Number(filmCenterStore.ui.focusCopyId || 0)
    if (focusCopyId && availableCopies.value.some((copy) => copy.copyId === focusCopyId)) selectedCopyId.value = focusCopyId
    else if (!availableCopies.value.some((copy) => copy.copyId === selectedCopyId.value)) selectedCopyId.value = availableCopies.value[0]?.copyId ?? ''
  } catch (error: any) {
    copies.value = []
    ElMessage.warning(error?.message || '底片列表加载失败')
  }
}

async function loadFrames() {
  try {
    const result: any = await engineeringResourceApi.listPrintFrames({ emptyOnly: true, pageNum: 1, pageSize: 200 })
    frames.value = ((result?.data?.records || []) as any[]).filter(
      (frame) => frame.currentStretch?.stretchId && !frame.currentPlate,
    )
    if (!frames.value.some((frame) => frame.frameId === selectedFrameId.value)) {
      selectedFrameId.value = frames.value[0]?.frameId ?? ''
    }
  } catch {
    frames.value = []
  }
}

async function loadPlates() {
  loading.value = true
  try {
    const result: any = await filmModelApi.plates({
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNum: 1,
      pageSize: 200,
    })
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
  } catch (error: any) {
    plates.value = []
    ElMessage.warning(error?.message || '网版列表加载失败')
  } finally {
    loading.value = false
  }
}

function onProductChange() {
  selectedCopyId.value = availableCopies.value[0]?.copyId ?? ''
}

async function expose() {
  const copy = selectedCopy.value
  if (!copy) {
    ElMessage.warning('请选择可用底片')
    return
  }
  const styleIds = [...actualStyleIds.value].sort((left, right) => left - right)
  if (!styleIds.length) {
    ElMessage.warning('请至少勾选一个本次实际覆盖的色版')
    return
  }
  const frame = frames.value.find((row) => Number(row.frameId) === Number(selectedFrameId.value))
  if (!frame?.currentStretch?.stretchId) {
    ElMessage.warning('请选择已绷网的空闲网框')
    return
  }
  if (!frame.currentStretch.qualified) {
    ElMessage.warning('该网框的绷网未合格，不能制版')
    return
  }
  exposing.value = true
  try {
    const result: any = await engineeringResourceApi.createPrintPlate({
      requestId: newOperationId(),
      expectedRevision: Number(frame.revision ?? 0),
      frameId: Number(frame.frameId),
      stretchId: Number(frame.currentStretch.stretchId),
      plateNo: plateNo.value.trim() || undefined,
      position: position.value.trim() || '居中',
      sourcesJson: JSON.stringify([{ model: 'FILM', copyId: copy.copyId, styles: styleIds.map((styleId) => ({ styleId })) }]),
    })
    const created = result?.data || {}
    ElMessage.success(`已晒版 ${created.plateNo || ''}，实际覆盖 ${styleIds.length} 行，待检验放行`)
    actualStyleIds.value = []
    plateNo.value = ''
    position.value = ''
    await Promise.all([loadPlates(), loadFrames(), loadCopies()])
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '晒版失败')
  } finally {
    exposing.value = false
  }
}

/* ---------- 详情 ---------- */
const detailVisible = ref(false)
const detailPlate = ref<PlateWithSources | null>(null)
const activePlate = ref<PlateWithSources | null>(null)
const detailLoading = ref(false)

const detailSources = computed<IssueSourceRow[]>(() => {
  const plate = detailPlate.value
  if (!plate) return []
  return plate.sources.map((source) => ({
    ...source,
    styleLabels: source.styles.map((style) => style.styleNo || `#${style.styleId}`),
  }))
})

const detailCovers = computed(() => {
  const plate = detailPlate.value
  if (!plate) return []
  const rows: { key: string; productLabel: string; styleNo: string; name: string; colorNo: string; versionLabel: string }[] = []
  for (const source of plate.sources) {
    for (const style of source.styles) {
      rows.push({
        key: `${source.copyId}-${style.styleId}`,
        productLabel: productLabelOf(style.productId ?? source.productId),
        styleNo: style.styleNo || `#${style.styleId}`,
        name: style.name || '—',
        colorNo: style.colorNo || style.inkColor || '—',
        versionLabel: style.versionNo ? `V${style.versionNo}` : source.filmVersionNo ? `V${source.filmVersionNo}` : '历史片',
      })
    }
  }
  return rows
})

const traceChains = computed(() => {
  const plate = detailPlate.value
  if (!plate) return []
  const chains: { key: string; copyNo: string; styleNo: string; styleName: string; versionLabel: string }[] = []
  for (const source of plate.sources) {
    for (const style of source.styles) {
      chains.push({
        key: `${source.copyId}-${style.styleId}`,
        copyNo: source.copyNo || `#${source.copyId}`,
        styleNo: style.styleNo || `#${style.styleId}`,
        styleName: style.name || '',
        versionLabel: style.versionNo ? `V${style.versionNo}` : source.filmVersionNo ? `V${source.filmVersionNo}` : '历史片',
      })
    }
  }
  return chains
})

const historyItems = computed(() => {
  const history = (detailPlate.value as any)?.history || []
  return history.map((event: any) => ({
    at: event.operateTime || '',
    label: `${event.actionLabel || event.actionType || '动作'}${event.description ? `：${event.description}` : ''}`,
    type: event.afterStatus === plateStatusEnum.SCRAPPED.value ? 'danger' : event.afterStatus === plateStatusEnum.WASHED.value ? 'info' : 'success',
  }))
})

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
  const focus = Number(filmCenterStore.ui.focusProductId || 0)
  if (focus) selectedProductId.value = focus
  await Promise.all([loadProducts(), loadCopies(), loadFrames(), loadPlates()])
  // 从齐套等入口带档案号进来时（dev-20261208-164），预选该档案的可用底片，直接进入晒版。
  const filmNo = String(filmCenterStore.ui.focusFilmNo || '')
  filmCenterStore.ui.focusFilmNo = ''
  if (filmNo) {
    selectedProductId.value = ''
    const target = availableCopies.value.find((copy) => copy.filmNo === filmNo)
    if (target) selectedCopyId.value = target.copyId
  }
})

defineExpose({
  products,
  copies,
  availableCopies,
  selectedProductId,
  selectedCopyId,
  selectedFrameId,
  actualStyleIds,
  frames,
  filtered,
  detailVisible,
  detailPlate,
  detailCovers,
  traceChains,
  historyItems,
  onProductChange,
  loadPlates,
  expose,
  openDetail,
  changePlate,
  openTrace,
})
</script>

<style scoped>
.expose-card {
  margin-bottom: 16px;
}
.cover-title {
  margin: 6px 0 10px;
  font-weight: 600;
  color: #303133;
}
.actual-covers {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  margin-bottom: 16px;
}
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
.detail-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.detail-no {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}
.detail-trace-link {
  margin-left: auto;
}
.detail-block {
  margin-bottom: 14px;
}
.detail-title {
  margin: 16px 0 8px;
  font-weight: 600;
  color: #303133;
}
.trace-chain {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.arrow {
  color: #c0c4cc;
}
</style>
