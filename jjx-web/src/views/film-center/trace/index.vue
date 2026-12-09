<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="整链追溯"
      desc="按产品把真实底片与网版串成一条链：产品 → 版本 → 色版行 → 底片 → 网版；点任一节点看该层真实数据。"
      active="trace"
    />

    <el-card shadow="never" class="selector-card">
      <div class="selector-line">
        <span class="selector-label">产品</span>
        <el-select v-model="selectedProductId" filterable style="width: 280px" placeholder="选择产品" @change="onProductChange">
          <el-option
            v-for="product in products"
            :key="product.productId"
            :label="`${product.productCode} ${product.productName}`"
            :value="product.productId"
          />
        </el-select>
        <span class="muted">链路由底片来源版本与网版来源快照实时组装。</span>
      </div>
    </el-card>

    <el-row :gutter="14" v-loading="loading">
      <el-col :span="11">
        <el-card shadow="never" class="tree-card">
          <template #header><div class="card-title">追溯树 <span class="muted">点节点看摘要</span></div></template>
          <el-tree
            v-if="tree.length"
            :key="treeKey"
            :data="tree"
            node-key="key"
            :props="{ label: 'label', children: 'children' }"
            default-expand-all
            highlight-current
            :expand-on-click-node="false"
            @node-click="onNodeClick"
          />
          <p v-else class="muted">
            {{ !selectedProductId ? '请选择产品。' : ledger && !ledger.hasArchive ? '该产品还没有菲林规范，请先在产品菲林页建档发布。' : '该产品暂无真实底片/网版链路。' }}
          </p>
        </el-card>
      </el-col>
      <el-col :span="13">
        <el-card shadow="never" class="detail-card">
          <template #header>
            <div class="card-title">
              节点摘要
              <el-tag v-if="displayNode" size="small" type="info" class="kind-tag">{{ KIND_LABELS[displayNode.kind] }}</el-tag>
            </div>
          </template>
          <template v-if="displayNode">
            <div class="node-title">{{ displayNode.label }}</div>
            <el-descriptions :column="1" border size="small">
              <el-descriptions-item v-for="item in displayNode.detail" :key="item.label" :label="item.label">
                {{ item.value }}
              </el-descriptions-item>
            </el-descriptions>
          </template>
          <p v-else class="muted">暂无节点</p>
        </el-card>

        <el-card shadow="never">
          <template #header><div class="card-title">版本</div></template>
          <el-timeline>
            <el-timeline-item
              v-for="version in versions"
              :key="version.versionId"
              :timestamp="version.publishedTime || version.createTime || ''"
              placement="top"
              :type="version.status === versionStatusEnum.PUBLISHED.value ? 'primary' : 'info'"
            >
              <div class="timeline-row">
                <span class="version-no">V{{ version.versionNo }}</span>
                <el-tag size="small" :type="versionStatusEnum.getTagProps(version.status).type">
                  {{ versionStatusEnum.getLabel(version.status) || version.status }}
                </el-tag>
                <span class="muted">底片 {{ copiesOfVersion(version.versionId).length }} 张</span>
              </div>
            </el-timeline-item>
          </el-timeline>
          <p v-if="!versions.length" class="muted">该产品暂无菲林版本。</p>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { listProductPage } from '@/api/product'
import { filmModelApi, filmVersionApi, parseFilmPlateSources } from '@/api/product/film'
import type { FilmPlateRow, FilmPlateSource } from '@/api/product/film'
import { FilmCopyStatusEnum as copyStatusEnum, FilmVersionStatusEnum as versionStatusEnum } from '@/enums/product/film'
import { ScreenPlateStatusEnum as plateStatusEnum } from '@/enums/engineering/resource'
import { filmCenterStore } from '../mock'

type TraceKind = 'product' | 'version' | 'style' | 'copy' | 'plate' | 'imposition'
interface TraceNode {
  key: string
  label: string
  kind: TraceKind
  refId: number | string
  detail: { label: string; value: string }[]
  children: TraceNode[]
}
interface ProductLite { productId: number; productCode: string; productName: string }
interface CopyCover { styleId: number; styleNo?: string; name?: string | null; colorNo?: string | null; productId?: number }
interface CopyRow {
  copyId: number
  copyNo: string
  status: string
  filmId?: number | null
  filmVersionId?: number | null
  filmVersionNo?: number | null
  impositionId?: number | null
  impositionNo?: string | null
  impositionName?: string | null
  designSourceJson?: any
  requestNo?: string | null
  receivedTime?: string | null
  receivedBy?: string | null
  issuedTime?: string | null
  issuedBy?: string | null
  createTime?: string | null
  createBy?: string | null
  covers: CopyCover[]
}
interface VersionRow { versionId: number; versionNo: number; status: string; publishedTime?: string | null; createTime?: string | null; styleCount?: number }
interface ImpositionRow {
  impositionId: number
  impositionNo: string
  name?: string | null
  productCount?: number
  productLabels?: string
  lineCount?: number
  lines?: any[]
}
interface PlateWithSources extends FilmPlateRow { sources: FilmPlateSource[] }

const KIND_LABELS: Record<TraceKind, string> = {
  product: '产品',
  version: '版本',
  style: '色版行',
  copy: '底片',
  plate: '网版',
  imposition: '拼版',
}

const products = ref<ProductLite[]>([])
const selectedProductId = ref<number | null>(null)
const ledger = ref<any>(null)
const copies = ref<CopyRow[]>([])
const versions = ref<VersionRow[]>([])
const plates = ref<PlateWithSources[]>([])
/** 拼版（dev-20261208-160）：覆盖本产品的拼版及其底片；拼版片 filmId 为空，不能按 filmId 取。 */
const impositions = ref<ImpositionRow[]>([])
const impositionCopies = ref<CopyRow[]>([])
const loading = ref(false)
const selectedNode = ref<TraceNode | null>(null)

const treeKey = computed(() => selectedProductId.value ?? 0)

const productPlates = computed(() =>
  plates.value.filter((plate) =>
    plate.sources.some(
      (source) =>
        source.productId === selectedProductId.value ||
        source.styles.some((style) => style.productId === selectedProductId.value),
    ),
  ),
)

const versionGroups = computed(() => {
  const groups = new Map<number, { versionId: number; versionNo: number; status: string; styleIds: Set<number>; copies: CopyRow[]; publishedTime?: string | null; createTime?: string | null }>()
  for (const version of versions.value) {
    groups.set(version.versionId, {
      versionId: version.versionId,
      versionNo: version.versionNo,
      status: version.status,
      styleIds: new Set<number>(),
      copies: [],
      publishedTime: version.publishedTime,
      createTime: version.createTime,
    })
  }
  const currentId = ledger.value?.currentVersion?.versionId != null ? Number(ledger.value.currentVersion.versionId) : null
  if (currentId) {
    const group = groups.get(currentId)
    if (group && ledger.value?.styles) for (const style of ledger.value.styles) group.styleIds.add(Number(style.styleId))
  }
  for (const copy of copies.value) {
    const versionId = copy.filmVersionId ?? 0
    let group = groups.get(versionId)
    if (!group) {
      group = { versionId: 0, versionNo: 0, status: '', styleIds: new Set<number>(), copies: [] }
      groups.set(versionId, group)
    }
    group.copies.push(copy)
    for (const cover of copy.covers) group.styleIds.add(cover.styleId)
  }
  return Array.from(groups.values()).sort((left, right) => right.versionNo - left.versionNo)
})

function findStyle(styleId: number): { styleNo: string; name: string; colorNo: string } {
  const fromLedger = (ledger.value?.styles || []).find((row: any) => Number(row.styleId) === styleId)
  if (fromLedger) return { styleNo: String(fromLedger.styleNo || ''), name: String(fromLedger.name || ''), colorNo: String(fromLedger.colorNo || '') }
  for (const copy of copies.value) {
    const cover = copy.covers.find((row) => row.styleId === styleId)
    if (cover) return { styleNo: String(cover.styleNo || ''), name: String(cover.name || ''), colorNo: String(cover.colorNo || '') }
  }
  for (const plate of plates.value) {
    for (const source of plate.sources) {
      const style = source.styles.find((row) => row.styleId === styleId)
      if (style) return { styleNo: String(style.styleNo || ''), name: String(style.name || ''), colorNo: String(style.colorNo || '') }
    }
  }
  return { styleNo: `#${styleId}`, name: '', colorNo: '' }
}

function plateCoversLabel(plate: PlateWithSources): string {
  return Array.from(
    new Set(plate.sources.flatMap((source) => source.styles.map((style) => style.styleNo || `#${style.styleId}`))),
  ).join('、')
}

function buildTree(): TraceNode[] {
  const product = ledger.value?.product
  if (!product || !ledger.value?.hasArchive) return []
  const root: TraceNode = {
    key: `product-${product.productId}`,
    kind: 'product',
    refId: product.productId,
    label: `${product.productCode} ${product.productName}`,
    detail: [
      { label: '产品编码', value: String(product.productCode || '—') },
      { label: '产品名称', value: String(product.productName || '—') },
      { label: '菲林号', value: String(ledger.value?.filmNo || '—') },
      { label: '版本数', value: String(versions.value.length) },
      { label: '底片数', value: String(copies.value.length) },
      { label: '拼版数', value: String(impositions.value.length) },
      { label: '拼版底片', value: String(impositionCopies.value.length) },
      { label: '网版数', value: String(productPlates.value.length) },
    ],
    children: [],
  }
  for (const group of versionGroups.value) {
    const versionLabel = group.versionId ? `V${group.versionNo}` : '历史片（无版本）'
    const versionNode: TraceNode = {
      key: `version-${group.versionId}`,
      kind: 'version',
      refId: group.versionId,
      label: `${versionLabel}${group.status ? ` · ${versionStatusEnum.getLabel(group.status) || group.status}` : ''}`,
      detail: [
        { label: '版本', value: versionLabel },
        { label: '状态', value: group.status ? versionStatusEnum.getLabel(group.status) || group.status : '历史片无版本' },
        { label: '色版行', value: String(group.styleIds.size) },
        { label: '底片', value: String(group.copies.length) },
        { label: '发布/创建', value: String(group.publishedTime || group.createTime || '—') },
      ],
      children: [],
    }
    const styleIds = Array.from(group.styleIds).sort((left, right) => left - right)
    for (const styleId of styleIds) {
      const style = findStyle(styleId)
      const styleCopies = group.copies.filter((copy) => copy.covers.some((cover) => cover.styleId === styleId))
      const styleNode: TraceNode = {
        key: `style-${group.versionId}-${styleId}`,
        kind: 'style',
        refId: styleId,
        label: `${style.styleNo} ${style.name}`.trim(),
        detail: [
          { label: '色版号', value: style.styleNo || `#${styleId}` },
          { label: '名称', value: style.name || '—' },
          { label: '色号', value: style.colorNo || '—' },
          { label: '来源版本', value: versionLabel },
          { label: '底片', value: String(styleCopies.length) },
        ],
        children: [],
      }
      for (const copy of styleCopies) {
        const copyPlates = productPlates.value.filter((plate) =>
          plate.sources.some(
            (source) => source.copyId === copy.copyId && source.styles.some((row) => row.styleId === styleId),
          ),
        )
        const copyNode: TraceNode = {
          key: `copy-${copy.copyId}-${styleId}`,
          kind: 'copy',
          refId: copy.copyId,
          label: `${copy.copyNo}${copyPlates.length ? ` · ${copyPlates.length} 块网版` : ' · 未晒版'}`,
          detail: [
            { label: '片号', value: copy.copyNo },
            { label: '状态', value: copyStatusEnum.getLabel(copy.status) || copy.status },
            { label: '来源版本', value: copy.filmVersionNo ? `V${copy.filmVersionNo}` : '历史片无版本' },
            { label: '底片图来源', value: copyDesignSourceLabel(copy) },
            { label: '请求单', value: copy.requestNo || '—' },
            { label: '覆盖色版', value: copy.covers.map((cover) => cover.styleNo || `#${cover.styleId}`).join('、') || '—' },
            { label: '申请（人/时间）', value: stageLabel(copy.createTime, copy.createBy) },
            { label: '出片（人/时间）', value: stageLabel(copy.issuedTime, copy.issuedBy) },
            { label: '回片（人/时间）', value: stageLabel(copy.receivedTime, copy.receivedBy) },
          ],
          children: [],
        }
        for (const plate of copyPlates)
          copyNode.children.push(plateNode(plate, `plate-${plate.plateId}-${copy.copyId}-${styleId}`))
        styleNode.children.push(copyNode)
      }
      versionNode.children.push(styleNode)
    }
    root.children.push(versionNode)
  }
  // 拼版节点（dev-20261208-160）：拼版片 filmId 为空，不能按产品档案取，按覆盖本产品的拼版带出。
  for (const imposition of impositions.value) {
    const impositionCopyRows = impositionCopies.value.filter(
      (copy) => copy.impositionId === imposition.impositionId,
    )
    const impositionNode: TraceNode = {
      key: `imposition-${imposition.impositionId}`,
      kind: 'imposition',
      refId: imposition.impositionId,
      label: `${imposition.impositionNo}${imposition.name ? ` ${imposition.name}` : ''} · 拼版`,
      detail: [
        { label: '拼版号', value: imposition.impositionNo },
        { label: '名称', value: imposition.name || '—' },
        { label: '覆盖产品', value: imposition.productLabels || String(imposition.productCount ?? 0) },
        { label: '覆盖行', value: String(imposition.lineCount ?? imposition.lines?.length ?? 0) },
        { label: '底片', value: String(impositionCopyRows.length) },
      ],
      children: [],
    }
    for (const copy of impositionCopyRows) {
      const copyPlates = productPlates.value.filter((plate) =>
        plate.sources.some(
          (source) =>
            source.copyId === copy.copyId &&
            source.styles.some((row) => row.productId === selectedProductId.value),
        ),
      )
      const lineVersions = (imposition.lines || [])
        .map((line: any) => `${line.styleNo || `#${line.styleId}`} V${line.versionNo}`)
        .join('、')
      const copyNode: TraceNode = {
        key: `imposition-copy-${copy.copyId}`,
        kind: 'copy',
        refId: copy.copyId,
        label: `${copy.copyNo}${copyPlates.length ? ` · ${copyPlates.length} 块网版` : ' · 未晒版'}`,
        detail: [
          { label: '片号', value: copy.copyNo },
          { label: '状态', value: copyStatusEnum.getLabel(copy.status) || copy.status },
          { label: '拼版', value: imposition.impositionNo },
          { label: '各行版本（出片时冻结）', value: lineVersions || '—' },
          { label: '本产品覆盖色版', value: copy.covers.map((cover) => cover.styleNo || `#${cover.styleId}`).join('、') || '—' },
          { label: '底片图来源', value: copyDesignSourceLabel(copy) },
          { label: '申请（人/时间）', value: stageLabel(copy.createTime, copy.createBy) },
          { label: '出片（人/时间）', value: stageLabel(copy.issuedTime, copy.issuedBy) },
          { label: '回片（人/时间）', value: stageLabel(copy.receivedTime, copy.receivedBy) },
        ],
        children: [],
      }
      for (const plate of copyPlates)
        copyNode.children.push(plateNode(plate, `plate-${plate.plateId}-${copy.copyId}-imp`))
      impositionNode.children.push(copyNode)
    }
    root.children.push(impositionNode)
  }
  return [root]
}

/** 网版节点：单产品链与拼版链共用一套展示字段（同一实现，不复制第二份）。 */
function plateNode(plate: PlateWithSources, key: string): TraceNode {
  return {
    key,
    kind: 'plate',
    refId: plate.plateId,
    label: `${plate.plateNo} · ${plateStatusEnum.getLabel(plate.status) || plate.status}`,
    detail: [
      { label: '网版号', value: plate.plateNo },
      { label: '状态', value: plateStatusEnum.getLabel(plate.status) || plate.status },
      { label: '网框', value: String(plate.frameNo || plate.frameId) },
      { label: '印刷位置', value: plate.position || '—' },
      { label: '放行时间', value: plate.releasedTime || '—' },
      { label: '洗版时间', value: plate.washedTime || '—' },
      { label: '实际覆盖色版', value: plateCoversLabel(plate) || '—' },
      { label: '来源底片', value: Array.from(new Set(plate.sources.map((source) => source.copyNo))).join('、') || '—' },
      { label: '来源拼版', value: Array.from(new Set(plate.sources.map((source) => source.impositionNo).filter(Boolean))).join('、') || '—' },
    ],
    children: [],
  }
}

const tree = computed<TraceNode[]>(() => buildTree())
const displayNode = computed<TraceNode | null>(() => selectedNode.value || tree.value[0] || null)

function copiesOfVersion(versionId: number): CopyRow[] {
  return copies.value.filter((copy) => (copy.filmVersionId ?? 0) === versionId)
}

function onNodeClick(node: TraceNode) {
  selectedNode.value = node
}

function findNode(nodes: TraceNode[], predicate: (node: TraceNode) => boolean): TraceNode | null {
  for (const node of nodes) {
    if (predicate(node)) return node
    const found = findNode(node.children, predicate)
    if (found) return found
  }
  return null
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

/** 追溯三段（dev-20261209-013）：申请 → 出片 → 回片 分别显示时间与操作人。 */
function stageLabel(time?: string | null, by?: string | null): string {
  const when = String(time || '').trim()
  const who = String(by || '').trim()
  if (!when && !who) return '—'
  return [when, who].filter(Boolean).join(' · ')
}

function copyDesignSourceLabel(copy: CopyRow): string {
  const code = copy.designSourceJson?.source
  if (code === 'ARCHIVE') return '档案设计图'
  if (code === 'UPLOAD') return '本次上传'
  if (code === 'CROP') return '母图裁剪'
  return code ? String(code) : '—'
}

function normalizeCopy(row: any): CopyRow {
  return {
    ...row,
    copyId: Number(row.copyId),
    filmId: row.filmId != null ? Number(row.filmId) : null,
    filmVersionId: row.filmVersionId != null ? Number(row.filmVersionId) : null,
    filmVersionNo: row.filmVersionNo != null && row.filmVersionNo !== '' ? Number(row.filmVersionNo) : null,
    impositionId: row.impositionId != null ? Number(row.impositionId) : null,
    impositionNo: row.impositionNo || null,
    impositionName: row.impositionName || null,
    designSourceJson: row.designSourceJson || null,
    covers: Array.isArray(row.covers)
      ? row.covers.map((cover: any) => ({ ...cover, styleId: Number(cover.styleId), productId: cover.productId != null ? Number(cover.productId) : undefined }))
      : [],
  }
}

async function loadProduct(productId: number) {
  loading.value = true
  selectedNode.value = null
  try {
    const ledgerResult: any = await filmModelApi.productFilmLedger(productId)
    ledger.value = ledgerResult?.data || null
    if (!ledger.value?.hasArchive) {
      versions.value = []
      copies.value = []
      plates.value = []
      impositions.value = []
      impositionCopies.value = []
      return
    }
    const filmId = ledger.value?.filmId != null ? Number(ledger.value.filmId) : null
    const [versionResult, copyResult, plateResult]: any[] = await Promise.all([
      filmVersionApi.versions(productId, { pageNum: 1, pageSize: 100 }),
      filmModelApi.copies(filmId ? { filmId, pageNum: 1, pageSize: 100 } : { pageNum: 1, pageSize: 100 }),
      filmModelApi.plates({ pageNum: 1, pageSize: 200 }),
    ])
    versions.value = (versionResult?.data?.records || []).map((row: any) => ({
      versionId: Number(row.versionId),
      versionNo: Number(row.versionNo),
      status: String(row.status),
      styleCount: row.styleCount != null ? Number(row.styleCount) : undefined,
      publishedTime: row.publishedTime ?? null,
      createTime: row.createTime ?? null,
    }))
    copies.value = (copyResult?.data?.records || []).map(normalizeCopy)
    plates.value = ((plateResult?.data?.records || []) as FilmPlateRow[]).map((row) => ({ ...row, sources: parseFilmPlateSources(row) }))
    // 拼版是补充链路（dev-20261208-160）：读取失败只清拼版节点，不拖垮单产品追溯链。
    try {
      await loadImpositions(productId)
    } catch {
      impositions.value = []
      impositionCopies.value = []
    }
  } catch (error: any) {
    ledger.value = null
    versions.value = []
    copies.value = []
    plates.value = []
    impositions.value = []
    impositionCopies.value = []
    ElMessage.warning(error?.message || '整链数据加载失败')
  } finally {
    loading.value = false
  }
  const focusCopyId = Number(filmCenterStore.ui.focusCopyId || 0)
  if (focusCopyId) {
    const node = findNode(tree.value, (item) => item.kind === 'copy' && Number(item.refId) === focusCopyId)
    if (node) selectedNode.value = node
  }
}

async function loadImpositions(productId: number) {
  const result: any = await filmModelApi.impositions({ productId, pageNum: 1, pageSize: 100 })
  const impositionRows: ImpositionRow[] = (result?.data?.records || []).map((row: any) => ({
    impositionId: Number(row.impositionId),
    impositionNo: String(row.impositionNo || ''),
    name: row.name ?? null,
    productCount: Number(row.productCount ?? 0),
    productLabels: row.productLabels || '',
    lineCount: Number(row.lineCount ?? 0),
  }))
  const details = await Promise.all(
    impositionRows.map((row) => filmModelApi.impositionDetail(row.impositionId).catch(() => null)),
  )
  impositionRows.forEach((row, index) => {
    row.lines = (details[index] as any)?.data?.lines || []
  })
  const copyLists: any[] = await Promise.all(
    impositionRows.map((row) =>
      filmModelApi.copies({ impositionId: row.impositionId, pageNum: 1, pageSize: 100 }).catch(() => null),
    ),
  )
  impositions.value = impositionRows
  impositionCopies.value = copyLists.flatMap((list) => (list?.data?.records || []).map(normalizeCopy))
}

function onProductChange() {
  filmCenterStore.ui.focusProductId = selectedProductId.value ? String(selectedProductId.value) : ''
  if (selectedProductId.value) void loadProduct(selectedProductId.value)
}

onMounted(async () => {
  await loadProducts()
  const focus = Number(filmCenterStore.ui.focusProductId || 0)
  const target = products.value.some((row) => row.productId === focus) ? focus : products.value[0]?.productId ?? null
  selectedProductId.value = target
  if (target) await loadProduct(target)
})

defineExpose({
  selectedProductId,
  products,
  tree,
  versions,
  ledger,
  displayNode,
  impositions,
  impositionCopies,
  onNodeClick,
  onProductChange,
})
</script>

<style scoped>
.selector-card {
  margin-bottom: 14px;
}
.selector-line {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.selector-label {
  font-weight: 600;
  color: #303133;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.tree-card,
.detail-card {
  margin-bottom: 14px;
}
.node-title {
  margin-bottom: 10px;
  font-size: 15px;
  font-weight: 600;
  color: #303133;
}
.kind-tag {
  margin-left: 8px;
}
.timeline-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.version-no {
  font-weight: 600;
  color: #303133;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
