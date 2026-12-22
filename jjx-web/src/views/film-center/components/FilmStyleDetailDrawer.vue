<template>
  <el-drawer v-model="visible" title="色版详情" size="min(640px, 100vw)" class="style-detail-drawer" destroy-on-close>
    <template #header>
      <div class="detail-heading">
        <div class="detail-title">{{ styleRow.name || '色版详情' }} <el-tag size="small" :type="StyleStatusEnum.getTagProps(styleRow.status).type">{{ StyleStatusEnum.getLabel(styleRow.status) }}</el-tag></div>
        <div class="muted">{{ styleRow.styleNo }} · {{ product.productCode }} {{ product.productName }}</div>
      </div>
    </template>
    <div class="detail-content">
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
      <section aria-label="关联资源">
        <h4>关联资源</h4>
        <div class="resource-buttons">
          <el-button :aria-expanded="resourceKind === 'COPY'" @click="toggleResources('COPY')">底片 · 可用 {{ styleRow.availableCopyCount }}</el-button>
          <el-button :aria-expanded="resourceKind === 'PLATE'" @click="toggleResources('PLATE')">网版 · 可用 {{ styleRow.availablePlateCount }}</el-button>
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
        <el-descriptions-item label="色组">{{ color.group || '未填写' }}</el-descriptions-item>
      </el-descriptions>
      <p v-else>未匹配到已启用的色号档案，保留原色号：{{ styleRow.colorNo }}</p>
    </el-dialog>
  </el-drawer>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { hasPermi } from '@/directives'
import { filmModelApi, filmVersionApi, type FilmStyleLibraryRow } from '@/api/product/film'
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
const canViewColor = computed(() => hasPermi(['ink:view']))
const printTags = computed(() => {
  const requirements = readPrintRequirements(props.styleRow.printOptions, props.styleRow.printSide || '')
  return [...new Set([printMethodText(props.styleRow.printSide), requirements.direction, ...requirements.tags].filter(Boolean))]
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
    const response: any = await filmModelApi.styleHistory(props.styleRow.styleId, page, historySize)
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
  const versionId = props.styleRow.effectiveVersionId
  if (!versionId) return
  const current = ++designSequence
  designLoading.value = true; designError.value = ''; designUrl.value = ''
  try {
    const response: any = await filmVersionApi.detail(props.product.productId, versionId)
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
    const response = await colorSampleApi.list({ keyword: props.styleRow.colorNo || '', limit: 100 })
    if (current !== colorSequence) return
    color.value = (response.data || []).find(row => row.code.trim().toUpperCase() === props.styleRow.colorNo?.trim().toUpperCase()) || null
  } catch (cause: any) { if (current === colorSequence) colorError.value = cause?.message || '色号档案查询失败' }
  finally { if (current === colorSequence) colorLoading.value = false }
}
function invalidate() { historySequence++; designSequence++; colorSequence++ }
watch(() => [props.modelValue, props.styleRow.styleId, props.product.productId], () => {
  invalidate(); resourceKind.value = null; designExpanded.value = false; designUrl.value = ''; colorVisible.value = false
  history.value = []; historyTotal.value = 0; historyPage.value = 1; historyError.value = ''; historyLoading.value = false
  if (props.modelValue) void loadHistory(1)
}, { immediate: true })
onBeforeUnmount(invalidate)
</script>
<style scoped>
.detail-title { font-size: 17px; font-weight: 600; display: flex; gap: 10px; align-items: center; margin-bottom: 6px; }
.detail-content { display: flex; flex-direction: column; gap: 16px; }
.pattern { min-height: 70px; text-align: center; background: var(--el-fill-color-lighter); border-radius: 6px; padding: 12px; }
.pattern p { margin: 8px 0 0; }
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
@media(max-width: 480px) { .detail-title { font-size: 15px; flex-wrap: wrap; } }
</style>
