<template>
  <el-dialog
    :model-value="modelValue"
    :title="dialogTitle"
    width="min(980px, 96vw)"
    append-to-body
    :close-on-click-modal="false"
    :before-close="beforeClose"
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
  >
    <div v-loading="loading || previewLoading" class="color-wizard">
      <el-alert v-if="error" type="error" :closable="false" show-icon :title="error">
        <template #default>
          <el-button size="small" @click="prepare">重试</el-button>
        </template>
      </el-alert>

      <template v-else-if="filmDetail">
        <div class="identity">
          <strong>{{ filmDetail.filmNo }}</strong>
          <span class="muted">{{ filmDetail.name || '未命名档案' }}</span>
          <span v-if="productLabel" class="muted">· {{ productLabel }}</span>
        </div>

        <el-alert
          v-if="blocking"
          type="warning"
          :closable="false"
          show-icon
          title="当前不能执行改色"
        >
          <template #default>{{ blocking }}</template>
        </el-alert>

        <el-steps :active="step" finish-status="success" align-center class="wizard-steps">
          <el-step title="选旧样式" />
          <el-step title="新色号与图片" />
          <el-step title="预览并执行" />
          <el-step title="完成" />
        </el-steps>

        <!-- 第一步：选旧样式 -->
        <div v-if="step === 0" class="step-body">
          <p class="muted">选择本次要改色的已启用样式；旧样式不会被原地修改，改色会新建样式并发布新版本。</p>
          <el-table :data="activeStyles" size="small" border empty-text="该档案没有已启用样式">
            <el-table-column label="选择" width="80" align="center">
              <template #default="{ row }">
                <el-button
                  link
                  :type="Number(row.styleId) === Number(oldStyleId) ? 'primary' : 'default'"
                  size="small"
                  @click="selectOld(row)"
                >
                  {{ Number(row.styleId) === Number(oldStyleId) ? '已选' : '选择' }}
                </el-button>
              </template>
            </el-table-column>
            <el-table-column prop="styleNo" label="样式号" width="150" />
            <el-table-column prop="name" label="名称" min-width="150" show-overflow-tooltip />
            <el-table-column label="当前色号" width="120">
              <template #default="{ row }">{{ row.colorNo || '-' }}</template>
            </el-table-column>
            <el-table-column label="印法" width="90">
              <template #default="{ row }">{{ row.printSide || '-' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="styleStatusEnum.getTagProps(row.status).type">
                  {{ styleStatusEnum.getLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>

          <div v-if="impactLoading" class="muted impact-line">正在读取该样式的停用影响…</div>
          <el-alert
            v-else-if="impactError"
            type="error"
            :closable="false"
            show-icon
            :title="impactError"
            class="impact-line"
          />
          <el-alert
            v-else-if="impactHint"
            type="info"
            :closable="false"
            show-icon
            :title="impactHint"
            class="impact-line"
          />
        </div>

        <!-- 第二步：新样式信息与图片 -->
        <div v-else-if="step === 1" class="step-body">
          <el-form label-width="120px">
            <el-form-item label="旧样式">
              <span>{{ oldStyle?.styleNo }} {{ oldStyle?.name }}</span>
              <span class="muted" style="margin-left: 8px">当前色号 {{ oldStyle?.colorNo || '-' }}</span>
            </el-form-item>
            <el-form-item label="新样式名称" required>
              <el-input v-model="newForm.name" maxlength="200" placeholder="必填，建议带新色号便于区分" />
            </el-form-item>
            <el-form-item label="新色号" required>
              <el-input v-model="newForm.colorNo" maxlength="100" placeholder="必填，例如 K100 / 哑黑" />
            </el-form-item>
            <el-form-item label="新样式图片" required>
              <div class="image-row">
                <el-image
                  v-if="newForm.image"
                  :src="newForm.image.preview"
                  fit="cover"
                  class="image-preview"
                  :preview-src-list="[newForm.image.preview]"
                />
                <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" :on-change="onImageChange">
                  <el-button size="small">{{ newForm.image ? '换一张' : '选择图片' }}</el-button>
                </el-upload>
                <el-button v-if="newForm.image" link type="danger" size="small" @click="clearImage">移除</el-button>
              </div>
              <div class="muted">
                图片会上传为新样式自己的附件（归属新样式），不会复用旧样式图片；这与启用校验的口径一致。
              </div>
            </el-form-item>
            <el-form-item label="沿用旧样式">
              <span class="muted">
                印法 {{ oldStyle?.printSide || '-' }} · 色版备注 {{ oldStyle?.finish || '-' }} ·
                目数 {{ oldStyle?.mesh ?? '-' }} · 历史油墨 {{ oldStyle?.inkNo || '-' }}
              </span>
              <div class="muted">本次只改色号、名称与图片，其余印刷属性沿用旧样式，避免改色顺带改工艺。</div>
            </el-form-item>
          </el-form>
          <el-alert v-if="formError" type="error" :closable="false" show-icon :title="formError" />
        </div>

        <!-- 第三步：预览与执行 -->
        <div v-else-if="step === 2" class="step-body">
          <el-descriptions v-if="preview" :column="1" border size="small">
            <el-descriptions-item label="停用旧样式">
              {{ oldStyle?.styleNo }} {{ oldStyle?.name }}（当前色号 {{ oldStyle?.colorNo || '-' }}）
            </el-descriptions-item>
            <el-descriptions-item label="新建样式">
              {{ newForm.name }}（新色号 {{ newForm.colorNo }}），启用后绑定同一产品与本档案
            </el-descriptions-item>
            <el-descriptions-item label="发布版本">
              V{{ preview.nextVersionNo }}（含 {{ preview.styleCount }} 个样式）
            </el-descriptions-item>
            <el-descriptions-item label="版本基线">
              取当前已发布 V{{ preview.publishedVersionNo }} 的样式集合，替换该样式后建草稿并发布；旧版本将转为「已被取代」
            </el-descriptions-item>
          </el-descriptions>

          <el-alert
            type="warning"
            :closable="false"
            show-icon
            title="路线需重新提交才会冻结新版本；已出片的实体片和网版历史不受影响"
            class="preview-alert"
          />
          <el-alert v-if="impactHint" type="info" :closable="false" show-icon :title="impactHint" class="preview-alert" />
          <el-alert v-if="checkBlockReason" type="error" :closable="false" show-icon :title="checkBlockReason" class="preview-alert" />

          <div class="exec-list">
            <div v-for="(item, index) in EXEC_STEPS" :key="item.key" class="exec-item">
              <el-tag size="small" :type="stepTagType(stepStates[index])">{{ stepStateLabel(stepStates[index]) }}</el-tag>
              <span class="exec-label">{{ index + 1 }}）{{ item.label }}</span>
              <span class="muted">{{ stepDetails[index] }}</span>
            </div>
          </div>

          <el-alert v-if="failure" type="error" :closable="false" show-icon :title="failure" class="preview-alert">
            <template #default>
              <div class="cleanup-hint">{{ cleanupHint }}</div>
            </template>
          </el-alert>
        </div>

        <!-- 第四步：完成 -->
        <div v-else class="step-body">
          <el-result icon="success" title="改色完成" sub-title="旧样式已停用，新样式已启用，新版本已发布" />
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="已停用旧样式">{{ oldStyle?.styleNo }} {{ oldStyle?.name }}</el-descriptions-item>
            <el-descriptions-item label="已启用新样式">{{ createdStyle?.styleNo }} {{ newForm.name }}（{{ newForm.colorNo }}）</el-descriptions-item>
            <el-descriptions-item label="已发布版本">
              V{{ publishedVersion?.versionNo }}（含 {{ preview?.styleCount }} 个样式），原已发布版本转为「已被取代」
            </el-descriptions-item>
          </el-descriptions>
          <el-alert
            type="warning"
            :closable="false"
            show-icon
            title="路线需重新提交才会冻结新版本；已出片的实体片和网版历史不受影响"
            class="preview-alert"
          />
        </div>
      </template>
    </div>

    <template #footer>
      <el-button :disabled="executing" @click="close">{{ step === 3 ? '关闭' : '取消' }}</el-button>
      <el-button v-if="step === 0" type="primary" :disabled="!oldStyle || !!blocking || impactLoading" @click="goStepOne">
        下一步
      </el-button>
      <el-button v-if="step === 1" :disabled="previewLoading || !!createdStyle" @click="step = 0">上一步</el-button>
      <el-button v-if="step === 1" type="primary" :loading="previewLoading" @click="goPreview">下一步：预览</el-button>
      <el-button v-if="step === 2" :disabled="executing || !!createdStyle" @click="step = 1">上一步</el-button>
      <el-button
        v-if="step === 2"
        type="primary"
        :loading="executing"
        :disabled="!!blocking || executing"
        @click="execute"
      >
        {{ failure ? `重试第 ${failedStepIndex + 1} 步` : '确认执行' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * 菲林样式改色向导（任务码 dev-20261207-013）。
 *
 * 规则事实：ACTIVE 样式的名称/色号/图片等身份字段后端锁定，不能原地改，所以“改色”=
 * 新建样式（带自己的图片附件）+ 启用 + 基于当前已发布版本建草稿 + 发布 + 最后停用旧样式。
 * 执行顺序固定为「先建新、后停旧」：前面任何一步失败都立即停手，旧样式保持启用、可继续使用。
 * 路线重提交与旧实体片/网版历史不在本向导内处理，只给出提示。
 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi, filmVersionApi } from '@/api/product/film'
import { FilmKindEnum, FilmRecordStatusEnum, FilmVersionStatusEnum, StyleStatusEnum } from '@/enums/product/film'

defineOptions({ name: 'FilmColorChangeWizard' })

const props = withDefaults(defineProps<{ modelValue: boolean; film?: any | null }>(), { film: null })
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; saved: [] }>()

const kindEnum = FilmKindEnum
const filmStatusEnum = FilmRecordStatusEnum
const styleStatusEnum = StyleStatusEnum
const versionStatusEnum = FilmVersionStatusEnum

/** 固定执行顺序；停用旧样式必须是最后一步。 */
const EXEC_STEPS = [
  { key: 'style', label: '新建样式（草稿）' },
  { key: 'image', label: '上传并绑定新样式图片' },
  { key: 'activate', label: '启用新样式' },
  { key: 'draft', label: '基于已发布版本创建草稿' },
  { key: 'publish', label: '发布新版本' },
  { key: 'disable', label: '停用旧样式（最后一步）' },
] as const

interface Baseline {
  master: any
  published: any
  styleIds: number[]
  sourceFilmId: number | null
  nextVersionNo: number
}

const dialogTitle = computed(() => (props.film?.filmNo ? `菲林样式改色 · ${props.film.filmNo}` : '菲林样式改色向导'))
const filmId = computed(() => Number(props.film?.filmId || 0))

const loading = ref(false)
const error = ref('')
const filmDetail = ref<any>(null)
const step = ref(0)
const baseBlockReason = ref('')
const checkBlockReason = ref('')
const baseline = ref<Baseline | null>(null)

const oldStyleId = ref<number | null>(null)
const impact = ref<any>(null)
const impactLoading = ref(false)
const impactError = ref('')
const impactBlockReason = ref('')

const newForm = reactive({ name: '', colorNo: '', image: null as { file: File; preview: string } | null })
const formError = ref('')
const previewLoading = ref(false)

const executing = ref(false)
const stepStates = ref<string[]>(EXEC_STEPS.map(() => ''))
const stepDetails = ref<string[]>(EXEC_STEPS.map(() => ''))
const currentStep = ref(-1)
const resumeIndex = ref(0)
const failedStepIndex = ref(-1)
const failure = ref('')
const success = ref(false)

const createdStyle = ref<any>(null)
const uploadedFileId = ref<number | null>(null)
const draftVersion = ref<any>(null)
const publishedVersion = ref<any>(null)
const disabledOld = ref(false)
let requestId = ''
let requestSignature = ''

const filmStyles = computed<any[]>(() => (Array.isArray(filmDetail.value?.styles) ? filmDetail.value.styles : []))
const activeStyles = computed(() => filmStyles.value.filter((row) => row.status === styleStatusEnum.ACTIVE.value))
const oldStyle = computed(() => filmStyles.value.find((row) => Number(row.styleId) === Number(oldStyleId.value)) || null)
const productId = computed<number | null>(() => {
  const ids = [...new Set(filmStyles.value.map((row) => Number(row.productId)).filter((id) => id > 0))]
  return ids.length === 1 ? ids[0] : null
})
const productLabel = computed(() => {
  const sample = filmStyles.value.find((row) => Number(row.productId) === productId.value)
  return [sample?.productCode, sample?.productName].filter(Boolean).join(' ') || (productId.value ? `产品 #${productId.value}` : '')
})

/** 所选旧样式必须属于当前已发布版本的样式集合；停用影响要求换绑时也不猜，直接阻断。 */
const selectionBlockReason = computed(() => {
  if (!oldStyle.value || !baseline.value) return ''
  if (!baseline.value.styleIds.includes(Number(oldStyle.value.styleId))) {
    return `所选样式 ${oldStyle.value.styleNo} 不在当前已发布版本 V${baseline.value.published.versionNo} 的样式集合中，不能按版本替换；请重新选择样式。`
  }
  return impactBlockReason.value
})
const blocking = computed(() => baseBlockReason.value || selectionBlockReason.value || checkBlockReason.value)

const preview = computed(() => {
  if (!baseline.value || !oldStyle.value) return null
  return {
    nextVersionNo: baseline.value.nextVersionNo,
    styleCount: baseline.value.styleIds.length,
    publishedVersionNo: Number(baseline.value.published.versionNo),
  }
})

const impactHint = computed(() => {
  const groups = (impact.value?.groups || []) as any[]
  const count = (type: string) => ((groups.find((group) => group.type === type)?.items || []) as any[]).length
  const copies = count('FILM_COPY')
  const plates = count('SCREEN_PLATE')
  if (!copies && !plates) return ''
  return `旧样式已被 ${copies} 张实体片、${plates} 个网版引用：停用只影响新业务引用，已出片与网版历史保留。`
})

const hasPartialWork = computed(() => !!createdStyle.value && !success.value)

const cleanupHint = computed(() => {
  if (!failure.value) return ''
  if (!createdStyle.value) return '尚未创建任何新样式，旧样式与版本都没有变化，可直接重试。'
  const styleNo = createdStyle.value.styleNo || `#${createdStyle.value.styleId}`
  if (stepStates.value[2] !== 'done') {
    return `已创建新样式 ${styleNo}（草稿）并关联本档案。点「重试」从失败步骤继续；如放弃改色，请不要启用该草稿，可在样式管理清理（删除前需先在档案编辑里移除该草稿样式）。`
  }
  if (!publishedVersion.value) {
    return `新样式 ${styleNo} 已启用，版本尚未发布。点「重试」继续发布；也可到「版本」抽屉检查草稿后再发布。旧样式仍启用。`
  }
  return `新版本 V${publishedVersion.value.versionNo ?? ''} 已发布，旧样式仍未停用。点「重试」再次执行停用；也可到样式管理用「停用影响确认」处理。`
})

watch(
  () => [props.modelValue, props.film?.filmId] as const,
  ([value]) => {
    if (value) void prepare()
  },
  { immediate: true },
)

function message(cause: any, fallback: string) {
  return String(cause?.message || fallback)
}
function newRequestId() {
  return globalThis.crypto?.randomUUID?.() || `color-change-${Date.now()}-${Math.random().toString(16).slice(2)}`
}
function stepStateLabel(state: string) {
  if (state === 'done') return '已完成'
  if (state === 'failed') return '失败'
  if (state === 'running') return '进行中'
  return '待执行'
}
function stepTagType(state: string): 'success' | 'danger' | 'primary' | 'info' {
  if (state === 'done') return 'success'
  if (state === 'failed') return 'danger'
  if (state === 'running') return 'primary'
  return 'info'
}

function reset() {
  loading.value = false
  error.value = ''
  filmDetail.value = null
  step.value = 0
  baseBlockReason.value = ''
  checkBlockReason.value = ''
  baseline.value = null
  oldStyleId.value = null
  impact.value = null
  impactLoading.value = false
  impactError.value = ''
  impactBlockReason.value = ''
  newForm.name = ''
  newForm.colorNo = ''
  newForm.image = null
  formError.value = ''
  previewLoading.value = false
  executing.value = false
  stepStates.value = EXEC_STEPS.map(() => '')
  stepDetails.value = EXEC_STEPS.map(() => '')
  currentStep.value = -1
  resumeIndex.value = 0
  failedStepIndex.value = -1
  failure.value = ''
  success.value = false
  createdStyle.value = null
  uploadedFileId.value = null
  draftVersion.value = null
  publishedVersion.value = null
  disabledOld.value = false
  requestId = ''
  requestSignature = ''
}

async function prepare() {
  reset()
  if (!props.modelValue || !filmId.value) return
  loading.value = true
  try {
    const result: any = await filmModelApi.filmDetail(filmId.value)
    const data = result?.data || {}
    if (String(data.kind || '') !== kindEnum.LEAF.value) {
      error.value = '只有单图案（叶子）档案支持改色，组合档案请到成员档案操作。'
      return
    }
    if (data.status !== filmStatusEnum.ACTIVE.value) {
      error.value = '档案已停用，不能改色；请先启用档案。'
      return
    }
    filmDetail.value = data
    const productIds = [...new Set((data.styles || []).map((row: any) => Number(row.productId)).filter((id: number) => id > 0))]
    if (!productIds.length) {
      error.value = '该档案还没有关联产品样式，无法改色；请先在档案里关联样式。'
      return
    }
    if (productIds.length > 1) {
      error.value = '该档案的样式分属多个产品，请到各自的成员档案维护改色。'
      return
    }
    if (!activeStyles.value.length) {
      error.value = '该档案没有已启用样式，无法改色。'
      return
    }
    await loadBaseline()
  } catch (cause: any) {
    error.value = message(cause, '档案信息加载失败')
  } finally {
    loading.value = false
  }
}

async function fetchAllVersions() {
  const records: any[] = []
  let master: any = null
  let total = 0
  let pageNum = 1
  do {
    const result: any = await filmVersionApi.versions(productId.value!, { pageNum, pageSize: 100 })
    const data = result?.data || {}
    if (pageNum === 1) master = data.master || null
    records.push(...(data.records || []))
    total = Number(data.total || 0)
    pageNum += 1
  } while (records.length < total && pageNum <= 20)
  return { master, records }
}

/**
 * 改色基线：当前必须「有已发布版本、没有未处理草稿」，且已发布版本的设计来源就是本档案。
 * 条件不满足时明确阻断，不猜默认版本、不自动处理草稿。
 */
async function loadBaseline() {
  baseBlockReason.value = ''
  baseline.value = null
  const { master, records } = await fetchAllVersions()
  if (!master) {
    baseBlockReason.value = '产品尚未建立菲林主档，改色需要先建立主档并发布菲林版本。'
    return
  }
  const drafts = records
    .filter((row) => row.status === versionStatusEnum.DRAFT.value)
    .sort((left, right) => Number(left.versionNo) - Number(right.versionNo))
  if (drafts.length) {
    baseBlockReason.value = `当前存在未处理草稿 V${drafts[0].versionNo}，请先在「版本」抽屉发布或处理草稿后再改色。`
    return
  }
  const published = records.find((row) => row.status === versionStatusEnum.PUBLISHED.value)
  if (!published) {
    baseBlockReason.value = '当前没有已发布菲林版本，改色需要以已发布版本为基线；请先在「版本」抽屉建立并发布版本。'
    return
  }
  const result: any = await filmVersionApi.detail(productId.value!, Number(published.versionId))
  const content = result?.data?.content || {}
  const styleIds = (content.styles || []).map((row: any) => Number(row.styleId)).filter((id: number) => id > 0)
  if (!styleIds.length) {
    baseBlockReason.value = `当前已发布版本 V${published.versionNo} 没有样式快照，无法作为改色基线。`
    return
  }
  const sourceFilmId = content.sourceFilm?.filmId ? Number(content.sourceFilm.filmId) : null
  if (sourceFilmId && sourceFilmId !== filmId.value) {
    baseBlockReason.value = `当前已发布版本 V${published.versionNo} 的设计来源是档案 ${content.sourceFilm?.filmNo || `#${sourceFilmId}`}，不是本档案；请从该档案的「改色」入口操作。`
    return
  }
  const nextVersionNo = records.reduce((max, row) => Math.max(max, Number(row.versionNo) || 0), 0) + 1
  baseline.value = { master, published, styleIds, sourceFilmId, nextVersionNo }
}

async function selectOld(row: any) {
  if (createdStyle.value || executing.value) {
    ElMessage.warning('改色已开始执行，不能更换旧样式；如需重来请关闭向导后重新打开')
    return
  }
  oldStyleId.value = Number(row.styleId)
  newForm.name = String(row.name || '')
  newForm.colorNo = ''
  newForm.image = null
  formError.value = ''
  checkBlockReason.value = ''
  await loadImpact()
}

/** 停用影响只读预览：已出片/网版给出提示；其他档案若要求换绑则阻断，不代改别人。 */
async function loadImpact() {
  impact.value = null
  impactError.value = ''
  impactBlockReason.value = ''
  if (!oldStyleId.value) return
  impactLoading.value = true
  try {
    const result: any = await filmModelApi.disableImpact(Number(oldStyleId.value))
    const data = result?.data
    if (!data) throw new Error('停用影响预览未返回数据')
    impact.value = data
    const conflicts: string[] = []
    for (const group of data.groups || []) {
      for (const row of group.items || []) {
        // 本档案稍后会先新增新样式，停用时本档案可以保持引用，不要求换绑。
        if (group.type === 'FILM' && Number(row.id) === filmId.value) continue
        if (row.editable && !(row.allowedActions || []).includes('KEEP')) conflicts.push(`${group.label} ${row.no}`)
      }
    }
    if (conflicts.length) {
      impactBlockReason.value = `旧样式还被 ${conflicts.join('、')} 单独引用，停用必须换绑；向导不改其他对象，请先处理后再改色。`
    }
  } catch (cause: any) {
    impactError.value = message(cause, '旧样式停用影响读取失败')
    impactBlockReason.value = '无法读取旧样式的停用影响，无法保证停用步骤可安全完成；请稍后重试。'
  } finally {
    impactLoading.value = false
  }
}

function goStepOne() {
  if (!oldStyle.value) return ElMessage.warning('请选择要改色的旧样式')
  if (impactLoading.value) return ElMessage.warning('正在读取停用影响，请稍候')
  if (blocking.value) return ElMessage.warning(blocking.value)
  step.value = 1
}

function onImageChange(file: any) {
  const raw = (file?.raw as File) || null
  if (!raw) return
  newForm.image = { file: raw, preview: safeObjectUrl(raw) }
}
function clearImage() {
  newForm.image = null
}
function safeObjectUrl(raw: File) {
  try {
    return typeof URL !== 'undefined' && typeof URL.createObjectURL === 'function' ? URL.createObjectURL(raw) : ''
  } catch {
    return ''
  }
}

async function goPreview() {
  if (!oldStyle.value) return
  formError.value = ''
  if (!String(newForm.name).trim()) {
    formError.value = '请填写新样式名称'
    return
  }
  if (!String(newForm.colorNo).trim()) {
    formError.value = '请填写新色号'
    return
  }
  if (!newForm.image?.file) {
    formError.value = '请上传新样式图片；新样式必须有自己的图片附件，不能复用旧样式图片'
    return
  }
  previewLoading.value = true
  try {
    checkBlockReason.value = ''
    await loadBaseline()
    if (baseBlockReason.value || selectionBlockReason.value) {
      formError.value = baseBlockReason.value || selectionBlockReason.value
      return
    }
    await verifyVersionStyles()
    step.value = 2
  } catch (cause: any) {
    formError.value = message(cause, '版本基线刷新失败')
  } finally {
    previewLoading.value = false
  }
}

/** 版本内其余样式必须仍为启用状态；否则新建草稿会被后端拒绝，这里提前说清楚。 */
async function verifyVersionStyles() {
  const base = baseline.value
  if (!base || !oldStyle.value) return
  const others = base.styleIds.filter((id) => id !== Number(oldStyle.value!.styleId))
  const details = await Promise.all(
    others.map(async (id) => {
      const result: any = await filmModelApi.styleDetail(id)
      return result?.data || {}
    }),
  )
  const inactive = details.filter((row) => row.status !== styleStatusEnum.ACTIVE.value)
  if (inactive.length) {
    checkBlockReason.value = `当前已发布版本内的样式 ${inactive.map((row) => row.styleNo).join('、')} 不是启用状态，无法创建新版本；请先恢复这些样式或调整版本内容。`
    return
  }
  if (!base.sourceFilmId) return
  const linked = new Set(filmStyles.value.map((row) => Number(row.styleId)))
  const missing = others.filter((id) => !linked.has(id))
  if (missing.length) {
    checkBlockReason.value = `当前已发布版本含不属于本档案的样式（${missing.map((id) => `#${id}`).join('、')}），改色向导只处理本档案；请先在版本里调整设计来源。`
  }
}

/** 执行：从 resumeIndex 起逐步执行；某步失败立即停手，旧样式在最后一步之前不会被停用。 */
async function execute() {
  if (executing.value) return
  if (blocking.value) return ElMessage.warning(blocking.value)
  executing.value = true
  failure.value = ''
  failedStepIndex.value = -1
  try {
    for (let index = resumeIndex.value; index < EXEC_STEPS.length; index += 1) {
      currentStep.value = index
      stepStates.value[index] = 'running'
      await runStep(index)
      stepStates.value[index] = 'done'
      resumeIndex.value = index + 1
    }
    success.value = true
    step.value = 3
    ElMessage.success('改色完成：旧样式已停用，新样式已启用，新版本已发布')
    emit('saved')
  } catch (cause: any) {
    const index = Math.max(currentStep.value, 0)
    stepStates.value[index] = 'failed'
    failedStepIndex.value = index
    resumeIndex.value = index
    const styleNo = oldStyle.value?.styleNo || ''
    const oldState = styleNo ? `旧样式 ${styleNo} 仍保持启用` : '旧样式仍保持启用'
    failure.value = `第 ${index + 1} 步「${EXEC_STEPS[index].label}」失败：${message(cause, '未知错误')}。${oldState}，可继续使用。`
  } finally {
    currentStep.value = -1
    executing.value = false
  }
}

async function runStep(index: number) {
  switch (index) {
    case 0:
      return createNewStyle()
    case 1:
      return uploadAndBindImage()
    case 2:
      return activateNewStyle()
    case 3:
      return createDraftVersion()
    case 4:
      return publishNewVersion()
    case 5:
      return disableOldStyle()
    default:
      return undefined
  }
}

async function createNewStyle() {
  if (createdStyle.value) return
  if (!oldStyle.value || !productId.value) throw new Error('缺少旧样式或产品信息')
  const result: any = await filmModelApi.createStyle({
    name: String(newForm.name).trim(),
    colorNo: String(newForm.colorNo).trim(),
    productId: productId.value,
    filmIds: [filmId.value],
    // 只改色：印法/表面效果/目数/油墨沿用旧样式，避免改色顺手改工艺。
    inkNo: oldStyle.value.inkNo || undefined,
    inkMaterialId: oldStyle.value.inkMaterialId ?? undefined,
    printSide: oldStyle.value.printSide || undefined,
    printOptions: oldStyle.value.printOptions || undefined,
    finish: oldStyle.value.finish || undefined,
    mesh: oldStyle.value.mesh ?? undefined,
  })
  const created = result?.data || null
  if (!created?.styleId) throw new Error('新建样式未返回样式ID')
  createdStyle.value = created
  stepDetails.value[0] = `已创建草稿样式 ${created.styleNo || `#${created.styleId}`}`
}

async function uploadAndBindImage() {
  if (!createdStyle.value) throw new Error('新样式尚未创建')
  const styleId = Number(createdStyle.value.styleId)
  if (!uploadedFileId.value) {
    const file = newForm.image?.file
    if (!file) throw new Error('缺少新样式图片')
    // 图片归属新样式自己的 styleId；绝不把旧样式的 imageFileId 复制过来。
    const uploaded: any = await attachmentApi.upload(file, 'film-style', styleId)
    const fileId = Number(uploaded?.data || 0)
    if (!fileId) throw new Error('图片上传未返回附件ID')
    uploadedFileId.value = fileId
  }
  const fileId = uploadedFileId.value
  // 附件已上传但绑定请求失败时，重试只需要重新绑定，不重复上传。
  if (Number(createdStyle.value.imageFileId || 0) === fileId) {
    stepDetails.value[1] = `已上传新样式图片（附件 #${fileId}）`
    return
  }
  const expectedRevision = Number(createdStyle.value.revision ?? 0)
  try {
    const updated: any = await filmModelApi.updateStyle(styleId, {
      name: String(newForm.name).trim(),
      productId: productId.value ?? undefined,
      colorNo: String(newForm.colorNo).trim(),
      inkNo: oldStyle.value?.inkNo ?? undefined,
      inkMaterialId: oldStyle.value?.inkMaterialId ?? undefined,
      printSide: oldStyle.value?.printSide ?? undefined,
      printOptions: oldStyle.value?.printOptions ?? undefined,
      finish: oldStyle.value?.finish ?? undefined,
      mesh: oldStyle.value?.mesh ?? undefined,
      imageFileId: fileId,
      expectedRevision,
    })
    createdStyle.value = {
      ...createdStyle.value,
      ...(updated?.data || {}),
      revision: Number(updated?.data?.revision ?? expectedRevision + 1),
      imageFileId: fileId,
    }
  } catch (cause: any) {
    // 附件可能已写入但响应丢失：回读确认已绑定则视为成功，避免重复上传。
    const detail: any = await filmModelApi.styleDetail(styleId).catch(() => null)
    if (Number(detail?.data?.imageFileId || 0) === fileId) {
      createdStyle.value = { ...createdStyle.value, ...(detail?.data || {}), imageFileId: fileId }
    } else {
      throw cause
    }
  }
  stepDetails.value[1] = `已上传新样式图片（附件 #${fileId}）`
}

async function activateNewStyle() {
  if (!createdStyle.value) throw new Error('新样式尚未创建')
  if (createdStyle.value.status === styleStatusEnum.ACTIVE.value) return
  const styleId = Number(createdStyle.value.styleId)
  const detail: any = await filmModelApi.styleDetail(styleId)
  if (detail?.data?.status === styleStatusEnum.ACTIVE.value) {
    // 启用已成功但响应丢失时，重试按已启用处理，不重复调用启用接口。
    createdStyle.value = { ...createdStyle.value, ...(detail?.data || {}), status: styleStatusEnum.ACTIVE.value }
    stepDetails.value[2] = '新样式已启用并锁定'
    return
  }
  const revision = Number(detail?.data?.revision ?? createdStyle.value.revision ?? 0)
  const result: any = await filmModelApi.activateStyle(styleId, {
    expectedRevision: revision,
    reason: `改色：由旧样式 ${oldStyle.value?.styleNo || ''} 变更色号 ${String(newForm.colorNo).trim()}`.slice(0, 300),
  })
  createdStyle.value = {
    ...createdStyle.value,
    ...(result?.data || {}),
    status: styleStatusEnum.ACTIVE.value,
    revision: Number(result?.data?.revision ?? revision + 1),
  }
  stepDetails.value[2] = '新样式已启用并锁定'
}

async function createDraftVersion() {
  if (draftVersion.value) return
  const base = baseline.value
  if (!base || !oldStyle.value || !createdStyle.value) throw new Error('缺少版本基线或新样式')
  const fresh = await fetchAllVersions()
  if (!fresh.master) throw new Error('产品菲林主档已不存在，请刷新')
  const drafts = fresh.records.filter((row) => row.status === versionStatusEnum.DRAFT.value)
  if (drafts.length) throw new Error(`检测到未处理草稿 V${drafts[0].versionNo}，请先在「版本」抽屉处理`)
  const publishedNow = fresh.records.find((row) => row.status === versionStatusEnum.PUBLISHED.value)
  if (!publishedNow || Number(publishedNow.versionId) !== Number(base.published.versionId)) {
    throw new Error('当前已发布版本已变化，请关闭向导重新预览后再执行')
  }
  const oldId = Number(oldStyle.value.styleId)
  const newId = Number(createdStyle.value.styleId)
  const styleIds = base.styleIds.map((id) => (id === oldId ? newId : id))
  if (!styleIds.includes(newId)) styleIds.push(newId)
  const result: any = await filmVersionApi.createDraft(productId.value!, {
    sourceFilmId: base.sourceFilmId,
    styleIds: [...new Set(styleIds)].sort((left, right) => left - right),
    expectedRevision: Number(fresh.master.revision),
  })
  const draft = result?.data || null
  if (!draft?.versionId) throw new Error('新建草稿未返回版本ID')
  draftVersion.value = draft
  stepDetails.value[3] = `已创建草稿 V${draft.versionNo}`
}

async function publishNewVersion() {
  if (publishedVersion.value) return
  const versionId = Number(draftVersion.value?.versionId)
  if (!versionId) throw new Error('草稿版本尚未创建')
  const detail: any = await filmVersionApi.detail(productId.value!, versionId)
  const version = detail?.data?.version || {}
  if (version.status === versionStatusEnum.PUBLISHED.value) {
    // 发布已成功但响应丢失时，重试按已发布处理。
    publishedVersion.value = version
    stepDetails.value[4] = `已发布 V${version.versionNo ?? ''}，旧版本转为「已被取代」`
    return
  }
  if (version.status !== versionStatusEnum.DRAFT.value) throw new Error('草稿版本状态已变化，请刷新版本列表')
  const result: any = await filmVersionApi.publish(productId.value!, versionId, { expectedRevision: Number(version.revision) })
  publishedVersion.value = result?.data || version
  stepDetails.value[4] = `已发布 V${publishedVersion.value?.versionNo ?? ''}，旧版本转为「已被取代」`
}

/** 最后一步才停用旧样式；影响逐项确认，可保持的引用一律 KEEP，历史不重写。 */
async function disableOldStyle() {
  if (disabledOld.value) return
  const old = oldStyle.value
  if (!old) throw new Error('旧样式信息缺失')
  const previewResult: any = await filmModelApi.disableImpact(Number(old.styleId))
  const data = previewResult?.data
  if (!data?.style) throw new Error('停用影响预览未返回数据')
  if (data.style.status === styleStatusEnum.DISABLED.value) {
    disabledOld.value = true
    stepDetails.value[5] = '旧样式已是停用状态'
    return
  }
  const conflicts: string[] = []
  const items: { type: string; id: number; action: string }[] = []
  for (const group of data.groups || []) {
    for (const row of group.items || []) {
      const allowed: string[] = row.allowedActions || []
      if (!row.editable || allowed.includes('KEEP')) {
        if (row.editable) items.push({ type: group.type, id: Number(row.id), action: 'KEEP' })
        continue
      }
      conflicts.push(`${group.label} ${row.no}`)
    }
  }
  if (conflicts.length) {
    throw new Error(`旧样式还被 ${conflicts.join('、')} 单独引用，停用必须换绑；向导不改其他对象，请先在样式管理处理停用影响`)
  }
  const body = {
    expectedRevision: Number(data.style.revision),
    reason: `改色：停用旧样式 ${old.styleNo}，由新样式 ${createdStyle.value?.styleNo || ''} 接替`.slice(0, 300),
    items,
  }
  const signature = JSON.stringify(body)
  if (signature !== requestSignature) {
    requestSignature = signature
    requestId = newRequestId()
  }
  const result: any = await filmModelApi.applyDisableImpact(Number(old.styleId), { requestId, ...body })
  if (result?.data?.status && result.data.status !== styleStatusEnum.DISABLED.value) {
    throw new Error('停用接口未返回停用状态，请刷新后确认')
  }
  disabledOld.value = true
  if (old) old.status = styleStatusEnum.DISABLED.value
  stepDetails.value[5] = `旧样式 ${old.styleNo} 已停用，历史引用保留`
}

function close() {
  if (executing.value) return
  emit('update:modelValue', false)
}

function beforeClose(done: () => void) {
  if (executing.value) {
    ElMessage.warning('正在执行改色，请等待当前步骤结束')
    return
  }
  if (!hasPartialWork.value) {
    done()
    return
  }
  ElMessageBox.confirm(
    '改色尚未完成：已创建的新样式/草稿不会自动回滚，关闭后再次打开会从第一步重新开始。确定关闭？',
    '关闭改色向导',
    { type: 'warning', confirmButtonText: '关闭', cancelButtonText: '继续处理' },
  )
    .then(() => done())
    .catch(() => {})
}
</script>

<style scoped>
.color-wizard {
  min-height: 180px;
}
.identity {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 10px;
}
.wizard-steps {
  margin: 14px 0 6px;
}
.step-body {
  padding-top: 10px;
}
.muted {
  color: #909399;
  font-size: 12px;
  line-height: 20px;
}
.impact-line {
  margin-top: 10px;
}
.image-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.image-preview {
  width: 88px;
  height: 88px;
  border-radius: 4px;
  border: 1px solid var(--el-border-color);
}
.preview-alert {
  margin-top: 10px;
}
.exec-list {
  margin-top: 14px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  padding: 8px 12px;
}
.exec-item {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 30px;
}
.exec-label {
  font-size: 13px;
}
.cleanup-hint {
  margin-top: 4px;
  font-size: 12px;
  line-height: 20px;
}
</style>
