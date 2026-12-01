<template>
  <div class="app-container film-sheets">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="片号 / 图案号 / 名称" style="width: 220px" @keyup.enter="applyFilter" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 140px" @change="applyFilter">
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">刷新</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="filtered" v-loading="loading" border stripe size="small">
        <el-table-column prop="filmNo" label="菲林片编号" width="150" />
        <el-table-column label="图案" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">{{ row.artworkNo }} {{ row.artworkName }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="copyEnum.getTagProps(row.status).type" size="small">{{ copyEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="location" label="位置" min-width="140" show-overflow-tooltip />
        <el-table-column prop="material" label="材质" width="100" />
        <el-table-column label="厚度(mm)" width="100" align="center">
          <template #default="{ row }">{{ row.thicknessMm ?? '-' }}</template>
        </el-table-column>
        <el-table-column prop="size" label="尺寸" width="120" />
        <el-table-column prop="outputTime" label="输出时间" width="165" />
        <el-table-column label="操作" width="200" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" :disabled="!row.filmRequestId" @click="openReceipt(row)">回片</el-button>
            <el-button link type="warning" size="small" :disabled="row.status !== copyEnum.AVAILABLE.value" @click="dispose(row, 'archive')">封存</el-button>
            <el-button link type="danger" size="small" :disabled="![copyEnum.AVAILABLE.value, copyEnum.ARCHIVED.value, copyEnum.REMAINING.value].includes(row.status)" @click="dispose(row, 'destroy')">销毁</el-button>
            <el-button link type="info" size="small" @click="openHistory(row)">记录</el-button>
            <el-button link type="info" size="small" @click="openPatterns(row)">覆盖图案</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !filtered.length" description="暂无菲林片" />
    </el-card>

    <el-drawer v-model="historyVisible" :title="`操作记录 · ${historyRow?.filmNo || ''}`" size="520px">
      <ResourceHistory resource-type="FILM_COPY" :resource-id="historyRow?.filmId" />
    </el-drawer>

    <el-dialog v-model="patternsVisible" :title="`覆盖图案 · ${patternsRow?.filmNo || ''}`" width="520px" append-to-body>
      <el-table :data="patterns" v-loading="patternsLoading" size="small" border>
        <el-table-column prop="artworkNo" label="图案号" width="150" />
        <el-table-column prop="artworkName" label="图案名称" min-width="160" />
      </el-table>
      <el-empty v-if="!patternsLoading && !patterns.length" description="该片没有记录覆盖图案" :image-size="50" />
    </el-dialog>

    <el-dialog v-model="receiptVisible" title="回片登记" width="620px" append-to-body>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        :title="`申请 ${receiptRequest?.requestNo || ''}：共 ${receiptRequest?.requestedQuantity ?? 0} 张，已回 ${receiptRequest?.receivedQuantity ?? 0} 张，未回 ${receiptRequest?.remainingQuantity ?? 0} 张`"
      />
      <el-form label-width="90px" class="receipt-form">
        <el-form-item label="本次张数">
          <el-input-number v-model="receiptCount" :min="1" :max="receiptRequest?.remainingQuantity || 1" @change="resizeReceipt" />
        </el-form-item>
        <el-form-item v-for="(copy, index) in receiptRows" :key="index" :label="`第 ${index + 1} 张`">
          <el-input v-model="copy.filmNo" placeholder="编号留空自动生成" style="width: 42%" />
          <el-input v-model="copy.location" placeholder="存放位置（必填）" style="width: 52%; margin-left: 6px" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="receiptVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveReceipt">确认本次回片</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/** 菲林片列表（dev-20261201-001 列表 / dev-20261201-008 接业务入口：回片、封存、销毁）。 */
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { filmLayoutApi, printingArtworkApi } from '@/api/product/film'
import { FilmCopyStatusEnum } from '@/enums/product/film'
import { newFilmRequestId } from '../composables/useFilmManagement'
import ResourceHistory from '../components/ResourceHistory.vue'

defineOptions({ name: 'FilmSheets' })

interface FilmRow {
  filmId: number
  filmNo: string
  status?: string
  location?: string | null
  material?: string | null
  thicknessMm?: number | null
  size?: string | null
  outputTime?: string | null
  destroyTime?: string | null
  artworkId: number
  artworkNo?: string
  artworkName?: string
  printFilmId?: number | null
  revision: number
  filmRequestId?: number | null
}

const copyEnum = FilmCopyStatusEnum
const statusOptions = copyEnum.items

const keyword = ref('')
const status = ref('')
const loading = ref(false)
const saving = ref(false)
const rows = ref<FilmRow[]>([])
const filtered = ref<FilmRow[]>([])

const historyVisible = ref(false)
const historyRow = ref<FilmRow>()
const patternsVisible = ref(false)
const patternsLoading = ref(false)
const patternsRow = ref<FilmRow>()
const patterns = ref<{ artworkId: number; artworkNo?: string; artworkName?: string }[]>([])
const receiptVisible = ref(false)
const receiptRequest = ref<any>(null)
const receiptCount = ref(1)
const receiptRows = ref<{ filmNo: string; location: string }[]>([])

function applyFilter() {
  const kw = keyword.value.trim().toLowerCase()
  filtered.value = rows.value.filter((row) => {
    if (status.value && row.status !== status.value) return false
    if (!kw) return true
    return [row.filmNo, row.artworkNo, row.artworkName].filter(Boolean).some((value) => String(value).toLowerCase().includes(kw))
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
    const merged: FilmRow[] = []
    results.forEach((result, index) => {
      if (result.status !== 'fulfilled') return
      const artwork = artworks[index]
      const detail: any = (result.value as any)?.data
      const films: any[] = detail?.films || []
      for (const film of films) {
        merged.push({
          filmId: Number(film.filmId),
          filmNo: film.filmNo,
          status: film.status,
          location: film.location,
          material: film.material,
          thicknessMm: film.thicknessMm,
          size: film.size,
          outputTime: film.outputTime,
          destroyTime: film.destroyTime,
          artworkId: Number(artwork.artworkId),
          artworkNo: detail?.artworkNo || artwork.artworkNo,
          artworkName: detail?.name || artwork.name,
          printFilmId: film.printFilmId ? Number(film.printFilmId) : null,
          revision: Number(film.revision ?? 0),
          filmRequestId: film.filmRequestId ? Number(film.filmRequestId) : null,
        })
      }
    })
    rows.value = merged
    applyFilter()
  } catch (error: any) {
    rows.value = []
    filtered.value = []
    ElMessage.error(error?.message || '菲林片加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  status.value = ''
  applyFilter()
}

async function openReceipt(row: FilmRow) {
  if (!row.filmRequestId) return ElMessage.warning('这张菲林片没有关联出片申请，无法登记回片')
  try {
    const result: any = await printingArtworkApi.listRequests(row.artworkId)
    const requests: any[] = result?.data || []
    const request = requests.find((item) => Number(item.requestId) === Number(row.filmRequestId))
    if (!request) return ElMessage.warning('找不到对应的出片申请，请刷新后重试')
    if (Number(request.remainingQuantity) <= 0) return ElMessage.info('该申请已全部回片')
    receiptRequest.value = request
    receiptCount.value = 1
    receiptRows.value = [{ filmNo: '', location: row.location || '' }]
    receiptVisible.value = true
  } catch (error: any) {
    ElMessage.error(error?.message || '出片申请加载失败')
  }
}

function resizeReceipt() {
  const max = Number(receiptRequest.value?.remainingQuantity || 1)
  const size = Math.max(1, Math.min(max, Number(receiptCount.value) || 1))
  const retained = receiptRows.value.slice(0, size)
  receiptRows.value = Array.from({ length: size }, (_, index) => retained[index] || { filmNo: '', location: '' })
}

async function saveReceipt() {
  if (saving.value || !receiptRequest.value) return
  if (receiptRows.value.some((copy) => !copy.location.trim())) return ElMessage.warning('请逐张填写存放位置')
  saving.value = true
  try {
    await printingArtworkApi.receiveFilmRequest(receiptRequest.value.requestId, {
      requestId: newFilmRequestId(),
      expectedRevision: Number(receiptRequest.value.revision ?? 0),
      copies: receiptRows.value.map((copy) => ({ filmNo: copy.filmNo.trim(), location: copy.location.trim() })),
    })
    receiptVisible.value = false
    ElMessage.success('本次回片已登记')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '回片登记失败')
  } finally {
    saving.value = false
  }
}

async function openPatterns(row: FilmRow) {
  patternsRow.value = row
  patterns.value = []
  patternsVisible.value = true
  patternsLoading.value = true
  try {
    const result: any = await filmLayoutApi.copyPatterns(row.filmId)
    patterns.value = result?.data || []
  } catch (error: any) {
    ElMessage.error(error?.message || '覆盖图案加载失败')
  } finally {
    patternsLoading.value = false
  }
}

function openHistory(row: FilmRow) {
  historyRow.value = row
  historyVisible.value = true
}

async function dispose(row: FilmRow, action: 'archive' | 'destroy') {
  const label = action === 'archive' ? '封存' : '销毁'
  try {
    const { value } = await ElMessageBox.prompt(`请输入${label}原因`, `${label}菲林片 ${row.filmNo}`, {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      inputPlaceholder: '原因将记入操作留痕',
      inputValidator: (text) => (text && text.trim() ? true : '请填写原因'),
    })
    saving.value = true
    if (action === 'archive') {
      await printingArtworkApi.archiveFilm(row.filmId, { expectedRevision: row.revision, reason: String(value).trim() })
    } else {
      await printingArtworkApi.destroyFilm(row.filmId, { expectedRevision: row.revision, reason: String(value).trim() })
    }
    ElMessage.success(`已${label}`)
    await load()
  } catch (error: any) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(error?.message || `${label}失败`)
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.receipt-form { margin-top: 12px; }
</style>
