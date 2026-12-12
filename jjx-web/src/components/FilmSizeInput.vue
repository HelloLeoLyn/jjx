<!--
  菲林尺寸输入（任务码 dev-20261212-011）

  宽、高两个整数输入，单位固定显示 mm；v-model 为规范字符串 `宽*高`（星号、无空格、无单位），
  例如 `300*400`。宽或高任一为空/≤0 时 v-model 为 ''，由页面拦截提交并提示
  「请填写尺寸（宽×高，单位 mm）」。
  旧值兼容：`300*400`、`300x400`、`300×400`、`300 ✕ 400`、`300 mm * 400 mm` 等都能解析回填；
  解析不出来时清空并提示「原尺寸格式无法识别，请重新填写」，不静默保留旧串。
  用法：
    <FilmSizeInput v-model="form.size" />
-->
<template>
  <div class="film-size-input">
    <el-input-number
      v-model="width"
      class="film-size-input__field"
      :min="1"
      :step="1"
      :precision="0"
      :controls="false"
      :disabled="disabled"
      placeholder="宽"
      aria-label="菲林尺寸宽（mm）"
    />
    <span class="film-size-input__symbol">×</span>
    <el-input-number
      v-model="height"
      class="film-size-input__field"
      :min="1"
      :step="1"
      :precision="0"
      :controls="false"
      :disabled="disabled"
      placeholder="高"
      aria-label="菲林尺寸高（mm）"
    />
    <span class="film-size-input__unit">mm</span>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  FILM_SIZE_LEGACY_MESSAGE,
  formatFilmSize,
  parseFilmSize,
  toFilmDimension,
} from './filmSize'

interface Props {
  /** 规范尺寸字符串 `宽*高`，空串表示未填写 */
  modelValue?: string | null
  disabled?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  modelValue: '',
  disabled: false,
})

const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()

const width = ref<number | undefined>(undefined)
const height = ref<number | undefined>(undefined)
/** 由本组件刚发出的值；父级 v-model 回传时原样吸收，不重复解析/覆盖。 */
let lastEmitted: string | null = null
/** 由父级回填宽高期间置真，避免同步 watcher 再发一次相同值。 */
let applyingFromProps = false

const currentValue = () => (props.modelValue ?? '').trim()

function push(value: string) {
  lastEmitted = value
  emit('update:modelValue', value)
}

function applyModelValue(raw?: string | null) {
  const text = String(raw ?? '').trim()
  if (lastEmitted !== null && text === lastEmitted) {
    lastEmitted = null
    return
  }
  lastEmitted = null
  applyingFromProps = true
  try {
    const parsed = text ? parseFilmSize(text) : null
    if (!parsed) {
      width.value = undefined
      height.value = undefined
      // 非空旧串解析失败：清空并提示，不静默保留旧串。
      if (text) {
        ElMessage.warning(FILM_SIZE_LEGACY_MESSAGE)
        push('')
      }
      return
    }
    width.value = parsed.width
    height.value = parsed.height
    const canonical = formatFilmSize(parsed)
    if (canonical !== text) push(canonical)
  } finally {
    applyingFromProps = false
  }
}

// 挂载后再解析父级回填值：旧串规范化会 emit 给父级，避免在子组件 setup 期间改父级状态。
onMounted(() => applyModelValue(props.modelValue))
watch(() => props.modelValue, applyModelValue)

/** 宽高都合法才输出 `宽*高`，否则输出空串；父级回传的空串不反过来清掉用户已填的一侧。 */
function syncFromFields() {
  const w = toFilmDimension(width.value)
  const h = toFilmDimension(height.value)
  const next = w != null && h != null ? formatFilmSize({ width: w, height: h }) : ''
  if (next !== currentValue()) push(next)
}

watch([width, height], () => {
  if (!applyingFromProps) syncFromFields()
}, { flush: 'sync' })
</script>

<style scoped>
.film-size-input {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.film-size-input__field {
  width: 120px;
}

.film-size-input__symbol,
.film-size-input__unit {
  color: var(--el-text-color-regular);
}
</style>
