<template>
  <el-button v-if="showTrigger && hasBinding" link type="primary" size="small" @click="open">查看详情</el-button>
  <span v-else-if="showTrigger" class="empty">齐套时自动匹配网版</span>
  <el-dialog v-model="visible" title="网版关联资料" width="760px" append-to-body destroy-on-close>
    <div v-loading="loading">
      <el-alert v-if="error" :title="error" type="error" :closable="false">
        <el-button link type="primary" @click="load">重试</el-button>
      </el-alert>
      <el-alert v-if="row.printingSnapshot" title="以下为发布时记录的关联资料；未记录的信息不以当前资料补填。" type="info" :closable="false" />
      <el-alert v-else-if="draftBinding" title="这是手工录入后生成的草稿样式；关联菲林档案并在工序中选择后，才能提交工艺路线。" type="info" :closable="false" />
      <el-alert v-else-if="legacyBinding" title="这是旧印刷绑定，关联关系未核验，仅展示历史记录。请在本行的菲林档案选择器重新绑定；已发布规范需从工艺路线重新绑定后发布。" type="warning" :closable="false" />
      <el-alert v-else-if="!binding.defaultPlateId && frozenVersionNo" :title="`已按样式绑定菲林版本 V${frozenVersionNo}；网版由齐套/开工按冻结版本+样式自动匹配，非提交必填。`" type="info" :closable="false" />
      <el-alert v-else-if="!binding.defaultPlateId && (legacy.filmNo || legacy.screenNo || legacy.plateNo)" title="尚未选择实体网版，历史文字记录的关联关系未核验。" type="info" :closable="false" />
      <el-alert v-else-if="source?.availability === false" title="当前网版已不符合使用条件，请重新选择可用网版。" type="warning" :closable="false" />
      <el-descriptions :column="2" border class="source-info">
        <el-descriptions-item label="网版">{{ source?.plateNo || binding.defaultPlateNo || (legacy.plateNo ? `历史记录：${legacy.plateNo}（未核验）` : '') || (binding.defaultPlateId ? `网版 #${binding.defaultPlateId}` : '齐套时按版本+样式自动匹配') }}</el-descriptions-item>
        <el-descriptions-item label="网版状态">{{ source?.plateStatus ? ScreenPlateStatusEnum.getLabel(source.plateStatus) : '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="菲林">{{ binding.filmId ? printingIdentity(row) : filmLabel || source?.artworkNo || binding.artworkNo || legacy.filmNo || (draftBinding ? '待关联菲林' : '未记录') }}</el-descriptions-item>
        <el-descriptions-item v-if="draftBinding" label="草稿样式">{{ draftStyleNo }}</el-descriptions-item>
        <el-descriptions-item label="菲林版本">{{ frozenVersionNo ? `V${frozenVersionNo}` : binding.filmId ? '历史绑定（未冻结版本）' : source?.versionNo || binding.artworkVersionNo || (binding.artworkVersionId ? `版本 #${binding.artworkVersionId}` : '未记录') }}</el-descriptions-item>
        <el-descriptions-item label="实体底片编号">{{ copyLabel || source?.filmNo || '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="网框">{{ source?.frameNo || binding.defaultFrameNo || legacy.screenNo || '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="绷网记录">{{ source?.stretchId ? `#${source.stretchId}` : '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="绷网时间">{{ source?.stretchTime || '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="目数">{{ source?.mesh != null ? `${source.mesh} 目` : '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="登记张力">{{ source?.tensionNCm != null ? `${source.tensionNCm} N/cm` : '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="网布材质">{{ source?.stretchMaterial || '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="实际制版排布">{{ source?.layout || (row.printingSnapshot as any)?.plateLayout || '未记录' }}</el-descriptions-item>
        <el-descriptions-item label="网版位置">{{ source?.position || '未记录' }}</el-descriptions-item>
      </el-descriptions>
      <template v-if="styleImageRows.length">
        <el-divider content-position="left">覆盖色版图</el-divider>
        <div class="style-image-list">
          <div v-for="image in styleImageRows" :key="image.key" class="style-image-item">
            <el-image v-if="image.url" :src="image.url" :preview-src-list="[image.url]" preview-teleported fit="contain" class="style-image" />
            <div v-else class="style-image empty">未维护色版图</div>
            <span class="style-image-label">{{ image.label }}</span>
          </div>
        </div>
      </template>
      <template v-if="showStyles">
      <el-divider content-position="left">工序样式</el-divider>
      <ProcessStylesPicker :sources="plateSources" :model-value="styleRequirements" :readonly="readOnly || !!row.printingSnapshot || legacyBinding" @update:model-value="v => emit('update:requirements', v)" />
      <p v-if="!plateSources.length">未记录样式，不从当前资料补推历史。</p>
      </template>
      <template v-if="showRequirements">
        <el-divider content-position="left">固定印刷要求（当前工序）</el-divider>
        <template v-if="readOnly || row.printingSnapshot || legacyBinding"><p>{{ printingRequirements(row) }}</p></template>
        <el-form v-else label-width="110px" size="small">
          <p class="hint">按工序填写允许范围，网版的登记参数不会覆盖这些要求。</p>
          <el-form-item label="印刷位置"><el-input :model-value="requirement('position')" placeholder="印刷位置" @update:model-value="v => updateRequirement('position', v)" /></el-form-item>
          <el-form-item label="目数范围"><div class="range"><el-input :model-value="requirement('meshMin')" placeholder="目数下限" @update:model-value="v => updateRequirement('meshMin', v)" /><span>至</span><el-input :model-value="requirement('meshMax')" placeholder="目数上限" @update:model-value="v => updateRequirement('meshMax', v)" /></div></el-form-item>
          <el-form-item label="张力（N/cm）"><div class="range"><el-input :model-value="requirement('tensionMin')" placeholder="张力下限 N/cm" @update:model-value="v => updateRequirement('tensionMin', v)" /><span>至</span><el-input :model-value="requirement('tensionMax')" placeholder="张力上限 N/cm" @update:model-value="v => updateRequirement('tensionMax', v)" /></div></el-form-item>
        </el-form>
      </template>
    </div>
    <template #footer><el-button @click="visible = false">{{ readOnly ? '关闭' : '返回工序录入' }}</el-button></template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import ProcessStylesPicker from './ProcessStylesPicker.vue'
import { readSources } from './printStyles'
import { printingSearchApi, type PrintSearchRow } from '@/api/engineering/printingSearch'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'
import { printingBinding, printingIdentity, printingRequirements, type SpecProcessRow } from '@/views/engineering/product-spec/components/workSpecProcessRows'
import { attachmentApi } from '@/api/system/attachment'
const props = withDefaults(defineProps<{ row: SpecProcessRow; readOnly?: boolean; showStyles?: boolean; showTrigger?: boolean; showRequirements?: boolean }>(), { readOnly: true, showStyles: true, showTrigger: true, showRequirements: true })
const emit = defineEmits<{ 'update:requirements': [value: string] }>()
const visible = ref(false)
const loading = ref(false)
const error = ref('')
const source = ref<PrintSearchRow>()
const binding = computed(() => printingBinding(props.row))
const draftBinding = computed(() => {
  try { return JSON.parse(props.row.filmStyleJson || '{}')?.model === 'ROUTE_DRAFT' } catch { return false }
})
const draftStyleNo = computed(() => {
  try { return JSON.parse(props.row.filmStyleJson || '{}')?.styles?.[0]?.styleNo || '未生成' } catch { return '未生成' }
})
const legacyBinding = computed(() => !binding.value.filmId && !draftBinding.value)
const plateSources = computed(() => props.row.printingSnapshot ? ((props.row.printingSnapshot as any).plateSources || []) : readSources(source.value?.sourcesJson))
const filmLabel = computed(() => plateSources.value.map((item: any) => [item.filmNo, item.filmName].filter(Boolean).join(' ')).filter(Boolean).join(' / '))
const copyLabel = computed(() => plateSources.value.map((item: any) => item.copyNo).filter(Boolean).join(' / '))
const styleImageRows = computed(() => {
  if (!source.value) return []
  const images = source.value.styleImages || {}
  const rows: { key: string; label: string; url: string }[] = []
  for (const item of plateSources.value) {
    for (const style of item.styles || []) {
      const styleId = Number((style as any).styleId || 0)
      if (!styleId) continue
      const fileId = Number(images[String(styleId)] || (style as any).imageFileId || 0)
      rows.push({
        key: `${item.copyNo || item.filmNo || 'source'}-${styleId}`,
        label: `${style.styleNo || ''} ${style.name || ''}`.trim() || `#${styleId}`,
        url: fileId ? attachmentApi.downloadUrl(fileId) : '',
      })
    }
  }
  return rows
})
const styleRequirements = computed(() => props.row.printingSnapshot ? JSON.stringify((props.row.printingSnapshot as any).requirements || {}) : props.row.printRequirements)
const legacy = computed(() => {
  if (props.row.printingSnapshot) return {}
  try { return JSON.parse(props.row.customProcessParams || '{}') || {} } catch { return {} }
})
const frozenVersionNo = computed(() => {
  try {
    const raw = props.row.filmStyleJson
    const snapshot = raw ? (typeof raw === 'string' ? JSON.parse(raw) : raw) : null
    const versionNo = Number(snapshot?.versionNo ?? props.row.filmVersionNo ?? 0)
    return versionNo > 0 ? versionNo : 0
  } catch {
    return Number(props.row.filmVersionNo) || 0
  }
})
const hasBinding = computed(() => !!(binding.value.defaultPlateId || binding.value.filmId || frozenVersionNo.value || binding.value.printRequirements || binding.value.requirements || legacy.value.filmNo || legacy.value.screenNo || legacy.value.plateNo))
let generation = 0
async function load() {
  const current = ++generation
  source.value = undefined
  error.value = ''
  loading.value = false
  if (props.row.printingSnapshot || legacyBinding.value || !binding.value.defaultPlateId) return
  loading.value = true
  try {
    const response = await printingSearchApi.plate(Number(binding.value.defaultPlateId))
    if (current !== generation) return
    if (!response.data || Number(response.data.plateId) !== Number(binding.value.defaultPlateId)) throw new Error('网版关联资料不匹配')
    source.value = response.data
  } catch {
    if (current === generation) error.value = '网版关联资料加载失败，请重试'
  } finally { if (current === generation) loading.value = false }
}
function open() { visible.value = true; void load() }
defineExpose({ open })
function requirement(key: string) {
  try { return String(JSON.parse(props.row.printRequirements || '{}')?.[key] ?? '') } catch { return '' }
}
function updateRequirement(key: string, value: string) {
  if (!props.showRequirements) return
  let requirements: Record<string, unknown>
  try { requirements = JSON.parse(props.row.printRequirements || '{}') } catch { requirements = {} }
  if (!requirements || typeof requirements !== 'object' || Array.isArray(requirements)) requirements = {}
  if (!value.trim()) delete requirements[key]
  else requirements[key] = key !== 'position' && Number.isFinite(Number(value)) ? Number(value) : value.trim()
  emit('update:requirements', JSON.stringify(requirements))
}
watch(() => [binding.value.defaultPlateId, binding.value.filmId, props.row.printingSnapshot], () => { if (visible.value) void load() })
watch(visible, value => { if (!value) { generation++; loading.value = false } })
onBeforeUnmount(() => generation++)
</script>

<style scoped>
.empty, .hint { color: var(--el-text-color-secondary); font-size: 12px; }
.source-info { margin-top: 12px; }
.range { display: flex; align-items: center; gap: 8px; width: 100%; }
.style-image-list { display: flex; flex-wrap: wrap; gap: 12px; }
.style-image-item { width: 132px; display: flex; flex-direction: column; gap: 6px; align-items: center; }
.style-image { width: 132px; height: 132px; border: 1px solid var(--el-border-color-light); border-radius: 6px; background: var(--el-fill-color-lighter); }
.style-image.empty { display: flex; align-items: center; justify-content: center; color: var(--el-text-color-secondary); font-size: 12px; }
.style-image-label { font-size: 12px; color: var(--el-text-color-secondary); text-align: center; }
</style>
