<template>
  <div class="app-container">
    <el-alert title="一次调配一个油墨位置；新建即按配方总重入库。剩余量由油墨流水派生：工单领用、作废、盘点各自写流水并自动回写，不在此手工改数。溶剂说明不计入配方总重，需计量时录入原料行。" type="info" :closable="false" />
    <el-alert v-if="productFilter" type="info" :closable="false" class="product-filter-tip">
      当前仅显示产品{{ productFilterLabel }}的调配记录。
      <el-button link type="primary" @click="clearProductFilter">查看全部</el-button>
    </el-alert>
    <el-form inline @submit.prevent="load(1)">
      <el-form-item label="油墨位置/色号"><el-input v-model="keyword" clearable /></el-form-item>
      <el-form-item label="产品">
        <ProductSelector :model-value="productFilter ?? null" valueType="productId" status-scope="active" clearable allow-remote-with-options :options="productFilterOptions" placeholder="按产品筛选（等价机种）" style="width: 240px" @change="onProductFilterChange" />
      </el-form-item>
      <el-button :loading="loading" @click="load(1)">查询</el-button>
      <el-button v-if="canEdit" type="primary" @click="open()">新建调配</el-button>
      <el-button @click="colorReferenceVisible = true">色号查色</el-button>
    </el-form>
    <el-alert v-if="error" type="error" :title="error" :closable="false" />
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="batchNo" label="调配单号" width="140" />
      <el-table-column prop="tankNo" label="油墨位置" /><el-table-column prop="colorNo" label="色号" />
      <el-table-column prop="machineType" label="机种" />
      <el-table-column label="产品" min-width="140" show-overflow-tooltip><template #default="{ row }">{{ row.productName || '-' }}</template></el-table-column>
      <el-table-column label="来源" min-width="150"><template #default="{ row }"><el-tag v-if="row.sourceType" :type="InkSourceTypeEnum.getTagProps(row.sourceType).type">{{ InkSourceTypeEnum.getLabel(row.sourceType) }}</el-tag><span v-if="row.sourceNo"> {{ row.sourceNo }}</span><span v-else>-</span></template></el-table-column>
      <el-table-column prop="worker" label="调墨员" />
      <el-table-column prop="mixedDate" label="调墨日期" /><el-table-column prop="remainingGrams" label="剩余(g)" />
      <el-table-column label="状态"><template #default="{ row }"><el-tag :type="InkBatchStatusEnum.getTagProps(row.status).type">{{ InkBatchStatusEnum.getLabel(row.status) }}</el-tag></template></el-table-column>
      <el-table-column label="操作" min-width="230"><template #default="{ row }">
        <el-button link @click="open(row, true)">详情/履历</el-button>
        <el-button v-if="canEdit && row.status !== InkBatchStatusEnum.VOID.value" link @click="open(row)">编辑</el-button>
        <el-button v-if="canEdit" link @click="copy(row)">复制配方</el-button>
      </template></el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :page-size="20" :total="total" layout="total, prev, pager, next" @current-change="load" />

    <ColorReferenceDialog v-if="colorReferenceVisible" v-model="colorReferenceVisible" />

    <el-dialog v-model="visible" :title="readOnly ? '调配详情与履历' : editingId ? '编辑调配' : '新建调配'" width="min(960px, 96vw)" append-to-body :close-on-click-modal="false" @closed="detailGeneration++">
      <div v-loading="detailLoading" class="batch-dialog">
        <div v-if="!readOnly && !editingId" class="mix-entry">
          <el-button @click="demandPickerVisible = true">选需求</el-button>
          <span v-if="mixContext" class="mix-entry-text">参与 {{ mixDemandCount }} 行，建议 {{ mixSuggestedGrams.toFixed(3) }} g</span>
          <el-button v-if="mixContext" link @click="clearDemandPicker">清除</el-button>
          <span v-else class="mix-entry-text">未选需求时按普通新建保存</span>
        </div>
        <DemandLinePicker v-model="demandPickerVisible" :color-no="form.colorNo" @confirm="onDemandPicked" />
        <el-alert v-if="formError" type="error" :title="formError" :closable="false" />
        <el-alert
          v-if="mixContext"
          type="info"
          :closable="false"
          class="mix-tip"
          :title="`按需求合并调墨：参与 ${mixDemandCount} 行，建议 ${mixSuggestedGrams.toFixed(3)} g；实调总重可小于建议值，差额留待补调。`"
        />
        <el-form label-width="88px" :disabled="readOnly || saving || detailLoading" class="batch-form">
          <el-card shadow="never" class="section">
            <template #header>基本信息</template>
            <el-row :gutter="20">
              <el-col v-if="editingId" :span="12"><el-form-item label="调配单号"><el-input :model-value="currentBatchNo" disabled /></el-form-item></el-col>
              <el-col :span="12">
                <el-form-item label="油墨位置" required>
                  <InkLocationPicker v-model="form.tankNo" :disabled="!!editingId" />
                  <span v-if="editingId">换位请到油墨库存的「位置」页签移库。</span>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="色号" required>
                  <div class="sample-row">
                    <ColorCodePicker v-model="form.colorNo" :disabled="readOnly || saving || detailLoading" style="flex: 1" @pick="onColorPick" />
                    <el-button :disabled="readOnly || saving || detailLoading" @click="openStylePicker">从样式选</el-button>
                  </div>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="色样">
                  <div class="sample-row">
                    <el-input v-model="form.colorSample" maxlength="500" placeholder="屏幕色值；留空时按色号带出" />
                    <el-color-picker v-model="form.colorSample" />
                  </div>
                </el-form-item>
                <el-form-item label="色样说明">
                  <el-input v-model="form.colorSampleNote" maxlength="500" placeholder="如：客户样卡偏红，实物以签样为准" />
                </el-form-item>
              </el-col>
              <el-col :span="12"><el-form-item label="产品"><ProductSelector :model-value="form.productId ?? null" valueType="productId" status-scope="active" allow-remote-with-options :options="productOptions" :disabled="readOnly || saving || detailLoading" style="width: 100%" @update:model-value="(value: number | null) => (form.productId = value ?? null)" @change="onProductChange" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="机种"><el-input v-model="form.machineType" maxlength="100" :disabled="!!form.productId" :placeholder="form.productId ? '由所选产品带出（只读快照）' : '无产品时可手工填写或留空'" /></el-form-item></el-col>
              <el-col v-if="colorHint" :span="24"><el-alert :type="colorHint.type" :title="colorHint.text" :closable="false" show-icon /></el-col>
            </el-row>
          </el-card>

          <el-card shadow="never" class="section">
            <template #header>调配信息</template>
            <el-row :gutter="20">
              <el-col :span="12"><el-form-item label="调墨员" required><el-input v-model="form.worker" maxlength="100" disabled title="当前操作员，不可修改" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="调墨日期" required><el-date-picker v-model="form.mixedDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="剩余(g)"><el-input :model-value="displayRemainingText" disabled /><div class="field-tip">账本派生值：领用/作废/盘点后自动回写，不在此手工改数</div></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="状态"><el-select v-model="form.status" style="width: 100%"><el-option v-for="item in InkBatchStatusEnum.items" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="溶剂说明"><el-input v-model="form.solvent" maxlength="300" /></el-form-item></el-col>
            </el-row>
          </el-card>

          <el-card shadow="never" class="section">
            <template #header>调配来源</template>
            <el-row :gutter="20">
              <el-col :span="12"><el-form-item label="来源类型"><el-select v-model="form.sourceType" clearable placeholder="不指定（按手工处理）" style="width: 100%"><el-option v-for="item in InkSourceTypeEnum.items" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="来源单号" :required="needSourceNo"><el-input v-model="form.sourceNo" maxlength="64" :placeholder="sourceNoPlaceholder" /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="印刷步骤"><el-input v-model="form.sourceProcess" maxlength="200" placeholder="如：丝印-正面" /></el-form-item></el-col>
            </el-row>
          </el-card>

          <el-card shadow="never" class="section">
            <template #header>原料明细</template>
            <el-table :data="form.materials" border size="small">
              <el-table-column label="原料（可搜索物料或直接输入名称）" min-width="300"><template #default="{ row }">
                <el-autocomplete v-model="row.name" :fetch-suggestions="fetchMaterials" :disabled="readOnly || saving || detailLoading"
                  placeholder="输入物料名称/编码搜索，或手工输入" clearable style="width: 100%"
                  @select="(item: any) => selectMaterial(row, item)" @input="row.materialId = undefined" />
              </template></el-table-column>
              <el-table-column label="重量(g)" width="170"><template #default="{ row }"><el-input-number v-model="row.weight" :disabled="readOnly || saving || detailLoading" :min="0.001" :precision="3" style="width: 100%" @change="row.percentage = undefined" /></template></el-table-column>
              <el-table-column label="百分比" width="130"><template #default="{ row }">{{ row.percentage === undefined ? '保存后计算' : row.percentage + '%' }}</template></el-table-column>
              <el-table-column v-if="!readOnly" label="操作" width="80"><template #default="{ $index }"><el-button link :disabled="saving || detailLoading || form.materials.length <= 1" @click="form.materials.splice($index, 1)">删除</el-button></template></el-table-column>
            </el-table>
            <el-button v-if="!readOnly" class="add-row" :disabled="form.materials.length >= 100" @click="form.materials.push({ name: '', weight: 1 })">添加原料</el-button>
          </el-card>

          <el-form-item v-if="editingId" label="修改原因" required><el-input v-model="form.reason" maxlength="300" /></el-form-item>
        </el-form>
        <el-collapse v-if="history.length"><el-collapse-item title="修改履历（包含当时配方与剩余量）">
          <div v-for="(entry, index) in history" :key="index"><strong>{{ entry.at }} · {{ entry.by }} · {{ entry.reason }}</strong><pre>{{ JSON.stringify(entry, null, 2) }}</pre></div>
        </el-collapse-item></el-collapse>
      </div>
      <template #footer><el-button :disabled="saving" @click="visible = false">关闭</el-button><el-button v-if="!readOnly" type="primary" :disabled="detailLoading || productLoading || !!formError" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>

    <el-dialog v-model="stylePickerVisible" title="从样式选择色号" width="720px" append-to-body>
      <el-form inline @submit.prevent="searchStyles">
        <el-form-item label="样式"><el-input v-model="styleKeyword" clearable placeholder="样式号/名称/色号" @keyup.enter="searchStyles" /></el-form-item>
        <el-button :loading="styleLoading" @click="searchStyles">查询</el-button>
      </el-form>
      <el-table :data="styleOptions" v-loading="styleLoading" border size="small" height="360">
        <el-table-column prop="styleNo" label="样式号" width="160" />
        <el-table-column prop="name" label="名称" min-width="160" />
        <el-table-column prop="colorNo" label="色号" width="120" />
        <el-table-column label="操作" width="90"><template #default="{ row }"><el-button link :disabled="!row.colorNo" @click="pickStyle(row)">选择</el-button></template></el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>
<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { AutocompleteFetchSuggestions } from 'element-plus'
import { inkBatchApi, type InkBatch, type InkBatchSave, type InkMaterial } from '@/api/engineering/inkBatch'
import { inkDemandApi, type DemandLineSelection } from '@/api/engineering/inkDemand'
import type { ProductItem } from '@/types/product'
import { productApi } from '@/api/product'
import { materialApi } from '@/api/inventory/material'
import { filmModelApi } from '@/api/product/film'
import { InkBatchStatusEnum, InkSourceTypeEnum } from '@/enums/product/inkBatch'
import ProductSelector from '@/components/Selector/ProductSelector.vue'
import InkLocationPicker from '@/views/ink/stock/components/InkLocationPicker.vue'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import DemandLinePicker from '@/components/printing/DemandLinePicker.vue'
import { colorSampleApi } from '@/api/engineering/colorSample'
import { useUserStore } from '@/store/modules/user'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
const ColorReferenceDialog = defineAsyncComponent(() => import('@/components/printing/ColorReferenceDialog.vue'))
const colorReferenceVisible = ref(false)
const user = useUserStore(), canEdit = computed(() => user.hasPermission('ink:edit'))
function todayText() {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
}
/** 调墨员固定为当前登录人，弹窗里不可改（任务 dev-20261209-038）。 */
function currentOperator() {
  return user.nickName || user.userName || ''
}
/** 编辑表单保留服务端百分比显示；API提交时仅提取原料写入字段。 */
type InkBatchForm = Omit<InkBatchSave, 'materials'> & { materials: InkMaterial[] }
const empty = (): InkBatchForm => ({ tankNo: '', colorNo: '', colorSample: '', colorSampleNote: '', machineType: '', productId: null, sourceType: undefined, sourceId: undefined, sourceNo: '', sourceProcess: '', solvent: '', worker: currentOperator(), mixedDate: todayText(), remainingGrams: 0, status: InkBatchStatusEnum.AVAILABLE.value, materials: [{ name: '', weight: 1 }] })
const form = ref(empty()), rows = ref<InkBatch[]>([]), history = ref<NonNullable<InkBatch['history']>>([])
const productOptions = ref<ProductItem[]>([]), productLoading = ref(false)
const route = useRoute()
const router = useRouter()
const keyword = ref(String(route.query.colorNo || '')), page = ref(1), total = ref(0), loading = ref(false), error = ref('')
const productFilter = ref<number | undefined>(queryProductId())
const productFilterName = ref(queryProductName())
const productFilterOptions = ref<ProductItem[]>([])
function queryProductId() {
  const value = Number(route.query.productId)
  return Number.isFinite(value) && value > 0 ? value : undefined
}
function queryProductName() {
  const value = route.query.productName
  return String(Array.isArray(value) ? value[0] || '' : value || '')
}
const productFilterLabel = computed(() =>
  productFilterName.value ? `「${productFilterName.value}」` : ` ID ${productFilter.value}`
)
const visible = ref(false), editingId = ref<number>(), readOnly = ref(false), saving = ref(false), detailLoading = ref(false), formError = ref(''), currentBatchNo = ref('')
const demandPickerVisible = ref(false)
const mixColorNo = ref('')
/** 009：从「油墨需求-合并调墨」带入的分配计划；创建成功后生成需求行 PLANNED 分配。 */
const mixContext = ref<{ requestId: string; lineIds: number[] }>()
const mixSuggestedGrams = ref(0)
const mixDemandCount = ref(0)
/** 选需求回填：色号 + 参与行 + 建议克数；保存沿用 mixCreate，不另造提交逻辑。 */
function onDemandPicked(selection: DemandLineSelection) {
  if (!selection.lineIds.length) return
  form.value.colorNo = selection.colorNo
  mixColorNo.value = String(selection.colorNo || '').trim().toUpperCase()
  mixContext.value = { requestId: crypto.randomUUID(), lineIds: [...selection.lineIds] }
  mixSuggestedGrams.value = Number(selection.suggestedGrams) || 0
  mixDemandCount.value = selection.lineIds.length
  formError.value = ''
  void checkColor(selection.colorNo)
  void applyColorNo(selection.colorNo)
}
function clearDemandPicker() {
  demandPickerVisible.value = false
  mixContext.value = undefined
  mixSuggestedGrams.value = 0
  mixDemandCount.value = 0
  mixColorNo.value = ''
}
/** 手动改色号后所选需求失效：清掉计划，避免把调配单记到另一色号的需求行上。 */
watch(
  () => form.value.colorNo,
  (value) => {
    if (!mixContext.value) return
    if (String(value || '').trim().toUpperCase() === mixColorNo.value) return
    clearDemandPicker()
    ElMessage.warning('色号已变更，已清除所选需求；保存将按普通新建处理')
  }
)
const needSourceNo = computed(() => !!form.value.sourceType && form.value.sourceType !== InkSourceTypeEnum.MANUAL.value)
/** 剩余量是账本派生值：新建时展示配方总重，编辑时展示当前派生结存，均不可手改。 */
const displayRemainingText = computed(() => {
  const value = editingId.value
    ? Number(form.value.remainingGrams || 0)
    : form.value.materials.reduce((sum, item) => sum + Number(item.weight || 0), 0)
  return `${value.toFixed(3)} g`
})
const sourceNoPlaceholder = computed(() => (form.value.sourceType === InkSourceTypeEnum.PRODUCTION_ORDER.value ? '生产工单号' : form.value.sourceType === InkSourceTypeEnum.WORK_SPEC.value ? '作业规范版本号' : '可选，无来源时留空'))
function onProductChange(_value: unknown, product: ProductItem | null) {
  productGeneration++
  productLoading.value = false
  productOptions.value = product ? [product] : []
  form.value.machineType = product?.machineModel || ''
}
async function loadLinkedProduct(productId: number) {
  const target = form.value, current = ++productGeneration
  productLoading.value = true
  try {
    const response = await productApi.info(productId)
    if (current !== productGeneration || !visible.value || form.value !== target) return
    const product = response.data as ProductItem | null
    if (!product || product.productId !== productId) throw new Error('产品不存在')
    target.productId = product.productId
    target.machineType = product.machineModel || ''
    productOptions.value = [product]
  } catch {
    if (current === productGeneration && visible.value && form.value === target) {
      target.productId = null
      target.machineType = ''
      productOptions.value = []
      ElMessage.warning('产品信息加载失败，请重新选择产品')
    }
  } finally {
    if (current === productGeneration) productLoading.value = false
  }
}
const colorHint = ref<{ type: 'success' | 'warning'; text: string } | null>(null)
const stylePickerVisible = ref(false), styleKeyword = ref(''), styleLoading = ref(false), styleOptions = ref<any[]>([])
let generation = 0, detailGeneration = 0, materialGeneration = 0, colorGeneration = 0, productGeneration = 0
async function load(value = 1) {
  const current = ++generation; page.value = value; loading.value = true; error.value = ''
  try { const response = await inkBatchApi.list({ keyword: keyword.value, productId: productFilter.value, pageNum: value, pageSize: 20 }); if (current === generation) { if (!response.data) throw new Error('查询未返回调配清单'); rows.value = response.data.records; total.value = response.data.total } }
  catch (cause) { if (current === generation) error.value = cause instanceof Error ? cause.message : '加载失败，请重试' }
  finally { if (current === generation) loading.value = false }
}
let productFilterGeneration = 0
/** 名称只用于选择器回显；列表筛选本身按 productId（与机种等价）。 */
async function loadProductFilterOption(productId: number) {
  if (productFilterOptions.value.some(item => item.productId === productId)) return
  const current = ++productFilterGeneration
  try {
    const response = await productApi.info(productId)
    if (current !== productFilterGeneration || productFilter.value !== productId) return
    const product = response.data as ProductItem | null
    if (product?.productId === productId) productFilterOptions.value = [product]
  } catch { /* 名称回显失败不影响按 productId 筛选 */ }
}
function applyProductFilter(productId: number | undefined, name = '') {
  productFilter.value = productId
  productFilterName.value = productId ? name : ''
  if (productId) void loadProductFilterOption(productId)
}
function syncProductFilterQuery() {
  const query: LocationQueryRaw = { ...route.query }
  if (productFilter.value) {
    query.productId = productFilter.value
    if (productFilterName.value) query.productName = productFilterName.value
    else delete query.productName
  } else {
    delete query.productId
    delete query.productName
  }
  void router.replace({ query })
}
function onProductFilterChange(_value: unknown, product: ProductItem | null) {
  const id = Number(product?.productId)
  applyProductFilter(Number.isInteger(id) && id > 0 ? id : undefined, product?.productName || '')
  syncProductFilterQuery()
  void load(1)
}
function clearProductFilter() {
  applyProductFilter(undefined)
  syncProductFilterQuery()
  void load(1)
}
watch(
  () => route.query.productId,
  (value) => {
    const id = Number(value)
    const next = Number.isFinite(id) && id > 0 ? id : undefined
    if (next === productFilter.value) return
    applyProductFilter(next, next ? queryProductName() : '')
    void load(1)
  }
)
async function open(row?: InkBatch, view = false, copying = false) {
  const current = ++detailGeneration; form.value = empty(); history.value = []; formError.value = ''; detailLoading.value = false; colorHint.value = null; currentBatchNo.value = ''
  productGeneration++; productLoading.value = false; productOptions.value = []
  demandPickerVisible.value = false; mixColorNo.value = ''
  mixContext.value = undefined; mixSuggestedGrams.value = 0; mixDemandCount.value = 0
  editingId.value = copying ? undefined : row?.batchId; readOnly.value = view; visible.value = true
  if (!row) return
  detailLoading.value = true
  try {
    const response = await inkBatchApi.detail(row.batchId)
    if (current !== detailGeneration || !visible.value) return
    if (!response.data) throw new Error('调配记录不存在')
    const { batchId, revision, history: audit, ...content } = response.data
    currentBatchNo.value = response.data.batchNo || ''
    delete content.location
    delete content.batchNo
    form.value = { ...content, expectedRevision: revision, reason: '' }; history.value = audit || []
    if (copying) { form.value.tankNo = ''; currentBatchNo.value = ''; form.value.mixedDate = todayText(); form.value.worker = currentOperator(); form.value.expectedRevision = undefined; form.value.status = InkBatchStatusEnum.AVAILABLE.value; form.value.remainingGrams = 0; history.value = [] }
    void checkColor(form.value.colorNo)
  } catch (cause) { if (current === detailGeneration) formError.value = cause instanceof Error ? cause.message : '读取失败，请关闭后重试' }
  finally { if (current === detailGeneration) detailLoading.value = false }
}
function copy(row: InkBatch) { void open(row, false, true) }
const fetchMaterials: AutocompleteFetchSuggestions = (query, done) => { void searchMaterials(query, done) }
async function searchMaterials(query: string, done: (items: any[]) => void) {
  const current = ++materialGeneration
  try {
    const response = await materialApi.search({ keyword: query, materialMeta: 'INK', pageNum: 1, pageSize: 20 })
    if (current !== materialGeneration) return
    done((response.data?.records || []).map((item: any) => ({ ...item, value: `${item.materialName}（${item.materialCode}）` })))
  } catch { if (current === materialGeneration) done([]) }
}
function selectMaterial(row: InkMaterial, material: any) { row.materialId = material.materialId; row.name = material.materialName }
function openStylePicker() { stylePickerVisible.value = true; styleKeyword.value = form.value.colorNo || ''; void searchStyles() }
async function searchStyles() {
  styleLoading.value = true
  try { const response: any = await filmModelApi.styles({ keyword: styleKeyword.value, pageNum: 1, pageSize: 50 }); styleOptions.value = response?.data?.records || [] }
  catch { styleOptions.value = [] }
  finally { styleLoading.value = false }
}
function pickStyle(row: any) {
  form.value.colorNo = row.colorNo
  stylePickerVisible.value = false
  void checkColor(row.colorNo)
  void applyColorNo(row.colorNo)
  const productId = Number(row.productId)
  if (Number.isInteger(productId) && productId > 0) void loadLinkedProduct(productId)
  ElMessage.success(`已带入色号 ${row.colorNo}`)
}

/** 三个取色入口共用：仅补合法色值，替换文字时保留到说明，不覆盖人工色值。 */
function isHexColor(value: unknown): value is string { return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value) }
function onColorPick(sample: { code?: string; hex?: string | null }) { void applyColorNo(sample.code ?? form.value.colorNo, sample.hex) }

async function applyColorNo(colorNo?: string, pickedHex?: string | null) {
  const current = ++colorGeneration, target = form.value, detail = detailGeneration
  const value = (colorNo || '').trim(), original = target.colorSample
  if (!value || !visible.value || readOnly.value || isHexColor(original)) return
  const apply = (hex: unknown) => {
    if (!isHexColor(hex) || current !== colorGeneration || detail !== detailGeneration || form.value !== target
      || !visible.value || readOnly.value || target.colorNo.trim() !== value || target.colorSample !== original) return
    if (original) target.colorSampleNote = target.colorSampleNote ? `${target.colorSampleNote}\n${original}` : original
    target.colorSample = hex
  }
  if (isHexColor(pickedHex)) { apply(pickedHex); return }
  try {
    const response = await colorSampleApi.list({ keyword: value, limit: 20 })
    apply((response.data || []).find(item => item.code === value)?.hex)
  } catch { /* 色卡不可用时保持原值，不影响保存。 */ }
}
async function checkColor(colorNo?: string) {
  const value = (colorNo || '').trim()
  if (!value) { colorHint.value = null; return }
  try {
    const response = await inkBatchApi.list({ keyword: value, pageNum: 1, pageSize: 50 })
    const available = (response.data?.records || []).filter((item: InkBatch) => item.colorNo === value && item.status === InkBatchStatusEnum.AVAILABLE.value && Number(item.remainingGrams) > 0)
    colorHint.value = available.length
      ? { type: 'success', text: `该色号已有 ${available.length} 个可用油墨位置：${available.map((item: InkBatch) => item.tankNo).join('、')}` }
      : { type: 'warning', text: '该色号暂无可用油墨，不影响本单保存与生产规范展示' }
  } catch { colorHint.value = null }
}
async function save() {
  if (saving.value || detailLoading.value) return
  if (!form.value.tankNo.trim() || !form.value.colorNo.trim() || !form.value.worker.trim() || !form.value.mixedDate) { ElMessage.warning('请填写油墨位置、色号、调墨员和日期'); return }
  if (needSourceNo.value && !String(form.value.sourceNo || '').trim()) { ElMessage.warning('生产工单/作业规范来源必须填写来源单号'); return }
  saving.value = true
  try {
    if (editingId.value) {
      await inkBatchApi.update(editingId.value, form.value)
      ElMessage.success('调配记录已保存')
    } else if (mixContext.value) {
      // 009：合并调墨与调配单入库同一事务；成功后逐行生成需求分配。
      const mixed = await inkDemandApi.mixCreate(form.value, mixContext.value)
      ElMessage.success(
        mixed.data?.replayed
          ? `合并请求已处理，沿用调配单 ${mixed.data?.batchNo || mixed.data?.batchId}`
          : `调配已入库，${mixContext.value.lineIds.length} 条需求行已生成分配计划`
      )
    } else {
      await inkBatchApi.create(form.value)
      ElMessage.success('调配记录已保存')
    }
    mixContext.value = undefined
    visible.value = false
    await load(page.value)
  } catch {
    // 全局响应拦截器已提示一次，页面不再重复弹错；两处合并入口表现一致。
  } finally { saving.value = false }
}
onMounted(() => {
  void load()
  if (productFilter.value) void loadProductFilterOption(productFilter.value)
  applyQueryPrefill()
})

/** 116A：三个发起入口用 query 预填；create=1 时直接打开新建弹窗。 */
function applyQueryPrefill() {
  const q = route.query
  if (!q || q.create !== '1') return
  productGeneration++; productLoading.value = false; productOptions.value = []
  form.value = empty()
  form.value.colorNo = String(q.colorNo || '')
  const productId = Number(q.productId)
  if (Number.isInteger(productId) && productId > 0) {
    form.value.productId = productId
    void loadLinkedProduct(productId)
  }
  const sourceType = String(q.sourceType || '')
  if (Object.values(InkSourceTypeEnum.items).some((item) => item.value === sourceType)) form.value.sourceType = sourceType
  form.value.sourceId = q.sourceId ? Number(q.sourceId) : undefined
  form.value.sourceNo = String(q.sourceNo || '')
  form.value.sourceProcess = String(q.sourceProcess || '')
  // 009：需求页合并调墨入口带入的分配计划；没有该参数时保持普通新建。
  const mixRequestId = String(q.mixRequestId || '')
  const mixLineIds = String(q.demandLineIds || '')
    .split(',')
    .map((value) => Number(value))
    .filter((value) => Number.isInteger(value) && value > 0)
  mixContext.value =
    mixRequestId && mixLineIds.length ? { requestId: mixRequestId, lineIds: mixLineIds } : undefined
  mixDemandCount.value = mixContext.value ? mixLineIds.length : 0
  mixSuggestedGrams.value = Number(q.suggestedGrams) || 0
  mixColorNo.value = mixContext.value ? String(q.colorNo || '').trim().toUpperCase() : ''
  editingId.value = undefined
  readOnly.value = false
  history.value = []
  formError.value = ''
  visible.value = true
  void checkColor(form.value.colorNo)
  void applyColorNo(form.value.colorNo)
}
onBeforeUnmount(() => { generation++; detailGeneration++; materialGeneration++; colorGeneration++; productGeneration++; productFilterGeneration++ })
</script>
<style scoped>
.product-filter-tip { margin: 8px 0; }
.batch-form { margin-top: 4px; }
.section { margin-bottom: 12px; }
.section :deep(.el-card__header) { padding: 8px 14px; font-weight: 600; }
.section :deep(.el-card__body) { padding: 14px 14px 0; }
.sample-row { display: flex; gap: 8px; align-items: center; width: 100%; }
.sample-row .el-input { flex: 1; }
.add-row { margin: 10px 0 14px; }
.el-form { margin-top: 16px; } pre { white-space: pre-wrap; overflow-wrap: anywhere; } small { color: var(--el-text-color-secondary); }
.field-tip { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; }
.mix-tip { margin-bottom: 8px; }
.mix-entry { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; }
.mix-entry-text { color: var(--el-text-color-secondary); font-size: 13px; }
</style>
