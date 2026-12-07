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
        <el-table-column label="操作" width="360" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
            <el-button link type="primary" size="small" v-hasPermi="['engineering:film:view']" @click="openVersions(row)">版本</el-button>
            <el-button
              link
              type="primary"
              size="small"
              v-hasPermi="['engineering:film:edit']"
              :disabled="row.kind !== kindEnum.LEAF.value || row.status !== statusEnum.ACTIVE.value"
              @click="openColorWizard(row)"
            >
              改色
            </el-button>
            <el-button link type="primary" size="small" v-hasPermi="['engineering:film:edit']" :disabled="row.kind !== kindEnum.LEAF.value" @click="openEdit(row)">编辑</el-button>
            <el-button link type="warning" size="small" v-hasPermi="['engineering:film:edit']" @click="toggleStatus(row)">
              {{ row.status === statusEnum.DISABLED.value ? '启用' : '停用' }}
            </el-button>
            <el-button link type="danger" size="small" v-hasPermi="['engineering:film:edit']" :loading="removingId === Number(row.filmId)" @click="removeFilm(row)">删除</el-button>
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

    <FilmVersionDrawer v-model="versionVisible" :film-id="versionFilm?.filmId" :film-no="versionFilm?.filmNo" />

    <FilmColorChangeWizard v-model="colorWizardVisible" :film="colorWizardFilm" @saved="onColorWizardSaved" />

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
  </div>
</template>

<script setup lang="ts">
/** 印刷档案列表（dev-20261202-003）：叶子与组合同一列表；实物操作统一进入实体底片页。 */
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { filmModelApi } from '@/api/product/film'
import FilmFormDialog from './components/FilmFormDialog.vue'
import FilmVersionDrawer from './components/FilmVersionDrawer.vue'
import FilmColorChangeWizard from './components/FilmColorChangeWizard.vue'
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
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const memberOptions = ref<any[]>([])

const removingId = ref<number | null>(null)
const formVisible = ref(false)
const formMode = ref<'create' | 'edit'>('create')
const editFilm = ref<any>(null)

const detailVisible = ref(false)
const detail = ref<any>(null)
const current = ref<any>(null)

/** 版本入口：版本主档按产品唯一，产品由档案关联样式在抽屉内反查（dev-20261207-009）。 */
const versionVisible = ref(false)
const versionFilm = ref<any>(null)

/** 改色向导：只对已启用的单图案档案开放；规则不允许原地改，必须新建样式 + 新版本（dev-20261207-013）。 */
const colorWizardVisible = ref(false)
const colorWizardFilm = ref<any>(null)

function openVersions(row: any) {
  versionFilm.value = row
  versionVisible.value = true
}

function openColorWizard(row: any) {
  colorWizardFilm.value = row
  colorWizardVisible.value = true
}

async function onColorWizardSaved() {
  await load()
  await loadOptions()
}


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
    memberOptions.value = (((films as any)?.data?.records) || []).filter((film: any) => film.kind === FilmKindEnum.LEAF.value)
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

/** 删除：只在无任何引用时由后端放行；有引用时退回 409，前端原样提示原因（dev-20261205-003）。 */
async function removeFilm(row: any) {
  if (removingId.value) return
  try {
    await ElMessageBox.confirm(
      `确定删除档案「${row.filmNo}」？仅在无菲林片、出片申请、工艺路线等引用时可删除，删除后不可恢复。`,
      '删除档案',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  removingId.value = Number(row.filmId)
  try {
    await filmModelApi.deleteFilm(Number(row.filmId), Number(row.revision ?? 0))
    ElMessage.success('档案已删除')
    if (rows.value.length === 1 && pageNum.value > 1) pageNum.value -= 1
    await load()
    await loadOptions()
  } catch (error: any) {
    ElMessage.error(error?.message || '档案删除失败')
  } finally {
    removingId.value = null
  }
}

/** 停用/启用：只改状态并留痕，已有片与引用保留；停用后不再作为新绑定候选。 */
async function toggleStatus(row: any) {
  const disable = row.status !== statusEnum.DISABLED.value
  let reason = ''
  try {
    const answer = await ElMessageBox.prompt(
      disable ? '停用后不再作为新绑定候选，已有菲林片和引用保留。请填写原因（可空）。' : '启用后档案恢复为正常状态。请填写原因（可空）。',
      disable ? '停用档案' : '启用档案',
      {
        inputType: 'textarea',
        inputValidator: (value: string) => (value || '').length <= 300 || '原因不超过300字',
        confirmButtonText: disable ? '停用' : '启用',
        cancelButtonText: '取消',
      },
    )
    reason = (answer.value || '').trim()
  } catch {
    return
  }
  try {
    await filmModelApi.changeFilmStatus(Number(row.filmId), {
      target: disable ? statusEnum.DISABLED.value : statusEnum.ACTIVE.value,
      expectedRevision: Number(row.revision ?? 0),
      reason,
    })
    ElMessage.success(disable ? '档案已停用' : '档案已启用')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '档案状态更新失败')
  }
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
onMounted(async () => {
  await load()
  await loadOptions()
})
</script>

<style scoped>
.pager { display: flex; justify-content: flex-end; margin-top: 8px; }
.search-card { margin-bottom: 16px; }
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
