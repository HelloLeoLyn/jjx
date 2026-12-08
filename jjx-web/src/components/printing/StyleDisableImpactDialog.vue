<template>
  <el-dialog :model-value="modelValue" :title="title || '停用影响确认'" width="min(980px, 96vw)" append-to-body
    :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving"
    @update:model-value="emit('update:modelValue', $event)" @closed="invalidate">
    <div v-loading="loading">
      <!-- 任务码 dev-20261208-133：正文按「加载中 / 失败 / 有数据 / 兜底」四选一渲染，
           任何状态都不能再出现只剩 footer 按钮的空白弹窗。 -->
      <el-alert v-if="loading" type="info" :closable="false" show-icon title="正在加载停用影响…" />
      <template v-else-if="error">
        <el-alert type="error" :title="error" :closable="false" show-icon />
        <div class="dialog-feedback"><el-button plain type="primary" @click="load">重试</el-button></div>
      </template>
      <template v-else-if="data">
        <el-alert type="warning" :closable="false" show-icon :title="`停用后不可用于新的业务引用；共 ${totalCount} 项影响，请逐项确认`" />
        <p class="style-line">{{ styleLine }}</p>
        <el-alert v-if="!data.productId" type="info" title="该样式未关联产品，换绑候选不限制产品。" :closable="false" />
        <div v-for="group in groups" :key="group.type" class="impact-group">
          <h4>{{ group.label || group.type }}（{{ group.items.length }}）</h4>
          <el-table v-if="group.items.length" :data="group.items" size="small" border>
            <el-table-column prop="no" label="编号" min-width="150" />
            <el-table-column label="名称/说明" min-width="220"><template #default="{ row }">
              <div>{{ row.name || row.processName || '-' }}</div><small>{{ row.detail }}</small>
            </template></el-table-column>
            <el-table-column label="处置" min-width="300"><template #default="{ row }">
              <template v-if="row.editable">
                <el-tag size="small" :type="selection[rowKey(row, group.type)]?.touched ? 'success' : 'info'">
                  {{ selection[rowKey(row, group.type)]?.touched ? '已确认选择' : '默认未改' }}
                </el-tag>
                <el-select :model-value="actionOf(row, group.type)" :disabled="saving" style="width:100%;margin-top:5px"
                  @update:model-value="(value: string) => setAction(row, group.type, value)">
                  <el-option v-for="action in row.allowedActions" :key="action" :value="action" :label="action === 'KEEP' ? '保持引用' : '换绑到其它样式'" />
                </el-select>
                <template v-if="actionOf(row, group.type) === 'REBIND'">
                  <el-select :model-value="rebindOf(row, group.type)" remote filterable :disabled="saving"
                    :loading="candidateState(row, group.type).loading" placeholder="搜索目标样式" style="width:100%;margin-top:5px"
                    :remote-method="(keyword: string) => searchCandidates(row, group.type, keyword)"
                    @visible-change="(visible: boolean) => visible && searchCandidates(row, group.type, '')"
                    @update:model-value="(value: number) => setRebind(row, group.type, value)">
                    <el-option v-if="rebindOf(row, group.type) && !candidateState(row, group.type).records.some((item: any) => Number(item.styleId) === rebindOf(row, group.type))"
                      :value="rebindOf(row, group.type)!" :label="selection[rowKey(row, group.type)]?.label || `样式 #${rebindOf(row, group.type)}`" />
                    <el-option v-for="item in candidateState(row, group.type).records" :key="item.styleId" :value="Number(item.styleId)" :label="`${item.styleNo} ${item.name || ''}`" />
                    <template #footer><el-pagination small :current-page="candidateState(row, group.type).page" :page-size="20"
                      :total="candidateState(row, group.type).total" layout="prev, pager, next"
                      @current-change="(page: number) => searchCandidates(row, group.type, candidateState(row, group.type).keyword, page)" /></template>
                  </el-select>
                  <small v-if="candidateState(row, group.type).error" class="error">{{ candidateState(row, group.type).error }}</small>
                </template>
              </template>
              <template v-else><el-tag size="small" type="info">只读保留</el-tag></template>
            </template></el-table-column>
          </el-table>
          <p v-else class="impact-empty">无影响项</p>
        </div>
        <el-alert v-if="!groups.length" type="info" :closable="false" show-icon title="该色版行没有可处置的关联项（无影响项），填写原因后即可停用。" />
        <el-form label-width="90px" style="margin-top:12px"><el-form-item label="停用原因" required>
          <el-input v-model="reason" :disabled="saving" maxlength="300" type="textarea" :rows="2" placeholder="请填写停用原因" />
        </el-form-item></el-form>
      </template>
      <template v-else>
        <el-alert type="info" :closable="false" show-icon title="暂无停用影响数据，请点击「重试」重新加载" />
        <div class="dialog-feedback"><el-button plain type="primary" @click="load">重试</el-button></div>
      </template>
    </div>
    <template #footer><el-button :disabled="saving" @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="loading || !data || !!error" @click="submit">确认停用</el-button>
    </template>
  </el-dialog>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { filmModelApi } from '@/api/product/film'
import { StyleStatusEnum } from '@/enums/product/film'

// 新对象只需提供相同契约的 adapter 和分组数据，不改弹窗主流程。
type Adapter = { preview: (id: number) => Promise<any>; candidates: (id: number, params: any) => Promise<any>; apply: (id: number, body: any) => Promise<any> }
const props = defineProps<{ modelValue: boolean; styleId: number | null; title?: string; adapter?: Adapter }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void; (e: 'applied'): void }>()
const statusEnum = StyleStatusEnum
const loading = ref(false), saving = ref(false), error = ref(''), reason = ref(''), data = ref<any>(null)
const selection = reactive<Record<string, { action: string; rebindStyleId?: number; touched?: boolean; label?: string }>>({})
type Candidates = { records: any[]; page: number; total: number; keyword: string; loading: boolean; error: string; serial: number }
const candidates = reactive<Record<string, Candidates>>({})
let generation = 0, requestId = '', requestSignature = ''
const api = () => props.adapter || { preview: filmModelApi.disableImpact, candidates: filmModelApi.disableCandidates, apply: filmModelApi.applyDisableImpact }
const rowKey = (row: any, type: string) => `${type}:${row.id}`
const groups = computed<any[]>(() => (Array.isArray(data.value?.groups) ? data.value.groups : []))
const totalCount = computed(() => groups.value.reduce((sum: number, group: any) => sum + group.items.length, 0))
const styleLine = computed(() => {
  const style = data.value?.style
  if (!style) return '样式信息缺失（接口未返回 style）'
  const no = style.styleNo || `样式 #${style.styleId ?? '—'}`
  return `${no} · ${statusEnum.getLabel(style.status)}`
})
const actionOf = (row: any, type: string) => selection[rowKey(row, type)]?.action || row.recommended || 'KEEP'
const rebindOf = (row: any, type: string) => selection[rowKey(row, type)]?.rebindStyleId
function candidateState(row: any, type: string): Candidates {
  return candidates[rowKey(row, type)] ||= { records: [], page: 1, total: 0, keyword: '', loading: false, error: '', serial: 0 }
}
function setAction(row: any, type: string, action: string) {
  const key = rowKey(row, type)
  selection[key] = { action, rebindStyleId: action === 'REBIND' ? selection[key]?.rebindStyleId : undefined, touched: true }
}
function setRebind(row: any, type: string, value: number) {
  const target = candidateState(row, type).records.find(item => Number(item.styleId) === Number(value))
  selection[rowKey(row, type)] = { action: 'REBIND', rebindStyleId: value, touched: true, label: target ? `${target.styleNo} ${target.name || ''}` : undefined }
}
async function searchCandidates(row: any, type: string, keyword = '', page = 1) {
  const current = generation, state = candidateState(row, type), serial = ++state.serial
  state.loading = true; state.error = ''; state.keyword = keyword; state.page = page
  try {
    const params: any = { type, objectId: Number(row.id), keyword: keyword.trim() || undefined, pageNum: page, pageSize: 20 }
    if (row.candidateDependency && selection[row.candidateDependency]?.action === 'REBIND') params.proposedTargetId = selection[row.candidateDependency]?.rebindStyleId
    const result = await api().candidates(Number(props.styleId), params)
    if (current !== generation || serial !== state.serial) return
    state.records = result?.data?.records || []; state.total = Number(result?.data?.total || 0)
  } catch (cause) {
    if (current === generation && serial === state.serial) { state.records = []; state.total = 0; state.error = cause instanceof Error ? cause.message : '候选加载失败，请重试' }
  } finally { if (current === generation && serial === state.serial) state.loading = false }
}
function newRequestId() { return globalThis.crypto?.randomUUID?.() || `disable-${Date.now()}-${Math.random().toString(16).slice(2)}` }
function invalidate() { generation++; loading.value = false; data.value = null }
async function load() {
  const current = ++generation
  const styleId = Number(props.styleId)
  loading.value = false; error.value = ''; data.value = null; reason.value = ''; requestId = ''; requestSignature = ''
  Object.keys(selection).forEach(key => delete selection[key]); Object.keys(candidates).forEach(key => delete candidates[key])
  // 缺 id 或字段名不符时必须给出可读提示，不能静默返回留下空白弹窗。
  if (props.styleId == null || props.styleId === ('' as any)) {
    error.value = '缺少色版行标识（styleId），无法加载停用影响；请从色版明细行重新打开，或刷新台账后重试'
    return
  }
  if (!Number.isInteger(styleId) || styleId <= 0) {
    error.value = `色版行标识无效（styleId=${String(props.styleId)}），无法加载停用影响；请刷新台账后重试`
    return
  }
  loading.value = true
  try {
    const result = await api().preview(styleId)
    if (current !== generation || !props.modelValue) return
    if (!result?.data) throw new Error('预览未返回影响数据，请重试')
    const payload = result.data
    payload.groups = (Array.isArray(payload.groups) ? payload.groups : []).map((group: any) => ({ ...group, items: Array.isArray(group.items) ? group.items : [] }))
    data.value = payload
    for (const group of payload.groups) for (const row of group.items) {
      selection[rowKey(row, group.type)] = { action: row.recommended || 'KEEP', touched: false }
    }
  } catch (cause) {
    if (current !== generation) return
    data.value = null
    error.value = cause instanceof Error ? cause.message : '影响预览失败，请重试'
  } finally { if (current === generation) loading.value = false }
}
async function submit() {
  if (!data.value || saving.value || loading.value || error.value) return
  if (!reason.value.trim()) { ElMessage.warning('请填写停用原因'); return }
  const items: { type: string; id: number; action: string; rebindStyleId?: number }[] = []
  for (const group of data.value.groups || []) for (const row of group.items || []) {
    if (!row.editable) continue
    const action = actionOf(row, group.type), rebindStyleId = rebindOf(row, group.type)
    if (action === 'REBIND' && !rebindStyleId) { ElMessage.warning(`${group.label} ${row.no} 尚未选择换绑目标样式`); return }
    items.push({ type: group.type, id: Number(row.id), action, rebindStyleId })
  }
  const body = { expectedRevision: Number(data.value.style?.revision), reason: reason.value.trim(), items }
  const signature = JSON.stringify(body)
  if (signature !== requestSignature) { requestId = newRequestId(); requestSignature = signature }
  saving.value = true
  const current = generation, id = Number(props.styleId)
  try {
    await api().apply(id, { requestId, ...body })
    if (current !== generation) return
    ElMessage.success('停用成功，处置已生效'); emit('applied'); emit('update:modelValue', false)
  } catch (cause) { if (current === generation) ElMessage.error(cause instanceof Error ? cause.message : '停用失败，可重试') }
  finally { saving.value = false }
}
// el-dialog 在「挂载时 modelValue 已为 true」的情况下只把自己打开、不再 emit open，
// 所以拉取必须由 modelValue/styleId 的 watcher 驱动（任务码 dev-20261208-133）。
watch([() => props.modelValue, () => props.styleId], ([visible]) => {
  if (!visible) { invalidate(); return }
  void load()
}, { immediate: true })
onBeforeUnmount(invalidate)
</script>
<style scoped>
.impact-group { margin-top:14px; }
.impact-group h4 { margin:0 0 6px; }
.style-line { margin:10px 0 0; font-weight:600; }
.impact-empty { margin:0; color:var(--el-text-color-secondary); }
.dialog-feedback { margin-top:12px; }
.error { color:var(--el-color-danger); }
</style>
