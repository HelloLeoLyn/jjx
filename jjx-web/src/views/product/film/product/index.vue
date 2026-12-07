<template>
  <div class="app-container film-product-page">
    <!-- 页面头：面包屑 / 标题 / 说明 / 原型标记 -->
    <el-card shadow="never" class="head-card">
      <div class="head-row">
        <div class="head-main">
          <el-breadcrumb separator="/">
            <el-breadcrumb-item>工程管理</el-breadcrumb-item>
            <el-breadcrumb-item>产品菲林</el-breadcrumb-item>
          </el-breadcrumb>
          <h2 class="page-title">产品菲林</h2>
          <p class="page-desc">
            一个产品一张菲林；样式明细里一色一样式、一色一版，实体片与网版按样式挂接。当前为前端原型，数据口径以后端改造为准。
          </p>
        </div>
        <el-tag type="warning" effect="plain" class="proto-tag">原型 · 演示数据</el-tag>
      </div>
    </el-card>

    <!-- 产品选择：远程搜索产品编码 / 名称 -->
    <el-card shadow="never" class="selector-card">
      <div class="selector-line">
        <span class="selector-label">选择产品</span>
        <el-select
          v-model="selectedProductId"
          filterable
          remote
          clearable
          :remote-method="searchProducts"
          :loading="productLoading"
          placeholder="输入产品编码 / 名称搜索"
          style="width: 420px"
          @change="onProductChange"
        >
          <el-option
            v-for="product in productOptions"
            :key="product.productId"
            :label="`${product.productCode} ${product.productName}`"
            :value="Number(product.productId)"
          >
            <span class="option-code">{{ product.productCode }}</span>
            <span class="option-name">{{ product.productName }}</span>
          </el-option>
        </el-select>
        <span v-if="selectedProduct" class="muted">
          当前产品：{{ selectedProduct.productCode }} {{ selectedProduct.productName }}
        </span>
        <span v-else class="muted">按产品编码或名称远程搜索</span>
      </div>
    </el-card>

    <template v-if="selectedProductId">
      <!-- 菲林头卡：产品身份 + 菲林状态 + 当前生效版本摘要 -->
      <el-card v-loading="masterLoading" shadow="never" class="master-card">
        <div class="master-head">
          <div class="master-identity">
            <div class="product-title">
              <strong>{{ selectedProduct?.productCode || '—' }}</strong>
              <span>{{ selectedProduct?.productName || '未命名产品' }}</span>
            </div>
            <div class="product-meta">
              <span>机种：{{ selectedProduct?.machineModel || '—' }}</span>
              <span class="meta-divider">|</span>
              <span class="meta-status">
                菲林状态：
                <el-tag size="small" :type="hasMaster ? 'success' : 'info'">{{ hasMaster ? '已建立' : '未建立' }}</el-tag>
              </span>
            </div>
          </div>
          <div class="master-actions">
            <el-button
              v-if="!hasMaster"
              v-hasPermi="['engineering:film:edit']"
              type="primary"
              :loading="creatingMaster"
              @click="createMaster"
            >
              建立菲林
            </el-button>
            <el-tooltip content="变更单待后端一起做" placement="top">
              <span class="action-wrap">
                <el-button v-hasPermi="['engineering:film:edit']" disabled>发起变更</el-button>
              </span>
            </el-tooltip>
          </div>
        </div>

        <el-descriptions :column="3" border size="small" class="version-summary">
          <el-descriptions-item label="当前生效版本">
            <el-tag v-if="publishedVersion" size="small" :type="publishedTagType">
              V{{ publishedVersion.versionNo }} · {{ versionStatusEnum.getLabel(publishedVersion.status) }}
            </el-tag>
            <span v-else class="muted">未发布</span>
          </el-descriptions-item>
          <el-descriptions-item label="样式数">
            {{ publishedStyleCount === null ? '—' : publishedStyleCount }}
          </el-descriptions-item>
          <el-descriptions-item label="发布人 / 时间">
            <template v-if="publishedVersion">
              {{ publishedVersion.publishedBy || '—' }} / {{ formatTime(publishedVersion.publishedTime) }}
            </template>
            <span v-else class="muted">—</span>
          </el-descriptions-item>
        </el-descriptions>
        <p class="proto-note">
          原型：菲林状态与生效版本来自现有版本接口；按样式生效、变更单待后端模型调整后再接入。
        </p>
      </el-card>

      <!-- 样式明细：核心表 -->
      <el-card shadow="never" class="styles-card">
        <template #header>
          <div class="card-head">
            <span>样式明细</span>
            <span class="muted">一色一样式 · 共 {{ styles.length }} 个样式</span>
          </div>
        </template>
        <div v-loading="stylesLoading" class="styles-body">
          <el-table
            v-if="styles.length"
            :data="pagedStyles"
            border
            stripe
            size="small"
            row-key="styleId"
            class="styles-table"
            @row-click="openStyleDrawer"
          >
            <el-table-column label="序号" width="60" align="center">
              <template #default="{ $index }">
                {{ (stylePage - 1) * STYLE_PAGE_SIZE + $index + 1 }}
              </template>
            </el-table-column>
            <el-table-column label="图片" width="76" align="center">
              <template #default="{ row }">
                <el-image
                  v-if="imageUrl(row)"
                  :src="imageUrl(row)"
                  :preview-src-list="[imageUrl(row)]"
                  preview-teleported
                  fit="cover"
                  class="style-thumb"
                />
                <span v-else class="muted">无</span>
              </template>
            </el-table-column>
            <el-table-column prop="styleNo" label="样式号" width="140" show-overflow-tooltip />
            <el-table-column prop="name" label="名称" min-width="140" show-overflow-tooltip>
              <template #default="{ row }">{{ row.name || '—' }}</template>
            </el-table-column>
            <el-table-column prop="colorNo" label="色号" width="100">
              <template #default="{ row }">{{ row.colorNo || '—' }}</template>
            </el-table-column>
            <el-table-column prop="printSide" label="印法" width="90">
              <template #default="{ row }">{{ row.printSide || '—' }}</template>
            </el-table-column>
            <el-table-column prop="finish" label="表面效果" width="110" show-overflow-tooltip>
              <template #default="{ row }">{{ row.finish || '—' }}</template>
            </el-table-column>
            <el-table-column prop="mesh" label="目数" width="80" align="center">
              <template #default="{ row }">{{ row.mesh || '—' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="styleStatusEnum.getTagProps(row.status).type">
                  {{ styleStatusEnum.getLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生效版本" width="100" align="center">
              <template #default="{ row }">
                <el-tooltip content="原型：当前按整版版本占位，改完后按样式生效" placement="top">
                  <span class="proto-value">{{ publishedVersion ? `V${publishedVersion.versionNo}` : '—' }}</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column width="150" align="center">
              <template #header>
                <span>实体片（可用/在用）</span>
                <el-tag size="small" type="info" class="col-proto">原型</el-tag>
              </template>
              <template #default>
                <el-tooltip content="原型：暂无按样式的实体片统计" placement="top">
                  <span class="proto-value">—</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column width="130" align="center">
              <template #header>
                <span>网版（可用）</span>
                <el-tag size="small" type="info" class="col-proto">原型</el-tag>
              </template>
              <template #default>
                <el-tooltip content="原型：暂无按样式的网版统计" placement="top">
                  <span class="proto-value">—</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="270" fixed="right" align="center">
              <template #default="{ row }">
                <el-button
                  v-hasPermi="['engineering:film:view']"
                  link
                  type="primary"
                  size="small"
                  @click.stop="openStyleDrawer(row)"
                >
                  版本历史
                </el-button>
                <el-tooltip content="改色向导随后端一起接" placement="top">
                  <span class="action-wrap">
                    <el-button v-hasPermi="['engineering:film:edit']" link type="primary" size="small" disabled @click.stop>
                      改色
                    </el-button>
                  </span>
                </el-tooltip>
                <el-button
                  v-hasPermi="['engineering:film:view']"
                  link
                  type="primary"
                  size="small"
                  @click.stop="openStyleDrawer(row)"
                >
                  查看片/版
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <el-empty v-else-if="!stylesLoading" description="该产品还没有菲林样式，先去建立样式">
            <el-button type="primary" @click="goCreateStyle">去建立样式</el-button>
          </el-empty>
        </div>
        <el-pagination
          v-if="styles.length > STYLE_PAGE_SIZE"
          v-model:current-page="stylePage"
          :page-size="STYLE_PAGE_SIZE"
          :total="styles.length"
          layout="total, prev, pager, next"
          class="styles-pager"
        />
      </el-card>
    </template>

    <el-card v-else shadow="never" class="placeholder-card">
      <el-empty description="先在上方选择一个产品，再查看该产品的菲林与样式明细" :image-size="90" />
    </el-card>

    <!-- 样式抽屉：版本历史 / 实体片 / 网版（原型占位） -->
    <el-drawer v-model="drawerVisible" :title="drawerTitle" size="min(760px, 96vw)" append-to-body destroy-on-close>
      <div v-if="drawerStyle" class="style-drawer">
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          title="原型数据，未接按样式生效"
          description="版本、实体片、网版目前都按产品整版呈现，暂未拆分到单个样式；后端完成按样式模型后替换。"
        />
        <el-descriptions :column="2" border size="small" class="drawer-desc">
          <el-descriptions-item label="样式号">{{ drawerStyle.styleNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="名称">{{ drawerStyle.name || '—' }}</el-descriptions-item>
          <el-descriptions-item label="色号">{{ drawerStyle.colorNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="印法">{{ drawerStyle.printSide || '—' }}</el-descriptions-item>
          <el-descriptions-item label="表面效果">{{ drawerStyle.finish || '—' }}</el-descriptions-item>
          <el-descriptions-item label="目数">{{ drawerStyle.mesh || '—' }}</el-descriptions-item>
        </el-descriptions>

        <h4>版本历史</h4>
        <p class="muted drawer-hint">原型：版本仍按产品整版记录，这里用现有版本列表占位，未拆分到单个样式。</p>
        <el-timeline v-if="timelineVersions.length" class="version-timeline">
          <el-timeline-item
            v-for="version in timelineVersions"
            :key="version.versionId"
            :timestamp="formatTime(version.publishedTime || version.createTime)"
            placement="top"
            :type="timelineType(version.status)"
          >
            <div class="timeline-row">
              <strong>V{{ version.versionNo }}</strong>
              <el-tag size="small" :type="versionStatusEnum.getTagProps(version.status).type">
                {{ versionStatusEnum.getLabel(version.status) }}
              </el-tag>
              <span class="muted">
                {{
                  version.status === versionStatusEnum.PUBLISHED.value
                    ? `${version.publishedBy || '—'} 发布`
                    : `${version.createBy || '—'} 创建`
                }}
              </span>
            </div>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else description="暂无版本记录" :image-size="60" />

        <h4>实体片列表</h4>
        <el-table :data="[]" size="small" border>
          <el-table-column prop="copyNo" label="片号" width="150" />
          <el-table-column prop="status" label="状态" width="110" />
          <el-table-column prop="location" label="存放位置" />
          <template #empty><span class="muted">原型：按样式的实体片列表待后端</span></template>
        </el-table>

        <h4>网版列表</h4>
        <el-table :data="[]" size="small" border>
          <el-table-column prop="plateNo" label="网版号" width="150" />
          <el-table-column prop="status" label="状态" width="110" />
          <el-table-column prop="position" label="位置" />
          <template #empty><span class="muted">原型：按样式的网版列表待后端</span></template>
        </el-table>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
/**
 * 产品菲林前端原型（任务码 dev-20261207-014）。
 * 新口径：产品 → 菲林（一产品一张）→ 样式明细（一色一样式、一色一版）→ 实体片/网版按样式。
 * 本页只读真实数据（产品搜索、样式链、菲林版本）；按样式生效、实体片/网版统计、变更单尚未有后端，
 * 一律显示占位并标注「原型」，不 mock 写入、不新增接口。
 */
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { searchProduct } from '@/api/product'
import { filmModelApi, filmVersionApi } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'
import { parseTime } from '@/utils/format'
import { FilmVersionStatusEnum, StyleStatusEnum } from '@/enums/product/film'

defineOptions({ name: 'FilmProduct' })

const router = useRouter()
const versionStatusEnum = FilmVersionStatusEnum
const styleStatusEnum = StyleStatusEnum

const STYLE_PAGE_SIZE = 20
const STYLE_FETCH_SIZE = 200
const VERSION_FETCH_SIZE = 50

interface ProductLite {
  productId: number
  productCode?: string
  productName?: string
  machineModel?: string
}

const productOptions = ref<ProductLite[]>([])
const productLoading = ref(false)
const selectedProductId = ref<number | null>(null)
const selectedProduct = ref<ProductLite | null>(null)
let productSearchSeq = 0

const master = ref<any>(null)
const masterLoading = ref(false)
const creatingMaster = ref(false)
const versionRows = ref<any[]>([])
const publishedStyleCount = ref<number | null>(null)

const styles = ref<any[]>([])
const stylesLoading = ref(false)
const stylePage = ref(1)
const imageById = ref<Record<number, number | null>>({})

const drawerVisible = ref(false)
const drawerStyle = ref<any>(null)

const hasMaster = computed(() => Boolean(master.value))
const publishedVersion = computed(
  () => versionRows.value.find((row) => row.status === versionStatusEnum.PUBLISHED.value) || null,
)
const publishedTagType = computed(() => versionStatusEnum.getTagProps(versionStatusEnum.PUBLISHED.value).type)
const timelineVersions = computed(() => versionRows.value)
const pagedStyles = computed(() =>
  styles.value.slice((stylePage.value - 1) * STYLE_PAGE_SIZE, stylePage.value * STYLE_PAGE_SIZE),
)
const drawerTitle = computed(() =>
  drawerStyle.value ? `版本历史 · ${drawerStyle.value.styleNo || drawerStyle.value.name || ''}` : '版本历史',
)

function bizCode(value: any) {
  return Number(value?.bizCode ?? 0)
}

function formatTime(value?: string) {
  return value ? parseTime(value) : '—'
}

function timelineType(status: string) {
  return versionStatusEnum.getTagProps(status).type
}

function imageUrl(row: any) {
  const fileId = imageById.value[Number(row.styleId)]
  return fileId ? attachmentApi.downloadUrl(Number(fileId)) : ''
}

/** 产品远程搜索：只调用现有 searchProduct，不新造产品接口。 */
async function searchProducts(query: string) {
  const keyword = (query || '').trim()
  if (!keyword) {
    productOptions.value = []
    return
  }
  const seq = ++productSearchSeq
  productLoading.value = true
  try {
    const result: any = await searchProduct(keyword, undefined, 'active')
    if (seq !== productSearchSeq) return
    productOptions.value = (((result?.data ?? []) as any[]) || [])
      .map((row) => ({
        productId: Number(row.productId),
        productCode: row.productCode,
        productName: row.productName,
        machineModel: row.machineModel,
      }))
      .filter((row) => row.productId > 0)
  } catch (error: any) {
    if (seq !== productSearchSeq) return
    productOptions.value = []
    ElMessage.error(error?.message || '产品搜索失败')
  } finally {
    if (seq === productSearchSeq) productLoading.value = false
  }
}

function resetProductState() {
  master.value = null
  versionRows.value = []
  publishedStyleCount.value = null
  styles.value = []
  stylePage.value = 1
  imageById.value = {}
  drawerStyle.value = null
  drawerVisible.value = false
}

async function onProductChange(value: number | string | null | undefined) {
  const productId = Number(value) || 0
  selectedProductId.value = productId > 0 ? productId : null
  selectedProduct.value =
    productId > 0 ? productOptions.value.find((item) => item.productId === productId) || null : null
  resetProductState()
  if (!productId) return
  await Promise.all([loadVersions(), loadStyles()])
}

/** 菲林主档 + 版本：主档不存在时后端 404，头卡退化为「未建立」。 */
async function loadVersions() {
  if (!selectedProductId.value) return
  masterLoading.value = true
  publishedStyleCount.value = null
  try {
    const result: any = await filmVersionApi.versions(Number(selectedProductId.value), {
      pageNum: 1,
      pageSize: VERSION_FETCH_SIZE,
    })
    const data = result?.data || {}
    master.value = data.master || null
    versionRows.value = (data.records || []) as any[]
    const published = publishedVersion.value
    if (published) await loadPublishedStyleCount(published)
  } catch (error: any) {
    if (bizCode(error) === 404) {
      master.value = null
      versionRows.value = []
    } else {
      ElMessage.error(error?.message || '菲林版本加载失败')
    }
  } finally {
    masterLoading.value = false
  }
}

/** 版本列表不带样式数，按已发布版本详情快照补；失败退化为「—」，不阻塞页面。 */
async function loadPublishedStyleCount(version: any) {
  if (!selectedProductId.value) return
  try {
    const result: any = await filmVersionApi.detail(Number(selectedProductId.value), Number(version.versionId))
    publishedStyleCount.value = ((result?.data?.content?.styles || []) as any[]).length
  } catch {
    publishedStyleCount.value = null
  }
}

/**
 * 样式明细：用现有 styleChains 按 productId 取数（一色一样式）。
 * 该接口按网版/档案展开行，这里按 styleId 去重，保证一行一个样式。
 */
async function loadStyles() {
  if (!selectedProductId.value) return
  stylesLoading.value = true
  try {
    const result: any = await filmModelApi.styleChains({
      productId: Number(selectedProductId.value),
      pageNum: 1,
      pageSize: STYLE_FETCH_SIZE,
    })
    const rows = ((result?.data?.records || []) as any[]) || []
    const unique = new Map<number, any>()
    for (const row of rows) {
      const styleId = Number(row.styleId)
      if (!styleId || unique.has(styleId)) continue
      unique.set(styleId, { ...row })
    }
    styles.value = [...unique.values()]
    stylePage.value = 1
  } catch (error: any) {
    styles.value = []
    ElMessage.error(error?.message || '样式明细加载失败')
  } finally {
    stylesLoading.value = false
  }
}

async function createMaster() {
  if (creatingMaster.value || !selectedProductId.value) return
  creatingMaster.value = true
  try {
    await filmVersionApi.createMaster(Number(selectedProductId.value))
    ElMessage.success('菲林已建立')
    await loadVersions()
  } catch (error: any) {
    ElMessage.error(error?.message || '菲林建立失败')
  } finally {
    creatingMaster.value = false
  }
}

function openStyleDrawer(row: any) {
  drawerStyle.value = row
  drawerVisible.value = true
}

function goCreateStyle() {
  void router.push('/engineering/film-model-styles')
}

/** 缩略图按当前页懒加载样式详情；失败显示「无」，不阻塞明细表。 */
async function loadVisibleImages(rows: any[]) {
  const pending = rows.filter((row) => imageById.value[Number(row.styleId)] === undefined)
  if (!pending.length) return
  await Promise.all(
    pending.map(async (row) => {
      const styleId = Number(row.styleId)
      try {
        const result: any = await filmModelApi.styleDetail(styleId)
        imageById.value = { ...imageById.value, [styleId]: Number(result?.data?.imageFileId) || null }
      } catch {
        imageById.value = { ...imageById.value, [styleId]: null }
      }
    }),
  )
}

watch(pagedStyles, (rows) => { void loadVisibleImages(rows) }, { immediate: true })
</script>

<style scoped>
.film-product-page {
  padding-bottom: 24px;
}
.head-card {
  margin-bottom: 16px;
}
.head-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.head-main {
  min-width: 0;
}
.page-title {
  margin: 10px 0 6px;
  font-size: 20px;
  font-weight: 600;
  color: #303133;
}
.page-desc {
  margin: 0;
  color: #909399;
  font-size: 13px;
  line-height: 20px;
}
.proto-tag {
  flex: none;
}
.selector-card {
  margin-bottom: 16px;
}
.selector-line {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.selector-label {
  font-weight: 500;
  color: #606266;
}
.option-code {
  margin-right: 8px;
  font-weight: 500;
}
.option-name {
  color: #909399;
  font-size: 12px;
}
.master-card {
  margin-bottom: 16px;
}
.master-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 12px;
}
.master-identity {
  min-width: 0;
}
.product-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
  font-size: 16px;
}
.product-title span {
  color: #606266;
}
.product-meta {
  margin-top: 6px;
  color: #909399;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.meta-divider {
  color: #dcdfe6;
}
.meta-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.master-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}
.action-wrap {
  display: inline-flex;
  align-items: center;
}
.version-summary {
  margin-top: 4px;
}
.proto-note {
  margin: 10px 0 0;
  color: #e6a23c;
  font-size: 12px;
  line-height: 18px;
}
.styles-card {
  margin-bottom: 16px;
}
.card-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  font-weight: 500;
}
.styles-body {
  min-height: 120px;
}
.styles-table {
  cursor: pointer;
}
.style-thumb {
  width: 44px;
  height: 44px;
  border-radius: 4px;
}
.col-proto {
  margin-left: 4px;
}
.proto-value {
  color: #909399;
  border-bottom: 1px dashed #c0c4cc;
  cursor: help;
}
.styles-pager {
  margin-top: 12px;
  justify-content: flex-end;
}
.placeholder-card {
  margin-bottom: 16px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.style-drawer {
  padding-bottom: 16px;
}
.drawer-desc {
  margin-top: 12px;
}
.drawer-hint {
  margin: 0 0 10px;
  line-height: 18px;
}
.version-timeline {
  padding-left: 2px;
}
.timeline-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
h4 {
  margin: 18px 0 8px;
  font-weight: 500;
  color: #303133;
}
</style>
