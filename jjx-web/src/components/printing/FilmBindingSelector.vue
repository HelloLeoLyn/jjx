<template>
  <div>
    <el-select :model-value="filmId" remote filterable clearable :remote-method="search" :disabled="disabled" :loading="loading" placeholder="选择菲林档案" style="width:100%" @change="chooseFilm">
      <el-option v-if="filmId && !options.some(row => row.filmId === filmId)" :value="filmId" :label="snapshot?.filmNo || `档案 #${filmId}`" />
      <el-option v-for="row in options" :key="row.filmId" :value="row.filmId" :label="`${row.filmNo} ${row.name || ''}`" />
    </el-select>
    <small v-if="!filmId && legacyLabel">历史绑定：{{ legacyLabel }}</small>
    <el-checkbox-group v-if="styles.length" v-model="selected" :disabled="disabled" @change="publish">
      <el-checkbox v-for="style in styles" :key="style.styleId" :value="style.styleId" :disabled="!isFilmStyleBindable(style.status)">{{ style.styleNo }} {{ style.name }} · {{ style.inkColor ?? style.colorNo }}{{ isFilmStyleBindable(style.status) ? '' : `（${StyleStatusEnum.getLabel(style.status)}）` }}</el-checkbox>
    </el-checkbox-group>
    <small v-if="error" class="error">{{ error }}</small>
    <FilmPlateSelector v-if="filmId && filmStyleJson" :film-id="filmId" :film-style-json="filmStyleJson" :requirements="requirements" :model-value="plateId" :plate-no="plateNo" :disabled="disabled" @select="choosePlate" />
  </div>
</template>
<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
import { isFilmStyleBindable, StyleStatusEnum } from '@/enums/product/film'
import FilmPlateSelector from './FilmPlateSelector.vue'
const props = defineProps<{ filmId?: number | null; filmStyleJson?: string | null; requirements?: string | null; plateId?: number | null; plateNo?: string | null; disabled?: boolean; legacyLabel?: string }>()
const emit = defineEmits<{ change: [patch: any] }>()
const options = ref<any[]>([]), styles = ref<any[]>([]), selected = ref<number[]>([]), snapshot = ref<any>(null)
const loading = ref(false), error = ref('')
let generation = 0, searchGeneration = 0
function parse(raw: any) { return typeof raw === 'string' ? JSON.parse(raw) : raw }
function needsCompletion(rows: any[]) {
  return rows.some(row => !row?.status || !row?.name || !row?.styleNo || (!row?.inkColor && !row?.colorNo))
}
/** 旧快照可能缺少状态/资料：用接口同 ID 样式补全缺项，快照已有值优先，避免未补全时显示“未知”。 */
function mergeStyle(apiStyle: any, snapshotStyle: any) {
  const merged = { ...apiStyle }
  for (const [key, value] of Object.entries(snapshotStyle || {})) {
    if (value === undefined || value === null || (key === 'status' && value === '')) continue
    merged[key] = value
  }
  return merged
}
watch(() => [props.filmId, props.filmStyleJson], async () => {
  const current = ++generation
  error.value = ''; snapshot.value = null; styles.value = []; selected.value = []
  if (!props.filmId) return
  try {
    snapshot.value = parse(props.filmStyleJson) || null
    selected.value = (snapshot.value?.styles || []).map((row: any) => Number(row.styleId))
    styles.value = snapshot.value?.styles || []
    if (props.disabled && !needsCompletion(styles.value)) return
    const response: any = await filmModelApi.filmDetail(props.filmId)
    if (current !== generation) return
    const apiById = new Map<number, any>()
    for (const style of response?.data?.styles || []) apiById.set(Number(style.styleId), style)
    const merged: any[] = []
    const seen = new Set<number>()
    for (const row of snapshot.value?.styles || []) {
      const id = Number(row.styleId)
      if (!id) continue
      seen.add(id)
      const apiStyle = apiById.get(id)
      merged.push(apiStyle ? mergeStyle(apiStyle, row) : row)
    }
    for (const style of response?.data?.styles || [])
      if (!seen.has(Number(style.styleId))) merged.push(style)
    styles.value = merged
  } catch (reason: any) { if (current === generation) error.value = reason?.message || '档案样式读取失败' }
}, { immediate: true })
async function search(keyword = '') {
  const current = ++searchGeneration; loading.value = true
  try {
    const response: any = await filmModelApi.films({ keyword: keyword.trim() || undefined, pageNum: 1, pageSize: 50 })
    if (current === searchGeneration) options.value = response?.data?.records || []
  } catch (reason: any) { if (current === searchGeneration) error.value = reason?.message || '档案查询失败' }
  finally { if (current === searchGeneration) loading.value = false }
}
async function chooseFilm(id: number | null | undefined) {
  const current = ++generation
  if (!id) { loading.value = false; emit('change', { filmId: null, filmStyleJson: null, artworkVersionId: null, artworkNo: '', artworkName: '', artworkVersionNo: '', defaultPlateId: null, defaultPlateNo: '', defaultFrameNo: '', printRequirements: withoutStyles() }); return }
  loading.value = true; error.value = ''
  try {
    const response: any = await filmModelApi.filmDetail(id)
    if (current !== generation) return
    const film = response?.data
    if (!film || Number(film.filmId) !== id || !film.styles?.length) throw new Error('档案没有可选择的样式')
    styles.value = film.styles.filter((style: any) => isFilmStyleBindable(style.status)).map((style: any) => ({ ...style, inkColor: style.colorNo || '' }))
    if (!styles.value.length) throw new Error('该档案没有未停用的可选样式')
    selected.value = styles.value.map(row => Number(row.styleId))
    snapshot.value = { model: 'FILM', filmId: id, filmNo: film.filmNo, filmName: film.name, designFileId: film.designFileId, styles: [] }
    publish()
  } catch (reason: any) { if (current === generation) error.value = reason?.message || '档案读取失败' }
  finally { if (current === generation) loading.value = false }
}
function withoutStyles() { const value = parse(props.requirements || '{}'); delete value.styles; return JSON.stringify(value) }
function publish() {
  if (!snapshot.value) return
  const existing = parse(props.requirements || '{}').styles || []
  const chosen = styles.value.filter(row => selected.value.includes(Number(row.styleId))).map(row => {
    const override = existing.find((value: any) => Number(value.styleId) === Number(row.styleId))
    return { ...row, inkColor: override && Object.prototype.hasOwnProperty.call(override, 'inkColor') ? override.inkColor : row.inkColor ?? row.colorNo ?? '' }
  })
  const value = { ...snapshot.value, styles: chosen }
  const requirements = parse(props.requirements || '{}')
  requirements.styles = chosen.map(row => ({ styleId: Number(row.styleId), styleNo: row.styleNo, inkColor: row.inkColor }))
  emit('change', { filmId: value.filmId, filmStyleJson: JSON.stringify(value), printRequirements: JSON.stringify(requirements), artworkVersionId: null,
    artworkNo: '', artworkName: '', artworkVersionNo: '', defaultPlateId: null, defaultPlateNo: '', defaultFrameNo: '' })
}
function choosePlate(row: any) { emit('change', { defaultPlateId: row?.plateId ?? null, defaultPlateNo: row?.plateNo || '', defaultFrameNo: row?.frameNo || '' }) }
if (!props.disabled) void search()
onBeforeUnmount(() => { generation++; searchGeneration++ })
</script>
<style scoped>.error { color:var(--el-color-danger); }</style>
