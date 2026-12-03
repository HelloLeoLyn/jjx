<template>
  <div class="app-container film-records">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="档案编号 / 名称" style="width: 220px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 130px">
            <el-option v-for="item in statusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button type="success" :icon="Plus" v-hasPermi="['engineering:film:edit']" @click="openCreate">新建档案</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="rows" v-loading="loading" border stripe size="small">
        <el-table-column prop="filmNo" label="档案编号" width="150" />
        <el-table-column prop="name" label="名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="kindEnum.getTagProps(row.kind).type">{{ kindEnum.getLabel(row.kind) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="样式数" width="80" align="center">
          <template #default="{ row }">{{ row.styleCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="成员数" width="80" align="center">
          <template #default="{ row }">{{ row.childCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="菲林片数" width="90" align="center">
          <template #default="{ row }"><el-button link type="primary" @click="openCopies(row)">{{ row.copyCount ?? 0 }}</el-button></template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="300" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
            <el-button link type="primary" size="small" v-hasPermi="['engineering:film:edit']" :disabled="row.kind !== 'LEAF'" @click="openEdit(row)">编辑</el-button>
            <el-button link type="success" size="small" v-hasPermi="['engineering:film:edit']" :disabled="!canIssue(row)" @click="openIssue(row)">出片</el-button>
            <el-button link type="warning" size="small" v-hasPermi="['engineering:film:edit']" :disabled="!canReceive(row)" @click="openReceive(row)">回片</el-button>
            <el-button link type="danger" size="small" v-hasPermi="['engineering:film:edit']" :disabled="!row.copyCount" @click="openSplit(row)">拆片</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        style="margin-top: 12px; justify-content: flex-end"
        @current-change="load"
      />
    </el-card>

    <FilmFormDialog
      v-model="formVisible"
      :mode="formMode"
      :film="editFilm"
      :member-options="memberOptions"
      @saved="onFormSaved"
    />

    <el-drawer v-model="detailVisible" title="档案详情" size="620px">
      <template v-if="detail">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="档案编号">{{ detail.filmNo }}</el-descriptions-item>
          <el-descriptions-item label="名称">{{ detail.name || '-' }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ kindEnum.getLabel(detail.kind) }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusEnum.getLabel(detail.status) }}</el-descriptions-item>
          <el-descriptions-item label="设计图">{{ detail.designFileId ? '已上传' : '未上传' }}</el-descriptions-item>
        </el-descriptions>
        <h4>样式（{{ detail.styles?.length || 0 }}）</h4>
        <el-table :data="detail.styles || []" size="small" border>
          <el-table-column prop="styleNo" label="编号" width="140" />
          <el-table-column prop="name" label="名称" />
          <el-table-column prop="colorNo" label="色号" width="100" />
          <el-table-column prop="printSide" label="印法" width="80" />
        </el-table>
        <h4>菲林片（{{ detail.copies?.length || 0 }}）</h4>
        <el-table :data="detail.copies || []" size="small" border>
          <el-table-column prop="copyNo" label="编号" width="140" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">{{ copyStatusEnum.getLabel(row.status) }}</template>
          </el-table-column>
          <el-table-column prop="location" label="位置" />
        </el-table>
        <h4>出片申请（{{ detail.requests?.length || 0 }}）</h4>
        <el-table :data="detail.requests || []" size="small" border>
          <el-table-column prop="requestNo" label="申请单号" width="150" />
          <el-table-column prop="quantity" label="数量" width="80" align="center" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">{{ requestStatusEnum.getLabel(row.status) }}</template>
          </el-table-column>
          <el-table-column prop="dueDate" label="期望日期" width="120" />
        </el-table>
      </template>
    </el-drawer>

    <el-dialog v-model="issueVisible" title="出片申请" width="520px" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="数量" required><el-input-number v-model="issueForm.quantity" :min="1" :max="5000" :precision="0" :step-strictly="true" /></el-form-item>
        <el-form-item label="单位"><el-input v-model="issueForm.unit" readonly /></el-form-item>
        <el-form-item label="期望日期">
          <el-date-picker v-model="issueForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="issueForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="issueVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveIssue">提交申请</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="receiveVisible" title="回片登记" width="min(980px, 96vw)" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="申请单" required>
          <el-select v-model="receiveForm.requestId" style="width: 100%" placeholder="选择未回齐的申请" @change="loadPendingCopies">
            <el-option v-for="request in openRequests" :key="request.requestId" :value="request.requestId" :label="`${request.requestNo}（申请 ${request.quantity}）`" />
          </el-select>
        </el-form-item>
        <el-alert v-if="receiveError" :title="receiveError" type="error" :closable="false" />
        <el-alert v-if="receiveForm.copies.some(copy => copy.legacySnapshotMissing)" title="该历史申请缺少原始内容快照，请核对当前档案后再确认回片。" type="warning" :closable="false" />
        <el-table :data="receiveForm.copies" v-loading="pendingLoading" size="small" border>
          <el-table-column label="本次回片" width="80"><template #default="{ row }"><el-checkbox v-model="row.selected" :disabled="saving" /></template></el-table-column>
          <el-table-column prop="copyNo" label="固定片号" min-width="160" />
          <el-table-column label="位置" min-width="110"><template #default="{ row }"><el-input v-model="row.location" :disabled="saving" placeholder="存放位置" /></template></el-table-column>
          <el-table-column label="尺寸" min-width="110"><template #default="{ row }"><el-input v-model="row.size" :disabled="saving" placeholder="实际尺寸" /></template></el-table-column>
          <el-table-column label="材质" min-width="110"><template #default="{ row }"><el-input v-model="row.material" :disabled="saving" /></template></el-table-column>
          <el-table-column label="厚度(mm)" width="140"><template #default="{ row }"><el-input-number v-model="row.thicknessMm" :disabled="saving" :min="0.001" :precision="3" controls-position="right" style="width:120px" /></template></el-table-column>
        </el-table>
      </el-form>
      <template #footer>
        <el-button @click="receiveVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="pendingLoading || !!receiveError" @click="saveReceive">确认回片</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="splitVisible" title="拆片" width="780px" append-to-body destroy-on-close>
      <el-form label-width="96px">
        <el-form-item label="母片" required>
          <el-select v-model="splitForm.copyId" style="width: 100%" placeholder="选择要拆的实体片">
            <el-option v-for="copy in splittableCopies" :key="copy.copyId" :value="copy.copyId" :label="`${copy.copyNo}（${copyStatusEnum.getLabel(copy.status)}）`" />
          </el-select>
        </el-form-item>
        <el-form-item v-for="(child, index) in splitForm.children" :key="index" :label="`子档案 ${index + 1}`">
          <div class="split-child">
            <el-input v-model="child.name" placeholder="名称（可空）" style="width: 32%" />
            <el-upload :auto-upload="false" :limit="1" :on-change="(file: any) => onSplitDesign(child, file)" :on-remove="() => (child.file = null)" style="margin-left: 8px">
              <el-button size="small">子档案设计图</el-button>
            </el-upload>
            <span v-if="child.file" class="picked">{{ child.file.name }}</span>
            <el-select v-model="child.styleIds" multiple placeholder="分配样式（一个样式只能给一个子档案）" style="width: 100%; margin-top: 6px">
              <el-option v-for="style in assignableStyles(index)" :key="style.styleId" :value="Number(style.styleId)" :label="`${style.styleNo} ${style.name || ''}`" />
            </el-select>
            <el-button link type="danger" style="margin-left: 6px" @click="splitForm.children.splice(index, 1)">删除</el-button>
          </div>
        </el-form-item>
        <el-form-item label=" ">
          <el-button :icon="Plus" @click="splitForm.children.push({ name: '', file: null, styleIds: [] })">加一个子档案</el-button>
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false" show-icon title="子档案设计图必填；一个样式只能分配给一个子档案，未分配的样式留在母档案。" />
      <template #footer>
        <el-button @click="splitVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveSplit">确认拆片</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/** 印刷档案列表（dev-20261202-003）：叶子与组合同一列表；新建/编辑/出片/回片。 */
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi } from '@/api/product/film'
import FilmFormDialog from './components/FilmFormDialog.vue'
import { BizRequestStatusEnum, FilmCopyStatusEnum, FilmKindEnum, FilmRecordStatusEnum } from '@/enums/product/film'

defineOptions({ name: 'FilmRecords' })

const statusEnum = FilmRecordStatusEnum
const kindEnum = FilmKindEnum
const copyStatusEnum = FilmCopyStatusEnum
const requestStatusEnum = BizRequestStatusEnum
const router = useRouter()

function openCopies(row: any) {
  void router.push({ path: '/engineering/film-model-copies', query: { filmId: String(row.filmId), filmNo: row.filmNo } })
}

const keyword = ref('')
const status = ref('')
const loading = ref(false)
const saving = ref(false)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const memberOptions = ref<any[]>([])

const formVisible = ref(false)
const formMode = ref<'create' | 'edit'>('create')
const editFilm = ref<any>(null)

const detailVisible = ref(false)
const detail = ref<any>(null)
const current = ref<any>(null)

const issueVisible = ref(false)
const issueForm = reactive({ quantity: 1, unit: '张', dueDate: '', remark: '' })

const receiveVisible = ref(false)
const receiveForm = reactive({ requestId: undefined as number | undefined, copies: [] as any[] })
const pendingLoading = ref(false), receiveError = ref('')
let receiveGeneration = 0
const operationIds = new Map<string, string>()
function operationFor(kind: string, body: any) {
  const signature = `${kind}:${JSON.stringify(body)}`
  if (!operationIds.has(signature)) operationIds.set(signature, globalThis.crypto?.randomUUID?.() || `film-${Date.now()}-${Math.random().toString(16).slice(2)}`)
  return operationIds.get(signature)!
}
function resetOperations(kind: string) { for (const key of operationIds.keys()) if (key.startsWith(`${kind}:`)) operationIds.delete(key) }
const openRequests = computed<any[]>(() => (detail.value?.requests || []).filter((item: any) => [BizRequestStatusEnum.PENDING.value, BizRequestStatusEnum.PARTIAL.value].includes(item.status)))

async function load() {
  loading.value = true
  try {
    const result: any = await filmModelApi.films({ keyword: keyword.value.trim() || undefined, status: status.value || undefined, pageNum: pageNum.value, pageSize: pageSize.value })
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    rows.value = []
    ElMessage.error(error?.message || '档案加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  status.value = ''
  pageNum.value = 1
  load()
}

async function loadOptions() {
  try {
    const films = await filmModelApi.films({ pageNum: 1, pageSize: 100 })
    memberOptions.value = (((films as any)?.data?.records) || []).filter((film: any) => film.kind === 'LEAF')
  } catch {
    memberOptions.value = []
  }
}

function openCreate() {
  formMode.value = 'create'
  editFilm.value = null
  void loadOptions()
  formVisible.value = true
}

function openEdit(row: any) {
  formMode.value = 'edit'
  editFilm.value = row
  formVisible.value = true
}

async function onFormSaved() {
  await load()
  await loadOptions()
  if (detailVisible.value && current.value) await openDetail(current.value)
}

async function openDetail(row: any) {
  current.value = row
  detail.value = null
  detailVisible.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(row.filmId))
    detail.value = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '档案详情加载失败')
  }
}

/** 写入口可用判定（dev-20261203-002）：权限由 v-hasPermi 控制，这里只看数据状态。
 *  后端未升级时列表没有 subtreeStyleCount/openRequestCount，缺字段时不误禁用，样式与未回申请仍由后端校验兜底。 */
function canIssue(row: any) {
  if (row.status === FilmRecordStatusEnum.DISABLED.value || !row.designFileId) return false
  return row.subtreeStyleCount == null || Number(row.subtreeStyleCount) > 0
}
function canReceive(row: any) {
  if (row.status === FilmRecordStatusEnum.DISABLED.value) return false
  return row.openRequestCount == null || Number(row.openRequestCount) > 0
}

function openIssue(row: any) {
  resetOperations('issue')
  current.value = row
  Object.assign(issueForm, { quantity: 1, unit: '张', dueDate: '', remark: '' })
  issueVisible.value = true
}

async function saveIssue() {
  if (saving.value || !current.value) return
  saving.value = true
  try {
    const body = {
      quantity: issueForm.quantity,
      unit: issueForm.unit.trim() || undefined,
      dueDate: issueForm.dueDate || undefined,
      remark: issueForm.remark.trim() || undefined,
    }
    const response: any = await filmModelApi.issue(Number(current.value.filmId), { ...body, operationId: operationFor('issue', [current.value.filmId, body]) })
    issueVisible.value = false
    ElMessage.success('出片申请已提交')
    if (response?.data?.warnings?.length) ElMessage.warning(response.data.warnings.join('；'))
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '出片申请失败')
  } finally {
    saving.value = false
  }
}

// 拆片：每个子档案各自设计图 + 样式分配（在线裁剪待接入 vue-cropper，先走上传）
const splitVisible = ref(false)
const splitForm = reactive({
  copyId: undefined as number | undefined,
  children: [] as { name: string; file: File | null; styleIds: number[] }[],
})
const splittableCopies = computed(() => (detail.value?.copies || []).filter((copy: any) => [FilmCopyStatusEnum.AVAILABLE.value, FilmCopyStatusEnum.REMAINING.value].includes(copy.status)))
function assignableStyles(index: number) {
  const used = new Set<number>()
  splitForm.children.forEach((child, i) => {
    if (i !== index) child.styleIds.forEach((styleId) => used.add(styleId))
  })
  return (detail.value?.styles || []).filter((style: any) => !used.has(Number(style.styleId)))
}
function onSplitDesign(child: any, file: any) {
  child.file = (file?.raw as File) || null
}
async function openSplit(row: any) {
  resetOperations('split')
  current.value = row
  splitForm.copyId = undefined
  splitForm.children = [{ name: '', file: null, styleIds: [] }]
  splitVisible.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(row.filmId))
    detail.value = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '档案详情加载失败')
  }
}
async function uploadDesign(targetFilmId: number, file: File) {
  const uploaded: any = await attachmentApi.upload(file, 'print_film', targetFilmId)
  return Number(uploaded?.data)
}

async function saveSplit() {
  if (saving.value || !current.value) return
  if (!splitForm.copyId) return ElMessage.warning('请选择母片')
  const children = splitForm.children.filter((child) => child.styleIds.length || child.file)
  if (!children.length) return ElMessage.warning('请至少建一个子档案')
  if (children.some((child) => !child.file)) return ElMessage.warning('每个子档案都要有设计图')
  if (children.some((child) => !child.styleIds.length)) return ElMessage.warning('每个子档案至少分配一个样式')
  const seen = new Set<number>()
  for (const child of children)
    for (const styleId of child.styleIds) {
      if (seen.has(styleId)) return ElMessage.warning('一个样式只能分配给一个子档案')
      seen.add(styleId)
    }
  saving.value = true
  try {
    const payload: { name?: string; designFileId: number; styleIds: number[] }[] = []
    for (const child of children) {
      const designFileId = await uploadDesign(Number(current.value.filmId), child.file as File)
      payload.push({ name: child.name.trim() || undefined, designFileId, styleIds: [...child.styleIds] })
    }
    const copy = splittableCopies.value.find((item: any) => Number(item.copyId) === Number(splitForm.copyId))
    if (!copy) throw new Error('请选择仍可拆片的母片')
    const body = { children: payload, expectedRevision: Number(copy.revision) }
    await filmModelApi.split(Number(current.value.filmId), Number(splitForm.copyId), { ...body, operationId: operationFor('split', [current.value.filmId, splitForm.copyId, body]) })
    splitVisible.value = false
    ElMessage.success('拆片完成')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '拆片失败')
  } finally {
    saving.value = false
  }
}

async function openReceive(row: any) {
  resetOperations('receive')
  const generation = ++receiveGeneration
  current.value = row
  receiveForm.requestId = undefined
  receiveForm.copies = []
  receiveError.value = ''
  detail.value = null
  receiveVisible.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(row.filmId))
    if (generation === receiveGeneration) detail.value = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '档案详情加载失败')
  }
}

async function saveReceive() {
  if (saving.value || pendingLoading.value || receiveError.value || !current.value) return
  if (!receiveForm.requestId) return ElMessage.warning('请选择申请单')
  const copies = receiveForm.copies.filter((copy) => copy.selected)
  if (!copies.length) return ElMessage.warning('请勾选本次实际收到的菲林片')
  saving.value = true
  try {
    const body = { copies: copies.map((copy) => ({ copyId: Number(copy.copyId), expectedRevision: Number(copy.revision), copyNo: copy.copyNo, location: copy.location?.trim() || undefined, size: copy.size?.trim() || undefined, material: copy.material?.trim() || undefined, thicknessMm: copy.thicknessMm || undefined })) }
    await filmModelApi.receive(Number(current.value.filmId), receiveForm.requestId, { ...body, operationId: operationFor('receive', [current.value.filmId, receiveForm.requestId, body]) })
    receiveVisible.value = false
    ElMessage.success('回片已登记')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '回片登记失败')
  } finally {
    saving.value = false
  }
}

async function loadPendingCopies() {
  const generation = ++receiveGeneration
  receiveForm.copies = []; receiveError.value = ''
  if (!current.value || !receiveForm.requestId) return
  pendingLoading.value = true
  try {
    const result: any = await filmModelApi.pendingCopies(Number(current.value.filmId), receiveForm.requestId)
    if (generation !== receiveGeneration || !receiveVisible.value) return
    receiveForm.copies = (result?.data?.copies || []).map((copy: any) => ({ ...copy, selected: false, location: copy.location || '', size: '', material: '', thicknessMm: undefined }))
  } catch (cause) { if (generation === receiveGeneration) receiveError.value = cause instanceof Error ? cause.message : '待回片读取失败' }
  finally { if (generation === receiveGeneration) pendingLoading.value = false }
}
watch(receiveVisible, visible => { if (!visible) { receiveGeneration++; pendingLoading.value = false; receiveForm.copies = [] } })
onBeforeUnmount(() => { receiveGeneration++ })

onMounted(async () => {
  await load()
  await loadOptions()
})
</script>

<style scoped>
.pager { display: flex; justify-content: flex-end; margin-top: 8px; }
.search-card { margin-bottom: 16px; }
.picked { margin-left: 10px; color: #67c23a; font-size: 12px; }
.tag { margin: 0 6px 6px 0; }
.muted { color: #909399; font-size: 12px; }
h4 { margin: 16px 0 8px; font-weight: 500; }

.row-image {
  display: flex;
  align-items: center;
  gap: 4px;
}
.style-actions {
  display: flex;
  gap: 8px;
  margin-top: 6px;
}
</style>
