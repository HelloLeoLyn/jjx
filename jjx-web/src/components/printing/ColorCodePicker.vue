<template>
  <el-select
    :model-value="modelValue"
    filterable
    remote
    :allow-create="allowManual"
    default-first-option
    clearable
    :disabled="disabled"
    :size="size"
    :loading="loading"
    :placeholder="placeholder"
    :remote-method="search"
    style="width: 100%"
    @update:model-value="onChange"
  >
    <el-option v-for="item in options" :key="item.code" :label="item.code" :value="item.code">
      <span class="color-code-option">
        <span class="color-code-chip" :style="chipStyle(item.hex)" />
        <span class="color-code-text">{{ item.code }}</span>
        <span v-if="item.label && item.label !== item.code" class="color-code-meta">{{
          item.label
        }}</span>
      </span>
    </el-option>
    <template #footer>
      <button
        v-if="canCreate"
        type="button"
        class="color-code-create"
        @mousedown.prevent
        @click.stop="openCreate"
      >
        新建色号「{{ queryKeyword }}」
      </button>
    </template>
  </el-select>
  <ColorCodeCreateDialog
    v-model="createVisible"
    :initial-code="createCode"
    :saving="creating"
    @submit="saveCreate"
  />
</template>
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { colorArchiveApi, colorSampleApi, type ColorSample } from '@/api/engineering/colorSample'
import { useUserStore } from '@/store/modules/user'
import ColorCodeCreateDialog from './ColorCodeCreateDialog.vue'

/**
 * 色号选择器（正向带出）：色号来自系统字典 engineering_color，屏幕色值取字典项 ext_data.hex。
 * 默认仅接受启用档案；有 ink:edit 权限时可在下拉底部按关键字「新建色号」当场建档并选中。
 * 菲林入口可通过 allowManual 显式开放手工录入（不创建档案）。
 */
defineOptions({ name: 'ColorCodePicker' })

const props = withDefaults(
  defineProps<{ modelValue?: string; disabled?: boolean; placeholder?: string; allowManual?: boolean; size?: 'large' | 'default' | 'small' }>(),
  { modelValue: '', disabled: false, allowManual: false, placeholder: '搜索已建档色号' }
)
const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'pick', value: ColorSample): void
}>()

const user = useUserStore()
const options = ref<ColorSample[]>([])
const loading = ref(false)
const queryKeyword = ref('')
const createVisible = ref(false)
const createCode = ref('')
const creating = ref(false)
let sequence = 0

const canEdit = computed(() => user.hasPermission('ink:edit'))
const canCreate = computed(() => {
  const keyword = queryKeyword.value.trim()
  if (!canEdit.value || !keyword) return false
  return !options.value.some(
    (item) => item.code.trim().toUpperCase() === keyword.toUpperCase()
  )
})

async function search(rawKeyword = '') {
  const keyword = rawKeyword.trim()
  queryKeyword.value = keyword
  const current = ++sequence
  loading.value = true
  try {
    const response = await colorSampleApi.list({ keyword: keyword || undefined, limit: 100 })
    if (current === sequence) options.value = response.data || []
  } catch {
    if (current === sequence) options.value = []
  } finally {
    if (current === sequence) loading.value = false
  }
}

function onChange(value: string) {
  if (!value) {
    emit('update:modelValue', '')
    return
  }
  const hit = options.value.find((item) => item.code.toUpperCase() === value.trim().toUpperCase())
  if (!hit) {
    if (props.allowManual) emit('update:modelValue', value.trim())
    return
  }
  emit('update:modelValue', hit.code.toUpperCase())
  emit('pick', hit)
  queryKeyword.value = ''
}

function normalizeCode(value: string) {
  return value.trim().replace(/\s+/g, ' ').toUpperCase()
}

function openCreate() {
  if (!canCreate.value) return
  createCode.value = queryKeyword.value.trim()
  createVisible.value = true
}

async function saveCreate(input: { code: string; book: string; group: string; hex: string }) {
  if (creating.value) return
  const code = normalizeCode(input.code)
  if (!code) {
    ElMessage.warning('请填写色号')
    return
  }
  if (code.length > 50) {
    ElMessage.warning('色号最多 50 字')
    return
  }
  const hex = input.hex.trim().toUpperCase()
  if (hex && !/^#[0-9A-F]{6}$/.test(hex)) {
    ElMessage.warning('色值须为 #RRGGBB')
    return
  }
  creating.value = true
  try {
    await colorArchiveApi.create({
      code,
      group: input.group.trim(),
      hex,
      book: input.book.trim(),
      source: 'MANUAL',
    })
    createVisible.value = false
    ElMessage.success(`已新建色号 ${code}`)
    await search(code)
    const created: ColorSample =
      options.value.find((item) => item.code.toUpperCase() === code) || {
        code,
        label: code,
        group: input.group.trim() || null,
        hex: hex || null,
        book: input.book.trim() || null,
        source: 'MANUAL',
      }
    emit('update:modelValue', created.code.toUpperCase())
    emit('pick', created)
  } catch (error: any) {
    ElMessage.error(error?.message || '新建色号失败')
  } finally {
    creating.value = false
  }
}

function chipStyle(hex?: string | null) {
  return hex
    ? { backgroundColor: hex, border: '1px solid var(--el-border-color)' }
    : { backgroundColor: 'transparent', border: '1px dashed var(--el-border-color)' }
}

onMounted(() => {
  void search('')
  void props
})
</script>
<style scoped>
.color-code-option {
  display: flex;
  align-items: center;
  gap: 8px;
}
.color-code-chip {
  display: inline-block;
  width: 14px;
  height: 14px;
  border-radius: 3px;
  flex: none;
}
.color-code-text {
  font-family: var(--el-font-family-mono, monospace);
}
.color-code-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.color-code-create {
  width: 100%;
  padding: 8px 12px;
  border: none;
  border-top: 1px solid var(--el-border-color-light);
  background: transparent;
  color: var(--el-color-primary);
  text-align: left;
  cursor: pointer;
}
.color-code-create:hover {
  background: var(--el-fill-color-light);
}
</style>
