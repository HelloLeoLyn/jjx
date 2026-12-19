<template>
  <div class="material-list">
    <div v-if="isInk" class="page-title">油墨原料档案</div>
    <!-- <el-button v-if="!isInk" class="semi-filter" @click="showSemiMaterials">半成品档案</el-button>
    <el-button v-if="!isInk" class="semi-filter" @click="showIncompleteSemis"
      >待完善半成品</el-button
    > -->
    <!-- 搜索栏 -->
    <SearchForm
      v-model="queryParams"
      :fields="visibleSearchFields"
      @search="handleQuery"
      @reset="handleReset"
    >
      <template #subCategoryId>
        <el-select
          v-model="subCategoryIdModel"
          placeholder="选择子类"
          clearable
          filterable
          style="width: 190px"
          @change="onSubCategoryChange"
        >
          <el-option
            v-for="item in subCategoryOptions"
            :key="item.categoryId"
            :label="item.categoryName"
            :value="item.categoryId"
          />
        </el-select>
      </template>
      <template #supplierId>
        <SupplierSelector
          v-model="supplierIdModel"
          :remote="true"
          style="width: 190px"
          @update:model-value="handleQuery"
        />
      </template>
      <template #tagIds>
        <TagQuerySelect
          v-model="tagIdsModel"
          v-model:match-mode="tagMatchModeModel"
          biz-type="inventory_material"
          block
        />
      </template>
    </SearchForm>

    <!-- 操作栏 -->
    <Toolbar
      :buttons="toolbarButtons"
      :selected-count="ids.length"
      :show-batch-bar="true"
      @click="handleToolbarClick"
      @refresh="getList"
    >
      <template #batch-actions>
        <el-button
          v-if="!isInk && !semiView"
          type="danger"
          size="small"
          v-hasPermi="['inventory:material:delete']"
          @click="() => handleDelete(null)"
        >
          批量删除
        </el-button>
      </template>
    </Toolbar>

    <!-- 表格 -->
    <el-card class="table-card">
      <el-table
        v-loading="loading"
        :data="materialList"
        @selection-change="handleSelectionChange"
        border
      >
        <el-table-column type="selection" width="55" align="center" />
        <el-table-column label="物料编码" prop="materialCode" width="150">
          <template #default="{ row }">
            <el-link type="primary" @click="handleView(row)">{{ row.materialCode }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="当前名称" prop="materialName" width="220" show-overflow-tooltip />
        <el-table-column
          v-if="!semiView"
          label="供应商品名"
          prop="supplierMaterialName"
          width="200"
          show-overflow-tooltip
        />
        <el-table-column label="品类" prop="categoryId" width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ categoryNameOf(row) }}</template>
        </el-table-column>
        <el-table-column label="默认仓库" width="170" show-overflow-tooltip>
          <template #default="{ row }">{{ defaultWarehouseText(row) }}</template>
        </el-table-column>
        <el-table-column v-if="!semiView" label="材质" width="110"
          ><template #default="{ row }">{{
            dictionaryText('material_meta', row.materialMeta)
          }}</template></el-table-column
        >
        <el-table-column v-if="!semiView" label="形态" width="90"
          ><template #default="{ row }">{{
            dictionaryText('form', row.materialForm)
          }}</template></el-table-column
        >
        <el-table-column
          v-if="!semiView"
          label="型号"
          prop="model"
          width="120"
          show-overflow-tooltip
        />
        <el-table-column v-if="!semiView" label="颜色" width="120" show-overflow-tooltip
          ><template #default="{ row }">{{
            materialColorText(row.color, dictionaries.color)
          }}</template></el-table-column
        >
        <el-table-column v-if="!semiView" label="品牌" width="120"
          ><template #default="{ row }">{{
            dictionaryText('brand', row.brand)
          }}</template></el-table-column
        >
        <!-- 生成规格已含尺寸，勾选后用它替代尺寸列，避免同信息两列重复（dev-20261030-018） -->
        <el-table-column
          v-if="!showGeneratedSpec && !semiView"
          label="尺寸"
          width="180"
          show-overflow-tooltip
        >
          <template #default="{ row }">{{ materialSizeText(row) }}</template>
        </el-table-column>
        <el-table-column v-if="!semiView" label="克重(g/m²)" width="120" align="right">
          <template #default="{ row }">{{ row.grammage == null ? '-' : row.grammage }}</template>
        </el-table-column>
        <!-- <el-table-column v-if="!semiView" label="规格口径" width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ specBasisText(row) }}</template>
        </el-table-column> -->
        <el-table-column
          v-if="showGeneratedSpec && !semiView"
          label="生成规格"
          prop="specification"
          width="230"
          show-overflow-tooltip
        />
        <el-table-column v-if="!semiView" label="客供专用" width="90"
          ><template #default="{ row }">{{
            row.isCustomerSupplied ? '是' : '否'
          }}</template></el-table-column
        >
        <el-table-column v-if="!semiView" label="样品专用" width="90"
          ><template #default="{ row }">{{ row.isSample ? '是' : '否' }}</template></el-table-column
        >
        <el-table-column v-if="!semiView" label="实物单位" width="95" align="center"
          ><template #default="{ row }">{{
            readMeasurementPolicy(row.measurementPolicyJson)?.physicalUnit || '未配置'
          }}</template></el-table-column
        >
        <el-table-column v-if="!semiView" label="计价单位" width="140" align="center"
          ><template #default="{ row }">{{
            readMeasurementPolicy(row.measurementPolicyJson)?.priceUnit || '未配置'
          }}</template></el-table-column
        >
        <el-table-column v-if="!semiView" label="安全库存" width="120" align="right"
          ><template #default="{ row }"
            >{{ row.safeStock ?? 0 }} {{ row.unit }}</template
          ></el-table-column
        >
        <el-table-column v-if="!semiView" label="供应商" prop="supplierName" width="200" />
        <el-table-column label="状态" prop="status" width="80" align="center">
          <template #default="{ row }">
            <el-switch
              v-model="row.status"
              :active-value="CommonStatusEnum.NORMAL.value"
              :inactive-value="CommonStatusEnum.DISABLED.value"
              :disabled="isInk && !hasPermission('ink:edit')"
              @change="handleStatusChange(row)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" v-hasPermi="editPerms" @click="handleEdit(row)"
              >编辑</el-button
            >
            <el-button
              v-if="!semiView"
              link
              type="primary"
              v-hasPermi="addPerms"
              @click="handleCopy(row)"
              >复制</el-button
            >
            <el-button
              v-if="!semiView"
              link
              type="primary"
              v-hasPermi="editPerms"
              @click="handleRegenerate(row)"
              >按规则生成</el-button
            >
            <el-button
              v-if="!isInk && !semiView"
              link
              type="danger"
              v-hasPermi="['inventory:material:delete']"
              @click="handleDelete(row)"
              >删除</el-button
            >
          </template>
        </el-table-column>
      </el-table>

      <div v-if="!semiView" class="table-options">
        <el-checkbox v-model="showGeneratedSpec">用生成规格替代尺寸列</el-checkbox>
      </div>
      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="queryParams.pageNum"
        v-model:limit="queryParams.pageSize"
        @pagination="getList"
      />
    </el-card>

    <!-- 物料详情弹窗（不再跳路由页） -->
    <MaterialDetailDialog v-model="detailVisible" :material-id="detailMaterialId" />
    <MaterialRegenerateDialog
      v-model="regenerateVisible"
      :material-id="regenerateMaterialId"
      @success="getList"
    />

    <!-- 物料表单对话框 -->
    <MaterialFormDialog
      v-model="dialogVisible"
      :material-id="editingMaterialId"
      :copy-from-id="copyFromId"
      :scope="apiScope"
      :preset-data="dialogPresetData"
      @success="handleFormSuccess"
    />

    <MaterialMasterImportDialog v-model="importDialogVisible" @success="getList" />
    <SemiMaterialCreateDialog v-model="semiCreateVisible" @success="getList" />
  </div>
</template>

<script setup lang="ts">
defineOptions({
  name: 'InventoryMaterial',
})

import { parseMaterialSize, renderMaterialDimensions } from '@/components/inventory/materialSize'
import type { MaterialDimensionFields } from '@/components/inventory/materialSize'
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElLoading } from 'element-plus'
import SearchForm from '@/components/common-ui/SearchForm.vue'
import Toolbar from '@/components/common-ui/Toolbar.vue'
import TagQuerySelect from '@/components/TagQuerySelect.vue'
import SupplierSelector from '@/components/Selector/SupplierSelector.vue'
import MaterialFormDialog from '@/components/inventory/MaterialFormDialog.vue'
import MaterialDetailDialog from '@/components/inventory/MaterialDetailDialog.vue'
import MaterialRegenerateDialog from '@/components/inventory/MaterialRegenerateDialog.vue'
import MaterialMasterImportDialog from '@/components/inventory/MaterialMasterImportDialog.vue'
import SemiMaterialCreateDialog from '@/components/inventory/SemiMaterialCreateDialog.vue'
import { materialMasterApi } from '@/api/inventory/materialMaster'
import { materialColorText } from '@/components/inventory/materialColors'
import {
  downloadMaterialBlob,
  readMeasurementPolicy,
} from '@/components/inventory/materialMasterModel'
import { CommonStatusEnum } from '@/enums/common/StatusEnum'
import type { MaterialMasterCategory, MaterialDictionaries } from '@/types/inventory/materialMaster'
import { materialApi } from '@/api/inventory/material'
import { warehouseApi } from '@/api/inventory/warehouse'
import { MaterialRootTypeEnum } from '@/enums/inventory/MaterialEnum'
import { formatCurrency } from '@/utils/format'
import type { InventoryMaterial, InventoryMaterialQueryParams } from '@/types/inventory/material'
import type { SearchOptions, ToolbarOptions } from '@/components/common-ui/type'
import { searchOptions, toolbarOptions } from './config'
import { openLabelPrint } from '@/utils/labelPrint'
import { usePermission } from '@/composables/usePermission'
import { isInkPageScope, scopePermission, type InventoryPageScope } from '@/views/inventory/scope'

const props = withDefaults(defineProps<{ scope?: InventoryPageScope }>(), {
  scope: 'INVENTORY',
})
const isInk = computed(() => isInkPageScope(props.scope))
const apiScope = computed(() => (isInk.value ? props.scope : undefined))
const { hasPermission } = usePermission()

const router = useRouter()
type MaterialListRow = InventoryMaterial & {
  defaultWarehouseId?: number | null
  defaultWarehouseName?: string | null
}
const warehouseNames = ref<Record<number, string>>({})
const defaultWarehouseText = (row: MaterialListRow) => {
  if (row.defaultWarehouseId == null) return '未设置'
  return (
    row.defaultWarehouseName ||
    warehouseNames.value[row.defaultWarehouseId] ||
    `仓库 #${row.defaultWarehouseId}`
  )
}
async function loadWarehouseNames() {
  try {
    const response = await warehouseApi.getAllEnabled()
    warehouseNames.value = Object.fromEntries(
      (response.data || []).map((warehouse) => [warehouse.warehouseId, warehouse.warehouseName])
    )
  } catch (error) {
    console.warn('默认仓库名称加载失败，保留仓库ID展示', error)
  }
}

// ==================== 配置 ====================

// 搜索表单配置（品类选项异步注入，见 loadCategoryOptions）
const searchFields = ref<SearchOptions[]>(
  searchOptions
    .filter((item) => !(isInk.value && item.prop === 'materialMeta'))
    .map((item) => ({ ...item }))
)
/** 两级品类筛选：父级（品类）+ 子类（仅父级有子类时出现，dev-20261104-008） */
const parentCategoryIdModel = ref<number | undefined>(undefined)
const subCategoryIdModel = ref<number | undefined>(undefined)
const subCategoryOptions = computed(() =>
  parentCategoryIdModel.value == null
    ? []
    : categoryOptions.value.filter(
        (c) => c.parentId === parentCategoryIdModel.value && c.selectable
      )
)

// 工具栏配置：油墨入口只保留原料新增，权限切到 ink:edit；库存入口保持原按钮与 inventory 权限。
const semiCreateButton: ToolbarOptions = {
  key: 'semi-create',
  label: '新建半成品',
  type: 'primary',
  icon: 'Plus',
  permission: 'inventory:material:add',
}
const toolbarButtons = computed<ToolbarOptions[]>(() => {
  if (isInk.value) {
    return [
      { key: 'add', label: '新增油墨原料', type: 'primary', icon: 'Plus', permission: 'ink:edit' },
    ]
  }
  // 半成品视图隐藏导入/打印标签/批量删除（dev-20261218-003）；「新建半成品」入口始终提供（dev-20261218-005）
  const base = semiView.value ? toolbarOptions.filter((item) => item.key === 'add') : toolbarOptions
  return [...base, semiCreateButton]
})
const editPerms = computed(() =>
  scopePermission(props.scope, 'ink:edit', 'inventory:material:edit')
)
const addPerms = computed(() => scopePermission(props.scope, 'ink:edit', 'inventory:material:add'))

// 表格列配置

// 查询参数
const queryParams = reactive<InventoryMaterialQueryParams>({
  pageNum: 1,
  pageSize: 20,
  keyword: '',
  materialCode: '',
  materialName: '',
  rootType: '',
  materialMeta: '',
  materialForm: '',
  tagIds: [],
  tagMatchMode: 'AND',
  supplierId: undefined,
  categoryId: undefined,
  attributeFilters: '',
  batchControl: undefined,
  lowStock: undefined,
  createTimeRange: [],
  createTimeStart: '',
  createTimeEnd: '',
  materialGrade: '',
  model: '',
  color: [],
  specification: '',
  status: '',
})

/** 半成品视图（dev-20261218-003）：物料列表按 品类根=半成品 进入，只保留半成品相关列与筛选。 */
const semiView = computed(() => queryParams.rootType === MaterialRootTypeEnum.SEMI.value)
const SEMI_SEARCH_PROPS = new Set(['keyword', 'status'])
const visibleSearchFields = computed(() =>
  semiView.value
    ? searchFields.value.filter((item) => SEMI_SEARCH_PROPS.has(item.prop))
    : searchFields.value
)

// 标签筛选绑定（queryParams 字段可选，这里做非空归一，dev-20260912-007）
const tagIdsModel = computed({
  get: () => queryParams.tagIds ?? [],
  set: (value: number[]) => {
    queryParams.tagIds = value
  },
})
const supplierIdModel = computed({
  get: () => queryParams.supplierId,
  set: (value: number | string | undefined) => {
    queryParams.supplierId = value == null || value === '' ? undefined : Number(value)
  },
})
const tagMatchModeModel = computed({
  get: () => queryParams.tagMatchMode ?? 'AND',
  set: (value: 'AND' | 'OR') => {
    queryParams.tagMatchMode = value
  },
})

// 响应式数据
const loading = ref(false)
const materialList = ref<MaterialListRow[]>([])
const total = ref(0)
const ids = ref<string[]>([])
const single = ref(true)
const multiple = ref(true)
const dialogVisible = ref(false)
const editingMaterialId = ref<number | null>(null)
const copyFromId = ref<number | null>(null)
const dialogPresetData = computed(() =>
  isInk.value
    ? {
        materialMeta: 'INK',
        ...(editingMaterialId.value == null && copyFromId.value == null ? { unit: 'G' } : {}),
      }
    : undefined
)
const detailVisible = ref(false)
const detailMaterialId = ref<number | null>(null)
const regenerateVisible = ref(false)
const regenerateMaterialId = ref<number | null>(null)
// 生成规格默认隐藏（dev-20261028-013），需要时勾选显示
const showGeneratedSpec = ref(false)

// 按末级品类生成模板并做整表预检。
const importDialogVisible = ref(false)

const categoryOptions = ref<MaterialMasterCategory[]>([])
const dictionaries = ref<MaterialDictionaries>({})
const dimensionFields = ref<Record<number, MaterialDimensionFields>>({})
const dictionaryText = (dict: string, code?: string) =>
  dictionaries.value[dict]?.find((o) => o.code === code)?.label || code || '-'
/** 尺寸展示：L/W/T及每项单位从结构化字段生成，缺项省略。 */
const materialSizeText = (row: InventoryMaterial) => {
  return (
    renderMaterialDimensions(
      row,
      parseMaterialSize(row.size)?.round === true,
      row.categoryId == null ? [] : dimensionFields.value[row.categoryId]
    ) || '-'
  )
}
/** 只加载当前页涉及的品类配置，尺寸显示在前端计算。 */
async function loadDimensionFields() {
  const categoryIds = [
    ...new Set(
      materialList.value.flatMap((row) => (row.categoryId == null ? [] : [row.categoryId]))
    ),
  ]
  const results = await Promise.allSettled(
    categoryIds.map((id) => materialMasterApi.configuration(id))
  )
  const fields: Record<number, MaterialDimensionFields> = {}
  results.forEach((result, index) => {
    if (result.status === 'fulfilled')
      fields[categoryIds[index]] = result.value.data?.schema.spec_pattern?.fields || []
    else console.warn('物料列表尺寸配置加载失败', categoryIds[index], result.reason)
  })
  dimensionFields.value = fields
}
/** 规格口径：厚度/克重/仅尺寸；有公差时一并显示。 */
const specBasisText = (row: InventoryMaterial) => {
  const basis =
    row.specBasis === 'GRAMMAGE'
      ? `克重 ${row.grammage ?? '-'}g`
      : row.specBasis === 'THICKNESS'
        ? '厚度'
        : row.specBasis === 'SIZE'
          ? '仅尺寸'
          : '-'
  return row.thicknessTolerance ? `${basis} ±${row.thicknessTolerance}` : basis
}
/** 是否存在可选子类（第 4 级）。 */
const hasSubCategory = (id?: number | null) =>
  id != null && categoryOptions.value.some((c) => c.parentId === id && c.selectable)
/** 按所选品类动态增删「子类」筛选字段；选父级时列出它的子类。 */
function syncSubCategoryField(parentId?: number | null) {
  const children =
    parentId == null
      ? []
      : categoryOptions.value.filter((c) => c.parentId === parentId && c.selectable)
  const exists = searchFields.value.some((item) => item.prop === 'subCategoryId')
  if (!children.length) {
    if (exists)
      searchFields.value = searchFields.value.filter((item) => item.prop !== 'subCategoryId')
    return
  }
  const optionsMapped = children.map((c) => ({ value: c.categoryId, label: c.categoryName }))
  if (exists) {
    const field = searchFields.value.find((item) => item.prop === 'subCategoryId')!
    field.options = optionsMapped
    return
  }
  const index = searchFields.value.findIndex((item) => item.prop === 'categoryId')
  searchFields.value.splice(index + 1, 0, {
    prop: 'subCategoryId',
    label: '子类',
    type: 'select',
    options: optionsMapped,
  } as any)
}
/** 子类选择写回品类筛选条件：选子类=精确匹配，清空=回到父级（含子类）。 */
function onSubCategoryChange(value?: number | null) {
  queryParams.categoryId = (value ?? parentCategoryIdModel.value ?? undefined) as any
  handleQuery()
}

watch(
  () => queryParams.categoryId,
  (value) => {
    const id = value as number | undefined
    if (id !== parentCategoryIdModel.value) {
      parentCategoryIdModel.value = id
      subCategoryIdModel.value = undefined
    }
    syncSubCategoryField(id)
  }
)

/** 油墨品类编码：库存入口排除油墨后不再展示其品类选项（dev-20261219-017）。 */
const INK_CATEGORY_CODE = 'RAW_INK'
const loadCategoryOptions = async () => {
  const [categoryResponse, dictResponse] = await Promise.all([
    materialMasterApi.categories(),
    materialMasterApi.dictionaries(),
  ])
  const options = (categoryResponse.data || []).filter(
    (item) => isInk.value || item.categoryCode !== INK_CATEGORY_CODE
  )
  categoryOptions.value = options
  dictionaries.value = dictResponse.data || {}
  await loadDimensionFields()
  // 品类下拉：可选叶子 + 有子类的父级（dev-20261104-008 两级筛选）
  const field = searchFields.value.find((item) => item.prop === 'categoryId')
  if (field) {
    field.options = options
      .filter((item) => {
        const level = item.categoryLevel ?? 0
        return (level === 2 || level === 3) && (item.selectable || hasSubCategory(item.categoryId))
      })
      .map((item) => ({ value: item.categoryId, label: item.pathName }))
  }
  syncSubCategoryField(queryParams.categoryId as number | undefined)
  for (const [prop, dict] of Object.entries({
    materialMeta: 'material_meta',
    materialForm: 'form',
    color: 'color',
    brand: 'brand',
  })) {
    const filter = searchFields.value.find((item) => item.prop === prop)
    if (filter)
      filter.options = (dictionaries.value[dict] || [])
        .filter((o) => !(prop === 'materialMeta' && !isInk.value && o.code === 'INK'))
        .map((o) => ({
          value: prop === 'color' ? o.label : o.code,
          label: o.label,
        }))
  }
}

/**
 * 品类属性筛选（dev-20261030-019）：选中品类后按模板把可筛属性（枚举/布尔）加成筛选字段，
 * 每项对应一个 attr__<属性编码> 参数，提交时聚合成 attributeFilters JSON。
 */
interface AttributeFilterField {
  prop: string
  key: string
  label: string
}

const attributeFilterFields = ref<AttributeFilterField[]>([])
let attributeSyncToken = 0

const clearAttributeFilters = () => {
  for (const field of attributeFilterFields.value)
    delete (queryParams as Record<string, unknown>)[field.prop]
  attributeFilterFields.value = []
  searchFields.value = searchFields.value.filter((item) => !item.prop.startsWith('attr__'))
}

const syncAttributeFilters = async () => {
  const token = ++attributeSyncToken
  const categoryId = queryParams.categoryId
  clearAttributeFilters()
  if (!categoryId) return
  try {
    const response = await materialMasterApi.configuration(categoryId)
    // 品类切换后旧请求返回直接丢弃，避免把上一品类的属性塞进来
    if (token !== attributeSyncToken) return
    const fields = (response.data?.schema?.fields || [])
      .filter(
        (field) =>
          field.key !== 'thickness_mm' &&
          (field.type === 'enum' || field.type === 'boolean') &&
          (field.type === 'boolean' || (field.options?.length ?? 0) > 0)
      )
      .slice(0, 8)
    attributeFilterFields.value = fields.map((field) => ({
      prop: `attr__${field.key}`,
      key: field.key,
      label: field.label,
    }))
    searchFields.value = [
      ...searchFields.value,
      ...fields.map((field) => ({
        prop: `attr__${field.key}`,
        label: field.label,
        type: 'select' as const,
        advanced: true,
        options:
          field.type === 'boolean'
            ? [
                { value: 'true', label: '是' },
                { value: 'false', label: '否' },
              ]
            : (field.options || []).map((o) => ({ value: o.code, label: o.label })),
      })),
    ]
  } catch {
    // 品类未绑模板/加载失败：不加属性筛选，列表照常查
    if (token === attributeSyncToken) clearAttributeFilters()
  }
}

watch(
  () => queryParams.categoryId,
  () => void syncAttributeFilters()
)

// 列表列的品类名：后端 MaterialVO.categoryName 未赋值，这里按已加载品类映射
const categoryNameOf = (row: InventoryMaterial) => {
  if (row.categoryId == null) return '-'
  return (
    categoryOptions.value.find((item) => item.categoryId === row.categoryId)?.pathName ||
    row.categoryName ||
    '-'
  )
}

// 获取列表
const getList = async () => {
  // 属性筛选：只有填了值的属性才提交，聚合成 attributeFilters JSON（dev-20261030-019）
  const attributeFilters = attributeFilterFields.value
    .map((field) => ({
      key: field.key,
      value: (queryParams as Record<string, unknown>)[field.prop],
    }))
    .filter((item) => item.value != null && item.value !== '')
    .map((item) => ({ key: item.key, value: String(item.value) }))
  queryParams.attributeFilters = attributeFilters.length ? JSON.stringify(attributeFilters) : ''
  // 创建时间范围映射成后端两个日期参数，日期范围本身不提交（dev-20261030-018）
  const [createdFrom, createdTo] = queryParams.createTimeRange ?? []
  queryParams.createTimeStart = createdFrom || ''
  queryParams.createTimeEnd = createdTo || ''
  const { createTimeRange: _createTimeRange, ...payload } = queryParams
  // 动态属性筛选字段按 attr__<key> 挂在查询对象上，只用于聚合，不直接提交
  for (const field of attributeFilterFields.value)
    delete (payload as Record<string, unknown>)[field.prop]
  const requestPayload = {
    ...payload,
    color: Array.isArray(payload.color)
      ? payload.color.length
        ? JSON.stringify(payload.color)
        : ''
      : payload.color,
    // 仅库存物料管理入口排除油墨（dev-20261219-017），油墨入口传 false。
    excludeInk: !isInk.value,
  }
  loading.value = true
  try {
    const res = await materialApi.page(requestPayload, apiScope.value)
    materialList.value = res.data?.records || []
    total.value = res.data?.total || 0
    await loadDimensionFields()
  } finally {
    loading.value = false
  }
}

// 搜索
function showSemiMaterials() {
  queryParams.rootType = MaterialRootTypeEnum.SEMI.value
  queryParams.defaultWarehouseMissing = undefined
  queryParams.categoryId = undefined
  parentCategoryIdModel.value = undefined
  subCategoryIdModel.value = undefined
  handleQuery()
}
// 半成品待完善清单（dev-20261213-032）：默认仓库为空，需人工补默认仓
function showIncompleteSemis() {
  queryParams.rootType = MaterialRootTypeEnum.SEMI.value
  queryParams.defaultWarehouseMissing = true
  queryParams.categoryId = undefined
  parentCategoryIdModel.value = undefined
  subCategoryIdModel.value = undefined
  handleQuery()
}
const handleQuery = () => {
  queryParams.pageNum = 1
  getList()
}

// 重置
const handleReset = () => {
  queryParams.keyword = ''
  queryParams.materialCode = ''
  queryParams.materialName = ''
  queryParams.rootType = ''
  queryParams.defaultWarehouseMissing = undefined
  queryParams.materialMeta = ''
  queryParams.materialForm = ''
  queryParams.status = ''
  queryParams.supplierId = undefined
  queryParams.categoryId = undefined
  queryParams.materialGrade = ''
  queryParams.model = ''
  queryParams.color = []
  queryParams.brand = ''
  queryParams.isCustomerSupplied = undefined
  queryParams.isSample = undefined
  queryParams.tagIds = []
  queryParams.tagMatchMode = 'AND'
  queryParams.attributeFilters = ''
  // 动态属性筛选字段随品类清空（dev-20261030-019）
  clearAttributeFilters()
  queryParams.batchControl = undefined
  queryParams.lowStock = undefined
  queryParams.createTimeRange = []
  queryParams.createTimeStart = ''
  queryParams.createTimeEnd = ''
  getList()
}

// 多选框选中
const handleSelectionChange = (selection: any[]) => {
  ids.value = selection.map((item) => item.materialId)
  single.value = selection.length !== 1
  multiple.value = !selection.length
}

// 新增
const handleAdd = () => {
  editingMaterialId.value = null
  copyFromId.value = null
  dialogVisible.value = true
}

// 编辑
const handleEdit = (row: any) => {
  copyFromId.value = null
  editingMaterialId.value = row.materialId
  dialogVisible.value = true
}

// 表单提交成功回调
const handleFormSuccess = () => {
  getList()
}

// 复制新增：打开新增弹窗并带入原物料档案（不做后端复制）
const handleCopy = (row: any) => {
  editingMaterialId.value = null
  copyFromId.value = row.materialId
  dialogVisible.value = true
}

// 按规则生成名称/型号/规格（型号显式采用，不写分类与属性）
const handleRegenerate = (row: any) => {
  regenerateMaterialId.value = row.materialId
  regenerateVisible.value = true
}

// 查看详情（弹窗，不跳路由页）
const handleView = (row: any) => {
  detailMaterialId.value = row.materialId
  detailVisible.value = true
}

const handleDelete = (row: any) => {
  const materialIds = row ? [row.materialId] : ids.value
  ElMessageBox.confirm('确认删除选中的物料吗？', '提示', { type: 'warning' })
    .then(() => materialApi.delete(materialIds))
    .then(() => {
      ElMessage.success('删除成功')
      getList()
    })
    .catch(() => {})
}

// 状态变更
const handleStatusChange = async (row: any) => {
  await materialApi.updateStatus(row.materialId, row.status, apiScope.value)
  ElMessage.success('状态更新成功')
}

// 工具栏按钮点击事件
const semiCreateVisible = ref(false)
const handleToolbarClick = (key: string) => {
  if (key === 'semi-create') semiCreateVisible.value = true
  if (key === 'add') handleAdd()
  if (key === 'import') importDialogVisible.value = true
  if (key === 'export') handleExport()
  if (key === 'print-label') {
    if (!ids.value.length) {
      ElMessage.warning('请先选择要打印的物料')
      return
    }
    openLabelPrint(router, { type: 'material', materialIds: ids.value.map(Number) })
  }
}

// 导出
const handleExport = () => {
  const loading = ElLoading.service({ text: '导出中...', lock: true })
  materialMasterApi
    .exportExcel({ ...queryParams, excludeInk: !isInk.value })
    .then((blob) => downloadMaterialBlob(blob, '物料主数据.xlsx'))
    .finally(() => loading.close())
}

onMounted(async () => {
  getList()
  loadCategoryOptions()
  void loadWarehouseNames()
})
</script>

<style scoped>
.material-list {
  padding: 20px;
}
.semi-filter {
  margin-bottom: 12px;
}

.search-card,
.operation-card,
.table-card {
  margin-bottom: 16px;
}

.low-stock {
  color: #f56c6c;
  font-weight: bold;
}

.material-tag {
  margin-right: 4px;
}
.table-options {
  margin: 8px 0;
}
</style>
