<template>
  <div class="app-container">
    <el-alert
      title="标准配方按色号维护，配方只用于调配页带出原料行，不扣库存、不写油墨账本；扣料仍由调配保存触发（008 口径）。停用配方不会删除历史，调配页将不再自动带出。"
      type="info"
      :closable="false"
    />
    <el-form inline class="formula-filter" @submit.prevent="load(1)">
      <el-form-item label="色号">
        <el-input v-model="colorNoFilter" clearable placeholder="按色号筛选" @keyup.enter="load(1)" />
      </el-form-item>
      <el-form-item label="关键字">
        <el-input v-model="keyword" clearable placeholder="配方名称 / 色号" @keyup.enter="load(1)" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select :model-value="statusFilter" clearable placeholder="全部" style="width: 120px" @update:model-value="setStatusFilter">
          <el-option v-for="item in CommonStatusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-button :loading="loading" @click="load(1)">查询</el-button>
      <el-button v-if="canEdit" type="primary" @click="open()">新建配方</el-button>
    </el-form>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />

    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="colorNo" label="色号" min-width="130" />
      <el-table-column prop="name" label="配方名称" min-width="160" />
      <el-table-column prop="lineCount" label="原料数" width="90" />
      <el-table-column label="标准总重(g)" width="130">
        <template #default="{ row }">{{ Number(row.totalGrams || 0).toFixed(3) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag v-bind="CommonStatusEnum.getTagProps(row.status)">
            {{ CommonStatusEnum.getLabel(row.status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
      <el-table-column prop="updateTime" label="更新时间" width="170" />
      <el-table-column label="操作" min-width="230">
        <template #default="{ row }">
          <el-button link @click="open(row, true)">查看</el-button>
          <template v-if="canEdit">
            <el-button link @click="open(row)">编辑</el-button>
            <el-button link @click="toggleStatus(row)">{{ isEnabled(row) ? '停用' : '启用' }}</el-button>
            <el-button link type="danger" @click="removeFormula(row)">删除</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="page"
      :page-size="20"
      :total="total"
      layout="total, prev, pager, next"
      @current-change="load"
    />

    <el-dialog
      v-model="visible"
      :title="readOnly ? '配方详情' : editingId ? '编辑配方' : '新建配方'"
      width="min(900px, 96vw)"
      append-to-body
      :close-on-click-modal="false"
    >
      <div v-loading="detailLoading">
        <el-alert v-if="formError" :title="formError" type="error" :closable="false" />
        <el-form label-width="96px" :disabled="readOnly || saving || detailLoading">
          <el-form-item label="色号" required>
            <ColorCodePicker v-model="form.colorNo" :disabled="readOnly || saving || detailLoading" />
          </el-form-item>
          <el-form-item label="配方名称">
            <el-input v-model="form.name" maxlength="200" placeholder="留空时使用色号" />
          </el-form-item>
          <el-form-item label="状态">
            <el-select :model-value="form.status" style="width: 160px" @update:model-value="setFormStatus">
              <el-option v-for="item in CommonStatusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
            <span class="field-tip">停用后调配页不再按标准配方带出；可随时重新启用。</span>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" />
          </el-form-item>
          <el-form-item label="标准配方原料">
            <div class="formula-lines">
              <div class="field-tip">按标准批量填写每行克数（g）；带出到调配页时按计划调墨量 ÷ 标准总重等比换算。</div>
              <el-table :data="form.lines" border size="small">
                <el-table-column label="原料（搜索选择油墨物料）" min-width="300">
                  <template #default="{ row }">
                    <MaterialSelector
                      :material-id="row.materialId"
                      :material-name="row.name"
                      material-meta="INK"
                      :disabled="readOnly || saving || detailLoading"
                      placeholder="输入油墨名称/编码搜索"
                      @select="(material: InventoryMaterial) => selectMaterial(row, material)"
                      @clear="clearMaterial(row)"
                    />
                  </template>
                </el-table-column>
                <el-table-column label="克数(g)" width="170">
                  <template #default="{ row }">
                    <el-input-number
                      v-model="row.grams"
                      :disabled="readOnly || saving || detailLoading"
                      :min="0.001"
                      :precision="3"
                      :controls="false"
                      placeholder="必填"
                      style="width: 100%"
                    />
                  </template>
                </el-table-column>
                <el-table-column v-if="!readOnly" label="操作" width="80">
                  <template #default="{ $index }">
                    <el-button
                      link
                      :disabled="saving || detailLoading || form.lines.length <= 1"
                      @click="removeLine($index)"
                    >
                      删除
                    </el-button>
                  </template>
                </el-table-column>
              </el-table>
              <el-button v-if="!readOnly" class="add-line" :disabled="form.lines.length >= 100" @click="addLine">
                添加原料
              </el-button>
            </div>
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button :disabled="saving" @click="visible = false">关闭</el-button>
        <el-button v-if="!readOnly && canEdit" type="primary" :loading="saving" :disabled="detailLoading" @click="save">
          保存
        </el-button>
      </template>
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

type FormulaLineDraft = { key: number; materialId?: number; name: string; grams?: number }
type FormulaForm = { colorNo: string; name: string; status: number; remark: string; lines: FormulaLineDraft[] }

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

const colorNoFilter = ref(''), keyword = ref(''), statusFilter = ref<number | undefined>()
const page = ref(1), total = ref(0), rows = ref<InkFormula[]>([]), loading = ref(false), error = ref('')
const visible = ref(false), readOnly = ref(false), editingId = ref<number>(), saving = ref(false)
const detailLoading = ref(false), formError = ref('')
const form = ref<FormulaForm>(empty())
let generation = 0, detailGeneration = 0

async function load(value = 1) {
  const current = ++generation
  page.value = value
  loading.value = true
  error.value = ''
  const status = typeof statusFilter.value === 'number' ? statusFilter.value : undefined
  try {
    const response = await inkFormulaApi.list({
      colorNo: colorNoFilter.value.trim() || undefined,
      keyword: keyword.value.trim() || undefined,
      status,
      pageNum: value,
      pageSize: 20,
    })
    if (current !== generation) return
    if (!response.data) throw new Error('查询未返回配方清单')
    rows.value = response.data.records || []
    total.value = response.data.total || 0
  } catch (cause) {
    if (current === generation) error.value = cause instanceof Error ? cause.message : '加载失败，请重试'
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
    form.value = {
      colorNo: detail.colorNo || '',
      name: detail.name || '',
      status: detail.status,
      remark: detail.remark || '',
      lines: (detail.lines || []).length
        ? (detail.lines || []).map(line => ({
            key: ++lineKey,
            materialId: line.materialId,
            name: line.materialName || '',
            grams: Number(line.grams) || undefined,
          }))
        : [emptyLine()],
    }
  } catch (cause) {
    if (current === detailGeneration) formError.value = cause instanceof Error ? cause.message : '读取失败，请关闭后重试'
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
  if (saving.value || detailLoading.value || !canEdit.value) return
  const value = form.value
  if (!value.colorNo.trim()) {
    ElMessage.warning('请选择色号')
    return
  }
  if (!value.lines.length) {
    ElMessage.warning('请至少添加一条原料')
    return
  }
  if (value.lines.some(row => !(Number(row.materialId) > 0) || !String(row.name || '').trim() || !(Number(row.grams) > 0))) {
    ElMessage.warning('配方原料不能为空：请选择原料并填写克数（g）')
    return
  }
  const ids = value.lines.map(row => Number(row.materialId))
  if (new Set(ids).size !== ids.length) {
    ElMessage.warning('同一配方原料不能重复')
    return
  }
  const payload: InkFormulaSave = {
    colorNo: value.colorNo.trim(),
    name: value.name.trim(),
    status: value.status,
    remark: value.remark.trim(),
    lines: value.lines.map(row => ({ materialId: Number(row.materialId), grams: Number(row.grams) })),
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
        : '停用后调配页不再按标准配方带出该色号；仍可手工填写原料，配方历史保留。',
      next ? '启用配方' : '停用配方',
      { confirmButtonText: next ? '确认启用' : '确认停用', cancelButtonText: '取消', type: 'warning' }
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
.formula-filter { margin-top: 12px; }
.formula-lines { width: 100%; }
.field-tip { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; }
.add-line { margin-top: 10px; }
</style>
