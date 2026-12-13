<template>
  <div v-loading="loading" class="color-panel">
    <div class="color-bar">
      <div class="color-summary">
        <span>已查 {{ stats.checked }}/{{ stats.total }}</span>
        <span class="dot">·</span>
        <span :class="{ 'is-danger': stats.incorrect > 0 }">错误 {{ stats.incorrect }}</span>
        <span class="dot">·</span>
        <span>不适用 {{ stats.na }}</span>
        <span class="dot">·</span>
        <span>未检查 {{ stats.unchecked }}</span>
        <span v-if="dirty" class="dirty-hint">有未保存改动</span>
      </div>
      <div class="color-actions">
        <el-button @click="openPreview">预览 / 打印</el-button>
        <template v-if="canEdit">
          <el-button :disabled="!dirty || saving" @click="discard">取消改动</el-button>
          <el-button type="primary" :loading="saving" :disabled="!dirty" @click="save"
            >保存</el-button
          >
        </template>
      </div>
    </div>
    <p class="color-hint">
      按参考样张分四块录入工程自查结论（正确／错误／不适用；未检查留空）；暂不强制，不影响产品、BOM、工艺路线与发货等流程。
    </p>

    <div class="color-blocks">
      <section v-for="group in COLOR_CHECK_GROUPS" :key="group.key" class="color-block">
        <div class="block-title">{{ group.label }}</div>
        <div class="block-scroll">
          <table class="check-grid">
            <colgroup>
              <col style="width: 32%" />
              <col style="width: 31%" />
              <col style="width: 37%" />
            </colgroup>
            <thead>
              <tr>
                <th>检查项目</th>
                <th>自查结论</th>
                <th>自查错误（原因）</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="item in group.items"
                :id="rowId(item.key)"
                :key="item.key"
                :class="{ 'is-dirty': dirtyKeys.has(item.key) }"
              >
                <td class="item-cell">
                  {{ item.label }}
                  <span v-if="dirtyKeys.has(item.key)" class="dirty-tag">未保存</span>
                </td>
                <td class="result-cell">
                  <el-radio-group
                    v-if="canEdit"
                    v-model="draft[item.key].result"
                    :disabled="saving"
                    size="small"
                    class="result-picker"
                    :class="toneClass(item.key)"
                  >
                    <el-radio-button value="">未检查</el-radio-button>
                    <el-radio-button
                      v-for="option in ColorCheckResultEnum.items"
                      :key="option.value"
                      :value="option.value"
                      >{{ option.label }}</el-radio-button
                    >
                  </el-radio-group>
                  <span v-else class="read-result" :class="toneClass(item.key)">{{
                    resultLabel(item.key)
                  }}</span>
                </td>
                <td class="reason-cell">
                  <el-input
                    v-if="
                      canEdit && draft[item.key].result === ColorCheckResultEnum.INCORRECT.value
                    "
                    v-model="draft[item.key].reason"
                    type="textarea"
                    :rows="2"
                    maxlength="1000"
                    show-word-limit
                    :disabled="saving"
                    placeholder="请填写错误原因（必填）"
                  />
                  <span
                    v-else-if="draft[item.key].result === ColorCheckResultEnum.INCORRECT.value"
                    class="reason-text"
                    >{{ draft[item.key].reason || '—' }}</span
                  >
                  <span v-else class="muted">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-if="group.note" class="block-note">注意事项：{{ group.note }}</p>
      </section>
    </div>

    <el-dialog
      v-model="previewVisible"
      title="分色检查表 · 预览 / 打印"
      width="1040px"
      top="4vh"
      append-to-body
      destroy-on-close
    >
      <ProductSpecPreview
        v-if="previewVisible"
        ref="previewRef"
        :product-id="productId"
        paper-only
        :initial-sections="['color']"
      />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/store/modules/user'
import {
  normalizeWorkSpec,
  productWorkSpecApi,
  type ColorCheckItemValue,
} from '@/api/product/workSpec'
import ProductSpecPreview from './ProductSpecPreview.vue'
import {
  COLOR_CHECK_GROUPS,
  ColorCheckResultEnum,
  colorCheckItemKeys,
} from '@/enums/product/ColorCheckEnum'

interface ColorCheckDraft {
  result: string
  reason: string
}

const props = withDefaults(defineProps<{ productId: number; readOnly?: boolean }>(), {
  readOnly: false,
})
const emit = defineEmits<{ busy: [value: boolean]; updated: [] }>()
const user = useUserStore()
// 作业规范只读查看、非负责人或已定版时，分色检查表不得录入（dev-20261020-019）。
const canEdit = computed(() => !props.readOnly && user.hasPermission('engineering:work-spec:edit'))
const previewRef = ref<InstanceType<typeof ProductSpecPreview>>()
const previewVisible = ref(false)
const loading = ref(false)
const saving = ref(false)
const revision = ref('')
const draft = ref<Record<string, ColorCheckDraft>>(emptyDraft())
const baselineDraft = ref<Record<string, ColorCheckDraft>>(emptyDraft())
const baseline = ref('')
const dirty = computed(() => JSON.stringify(draft.value) !== baseline.value)
let disposed = false

const allItems = COLOR_CHECK_GROUPS.flatMap((group) => group.items)

const stats = computed(() => {
  let checked = 0
  let incorrect = 0
  let na = 0
  let unchecked = 0
  for (const key of colorCheckItemKeys) {
    const result = draft.value[key]?.result || ''
    if (!result) {
      unchecked += 1
      continue
    }
    checked += 1
    if (result === ColorCheckResultEnum.INCORRECT.value) incorrect += 1
    if (result === ColorCheckResultEnum.NA.value) na += 1
  }
  return { checked, incorrect, na, unchecked, total: colorCheckItemKeys.length }
})

/** 只有改动过的行挂黄标；黄色只表示未保存，不表示检查结论。 */
const dirtyKeys = computed(() => {
  const changed = new Set<string>()
  for (const key of colorCheckItemKeys) {
    if (JSON.stringify(draft.value[key]) !== JSON.stringify(baselineDraft.value[key]))
      changed.add(key)
  }
  return changed
})

function emptyDraft(): Record<string, ColorCheckDraft> {
  return Object.fromEntries(colorCheckItemKeys.map((key) => [key, { result: '', reason: '' }]))
}

function draftFrom(items?: Record<string, ColorCheckItemValue>): Record<string, ColorCheckDraft> {
  return Object.fromEntries(
    colorCheckItemKeys.map((key) => {
      const item = items?.[key]
      return [key, { result: item?.result || '', reason: item?.reason || '' }]
    })
  )
}

function applySpec(value?: Parameters<typeof normalizeWorkSpec>[0] | null) {
  const spec = normalizeWorkSpec(value || {})
  revision.value = spec.revision || ''
  const next = draftFrom(spec.colorCheck?.items)
  draft.value = next
  baselineDraft.value = JSON.parse(JSON.stringify(next)) as Record<string, ColorCheckDraft>
  baseline.value = JSON.stringify(next)
}

async function load() {
  loading.value = true
  try {
    const response = await productWorkSpecApi.get(props.productId)
    if (disposed) return
    applySpec(response?.data)
  } catch (error) {
    if (!disposed) ElMessage.error(error instanceof Error ? error.message : '分色检查表加载失败')
  } finally {
    if (!disposed) loading.value = false
  }
}

function resultValue(key: string): string {
  return draft.value[key]?.result || ''
}

function resultLabel(key: string): string {
  const value = resultValue(key)
  if (!value) return '未检查'
  return ColorCheckResultEnum.items.find((item) => item.value === value)?.label || value
}

/** 正确绿、错误红、不适用与未检查灰；灰底只靠文字区分“不适用/未检查”。 */
function toneClass(key: string): string {
  const value = resultValue(key)
  if (value === ColorCheckResultEnum.CORRECT.value) return 'is-correct'
  if (value === ColorCheckResultEnum.INCORRECT.value) return 'is-incorrect'
  return 'is-empty'
}

function rowId(key: string): string {
  return `color-check-${key.replace(/[^a-zA-Z0-9_-]/g, '-')}`
}

async function locateRow(key: string) {
  await nextTick()
  const row = document.getElementById(rowId(key))
  row?.scrollIntoView?.({ block: 'center', behavior: 'smooth' })
  row?.querySelector('textarea')?.focus()
}

function openPreview() {
  if (dirty.value) ElMessage.info('预览与打印使用已保存内容，未保存改动不会输出')
  previewVisible.value = true
}

async function save() {
  if (saving.value || !dirty.value) return
  const missing = allItems.find((item) => {
    const row = draft.value[item.key]
    return row.result === ColorCheckResultEnum.INCORRECT.value && !row.reason.trim()
  })
  if (missing) {
    await locateRow(missing.key)
    ElMessage.warning(`「${missing.label}」选择错误，请填写原因`)
    return
  }
  const items: Record<string, ColorCheckItemValue> = Object.fromEntries(
    colorCheckItemKeys.map((key) => [
      key,
      { result: draft.value[key].result, reason: draft.value[key].reason },
    ])
  )
  saving.value = true
  try {
    const response = await productWorkSpecApi.saveColorCheck(props.productId, revision.value, items)
    if (disposed) return
    applySpec(response.data)
    ElMessage.success('分色检查表已保存')
    if (previewVisible.value) await previewRef.value?.reload()
    emit('updated')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '分色检查表保存失败')
  } finally {
    if (!disposed) saving.value = false
  }
}

function discard() {
  draft.value = JSON.parse(JSON.stringify(baselineDraft.value)) as Record<string, ColorCheckDraft>
}

/** 未保存/忙碌来源（dev-20261021-025）：区分未保存、保存中。 */
const guardDetails = computed(() => {
  const reasons: string[] = []
  if (saving.value) reasons.push('分色检查表正在保存')
  else if (dirty.value) reasons.push('分色检查表有未保存修改')
  return { busy: saving.value, dirty: dirty.value, reasons }
})

async function saveIfDirty(): Promise<boolean> {
  if (saving.value) return false
  if (!dirty.value) return true
  await save()
  return !dirty.value
}

function discardIfDirty() {
  discard()
}

defineExpose({
  guardState: () => guardDetails.value,
  saveIfDirty,
  discardIfDirty,
})

async function allowLeave() {
  if (saving.value) {
    ElMessage.warning('检查表正在保存，请稍候')
    return false
  }
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm('分色检查表有未保存修改，是否放弃？', '未保存修改', {
      type: 'warning',
      confirmButtonText: '放弃修改',
      cancelButtonText: '继续编辑',
    })
    return true
  } catch {
    return false
  }
}

function beforeUnload(event: BeforeUnloadEvent) {
  if (saving.value || dirty.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}

// 有未保存改动时让父级挡住“提交定版/切换版本/重开抽屉”，与旧弹窗打开时的 busy 口径一致。
watch(
  () => saving.value || dirty.value,
  (value) => emit('busy', value)
)

watch(
  () => props.productId,
  () => {
    if (!disposed) void load()
  }
)

onBeforeRouteLeave(allowLeave)
onMounted(() => {
  window.addEventListener('beforeunload', beforeUnload)
  void load()
})
onBeforeUnmount(() => {
  disposed = true
  window.removeEventListener('beforeunload', beforeUnload)
  emit('busy', false)
})
</script>

<style scoped>
.color-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.color-bar {
  position: sticky;
  top: 0;
  z-index: 3;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 8px 0;
  background: #fff;
  border-bottom: 1px solid #eef1f6;
}
.color-summary {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #485568;
}
.color-summary .dot {
  color: #c0c4cc;
}
.color-summary .is-danger {
  color: #f56c6c;
}
.dirty-hint {
  margin-left: 8px;
  padding: 0 8px;
  border: 1px solid #f3d19e;
  border-radius: 10px;
  background: #fdf6ec;
  color: #b88230;
  font-size: 12px;
  line-height: 20px;
}
.color-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.color-hint {
  margin: 0;
  font-size: 12px;
  color: #8a97a9;
}
.color-blocks {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.color-block {
  overflow: hidden;
  border: 1px solid #e5eaf1;
  border-radius: 8px;
  background: #fff;
}
.block-title {
  padding: 8px 10px;
  border-bottom: 1px solid #e5eaf1;
  background: #f4f7fc;
  color: #35445a;
  font-size: 13px;
  font-weight: 600;
}
.block-scroll {
  overflow-x: auto;
}
.check-grid {
  width: 100%;
  min-width: 900px;
  border-collapse: collapse;
  table-layout: fixed;
  font-size: 12px;
}
.check-grid th,
.check-grid td {
  padding: 6px 10px;
  border-bottom: 1px solid #eef1f6;
  text-align: left;
  vertical-align: top;
}
.check-grid th {
  background: #fafbfd;
  color: #697586;
  font-weight: 500;
}
.check-grid tbody tr:last-child td {
  border-bottom: 0;
}
.check-grid tr.is-dirty td {
  background: #fffbe6;
}
.item-cell {
  color: #2e3e54;
  line-height: 28px;
}
.dirty-tag {
  margin-left: 6px;
  padding: 0 6px;
  border: 1px solid #f3d19e;
  border-radius: 9px;
  background: #fdf6ec;
  color: #b88230;
  font-size: 11px;
  line-height: 18px;
}
.result-cell {
  white-space: nowrap;
}
.result-picker {
  display: inline-flex;
}
.read-result {
  font-size: 12px;
}
.read-result.is-correct {
  color: #529b2e;
}
.read-result.is-incorrect {
  color: #f56c6c;
}
.read-result.is-empty {
  color: #909399;
}
.reason-cell {
  color: #485568;
}
.reason-text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.muted {
  color: #c0c4cc;
}
.block-note {
  margin: 0;
  padding: 6px 10px;
  border-top: 1px dashed #e5eaf1;
  color: #697586;
  font-size: 11px;
}
.result-picker.is-correct :deep(.el-radio-button.is-active .el-radio-button__inner) {
  border-color: #67c23a;
  background: #67c23a;
  box-shadow: -1px 0 0 0 #67c23a;
  color: #fff;
}
.result-picker.is-incorrect :deep(.el-radio-button.is-active .el-radio-button__inner) {
  border-color: #f56c6c;
  background: #f56c6c;
  box-shadow: -1px 0 0 0 #f56c6c;
  color: #fff;
}
.result-picker.is-empty :deep(.el-radio-button.is-active .el-radio-button__inner) {
  border-color: #909399;
  background: #909399;
  box-shadow: -1px 0 0 0 #909399;
  color: #fff;
}
</style>
