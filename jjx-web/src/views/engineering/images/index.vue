<template>
  <div class="app-container image-workspace">
    <div class="workspace-heading">
      <div>
        <h2>工程图片</h2>
        <p>按产品统一查看菲林图、样式图、刀模设计图与作业规范附件</p>
      </div>
    </div>

    <div class="workspace-layout">
      <aside class="product-panel">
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
              <el-button size="small" type="primary" @click="libraryVisible = true"
                >批量上传 / 维护</el-button
              >
              <el-button v-hasPermi="['engineering:drawing:edit']" size="small" @click="openUpload"
                >上传工程图片</el-button
              >
            </div>
          </div>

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
                    v-if="current.image"
                    :key="current.attachmentId"
                    :src="url(current)"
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
                <div v-if="current.image" class="preview-toolbar">
                  <el-button size="small" @click="fitView">适应窗口</el-button>
                  <el-button size="small" @click="actualSize">1:1</el-button>
                  <el-button size="small" @click="zoomBy(1.2)">＋</el-button>
                  <el-button size="small" @click="zoomBy(1 / 1.2)">－</el-button>
                  <el-button size="small" @click="openFull">全屏</el-button>
                  <span class="zoom-text">{{ Math.round(scale * 100) }}%</span>
                </div>
                <div class="preview-meta">
                  <span>大小：{{ formatSize(current.fileSize) }}</span>
                  <span v-if="current.image">像素：{{ pixelText(current) }}</span>
                  <span>创建：{{ current.createdAt || '—' }}</span>
                </div>
              </template>
              <el-empty v-else description="选择右侧图片查看" :image-size="80" />
            </section>

            <section class="thumb-pane">
              <div class="thumb-head">
                <strong>图片筛选结果</strong>
                <span>共 {{ imageTotal }} 张</span>
              </div>
              <div class="thumb-grid">
                <button
                  v-for="row in rows"
                  :key="row.attachmentId"
                  class="thumb"
                  :class="{ active: current?.attachmentId === row.attachmentId }"
                  @click="current = row"
                >
                  <img v-if="row.image" :src="url(row)" :alt="row.name" loading="lazy" />
                  <el-icon v-else :size="28"><Document /></el-icon>
                  <span class="thumb-name">{{ row.name }}</span>
                </button>
                <el-empty v-if="!rows.length" description="暂无图片" :image-size="60" />
              </div>
              <el-pagination
                small
                layout="prev, pager, next"
                :pager-count="5"
                :total="imageTotal"
                :page-size="imageSize"
                :current-page="imagePage"
                @current-change="changeImagePage"
              />
            </section>
          </div>

          <div class="table-head">
            <span>图片记录（{{ imageTotal }}）</span>
            <el-button link type="primary" @click="tableVisible = !tableVisible">{{
              tableVisible ? '收起列表' : '展开列表'
            }}</el-button>
          </div>
          <el-table
            v-show="tableVisible"
            :data="rows"
            border
            size="small"
            height="220"
            class="image-table"
          >
            <el-table-column prop="name" label="图片名称" min-width="220" show-overflow-tooltip />
            <el-table-column label="图片类型" width="150">
              <template #default="{ row }">
                <el-tag size="small" type="info">{{ row.documentTypeLabel }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="assocNo" label="关联号" width="150" />
            <el-table-column prop="sourceLabel" label="来源" width="110" />
            <el-table-column label="文件大小" width="110">
              <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
            </el-table-column>
            <el-table-column label="宽×高" width="110">
              <template #default="{ row }">{{ pixelText(row) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="200" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="current = row">预览</el-button>
                <el-button link type="primary" @click="download(row)">下载</el-button>
                <el-button
                  v-if="canEditType(row)"
                  v-hasPermi="['engineering:drawing:edit']"
                  link
                  type="primary"
                  @click="openType(row)"
                  >改类型</el-button
                >
              </template>
            </el-table-column>
          </el-table>
        </template>
        <el-empty v-else description="从左侧选择产品" :image-size="100" />
      </main>
    </div>

    <el-dialog
      v-model="libraryVisible"
      title="工程图纸维护"
      width="92%"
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
        @updated="loadImages(1)"
      />
    </el-dialog>

    <el-dialog v-model="typeVisible" title="修改资料类型" width="420px" append-to-body>
      <el-select v-model="typeValue" clearable placeholder="请选择资料类型" style="width: 100%">
        <el-option
          v-for="type in visibleTypes"
          :key="type.value"
          :label="type.label"
          :value="type.value"
        />
      </el-select>
      <template #footer>
        <el-button @click="typeVisible = false">取消</el-button>
        <el-button type="primary" :loading="typeSaving" @click="submitType">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="uploadVisible"
      title="上传工程图片"
      width="680px"
      append-to-body
      @closed="clearUploadFiles"
    >
      <el-upload
        multiple
        :auto-upload="false"
        :show-file-list="false"
        accept=".pdf,.jpg,.jpeg,.png,.gif,.webp,.bmp,.svg,.dwg,.dxf,.step,.stp,.ai,.psd,.cdr,.zip,.doc,.docx,.xls,.xlsx"
        :on-change="onUploadFile"
      >
        <el-button type="primary">选择文件</el-button>
        <span class="upload-tip">可多选；上传后按文件名预填类型，识别不出留空由人工选择</span>
      </el-upload>
      <el-table :data="uploadFiles" size="small" border style="margin-top: 10px">
        <el-table-column label="预览" width="72" align="center">
          <template #default="{ row }">
            <el-image
              v-if="fileIsImage(row.name)"
              :src="row.preview"
              fit="cover"
              style="width: 40px; height: 40px; border-radius: 4px"
              :preview-src-list="[row.preview]"
              preview-teleported
            />
            <span v-else-if="fileIsPdf(row.name)" class="thumb-pdf">PDF</span>
            <el-icon v-else :size="20"><Document /></el-icon>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="文件" min-width="220" show-overflow-tooltip />
        <el-table-column label="资料类型" width="220">
          <template #default="{ row }">
            <el-select
              v-model="row.type"
              clearable
              placeholder="待归类"
              size="small"
              style="width: 100%"
            >
              <el-option
                v-for="type in visibleTypes"
                :key="type.value"
                :label="type.label"
                :value="type.value"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80">
          <template #default="{ $index }">
            <el-button link type="danger" @click="removeUpload($index)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="uploadSaving"
          :disabled="!uploadFiles.length"
          @click="submitUpload"
          >上传并加入草稿</el-button
        >
      </template>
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
import { attachmentRefApi } from '@/api/system/attachmentRef'
import { classifyEngineeringFile } from '@/utils/engineeringImageType'
import { engineeringImageApi, type EngineeringImage } from '@/api/engineering/images'

defineOptions({ name: 'EngineeringImages' })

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
const types = ref<{ value: string; label: string; hidden?: boolean }[]>([])
const visibleTypes = computed(() => types.value.filter((type) => !type.hidden))
const typeFilter = ref('')
const sourceFilter = ref('')
const keyword = ref('')
const imageLoading = ref(false)
const imageTotal = ref(0)
const imagePage = ref(1)
const imageSize = 12
const current = ref<EngineeringImage | null>(null)
const tableVisible = ref(true)
const viewMode = ref<'fit' | 'manual'>('fit')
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
const typeVisible = ref(false)
const typeSaving = ref(false)
const typeTarget = ref<EngineeringImage | null>(null)
const typeValue = ref('')
const uploadVisible = ref(false)
const uploadSaving = ref(false)
const uploadFiles = ref<{ file: File; name: string; type: string; preview: string }[]>([])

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
    rows.value = data.rows || []
    imageTotal.value = Number(data.total || 0)
    imagePage.value = Number(data.pageNum || page)
    if (!rows.value.some((row) => row.attachmentId === current.value?.attachmentId))
      current.value = rows.value[0] || null
  } catch (error) {
    rows.value = []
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

function url(row: EngineeringImage) {
  return attachmentApi.downloadUrl(row.attachmentId)
}

function isPdf(row: EngineeringImage) {
  const type = (row.fileType || '').toLowerCase()
  return type.includes('pdf') || /\.pdf$/i.test(row.name || '')
}

function download(row: EngineeringImage) {
  window.open(url(row), '_blank')
}

function canEditType(row: EngineeringImage) {
  return row.sourceType === 'work_spec' || row.sourceType === 'product'
}

function openType(row: EngineeringImage) {
  typeTarget.value = row
  typeValue.value = row.documentType || ''
  typeVisible.value = true
}

async function submitType() {
  if (!selected.value || !typeTarget.value) return
  typeSaving.value = true
  try {
    await engineeringImageApi.updateType(
      selected.value.productId,
      typeTarget.value.attachmentId,
      typeValue.value || ''
    )
    ElMessage.success('资料类型已更新')
    typeVisible.value = false
    await loadImages(imagePage.value)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '修改失败')
  } finally {
    typeSaving.value = false
  }
}

function fileIsImage(name: string) {
  return /\.(png|jpe?g|gif|webp|bmp|svg)$/i.test(name || '')
}

function fileIsPdf(name: string) {
  return /\.pdf$/i.test(name || '')
}

function clearUploadFiles() {
  for (const item of uploadFiles.value) {
    if (item.preview) URL.revokeObjectURL(item.preview)
  }
  uploadFiles.value = []
}

function openUpload() {
  clearUploadFiles()
  uploadVisible.value = true
}

function onUploadFile(file: any) {
  const raw = file?.raw as File | undefined
  if (!raw) return
  const options = visibleTypes.value.map((type) => ({ code: type.value, name: type.label }))
  uploadFiles.value.push({
    file: raw,
    name: raw.name,
    type: classifyEngineeringFile(raw.name, options),
    preview: fileIsImage(raw.name) ? URL.createObjectURL(raw) : '',
  })
}

function removeUpload(index: number) {
  const [removed] = uploadFiles.value.splice(index, 1)
  if (removed?.preview) URL.revokeObjectURL(removed.preview)
}

function uploadRequestKey() {
  return `img-${Date.now()}-${Math.random().toString(36).slice(2, 12)}-${Math.random().toString(36).slice(2, 12)}`
}

async function submitUpload() {
  if (!selected.value || !uploadFiles.value.length) return
  uploadSaving.value = true
  try {
    const items: { attachmentId: number; documentType: string }[] = []
    for (const item of uploadFiles.value) {
      const res: any = await attachmentRefApi.tempUpload(item.file, uploadRequestKey())
      const id = Number(res?.data)
      if (!id) throw new Error(`上传失败：${item.name}`)
      items.push({ attachmentId: id, documentType: item.type || '' })
    }
    await engineeringImageApi.append(selected.value.productId, items)
    ElMessage.success(`已上传 ${items.length} 个文件`)
    uploadVisible.value = false
    clearUploadFiles()
    await loadImages(1)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '上传失败')
  } finally {
    uploadSaving.value = false
  }
}

function fitView() {
  viewMode.value = 'fit'
  scale.value = 1
  offsetX.value = 0
  offsetY.value = 0
  dragging.value = false
}

function actualSize() {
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
  if (!current.value?.image) return
  viewMode.value = 'manual'
  scale.value = Math.min(8, Math.max(0.1, scale.value * (event.deltaY < 0 ? 1.1 : 1 / 1.1)))
}

function onPointerDown(event: PointerEvent) {
  if (viewMode.value !== 'manual' || !current.value?.image) return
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
  loadProducts()
  const id = Number(route.query.productId)
  if (id) choose({ productId: id })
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
  grid-template-columns: minmax(0, 1fr) 380px;
  gap: 14px;
  margin-bottom: 14px;
}
.preview-pane,
.thumb-pane {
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
.thumb-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 13px;
  color: #8a97a9;
}
.thumb-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  max-height: 330px;
  overflow: auto;
}
.thumb {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 6px;
  border: 1px solid #e5eaf1;
  border-radius: 6px;
  background: #fff;
  cursor: pointer;
}
.thumb:hover,
.thumb.active {
  border-color: #409eff;
}
.thumb img {
  width: 100%;
  height: 72px;
  object-fit: cover;
  border-radius: 4px;
  background: #f5f7fa;
}
.thumb-name {
  width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 11px;
  color: #5b6b7f;
}
.image-table {
  margin-top: 4px;
}

/* 1600 宽布局覆盖 */
.image-workspace {
  height: calc(100vh - 110px);
  min-height: 640px;
  display: flex;
  flex-direction: column;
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
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 12px;
  margin-bottom: 10px;
}
.preview-pane,
.thumb-pane {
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
.thumb-grid {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  flex: 1;
  min-height: 0;
  max-height: none;
  overflow: auto;
}
.thumb img {
  height: 92px;
}
.table-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 4px 0 6px;
  font-size: 13px;
  color: #5b6b7f;
}
@media (max-width: 1280px) {
  .workspace-layout {
    grid-template-columns: 200px minmax(0, 1fr);
  }
  .image-body {
    grid-template-columns: minmax(0, 1fr) 260px;
  }
  .thumb-grid {
    grid-template-columns: 1fr;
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
  .thumb-pane {
    max-height: 260px;
  }
}
.thumb-pdf {
  display: inline-block;
  padding: 2px 4px;
  border: 1px solid #f56c6c;
  border-radius: 3px;
  color: #f56c6c;
  font-size: 11px;
  font-weight: 600;
}
</style>
