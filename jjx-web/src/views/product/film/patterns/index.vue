<template>
  <div class="app-container film-patterns">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="图案号 / 名称" style="width: 220px" @keyup.enter="applyFilter" />
        </el-form-item>
        <el-form-item label="层">
          <el-select v-model="family" clearable placeholder="全部" style="width: 140px" @change="applyFilter">
            <el-option label="面板" value="面板" />
            <el-option label="上线" value="上线" />
            <el-option label="下线" value="下线" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">刷新</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="tip">预览版：先取图案列表，再逐条取详情汇总样式与菲林片数量。</div>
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
        <el-table-column label="设计图" min-width="180" show-overflow-tooltip>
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
            <el-tag v-if="row.latestStatus" size="small">{{ statusLabel(row.latestStatus) }}</el-tag>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !filtered.length" description="暂无菲林图案" />
    </el-card>
  </div>
</template>

<script setup lang="ts">
/** 菲林图案列表（dev-20261201-002，前端先行预览版）。 */
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import { printingArtworkApi } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'

defineOptions({ name: 'FilmPatterns' })

interface PatternRow {
  artworkId: number
  artworkNo: string
  name: string
  family?: string
  versionCount?: number
  latestStatus?: string
  styleCount: number
  filmCount: number
  drawingFileId?: number | null
  drawingFileName?: string | null
}

const keyword = ref('')
const family = ref('')
const loading = ref(false)
const rows = ref<PatternRow[]>([])
const filtered = ref<PatternRow[]>([])

function statusLabel(value?: string) {
  if (value === 'DRAFT') return '草稿'
  if (value === 'REVIEW') return '待审核'
  if (value === 'APPROVED') return '已批准'
  if (value === 'RELEASED') return '已发布'
  if (value === 'DISABLED') return '已停用'
  return value || '-'
}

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
    return [row.artworkNo, row.name]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(kw))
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
    const merged: PatternRow[] = artworks.map((artwork, index) => {
      const result = results[index]
      const detail: any = result?.status === 'fulfilled' ? (result.value as any)?.data : null
      const versions: any[] = detail?.versions || []
      const defaultVersion =
        versions.find((item) => item.versionId === detail?.defaultVersionId) ||
        versions[versions.length - 1]
      return {
        artworkId: Number(artwork.artworkId),
        artworkNo: detail?.artworkNo || artwork.artworkNo,
        name: detail?.name || artwork.name,
        family: detail?.family || artwork.family,
        versionCount: artwork.versionCount ?? versions.length,
        latestStatus: artwork.latestStatus,
        styleCount: countStyles(defaultVersion?.stylesJson),
        filmCount: (detail?.films || []).length,
        drawingFileId: defaultVersion?.drawingFileId ?? null,
        drawingFileName: defaultVersion?.drawingFileName ?? null,
      }
    })
    rows.value = merged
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

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.tip { color: #909399; font-size: 12px; }
.muted { color: #c0c4cc; font-size: 12px; }
</style>
