<template>
  <AppDialog v-model="visible" title="色号查色" width="min(1000px, 96vw)" destroy-on-close>
    <div class="color-reference">
      <p class="reference-note">屏幕参考色，以实物签样为准。</p>
      <div class="reference-search">
        <el-select v-model="book" aria-label="选择色卡" class="book-select">
          <el-option label="全部色卡" value="all" />
          <el-option
            v-for="source in sources.libraries"
            :key="source.id"
            :label="bookLabels[source.id as ColorReferenceBook]"
            :value="source.id"
          />
        </el-select>
        <el-input
          v-model="keyword"
          clearable
          aria-label="搜索色号"
          placeholder="如 RAL 9011、186 C、186 U；只输 186 可对照 C/U"
        />
      </div>
      <div v-if="loading" v-loading="loading" class="reference-loading">正在加载参考色卡…</div>
      <el-alert v-else-if="error" type="error" :closable="false" show-icon>
        <template #title>{{ error }}</template>
        <el-button link type="primary" @click="load">重新加载</el-button>
      </el-alert>
      <template v-else>
        <div class="reference-count">
          已收录 {{ catalog.length }} 个参考色样 · 当前匹配 {{ results.length }} 个
        </div>
        <div v-if="current" class="reference-workspace">
          <section class="reference-detail" aria-label="当前色样">
            <div
              class="reference-large-swatch"
              :style="{ backgroundColor: current.hex }"
              role="img"
              :aria-label="`${current.code} 参考色样 ${current.hex}`"
            />
            <h3>{{ current.code }}</h3>
            <p v-if="current.name" class="reference-name">{{ current.name }}</p>
            <dl>
              <div>
                <dt>色卡</dt>
                <dd>{{ bookLabels[current.book] }}</dd>
              </div>
              <div>
                <dt>HEX</dt>
                <dd class="reference-hex">{{ current.hex }}</dd>
              </div>
              <div>
                <dt>RGB</dt>
                <dd>{{ colorReferenceRgb(current.hex) }}</dd>
              </div>
            </dl>
            <div class="reference-copy">
              <el-button @click="copy(current.code, '色号')">复制色号</el-button>
              <el-button type="primary" @click="copy(current.hex, 'HEX')">复制 HEX</el-button>
            </div>
          </section>
          <section class="reference-matches" aria-label="匹配色样">
            <div class="reference-grid">
              <button
                v-for="row in pageRows"
                :key="row.code"
                type="button"
                class="reference-choice"
                :class="{ selected: current.code === row.code }"
                :aria-pressed="current.code === row.code"
                @click="selectedCode = row.code"
              >
                <span class="reference-mini-swatch" :style="{ backgroundColor: row.hex }" />
                <strong>{{ row.code }}</strong>
                <span>{{ row.hex }}</span>
              </button>
            </div>
            <el-pagination
              v-model:current-page="page"
              size="small"
              layout="prev, pager, next"
              :total="results.length"
              :page-size="pageSize"
              :pager-count="5"
              @current-change="selectedCode = ''"
            />
          </section>
        </div>
        <el-empty
          v-else
          description="该色卡未收录匹配色号，请检查色卡与完整色号"
          :image-size="72"
        />
      </template>
      <details class="reference-sources">
        <summary>数据来源与版本（社区参考色卡）</summary>
        <p v-for="source in sources.libraries" :key="source.id">
          {{ bookLabels[source.id as ColorReferenceBook] }} · {{ source.count }} 色 ·
          <a :href="source.url" target="_blank" rel="noopener noreferrer">{{ source.version }}</a>
        </p>
        <p>PANTONE 数据为历史版本，按实际收录范围查询；C、U 两版独立显示。</p>
      </details>
    </div>
    <template #footer><el-button @click="visible = false">关闭</el-button></template>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import sources from '@/data/color-reference/sources.json'
import { copyText } from '@/utils/clipboard'
import {
  colorReferenceRgb,
  inferColorReferenceBook,
  loadColorReferences,
  searchColorReferences,
  type ColorReference,
  type ColorReferenceBook,
  type ColorReferenceFilter,
} from '@/utils/colorReference'

defineOptions({ name: 'ColorReferenceDialog' })
const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ (event: 'update:modelValue', value: boolean): void }>()
const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
const bookLabels: Record<ColorReferenceBook, string> = {
  'ral-classic': 'RAL Classic',
  'pantone-c': 'PANTONE Solid Coated（C）',
  'pantone-u': 'PANTONE Solid Uncoated（U）',
}
const keyword = ref('')
const book = ref<ColorReferenceFilter>('all')
const catalog = ref<ColorReference[]>([])
const loading = ref(false)
const error = ref('')
const selectedCode = ref('')
const page = ref(1)
const pageSize = 12
const results = computed(() => searchColorReferences(catalog.value, keyword.value, book.value))
const pageRows = computed(() =>
  results.value.slice((page.value - 1) * pageSize, page.value * pageSize)
)
const current = computed(
  () => pageRows.value.find((row) => row.code === selectedCode.value) || pageRows.value[0]
)
let generation = 0
async function load() {
  const currentGeneration = ++generation
  loading.value = true
  error.value = ''
  try {
    const rows = await loadColorReferences()
    if (generation === currentGeneration && visible.value) catalog.value = rows
  } catch {
    if (generation === currentGeneration && visible.value) error.value = '参考色卡加载失败，请重试'
  } finally {
    if (generation === currentGeneration) loading.value = false
  }
}
watch(keyword, (value, previous) => {
  const inferred = inferColorReferenceBook(value)
  if (inferred) book.value = inferred
  else if (inferColorReferenceBook(previous) === book.value) book.value = 'all'
})
watch([keyword, book], () => {
  page.value = 1
  selectedCode.value = ''
})
watch(
  () => props.modelValue,
  (value) => {
    if (value) void load()
    else {
      generation++
      loading.value = false
    }
  },
  { immediate: true }
)
onBeforeUnmount(() => {
  generation++
})
async function copy(text: string, label: string) {
  if (await copyText(text)) ElMessage.success(`已复制${label}：${text}`)
  else ElMessage.warning('复制失败，请手动选择色号或色值复制')
}
</script>

<style scoped>
.reference-note {
  margin: 0 0 16px;
  color: var(--el-text-color-secondary);
}
.reference-search {
  display: flex;
  gap: 12px;
}
.book-select {
  width: 260px;
  flex: none;
}
.reference-loading {
  min-height: 340px;
  display: grid;
  place-items: center;
  color: var(--el-text-color-secondary);
}
.reference-count {
  margin: 14px 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.reference-workspace {
  display: grid;
  grid-template-columns: minmax(240px, 0.85fr) minmax(0, 1.4fr);
  gap: 24px;
}
.reference-detail {
  padding: 16px;
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
}
.reference-large-swatch {
  height: 180px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
}
.reference-detail h3 {
  margin: 16px 0 8px;
  overflow-wrap: anywhere;
}
.reference-name {
  margin: 0 0 12px;
  color: var(--el-text-color-secondary);
}
.reference-detail dl {
  font-size: 14px;
  margin: 12px 0 18px;
}
.reference-detail dl > div {
  display: flex;
  gap: 12px;
  margin-top: 10px;
}
.reference-detail dt {
  width: 36px;
  flex: none;
  color: var(--el-text-color-secondary);
}
.reference-detail dd {
  margin: 0;
  user-select: text;
}
.reference-copy {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.reference-copy .el-button {
  margin-left: 0;
}
.reference-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  min-height: 320px;
  align-content: start;
}
.reference-choice {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 5px;
  padding: 8px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  text-align: left;
  cursor: pointer;
  min-width: 0;
}
.reference-choice strong {
  font-size: 12px;
  overflow-wrap: anywhere;
}
.reference-choice > span:last-child {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.reference-choice.selected,
.reference-choice:hover {
  border-color: var(--el-color-primary);
}
.reference-choice:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}
.reference-mini-swatch {
  height: 52px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 3px;
}
.reference-matches .el-pagination {
  margin-top: 14px;
  justify-content: center;
}
.reference-sources {
  margin-top: 20px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.reference-sources summary {
  cursor: pointer;
}
.reference-sources a {
  color: var(--el-color-primary);
}
@media (max-width: 700px) {
  .reference-search {
    flex-direction: column;
  }
  .book-select {
    width: 100%;
  }
  .reference-workspace {
    grid-template-columns: 1fr;
  }
  .reference-large-swatch {
    height: 130px;
  }
  .reference-grid {
    min-height: 0;
  }
}
</style>
