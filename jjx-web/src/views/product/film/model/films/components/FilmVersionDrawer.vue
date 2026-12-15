<template>
  <el-drawer
    v-model="visible"
    :title="drawerTitle"
    size="min(1080px, 96vw)"
    append-to-body
    destroy-on-close
  >
    <div v-loading="filmLoading || loading" class="film-version-drawer">
      <el-alert v-if="error" type="error" :closable="false" show-icon :title="error">
        <template #default>
          <el-button size="small" @click="prepare">重试</el-button>
        </template>
      </el-alert>

      <template v-else>
        <div class="identity">
          <strong>{{ filmNo || '当前档案' }}</strong>
          <span v-if="productLabel" class="muted">{{ productLabel }}</span>
        </div>

        <el-alert
          v-if="noMaster"
          type="warning"
          :closable="false"
          show-icon
          title="产品尚未建立菲林主档，建立后即可创建第一份草稿版本。"
        >
          <template #default>
            <el-button
              type="primary"
              size="small"
              v-hasPermi="['engineering:film:edit']"
              :loading="creatingMaster"
              @click="createMaster"
            >
              建立菲林主档
            </el-button>
          </template>
        </el-alert>

        <template v-else>
          <div class="toolbar">
            <span class="muted">主档 revision {{ master?.revision ?? '-' }}</span>
            <div class="toolbar-actions">
              <el-button size="small" :icon="Refresh" @click="refresh">刷新</el-button>
              <el-button
                v-if="!editing"
                type="primary"
                size="small"
                v-hasPermi="['engineering:film:edit']"
                :icon="Plus"
                :disabled="!master"
                @click="startCreate"
              >
                新建草稿
              </el-button>
            </div>
          </div>

          <el-card v-if="editing" shadow="never" class="draft-card">
            <template #header>
              <span>{{ form.versionId ? `修改草稿 V${form.versionNo}` : '新建草稿' }}</span>
            </template>
            <el-form label-width="110px">
              <el-form-item label="设计来源">
                <el-select
                  v-model="form.sourceFilmId"
                  clearable
                  filterable
                  placeholder="不指定（可选）"
                  style="width: 100%"
                  @change="onSourceFilmChange"
                >
                  <el-option
                    v-for="film in sourceFilms"
                    :key="film.filmId"
                    :value="film.filmId"
                    :label="`${film.filmNo} ${film.name || ''}`"
                  />
                </el-select>
                <div class="muted">选择档案后只能挑选该档案关联的样式；清除后可挑选产品全部启用样式。</div>
              </el-form-item>
              <el-form-item label="样式">
                <el-select
                  v-model="selectedStyleIds"
                  multiple
                  filterable
                  collapse-tags
                  :multiple-limit="100"
                  placeholder="选择 1–100 个启用样式"
                  style="width: 100%"
                >
                  <el-option
                    v-for="style in visibleStyles"
                    :key="style.styleId"
                    :value="Number(style.styleId)"
                    :label="`${style.styleNo} ${style.name}`"
                    :disabled="style.status !== styleStatusEnum.ACTIVE.value"
                  />
                </el-select>
                <div class="muted">
                  只能选择已启用样式；已选 {{ selectedStyleIds.length }} 个（上限 100）。
                  <span v-if="optionsHint">{{ optionsHint }}</span>
                </div>
              </el-form-item>
              <el-alert v-if="formError" type="error" :closable="false" show-icon :title="formError" />
              <div class="form-actions">
                <el-button @click="cancelEdit">取消</el-button>
                <el-button
                  type="primary"
                  :loading="saving"
                  v-hasPermi="['engineering:film:edit']"
                  @click="saveDraft"
                >
                  保存草稿
                </el-button>
              </div>
            </el-form>
          </el-card>

          <el-alert v-if="actionError" type="error" :closable="false" show-icon :title="actionError" />

          <el-table
            :data="versions"
            size="small"
            border
            stripe
            empty-text="还没有菲林版本，点击「新建草稿」开始"
            @row-click="openVersion"
          >
            <el-table-column label="版本号" width="90">
              <template #default="{ row }">V{{ row.versionNo }}</template>
            </el-table-column>
            <el-table-column label="状态" width="110" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="versionStatusEnum.getTagProps(row.status).type">
                  {{ versionStatusEnum.getLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="样式数" width="80" align="center">
              <template #default="{ row }">{{ row.styleCount ?? '—' }}</template>
            </el-table-column>
            <el-table-column prop="createBy" label="创建人" width="110" />
            <el-table-column prop="createTime" label="创建时间" width="165" />
            <el-table-column prop="publishedBy" label="发布人" width="110" />
            <el-table-column prop="publishedTime" label="发布时间" width="165" />
            <el-table-column label="操作" width="190" align="center">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click.stop="openVersion(row)">查看</el-button>
                <template v-if="row.status === versionStatusEnum.DRAFT.value">
                  <el-button
                    link
                    type="primary"
                    size="small"
                    v-hasPermi="['engineering:film:edit']"
                    @click.stop="startEdit(row)"
                  >
                    编辑
                  </el-button>
                  <el-button
                    link
                    type="warning"
                    size="small"
                    v-hasPermi="['engineering:film:edit']"
                    :loading="publishingId === row.versionId"
                    @click.stop="publishVersion(row)"
                  >
                    发布
                  </el-button>
                </template>
              </template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-if="total > pageSize"
            :current-page="pageNum"
            :page-size="pageSize"
            :total="total"
            layout="total, prev, pager, next"
            style="margin-top: 12px; justify-content: flex-end"
            @current-change="changePage"
          />

          <el-card v-if="viewing" shadow="never" class="detail-card">
            <template #header>
              <div class="detail-head">
                <span>版本内容 · V{{ viewing.versionNo }}</span>
                <el-tag size="small" :type="versionStatusEnum.getTagProps(viewing.status).type">
                  {{ versionStatusEnum.getLabel(viewing.status) }}
                </el-tag>
              </div>
            </template>
            <el-descriptions :column="2" border size="small">
              <el-descriptions-item label="设计来源">{{ viewing.sourceFilmNo || '未指定' }}</el-descriptions-item>
              <el-descriptions-item label="样式数">{{ viewing.styles.length }}</el-descriptions-item>
            </el-descriptions>
            <div class="muted read-only-hint">版本快照只读；需要调整内容请新建草稿版本。</div>
            <el-table :data="viewing.styles" size="small" border max-height="320">
              <el-table-column prop="styleNo" label="样式号" width="150" />
              <el-table-column prop="name" label="名称" min-width="160" show-overflow-tooltip />
              <el-table-column prop="colorNo" label="色号" width="110" />
              <el-table-column label="印法 / 要求" min-width="140"><template #default="{ row }">{{ printDescription(row) }}</template></el-table-column>
              <el-table-column prop="finish" label="色版备注" width="110" />
              <el-table-column prop="mesh" label="目数" width="90" />
            </el-table>
          </el-card>
        </template>
      </template>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { printDescription } from '@/utils/printRequirements'
/**
 * 产品菲林版本维护抽屉（任务码 dev-20261207-009）。
 * 版本主档按产品唯一；入口在菲林档案行，产品由该档案关联样式反查。
 * 后端契约见 FilmVersionController：主档建/查、草稿建/改、发布；已发布与历史版本只读。
 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { filmModelApi, filmVersionApi } from '@/api/product/film'
import {
  FilmKindEnum,
  FilmRecordStatusEnum,
  FilmVersionStatusEnum,
  StyleStatusEnum,
} from '@/enums/product/film'

defineOptions({ name: 'FilmVersionDrawer' })

const props = withDefaults(defineProps<{ modelValue: boolean; filmId?: number | null; filmNo?: string }>(), {
  filmId: null,
  filmNo: '',
})
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()

const versionStatusEnum = FilmVersionStatusEnum
const styleStatusEnum = StyleStatusEnum

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})
const drawerTitle = computed(() => (props.filmNo ? `菲林版本 · ${props.filmNo}` : '菲林版本'))

const filmLoading = ref(false)
const loading = ref(false)
const error = ref('')
const noMaster = ref(false)
const creatingMaster = ref(false)
const productId = ref<number | null>(null)
const productLabel = ref('')
const filmStyleIds = ref<number[]>([])
const master = ref<{ masterId: number; productId: number; revision: number } | null>(null)
const versions = ref<any[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)

const styleOptions = ref<any[]>([])
const optionsHint = ref('')
const sourceFilms = ref<any[]>([])
const allowedStyleIds = ref<number[] | null>(null)
const selectedStyleIds = ref<number[]>([])

const editing = ref(false)
const saving = ref(false)
const publishingId = ref<number | null>(null)
const formError = ref('')
const actionError = ref('')
const viewing = ref<{ versionId: number; versionNo: number; status: string; styles: any[]; sourceFilmNo: string } | null>(null)
const form = reactive({ versionId: 0, versionNo: 0, expectedRevision: 0, sourceFilmId: null as number | null })

const visibleStyles = computed(() =>
  allowedStyleIds.value
    ? styleOptions.value.filter((style) => allowedStyleIds.value!.includes(Number(style.styleId)))
    : styleOptions.value,
)

function errorText(value: any, fallback: string) {
  return String(value?.message || fallback)
}
function bizCode(value: any) {
  return Number(value?.bizCode ?? 0)
}
function resetState() {
  error.value = ''
  noMaster.value = false
  productId.value = null
  productLabel.value = ''
  filmStyleIds.value = []
  master.value = null
  versions.value = []
  total.value = 0
  pageNum.value = 1
  styleOptions.value = []
  optionsHint.value = ''
  sourceFilms.value = []
  allowedStyleIds.value = null
  selectedStyleIds.value = []
  editing.value = false
  formError.value = ''
  actionError.value = ''
  viewing.value = null
}

/** 档案 → 产品：一个档案的样式必须同属一个产品，否则不猜产品、明确提示。 */
async function prepare() {
  resetState()
  if (!props.filmId) {
    error.value = '缺少档案信息，请从档案行打开版本入口'
    return
  }
  filmLoading.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(props.filmId))
    const data = result?.data || {}
    const styles = (data.styles || []) as any[]
    filmStyleIds.value = styles.map((style) => Number(style.styleId)).filter((id) => id > 0)
    const productIds = [...new Set(styles.map((style) => Number(style.productId)).filter((id) => id > 0))]
    if (!productIds.length) {
      error.value = '该档案还没有关联产品样式，无法维护菲林版本。请先在档案里关联样式。'
      return
    }
    if (productIds.length > 1) {
      error.value = '该档案的样式分属多个产品，请到各自的成员档案维护菲林版本。'
      return
    }
    productId.value = productIds[0]
    const sample = styles.find((style) => Number(style.productId) === productId.value)
    productLabel.value = [sample?.productCode, sample?.productName].filter(Boolean).join(' ')
    await Promise.all([loadVersions(), loadOptions()])
  } catch (value: any) {
    error.value = errorText(value, '档案信息加载失败')
  } finally {
    filmLoading.value = false
  }
}

async function loadVersions() {
  if (!productId.value) return
  loading.value = true
  try {
    const result: any = await filmVersionApi.versions(productId.value, { pageNum: pageNum.value, pageSize: pageSize.value })
    const data = result?.data || {}
    master.value = data.master || null
    total.value = Number(data.total || 0)
    noMaster.value = !data.master
    versions.value = (data.records || []).map((row: any) => ({ ...row }))
    if (master.value) await enrichStyleCounts()
  } catch (value: any) {
    if (bizCode(value) === 404) {
      noMaster.value = true
      master.value = null
      versions.value = []
      total.value = 0
    } else {
      error.value = errorText(value, '菲林版本加载失败')
    }
  } finally {
    loading.value = false
  }
}

/** 列表接口不带样式数；按版本详情快照补列，失败退化为「—」不阻塞页面。 */
async function enrichStyleCounts() {
  if (!productId.value) return
  await Promise.all(
    versions.value.map(async (row) => {
      try {
        const result: any = await filmVersionApi.detail(productId.value!, Number(row.versionId))
        row.styleCount = ((result?.data?.content?.styles || []) as any[]).length
      } catch {
        row.styleCount = null
      }
    }),
  )
}

async function loadOptions() {
  if (!productId.value) return
  const [filmResult, styleResult] = await Promise.all([
    filmModelApi.films({ pageNum: 1, pageSize: 100 }).catch(() => null),
    filmModelApi.styleChains({ productId: productId.value, pageNum: 1, pageSize: 200 }).catch(() => null),
  ])
  const filmRows = ((filmResult as any)?.data?.records || []) as any[]
  sourceFilms.value = filmRows.filter(
    (film) => film.kind === FilmKindEnum.LEAF.value && film.status === FilmRecordStatusEnum.ACTIVE.value,
  )
  const rows = ((styleResult as any)?.data?.records || []) as any[]
  const unique = new Map<number, any>()
  for (const row of rows) if (!unique.has(Number(row.styleId))) unique.set(Number(row.styleId), row)
  styleOptions.value = [...unique.values()].sort((left, right) => Number(left.styleId) - Number(right.styleId))
  const styleTotal = Number((styleResult as any)?.data?.total || styleOptions.value.length)
  optionsHint.value = styleTotal > styleOptions.value.length ? `（该产品共 ${styleTotal} 个样式，当前只加载前 200 个）` : ''
  if (!styleOptions.value.length) optionsHint.value = '（未读取到该产品的样式，请先在产品下建立样式）'
}

async function refresh() {
  error.value = ''
  actionError.value = ''
  await loadVersions()
}

async function createMaster() {
  if (creatingMaster.value || !productId.value) return
  creatingMaster.value = true
  try {
    await filmVersionApi.createMaster(productId.value)
    ElMessage.success('菲林主档已建立，可以创建第一份草稿版本')
    noMaster.value = false
    await loadVersions()
  } catch (value: any) {
    error.value = errorText(value, '菲林主档建立失败')
  } finally {
    creatingMaster.value = false
  }
}

function startCreate() {
  editing.value = true
  formError.value = ''
  actionError.value = ''
  form.versionId = 0
  form.versionNo = 0
  form.expectedRevision = Number(master.value?.revision ?? 0)
  const opened = sourceFilms.value.find((film) => Number(film.filmId) === Number(props.filmId))
  form.sourceFilmId = opened ? Number(opened.filmId) : null
  allowedStyleIds.value = form.sourceFilmId ? [...filmStyleIds.value] : null
  selectedStyleIds.value = defaultStyleSelection()
}

/** 默认勾选本次打开的档案里已启用的样式；档案没启用样式时退化为产品全部启用样式。 */
function defaultStyleSelection() {
  const active = styleOptions.value.filter((style) => style.status === styleStatusEnum.ACTIVE.value)
  const candidate = allowedStyleIds.value
    ? active.filter((style) => allowedStyleIds.value!.includes(Number(style.styleId)))
    : active
  const inFilm = candidate.filter((style) => filmStyleIds.value.includes(Number(style.styleId)))
  return (inFilm.length ? inFilm : candidate).slice(0, 100).map((style) => Number(style.styleId))
}

async function onSourceFilmChange(value: any) {
  formError.value = ''
  const filmId = value ? Number(value) : null
  form.sourceFilmId = filmId
  if (!filmId) {
    allowedStyleIds.value = null
    return
  }
  if (filmId === Number(props.filmId)) {
    allowedStyleIds.value = [...filmStyleIds.value]
  } else {
    try {
      const result: any = await filmModelApi.filmDetail(filmId)
      allowedStyleIds.value = ((result?.data?.styles || []) as any[]).map((style) => Number(style.styleId))
    } catch (value: any) {
      allowedStyleIds.value = []
      formError.value = errorText(value, '设计来源档案读取失败')
      return
    }
  }
  selectedStyleIds.value = selectedStyleIds.value.filter((id) => allowedStyleIds.value!.includes(id))
}

async function startEdit(row: any) {
  editing.value = true
  formError.value = ''
  actionError.value = ''
  form.versionId = Number(row.versionId)
  form.versionNo = Number(row.versionNo)
  form.expectedRevision = Number(row.revision)
  try {
    const result: any = await filmVersionApi.detail(productId.value!, Number(row.versionId))
    const content = result?.data?.content || {}
    const sourceFilmId = content.sourceFilm?.filmId ? Number(content.sourceFilm.filmId) : null
    form.sourceFilmId = sourceFilmId
    allowedStyleIds.value = null
    selectedStyleIds.value = ((content.styles || []) as any[]).map((style) => Number(style.styleId))
    if (sourceFilmId) await onSourceFilmChange(sourceFilmId)
    // onSourceFilmChange 会按来源档案裁剪；用回读的样式兜底，避免来源档案缺样式时清空。
    if (!selectedStyleIds.value.length) {
      selectedStyleIds.value = ((content.styles || []) as any[]).map((style) => Number(style.styleId))
    }
  } catch (value: any) {
    formError.value = errorText(value, '版本内容读取失败')
  }
}

function cancelEdit() {
  editing.value = false
  formError.value = ''
}

function formFailure(value: any) {
  const message = errorText(value, '草稿保存失败')
  if (bizCode(value) === 409) return `${message}，请点击「刷新」重新读取最新版本后再保存`
  return message
}

async function saveDraft() {
  if (saving.value || !productId.value) return
  formError.value = ''
  const styleIds = [...selectedStyleIds.value].sort((left, right) => left - right)
  if (!styleIds.length) {
    formError.value = '请选择 1–100 个已启用样式'
    return
  }
  if (styleIds.length > 100) {
    formError.value = '一个版本最多 100 个样式'
    return
  }
  const payload = {
    sourceFilmId: form.sourceFilmId ?? null,
    styleIds,
    expectedRevision: form.expectedRevision,
  }
  saving.value = true
  try {
    if (form.versionId) await filmVersionApi.updateDraft(productId.value, form.versionId, payload)
    else await filmVersionApi.createDraft(productId.value, payload)
    ElMessage.success(form.versionId ? `草稿 V${form.versionNo} 已保存` : '菲林版本草稿已创建')
    editing.value = false
    pageNum.value = 1
    await loadVersions()
  } catch (value: any) {
    formError.value = formFailure(value)
  } finally {
    saving.value = false
  }
}

function publishFailure(value: any) {
  const message = errorText(value, '发布失败')
  const hint = message.includes('重新保存') ? '' : '，请重新保存草稿后再发布'
  const conflict = bizCode(value) === 409 ? '，请点击「刷新」后重新操作' : ''
  return `${message}${hint}${conflict}`
}

/** 发布：二次确认，明确提示样式/设计资料变化后需重新保存再发布。 */
async function publishVersion(row: any) {
  if (publishingId.value) return
  actionError.value = ''
  try {
    await ElMessageBox.confirm(
      `发布 V${row.versionNo} 后，它将成为该产品唯一有效的菲林版本，旧版本自动标记为「已被取代」且全部只读。样式或设计资料变化后需重新保存再发布。确认发布？`,
      '发布菲林版本',
      { type: 'warning', confirmButtonText: '确认发布', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  publishingId.value = Number(row.versionId)
  try {
    await filmVersionApi.publish(productId.value!, Number(row.versionId), { expectedRevision: Number(row.revision) })
    ElMessage.success(`V${row.versionNo} 已发布，已回到版本列表`)
    viewing.value = null
    editing.value = false
    formError.value = ''
    pageNum.value = 1
    await loadVersions()
  } catch (value: any) {
    actionError.value = publishFailure(value)
  } finally {
    publishingId.value = null
  }
}

async function openVersion(row: any) {
  if (!productId.value) return
  try {
    const result: any = await filmVersionApi.detail(productId.value, Number(row.versionId))
    const data = result?.data || {}
    const content = data.content || {}
    viewing.value = {
      versionId: Number(row.versionId),
      versionNo: Number(row.versionNo ?? data.version?.versionNo),
      status: row.status,
      styles: (content.styles || []) as any[],
      sourceFilmNo: content.sourceFilm?.filmNo || '',
    }
  } catch (value: any) {
    actionError.value = errorText(value, '版本内容加载失败')
  }
}

async function changePage(page: number) {
  pageNum.value = page
  viewing.value = null
  await loadVersions()
}

watch(
  [() => props.modelValue, () => props.filmId],
  ([value]) => {
    if (value) void prepare()
  },
  { immediate: true },
)
</script>

<style scoped>
.film-version-drawer {
  min-height: 200px;
}
.identity {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 12px;
}
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.toolbar-actions {
  display: flex;
  gap: 8px;
}
.draft-card {
  margin-bottom: 14px;
}
.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.detail-card {
  margin-top: 14px;
}
.detail-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.muted {
  color: #909399;
  font-size: 12px;
  line-height: 20px;
}
.read-only-hint {
  margin: 8px 0;
}
</style>
