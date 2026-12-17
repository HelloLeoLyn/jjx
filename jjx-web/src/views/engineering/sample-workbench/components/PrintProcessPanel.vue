<template>
  <div class="print-panel">
    <el-card shadow="never">
      <template #header>
        <div class="panel-heading">
          <div class="panel-heading-copy">
            <strong>印刷工序</strong>
            <span class="desc">每行一个菲林样式；实际网版在打样执行时确认。展开可查看固定要求和可用油墨罐。</span>
          </div>
          <div class="panel-heading-actions">
            <el-button size="small" :disabled="readonly" @click="addPrintRow(activeTab)">添加印刷工序</el-button>
            <el-button
              type="success"
              size="small"
              :loading="savingPlan"
              :disabled="readonly"
              title="保存打样方案：一并提交组装工序、本页印刷行、BOM 独立材料与工程备注"
              @click="savePlan"
            >保存打样方案</el-button>
          </div>
        </div>
      </template>

      <!-- 子结构 tabs（面板/上线/下线/未分类，与冲型组装一致） -->
      <el-tabs v-model="activeTab" type="border-card">
        <el-tab-pane
          v-for="tab in tabs"
          :key="tab.value"
          :name="tab.value"
          :label="`${tab.label}（${filtered(tab.value).length}）`"
        >
          <el-table
            class="print-table"
            :data="filtered(tab.value)"
            :row-key="rowKey"
            :expand-row-keys="expandedKeys"
            size="small"
            border
            stripe
            @expand-change="syncExpanded"
          >
            <el-table-column type="expand" width="34">
              <template #default="{ row }">
                <div v-if="isExpanded(row)" class="print-details" data-test="print-details">
                  <section class="requirements-detail">
                    <h4>固定印刷要求</h4>
                    <div class="requirements-grid">
                      <label v-for="field in requirementFields" :key="field.key" :class="{ 'position-field': field.key === 'position' }">
                        <span>{{ field.label }}</span>
                        <el-input
                          :model-value="requirementValue(row, field.key)"
                          :disabled="!canEdit(row)"
                          :aria-label="`${row.printName || '印刷'}${field.label}`"
                          :placeholder="field.placeholder"
                          size="small"
                          @update:model-value="value => setRequirement(row, field.key, value)"
                        />
                      </label>
                    </div>
                    <p class="detail-hint">{{ canEdit(row) ? '修改后点击「保存打样方案」统一保存。' : '当前工序只读，固定要求不可修改。' }}</p>
                  </section>
                  <section class="ink-detail">
                    <h4>可用油墨罐</h4>
                    <ProcessInkAvailability :requirements="row.printRequirements" :film-style-json="row.filmStyleJson" :color-no="row.colorNo" />
                    <small v-if="row.inkNo" class="legacy-readonly">历史油墨记录：{{ row.inkNo }}（只读）</small>
                  </section>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="#" width="36" align="center">
              <template #default="{ $index }">{{ $index + 1 }}</template>
            </el-table-column>
            <el-table-column label="印刷名称 *" min-width="116">
              <template #default="{ row }">
                <el-autocomplete :disabled="!canEdit(row)"
                  :model-value="row.printName"
                  @update:model-value="value => setPrintName(row, value)"
                  size="small"
                  :fetch-suggestions="(q, cb) => suggestFrom(q, cb, 'printNames')"
                  :trigger-on-focus="true"
                  clearable
                  placeholder="如：丝印/移印/网印"
                  :class="{ 'input-error': !(row.printName || '').trim() }"
                />
              </template>
            </el-table-column>
            <el-table-column label="菲林样式 *" min-width="200">
              <template #default="{ row }">
                <PrintChainSelector
                  :film-id="row.filmId"
                  :film-style-json="row.filmStyleJson"
                  :requirements="row.printRequirements"
                  :process-name="row.printName"
                  :product-id="productId"
                  :disabled="!canEdit(row)"
                  :legacy-label="legacyLabel(row)"
                  @change="(patch) => applyStyleChange(row, patch)"
                />
              </template>
            </el-table-column>
            <el-table-column label="固定印刷要求" min-width="156">
              <template #default="{ row }">
                <button
                  class="requirements-summary"
                  type="button"
                  :title="requirementSummary(row)"
                  :aria-label="`查看${row.printName || '印刷'}固定要求`"
                  :aria-expanded="isExpanded(row)"
                  @click="showDetails(row)"
                >{{ requirementSummary(row) }}</button>
              </template>
            </el-table-column>
            <el-table-column label="色号" min-width="124">
              <template #default="{ row }">
                <PrintFieldAutocomplete
                  v-if="canEdit(row)"
                  :model-value="printColor(row)"
                  field="colorNo"
                  width="100%"
                  placeholder="选择或手输色号"
                  @update:model-value="(value: string) => setPrintColor(row, value)"
                />
                <span v-else>{{ printColor(row) || '—' }}</span>
                <el-button size="small" link type="primary" class="ink-toggle" @click="showDetails(row)">查看可用罐</el-button>
              </template>
            </el-table-column>
            <el-table-column v-if="hasLegacyReferences" label="历史菲林 / 网框（只读）" min-width="145">
              <template #default="{ row }">
                <div v-if="row.filmNo || row.screenNo" class="legacy-readonly">
                  <div v-if="row.filmNo">菲林：{{ row.filmNo }}</div>
                  <div v-if="row.screenNo">网框：{{ row.screenNo }}</div>
                </div>
                <span v-else class="legacy-empty">—</span>
              </template>
            </el-table-column>
            <el-table-column label="材料" min-width="134">
              <template #default="{ row }">
                <div class="mat-cell">
                  <el-tag
                    v-for="(m, i) in parseMaterials(row.materials)"
                    :key="i"
                    size="small"
                    type="info"
                    :closable="canEdit(row)"
                    :title="`${m.name || ''}${m.spec ? ' ' + m.spec : ''}${m.qty ? ' ×' + m.qty : ''}`"
                    @close="removeMaterial(row, i)"
                    style="margin-right: 4px; margin-bottom: 2px"
                  >
                    {{ m.name }}{{ m.spec ? ' ' + m.spec : '' }}{{ m.qty ? ' ×' + m.qty : '' }}
                  </el-tag>
                  <el-button
                    size="small"
                    link
                    type="primary"
                    icon="Plus"
                    :disabled="!canEdit(row)"
                    @click="openMaterialPicker(row)"
                    >材料</el-button
                  >
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="82" align="left">
              <template #default="{ row }">
                <el-tag
                  :type="
                    row.status === ProcessStatusEnum.DONE.value
                      ? 'success'
                      : row.status === ProcessStatusEnum.DOING.value
                        ? 'warning'
                        : 'info'
                  "
                  size="small"
                >
                  {{
                    row.status === ProcessStatusEnum.DONE.value
                      ? '✓ 已完成'
                      : row.status === ProcessStatusEnum.DOING.value
                        ? '⏳ 进行中'
                        : '待做'
                  }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" min-width="128" align="center" fixed="right">
              <template #default="{ row, $index }">
                <div v-if="!isEmptyRow(row)" class="row-actions">
                  <el-button
                    v-if="canEdit(row) && row.saveState === 'dirty'"
                    size="small"
                    link
                    type="primary"
                    :loading="savingPlan"
                    title="保存整份打样方案（含本行、组装工序、BOM 独立材料与工程备注）"
                    aria-label="保存整份打样方案"
                    @click="handleRowSave(row)"
                    >保存</el-button
                  >
                  <el-button
                    size="small"
                    link
                    icon="Top"
                    aria-label="上移印刷工序"
                    :disabled="!canMove(row, -1)"
                    @click="canMove(row, -1) && movePrintRow(row, -1)"
                  ></el-button>
                  <el-button
                    size="small"
                    link
                    icon="Bottom"
                    aria-label="下移印刷工序"
                    :disabled="!canMove(row, 1)"
                    @click="canMove(row, 1) && movePrintRow(row, 1)"
                  ></el-button>
                  <el-button
                    size="small"
                    link
                    type="danger"
                    :disabled="!canDelete(row)"
                    @click="handleDeleteRow(row)"
                    >删除</el-button
                  >
                </div>
                <!-- 空行（待录入占位行）也提供删除：防止手动新增多行空行后无法清理（2026-09-04） -->
                <el-button
                  v-else
                  size="small"
                  link
                  type="danger"
                  :disabled="!canDelete(row)"
                  @click="handleDeleteRow(row, $index)"
                  >删除</el-button
                >
              </template>
            </el-table-column>
          </el-table>
          <div
            v-if="!filtered(tab.value).length"
            style="text-align: center; color: #c0c4cc; padding: 24px 0; font-size: 13px"
          >
            暂无印刷工序，点上方【添加印刷工序】新增一行
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 材料选择弹窗 -->
    <el-dialog v-model="pickerVisible" title="添加材料" width="480px" append-to-body>
      <MaterialSelector
        v-if="pickerVisible"
        :material-id="pickerMaterial?.materialId"
        :material-name="pickerMaterial?.materialName"
        :specification="pickerMaterial?.specification"
        :material-code="pickerMaterial?.materialCode"
        show-material-code
        browse-on-focus
        :keep-text-on-blur="false"
        :create-permissions="SAMPLE_MATERIAL_PERMS"
        :confirm-selection="true"
        @select="(material) => pickerMaterial = material"
        @clear="pickerMaterial = null"
        @draft-change="(draft) => pickerDraft = draft"
        @create="openCreateMaterial"
      />
      <template #footer>
        <el-button @click="pickerVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!pickerMaterial || !!pickerDraft?.pending" @click="confirmMaterial"
          >添加</el-button
        >
      </template>
    </el-dialog>

    <!-- 物料建档（同款入口） -->
    <MaterialFormDialog
      v-model="matFormVisible"
      :preset-data="matFormPreset"
      @success="onMaterialCreated"
    />
  </div>
</template>

<script setup lang="ts">
import PrintChainSelector from '@/views/product/route/components/PrintChainSelector.vue'
import PrintFieldAutocomplete from '@/components/print/PrintFieldAutocomplete.vue'
import ProcessInkAvailability from '@/components/printing/ProcessInkAvailability.vue'
import MaterialSelector from '@/components/Selector/MaterialSelector.vue'
import MaterialFormDialog from '@/components/inventory/MaterialFormDialog.vue'
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getProcessHistory } from '@/api/sales/sampleOrder'
import { ProcessStatusEnum } from '@/enums/product/process'
import { isPlanLocked } from '../composables/useProcessExecution'

/**
 * 印刷工序面板（dev-20260811-009 / dev-20261215-015）
 * 方案编制：每行一个标准菲林样式，自动带出名称/色号/目数；人工调整与材料挂接保留。
 * 实际网版改由打样执行阶段选择/确认；旧菲林/网框字段仅历史只读回显。
 */
const props = defineProps<{
  printList: any[]
  savingPlan: boolean
  parseMaterials: (json?: string | null) => any[]
  addPrintRow: (category?: string) => void
  removePrintRow: (row: any) => void
  movePrintRow: (row: any, dir: number) => void
  savePlan: () => Promise<boolean>
  readonly?: boolean
  productId?: number | null
}>()

// 子结构 tabs（与冲型组装 planTabs 一致）
const tabs = [
  { value: 'PANEL', label: '面板' },
  { value: 'UP_LINE', label: '上线' },
  { value: 'DOWN_LINE', label: '下线' },
  { value: '', label: '未分类' },
]
const activeTab = ref('PANEL')
const canEdit = (row: any) => !!row && !props.readonly && !isPlanLocked(row)

// 展开态只属于当前界面，不写入行草稿或保存参数。
const expandedKeys = ref<string[]>([])
const fallbackKeys = new WeakMap<object, string>()
let fallbackKeySequence = 0
function rowKey(row: any): string {
  if (row.uid != null) return String(row.uid)
  if (row.processId != null) return `process-${row.processId}`
  if (!fallbackKeys.has(row)) fallbackKeys.set(row, `local-${++fallbackKeySequence}`)
  return fallbackKeys.get(row)!
}
const isExpanded = (row: any) => expandedKeys.value.includes(rowKey(row))
function showDetails(row: any) {
  if (!isExpanded(row)) expandedKeys.value = [...expandedKeys.value, rowKey(row)]
}
function syncExpanded(row: any, expandedRows: any[]) {
  const categoryKeys = new Set(filtered(row.category || '').map(rowKey))
  expandedKeys.value = [...expandedKeys.value.filter(key => !categoryKeys.has(key)), ...expandedRows.map(rowKey)]
}
watch(() => props.printList.map(rowKey), keys => {
  expandedKeys.value = expandedKeys.value.filter(key => keys.includes(key))
})
const hasLegacyReferences = computed(() => props.printList.some(row => row.filmNo || row.screenNo))
const requirementFields = [
  { key: 'position', label: '印刷位置', placeholder: '未设置' },
  { key: 'meshMin', label: '目数下限（目）', placeholder: '未设置下限' },
  { key: 'meshMax', label: '目数上限（目）', placeholder: '未设置上限' },
  { key: 'tensionMin', label: '张力下限（N/cm）', placeholder: '未设置下限' },
  { key: 'tensionMax', label: '张力上限（N/cm）', placeholder: '未设置上限' },
]
function requirementSummary(row: any): string {
  const values = requirementObject(row)
  const range = (minKey: string, maxKey: string, unit: string) => {
    const min = values[minKey], max = values[maxKey]
    const present = (value: any) => value != null && String(value).trim() !== ''
    if (present(min) && present(max)) return `${String(min) === String(max) ? min : `${min}–${max}`}${unit}`
    if (present(min)) return `≥${min}${unit}`
    if (present(max)) return `≤${max}${unit}`
    return ''
  }
  return [values.position, range('meshMin', 'meshMax', '目'), range('tensionMin', 'tensionMax', 'N/cm')]
    .filter(value => value != null && String(value).trim() !== '').join(' · ') || '未设置要求'
}

// 印刷历史联想缓存（印刷名称仍沿用历史联想）
const historyCache = ref<Record<string, string[]>>({ printNames: [], colorNos: [], inkNos: [] })

async function loadHistory() {
  try {
    const res: any = await getProcessHistory()
    if (res?.data) historyCache.value = res.data
  } catch {
    /* 联想失败不影响录入 */
  }
}
loadHistory()

// 历史联想：从缓存按关键字过滤，返回 [{value}]
function suggestFrom(query: string, cb: (items: { value: string }[]) => void, key: string) {
  const list: string[] = historyCache.value[key] || []
  const q = (query || '').trim().toLowerCase()
  const filtered = q ? list.filter((v) => v.toLowerCase().includes(q)) : list
  cb(filtered.slice(0, 20).map((value) => ({ value })))
}

function filtered(value: string) {
  return props.printList.filter((r) => (r.category || '') === value)
}

// 空行判定：新建行(uid 以 new- 开头)且所有录入字段为空
function isEmptyRow(r: any) {
  return (
    !!r &&
    String(r.uid || '').startsWith('new-') &&
    !(r.printName || '').trim() &&
    !(r.colorNo || '').trim() &&
    !(r.colorNoLabel || '').trim() &&
    r.inkMaterialId == null &&
    !(r.inkNo || '').trim() &&
    !(r.screenNo || '').trim() &&
    !r.filmId &&
    !r.filmStyleJson
  )
}

function legacyLabel(row: any) {
  return [row.artworkNo, row.artworkVersionNo].filter(Boolean).join(' / ')
}

/** 标准样式选择器变更：保存单一样式快照，自动带出印序名/色号/目数，保留人工已改值。 */
function applyStyleChange(row: any, patch: any) {
  if (!canEdit(row)) return
  Object.assign(row, {
    filmId: patch.filmId ?? null,
    filmStyleJson: patch.filmStyleJson ?? null,
    printRequirements: patch.printRequirements ?? row.printRequirements ?? '{}',
    artworkVersionId: null,
    artworkNo: '',
    artworkName: '',
    artworkVersionNo: '',
    defaultPlateId: patch.defaultPlateId ?? null,
    defaultPlateNo: patch.defaultPlateNo || '',
    defaultFrameNo: patch.defaultFrameNo || '',
  })
  if (patch.processName !== undefined) row.printName = patch.processName
  const styles = requirementObject(row).styles
  if (Array.isArray(styles) && styles.length === 1 && typeof styles[0]?.inkColor === 'string')
    row.colorNo = styles[0].inkColor
  row.selectedActualResource = null
  row.selectedActualPlateId = null
  row.saveState = 'dirty'
}

function requirementObject(row: any): Record<string, any> {
  try {
    const value = JSON.parse(row.printRequirements || '{}')
    return value && typeof value === 'object' && !Array.isArray(value) ? value : {}
  } catch { return {} }
}
function printColor(row: any): string {
  const styles = requirementObject(row).styles
  if (Array.isArray(styles) && styles.length === 1 && Object.prototype.hasOwnProperty.call(styles[0], 'inkColor'))
    return String(styles[0].inkColor ?? '')
  return row.colorNo || ''
}
function setPrintName(row: any, value: string | number) {
  if (!canEdit(row)) return
  row.printName = String(value)
  row.saveState = 'dirty'
}
function setPrintColor(row: any, value: string) {
  if (!canEdit(row)) return
  const requirements = requirementObject(row)
  if (Array.isArray(requirements.styles) && requirements.styles.length === 1) {
    requirements.styles[0].inkColor = value
    row.printRequirements = JSON.stringify(requirements)
    row.colorNo = value
  } else {
    row.colorNo = value
    row.colorNoLabel = ''
  }
  row.saveState = 'dirty'
}
function requirementValue(row: any, key: string): string {
  return String(requirementObject(row)[key] ?? '')
}
function setRequirement(row: any, key: string, value: string) {
  if (!canEdit(row)) return
  const requirements = requirementObject(row)
  if (!value.trim()) delete requirements[key]
  else requirements[key] = key === 'position' ? value.trim() : Number.isFinite(Number(value)) ? Number(value) : value
  row.printRequirements = JSON.stringify(requirements)
  row.saveState = 'dirty'
}

/** 行内容串（dirty 比对用，不含 uid） */
function rowContent(r: any) {
  return `${r.filmId ?? ''}|${r.filmStyleJson ?? ''}|${r.artworkVersionId ?? ''}|${r.defaultPlateId ?? ''}|${r.printRequirements ?? ''}|${(r.printName || '').trim()}|${(r.colorNo || '').trim()}|${(r.colorNoLabel || '').trim()}|${r.inkMaterialId ?? ''}|${(r.inkNo || '').trim()}|${(r.screenNo || '').trim()}|${r.materials || ''}`
}

// 删除行：空行/内容行都直接移除，删完不回弹（dev-20261018-036：不再自动补空行，新增只由按钮触发）；
// 内容行删除同父级语义（本地移除，保存后后端生效）
function handleDeleteRow(row: any, _$index?: number) {
  if (!canDelete(row)) return
  const isEmpty = isEmptyRow(row)
  const i = props.printList.indexOf(row)
  if (i < 0) return
  props.printList.splice(i, 1)
  ElMessage.success(isEmpty ? '已删除空行' : '已删除该印刷工序（保存后生效）')
}

// 行级保存（2026-08-12）：编辑不再自动补行，点“保存”才提交并触发新行/材料/执行时间线

// 空行只由「添加印刷工序」按钮显式新增（dev-20261018-036）：
// 加载 / 保存后重载 / 切换分类都不再自动补行，删除空行也不会回弹；空态保留显式新增入口。

// 行内容变化 → 标记 dirty：逐行比对 uid→内容快照，仅真正编辑过的行标 dirty
// （2026-09-04 修复：删除/自动补行属于结构变化，不应把其它行误标 dirty 而弹出“保存”按钮）
const rowContentSnapshot = ref<Record<string, string>>({})
watch(
  () => props.printList.map((r) => `${r.uid}::${rowContent(r)}`).join('|'),
  () => {
    const snap = rowContentSnapshot.value
    props.printList.forEach((r) => {
      if (isEmptyRow(r)) return
      if (r.saveState === 'saving') return
      const uid = String(r.uid)
      const content = rowContent(r)
      if (snap[uid] !== undefined && snap[uid] !== content) {
        r.saveState = 'dirty'
      }
    })
    const next: Record<string, string> = {}
    props.printList.forEach((r) => {
      next[String(r.uid)] = rowContent(r)
    })
    rowContentSnapshot.value = next
  },
  { immediate: true }
)

// 行保存：提交整单（父组件 savePlan 内含 loadPlan+loadBom），成功后自动补空行/刷新时间线
async function handleRowSave(row: any) {
  if (!canEdit(row) || props.savingPlan) return
  row.saveState = 'saving'
  try {
    if (!(await props.savePlan())) row.saveState = 'dirty'
  } catch (e: any) {
    row.saveState = 'dirty'
    ElMessage.error(e?.message || '保存失败')
  }
}
function canDelete(row: any) {
  const index = props.printList.indexOf(row)
  return canEdit(row) && index >= 0 && !props.printList.slice(index + 1).some(isPlanLocked)
}
function canMove(row: any, dir: number) {
  const index = props.printList.indexOf(row)
  const other = props.printList[index + dir]
  return canEdit(row) && index >= 0 && !!other && canEdit(other)
}
// 材料选择弹窗
const pickerVisible = ref(false)
const pickerMaterial = ref<any>(null)
const pickerDraft = ref<{ pending: boolean; text: string } | null>(null)
const pickerTarget = ref<any>(null)

// 建档入口（同款）：权限跟随打样工作台；搜过且无同名物料时出现
const SAMPLE_MATERIAL_PERMS = ['engineering:sample:workbench']
const matFormVisible = ref(false)
const matFormPreset = ref<{ materialName?: string; unit?: string }>({})
function openCreateMaterial(keyword: string) {
  if (!canEdit(pickerTarget.value)) return
  matFormPreset.value = { materialName: keyword, unit: 'PCS' }
  matFormVisible.value = true
}
function onMaterialCreated(mat: any) {
  matFormVisible.value = false
  if (mat && mat.materialId) {
    pickerMaterial.value = mat
    ElMessage.success(`已建档「${mat.materialName}」，请点“添加”加入本工序`)
  }
}

function openMaterialPicker(row: any) {
  if (!canEdit(row)) return
  pickerTarget.value = row
  pickerMaterial.value = null
  pickerVisible.value = true
}

function confirmMaterial() {
  const row = pickerTarget.value
  const opt = pickerMaterial.value
  if (!row || !opt || !canEdit(row)) return
  const mats = props.parseMaterials(row.materials) || []
  mats.push({
    name: opt.materialName,
    spec: opt.specification || '',
    qty: 1,
    unit: opt.unit || opt.unitName || 'PCS',
    materialId: opt.materialId,
    materialCode: opt.materialCode || '',
  })
  row.materials = JSON.stringify(mats)
  row.saveState = 'dirty'
  pickerVisible.value = false
  ElMessage.success(`已添加 ${opt.materialName} 到该印刷工序`)
}

function removeMaterial(row: any, idx: number) {
  if (!canEdit(row)) return
  const mats = props.parseMaterials(row.materials) || []
  mats.splice(idx, 1)
  row.materials = mats.length ? JSON.stringify(mats) : null
  row.saveState = 'dirty'
}
</script>

<style scoped>
.print-panel {
  min-width: 0;
}
.panel-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.panel-heading-copy {
  flex: 1 1 400px;
  min-width: 0;
}
.panel-heading-copy strong {
  display: block;
  margin-bottom: 4px;
}
.panel-heading-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.panel-heading-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.print-table :deep(.el-autocomplete),
.print-table :deep(.print-field) {
  width: 100%;
  min-width: 0;
}
.print-table :deep(.el-table__cell .cell) {
  padding-right: 8px;
  padding-left: 8px;
}
.requirements-summary {
  display: block;
  width: 100%;
  padding: 0;
  border: 0;
  background: none;
  color: var(--el-color-primary);
  font: inherit;
  line-height: 1.6;
  text-align: left;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  cursor: pointer;
}
.requirements-summary:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}
.ink-toggle {
  display: block;
  margin-top: 4px;
}
.row-actions {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex-wrap: wrap;
}
.row-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.mat-cell :deep(.el-tag) {
  max-width: 100%;
}
.mat-cell :deep(.el-tag__content) {
  overflow: hidden;
  text-overflow: ellipsis;
}
.print-details {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 24px;
  padding: 16px 24px;
  background: var(--el-fill-color-lighter);
}
.print-details section {
  min-width: 0;
}
.print-details h4 {
  margin: 0 0 12px;
  font-size: 13px;
  font-weight: 600;
}
.requirements-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 12px;
}
.requirements-grid label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.position-field {
  grid-column: 1 / -1;
}
.detail-hint {
  margin: 10px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.ink-detail {
  border-left: 1px solid var(--el-border-color-lighter);
  padding-left: 24px;
}
.ink-detail small {
  display: block;
  margin-top: 10px;
}
@media (max-width: 900px) {
  .print-details {
    grid-template-columns: minmax(0, 1fr);
    gap: 16px;
    padding: 12px;
  }
  .ink-detail {
    padding-top: 16px;
    padding-left: 0;
    border-top: 1px solid var(--el-border-color-lighter);
    border-left: 0;
  }
}
.desc {
  color: #909399;
  font-size: 12px;
  margin-left: 8px;
}
.mat-cell {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
}
.input-error :deep(.el-input__inner) {
  border-color: #f56c6c;
}
.legacy-readonly {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
.legacy-empty {
  color: var(--el-text-color-placeholder);
}
</style>
