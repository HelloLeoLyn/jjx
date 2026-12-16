<template>
  <div class="app-container formula-page">
    <header class="page-heading">
      <div>
        <h2>配方库</h2>
        <p>按色号维护标准原料配方，调配时按计划量带出</p>
      </div>
      <div class="heading-actions">
        <el-popover placement="bottom-end" :width="360" trigger="click">
          <template #reference><el-button text>使用说明</el-button></template>
          <div class="usage-guide">
            <strong>标准配方如何使用</strong>
            <p>配方维护不扣库存；调配保存时才按实际原料重量扣料、入库。</p>
            <p>同色号有多条启用配方时，调配优先带出最近更新的一条。</p>
            <p>停用后此配方不再自动带出，已有调配记录保留。</p>
          </div>
        </el-popover>
        <el-button v-if="canEdit" type="primary" @click="open()">＋ 新建配方</el-button>
      </div>
    </header>
    <el-form inline class="formula-filter" @submit.prevent="load(1)">
      <el-form-item label="色号"
        ><el-input
          v-model="colorNoFilter"
          clearable
          placeholder="按色号筛选"
          @keyup.enter="load(1)"
      /></el-form-item>
      <el-form-item label="关键词"
        ><el-input v-model="keyword" clearable placeholder="配方名称 / 色号" @keyup.enter="load(1)"
      /></el-form-item>
      <el-form-item label="状态"
        ><EnumSelect
          :model-value="statusFilter"
          :enum-obj="CommonStatusEnum"
          clearable
          placeholder="全部状态"
          class="status-filter"
          @update:model-value="setStatusFilter"
      /></el-form-item>
      <div class="filter-actions">
        <el-button type="primary" :loading="loading" @click="load(1)">查询</el-button
        ><el-button @click="resetFilters">重置</el-button>
      </div>
    </el-form>
    <div v-if="appliedColorNo" class="selection-tip" role="note">
      <strong>{{ appliedColorNo }}</strong
      ><span>同色号有多条启用配方时，调配优先带出最近更新的一条。当前列表排序不代表带出顺序。</span>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" class="list-error" />
    <section class="list-card">
      <div class="list-heading">
        <strong>标准配方</strong><span>共 {{ total }} 条</span>
      </div>
      <el-table :data="rows" v-loading="loading" class="formula-table">
        <el-table-column label="色号" min-width="150" show-overflow-tooltip
          ><template #default="{ row }"
            ><FormulaColorMark :code="row.colorNo" :hex="hexOf(row.colorNo)" /></template
        ></el-table-column>
        <el-table-column label="配方名称" min-width="190" show-overflow-tooltip
          ><template #default="{ row }"
            ><el-button link type="primary" class="formula-name" @click="open(row, true)">{{
              row.name || row.colorNo
            }}</el-button></template
          ></el-table-column
        >
        <el-table-column label="原料" min-width="90"
          ><template #default="{ row }"
            ><span class="ingredient-count">{{ row.lineCount ?? '—' }}</span> 种原料</template
          ></el-table-column
        >
        <el-table-column label="标准总重" min-width="125" align="right"
          ><template #default="{ row }"
            ><strong class="weight-number">{{ weightText(row.totalGrams) }}</strong
            ><span class="weight-unit">g</span></template
          ></el-table-column
        >
        <el-table-column label="状态" width="85" align="center"
          ><template #default="{ row }"
            ><el-tag v-bind="CommonStatusEnum.getTagProps(row.status)">{{
              CommonStatusEnum.getLabel(row.status)
            }}</el-tag></template
          ></el-table-column
        >
        <el-table-column label="最近更新" min-width="165" show-overflow-tooltip
          ><template #default="{ row }"
            ><div class="cell-stack">
              <span>{{ timeText(row.updateTime || row.createTime) }}</span
              ><small>{{ row.updateBy || row.createBy || '未记录维护人' }}</small>
            </div></template
          ></el-table-column
        >
        <el-table-column label="操作" width="160" fixed="right"
          ><template #default="{ row }">
            <el-button link type="primary" @click="open(row, true)">查看</el-button>
            <el-button v-if="canEdit" link @click="open(row)">编辑</el-button>
            <el-dropdown
              v-if="canEdit"
              trigger="click"
              class="row-more"
              popper-class="formula-actions-menu"
            >
              <el-button link aria-label="更多配方操作"
                >更多 <span aria-hidden="true">⌄</span></el-button
              >
              <template #dropdown
                ><el-dropdown-menu>
                  <el-dropdown-item @click="toggleStatus(row)">{{
                    isEnabled(row) ? '停用' : '启用'
                  }}</el-dropdown-item>
                  <el-dropdown-item divided class="danger-action" @click="removeFormula(row)"
                    >删除</el-dropdown-item
                  >
                </el-dropdown-menu></template
              >
            </el-dropdown>
          </template></el-table-column
        >
        <template #empty
          ><el-empty
            :description="
              colorNoFilter || keyword || statusFilter !== undefined
                ? '没有符合条件的配方，请调整筛选条件'
                : '暂无标准配方'
            "
            :image-size="72"
        /></template>
      </el-table>
      <div class="list-footer">
        <el-pagination
          v-model:current-page="page"
          :page-size="20"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </div>
    </section>

    <el-dialog
      v-model="visible"
      :title="readOnly ? '配方详情' : editingId ? '编辑配方' : '新建配方'"
      width="min(1040px, 96vw)"
      top="6vh"
      append-to-body
      :close-on-click-modal="false"
      @closed="detailGeneration++"
    >
      <div v-loading="detailLoading" class="formula-dialog-body">
        <el-alert
          v-if="formError"
          :title="formError"
          type="error"
          :closable="false"
          class="form-error"
        />
        <template v-if="readOnly">
          <section class="formula-overview">
            <FormulaColorMark :code="form.colorNo" :hex="hexOf(form.colorNo)" large />
            <div class="formula-identity">
              <h3>{{ form.name || form.colorNo }}</h3>
              <el-tag v-bind="CommonStatusEnum.getTagProps(form.status)">{{
                CommonStatusEnum.getLabel(form.status)
              }}</el-tag>
            </div>
          </section>
          <div class="detail-meta">
            <span
              >标准总重 <strong>{{ weightText(totalGrams) }} g</strong></span
            ><span>{{ form.lines.length }} 种原料</span
            ><span
              >最近更新 {{ timeText(detailRecord?.updateTime || detailRecord?.createTime) }}</span
            ><span>维护人 {{ detailRecord?.updateBy || detailRecord?.createBy || '未记录' }}</span>
          </div>
          <section class="detail-lines">
            <h4>原料配方</h4>
            <el-table :data="form.lines" class="readonly-lines">
              <el-table-column label="原料名称" min-width="240"
                ><template #default="{ row }">{{
                  row.name || '未记录原料名称'
                }}</template></el-table-column
              >
              <el-table-column label="克数" width="150" align="right"
                ><template #default="{ row }"
                  ><strong>{{ weightText(row.grams) }}</strong
                  ><span class="weight-unit">g</span></template
                ></el-table-column
              >
              <el-table-column label="配比" width="180" align="right"
                ><template #default="{ row }"
                  ><div class="ratio-cell">
                    <span>{{ percentageText(row.grams) }}</span
                    ><span class="ratio-track" aria-hidden="true"
                      ><span :style="{ width: `${percentageValue(row.grams)}%` }"
                    /></span></div></template
              ></el-table-column>
            </el-table>
          </section>
          <section class="detail-remark">
            <h4>备注</h4>
            <p>{{ form.remark || '未填写备注' }}</p>
          </section>
        </template>
        <el-form
          v-else
          label-position="top"
          :disabled="saving || detailLoading"
          class="formula-form"
        >
          <section class="form-section">
            <h4><span class="section-step">01</span> 配方信息</h4>
            <el-row :gutter="20">
              <el-col :xs="24" :sm="8"
                ><el-form-item label="色号" required
                  ><ColorCodePicker
                    v-model="form.colorNo"
                    :disabled="saving || detailLoading"
                    @pick="onColorPick" /></el-form-item
              ></el-col>
              <el-col :xs="24" :sm="10"
                ><el-form-item label="配方名称"
                  ><el-input
                    v-model="form.name"
                    maxlength="200"
                    placeholder="留空时使用色号" /></el-form-item
              ></el-col>
              <el-col :xs="24" :sm="6"
                ><el-form-item label="状态"
                  ><EnumSelect
                    :model-value="form.status"
                    :enum-obj="CommonStatusEnum"
                    style="width: 100%"
                    @update:model-value="setFormStatus" /></el-form-item
              ></el-col>
            </el-row>
            <div class="form-guidance">
              <FormulaColorMark
                v-if="form.colorNo"
                :code="form.colorNo"
                :hex="hexOf(form.colorNo)"
              /><span>停用后此配方不再自动带出，已有调配记录保留。</span>
            </div>
          </section>
          <section class="form-section ingredients-section">
            <div class="section-heading">
              <h4><span class="section-step">02</span> 原料配方</h4>
              <span class="field-tip">配比按已填写的有效克数计算，仅作核对</span>
            </div>
            <el-table :data="form.lines" row-key="key" class="ingredient-table">
              <el-table-column label="原料（搜索选择油墨物料）" min-width="300"
                ><template #default="{ row }"
                  ><MaterialSelector
                    :material-id="row.materialId"
                    :material-name="row.name"
                    material-meta="INK"
                    :disabled="saving || detailLoading"
                    placeholder="输入油墨名称/编码搜索"
                    @select="(material: InventoryMaterial) => selectMaterial(row, material)"
                    @clear="clearMaterial(row)" /></template
              ></el-table-column>
              <el-table-column label="克数(g)" width="170"
                ><template #default="{ row }"
                  ><el-input-number
                    v-model="row.grams"
                    :disabled="saving || detailLoading"
                    :min="0.001"
                    :precision="3"
                    :controls="false"
                    placeholder="必填"
                    style="width: 100%" /></template
              ></el-table-column>
              <el-table-column label="配比" width="145" align="right"
                ><template #default="{ row }"
                  ><div class="ratio-cell">
                    <span>{{ percentageText(row.grams) }}</span
                    ><span class="ratio-track" aria-hidden="true"
                      ><span :style="{ width: `${percentageValue(row.grams)}%` }"
                    /></span></div></template
              ></el-table-column>
              <el-table-column label="操作" width="75" align="center"
                ><template #default="{ $index }"
                  ><el-button
                    link
                    type="danger"
                    :disabled="saving || detailLoading || form.lines.length <= 1"
                    @click="removeLine($index)"
                    >删除</el-button
                  ></template
                ></el-table-column
              >
            </el-table>
            <div class="ingredient-footer">
              <el-button
                :disabled="form.lines.length >= 100 || saving || detailLoading"
                @click="addLine"
                >＋ 添加原料</el-button
              ><span class="field-tip">调配时按计划调墨量等比换算原料克数</span>
            </div>
          </section>
          <details class="remark-section" :open="!!form.remark">
            <summary>配方备注（选填）</summary>
            <el-form-item label="备注"
              ><el-input
                v-model="form.remark"
                type="textarea"
                :rows="2"
                maxlength="500"
                show-word-limit
                placeholder="记录适用条件、注意事项等"
            /></el-form-item>
          </details>
        </el-form>
      </div>
      <template #footer
        ><div class="dialog-footer">
          <div class="total-summary">
            <span
              >标准总重 <strong>{{ weightText(totalGrams) }} <small>g</small></strong></span
            ><small
              >{{ form.lines.length }} 种原料{{ readOnly ? '' : ' · 配方维护不扣库存' }}</small
            >
          </div>
          <div class="dialog-actions">
            <el-button :disabled="saving" @click="visible = false">关闭</el-button
            ><el-button
              v-if="!readOnly && canEdit"
              type="primary"
              :loading="saving"
              :disabled="detailLoading || !!formError"
              @click="save"
              >保存</el-button
            >
          </div>
        </div></template
      >
    </el-dialog>
  </div>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { inkFormulaApi, type InkFormula, type InkFormulaSave } from '@/api/engineering/inkFormula'
import type { InventoryMaterial } from '@/types/inventory/material'
import { CommonStatusEnum } from '@/enums/common/StatusEnum'
import { useUserStore } from '@/store/modules/user'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import MaterialSelector from '@/components/Selector/MaterialSelector.vue'
import EnumSelect from '@/components/EnumSelect.vue'
import FormulaColorMark from './components/FormulaColorMark.vue'
import { useFormulaColors } from './composables/useFormulaColors'
import type { ColorSample } from '@/api/engineering/colorSample'
import { formatNumber, formatPercent } from '@/utils/format'

type FormulaLineDraft = { key: number; materialId?: number; name: string; grams?: number }
type FormulaForm = {
  colorNo: string
  name: string
  status: number
  remark: string
  lines: FormulaLineDraft[]
}

const user = useUserStore()
const canEdit = computed(() => user.hasPermission('ink:edit'))
let lineKey = 0
const emptyLine = (): FormulaLineDraft => ({ key: ++lineKey, name: '', grams: undefined })
const empty = (): FormulaForm => ({
  colorNo: '',
  name: '',
  status: CommonStatusEnum.NORMAL.value,
  remark: '',
  lines: [emptyLine()],
})

const colorNoFilter = ref(''),
  keyword = ref(''),
  statusFilter = ref<number | undefined>()
const page = ref(1),
  total = ref(0),
  rows = ref<InkFormula[]>([]),
  loading = ref(false),
  error = ref('')
const visible = ref(false),
  readOnly = ref(false),
  editingId = ref<number>(),
  saving = ref(false)
const detailLoading = ref(false),
  formError = ref('')
const form = ref<FormulaForm>(empty())
const detailRecord = ref<InkFormula>()
const appliedColorNo = ref('')
const { hexOf, loadColors, remember } = useFormulaColors()
const totalGrams = computed(() =>
  Number(
    form.value.lines
      .reduce((sum, line) => {
        const grams = Number(line.grams)
        return sum + (Number.isFinite(grams) && grams > 0 ? grams : 0)
      }, 0)
      .toFixed(3)
  )
)
function weightText(value: unknown) {
  const grams = Number(value)
  return value == null || value === '' || !Number.isFinite(grams) ? '—' : formatNumber(grams)
}
function timeText(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 16) : '未记录时间'
}
function percentageValue(value: unknown) {
  const grams = Number(value)
  return Number.isFinite(grams) && grams > 0 && totalGrams.value > 0
    ? (grams / totalGrams.value) * 100
    : 0
}
function percentageText(value: unknown) {
  return percentageValue(value) > 0 ? formatPercent(percentageValue(value)) : '—'
}
function onColorPick(sample: ColorSample) {
  remember(sample.code, sample.hex)
}
function resetFilters() {
  colorNoFilter.value = ''
  keyword.value = ''
  statusFilter.value = undefined
  void load(1)
}
let generation = 0,
  detailGeneration = 0

async function load(value = 1) {
  const current = ++generation
  page.value = value
  loading.value = true
  error.value = ''
  const status = typeof statusFilter.value === 'number' ? statusFilter.value : undefined
  const appliedColor = colorNoFilter.value.trim()
  try {
    const response = await inkFormulaApi.list({
      colorNo: appliedColor || undefined,
      keyword: keyword.value.trim() || undefined,
      status,
      pageNum: value,
      pageSize: 20,
    })
    if (current !== generation) return
    if (!response.data) throw new Error('查询未返回配方清单')
    rows.value = response.data.records || []
    total.value = response.data.total || 0
    appliedColorNo.value = appliedColor
    void loadColors(rows.value.map((row) => row.colorNo))
  } catch (cause) {
    if (current === generation)
      error.value = cause instanceof Error ? cause.message : '加载失败，请重试'
  } finally {
    if (current === generation) loading.value = false
  }
}

function isEnabled(row: Pick<InkFormula, 'status'>) {
  return row.status === CommonStatusEnum.NORMAL.value
}
/** 下拉清空/切换事件统一处理，避免把空字符串当作状态值提交。 */
function setStatusFilter(value: unknown) {
  statusFilter.value = typeof value === 'number' ? value : undefined
}
function setFormStatus(value: unknown) {
  if (typeof value === 'number') form.value.status = value
}

async function open(row?: InkFormula, view = false) {
  const current = ++detailGeneration
  form.value = empty()
  formError.value = ''
  detailRecord.value = undefined
  readOnly.value = view
  visible.value = true
  editingId.value = row?.formulaId
  if (!row) {
    detailLoading.value = false
    return
  }
  detailLoading.value = true
  try {
    const response = await inkFormulaApi.detail(row.formulaId)
    if (current !== detailGeneration || !visible.value) return
    if (!response.data) throw new Error('配方不存在')
    const detail = response.data
    detailRecord.value = detail
    void loadColors([detail.colorNo])
    form.value = {
      colorNo: detail.colorNo || '',
      name: detail.name || '',
      status: detail.status,
      remark: detail.remark || '',
      lines: (detail.lines || []).length
        ? (detail.lines || []).map((line) => ({
            key: ++lineKey,
            materialId: line.materialId,
            name: line.materialName || '',
            grams: Number(line.grams) || undefined,
          }))
        : [emptyLine()],
    }
  } catch (cause) {
    if (current === detailGeneration)
      formError.value = cause instanceof Error ? cause.message : '读取失败，请关闭后重试'
  } finally {
    if (current === detailGeneration) detailLoading.value = false
  }
}

function addLine() {
  if (form.value.lines.length >= 100) return
  form.value.lines.push(emptyLine())
}
function removeLine(index: number) {
  if (form.value.lines.length <= 1) return
  form.value.lines.splice(index, 1)
}
function selectMaterial(row: FormulaLineDraft, material: InventoryMaterial) {
  row.materialId = material.materialId
  row.name = material.materialName || ''
}
function clearMaterial(row: FormulaLineDraft) {
  row.materialId = undefined
  row.name = ''
}

async function save() {
  if (readOnly.value || saving.value || detailLoading.value || !canEdit.value) return
  const value = form.value
  if (!value.colorNo.trim()) {
    ElMessage.warning('请选择色号')
    return
  }
  if (!value.lines.length) {
    ElMessage.warning('请至少添加一条原料')
    return
  }
  if (
    value.lines.some(
      (row) =>
        !(Number(row.materialId) > 0) || !String(row.name || '').trim() || !(Number(row.grams) > 0)
    )
  ) {
    ElMessage.warning('配方原料不能为空：请选择原料并填写克数（g）')
    return
  }
  const ids = value.lines.map((row) => Number(row.materialId))
  if (new Set(ids).size !== ids.length) {
    ElMessage.warning('同一配方原料不能重复')
    return
  }
  const payload: InkFormulaSave = {
    colorNo: value.colorNo.trim(),
    name: value.name.trim(),
    status: value.status,
    remark: value.remark.trim(),
    lines: value.lines.map((row) => ({
      materialId: Number(row.materialId),
      grams: Number(row.grams),
    })),
  }
  saving.value = true
  try {
    if (editingId.value) await inkFormulaApi.update(editingId.value, payload)
    else await inkFormulaApi.create(payload)
    ElMessage.success('配方已保存')
    visible.value = false
    await load(page.value)
  } catch {
    // 全局响应拦截器已提示；失败时保留弹窗，修正后可直接重试。
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row: InkFormula) {
  if (!canEdit.value) return
  const next = !isEnabled(row)
  try {
    await ElMessageBox.confirm(
      next
        ? '启用后调配页可按该色号带出此配方；同一色号多条启用时优先带出最近更新的配方。'
        : '停用后此配方不再自动带出；同色号的其他启用配方仍可使用，已有调配记录保留。',
      next ? '启用配方' : '停用配方',
      {
        confirmButtonText: next ? '确认启用' : '确认停用',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
  } catch {
    return
  }
  try {
    await inkFormulaApi.updateStatus(row.formulaId, next)
    ElMessage.success(next ? '配方已启用' : '配方已停用')
    await load(page.value)
  } catch {
    // 全局响应拦截器已提示。
  }
}

async function removeFormula(row: InkFormula) {
  if (!canEdit.value) return
  try {
    await ElMessageBox.confirm(
      `删除配方「${row.name || row.colorNo}」后不可恢复；如只想停止带出，请使用「停用」。`,
      '删除配方',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' }
    )
  } catch {
    return
  }
  try {
    await inkFormulaApi.remove(row.formulaId)
    ElMessage.success('配方已删除')
    await load(page.value)
  } catch {
    // 全局响应拦截器已提示。
  }
}

onMounted(() => {
  void load()
})
onBeforeUnmount(() => {
  generation++
  detailGeneration++
})
</script>

<style scoped>
.formula-page {
  padding: 24px;
}
.page-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 20px;
  margin-bottom: 22px;
}
.page-heading h2 {
  margin: 0 0 6px;
  color: var(--el-text-color-primary);
  font-size: 22px;
  font-weight: 600;
}
.page-heading p {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.heading-actions,
.filter-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}
.heading-actions .el-button + .el-button,
.filter-actions .el-button + .el-button {
  margin-left: 0;
}
.usage-guide {
  line-height: 1.7;
  color: var(--el-text-color-regular);
}
.usage-guide p {
  margin: 8px 0 0;
}
.formula-filter {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px 24px;
  margin-bottom: 16px;
  padding: 20px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: var(--el-bg-color);
}
.formula-filter :deep(.el-form-item) {
  margin: 0;
}
.formula-filter :deep(.el-input) {
  width: 210px;
}
.formula-filter .status-filter {
  width: 130px;
}
.selection-tip {
  display: flex;
  gap: 12px;
  align-items: baseline;
  flex-wrap: wrap;
  margin: 0 0 16px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}
.selection-tip strong {
  color: var(--el-text-color-regular);
}
.list-error,
.form-error {
  margin-bottom: 12px;
}
.list-card {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  overflow: hidden;
}
.list-heading {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 18px 20px;
}
.list-heading strong {
  font-size: 15px;
}
.list-heading > span {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.formula-table :deep(th.el-table__cell),
.ingredient-table :deep(th.el-table__cell),
.readonly-lines :deep(th.el-table__cell) {
  background: var(--el-fill-color-light);
  font-weight: 500;
  color: var(--el-text-color-secondary);
}
.formula-table :deep(td.el-table__cell) {
  padding: 16px 0;
}
.formula-table :deep(.cell) {
  white-space: nowrap;
  padding-left: 12px;
  padding-right: 12px;
}
.formula-name {
  max-width: 100%;
}
.formula-name :deep(span) {
  overflow: hidden;
  text-overflow: ellipsis;
}
.ingredient-count,
.weight-number {
  font-variant-numeric: tabular-nums;
}
.weight-number {
  color: var(--el-text-color-primary);
  font-size: 18px;
  font-weight: 600;
}
.weight-unit {
  margin-left: 5px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.cell-stack {
  display: flex;
  flex-direction: column;
  gap: 4px;
  line-height: 1.5;
  min-width: 0;
}
.cell-stack > * {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cell-stack small {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.row-more {
  margin-left: 12px;
  vertical-align: middle;
}
:global(.formula-actions-menu .danger-action) {
  color: var(--el-color-danger);
}
.list-footer {
  display: flex;
  justify-content: flex-end;
  padding: 16px 20px;
}
.formula-dialog-body {
  max-height: calc(88vh - 180px);
  overflow-y: auto;
  padding-right: 6px;
}
.form-section {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 18px;
  margin-bottom: 16px;
}
.form-section h4,
.detail-lines h4,
.detail-remark h4 {
  margin: 0 0 18px;
  color: var(--el-text-color-primary);
  font-size: 14px;
  font-weight: 600;
}
.section-step {
  color: var(--el-color-primary);
  font-size: 12px;
  margin-right: 8px;
}
.formula-form :deep(.el-form-item__label) {
  line-height: 1.5;
  height: auto;
  margin-bottom: 8px;
}
.formula-form :deep(.el-form-item) {
  margin-bottom: 16px;
}
.form-guidance {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.ingredients-section {
  border-color: var(--el-color-primary-light-7);
}
.section-heading {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
.section-heading h4 {
  margin-bottom: 0;
}
.field-tip {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.ingredient-table :deep(td.el-table__cell),
.readonly-lines :deep(td.el-table__cell) {
  padding: 12px 0;
}
.ratio-cell {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
  font-variant-numeric: tabular-nums;
}
.ratio-track {
  display: block;
  width: 80px;
  height: 4px;
  border-radius: 4px;
  background: var(--el-fill-color);
  overflow: hidden;
}
.ratio-track > span {
  display: block;
  height: 100%;
  background: var(--el-color-primary-light-3);
  border-radius: 4px;
}
.ingredient-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 14px;
}
.remark-section {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.remark-section summary {
  cursor: pointer;
  padding: 8px 0;
}
.remark-section .el-form-item {
  margin-top: 12px;
}
.dialog-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  border-top: 1px solid var(--el-border-color-lighter);
  padding-top: 16px;
}
.total-summary {
  display: flex;
  flex-direction: column;
  gap: 5px;
  text-align: left;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.total-summary strong {
  color: var(--el-color-primary);
  font-size: 22px;
  font-variant-numeric: tabular-nums;
  margin-left: 10px;
}
.total-summary strong small {
  font-size: 13px;
  font-weight: 400;
}
.total-summary > small {
  font-size: 12px;
}
.dialog-actions {
  display: flex;
  gap: 8px;
}
.dialog-actions .el-button + .el-button {
  margin-left: 0;
}
.formula-overview {
  display: flex;
  align-items: center;
  gap: 24px;
  flex-wrap: wrap;
  padding: 8px 0 20px;
}
.formula-identity {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.formula-identity h3 {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  overflow-wrap: anywhere;
}
.detail-meta {
  display: flex;
  gap: 12px 24px;
  flex-wrap: wrap;
  padding: 16px;
  margin-bottom: 24px;
  border-radius: 8px;
  background: var(--el-fill-color-extra-light);
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.detail-meta strong {
  color: var(--el-text-color-primary);
  margin-left: 8px;
}
.detail-remark {
  margin-top: 24px;
}
.detail-remark p {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.7;
}
@media (max-width: 600px) {
  .formula-page {
    padding: 14px;
  }
  .page-heading {
    align-items: flex-start;
    flex-direction: column;
    gap: 12px;
  }
  .heading-actions {
    width: 100%;
    justify-content: flex-end;
  }
  .formula-filter {
    padding: 14px;
  }
  .formula-filter :deep(.el-form-item) {
    width: 100%;
  }
  .formula-filter :deep(.el-form-item__content) {
    flex: 1;
    min-width: 0;
  }
  .formula-filter :deep(.el-input),
  .formula-filter .status-filter {
    width: 100%;
  }
  .form-section {
    padding: 14px;
  }
  .dialog-footer {
    align-items: stretch;
    flex-direction: column;
  }
  .dialog-actions {
    justify-content: flex-end;
  }
}
</style>
