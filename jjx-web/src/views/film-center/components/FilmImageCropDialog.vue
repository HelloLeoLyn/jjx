<template>
  <AppDialog class="film-input-dialog" :model-value="modelValue" :title="`从母图裁剪 · ${rowLabel}`" width="min(1100px, 96vw)" append-to-body destroy-on-close :close-on-click-modal="false" @update:model-value="onVisibility">
    <p class="instructions">拖动框选区域；拖动框内可移动，拖动四角可调整大小。也可直接输入原图像素坐标。</p>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <div class="crop-layout">
      <div ref="stage" class="crop-stage">
        <canvas v-if="ready" ref="canvas" :width="canvasSize.width" :height="canvasSize.height" :style="{ cursor }" class="crop-canvas" aria-label="母图裁剪画布"
          @pointerdown="onPointerDown" @pointermove="onPointerMove" @pointerup="onPointerEnd" @pointercancel="onPointerEnd" />
        <p v-else-if="!error">正在读取母图…</p>
      </div>
      <div class="preview-pane">
        <strong>裁剪预览</strong>
        <img v-if="preview" :src="preview" alt="当前裁剪区域预览" class="crop-preview" />
        <p v-else>框选后显示预览</p>
        <p v-if="valid">{{ rect.width }} × {{ rect.height }} 像素</p>
      </div>
    </div>
    <div class="crop-fields">
      <label v-for="field in fields" :key="field.key">{{ field.label }}
        <el-input-number v-model="rect[field.key]" :min="0" :max="field.axis === 'x' ? naturalWidth : naturalHeight" :disabled="!ready" controls-position="right" @change="onNumericChange" />
      </label>
      <el-button :disabled="!ready" @click="resetSelection">重选区域</el-button>
    </div>
    <p class="instructions">只生成当前色版的新图案，母图保持不变；裁剪图案随建档一起上传。</p>
    <template #footer>
      <el-button @click="cancel">取消</el-button>
      <el-button type="primary" :disabled="!ready || !valid || !!error" @click="confirm">确认裁剪到当前行</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import './filmFormControls.css'
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import { clampCrop, cropToDataUrl } from './filmImageCrop'
import type { CropRect, FilmCropResult } from './filmImageCrop'

const props = defineProps<{ modelValue: boolean; source: string; rowKey: number | string | null; rowLabel: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; confirm: [result: FilmCropResult] }>()
const stage = ref<HTMLDivElement>()
const canvas = ref<HTMLCanvasElement>()
const naturalWidth = ref(0)
const naturalHeight = ref(0)
const stageWidth = ref(760)
const screenHeight = ref(typeof window === 'undefined' ? 800 : window.innerHeight)
const ready = ref(false)
const error = ref('')
const preview = ref('')
const cursor = ref('crosshair')
const rect = reactive<CropRect>({ x: 0, y: 0, width: 0, height: 0 })
const valid = computed(() => rect.width > 0 && rect.height > 0)
const fields = [
  { key: 'x', label: '左侧 X', axis: 'x' }, { key: 'y', label: '顶部 Y', axis: 'y' },
  { key: 'width', label: '宽度', axis: 'x' }, { key: 'height', label: '高度', axis: 'y' },
] as const
const canvasSize = computed(() => {
  const scale = Math.min(1, stageWidth.value / (naturalWidth.value || 1), Math.max(200, screenHeight.value * 0.5) / (naturalHeight.value || 1))
  return { width: Math.max(1, Math.round(naturalWidth.value * scale)), height: Math.max(1, Math.round(naturalHeight.value * scale)) }
})
let image: HTMLImageElement | null = null
let generation = 0
let drag: { mode: 'new' | 'move' | 'nw' | 'ne' | 'sw' | 'se'; start: { x: number; y: number }; original: CropRect } | null = null

function resetSelection() {
  Object.assign(rect, { x: 0, y: 0, width: 0, height: 0 })
  preview.value = ''
  drag = null
  draw()
}
function resize() {
  stageWidth.value = Math.max(1, stage.value?.clientWidth || 760)
  screenHeight.value = window.innerHeight
  void nextTick(draw)
}
watch(() => [props.modelValue, props.source, props.rowKey] as const, ([open, source, rowKey]) => {
  const current = ++generation
  ready.value = false
  error.value = ''
  image = null
  naturalWidth.value = 0
  naturalHeight.value = 0
  resetSelection()
  if (!open) return
  if (!source || rowKey === null) { error.value = '请先上传母图并选择色版行'; return }
  const loaded = new Image()
  loaded.crossOrigin = 'anonymous'
  loaded.onload = async () => {
    if (current !== generation || !props.modelValue) return
    if (!loaded.naturalWidth || !loaded.naturalHeight) { error.value = '母图尺寸无效，请重新上传'; return }
    image = loaded
    naturalWidth.value = loaded.naturalWidth
    naturalHeight.value = loaded.naturalHeight
    ready.value = true
    await nextTick()
    if (current === generation) resize()
  }
  loaded.onerror = () => { if (current === generation) error.value = '母图读取失败，请重新上传' }
  loaded.src = source
}, { immediate: true })
onMounted(() => window.addEventListener('resize', resize))
onBeforeUnmount(() => { generation += 1; image = null; window.removeEventListener('resize', resize) })

function draw() {
  const element = canvas.value
  if (!element || !image || !ready.value) return
  const context = element.getContext('2d')
  if (!context) { error.value = '浏览器不支持图片裁剪'; return }
  const sx = element.width / naturalWidth.value
  const sy = element.height / naturalHeight.value
  context.clearRect(0, 0, element.width, element.height)
  context.drawImage(image, 0, 0, element.width, element.height)
  if (!valid.value) return
  const x = rect.x * sx, y = rect.y * sy, width = rect.width * sx, height = rect.height * sy
  context.fillStyle = 'rgba(0,0,0,.4)'
  context.fillRect(0, 0, element.width, y)
  context.fillRect(0, y + height, element.width, element.height - y - height)
  context.fillRect(0, y, x, height)
  context.fillRect(x + width, y, element.width - x - width, height)
  context.strokeStyle = '#409eff'
  context.lineWidth = 2
  context.strokeRect(x, y, width, height)
  context.fillStyle = '#fff'
  for (const [px, py] of [[x, y], [x + width, y], [x, y + height], [x + width, y + height]]) {
    context.fillRect(px - 4, py - 4, 8, 8)
    context.strokeRect(px - 4, py - 4, 8, 8)
  }
}
function imagePoint(event: PointerEvent) {
  const box = canvas.value!.getBoundingClientRect()
  return {
    x: Math.max(0, Math.min(naturalWidth.value, (event.clientX - box.left) * naturalWidth.value / box.width)),
    y: Math.max(0, Math.min(naturalHeight.value, (event.clientY - box.top) * naturalHeight.value / box.height)),
  }
}
function hitMode(point: { x: number; y: number }): NonNullable<typeof drag>['mode'] {
  if (!valid.value) return 'new'
  const tolerance = 10 * naturalWidth.value / (canvas.value?.getBoundingClientRect().width || 760)
  const corners = { nw: [rect.x, rect.y], ne: [rect.x + rect.width, rect.y], sw: [rect.x, rect.y + rect.height], se: [rect.x + rect.width, rect.y + rect.height] } as const
  for (const mode of ['nw', 'ne', 'sw', 'se'] as const) {
    const [x, y] = corners[mode]
    if (Math.abs(point.x - x) <= tolerance && Math.abs(point.y - y) <= tolerance) return mode
  }
  return point.x > rect.x && point.x < rect.x + rect.width && point.y > rect.y && point.y < rect.y + rect.height ? 'move' : 'new'
}
function onPointerDown(event: PointerEvent) {
  if (!ready.value || event.button !== 0) return
  event.preventDefault()
  const point = imagePoint(event)
  drag = { mode: hitMode(point), start: point, original: { ...rect } }
  canvas.value?.setPointerCapture?.(event.pointerId)
}
function onPointerMove(event: PointerEvent) {
  if (!ready.value) return
  const point = imagePoint(event)
  if (!drag) { const mode = hitMode(point); cursor.value = mode === 'move' ? 'move' : mode === 'new' ? 'crosshair' : `${mode}-resize`; return }
  const original = drag.original
  if (drag.mode === 'move') {
    rect.x = Math.round(Math.max(0, Math.min(naturalWidth.value - original.width, original.x + point.x - drag.start.x)))
    rect.y = Math.round(Math.max(0, Math.min(naturalHeight.value - original.height, original.y + point.y - drag.start.y)))
  } else {
    const anchor = drag.mode === 'new' ? drag.start : {
      x: drag.mode.endsWith('w') ? original.x + original.width : original.x,
      y: drag.mode.startsWith('n') ? original.y + original.height : original.y,
    }
    Object.assign(rect, clampCrop({ x: Math.min(anchor.x, point.x), y: Math.min(anchor.y, point.y), width: Math.abs(point.x - anchor.x), height: Math.abs(point.y - anchor.y) }, naturalWidth.value, naturalHeight.value))
  }
  preview.value = ''
  draw()
}
function updatePreview() {
  if (!image || !valid.value) { preview.value = ''; return }
  try { preview.value = cropToDataUrl(image, rect); error.value = '' }
  catch (cause: any) { preview.value = ''; error.value = cause.message || '裁剪失败，请重选区域' }
}
function onPointerEnd(event: PointerEvent) {
  if (!drag) return
  drag = null
  if (canvas.value?.hasPointerCapture?.(event.pointerId)) canvas.value.releasePointerCapture(event.pointerId)
  updatePreview()
}
function onNumericChange() {
  Object.assign(rect, clampCrop(rect, naturalWidth.value, naturalHeight.value))
  draw()
  updatePreview()
}
function cancel() { generation += 1; emit('update:modelValue', false) }
function onVisibility(value: boolean) { if (!value) cancel() }
function confirm() {
  if (!ready.value || !valid.value || !image || props.rowKey === null) return
  updatePreview()
  if (!preview.value || error.value) return
  emit('confirm', { rowKey: props.rowKey, source: props.source, image: preview.value, rect: { ...rect } })
  emit('update:modelValue', false)
}
</script>

<style scoped>
.instructions { font-size: 15px; line-height: 24px; color: var(--el-text-color-secondary); }
.crop-layout { display: grid; grid-template-columns: minmax(0, 1fr) 220px; gap: 20px; align-items: start; }
.crop-stage { min-height: 180px; min-width: 0; overflow: hidden; background: #f2f4f7; display: flex; justify-content: center; align-items: center; }
.crop-canvas { max-width: 100%; height: auto; touch-action: none; display: block; }
.preview-pane { font-size: 15px; overflow-wrap: anywhere; }
.crop-preview { display: block; max-width: 100%; max-height: 280px; margin-top: 12px; border: 1px solid var(--el-border-color); object-fit: contain; }
.crop-fields { display: flex; flex-wrap: wrap; gap: 16px; align-items: end; margin-top: 16px; }
.crop-fields label { display: flex; flex-direction: column; gap: 6px; font-size: 15px; }
@media (max-width: 700px) { .crop-layout { grid-template-columns: 1fr; } }
</style>
