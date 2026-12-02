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

    <el-alert
      v-if="artworkFilter"
      class="filter-tip"
      type="info"
      show-icon
      :closable="true"
      :title="`已按来源图案筛选菲林号（图案ID ${artworkFilter}）；该图案所属拼版见下方列表`"
      @close="clearArtworkFilter"
    />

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
        <el-table-column label="操作" width="250" align="center">
          <template #default="{ row }">
            <el-button link type="success" size="small" :disabled="!row.patternCount" @click="openIssue(row)">出片</el-button>
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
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
      <el-alert v-if="!splitCopies.length" type="warning" :closable="false" show-icon title="该菲林号还没有实物片，先在本页出片并回片后才能拆" />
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

    <el-dialog v-model="editVisible" title="编辑菲林号" width="620px" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="菲林号"><el-input :model-value="editForm.filmNo" disabled /></el-form-item>
        <el-form-item label="拼版名称"><el-input v-model="editForm.name" maxlength="200" placeholder="可留空" /></el-form-item>
        <el-form-item label="图案" required>
          <el-select
            v-model="editForm.artworkIds"
            multiple
            filterable
            remote
            :remote-method="searchEditArtworks"
            :loading="artworkLoading"
            placeholder="搜索图案号或名称"
            style="width: 100%"
          >
            <el-option v-for="artwork in editArtworkOptions" :key="artwork.artworkId" :value="artwork.artworkId" :label="`${artwork.artworkNo} ${artwork.name}`" />
          </el-select>
          <div class="muted">已被实物片覆盖的图案不能删除，保存时会拒绝并指出是哪张片</div>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="editForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="issueVisible" title="申请出片" width="560px" append-to-body>
      <el-alert type="info" :closable="false" show-icon :title="`${issueForm.filmNo}${issueForm.filmName ? ' · ' + issueForm.filmName : ''} · 按菲林号出片`" />
      <el-alert
        v-if="issuePending"
        class="issue-pending"
        type="warning"
        :closable="false"
        show-icon
        :title="`该菲林号已有申请：申请 ${issuePending.requested} 张，已回 ${issuePending.received} 张，未回 ${issuePending.remaining} 张；回片张数不能超过未回张数`"
      />
      <el-form label-width="110px" class="request-form">
        <el-form-item label="申请张数" required>
          <el-input-number v-model="issueForm.quantity" :min="1" :max="500" />
        </el-form-item>
        <el-form-item label="材质" required><el-input v-model="issueForm.material" maxlength="200" /></el-form-item>
        <el-form-item label="厚度(mm)" required>
          <el-input-number v-model="issueForm.thicknessMm" :min="0.001" :step="0.025" :precision="3" />
        </el-form-item>
        <el-form-item label="尺寸" required><el-input v-model="issueForm.size" maxlength="100" placeholder="如 300x200mm" /></el-form-item>
        <el-form-item label="期望回片" required>
          <el-date-picker v-model="issueForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="issueForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="issueVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveIssue">提交申请</el-button>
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
/** 菲林拼版列表（dev-20261201-003 列表 / dev-20261201-008 接 005 接口：新建拼版、拆片
 *  / dev-20261201-021 编辑拼版、出片入口归位到本页（444 只留「去出片」跳转））。 */
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { filmLayoutApi, printingArtworkApi } from '@/api/product/film'
import { FilmCopyStatusEnum, FilmLayoutStatusEnum } from '@/enums/product/film'
import { newFilmRequestId } from '../composables/useFilmManagement'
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

const route = useRoute()
const artworkFilter = ref<number | undefined>()

const editVisible = ref(false)
const editForm = reactive({
  filmId: 0,
  filmNo: '',
  name: '',
  remark: '',
  artworkIds: [] as number[],
  revision: 0,
})
const editArtworkOptions = ref<{ artworkId: number; artworkNo: string; name: string }[]>([])

const issueVisible = ref(false)
const issuePending = ref<{ requested: number; received: number; remaining: number } | null>(null)
const issueForm = reactive({
  filmId: 0,
  filmNo: '',
  filmName: '',
  revision: 0,
  quantity: 2,
  material: 'PET',
  thicknessMm: 0.125,
  size: '',
  dueDate: '',
  remark: '',
})

const currentParent = computed(() => splitCopies.value.find((copy) => copy.filmId === splitForm.parentFilmId))
const currentParentPatterns = computed<PatternRow[]>(() => splitPatterns.value)

async function load() {
  loading.value = true
  try {
    const result: any = await filmLayoutApi.list({
      keyword: keyword.value.trim() || undefined,
      status: status.value || undefined,
      artworkId: artworkFilter.value,
    })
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
  artworkFilter.value = undefined
  load()
}

function readArtworkFilter() {
  const value = Number(route.query.artworkId)
  artworkFilter.value = Number.isFinite(value) && value > 0 ? value : undefined
}

function clearArtworkFilter() {
  artworkFilter.value = undefined
  void load()
}

async function fetchArtworks(keywordText = ''): Promise<{ artworkId: number; artworkNo: string; name: string }[]> {
  const result: any = await printingArtworkApi.list({ keyword: keywordText.trim() || undefined, pageNum: 1, pageSize: 50 })
  const records: any[] = result?.data?.records || []
  return records.map((item) => ({
    artworkId: Number(item.artworkId),
    artworkNo: item.artworkNo,
    name: item.name,
  }))
}

async function searchArtworks(keywordText = '') {
  artworkLoading.value = true
  try {
    artworkOptions.value = await fetchArtworks(keywordText)
  } catch {
    artworkOptions.value = []
  } finally {
    artworkLoading.value = false
  }
}

/** 编辑弹窗的图案搜索：与已选图案合并，避免远程搜索结果冲掉已选项的图案号/名称。 */
async function searchEditArtworks(keywordText = '') {
  artworkLoading.value = true
  try {
    const merged = new Map(editArtworkOptions.value.map((item) => [item.artworkId, item]))
    for (const item of await fetchArtworks(keywordText)) merged.set(item.artworkId, item)
    editArtworkOptions.value = [...merged.values()]
  } catch {
    // 关键字查不到时保留已选项，不影响保存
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

async function openEdit(row: LayoutRow) {
  try {
    const result: any = await filmLayoutApi.detail(row.filmId)
    const data = result?.data || {}
    const patterns: PatternRow[] = (data.patterns || []).map((item: any) => ({
      artworkId: Number(item.artworkId),
      artworkNo: item.artworkNo,
      artworkName: item.artworkName,
    }))
    editForm.filmId = Number(row.filmId)
    editForm.filmNo = data.filmNo || row.filmNo
    editForm.name = data.name || ''
    editForm.remark = data.remark || ''
    editForm.artworkIds = patterns.map((pattern) => pattern.artworkId)
    editForm.revision = Number(data.revision ?? row.revision ?? 0)
    editArtworkOptions.value = patterns.map((pattern) => ({
      artworkId: pattern.artworkId,
      artworkNo: pattern.artworkNo,
      name: pattern.artworkName,
    }))
    editVisible.value = true
    void searchEditArtworks()
  } catch (error: any) {
    ElMessage.error(error?.message || '菲林号详情加载失败')
  }
}

async function saveEdit() {
  if (saving.value) return
  if (!editForm.artworkIds.length) return ElMessage.warning('拼版至少保留一个图案')
  saving.value = true
  try {
    await filmLayoutApi.update(editForm.filmId, {
      name: editForm.name.trim() || undefined,
      remark: editForm.remark.trim() || undefined,
      artworkIds: [...editForm.artworkIds],
      expectedRevision: editForm.revision,
    })
    editVisible.value = false
    ElMessage.success('菲林号已保存')
    await load()
  } catch (error: any) {
    const message = error?.message || '菲林号保存失败'
    ElMessage.error(message)
    // 版本冲突：重新拉最新 revision 并回显，用户确认后再保存
    if (/刷新|已变化/.test(String(message))) {
      const row = rows.value.find((item) => Number(item.filmId) === Number(editForm.filmId))
      if (row) await openEdit(row)
    }
  } finally {
    saving.value = false
  }
}

async function openIssue(row: LayoutRow) {
  issueForm.filmId = Number(row.filmId)
  issueForm.filmNo = row.filmNo
  issueForm.filmName = row.name || ''
  issueForm.revision = Number(row.revision || 0)
  issueForm.quantity = 2
  issueForm.material = 'PET'
  issueForm.thicknessMm = 0.125
  issueForm.size = ''
  issueForm.dueDate = ''
  issueForm.remark = ''
  issuePending.value = null
  issueVisible.value = true
  await loadIssueContext(row.filmId)
}

/** 出片前只读校准：revision 取主档最新，并带上该菲林号已有申请的未回张数供参考。 */
async function loadIssueContext(filmId: number) {
  try {
    const result: any = await filmLayoutApi.detail(filmId)
    const data = result?.data || {}
    issueForm.revision = Number(data.revision ?? issueForm.revision)
    if (!(data.patterns || []).length) {
      issueVisible.value = false
      ElMessage.warning('该菲林号还没有图案，不能申请出片')
      return
    }
    const artworkId = Number(data.patterns[0].artworkId)
    const requests: any = await printingArtworkApi.listRequests(artworkId)
    const mine: any[] = (requests?.data || []).filter((item: any) => Number(item.filmId) === Number(filmId))
    if (!mine.length) return
    const requested = mine.reduce((sum, item) => sum + Number(item.requestedQuantity || 0), 0)
    const received = mine.reduce((sum, item) => sum + Number(item.receivedQuantity || 0), 0)
    issuePending.value = { requested, received, remaining: requested - received }
  } catch {
    // 未回张数只是参考信息，取不到不阻塞出片
  }
}

async function saveIssue() {
  if (saving.value) return
  if (!issueForm.filmId) return
  if (!issueForm.material.trim() || !issueForm.size.trim() || !issueForm.dueDate)
    return ElMessage.warning('请填写材质、尺寸和期望回片日期')
  saving.value = true
  try {
    await printingArtworkApi.applyFilmRequest(issueForm.filmId, {
      requestId: newFilmRequestId(),
      expectedRevision: issueForm.revision,
      quantity: issueForm.quantity,
      material: issueForm.material.trim(),
      thicknessMm: issueForm.thicknessMm,
      size: issueForm.size.trim(),
      dueDate: issueForm.dueDate,
      remark: issueForm.remark.trim() || undefined,
    })
    issueVisible.value = false
    ElMessage.success('出片申请已提交，等待回片')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '出片申请失败')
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

onMounted(() => {
  readArtworkFilter()
  load()
})

watch(
  () => route.query.artworkId,
  () => {
    readArtworkFilter()
    void load()
  },
)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.pattern-tag { margin: 0 6px 6px 0; }
.muted { color: #909399; font-size: 12px; }
.filter-tip { margin-bottom: 12px; }
.issue-pending { margin-top: 8px; }
.request-form { margin-top: 12px; }
h4 { margin: 16px 0 8px; font-weight: 500; }
</style>
