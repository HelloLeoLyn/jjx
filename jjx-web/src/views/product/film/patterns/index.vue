<template>
  <div class="app-container film-patterns">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="图案号 / 名称" style="width: 220px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item label="层">
          <el-select v-model="family" clearable placeholder="全部" style="width: 140px" @change="load">
            <el-option label="面板" value="面板" />
            <el-option label="上线" value="上线" />
            <el-option label="下线" value="下线" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button type="success" :icon="Plus" @click="openCreate">新增图案</el-button>
          <el-button @click="openResourceSearch">跨资源搜索</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="filtered" v-loading="loading" border stripe size="small">
        <el-table-column prop="artworkNo" label="图案号" width="150" />
        <el-table-column prop="name" label="名称" min-width="170" show-overflow-tooltip />
        <el-table-column label="层" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small">{{ row.family || '面板' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="设计图" min-width="170" show-overflow-tooltip>
          <template #default="{ row }">
            <el-link
              v-if="row.drawingFileId"
              type="primary"
              :href="downloadUrl(row.drawingFileId)"
              target="_blank"
              underline="never"
            >
              {{ row.drawingFileName || '下载' }}
            </el-link>
            <span v-else class="muted">未上传</span>
          </template>
        </el-table-column>
        <el-table-column label="版本数" width="85" align="center">
          <template #default="{ row }">{{ row.versionCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="样式数" width="85" align="center">
          <template #default="{ row }">{{ row.styleCount }}</template>
        </el-table-column>
        <el-table-column label="菲林片数" width="95" align="center">
          <template #default="{ row }">{{ row.filmCount }}</template>
        </el-table-column>
        <el-table-column label="最新状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.latestStatus" size="small" :type="versionEnum.getTagProps(row.latestStatus).type">
              {{ versionEnum.getLabel(row.latestStatus) }}
            </el-tag>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="250" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openVersions(row)">版本</el-button>
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="success" size="small" :disabled="false" @click="openRequest(row)">申请出片</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !filtered.length" description="暂无菲林图案" />
    </el-card>

    <el-dialog v-model="editVisible" :title="editForm.artworkId ? '编辑图案' : '新增图案'" width="620px" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="图案号">
          <el-input v-model="editForm.artworkNo" maxlength="64" :disabled="!!editForm.artworkId" placeholder="留空自动生成（产品系列-AW-001）" />
        </el-form-item>
        <el-form-item label="名称" required><el-input v-model="editForm.name" maxlength="200" /></el-form-item>
        <el-form-item label="层" required>
          <el-radio-group v-model="editForm.family">
            <el-radio value="面板">面板</el-radio>
            <el-radio value="上线">上线</el-radio>
            <el-radio value="下线">下线</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="用途"><el-input v-model="editForm.purpose" maxlength="200" /></el-form-item>
        <el-form-item v-if="!editForm.artworkId" label="适用产品" required>
          <el-select
            v-model="editForm.productIds"
            multiple
            filterable
            remote
            :remote-method="searchProducts"
            :loading="productsLoading"
            placeholder="搜索产品编码或名称"
            style="width: 100%"
          >
            <el-option v-for="product in products" :key="product.productId" :value="product.productId" :label="`${product.productCode} ${product.productName}`" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="requestVisible" title="申请出片" width="560px" append-to-body>
      <el-alert type="info" :closable="false" show-icon :title="`图案 ${requestForm.artworkNo} · 按菲林号出片`" />
      <el-form label-width="110px" class="request-form">
        <el-form-item label="菲林号" required>
          <el-select v-model="requestForm.filmId" placeholder="选择该图案所在的菲林号" style="width: 100%" @change="onFilmChange">
            <el-option v-for="film in filmOptions" :key="film.filmId" :value="film.filmId" :label="`${film.filmNo}${film.name ? ' · ' + film.name : ''}（图案 ${film.patternCount ?? 0}）`" />
          </el-select>
          <div v-if="!filmOptions.length" class="muted">该图案还没有菲林号，请先在菲林拼版页新建菲林号并放入该图案</div>
        </el-form-item>
        <el-form-item label="申请张数" required>
          <el-input-number v-model="requestForm.quantity" :min="1" :max="999" />
        </el-form-item>
        <el-form-item label="材质" required><el-input v-model="requestForm.material" maxlength="200" /></el-form-item>
        <el-form-item label="厚度(mm)" required>
          <el-input-number v-model="requestForm.thicknessMm" :min="0.001" :step="0.025" :precision="3" />
        </el-form-item>
        <el-form-item label="尺寸" required><el-input v-model="requestForm.size" maxlength="100" placeholder="如 300x200mm" /></el-form-item>
        <el-form-item label="期望回片" required>
          <el-date-picker v-model="requestForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="requestForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="requestVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveRequest">提交申请</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="versionVisible"
      :title="versionTitle"
      width="min(1120px, 96vw)"
      append-to-body
      destroy-on-close
    >
      <el-alert
        v-if="versionDetailError && !versionDetailLoading"
        :title="versionDetailError"
        type="error"
        :closable="false"
      >
        <el-button link @click="reloadVersionEditor">重新加载</el-button>
      </el-alert>
      <div v-loading="versionDetailLoading" class="version-dialog-body">
        <FilmVersionEditor
          v-if="versionDetail"
          :artwork="versionDetail"
          :initial-version-id="resourceVersionId"
          @saved="onVersionSaved"
          @copied="onVersionCopied"
        />
        <el-empty
          v-else-if="!versionDetailLoading && !versionDetailError"
          description="暂无版本资料"
          :image-size="70"
        />
      </div>
    </el-dialog>

    <PrintResourceSearch
      v-model="resourceSearchVisible"
      :initial-query="keyword"
      @select="openResource"
    />
  </div>
</template>

<script setup lang="ts">
/** 菲林图案列表（dev-20261201-002 列表 / dev-20261201-008 新增、编辑、申请出片 / dev-20261201-012 版本全流程接管
 *  / dev-20261201-013 去制版跳转、跨资源搜索）。 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { filmLayoutApi, printingArtworkApi } from '@/api/product/film'
import { listProductPage, searchProduct } from '@/api/product'
import { attachmentApi } from '@/api/system/attachment'
import { ArtworkVersionStatusEnum } from '@/enums/product/film'
import { newFilmRequestId, useFilmManagement } from '../composables/useFilmManagement'
import FilmVersionEditor from '../components/FilmVersionEditor.vue'
import PrintResourceSearch from '../components/PrintResourceSearch.vue'
import type { PrintSearchRow } from '@/api/engineering/printingSearch'

defineOptions({ name: 'FilmPatterns' })

interface PatternRow {
  artworkId: number
  artworkNo: string
  name: string
  family?: string
  purpose?: string
  versionCount?: number
  latestStatus?: string
  styleCount: number
  filmCount: number
  drawingFileId?: number | null
  drawingFileName?: string | null
  revision: number
  versionId?: number
  versionNo?: string
  versionRevision: number
}

const versionEnum = ArtworkVersionStatusEnum

const keyword = ref('')
const family = ref('')
const loading = ref(false)
const saving = ref(false)
const rows = ref<PatternRow[]>([])

const versionVisible = ref(false)
const versionArtworkId = ref(0)
const versionRow = ref<PatternRow>()
const resourceSearchVisible = ref(false)
const resourceVersionId = ref<number>()
const {
  detail: versionDetail,
  detailLoading: versionDetailLoading,
  detailError: versionDetailError,
  loadDetail,
  refreshDetails,
} = useFilmManagement()
const versionTitle = computed(() => {
  const artworkNo = versionDetail.value?.artworkNo || versionRow.value?.artworkNo || ''
  const name = versionDetail.value?.name || versionRow.value?.name || ''
  return `版本管理 · ${artworkNo} ${name}`.trim()
})

const filtered = ref<PatternRow[]>([])

const editVisible = ref(false)
const editForm = reactive({
  artworkId: 0,
  artworkNo: '',
  name: '',
  family: '面板',
  purpose: '',
  productIds: [] as number[],
  revision: 0,
})

const products = ref<{ productId: number; productCode: string; productName: string }[]>([])
const productsLoading = ref(false)

const requestVisible = ref(false)
const filmOptions = ref<{ filmId: number; filmNo: string; name?: string | null; patternCount?: number; revision: number }[]>([])

const requestForm = reactive({
  artworkNo: '',
  artworkId: 0,
  filmId: undefined as number | undefined,
  filmRevision: 0,
  quantity: 2,
  material: 'PET',
  thicknessMm: 0.125,
  size: '',
  dueDate: '',
  remark: '',
})

function downloadUrl(fileId?: number | null) {
  return fileId ? attachmentApi.downloadUrl(Number(fileId)) : ''
}

function countStyles(stylesJson?: string | null) {
  if (!stylesJson) return 0
  try {
    const parsed = JSON.parse(stylesJson)
    return Array.isArray(parsed) ? parsed.length : 0
  } catch {
    return 0
  }
}

function applyFilter() {
  const kw = keyword.value.trim().toLowerCase()
  filtered.value = rows.value.filter((row) => {
    if (family.value && (row.family || '面板') !== family.value) return false
    if (!kw) return true
    return [row.artworkNo, row.name].filter(Boolean).some((value) => String(value).toLowerCase().includes(kw))
  })
}

async function load() {
  loading.value = true
  try {
    const listRes: any = await printingArtworkApi.list({ pageNum: 1, pageSize: 50 })
    const artworks: any[] = listRes?.data?.records || []
    const results = await Promise.allSettled(
      artworks.map((artwork) => printingArtworkApi.detail(Number(artwork.artworkId)))
    )
    rows.value = artworks.map((artwork, index) => {
      const result = results[index]
      const detail: any = result?.status === 'fulfilled' ? (result.value as any)?.data : null
      const versions: any[] = detail?.versions || []
      const defaultVersion =
        versions.find((item) => item.versionId === detail?.defaultVersionId) || versions[versions.length - 1]
      return {
        artworkId: Number(artwork.artworkId),
        artworkNo: detail?.artworkNo || artwork.artworkNo,
        name: detail?.name || artwork.name,
        family: detail?.family || artwork.family,
        purpose: detail?.purpose || '',
        versionCount: artwork.versionCount ?? versions.length,
        latestStatus: artwork.latestStatus,
        styleCount: countStyles(defaultVersion?.stylesJson),
        filmCount: (detail?.films || []).length,
        drawingFileId: defaultVersion?.drawingFileId ?? null,
        drawingFileName: defaultVersion?.drawingFileName ?? null,
        revision: Number(detail?.revision ?? artwork.revision ?? 0),
        versionId: defaultVersion?.versionId ? Number(defaultVersion.versionId) : undefined,
        versionNo: defaultVersion?.versionNo || '',
        versionRevision: Number(defaultVersion?.revision ?? 0),
      }
    })
    applyFilter()
  } catch (error: any) {
    rows.value = []
    filtered.value = []
    ElMessage.error(error?.message || '菲林图案加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  family.value = ''
  applyFilter()
}

async function searchProducts(keywordText = '') {
  productsLoading.value = true
  try {
    const result: any = keywordText.trim()
      ? await searchProduct(keywordText.trim())
      : await listProductPage({ pageNum: 1, pageSize: 50 })
    products.value = result?.data?.records || result?.data?.list || result?.data || []
  } catch {
    products.value = []
  } finally {
    productsLoading.value = false
  }
}

function openCreate() {
  editForm.artworkId = 0
  editForm.artworkNo = ''
  editForm.name = ''
  editForm.family = '面板'
  editForm.purpose = ''
  editForm.productIds = []
  editForm.revision = 0
  void searchProducts()
  editVisible.value = true
}

function openEdit(row: PatternRow) {
  editForm.artworkId = row.artworkId
  editForm.artworkNo = row.artworkNo
  editForm.name = row.name
  editForm.family = row.family || '面板'
  editForm.purpose = row.purpose || ''
  editForm.productIds = []
  editForm.revision = row.revision
  editVisible.value = true
}

async function saveEdit() {
  if (saving.value) return
  if (!editForm.name.trim()) return ElMessage.warning('请填写图案名称')
  if (editForm.artworkId && !editForm.artworkNo.trim()) return ElMessage.warning('请填写图案号')
  if (!editForm.artworkId && !editForm.productIds.length) return ElMessage.warning('请至少选择一个适用产品')
  saving.value = true
  try {
    if (editForm.artworkId) {
      await printingArtworkApi.edit(editForm.artworkId, {
        requestId: newFilmRequestId(),
        expectedRevision: editForm.revision,
        artworkNo: editForm.artworkNo.trim(),
        name: editForm.name.trim(),
        family: editForm.family,
        purpose: editForm.purpose.trim() || undefined,
      })
    } else {
      await printingArtworkApi.createWithInitialVersion({
        requestId: newFilmRequestId(),
        expectedRevision: 0,
        artworkNo: editForm.artworkNo.trim() || undefined,
        name: editForm.name.trim(),
        family: editForm.family,
        purpose: editForm.purpose.trim() || undefined,
        productIds: [...editForm.productIds],
      })
    }
    editVisible.value = false
    ElMessage.success('图案已保存')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '图案保存失败')
  } finally {
    saving.value = false
  }
}

async function openRequest(row: PatternRow) {
  requestForm.artworkNo = row.artworkNo
  requestForm.artworkId = row.artworkId
  requestForm.filmId = undefined
  requestForm.filmRevision = 0
  requestForm.quantity = 2
  requestForm.material = 'PET'
  requestForm.thicknessMm = 0.125
  requestForm.size = ''
  requestForm.dueDate = ''
  requestForm.remark = ''
  requestVisible.value = true
  filmOptions.value = []
  try {
    const result: any = await filmLayoutApi.list({ artworkId: row.artworkId })
    filmOptions.value = result?.data || []
    requestForm.filmId = filmOptions.value[0]?.filmId
    requestForm.filmRevision = Number(filmOptions.value[0]?.revision || 0)
  } catch (error: any) {
    ElMessage.error(error?.message || '菲林号加载失败')
  }
}

function onFilmChange(filmId?: number) {
  const film = filmOptions.value.find((item) => item.filmId === filmId)
  requestForm.filmRevision = Number(film?.revision || 0)
}

async function saveRequest() {
  if (saving.value) return
  if (!requestForm.filmId) return ElMessage.warning('请选择菲林号（该图案还没有菲林号）')
  if (!requestForm.material.trim() || !requestForm.size.trim() || !requestForm.dueDate)
    return ElMessage.warning('请填写材质、尺寸和期望回片日期')
  saving.value = true
  try {
    await printingArtworkApi.applyFilmRequest(requestForm.filmId, {
      requestId: newFilmRequestId(),
      expectedRevision: requestForm.filmRevision,
      quantity: requestForm.quantity,
      material: requestForm.material.trim(),
      thicknessMm: requestForm.thicknessMm,
      size: requestForm.size.trim(),
      dueDate: requestForm.dueDate,
      remark: requestForm.remark.trim() || undefined,
    })
    requestVisible.value = false
    ElMessage.success('出片申请已提交，等待回片')
  } catch (error: any) {
    ElMessage.error(error?.message || '出片申请失败')
  } finally {
    saving.value = false
  }
}

async function openVersions(row: PatternRow) {
  resourceVersionId.value = undefined
  versionRow.value = row
  await openVersionEditor(row.artworkId)
}

async function openVersionEditor(artworkId: number) {
  versionArtworkId.value = artworkId
  versionVisible.value = true
  await loadDetail(artworkId)
}

function openResourceSearch() {
  resourceSearchVisible.value = true
}

/** 跨资源搜索结果定位：打开对应图案的版本弹窗并预选命中的版本（与档案页 openResource 一致）。 */
async function openResource(row: PrintSearchRow) {
  const artworkId = Number(row.artworkId)
  if (!artworkId) {
    ElMessage.warning('该结果未关联菲林图案，无法定位')
    return
  }
  resourceSearchVisible.value = false
  resourceVersionId.value = row.versionId ? Number(row.versionId) : undefined
  versionRow.value = rows.value.find((item) => item.artworkId === artworkId)
  await openVersionEditor(artworkId)
}

async function reloadVersionEditor() {
  if (versionArtworkId.value) await loadDetail(versionArtworkId.value)
}

async function onVersionSaved() {
  await Promise.all([load(), refreshDetails()])
}

async function onVersionCopied(_versionId: number, artworkId: number) {
  versionVisible.value = false
  resourceVersionId.value = undefined
  ElMessage.success('已在新菲林下建立草稿')
  await load()
  versionRow.value = rows.value.find((row) => row.artworkId === artworkId)
  await openVersionEditor(artworkId)
}

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.muted { color: #c0c4cc; font-size: 12px; }
.request-form { margin-top: 12px; }
.version-dialog-body { min-height: 200px; }
</style>
