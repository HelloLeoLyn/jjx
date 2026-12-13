<template>
  <div class="app-container image-workspace" :class="{ embedded: !!fixedProductId }">
    <div v-if="!fixedProductId" class="workspace-heading">
      <div>
        <h2>工程图片</h2>
        <p>按产品统一查看菲林图、样式图、刀模设计图与作业规范附件</p>
      </div>
    </div>

    <div class="workspace-layout">
      <aside v-if="!fixedProductId" class="product-panel">
        <div class="panel-heading">
          <strong>产品</strong>
          <el-button link :disabled="productLoading" @click="loadProducts">刷新</el-button>
        </div>
        <ProductSelector
          v-model="selectorProduct"
          :options="selectorProduct ? [selectorProduct] : []"
          allow-remote-with-options
          status-scope="active"
          :clearable="false"
          placeholder="搜索产品名称 / 编码"
          @change="onProductChange"
        />
        <div v-loading="productLoading" class="product-list">
          <button
            v-for="product in products"
            :key="product.productId"
            class="product-item"
            :class="{ active: selected?.productId === product.productId }"
            @click="choose(product)"
          >
            <span>{{ product.productName }}</span>
            <small>{{ product.productCode }}</small>
            <small v-if="product.machineModel" class="machine-model">{{
              product.machineModel
            }}</small>
          </button>
          <el-empty
            v-if="!productLoading && !products.length"
            description="暂无产品"
            :image-size="60"
          />
        </div>
        <el-pagination
          small
          layout="prev, pager, next"
          :pager-count="5"
          :total="total"
          :page-size="pageSize"
          :current-page="pageNum"
          @current-change="changePage"
        />
      </aside>

      <main class="image-panel">
        <template v-if="selected">
          <div class="product-summary">
            <div class="summary-title">
              <h3>{{ selected.productName }}</h3>
              <el-tag size="small" type="info">{{ selected.productCode }}</el-tag>
              <el-tag v-if="selected.machineModel" size="small" type="success">{{
                selected.machineModel
              }}</el-tag>
              <el-tooltip
                v-if="!viewOnly"
                :disabled="!maintainBlockedReason"
                :content="maintainBlockedReason"
                placement="bottom"
              >
                <span>
                  <el-button
                    size="small"
                    type="primary"
                    :disabled="!!maintainBlockedReason"
                    @click="libraryVisible = true"
                    >工程图片维护</el-button
                  >
                </span>
              </el-tooltip>
            </div>
          </div>
          <el-alert
            v-if="imageReady && !hideCheckAlert && missingRequired.length"
            type="error"
            :closable="false"
            class="image-check"
            :title="`必需图片缺失：${missingRequired.join('、')}`"
          />
          <el-alert
            v-if="imageReady && !hideCheckAlert && missingOptional.length"
            type="warning"
            :closable="false"
            class="image-check"
            :title="`建议补充：${missingOptional.join('、')}（可继续提交定版）`"
          />

          <div class="filter-bar">
            <el-select
              v-model="typeFilter"
              clearable
              placeholder="全部图片类型"
              style="width: 170px"
              @change="search"
            >
              <el-option
                v-for="type in visibleTypes"
                :key="type.value"
                :label="type.label"
                :value="type.value"
              />
            </el-select>
            <el-select
              v-model="sourceFilter"
              clearable
              placeholder="全部来源"
              style="width: 140px"
              @change="search"
            >
              <el-option
                v-for="source in sourceOptions"
                :key="source.value"
                :label="source.label"
                :value="source.value"
              />
            </el-select>
            <el-input
              v-model="keyword"
              clearable
              placeholder="图片名称 / 关联号"
              style="width: 220px"
              @keyup.enter="search"
            />
            <el-button type="primary" @click="search">查询</el-button>
            <el-button @click="reset">重置</el-button>
          </div>

          <div v-loading="imageLoading" class="image-body">
            <section class="preview-pane">
              <template v-if="current">
                <div class="preview-head">
                  <strong>{{ current.name }}</strong>
                  <span>
                    {{ current.documentTypeLabel }} · {{ current.sourceLabel
                    }}<template v-if="current.assocNo"> · {{ current.assocNo }}</template>
                  </span>
                </div>
                <div
                  class="preview-canvas"
                  @wheel.prevent="onWheel"
                  @pointerdown="onPointerDown"
                  @pointermove="onPointerMove"
                  @pointerup="onPointerUp"
                  @pointerleave="onPointerUp"
                  @dblclick="toggleFit"
                >
                  <img
                    v-if="canShowImage(current) && previewSrc"
                    :key="current.attachmentId"
                    :src="previewSrc"
                    class="preview-img"
                    :class="viewMode"
                    :style="imageStyle"
                    draggable="false"
                    alt=""
                  />
                  <iframe v-else-if="isPdf(current)" :src="url(current)" title="PDF 预览" />
                  <div v-else class="no-preview">
                    <el-icon :size="42"><Document /></el-icon>
                    <span>该格式不支持在线预览</span>
                    <el-button type="primary" link @click="download(current)">下载文件</el-button>
                  </div>
                </div>
                <div v-if="canShowImage(current)" class="preview-toolbar">
                  <el-button size="small" @click="fitView">适应窗口</el-button>
                  <el-button size="small" @click="actualSize">1:1</el-button>
                  <el-button size="small" @click="zoomBy(1.2)">＋</el-button>
                  <el-button size="small" @click="zoomBy(1 / 1.2)">－</el-button>
                  <el-button size="small" @click="openFull">全屏</el-button>
                  <span class="zoom-text">{{ Math.round(scale * 100) }}%</span>
                </div>
                <div class="preview-meta">
                  <span>大小：{{ formatSize(current.fileSize) }}</span>
                  <span v-if="canShowImage(current)">像素：{{ pixelText(current) }}</span>
                  <span>创建：{{ current.createdAt || '—' }}</span>
                </div>
              </template>
              <el-empty v-else description="选择右侧图片查看" :image-size="80" />
            </section>

            <section class="list-pane">
              <div class="list-head">
                <strong>图片记录（{{ imageTotal }}）</strong>
              </div>
              <div class="list-table">
                <el-table
                  :data="rows"
                  border
                  size="small"
                  height="100%"
                  class="image-table"
                  row-key="attachmentId"
                  highlight-current-row
                  :current-row-key="current?.attachmentId"
                  @row-click="selectRow"
                >
                  <el-table-column label="小图" width="56" align="center">
                    <template #default="{ row }">
                      <img
                        v-if="canShowImage(row) && thumbnailOf(row)"
                        :src="thumbnailOf(row)"
                        :alt="row.name"
                        class="row-thumb"
                        loading="lazy"
                      />
                      <el-icon v-else :size="20" class="row-thumb-empty"><Document /></el-icon>
                    </template>
                  </el-table-column>
                  <el-table-column label="图片名称" min-width="148">
                    <template #default="{ row }">
                      <div class="name-main" :title="row.name">{{ row.name }}</div>
                      <div class="name-sub">
                        {{ row.sourceLabel }} · {{ formatSize(row.fileSize) }}
                        <template v-if="pixelText(row) !== '—'"> · {{ pixelText(row) }}</template>
                      </div>
                    </template>
                  </el-table-column>
                  <el-table-column label="类型" width="188">
                    <template #default="{ row }">
                      <EngineeringImageTypeSelect
                        v-if="canEditRecordType(row)"
                        :model-value="row.documentType || ''"
                        :types="editableTypes"
                        :available-groups="availableGroups"
                        :clearable="false"
                        placeholder="未分类"
                        :disabled="savingAttachmentId === row.attachmentId"
                        @update:model-value="(value) => changeDocumentType(row, value)"
                      />
                      <!-- 有维护权限但该行不能就地改（台账来源/不在草稿清单）：保留下拉形态置灰；
                           类型不在可编辑集合里时直接用中文标签，避免显示 ENG_* 编码。 -->
                      <EngineeringImageTypeSelect
                        v-else-if="
                          canEditRecords &&
                          editableTypes.length &&
                          editableTypes.some((type) => type.code === row.documentType)
                        "
                        :model-value="row.documentType || ''"
                        :types="editableTypes"
                        :available-groups="availableGroups"
                        :clearable="false"
                        placeholder="未分类"
                        disabled
                      />
                      <el-tag v-else size="small" type="info">{{
                        row.documentTypeLabel || '未分类'
                      }}</el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="是否打印" width="86" align="center">
                    <template #default="{ row }">
                      <el-checkbox
                        v-if="canEditRecordPrint(row)"
                        :model-value="row.print === true"
                        :disabled="savingAttachmentId === row.attachmentId"
                        @update:model-value="(value) => changePrint(row, value === true)"
                      />
                      <span v-else class="print-state" :class="{ muted: row.print == null }">{{
                        row.print == null ? '—' : row.print ? '是' : '否'
                      }}</span>
                    </template>
                  </el-table-column>
                  <el-table-column
                    prop="assocNo"
                    label="关联号"
                    width="100"
                    show-overflow-tooltip
                  />
                  <el-table-column label="操作" width="156">
                    <template #default="{ row }">
                      <el-button link type="primary" @click.stop="download(row)">{{
                        row.originalAttachmentId ? '下载预览' : '下载'
                      }}</el-button>
                      <el-button
                        v-if="row.originalAttachmentId"
                        link
                        type="primary"
                        :title="row.originalName || '下载原图'"
                        @click.stop="downloadOriginal(row)"
                        >下载原图</el-button
                      >
                    </template>
                  </el-table-column>
                </el-table>
              </div>
              <el-pagination
                small
                layout="prev, pager, next"
                :pager-count="5"
                :total="imageTotal"
                :page-size="imageSize"
                :current-page="imagePage"
                class="list-pagination"
                @current-change="changeImagePage"
              />
            </section>
          </div>
        </template>
        <el-empty v-else description="从左侧选择产品" :image-size="100" />
      </main>
    </div>

    <el-dialog
      v-model="libraryVisible"
      title="工程图片维护"
      width="clamp(1080px, 92vw, 1400px)"
      top="4vh"
      append-to-body
      destroy-on-close
    >
      <EngineeringDrawingLibrary
        v-if="libraryVisible && selected"
        :key="selected.productId"
        :product-id="selected.productId"
        :product-code="selected.productCode"
        :product-name="selected.productName"
        :show-versions="false"
        mode="image-library"
        :maintenance-mode="maintenanceMode"
        :available-groups="availableGroups"
        @busy="emit('busy', $event)"
        @updated="onLibraryUpdated"
      />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Document } from '@element-plus/icons-vue'
import { getFullProduct, listProductPage } from '@/api/product'
import ProductSelector from '@/components/Selector/ProductSelector.vue'
import EngineeringDrawingLibrary from '../drawing/components/EngineeringDrawingLibrary.vue'
import { attachmentApi } from '@/api/system/attachment'
import { engineeringImageApi, type EngineeringImage } from '@/api/engineering/images'
import { attachmentRefApi, type AttachmentDocumentTypeItem } from '@/api/system/attachmentRef'
import { typeBelongsToCategory } from '@/components/attachment/useAttachmentDocTypes'
import EngineeringImageTypeSelect from '@/components/engineering/EngineeringImageTypeSelect.vue'
import { useImageThumbnails } from '@/composables/useImageThumbnails'
import { useUserStore } from '@/store/modules/user'

defineOptions({ name: 'EngineeringImages' })
// 作业规范页签切回时重新拉取（dev-20261211-005）：避免上传结构图后仍显示旧的缺项红条。
defineExpose({ reload: () => loadImages(1) })
const props = defineProps<{
  fixedProductId?: number
  viewOnly?: boolean
  /** 维护权限口径：owner = 作业规范制定人走 spec:edit；drawing = 工程图片权限走 drawing:edit。 */
  maintenanceMode?: 'owner' | 'drawing'
  /** 非空时禁用「工程图片维护」入口，并以此文案提示原因。 */
  maintainBlockedReason?: string
  /** 嵌在作业规范页签里时隐藏本组件的缺项红条，由页签内的统一提示承担（dev-20261211-006）。 */
  hideCheckAlert?: boolean
  /** 产品工艺路线现有部位（PANEL/UP_LINE/DOWN_LINE），透传给资料类型下拉；不传=不过滤（dev-20261211-015）。 */
  availableGroups?: string[]
}>()
const emit = defineEmits<{ busy: [value: boolean]; updated: []; checks: [value: any[]] }>()
const fixedProductId = computed(() => props.fixedProductId)
const viewOnly = computed(() => props.viewOnly)
const maintenanceMode = computed(() => props.maintenanceMode || 'drawing')
const maintainBlockedReason = computed(() => props.maintainBlockedReason || '')
const hideCheckAlert = computed(() => props.hideCheckAlert === true)
function onLibraryUpdated() {
  void loadImages(1)
  emit('updated')
}

interface ProductRow {
  productId: number
  productCode: string
  productName: string
  machineModel?: string
}

const route = useRoute()
const products = ref<ProductRow[]>([])
const selected = ref<ProductRow>()
const libraryVisible = ref(false)
const selectorProduct = ref<any>(null)
const productLoading = ref(false)
const pageNum = ref(1)
const pageSize = 15
const total = ref(0)

const rows = ref<EngineeringImage[]>([])
const types = ref<{ value: string; label: string; hidden?: boolean; legacy?: boolean }[]>([])
const missingRequired = ref<string[]>([])
const missingOptional = ref<string[]>([])
const visibleTypes = computed(() => types.value.filter((type) => !type.hidden && !type.legacy))
const user = useUserStore()
const docTypeTree = ref<AttachmentDocumentTypeItem[]>([])
const savingAttachmentId = ref<number | null>(null)
/** 行内改类型/打印沿用图片维护权限；owner 模式的只读由父级 viewOnly 兜底。 */
const canEditRecords = computed(
  () =>
    !viewOnly.value &&
    (user.hasPermission('engineering:drawing:edit') ||
      user.hasPermission('engineering:work-spec:edit'))
)
const availableGroups = computed(() => props.availableGroups || [])
/** 与工程图片维护弹窗同口径：ENGINEERING_DOC 叶子、启用、未隐藏、非历史、支持 work_spec 来源。 */
const editableTypes = computed(() =>
  docTypeTree.value.filter((type) => {
    if (!type.parentCode || type.isActive !== 1 || type.hidden || type.legacy === 1) return false
    if (!typeBelongsToCategory(docTypeTree.value, type.code, 'ENGINEERING_DOC', { leafOnly: true }))
      return false
    return !Array.isArray(type.sources) || type.sources.includes('work_spec')
  })
)
const typeFilter = ref('')
const sourceFilter = ref('')
const keyword = ref('')
const imageLoading = ref(false)
const imageReady = ref(false)
const imageTotal = ref(0)
const imagePage = ref(1)
const imageSize = 12
const current = ref<EngineeringImage | null>(null)
const viewMode = ref<'fit' | 'manual'>('fit')
/** 1:1 才加载原图；默认用 2048px 降采样图，拖动/缩放才不卡。 */
const previewFull = ref(false)
const { urlOf: thumbnailUrl } = useImageThumbnails(320)
const { urlOf: previewUrl } = useImageThumbnails(2048)
const scale = ref(1)
const offsetX = ref(0)
const offsetY = ref(0)
const dragging = ref(false)
let dragOrigin = { x: 0, y: 0, ox: 0, oy: 0 }
const imageStyle = computed(() =>
  viewMode.value === 'manual'
    ? { transform: `translate(${offsetX.value}px, ${offsetY.value}px) scale(${scale.value})` }
    : {}
)
const sourceOptions = [
  { value: 'work_spec', label: '作业规范' },
  { value: 'product', label: '产品图集' },
  { value: 'die', label: '刀模' },
  { value: 'film', label: '菲林' },
  { value: 'style', label: '样式' },
]

let listGeneration = 0
let detailGeneration = 0
let disposed = false

async function loadProducts() {
  const currentGeneration = ++listGeneration
  productLoading.value = true
  try {
    const res = await listProductPage({ pageNum: pageNum.value, pageSize })
    if (disposed || currentGeneration !== listGeneration) return
    products.value = (res.data?.records || []) as ProductRow[]
    total.value = Number(res.data?.total || 0)
    if (!selected.value && products.value.length) choose(products.value[0])
  } catch (error) {
    if (currentGeneration === listGeneration && !disposed)
      ElMessage.error(error instanceof Error ? error.message : '产品加载失败')
  } finally {
    if (currentGeneration === listGeneration && !disposed) productLoading.value = false
  }
}

async function choose(product: Pick<ProductRow, 'productId'>) {
  if (selected.value?.productId === product.productId) return
  const generation = ++detailGeneration
  try {
    const res = await getFullProduct(product.productId)
    if (disposed || generation !== detailGeneration) return
    const detail = res.data?.product as any
    if (!detail) throw new Error('产品不存在或已删除')
    selected.value = detail
    selectorProduct.value = detail
    keyword.value = ''
    typeFilter.value = ''
    sourceFilter.value = ''
    await loadImages(1)
  } catch (error) {
    if (generation === detailGeneration)
      ElMessage.error(error instanceof Error ? error.message : '产品加载失败')
  }
}

function onProductChange(_value: unknown, product: any) {
  if (product) choose(product)
}

async function loadImages(page: number) {
  if (!selected.value) return
  imageLoading.value = true
  imageReady.value = false
  try {
    const res = await engineeringImageApi.list({
      productId: selected.value.productId,
      documentType: typeFilter.value || undefined,
      source: sourceFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNum: page,
      pageSize: imageSize,
    })
    const data = res.data || ({} as any)
    types.value = data.types || []
    missingRequired.value = data.missingRequired || []
    missingOptional.value = data.missingOptional || []
    rows.value = data.rows || []
    imageTotal.value = Number(data.total || 0)
    imagePage.value = Number(data.pageNum || page)
    imageReady.value = true
    void loadDocTypes()
    if (!rows.value.some((row) => row.attachmentId === current.value?.attachmentId))
      current.value = rows.value[0] || null
  } catch (error) {
    rows.value = []
    missingRequired.value = []
    missingOptional.value = []
    imageTotal.value = 0
    current.value = null
    ElMessage.error(error instanceof Error ? error.message : '图片加载失败')
  } finally {
    imageLoading.value = false
  }
}

function search() {
  loadImages(1)
}

function reset() {
  typeFilter.value = ''
  sourceFilter.value = ''
  keyword.value = ''
  loadImages(1)
}

function changeImagePage(page: number) {
  loadImages(page)
}

function changePage(page: number) {
  pageNum.value = page
  loadProducts()
}

const INLINE_IMAGE_TYPES = new Set([
  'image/png',
  'image/jpeg',
  'image/gif',
  'image/webp',
  'image/bmp',
])
const INLINE_IMAGE_EXT = /\.(png|jpe?g|gif|webp|bmp)$/i

/** 与后端内联白名单一致：EMF 等浏览器不支持的格式不进入 <img>。 */
function canShowImage(row?: EngineeringImage | null) {
  if (!row?.image) return false
  const mime = (row.fileType || '').toLowerCase()
  if (mime) return INLINE_IMAGE_TYPES.has(mime)
  return INLINE_IMAGE_EXT.test(row.name || '')
}

function selectRow(row: EngineeringImage) {
  current.value = row
}

function url(row: EngineeringImage) {
  return attachmentApi.downloadUrl(row.attachmentId)
}
function thumbnailOf(row: EngineeringImage) {
  return thumbnailUrl(row.attachmentId, 320, row.width || undefined)
}
const previewSrc = computed(() => {
  if (!current.value) return ''
  if (previewFull.value) return url(current.value)
  return previewUrl(current.value.attachmentId, 2048, current.value.width || undefined)
})

function isWorkSpecRow(row: EngineeringImage) {
  return row.sourceType === 'work_spec'
}
/** 只有作业规范草稿清单里的行才能就地改类型；台账来源置灰。 */
function canEditRecordType(row: EngineeringImage) {
  return (
    canEditRecords.value &&
    isWorkSpecRow(row) &&
    row.print != null &&
    editableTypes.value.length > 0
  )
}
function canEditRecordPrint(row: EngineeringImage) {
  return canEditRecords.value && isWorkSpecRow(row) && row.print != null
}
/** 类型下拉字典：与维护弹窗同一读取口径，不影响只读/无权限时的标签展示。 */
async function loadDocTypes() {
  if (!canEditRecords.value || docTypeTree.value.length) return
  try {
    const res = await attachmentRefApi.documentTypes()
    docTypeTree.value = Array.isArray(res.data) ? res.data : []
  } catch {
    // 字典不可用时类型列退化为只读标签，打印列不受影响。
    docTypeTree.value = []
  }
}
function errorText(error: unknown, fallback: string) {
  return error instanceof Error && error.message ? error.message : fallback
}
async function changeDocumentType(row: EngineeringImage, value: string | null | undefined) {
  const code = (value || '').trim()
  if (!selected.value || !code || code === row.documentType || savingAttachmentId.value != null)
    return
  const rule = editableTypes.value.find((type) => type.code === code)
  // 与维护弹窗同一口径：同类型只允许一张（BLOCK/WARN）；跨页重复由定版校验兜底。
  const duplicate = rows.value.find(
    (item) => item.attachmentId !== row.attachmentId && item.documentType === code
  )
  if (duplicate && rule?.dupPolicy === 'BLOCK') {
    ElMessage.error(`已存在同类型图片「${duplicate.name}」，该类型只允许一张`)
    return
  }
  if (duplicate && rule?.dupPolicy === 'WARN') ElMessage.warning('已有同类型图片，请确认是否重复')
  savingAttachmentId.value = row.attachmentId
  try {
    const res = await engineeringImageApi.saveAttachmentMeta(selected.value.productId, {
      attachmentId: row.attachmentId,
      documentType: code,
    })
    ElMessage.success('资料类型已保存')
    await loadImages(imagePage.value)
    // 单项保存只回传工程图片页签检查项，外层局部替换；不跑全量 precheck（dev-20261212-006）。
    emit('checks', (res as any)?.data?.atlasChecks || [])
  } catch (error) {
    ElMessage.error(errorText(error, '资料类型保存失败'))
  } finally {
    savingAttachmentId.value = null
  }
}
async function changePrint(row: EngineeringImage, value: boolean) {
  if (!selected.value || savingAttachmentId.value != null) return
  savingAttachmentId.value = row.attachmentId
  try {
    const res = await engineeringImageApi.saveAttachmentMeta(selected.value.productId, {
      attachmentId: row.attachmentId,
      print: value,
    })
    ElMessage.success(value ? '已加入打印清单' : '已移出打印清单')
    await loadImages(imagePage.value)
    emit('checks', (res as any)?.data?.atlasChecks || [])
  } catch (error) {
    ElMessage.error(errorText(error, '打印标记保存失败'))
  } finally {
    savingAttachmentId.value = null
  }
}

function isPdf(row: EngineeringImage) {
  const type = (row.fileType || '').toLowerCase()
  return type.includes('pdf') || /\.pdf$/i.test(row.name || '')
}

function download(row: EngineeringImage) {
  window.open(url(row), '_blank')
}

function downloadOriginal(row: EngineeringImage) {
  if (row.originalAttachmentId)
    window.open(attachmentApi.downloadUrl(row.originalAttachmentId), '_blank')
}

function fitView() {
  previewFull.value = false
  viewMode.value = 'fit'
  scale.value = 1
  offsetX.value = 0
  offsetY.value = 0
  dragging.value = false
}

function actualSize() {
  previewFull.value = true
  viewMode.value = 'manual'
  scale.value = 1
  offsetX.value = 0
  offsetY.value = 0
}

function zoomBy(factor: number) {
  viewMode.value = 'manual'
  scale.value = Math.min(8, Math.max(0.1, scale.value * factor))
}

function onWheel(event: WheelEvent) {
  if (!canShowImage(current.value)) return
  viewMode.value = 'manual'
  scale.value = Math.min(8, Math.max(0.1, scale.value * (event.deltaY < 0 ? 1.1 : 1 / 1.1)))
}

function onPointerDown(event: PointerEvent) {
  if (viewMode.value !== 'manual' || !canShowImage(current.value)) return
  dragging.value = true
  dragOrigin = { x: event.clientX, y: event.clientY, ox: offsetX.value, oy: offsetY.value }
  ;(event.currentTarget as HTMLElement).setPointerCapture?.(event.pointerId)
}

function onPointerMove(event: PointerEvent) {
  if (!dragging.value) return
  offsetX.value = dragOrigin.ox + (event.clientX - dragOrigin.x)
  offsetY.value = dragOrigin.oy + (event.clientY - dragOrigin.y)
}

function onPointerUp() {
  dragging.value = false
}

function toggleFit() {
  if (viewMode.value === 'fit') actualSize()
  else fitView()
}

function openFull() {
  if (current.value) window.open(url(current.value), '_blank')
}

watch(
  () => current.value?.attachmentId,
  () => fitView()
)

function pixelText(row: EngineeringImage) {
  if (!row.image || !row.width || !row.height) return '—'
  return `${row.width}×${row.height}`
}

function formatSize(size?: number) {
  if (!size || size <= 0) return '—'
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

onMounted(() => {
  if (!fixedProductId.value) loadProducts()
  const id = fixedProductId.value || Number(route.query.productId)
  if (id) choose({ productId: id })
})
watch(fixedProductId, (id) => {
  if (id) choose({ productId: id })
})
watch(canEditRecords, (value) => {
  if (value) void loadDocTypes()
})

onBeforeUnmount(() => {
  disposed = true
  listGeneration++
  detailGeneration++
})
</script>

<style scoped>
.image-workspace {
  background: #f4f6fa;
  min-height: calc(100vh - 105px);
}
.workspace-heading {
  margin-bottom: 18px;
}
.workspace-heading h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  color: #2e3e54;
}
.workspace-heading p {
  margin: 6px 0 0;
  font-size: 12px;
  color: #8a97a9;
}
.workspace-layout {
  display: grid;
  grid-template-columns: 285px minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}
.product-panel,
.image-panel {
  background: #fff;
  border: 1px solid #e5eaf1;
  border-radius: 8px;
}
.product-panel {
  padding: 16px 14px;
}
.panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 0 4px 12px;
  font-size: 14px;
}
.product-list {
  margin: 12px 0;
  max-height: 520px;
  overflow: auto;
}
.product-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  padding: 8px 10px;
  margin-bottom: 4px;
  border: 1px solid transparent;
  border-radius: 6px;
  background: transparent;
  text-align: left;
  cursor: pointer;
}
.product-item:hover {
  background: #f5f8fc;
}
.product-item.active {
  border-color: #409eff;
  background: #ecf5ff;
}
.product-item span {
  font-size: 13px;
  color: #2e3e54;
}
.product-item small {
  font-size: 11px;
  color: #8a97a9;
}
.product-item .machine-model {
  color: #67c23a;
}
.image-panel {
  padding: 18px;
  min-height: 640px;
}
.product-summary {
  margin-bottom: 12px;
}
.image-check {
  margin-bottom: 8px;
}
.summary-title {
  display: flex;
  align-items: center;
  gap: 8px;
}
.summary-title h3 {
  margin: 0;
  font-size: 16px;
}
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.image-body {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 520px;
  gap: 14px;
  margin-bottom: 0;
}
.preview-pane,
.list-pane {
  border: 1px solid #e5eaf1;
  border-radius: 8px;
  padding: 12px;
  min-height: 380px;
}
.preview-head {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 10px;
}
.preview-head span {
  font-size: 12px;
  color: #8a97a9;
}
.preview-box {
  height: 300px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #fafbfd;
  border-radius: 6px;
  overflow: hidden;
}
.preview-box :deep(.el-image) {
  max-width: 100%;
  max-height: 100%;
}
.preview-box iframe {
  width: 100%;
  height: 100%;
  border: 0;
}
.no-preview {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  color: #8a97a9;
  font-size: 13px;
}
.preview-meta {
  display: flex;
  gap: 16px;
  margin-top: 8px;
  font-size: 12px;
  color: #8a97a9;
}

/* 1600 宽布局覆盖 */
.image-workspace {
  height: calc(100vh - 110px);
  min-height: 640px;
  display: flex;
  flex-direction: column;
}
.image-workspace.embedded {
  height: 880px;
  min-height: 0;
  padding: 0;
}
.embedded .workspace-layout {
  grid-template-columns: minmax(0, 1fr);
}
.workspace-layout {
  flex: 1;
  min-height: 0;
  grid-template-columns: 240px minmax(0, 1fr);
  align-items: stretch;
}
.product-panel {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.product-list {
  flex: 1;
  min-height: 0;
  max-height: none;
}
.image-panel {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 14px 16px;
}
.image-body {
  flex: 1;
  min-height: 0;
  grid-template-columns: minmax(0, 1fr) 800px;
  grid-template-rows: minmax(0, 1fr);
  gap: 12px;
  margin-bottom: 0;
}
.preview-pane,
.list-pane {
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 10px;
}
.preview-canvas {
  position: relative;
  flex: 1;
  min-height: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background: rgb(234, 237, 241);
  border-radius: 6px;
  touch-action: none;
}
.preview-img.fit {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
  user-select: none;
}
.preview-img.manual {
  max-width: none;
  max-height: none;
  transform-origin: center center;
  will-change: transform;
  user-select: none;
  cursor: grab;
}
.preview-canvas iframe {
  width: 100%;
  height: 100%;
  border: 0;
  background: #fff;
}
.preview-toolbar {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
  flex-wrap: wrap;
}
.zoom-text {
  margin-left: 4px;
  font-size: 12px;
  color: #8a97a9;
}
@media (max-width: 1280px) {
  .workspace-layout {
    grid-template-columns: 200px minmax(0, 1fr);
  }
  .image-body {
    grid-template-columns: minmax(0, 1fr) 420px;
  }
}
@media (max-width: 960px) {
  .workspace-layout {
    grid-template-columns: 1fr;
  }
  .product-panel {
    max-height: 260px;
  }
  .image-body {
    grid-template-columns: 1fr;
  }
  .preview-canvas {
    min-height: 260px;
  }
  .list-pane {
    max-height: 380px;
  }
}
.list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 13px;
  color: #5b6b7f;
}
.list-table {
  flex: 1;
  min-height: 0;
}
.list-table :deep(.el-table) {
  height: 100%;
}
.list-pagination {
  margin-top: 8px;
  justify-content: center;
}
.row-thumb {
  display: block;
  width: 40px;
  height: 40px;
  margin: 0 auto;
  border-radius: 4px;
  object-fit: cover;
  background: #f5f7fa;
}
.row-thumb-empty {
  color: #a8b3c2;
}
.name-main {
  overflow: hidden;
  color: #2e3e54;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.print-state {
  color: #2e3e54;
  font-size: 12px;
}
.print-state.muted {
  color: #a8b3c2;
}
.image-table :deep(.engineering-image-type-select) {
  width: 100%;
}
.name-sub {
  overflow: hidden;
  color: #8a97a9;
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
