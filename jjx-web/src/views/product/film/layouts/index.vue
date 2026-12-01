<template>
  <div class="app-container film-layouts">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="菲林号 / 名称" style="width: 220px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 140px" @change="load">
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button type="success" :icon="Plus" @click="openCreate">新建菲林号</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="rows" v-loading="loading" border stripe size="small">
        <el-table-column prop="filmNo" label="菲林号" width="170" />
        <el-table-column prop="name" label="拼版名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="含图案数" width="100" align="center">
          <template #default="{ row }">{{ row.patternCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="已出片数" width="100" align="center">
          <template #default="{ row }">{{ row.issuedCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="layoutEnum.getTagProps(row.status).type" size="small">{{ layoutEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作" width="180" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openSplit(row)">拆片</el-button>
            <el-button link type="info" size="small" @click="openDetail(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !rows.length" description="暂无菲林号" />
    </el-card>

    <el-dialog v-model="createVisible" title="新建菲林号" width="620px" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="拼版名称"><el-input v-model="createForm.name" maxlength="200" placeholder="可留空" /></el-form-item>
        <el-form-item label="图案" required>
          <el-select
            v-model="createForm.artworkIds"
            multiple
            filterable
            remote
            :remote-method="searchArtworks"
            :loading="artworkLoading"
            placeholder="搜索图案号或名称"
            style="width: 100%"
          >
            <el-option v-for="artwork in artworkOptions" :key="artwork.artworkId" :value="artwork.artworkId" :label="`${artwork.artworkNo} ${artwork.name}`" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="createForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveCreate">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="splitVisible" title="拆片" width="760px" append-to-body>
      <el-alert v-if="!splitCopies.length" type="warning" :closable="false" show-icon title="该菲林号还没有实物片，先按版本申请出片后才能拆" />
      <el-form v-else label-width="96px">
        <el-form-item label="母片">
          <el-select v-model="splitForm.parentFilmId" style="width: 100%" @change="onParentChange">
            <el-option v-for="copy in splitCopies" :key="copy.filmId" :value="copy.filmId" :label="`${copy.filmNo}（${copyEnum.getLabel(copy.status)}）`" />
          </el-select>
        </el-form-item>
        <el-form-item label="母片图案">
          <el-tag v-for="pattern in currentParentPatterns" :key="pattern.artworkId" size="small" class="pattern-tag">{{ pattern.artworkNo }}</el-tag>
          <span v-if="!currentParentPatterns.length" class="muted">母片没有显式覆盖图案，可拆整张拼版</span>
        </el-form-item>
        <el-form-item v-for="(child, index) in splitForm.children" :key="index" :label="`子片 ${index + 1}`">
          <el-select v-model="child.artworkIds" multiple placeholder="选择图案" style="width: 52%">
            <el-option v-for="pattern in currentParentPatterns" :key="pattern.artworkId" :value="pattern.artworkId" :label="`${pattern.artworkNo} ${pattern.artworkName}`" />
          </el-select>
          <el-input v-model="child.location" placeholder="存放位置" style="width: 22%; margin-left: 6px" />
          <el-input v-model="child.size" placeholder="尺寸" style="width: 22%; margin-left: 6px" />
        </el-form-item>
        <el-form-item label=" ">
          <el-button :icon="Plus" @click="addChild">加一张子片</el-button>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="splitVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!splitCopies.length" @click="saveSplit">确认拆片</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" title="菲林号详情" size="520px">
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="菲林号">{{ detail?.filmNo }}</el-descriptions-item>
        <el-descriptions-item label="拼版名称">{{ detail?.name || '-' }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ detail ? layoutEnum.getLabel(detail.status) : '-' }}</el-descriptions-item>
      </el-descriptions>
      <h4>图案（{{ detail?.patterns?.length || 0 }}）</h4>
      <el-table :data="detail?.patterns || []" size="small" border>
        <el-table-column prop="artworkNo" label="图案号" width="140" />
        <el-table-column prop="artworkName" label="名称" />
      </el-table>
      <h4>实物片（{{ detail?.copies?.length || 0 }}）</h4>
      <el-table :data="detail?.copies || []" size="small" border>
        <el-table-column prop="filmNo" label="片号" width="140" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">{{ copyEnum.getLabel(row.status) }}</template>
        </el-table-column>
        <el-table-column prop="location" label="位置" />
      </el-table>
      <h4>操作记录</h4>
      <ResourceHistory resource-type="FILM" :resource-id="detail?.filmId" />
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
/** 菲林拼版列表（dev-20261201-003 列表 / dev-20261201-008 接 005 接口：新建拼版、拆片）。 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { filmLayoutApi, printingArtworkApi } from '@/api/product/film'
import { FilmCopyStatusEnum, FilmLayoutStatusEnum } from '@/enums/product/film'
import ResourceHistory from '../components/ResourceHistory.vue'

defineOptions({ name: 'FilmLayouts' })

interface LayoutRow {
  filmId: number
  filmNo: string
  name?: string | null
  status: string
  remark?: string | null
  revision: number
  patternCount?: number
  issuedCount?: number
}

interface CopyRow {
  filmId: number
  filmNo: string
  status: string
  revision: number
}

interface PatternRow {
  artworkId: number
  artworkNo: string
  artworkName: string
}

const layoutEnum = FilmLayoutStatusEnum
const copyEnum = FilmCopyStatusEnum
const statusOptions = layoutEnum.items

const keyword = ref('')
const status = ref('')
const loading = ref(false)
const saving = ref(false)
const rows = ref<LayoutRow[]>([])

const createVisible = ref(false)
const createForm = reactive({ name: '', remark: '', artworkIds: [] as number[] })
const artworkOptions = ref<{ artworkId: number; artworkNo: string; name: string }[]>([])
const artworkLoading = ref(false)

const splitVisible = ref(false)
const splitCopies = ref<CopyRow[]>([])
const splitPatterns = ref<PatternRow[]>([])
const splitForm = reactive({
  parentFilmId: undefined as number | undefined,
  children: [] as { artworkIds: number[]; location: string; size: string }[],
})

const detailVisible = ref(false)
const detail = ref<any>(null)

const currentParent = computed(() => splitCopies.value.find((copy) => copy.filmId === splitForm.parentFilmId))
const currentParentPatterns = computed<PatternRow[]>(() => splitPatterns.value)

async function load() {
  loading.value = true
  try {
    const result: any = await filmLayoutApi.list({ keyword: keyword.value.trim() || undefined, status: status.value || undefined })
    rows.value = result?.data || []
  } catch (error: any) {
    rows.value = []
    ElMessage.error(error?.message || '菲林号加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  status.value = ''
  load()
}

async function searchArtworks(keywordText = '') {
  artworkLoading.value = true
  try {
    const result: any = await printingArtworkApi.list({ keyword: keywordText.trim() || undefined, pageNum: 1, pageSize: 50 })
    artworkOptions.value = result?.data?.records || []
  } catch {
    artworkOptions.value = []
  } finally {
    artworkLoading.value = false
  }
}

function openCreate() {
  createForm.name = ''
  createForm.remark = ''
  createForm.artworkIds = []
  void searchArtworks()
  createVisible.value = true
}

async function saveCreate() {
  if (saving.value) return
  if (!createForm.artworkIds.length) return ElMessage.warning('请至少选择一个图案')
  saving.value = true
  try {
    await filmLayoutApi.create({
      name: createForm.name.trim() || undefined,
      remark: createForm.remark.trim() || undefined,
      artworkIds: [...createForm.artworkIds],
    })
    createVisible.value = false
    ElMessage.success('菲林号已创建')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '菲林号创建失败')
  } finally {
    saving.value = false
  }
}

async function openSplit(row: LayoutRow) {
  splitCopies.value = []
  splitPatterns.value = []
  splitForm.parentFilmId = undefined
  splitForm.children = []
  try {
    const result: any = await filmLayoutApi.detail(row.filmId)
    const data = result?.data || {}
    splitPatterns.value = (data.patterns || []).map((item: any) => ({
      artworkId: Number(item.artworkId),
      artworkNo: item.artworkNo,
      artworkName: item.artworkName,
    }))
    splitCopies.value = (data.copies || [])
      .filter((copy: any) => copy.status === copyEnum.AVAILABLE.value || copy.status === copyEnum.REMAINING.value)
      .map((copy: any) => ({ filmId: Number(copy.filmId), filmNo: copy.filmNo, status: copy.status, revision: Number(copy.revision || 0) }))
    splitForm.parentFilmId = splitCopies.value[0]?.filmId
    splitForm.children = [{ artworkIds: [], location: '', size: '' }]
  } catch (error: any) {
    ElMessage.error(error?.message || '拆片资料加载失败')
  }
  splitVisible.value = true
}

function onParentChange() {
  splitForm.children = [{ artworkIds: [], location: '', size: '' }]
}

function addChild() {
  splitForm.children.push({ artworkIds: [], location: '', size: '' })
}

async function saveSplit() {
  if (saving.value) return
  const parent = currentParent.value
  if (!parent) return ElMessage.warning('请选择母片')
  const children = splitForm.children.filter((child) => child.artworkIds.length)
  if (!children.length) return ElMessage.warning('每张子片至少选择一个图案')
  const seen = new Set<number>()
  for (const child of children) {
    for (const artworkId of child.artworkIds) {
      if (seen.has(artworkId)) return ElMessage.warning('同一图案不能拆到两张子片')
      seen.add(artworkId)
    }
  }
  saving.value = true
  try {
    await filmLayoutApi.split(parent.filmId, {
      expectedRevision: parent.revision,
      children: children.map((child) => ({
        location: child.location.trim() || undefined,
        size: child.size.trim() || undefined,
        artworkIds: [...child.artworkIds],
      })),
    })
    splitVisible.value = false
    ElMessage.success('拆片完成，母片转为剩余可用')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '拆片失败')
  } finally {
    saving.value = false
  }
}

async function openDetail(row: LayoutRow) {
  detail.value = null
  detailVisible.value = true
  try {
    const result: any = await filmLayoutApi.detail(row.filmId)
    detail.value = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '菲林号详情加载失败')
  }
}

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.pattern-tag { margin: 0 6px 6px 0; }
.muted { color: #909399; font-size: 12px; }
h4 { margin: 16px 0 8px; font-weight: 500; }
</style>
