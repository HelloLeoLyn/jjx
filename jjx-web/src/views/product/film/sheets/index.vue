<template>
  <div class="app-container film-sheets">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="片号 / 图案号 / 名称" style="width: 220px" @keyup.enter="applyFilter" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 140px" @change="applyFilter">
            <el-option label="可用" value="AVAILABLE" />
            <el-option label="已封存" value="ARCHIVED" />
            <el-option label="已销毁" value="DESTROYED" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">刷新</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="tip">
        预览版：按图案逐条取详情汇总；后端“菲林片列表”接口上线后替换为单次查询。
      </div>
    </el-card>

    <el-card shadow="never">
      <el-table :data="filtered" v-loading="loading" border stripe size="small">
        <el-table-column prop="filmNo" label="菲林片编号" width="150" />
        <el-table-column label="图案" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">{{ row.artworkNo }} {{ row.artworkName }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="location" label="位置" min-width="140" show-overflow-tooltip />
        <el-table-column prop="material" label="材质" width="100" />
        <el-table-column label="厚度(mm)" width="100" align="center">
          <template #default="{ row }">{{ row.thicknessMm ?? '-' }}</template>
        </el-table-column>
        <el-table-column prop="size" label="尺寸" width="120" />
        <el-table-column prop="outputTime" label="输出时间" width="165" />
        <el-table-column label="销毁时间" width="165">
          <template #default="{ row }">{{ row.destroyTime || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="160" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" :disabled="row.status !== 'AVAILABLE'">封存</el-button>
            <el-button link type="danger" size="small" :disabled="row.status === 'DESTROYED'">销毁</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !filtered.length" description="暂无菲林片" />
    </el-card>
  </div>
</template>

<script setup lang="ts">
/** 菲林片列表（dev-20261201-001，前端先行预览版）。 */
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import { printingArtworkApi } from '@/api/product/film'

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
}

const keyword = ref('')
const status = ref('')
const loading = ref(false)
const rows = ref<FilmRow[]>([])
const filtered = ref<FilmRow[]>([])

function statusLabel(value?: string) {
  if (value === 'AVAILABLE') return '可用'
  if (value === 'ARCHIVED') return '已封存'
  if (value === 'DESTROYED') return '已销毁'
  return value || '-'
}
function statusTag(value?: string) {
  if (value === 'AVAILABLE') return 'success'
  if (value === 'ARCHIVED') return 'info'
  if (value === 'DESTROYED') return 'danger'
  return 'info'
}

function applyFilter() {
  const kw = keyword.value.trim().toLowerCase()
  filtered.value = rows.value.filter((row) => {
    if (status.value && row.status !== status.value) return false
    if (!kw) return true
    return [row.filmNo, row.artworkNo, row.artworkName]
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

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.tip { color: #909399; font-size: 12px; }
</style>
