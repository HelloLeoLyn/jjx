<template>
  <el-drawer v-model="visible" title="色版详情" size="min(720px, 100vw)" class="style-detail-drawer" destroy-on-close>
    <template #header>
      <div class="detail-heading">
        <div v-if="!detailLoading && !detailError" class="detail-title">{{ styleRow.name || '色版详情' }} <el-tag size="small" :type="StyleStatusEnum.getTagProps(styleRow.status).type">{{ StyleStatusEnum.getLabel(styleRow.status) }}</el-tag><el-tag v-if="members.length" size="small" type="info">共版 · {{ members.length + 1 }} 色版</el-tag></div>
        <div v-else class="detail-title">色版详情</div>
        <div v-if="!detailLoading && !detailError" class="muted identity-line"><span>色版号：{{ styleRow.styleNo }}</span><span>所属产品：{{ productLabel }}</span></div>
        <el-button v-if="activeStyleId !== props.styleRow.styleId" link type="primary" @click="activeStyleId = props.styleRow.styleId">返回原色版</el-button>
      </div>
    </template>
    <p v-if="detailLoading" role="status">正在加载色版详情…</p>
    <p v-else-if="detailError" role="alert">{{ detailError }} <el-button link type="primary" @click="loadDetail">重试</el-button></p>
    <div v-else class="detail-content">
      <section class="pattern" aria-label="色版图案">
        <FilmStylePreview :style-id="styleRow.styleId" :image-file-id="styleRow.imageFileId ?? null" large />
        <p class="muted">色版图案 · 点击图片放大</p>
      </section>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="色号">
          {{ styleRow.colorNo || '未填写' }}
          <el-button v-if="styleRow.colorNo && canViewColor" link type="primary" @click="showColor">查看色号档案</el-button>
        </el-descriptions-item>
        <el-descriptions-item label="目数">{{ styleRow.mesh == null ? '未填写' : `${styleRow.mesh} 目` }}</el-descriptions-item>
        <el-descriptions-item label="印刷要求" :span="2">
          <div class="print-tags"><el-tag v-for="tag in printTags" :key="tag" size="small" effect="plain">{{ tag }}</el-tag><span v-if="!printTags.length">未填写</span></div>
        </el-descriptions-item>
        <el-descriptions-item label="色版备注" :span="2"><div class="remark">{{ styleRow.finish || '未填写' }}</div></el-descriptions-item>
        <el-descriptions-item label="本行生效版本"><el-tag size="small" type="info">{{ styleRow.effectiveVersionNo ? `V${styleRow.effectiveVersionNo}` : '未入版本' }}</el-tag></el-descriptions-item>
        <el-descriptions-item label="规范最新版本">{{ latestVersionNo ? `V${latestVersionNo}` : '尚未发布' }}</el-descriptions-item>
      </el-descriptions>
      <p class="muted version-help">生效版本记录本色版行的内容来源；内容未变化时可继续使用旧版，不代表异常。</p>
      <section class="design-section">
        <el-button link type="primary" :disabled="!styleRow.effectiveVersionId" :aria-expanded="designExpanded" @click="toggleDesign">{{ designExpanded ? '收起' : '查看' }}完整设计图（本行生效版{{ styleRow.effectiveVersionNo ? ` V${styleRow.effectiveVersionNo}` : '' }}）</el-button>
        <div v-if="designExpanded" class="design-preview">
          <p v-if="designLoading" role="status">正在加载设计图…</p>
          <p v-else-if="designError" role="alert">{{ designError }} <el-button link @click="loadDesign">重试</el-button></p>
          <el-image v-else-if="designUrl" :src="designUrl" :preview-src-list="[designUrl]" preview-teleported fit="contain" class="design-image"><template #error>设计图加载失败</template></el-image>
          <p v-else class="muted">本行生效版本未保存完整设计图</p>
        </div>
      </section>
      <section class="co-plate-section" aria-label="共版关系">
        <h4>共版关系<span v-if="members.length" class="muted"> · 共 {{ members.length + 1 }} 个色版（含当前）</span></h4>
        <p v-if="!members.length" class="muted empty-line">未关联共版</p>
        <ul v-else class="co-plate-members">
          <li v-for="member in members" :key="member.styleId">
            <div class="member-product">{{ identityProduct(member) }}</div>
            <el-button link type="primary" @click="activeStyleId = member.styleId">{{ member.styleNo }}</el-button>
            <span class="member-name">{{ member.name || '未命名色版' }}</span>
          </li>
        </ul>
      </section>
      <section aria-label="关联资源">
        <h4>关联资源</h4>
        <div class="resource-buttons">
          <el-button :aria-expanded="resourceKind === 'COPY'" @click="toggleResources('COPY')">可用底片（含共版）· {{ styleRow.availableCopyCount }}</el-button>
          <el-button :aria-expanded="resourceKind === 'PLATE'" @click="toggleResources('PLATE')">可用网版（含共版）· {{ styleRow.availablePlateCount }}</el-button>
        </div>
        <FilmStyleResources v-if="resourceKind && modelValue" :key="`${styleRow.styleId}-${resourceKind}`" :style-id="styleRow.styleId" :kind="resourceKind" />
      </section>
      <section class="style-history" aria-label="状态记录">
        <h4>状态记录</h4>
        <p v-if="historyLoading" role="status">正在加载状态记录…</p>
        <p v-else-if="historyError" role="alert">{{ historyError }} <el-button link type="primary" @click="loadHistory(historyPage)">重试</el-button></p>
        <p v-else-if="!history.length" class="muted">暂无状态记录</p>
        <template v-else>
          <el-timeline>
            <el-timeline-item v-for="record in history" :key="record.maintenanceId" :timestamp="historyTime(record)">
              <el-tag size="small" effect="plain">{{ actionLabel(record.actionType) }}</el-tag> {{ record.operator || '操作人未记录' }}
              <p v-if="record.description" class="history-description">{{ record.description }}</p>
            </el-timeline-item>
          </el-timeline>
          <el-pagination v-if="historyTotal > historySize" size="small" :current-page="historyPage" :page-size="historySize" :total="historyTotal" layout="prev, pager, next, total" @current-change="loadHistory" />
        </template>
      </section>
    </div>
    <el-dialog v-model="colorVisible" title="色号档案（只读）" width="min(480px, 94vw)" append-to-body>
      <p v-if="colorLoading" role="status">正在查询色号档案…</p>
      <p v-else-if="colorError" role="alert">{{ colorError }} <el-button link @click="showColor">重试</el-button></p>
      <el-descriptions v-else-if="color" :column="1" border size="small">
        <el-descriptions-item label="色号">{{ color.code }}</el-descriptions-item>
        <el-descriptions-item label="名称">{{ color.label || '未填写' }}</el-descriptions-item>
        <el-descriptions-item label="色卡">{{ color.book || '未填写' }}</el-descriptions-item>
        <el-descriptions-item label="色组">
          <span v-if="color.groups?.length" class="color-groups">
            <el-tag v-for="group in color.groups" :key="group" size="small" type="info">{{ group }}</el-tag>
          </span>
          <span v-else>未填写</span>
        </el-descriptions-item>
      </el-descriptions>
      <p v-else>未匹配到已启用的色号档案，保留原色号：{{ styleRow.colorNo }}</p>
    </el-dialog>
  </el-drawer>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { hasPermi } from '@/directives'
import { filmModelApi, filmVersionApi, type FilmStyleLibraryRow, type FilmStyleDetailView, type FilmStyleIdentity } from '@/api/product/film'
import { colorSampleApi, type ColorSample } from '@/api/engineering/colorSample'
import { attachmentApi } from '@/api/system/attachment'
import { StyleStatusEnum } from '@/enums/product/film'
import { printMethodText, readPrintRequirements } from '@/utils/printRequirements'
import FilmStylePreview from '@/components/printing/FilmStylePreview.vue'
import FilmStyleResources from './FilmStyleResources.vue'
const props = defineProps<{
  modelValue: boolean
  styleRow: FilmStyleLibraryRow & { availableCopyCount: number; availablePlateCount: number }
  product: { productId: number; productCode: string; productName: string }
  latestVersionNo?: number | null
}>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const visible = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) })
const activeStyleId = ref(props.styleRow.styleId)
const detail = ref<FilmStyleDetailView | null>(null)
const detailLoading = ref(false)
const detailError = ref('')
let detailSequence = 0
const styleRow = computed(() => detail.value?.style || props.styleRow)
const members = computed(() => detail.value?.members || [])
const product = computed(() => detail.value ? {
  productId: Number(detail.value.style.productId) || 0,
  productCode: detail.value.style.productCode || '',
  productName: detail.value.style.productName || '',
} : props.product)
const latestVersionNo = computed(() => detail.value ? detail.value.latestVersionNo : props.latestVersionNo)
function identityProduct(identity: Pick<FilmStyleIdentity, 'productCode' | 'productName'>) {
  return [...new Set([identity.productCode?.trim(), identity.productName?.trim()].filter(Boolean))].join(' · ') || '产品未记录'
}
const productLabel = computed(() => identityProduct(product.value))
async function loadDetail() {
  const current = ++detailSequence
  detailLoading.value = true; detailError.value = ''; detail.value = null
  try {
    const response = await filmModelApi.styleDetailView(activeStyleId.value)
    if (current !== detailSequence) return
    if (Number(response.data?.style?.styleId) !== activeStyleId.value || !Array.isArray(response.data?.members))
      throw new Error('色版详情返回不完整')
    detail.value = response.data
  } catch (cause: any) {
    if (current === detailSequence) detailError.value = cause?.message || '色版详情加载失败'
  } finally { if (current === detailSequence) detailLoading.value = false }
}
const canViewColor = computed(() => hasPermi(['ink:view']))
const printTags = computed(() => {
  const requirements = readPrintRequirements(styleRow.value.printOptions, styleRow.value.printSide || '')
  return [...new Set([printMethodText(styleRow.value.printSide), requirements.direction, ...requirements.tags].filter(Boolean))]
})
const resourceKind = ref<'COPY' | 'PLATE' | null>(null)
function toggleResources(kind: 'COPY' | 'PLATE') { resourceKind.value = resourceKind.value === kind ? null : kind }
const history = ref<Record<string, any>[]>([])
const historyLoading = ref(false)
const historyError = ref('')
const historyPage = ref(1)
const historyTotal = ref(0)
const historySize = 5
let historySequence = 0
const actionLabels: Record<string, string> = { ACTIVATE: '启用', VOID: '作废', DISABLE: '停用', disableStyle: '停用', updateStyle: '编辑', deleteStyle: '删除' }
function actionLabel(value: unknown) { return actionLabels[String(value)] || String(value || '操作') }
function historyTime(row: Record<string, any>) { return String(row.operateTime || '').replace('T', ' ').slice(0, 19) }
async function loadHistory(page = 1) {
  const current = ++historySequence
  historyPage.value = page; history.value = []; historyLoading.value = true; historyError.value = ''
  try {
    const response: any = await filmModelApi.styleHistory(activeStyleId.value, page, historySize)
    if (current !== historySequence) return
    if (!Array.isArray(response?.data?.records)) throw new Error('状态记录返回不完整')
    history.value = response.data.records; historyTotal.value = Number(response.data.total ?? history.value.length)
  } catch (cause: any) { if (current === historySequence) historyError.value = cause?.message || '状态记录加载失败' }
  finally { if (current === historySequence) historyLoading.value = false }
}
const designExpanded = ref(false)
const designLoading = ref(false)
const designError = ref('')
const designUrl = ref('')
let designSequence = 0
async function toggleDesign() {
  designExpanded.value = !designExpanded.value
  if (designExpanded.value) await loadDesign()
}
async function loadDesign() {
  const versionId = styleRow.value.effectiveVersionId
  if (!versionId) return
  const current = ++designSequence
  designLoading.value = true; designError.value = ''; designUrl.value = ''
  try {
    const response: any = await filmVersionApi.detail(product.value.productId, versionId)
    if (current !== designSequence) return
    if (Number(response?.data?.version?.versionId) !== versionId || !response.data.content) throw new Error('生效版本设计资料返回不完整')
    const id = Number(response.data.content.sourceFilm?.designFileId)
    designUrl.value = id > 0 ? attachmentApi.downloadUrl(id) : ''
  } catch (cause: any) { if (current === designSequence) designError.value = cause?.message || '生效版本设计图加载失败' }
  finally { if (current === designSequence) designLoading.value = false }
}
const colorVisible = ref(false)
const colorLoading = ref(false)
const colorError = ref('')
const color = ref<ColorSample | null>(null)
let colorSequence = 0
async function showColor() {
  const current = ++colorSequence
  colorVisible.value = true; colorLoading.value = true; colorError.value = ''; color.value = null
  try {
    const response = await colorSampleApi.list({ keyword: styleRow.value.colorNo || '', limit: 100 })
    if (current !== colorSequence) return
    color.value = (response.data || []).find(row => row.code.trim().toUpperCase() === styleRow.value.colorNo?.trim().toUpperCase()) || null
  } catch (cause: any) { if (current === colorSequence) colorError.value = cause?.message || '色号档案查询失败' }
  finally { if (current === colorSequence) colorLoading.value = false }
}
function invalidate() { detailSequence++; historySequence++; designSequence++; colorSequence++ }
watch(() => [props.modelValue, props.styleRow.styleId, props.product.productId], () => {
  activeStyleId.value = props.styleRow.styleId
})
watch(() => [props.modelValue, activeStyleId.value], () => {
  invalidate(); resourceKind.value = null; designExpanded.value = false; designUrl.value = ''; colorVisible.value = false
  detail.value = null; detailError.value = ''; detailLoading.value = false
  history.value = []; historyTotal.value = 0; historyPage.value = 1; historyError.value = ''; historyLoading.value = false
  if (props.modelValue) { void loadDetail(); void loadHistory(1) }
}, { immediate: true })
onBeforeUnmount(invalidate)
</script>
<style scoped>
.detail-title { font-size: 17px; font-weight: 600; display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin-bottom: 6px; overflow-wrap: anywhere; }
.detail-content { display: flex; flex-direction: column; gap: 14px; }
.style-detail-drawer :deep(.el-drawer__header) { margin-bottom: 14px; }
.identity-line { display: flex; flex-wrap: wrap; gap: 2px 16px; overflow-wrap: anywhere; }
.pattern :deep(.style-preview-large) { height: 160px; }
.pattern { min-height: 70px; text-align: center; background: var(--el-fill-color-lighter); border-radius: 6px; padding: 12px; }
.pattern p { margin: 4px 0 0; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; }
.print-tags, .resource-buttons { display: flex; flex-wrap: wrap; gap: 8px; }
.resource-buttons .el-button { margin: 0; }
.remark, .history-description { white-space: pre-wrap; overflow-wrap: anywhere; }
.version-help { margin: -8px 0 0; }
h4 { font-size: 14px; margin: 0 0 12px; }
.design-preview { margin-top: 10px; }
.design-image { width: 100%; height: 230px; }
.history-description { margin: 6px 0 0; font-size: 13px; color: var(--el-text-color-secondary); }
.el-pagination { justify-content: flex-end; }
.co-plate-members { list-style: none; margin: 0; padding: 0; max-height: 230px; overflow: auto; border: 1px solid var(--el-border-color-lighter); border-radius: 6px; }
.color-groups { display: inline-flex; flex-wrap: wrap; gap: 4px; }
.co-plate-members li { display: grid; grid-template-columns: minmax(0, 1fr) auto minmax(90px, 1fr); align-items: center; gap: 10px; padding: 10px 12px; font-size: 13px; }
.co-plate-members li + li { border-top: 1px solid var(--el-border-color-lighter); }
.member-product, .member-name { overflow-wrap: anywhere; }
.member-product { font-weight: 500; }
.member-name { color: var(--el-text-color-secondary); }
.empty-line, .style-history > p { margin: 0; }
@media(max-width: 480px) { .co-plate-members li { grid-template-columns: 1fr; gap: 4px; justify-items: start; } }
@media(max-width: 480px) { .detail-title { font-size: 15px; flex-wrap: wrap; } }
</style>
