<template>
  <div class="current-plate-info">
    <template v-if="compact">
      <span v-if="sourcesError" class="error">{{ sourcesError }}</span>
      <span v-else-if="!sources.length" class="muted">未记录菲林样式</span>
      <div v-for="source in sources" :key="source.copyId || source.filmId" class="source-summary">
        <strong>{{ source.copyNo || source.filmNo || '片号未记录' }}</strong>
        <div>{{ source.styles.map(style => style.name || style.styleNo).join(' / ') || '未记录样式' }}</div>
      </div>
    </template>
    <template v-else>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="网版编号">{{ plate.plateNo || '-' }}</el-descriptions-item>
        <el-descriptions-item label="网版状态"><el-tag :type="ScreenPlateStatusEnum.getTagProps(plate.status).type">{{ ScreenPlateStatusEnum.getLabel(plate.status) || plate.status || '未知' }}</el-tag></el-descriptions-item>
        <el-descriptions-item label="印刷位置">{{ plate.position || '-' }}</el-descriptions-item>
        <el-descriptions-item label="制版人">{{ plate.createdBy || '-' }}</el-descriptions-item>
        <el-descriptions-item label="放行人">{{ plate.releasedBy || (plate.status === ScreenPlateStatusEnum.RELEASED.value ? '未记录' : '尚未放行') }}</el-descriptions-item>
        <el-descriptions-item label="放行时间">{{ plate.releasedTime || '-' }}</el-descriptions-item>
      </el-descriptions>
      <p v-if="plate.status === ScreenPlateStatusEnum.PENDING.value" class="notice">该网版待检验，暂不可用于工艺路线；框体正常不代表网版已放行。</p>
      <p v-else-if="plate.status === ScreenPlateStatusEnum.FAILED.value" class="error">该网版检验不合格，暂不可用于工艺路线。</p>
      <div class="section-head">菲林与印刷样式</div>
      <el-alert v-if="sourcesError" :title="sourcesError" type="error" :closable="false" />
      <el-empty v-else-if="!sources.length" description="该网版未记录菲林样式" :image-size="48" />
      <div v-for="source in sources" :key="source.copyId || source.filmId" class="source-card">
        <strong>{{ source.copyNo || source.filmNo || '片号未记录' }}</strong>
        <span class="source-version">{{ [source.artworkNo, source.versionNo].filter(Boolean).join(' / ') }}</span>
        <div v-for="style in source.styles" :key="style.styleNo" class="style-row">
          <span>{{ style.name || style.styleNo }}</span><span class="muted">色号：{{ style.inkColor || '未记录' }}</span>
        </div>
      </div>
      <template v-if="!filmModel">
      <div class="section-head">覆盖图案（{{ patterns.length }}）</div>
      <el-alert v-if="patternsError" :title="patternsError" type="error" :closable="false">
        <el-button link type="primary" @click="loadPatterns">重试</el-button>
      </el-alert>
      <div v-else-if="patternsLoading" class="muted">正在读取覆盖图案…</div>
      <template v-else>
        <el-empty v-if="!patterns.length" description="该网版还没有挂图案，可在下方选择图案挂上" :image-size="48" />
        <div v-else class="pattern-list">
          <el-tag v-for="pattern in patterns" :key="pattern.artworkId" type="info" effect="plain" size="large">
            {{ patternLabel(pattern) }}
          </el-tag>
        </div>
      </template>
      <div v-if="allowAttach && !filmModel" class="pattern-actions">
        <el-button v-hasPermi="['engineering:resource:edit']" type="primary" plain @click="emit('attach')">挂图案</el-button>
        <span class="muted">一张网版可挂多个图案；同一图案重复挂不会产生重复行。</span>
      </div>
      </template>
      <div class="section-head">网版作业 / 检验记录</div>
      <el-table :data="plate.history || []" size="small" border>
        <el-table-column label="动作" width="110"><template #default="{ row }">{{ actionLabel(row.actionType) }}</template></el-table-column>
        <el-table-column label="结果" width="110"><template #default="{ row }">{{ ScreenPlateStatusEnum.getLabel(row.afterStatus) || row.afterStatus || '-' }}</template></el-table-column>
        <el-table-column prop="description" label="记录" min-width="180" />
        <el-table-column prop="operator" label="操作人" width="100" />
        <el-table-column prop="operateTime" label="时间" width="165" />
      </el-table>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ScreenPlateStatusEnum } from '@/enums/engineering/resource'
import { readSources } from '@/components/printing/printStyles'
import { screenPlatePatternApi } from '@/api/product/film'

/** 网版覆盖图案行：图案号 + 图案名称（dev-20261201-006 接口）。 */
interface PlatePatternRow {
  artworkId: number
  artworkNo?: string | null
  artworkName?: string | null
  family?: string | null
}

const props = withDefaults(defineProps<{ plate: any; compact?: boolean; allowAttach?: boolean }>(), { compact: false, allowAttach: false })
const emit = defineEmits<{ attach: [] }>()
const parsed = computed(() => {
  try {
    const sources = readSources(props.plate.sourcesJson)
    if (sources.some(source => !source || !Array.isArray(source.styles) || source.styles.some(style => !style || typeof style !== 'object'))) throw new Error('缺少样式')
    return { sources, error: '' }
  } catch { return { sources: [], error: '菲林样式资料格式异常' } }
})
const sources = computed(() => parsed.value.sources)
const filmModel = computed(() => sources.value.some(source => source.model === 'FILM'))
const sourcesError = computed(() => parsed.value.error)
function actionLabel(action: string) {
  return ({ create: '制版', release: '检验放行', fail: '检验不合格', wash: '洗版', scrap: '报废', clean: '清洁' } as Record<string, string>)[action] || action
}

const patterns = ref<PlatePatternRow[]>([])
const patternsLoading = ref(false)
const patternsError = ref('')
let patternsGeneration = 0

function patternLabel(pattern: PlatePatternRow) {
  return [pattern.artworkNo || `图案 #${pattern.artworkId}`, pattern.artworkName].filter(Boolean).join(' · ')
}

/** 只读当前网版的覆盖图案；挂图案后由父组件调用 reload() 立即刷新。 */
async function loadPatterns() {
  const plateId = Number(props.plate?.plateId)
  const current = ++patternsGeneration
  if (props.compact || filmModel.value || !plateId) {
    patterns.value = []
    patternsLoading.value = false
    patternsError.value = ''
    return
  }
  patternsLoading.value = true
  patternsError.value = ''
  try {
    const response: any = await screenPlatePatternApi.patterns(plateId)
    if (current !== patternsGeneration) return
    const rows = Array.isArray(response?.data) ? response.data : []
    patterns.value = rows.filter((row: any) => Number(row?.artworkId) > 0)
  } catch (error: any) {
    if (current !== patternsGeneration) return
    patterns.value = []
    patternsError.value = error?.response?.data?.message || error?.message || '网版覆盖图案读取失败'
  } finally {
    if (current === patternsGeneration) patternsLoading.value = false
  }
}

watch(() => [props.compact, props.plate?.plateId, props.plate?.revision], loadPatterns, { immediate: true })
onBeforeUnmount(() => { patternsGeneration++ })
defineExpose({ reload: loadPatterns, patterns })
</script>

<style scoped>
.muted, .source-version { color: var(--el-text-color-secondary); }
.source-version { margin-left: 12px; font-size: 12px; }
.error { color: var(--el-color-danger); }
.notice { color: var(--el-color-warning-dark-2); }
.section-head { font-weight: 600; margin: 16px 0 8px; }
.source-card { border: 1px solid var(--el-border-color-light); border-radius: 6px; padding: 12px; margin-bottom: 8px; }
.style-row { display: flex; gap: 24px; margin-top: 8px; }
.source-summary + .source-summary { margin-top: 6px; }
.pattern-list { display: flex; flex-wrap: wrap; gap: 8px; }
.pattern-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; margin-top: 10px; font-size: 12px; }
</style>
