<template>
  <div class="app-container film-copies">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item v-if="filmId" label="所属档案">
          <el-tag closable @close="clearFilmFilter">{{ filmLabel }}</el-tag>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="片号 / 档案编号 / 名称" style="width: 240px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 130px">
            <el-option v-for="item in statusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button v-hasPermi="['engineering:film:edit']" type="success" :icon="Plus" @click="openIssue()">申请出片</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="rows" v-loading="loading" border stripe size="small">
        <el-table-column prop="copyNo" label="菲林片编号" width="150" />
        <el-table-column prop="filmNo" label="所属档案" width="150" />
        <el-table-column prop="filmName" label="档案名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="菲林版本" width="110" align="center">
          <template #default="{ row }">
            <span v-if="row.filmVersionNo">V{{ row.filmVersionNo }}</span>
            <span v-else-if="row.filmVersionId">#{{ row.filmVersionId }}</span>
            <span v-else>历史</span>
          </template>
        </el-table-column>
        <el-table-column prop="requestNo" label="出片申请号" width="160"><template #default="{ row }">{{ row.requestNo || (row.parentCopyId ? '拆片生成' : '-') }}</template></el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="location" label="存放位置" min-width="140" show-overflow-tooltip />
        <el-table-column label="覆盖样式" width="100" align="center">
          <template #default="{ row }">{{ row.styleCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="操作" width="360" fixed="right"><template #default="{ row }">
          <el-button link type="primary" @click="openTimeline(Number(row.copyId))">完整履历</el-button>
          <el-button v-if="row.status === statusEnum.REQUESTED.value && row.requestId" v-hasPermi="['engineering:film:edit']" link type="warning" :disabled="acting !== null" @click="openReceive(row)">回片</el-button>
          <el-button v-if="canEditCopy(row)" v-hasPermi="['engineering:film:edit']" link type="primary" :disabled="acting !== null" @click="openEditCopy(row)">资料编辑</el-button>
          <el-button v-if="[statusEnum.AVAILABLE.value, statusEnum.REMAINING.value].includes(row.status)" v-hasPermi="['engineering:film:edit']" link type="danger" :disabled="acting !== null" @click="openSplit(row)">拆片</el-button>
          <el-button v-if="row.status === statusEnum.REQUESTED.value" v-hasPermi="['engineering:film:edit']" link type="warning" :disabled="acting !== null" @click="changeState(row, actions.CANCEL.value)">取消申请</el-button>
          <el-button v-if="[statusEnum.AVAILABLE.value, statusEnum.REMAINING.value].includes(row.status)" v-hasPermi="['engineering:film:edit']" link :disabled="acting !== null" @click="changeState(row, actions.ARCHIVE.value)">封存</el-button>
          <el-button v-if="[statusEnum.AVAILABLE.value, statusEnum.REMAINING.value, statusEnum.EXHAUSTED.value, statusEnum.ARCHIVED.value].includes(row.status)" v-hasPermi="['engineering:film:edit']" link type="danger" :disabled="acting !== null" @click="changeState(row, actions.DESTROY.value)">销毁</el-button>
        </template></el-table-column>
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
    <el-dialog :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" v-model="issueVisible" title="出片申请" width="520px" append-to-body>
      <el-form label-width="96px" :disabled="saving">
        <el-form-item label="所属档案" required>
          <el-select v-model="issueForm.filmId" filterable remote :remote-method="searchIssueFilms" :loading="issueOptionsLoading" placeholder="搜索档案编号 / 名称" style="width:100%" @change="selectIssueFilm">
            <el-option v-for="film in issueOptions" :key="film.filmId" :value="Number(film.filmId)" :label="`${film.filmNo} ${film.name || ''}`" :disabled="!canIssue(film)" />
          </el-select>
          <el-pagination small :current-page="issuePage" :page-size="20" :total="issueTotal" layout="prev, pager, next" @current-change="loadIssueFilms" />
        </el-form-item>
        <el-form-item v-if="issueVersions.length" label="菲林版本">
          <el-select v-model="issueForm.versionId" clearable placeholder="不指定（按档案全部样式）" style="width:100%" :disabled="saving || issueVersionLoading" @change="selectIssueVersion">
            <el-option v-for="version in issueVersions" :key="version.versionId" :value="Number(version.versionId)" :label="`V${version.versionNo} · ${versionStatusEnum.getLabel(version.status)}`" :disabled="version.status === versionStatusEnum.DRAFT.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="issueForm.versionId" label="版本样式" required>
          <div v-loading="issueVersionLoading" class="version-styles">
            <el-checkbox-group v-model="issueForm.styleIds" :disabled="saving">
              <el-checkbox v-for="style in issueVersionStyles" :key="style.styleId" :value="Number(style.styleId)">{{ style.styleNo }} {{ style.name || '' }}</el-checkbox>
            </el-checkbox-group>
            <span v-if="!issueVersionStyles.length && !issueVersionLoading" class="muted">该版本没有可出片样式</span>
          </div>
        </el-form-item>
        <el-form-item label="数量" required><el-input-number v-model="issueForm.quantity" :min="1" :max="5000" :precision="0" :step-strictly="true" /></el-form-item>
        <el-form-item label="单位"><el-input v-model="issueForm.unit" readonly /></el-form-item>
        <el-form-item label="期望日期">
          <el-date-picker v-model="issueForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="issueForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="issueVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveIssue">提交申请</el-button>
      </template>
    </el-dialog>

    <el-dialog :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" v-model="receiveVisible" title="回片登记" width="min(980px, 96vw)" append-to-body>
      <el-form label-width="96px" :disabled="saving">
        <el-form-item label="所属档案"><span>{{ current?.filmNo || current?.filmId }}</span></el-form-item>
        <el-form-item label="申请单"><span>{{ current?.requestNo || receiveForm.requestId }}</span></el-form-item>
        <el-alert v-if="receiveError" :title="receiveError" type="error" :closable="false" />
        <el-alert v-if="receiveForm.copies.some(copy => copy.legacySnapshotMissing)" title="该历史申请缺少原始内容快照，请核对当前档案后再确认回片。" type="warning" :closable="false" />
        <el-table :data="receiveForm.copies" v-loading="pendingLoading" size="small" border>
          <el-table-column label="本次回片" width="80"><template #default="{ row }"><el-checkbox v-model="row.selected" :disabled="saving" /></template></el-table-column>
          <el-table-column prop="copyNo" label="固定片号" min-width="160" />
          <el-table-column label="位置" min-width="150"><template #default="{ row }"><StorageLocationSelect v-model="row.location" :candidates="locationCandidates" :maxlength="200" :disabled="saving" placeholder="如 FL-B3-12（柜-抽屉-袋）" /></template></el-table-column>
          <el-table-column label="尺寸（长 × 宽，mm）" min-width="310">
            <template #default="{ row }">
              <div style="display: flex; align-items: center; gap: 6px">
                <el-input-number v-model="row.lengthMm" :disabled="saving" :controls="false" placeholder="长" aria-label="回片长度（mm）" style="width: 120px" />
                <span>×</span>
                <el-input-number v-model="row.widthMm" :disabled="saving" :controls="false" placeholder="宽" aria-label="回片宽度（mm）" style="width: 120px" />
                <span>mm</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="材质" min-width="110"><template #default="{ row }"><el-input v-model="row.material" :disabled="saving" /></template></el-table-column>
          <el-table-column label="厚度(mm)" width="140"><template #default="{ row }"><el-input-number v-model="row.thicknessMm" :disabled="saving" :min="0.001" :precision="3" controls-position="right" style="width:120px" /></template></el-table-column>
        </el-table>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="receiveVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="pendingLoading || !!receiveError" @click="saveReceive">确认回片</el-button>
      </template>
    </el-dialog>

    <el-dialog :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" v-model="splitVisible" title="拆片" width="780px" append-to-body destroy-on-close>
      <el-form label-width="96px" :disabled="saving || splitLoading || !!splitError">
        <el-form-item label="母片"><span>{{ current?.copyNo }}</span></el-form-item>
        <el-alert v-if="splitError" :title="splitError" type="error" :closable="false" />
        <el-alert v-if="splitLegacy" title="母片缺少历史内容快照，请核对当前档案后再拆片。" type="warning" :closable="false" />
        <el-form-item v-for="(child, index) in splitForm.children" :key="index" :label="`子档案 ${index + 1}`">
          <div class="split-child">
            <el-input v-model="child.name" placeholder="名称（可空）" style="width: 32%" />
            <el-upload :auto-upload="false" :limit="1" :on-change="(file: any) => onSplitDesign(child, file)" :on-remove="() => { child.file = null; child.designFileId = undefined }" style="margin-left: 8px">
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
        <el-button :disabled="saving" @click="splitVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="splitLoading || !!splitError" @click="saveSplit">确认拆片</el-button>
      </template>
    </el-dialog>
    <el-dialog :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" v-model="editVisible" title="菲林片资料编辑" width="540px" append-to-body>
      <el-alert v-if="editError" :title="editError" type="error" :closable="false" />
      <el-form v-loading="editLoading" label-width="100px" :disabled="saving || editLoading || !!editError">
        <el-form-item label="片号"><span>{{ editCopy?.copyNo }}</span></el-form-item>
        <el-form-item label="存放位置"><StorageLocationSelect v-model="editForm.location" :candidates="locationCandidates" :maxlength="200" placeholder="如 FL-B3-12（柜-抽屉-袋）" /></el-form-item>
        <el-form-item label="尺寸"><el-input v-model="editForm.size" maxlength="100" /></el-form-item>
        <el-form-item label="材质"><el-input v-model="editForm.material" maxlength="200" /></el-form-item>
        <el-form-item label="厚度(mm)"><el-input-number v-model="editForm.thicknessMm" :min="0.001" :max="9999999.999" :precision="3" /></el-form-item>
        <el-form-item label="修改原因" required><el-input v-model="editForm.reason" type="textarea" maxlength="300" show-word-limit /></el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="editLoading || !!editError" @click="saveEditCopy">保存资料</el-button>
      </template>
    </el-dialog>
    <FilmCopyTimeline v-model="timelineVisible" :copy-id="timelineId" @navigate="openTimeline" />
  </div>
</template>

<script setup lang="ts">
/** 实体底片统一实物操作入口：申请、回片、资料维护、拆片及生命周期履历。 */
import { computed, onActivated, onBeforeUnmount, onDeactivated, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { filmModelApi, filmVersionApi } from '@/api/product/film'
import { FilmCopyStatusEnum, FilmRecordStatusEnum, FilmVersionStatusEnum, FilmCopyActionEnum as actions } from '@/enums/product/film'
import { attachmentApi } from '@/api/system/attachment'
import FilmCopyTimeline from '@/components/printing/FilmCopyTimeline.vue'
import StorageLocationSelect from '@/components/StorageLocationSelect.vue'

defineOptions({ name: 'FilmCopies' })

const statusEnum = FilmCopyStatusEnum
const versionStatusEnum = FilmVersionStatusEnum
const route = useRoute(), router = useRouter()
const filmId = ref<number | undefined>()
const filmLabel = ref('')
const keyword = ref('')
const status = ref('')
const loading = ref(false)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
/** 菲林片最近存放位置（任务码 dev-20261212-008）：后端去重倒序，组件内再归一化去重截 10 条；保存成功后刷新。 */
const locationCandidates = ref<string[]>([])
async function loadLocationCandidates() {
  try { locationCandidates.value = (await filmModelApi.copyLocations()).data || [] } catch { locationCandidates.value = [] }
}
const acting = ref<number | null>(null), timelineVisible = ref(false), timelineId = ref<number | null>(null)
const saving = ref(false)
const current = ref<any>(null), detail = ref<any>(null)
const issueVisible = ref(false)
const issueForm = reactive({
  filmId: undefined as number | undefined,
  versionId: undefined as number | undefined,
  styleIds: [] as number[],
  quantity: 1,
  unit: '张',
  dueDate: '',
  remark: '',
})
const issueVersions = ref<any[]>([]), issueVersionStyles = ref<any[]>([]), issueVersionLoading = ref(false)
let issueVersionGeneration = 0
/** 版本列表按档案读取；样式与版本身份由版本详情提供，避免拿当前档案样式冒充历史版本。 */
async function loadIssueVersions(filmId?: number) {
  const generation = ++issueVersionGeneration
  issueVersions.value = []; issueVersionStyles.value = []
  issueForm.versionId = undefined; issueForm.styleIds = []
  if (!filmId) return
  issueVersionLoading.value = true
  try {
    const response: any = await filmModelApi.versionsByFilm(Number(filmId))
    if (generation === issueVersionGeneration) issueVersions.value = response?.data || []
  } catch {
    if (generation === issueVersionGeneration) issueVersions.value = []
  } finally {
    if (generation === issueVersionGeneration) issueVersionLoading.value = false
  }
}
async function selectIssueVersion(versionId?: number) {
  issueForm.styleIds = []; issueVersionStyles.value = []
  if (!versionId) return
  const version = issueVersions.value.find(row => Number(row.versionId) === Number(versionId))
  if (!version) return
  const generation = ++issueVersionGeneration
  issueVersionLoading.value = true
  try {
    const response: any = await filmVersionApi.detail(Number(version.productId), Number(versionId))
    if (generation !== issueVersionGeneration) return
    issueVersionStyles.value = (response?.data?.content?.styles || []) as any[]
    issueForm.styleIds = issueVersionStyles.value.map((style: any) => Number(style.styleId))
  } catch (cause) {
    if (generation === issueVersionGeneration) ElMessage.error(cause instanceof Error ? cause.message : '版本样式读取失败')
  } finally {
    if (generation === issueVersionGeneration) issueVersionLoading.value = false
  }
}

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

let loadGeneration = 0, inactive = false
function openTimeline(id: number) { timelineId.value = id; timelineVisible.value = true }
async function changeState(row: any, action: string) {
  if (acting.value !== null) return
  let reason = ''
  try { const answer = await ElMessageBox.prompt('请填写原因；这次变化会保留在菲林片履历中。', actions.getLabel(action), { inputType: 'textarea', inputValidator: (value: string) => !!value?.trim() && value.trim().length <= 300 || '原因必填且不超过300字' }); reason = answer.value.trim() } catch { return }
  const signature = JSON.stringify([row.copyId, row.revision, action, reason])
  if (!operationIds.has(signature)) operationIds.set(signature, globalThis.crypto?.randomUUID?.() || `copy-${Date.now()}-${Math.random().toString(16).slice(2)}`)
  acting.value = Number(row.copyId)
  try { await filmModelApi.copyAction(Number(row.copyId), { action, expectedRevision: Number(row.revision), reason, operationId: operationIds.get(signature)! }); ElMessage.success('菲林片状态已更新'); await load() }
  catch (cause) { ElMessage.error(cause instanceof Error ? cause.message : '操作失败，请刷新后重试') }
  finally { acting.value = null }
}

/** 申请出片的档案条件；权限由 v-hasPermi 控制，后端仍在事务内校验。 */
function canIssue(row: any) {
  if (row.status === FilmRecordStatusEnum.DISABLED.value || !row.designFileId) return false
  return row.subtreeStyleCount == null || Number(row.subtreeStyleCount) > 0
}
const issueFilms = ref<any[]>([]), issueSelectedFilm = ref<any>(null)
const issueOptionsLoading = ref(false), issuePage = ref(1), issueTotal = ref(0), issueKeyword = ref('')
let issueGeneration = 0, issueSelectionGeneration = 0
const issueOptions = computed(() => issueSelectedFilm.value && !issueFilms.value.some(film => Number(film.filmId) === Number(issueSelectedFilm.value.filmId))
  ? [issueSelectedFilm.value, ...issueFilms.value] : issueFilms.value)
async function loadIssueFilms(page = 1) {
  const generation = ++issueGeneration
  issueOptionsLoading.value = true
  try {
    const response: any = await filmModelApi.films({ keyword: issueKeyword.value || undefined, pageNum: page, pageSize: 20 })
    if (generation !== issueGeneration || !issueVisible.value) return
    issueFilms.value = response?.data?.records || []
    issueTotal.value = Number(response?.data?.total || 0)
    issuePage.value = page
  } catch (cause) {
    if (generation === issueGeneration && issueVisible.value) ElMessage.error(cause instanceof Error ? cause.message : '档案读取失败')
  } finally { if (generation === issueGeneration) issueOptionsLoading.value = false }
}
function searchIssueFilms(word: string) { issueKeyword.value = word.trim(); void loadIssueFilms(1) }
function selectIssueFilm(id: number) {
  issueSelectionGeneration++
  issueSelectedFilm.value = issueOptions.value.find(film => Number(film.filmId) === Number(id)) || null
  void loadIssueVersions(Number(id))
}
async function openIssue(row?: any) {
  resetOperations('issue')
  Object.assign(issueForm, { filmId: row?.filmId ?? filmId.value, versionId: undefined, styleIds: [], quantity: 1, unit: '张', dueDate: '', remark: '' })
  issueSelectedFilm.value = row || null
  issueFilms.value = []; issueKeyword.value = ''
  issueVisible.value = true
  void loadIssueVersions(issueForm.filmId)
  const selectedId = issueForm.filmId
  const generation = ++issueSelectionGeneration
  void loadIssueFilms(1)
  if (selectedId && !row) {
    try {
      const response: any = await filmModelApi.filmDetail(Number(selectedId))
      if (issueVisible.value && generation === issueSelectionGeneration && issueForm.filmId === selectedId) issueSelectedFilm.value = response?.data || null
    } catch (cause) { if (issueVisible.value && generation === issueSelectionGeneration) ElMessage.error(cause instanceof Error ? cause.message : '档案读取失败') }
  }
}
watch(issueVisible, visible => {
  if (!visible) {
    issueGeneration++; issueSelectionGeneration++; issueVersionGeneration++
    issueOptionsLoading.value = false
    issueVersions.value = []; issueVersionStyles.value = []
  }
})

async function saveIssue() {
  if (saving.value) return
  if (!issueForm.filmId) return ElMessage.warning('请选择所属档案')
  saving.value = true
  try {
  const body = {
      quantity: issueForm.quantity,
      unit: issueForm.unit.trim() || undefined,
      dueDate: issueForm.dueDate || undefined,
      remark: issueForm.remark.trim() || undefined,
    }
    const styleIds = [...issueForm.styleIds].sort((left, right) => left - right)
    if (issueForm.versionId && !styleIds.length) return ElMessage.warning('按版本出片至少要选择一个样式')
    const response: any = issueForm.versionId
      ? await filmModelApi.issueVersion(Number(issueForm.filmId), Number(issueForm.versionId), { ...body, styleIds, operationId: operationFor('issue', [issueForm.filmId, issueForm.versionId, body, styleIds]) })
      : await filmModelApi.issue(Number(issueForm.filmId), { ...body, operationId: operationFor('issue', [issueForm.filmId, body]) })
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
  children: [] as { name: string; file: File | null; styleIds: number[]; designFileId?: number }[],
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
  child.designFileId = undefined
}
const splitLoading = ref(false), splitError = ref(''), splitLegacy = ref(false)
let splitGeneration = 0
async function openSplit(row: any) {
  resetOperations('split')
  const generation = ++splitGeneration
  current.value = row
  detail.value = null
  splitForm.copyId = Number(row.copyId)
  splitForm.children = [{ name: '', file: null, styleIds: [] }]
  splitError.value = ''; splitLegacy.value = false; splitLoading.value = true
  splitVisible.value = true
  try {
    const response: any = await filmModelApi.copyTimeline(Number(row.copyId))
    const copy = response?.data
    if (!copy || ![FilmCopyStatusEnum.AVAILABLE.value, FilmCopyStatusEnum.REMAINING.value].includes(copy.status)) throw new Error('母片已变化，请刷新后选择可用的菲林片')
    let styles = copy.contentSnapshot?.styles
    if (!styles) {
      const film: any = await filmModelApi.filmDetail(Number(row.filmId))
      styles = film?.data?.styles || []
    }
    if (generation !== splitGeneration || !splitVisible.value) return
    splitLegacy.value = !!copy.legacySnapshotMissing
    const covered = new Set((copy.styleIds || []).map(Number))
    detail.value = { copies: [copy], styles: styles.filter((style: any) => covered.has(Number(style.styleId))) }
  } catch (cause) { if (generation === splitGeneration && splitVisible.value) splitError.value = cause instanceof Error ? cause.message : '母片读取失败' }
  finally { if (generation === splitGeneration) splitLoading.value = false }
}
watch(splitVisible, visible => { if (!visible) { splitGeneration++; splitLoading.value = false } })
async function uploadDesign(targetFilmId: number, file: File) {
  const uploaded: any = await attachmentApi.upload(file, 'print_film', targetFilmId)
  return Number(uploaded?.data)
}

async function saveSplit() {
  if (saving.value || splitLoading.value || splitError.value || !current.value) return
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
      const designFileId = child.designFileId || await uploadDesign(Number(current.value.filmId), child.file as File)
      child.designFileId = designFileId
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
  current.value = row
  receiveForm.requestId = Number(row.requestId)
  receiveForm.copies = []
  receiveError.value = ''
  receiveVisible.value = true
  void loadLocationCandidates()
  await loadPendingCopies()
}

async function saveReceive() {
  if (saving.value || pendingLoading.value || receiveError.value || !current.value) return
  if (!receiveForm.requestId) return ElMessage.warning('请选择申请单')
  const copies = receiveForm.copies.filter((copy) => copy.selected)
  if (!copies.length) return ElMessage.warning('请勾选本次实际收到的菲林片')
  for (const copy of copies) {
    const hasLength = copy.lengthMm != null
    const hasWidth = copy.widthMm != null
    if (hasLength || hasWidth) {
      if (!hasLength || !hasWidth || !Number.isFinite(copy.lengthMm) || !Number.isFinite(copy.widthMm)
          || copy.lengthMm <= 0 || copy.widthMm <= 0) {
        return ElMessage.warning('尺寸请同时填写大于0的长和宽，单位为mm')
      }
    }
    copy.size = hasLength ? `${copy.lengthMm} × ${copy.widthMm} mm` : ''
  }
  saving.value = true
  try {
    const body = { copies: copies.map((copy) => ({ copyId: Number(copy.copyId), expectedRevision: Number(copy.revision), copyNo: copy.copyNo, location: copy.location?.trim() || undefined, size: copy.size?.trim() || undefined, material: copy.material?.trim() || undefined, thicknessMm: copy.thicknessMm || undefined })) }
    await filmModelApi.receive(Number(current.value.filmId), receiveForm.requestId, { ...body, operationId: operationFor('receive', [current.value.filmId, receiveForm.requestId, body]) })
    receiveVisible.value = false
    ElMessage.success('回片已登记')
    await loadLocationCandidates()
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
    receiveForm.copies = (result?.data?.copies || []).map((copy: any) => ({ ...copy, selected: Number(copy.copyId) === Number(current.value?.copyId), location: copy.location || '', size: '', lengthMm: undefined, widthMm: undefined, material: '', thicknessMm: undefined }))
  } catch (cause) { if (generation === receiveGeneration) receiveError.value = cause instanceof Error ? cause.message : '待回片读取失败' }
  finally { if (generation === receiveGeneration) pendingLoading.value = false }
}
watch(receiveVisible, visible => { if (!visible) { receiveGeneration++; pendingLoading.value = false; receiveForm.copies = [] } })
onBeforeUnmount(() => { receiveGeneration++; splitGeneration++; issueGeneration++; issueSelectionGeneration++; editGeneration++ })

async function load() {
  const generation = ++loadGeneration
  loading.value = true
  try {
    const result: any = await filmModelApi.copies({ keyword: keyword.value.trim() || undefined, status: status.value || undefined, filmId: filmId.value, pageNum: pageNum.value, pageSize: pageSize.value })
    if (generation !== loadGeneration) return
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    if (generation !== loadGeneration) return
    rows.value = []
    ElMessage.error(error?.message || '菲林片加载失败')
  } finally {
    if (generation === loadGeneration) loading.value = false
  }
}

const editVisible = ref(false), editLoading = ref(false), editError = ref(''), editCopy = ref<any>(null)
const editForm = reactive({ location: '', size: '', material: '', thicknessMm: undefined as number | undefined, reason: '', expectedRevision: 0 })
let editGeneration = 0
function canEditCopy(row: any) {
  return [FilmCopyStatusEnum.AVAILABLE.value, FilmCopyStatusEnum.REMAINING.value, FilmCopyStatusEnum.EXHAUSTED.value, FilmCopyStatusEnum.ARCHIVED.value].includes(row.status)
}
async function openEditCopy(row: any) {
  resetOperations('metadata')
  const generation = ++editGeneration
  editCopy.value = row; editError.value = ''; editLoading.value = true; editVisible.value = true
  void loadLocationCandidates()
  Object.assign(editForm, { location: '', size: '', material: '', thicknessMm: undefined, reason: '', expectedRevision: 0 })
  try {
    const response: any = await filmModelApi.copyTimeline(Number(row.copyId))
    if (generation !== editGeneration || !editVisible.value) return
    const copy = response?.data
    if (!copy || !canEditCopy(copy)) throw new Error('只有已回片且未销毁的菲林片可以维护资料')
    editCopy.value = copy
    Object.assign(editForm, { location: copy.location || '', size: copy.size || '', material: copy.material || '', thicknessMm: copy.thicknessMm == null ? undefined : Number(copy.thicknessMm), expectedRevision: Number(copy.revision) })
  } catch (cause) { if (generation === editGeneration && editVisible.value) editError.value = cause instanceof Error ? cause.message : '菲林片资料读取失败' }
  finally { if (generation === editGeneration) editLoading.value = false }
}
async function saveEditCopy() {
  if (saving.value || editLoading.value || editError.value || !editCopy.value) return
  if (!editForm.reason.trim()) return ElMessage.warning('请填写修改原因')
  const body = { location: editForm.location.trim(), size: editForm.size.trim(), material: editForm.material.trim(), thicknessMm: editForm.thicknessMm ?? null, reason: editForm.reason.trim(), expectedRevision: editForm.expectedRevision }
  saving.value = true
  try {
    await filmModelApi.updateCopyMetadata(Number(editCopy.value.copyId), { ...body, operationId: operationFor('metadata', [editCopy.value.copyId, body]) })
    editVisible.value = false
    ElMessage.success('菲林片资料已更新')
    await loadLocationCandidates()
    await load()
  } catch (cause) { ElMessage.error(cause instanceof Error ? cause.message : '资料保存失败，请刷新后重试') }
  finally { saving.value = false }
}
watch(editVisible, visible => { if (!visible) { editGeneration++; editLoading.value = false } })

function reset() {
  keyword.value = ''
  status.value = ''
  pageNum.value = 1
  if (route.query.filmId != null) clearFilmFilter()
  else void load()
}

function clearFilmFilter() {
  const query = { ...route.query }
  delete query.filmId
  delete query.filmNo
  void router.replace({ path: route.path, query })
}

function applyRouteFilter() {
  if (inactive || route.path !== '/engineering/film-model-copies') return
  const id = Number(route.query.filmId)
  filmId.value = Number.isSafeInteger(id) && id > 0 ? id : undefined
  filmLabel.value = typeof route.query.filmNo === 'string' ? route.query.filmNo : `档案 ${id}`
  keyword.value = ''
  status.value = ''
  pageNum.value = 1
  void load()
  void loadLocationCandidates()
}

watch(() => [route.path, route.query.filmId, route.query.filmNo], applyRouteFilter, { immediate: true })
onDeactivated(() => { inactive = true; loadGeneration++; issueVisible.value = false; receiveVisible.value = false; splitVisible.value = false; editVisible.value = false })
onActivated(() => { if (inactive) { inactive = false; applyRouteFilter() } })
onBeforeUnmount(() => { loadGeneration++ })
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.picked { margin-left: 10px; color: #67c23a; font-size: 12px; }
</style>
