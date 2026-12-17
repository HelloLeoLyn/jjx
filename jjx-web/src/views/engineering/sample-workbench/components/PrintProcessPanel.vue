<template>
  <div class="print-panel">
    <el-card shadow="never">
      <template #header>
        <span style="font-weight: 600">🖨️ 印刷工序（自定义工序，表格录入）</span>
        <span class="desc"
          >每行选择一个菲林样式，自动带出名称/色号/目数；可继续手动调整印序、色号、固定要求并挂材料。实际网版在打样执行阶段选择，行内保存会提交整份打样方案。</span
        >
        <el-button
          type="success"
          size="small"
          :loading="savingPlan"
          :disabled="readonly"
          title="保存打样方案：一并提交组装工序、本页印刷行、BOM 独立材料与工程备注"
          @click="savePlan"
          style="float: right; margin-top: -2px"
          >💾 保存打样方案</el-button
        >
      </template>

      <!-- 子结构 tabs（面板/上线/下线/未分类，与冲型组装一致） -->
      <el-tabs v-model="activeTab" type="border-card">
        <el-tab-pane
          v-for="tab in tabs"
          :key="tab.value"
          :name="tab.value"
          :label="`${tab.label}（${filtered(tab.value).length}）`"
        >
          <el-table :data="filtered(tab.value)" border stripe>
            <el-table-column label="#" width="44" align="center">
              <template #default="{ $index }">{{ $index + 1 }}</template>
            </el-table-column>
            <el-table-column label="印刷名称 *" min-width="140">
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
            <el-table-column label="菲林样式 *" min-width="300">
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
            <el-table-column label="固定印刷要求" min-width="300">
              <template #default="{ row }">
                <el-input :model-value="requirementValue(row, 'position')" :disabled="!canEdit(row)" placeholder="印刷位置" @update:model-value="v => setRequirement(row, 'position', v)" />
                <div style="display:flex;gap:4px;margin-top:4px">
                  <el-input :model-value="requirementValue(row, 'meshMin')" :disabled="!canEdit(row)" placeholder="目数下限" @update:model-value="v => setRequirement(row, 'meshMin', v)" />
                  <el-input :model-value="requirementValue(row, 'meshMax')" :disabled="!canEdit(row)" placeholder="目数上限" @update:model-value="v => setRequirement(row, 'meshMax', v)" />
                </div>
                <div style="display:flex;gap:4px;margin-top:4px">
                  <el-input :model-value="requirementValue(row, 'tensionMin')" :disabled="!canEdit(row)" placeholder="张力下限 N/cm" @update:model-value="v => setRequirement(row, 'tensionMin', v)" />
                  <el-input :model-value="requirementValue(row, 'tensionMax')" :disabled="!canEdit(row)" placeholder="张力上限 N/cm" @update:model-value="v => setRequirement(row, 'tensionMax', v)" />
                </div>
              </template>
            </el-table-column>
            <el-table-column label="色号" width="140">
              <template #default="{ row }">
                <PrintFieldAutocomplete
                  v-if="canEdit(row)"
                  :model-value="printColor(row)"
                  field="colorNo"
                  width="130px"
                  placeholder="选择或手输色号"
                  @update:model-value="(value: string) => setPrintColor(row, value)"
                />
                <span v-else>{{ printColor(row) || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="可用油墨罐" min-width="230">
              <template #default="{ row }">
                <ProcessInkAvailability :requirements="row.printRequirements" :film-style-json="row.filmStyleJson" :color-no="row.colorNo" />
                <small v-if="row.inkNo">历史油墨记录：{{ row.inkNo }}（只读）</small>
              </template>
            </el-table-column>
            <el-table-column label="历史菲林 / 网框（只读）" min-width="170">
              <template #default="{ row }">
                <div v-if="row.filmNo || row.screenNo" class="legacy-readonly">
                  <div v-if="row.filmNo">菲林：{{ row.filmNo }}</div>
                  <div v-if="row.screenNo">网框：{{ row.screenNo }}</div>
                </div>
                <span v-else class="legacy-empty">—</span>
              </template>
            </el-table-column>
            <el-table-column label="🧾 材料" min-width="180">
              <template #default="{ row }">
                <div class="mat-cell">
                  <el-tag
                    v-for="(m, i) in parseMaterials(row.materials)"
                    :key="i"
                    size="small"
                    type="info"
                    :closable="canEdit(row)"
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
            <el-table-column label="状态" width="110" align="left">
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
            <el-table-column label="操作" min-width="200" align="center" fixed="right">
              <template #header>
                <span>操作</span>
                <el-button
                  type="primary"
                  text
                  size="small"
                  :disabled="readonly"
                  @click="addPrintRow(activeTab)"
                  >添加印刷工序</el-button
                >
              </template>
              <template #default="{ row, $index }">
                <template v-if="!isEmptyRow(row)">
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
                  <!-- <el-button v-else size="small" link disabled>✓ 已存</el-button> -->
                  <el-button
                    size="small"
                    link
                    icon="Top"
                    :disabled="!canMove(row, -1)"
                    @click="canMove(row, -1) && movePrintRow(row, -1)"
                  ></el-button>
                  <el-button
                    size="small"
                    link
                    icon="Bottom"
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
                </template>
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
            暂无印刷工序，点表格右上角【添加印刷工序】新增一行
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
import { ref, watch } from 'vue'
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
  try { return JSON.parse(row.printRequirements || '{}') } catch { return {} }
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
