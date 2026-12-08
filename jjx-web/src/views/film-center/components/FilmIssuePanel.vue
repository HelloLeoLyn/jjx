<template>
  <div class="film-issue-panel">
    <el-radio-group v-model="sourceMode">
      <el-radio-button v-for="item in sourceEnum.items" :key="item.value" :value="item.value">{{ item.label }}</el-radio-button>
    </el-radio-group>
    <template v-if="sourceMode === sourceEnum.STYLE_ROWS.value">
      <el-form inline class="source-form">
        <el-form-item label="产品">
          <el-select v-model="selectedProductId" style="width: 280px" @change="clearSelection">
            <el-option v-for="product in products" :key="product.id" :label="`${product.code} ${product.name}`" :value="product.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="来源版本">
          <el-radio-group v-model="versionMode">
            <el-radio value="ROW">按行生效版本</el-radio><el-radio value="V1">统一V1</el-radio><el-radio value="V2">统一V2</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <el-table :data="styles" border row-key="id">
        <el-table-column label="选择" width="64"><template #default="{ row }"><el-checkbox :model-value="selectedIds.includes(row.id)" :disabled="row.status === styleEnum.DISABLED.value" @change="toggleStyle(row.id)" /></template></el-table-column>
        <el-table-column prop="styleNo" label="色版号" width="150" /><el-table-column prop="name" label="名称" min-width="120" />
        <el-table-column prop="colorNo" label="色号" width="100" />
        <el-table-column label="出片版本" width="110"><template #default="{ row }">V{{ versionMode === 'ROW' ? row.effectiveVersion : Number(versionMode.slice(1)) }}</template></el-table-column>
        <el-table-column label="状态" width="110"><template #default="{ row }">{{ styleEnum.getLabel(row.status) }}</template></el-table-column>
      </el-table>
    </template>
    <template v-else>
      <el-form inline class="source-form">
        <el-form-item label="已有拼版">
          <el-select v-model="impositionId" clearable placeholder="选择已保存的拼版" style="width: 360px">
            <el-option v-for="item in impositions" :key="item.id" :value="item.id" :label="`${item.no} ${item.name}`" />
          </el-select>
        </el-form-item>
      </el-form>
      <p v-if="selectedImposition">覆盖产品：{{ coveredProductLabel(selectedImposition.covers) }}；拼版记录 {{ selectedImposition.covers.length }} 行来源版本与位置。</p>
      <el-collapse>
        <el-collapse-item title="新建拼版（跨产品选色版与版面位置）" name="create">
          <el-input v-model="layoutName" placeholder="拼版名称" maxlength="100" class="layout-name" />
          <el-table :data="allStyles" row-key="id" border @selection-change="onLayoutSelection">
            <el-table-column type="selection" width="64" :selectable="canSelect" />
            <el-table-column label="产品" min-width="120"><template #default="{ row }">{{ productById(row.productId)?.name }}</template></el-table-column>
            <el-table-column prop="styleNo" label="色版号" width="150" /><el-table-column prop="name" label="名称" min-width="120" />
            <el-table-column label="生效版本" width="100"><template #default="{ row }">V{{ row.effectiveVersion }}</template></el-table-column>
          </el-table>
          <el-table :data="layoutRows" row-key="styleId" border class="layout-table">
            <el-table-column label="色版" min-width="160"><template #default="{ row }">{{ styleLabel(row.styleId) }}</template></el-table-column>
            <el-table-column label="来源版本" width="140"><template #default="{ row }"><el-input-number v-model="row.versionNo" :min="1" controls-position="right" style="width: 100%" /></template></el-table-column>
            <el-table-column v-for="field in positionFields" :key="field.key" :label="field.label" width="150"><template #default="{ row }"><el-input-number v-model="row[field.key]" :min="0" :max="field.max" controls-position="right" style="width: 100%" /></template></el-table-column>
          </el-table>
          <el-button class="save-layout" :disabled="!layoutRows.length" @click="saveImposition">保存拼版作为来源</el-button>
        </el-collapse-item>
      </el-collapse>
      <el-table v-if="selectedImposition" :data="selectedImposition.covers" border class="layout-table">
        <el-table-column label="已保存色版" min-width="160"><template #default="{ row }">{{ styleLabel(row.styleId) }}</template></el-table-column>
        <el-table-column label="来源版本" width="100"><template #default="{ row }">V{{ row.versionNo }}</template></el-table-column>
        <el-table-column prop="x" label="X（mm）" /><el-table-column prop="y" label="Y（mm）" /><el-table-column prop="rotation" label="旋转角度" />
      </el-table>
    </template>
    <p class="hint">原型：仅写本地 mock。拼版与底片保存来源版本快照，后续改色不改写已出底片。</p>
    <el-button type="primary" :disabled="sourceMode === sourceEnum.STYLE_ROWS.value ? !selectedIds.length : !impositionId" @click="generate">生成底片</el-button>
  </div>
</template>
<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { FilmCenterCopySourceEnum as sourceEnum, FilmCenterStyleStateEnum as styleEnum } from '../enums'
import { coveredProductLabel, createFilmImposition, filmCenterStore, issueFilmCopies, issueFromImposition, productById, productStyles, styleLabel } from '../mock'
import type { FilmCopy, FilmLayoutRow, FilmStyle, IssueVersionMode } from '../mock'
const emit = defineEmits<{ created: [copy: FilmCopy] }>()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || products.value[0]?.id || '')
const styles = computed(() => productStyles(selectedProductId.value))
const sourceMode = ref<string>(sourceEnum.STYLE_ROWS.value)
const selectedIds = ref<string[]>(styles.value.some((row) => row.id === filmCenterStore.ui.pendingIssueStyleId) ? [filmCenterStore.ui.pendingIssueStyleId] : [])
filmCenterStore.ui.pendingIssueStyleId = ''
const versionMode = ref<IssueVersionMode>('ROW')
const allStyles = computed(() => filmCenterStore.styles)
const layoutName = ref('')
const layoutRows = ref<FilmLayoutRow[]>([])
const impositions = computed(() => filmCenterStore.impositions)
const impositionId = ref('')
const selectedImposition = computed(() => impositions.value.find((row) => row.id === impositionId.value))
const positionFields = [{ key: 'x', label: 'X（mm）', max: 100000 }, { key: 'y', label: 'Y（mm）', max: 100000 }, { key: 'rotation', label: '旋转角度', max: 359 }] as const
function canSelect(row: FilmStyle) { return row.status !== styleEnum.DISABLED.value }
function clearSelection() { selectedIds.value = [] }
function toggleStyle(id: string) { selectedIds.value = selectedIds.value.includes(id) ? selectedIds.value.filter((value) => value !== id) : [...selectedIds.value, id] }
function onLayoutSelection(rows: FilmStyle[]) {
  layoutRows.value = rows.map((row) => layoutRows.value.find((item) => item.styleId === row.id) || { styleId: row.id, versionNo: row.effectiveVersion, x: 0, y: 0, rotation: 0 })
}
function saveImposition() {
  try { impositionId.value = createFilmImposition(layoutName.value, layoutRows.value).id; ElMessage.success('拼版已保存，可按该拼版出片') }
  catch (error: any) { ElMessage.warning(error.message) }
}
function generate() {
  try {
    const copy = sourceMode.value === sourceEnum.STYLE_ROWS.value
      ? issueFilmCopies({ productId: selectedProductId.value, styleIds: selectedIds.value, versionMode: versionMode.value })
      : issueFromImposition(impositionId.value)
    ElMessage.success(`已生成底片 ${copy.no}`)
    emit('created', copy)
  } catch (error: any) { ElMessage.warning(error.message) }
}
</script>
<style scoped>
.source-form { margin-top: 20px; }
.layout-name { max-width: 400px; margin-bottom: 12px; }
.layout-table, .save-layout { margin-top: 12px; }
.hint { color: var(--el-text-color-secondary); line-height: 24px; }
</style>
