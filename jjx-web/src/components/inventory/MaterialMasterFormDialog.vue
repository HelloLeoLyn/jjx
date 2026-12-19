<template>
  <el-dialog
    v-model="visible"
    :title="isQuickInk ? '新建油墨原料' : materialId ? '编辑物料' : '新增物料'"
    :width="isQuickInk ? 'min(1000px, calc(100vw - 24px))' : 'min(1280px, calc(100vw - 24px))'"
    append-to-body
    :close-on-click-modal="false"
  >
    <el-skeleton v-if="loading" :rows="8" animated />
    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" />
    <el-alert
      v-if="copySourceName"
      :title="isQuickInk ? `参考「${copySourceName}」：已带入油墨属性，库存按克建档，请核对名称与颜色` : `复制自「${copySourceName}」：已带入档案信息，请修改型号/尺寸等差异参数后保存`"
      type="info"
      :closable="false"
      style="margin-bottom: 8px"
    />
    <div v-if="!loading">
      <el-form ref="formRef" :model="form" label-width="120px" class="master-form master-layout">
        <section class="master-fields" aria-label="物料录入依据">
          <el-row :gutter="16" data-test="material-top-row">
            <el-col v-if="!materialId && canEditMaterial" :xs="24" :md="12">
              <el-form-item label="参考已有物料">
                <el-select
                  :model-value="referenceMaterialId ?? undefined"
                  filterable
                  remote
                  :remote-method="searchReferenceMaterials"
                  :loading="referenceLoading"
                  :disabled="loading || referenceApplying || saving"
                  placeholder="输入现有物料名称，选择后带入档案供修改"
                  style="width: 100%"
                  data-test="reference-material"
                  @change="selectReferenceMaterial"
                >
                  <el-option
                    v-for="material in referenceCandidates"
                    :key="material.materialId"
                    :value="material.materialId"
                    :label="`${material.materialName} / ${material.materialCode} / ${material.specification || '无规格'}`"
                  />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="!materialId && canEditMaterial ? 12 : 24">
              <el-form-item label="默认仓库" data-test="default-warehouse-field">
                <WarehouseSelector
                  v-model="defaultWarehouseIdModel"
                  :suggested-code="warehouseSuggestionCode"
                  @suggest="applyWarehouseSuggestion"
                  @change="warehouseChoiceManual = true"
                  :clearable="false"
                  :disabled="!canEditMaterial || saving || scope === 'INK'"
                  placeholder="未设置，可选择默认仓库"
                />
              </el-form-item>
            </el-col>
          </el-row>
          <!-- 品类 + 子类两级（dev-20261104-008）：只有该品类存在子类时才出现第二个选择器，落库只存子类 id -->
          <el-form-item v-if="isQuickInk" label="品类" data-test="ink-category-summary">
            {{ configuration?.category.pathName || selectedCategory?.pathName || '正在匹配油墨分类' }}
            <span class="ink-default-hint">材质：INK</span>
          </el-form-item>
          <el-form-item v-else label="品类" required>
            <el-select
              data-test="material-category"
              :model-value="parentCategoryId ?? undefined"
              filterable
              placeholder="选择品类"
              style="width: 100%"
              :disabled="saving"
              @change="selectParentCategory"
            >
              <el-option
                v-for="category in parentCategoryOptions"
                :key="category.categoryId"
                :label="category.pathName"
                :value="category.categoryId"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="!isQuickInk && subCategoryOptions.length" label="子类" required>
            <el-select
              data-test="material-subcategory"
              :model-value="form.categoryId ?? undefined"
              filterable
              placeholder="选择子类"
              style="width: 100%"
              :disabled="saving"
              @change="selectCategory"
            >
              <el-option
                v-for="category in subCategoryOptions"
                :key="category.categoryId"
                :label="category.categoryName"
                :value="category.categoryId"
              />
            </el-select>
          </el-form-item>
          <el-row v-if="!isQuickInk || quickMore" :gutter="16">
            <el-col :span="12">
              <el-form-item label="主要供应商">
                <SupplierSelector
                  :model-value="form.supplierId ?? undefined"
                  :remote="true"
                  style="width: 100%"
                  @update:model-value="onSupplierChange"
                /> </el-form-item
            ></el-col>
            <el-col :span="12">
              <el-form-item label="供应商品名"
                ><el-input
                  v-model="form.supplierMaterialName"
                  maxlength="200"
                  placeholder="供应商自己的叫法/料号，采购单据与来料核对用" /></el-form-item
            ></el-col>
          </el-row>
          <el-form-item v-if="form.materialCode" label="物料编码">{{
            form.materialCode
          }}</el-form-item>
          <el-row :gutter="16">
            <el-col v-if="!categoryMaterialMeta" :span="12"
              ><el-form-item label="材质" :required="configuration?.schema.meta_required">
                <el-select
                  v-model="form.materialMeta"
                  clearable
                  :disabled="!materialOptions.length || !!presetMaterialMeta"
                  placeholder="该品类允许的材质"
                  style="width: 100%"
                  data-test="material-meta"
                >
                  <el-option
                    v-for="option in materialOptions"
                    :key="option.code"
                    :label="option.label"
                    :value="option.code"
                  />
                </el-select> </el-form-item
            ></el-col>
            <el-col v-if="!isQuickInk || quickMore" :span="12"
              ><el-form-item label="形态">
                <el-select v-model="form.materialForm" clearable style="width: 100%"
                  ><el-option
                    v-for="o in dictionaries.form"
                    :key="o.code"
                    :value="o.code"
                    :label="o.label"
                /></el-select> </el-form-item
            ></el-col>
            <el-col :span="isQuickInk && !quickMore && !commonFieldRequired('brand') ? 24 : 12"
              ><el-form-item label="颜色" :required="commonFieldRequired('color')">
                <el-select
                  v-model="colorModel"
                  clearable
                  filterable
                  :multiple="colorMultiEnabled"
                  :multiple-limit="MAX_MATERIAL_COLORS"
                  collapse-tags
                  collapse-tags-tooltip
                  :placeholder="colorMultiEnabled ? '请选择颜色（可多选，最多5项）' : '请选择颜色'"
                  style="width: 100%"
                >
                  <el-option
                    v-for="o in dictionaries.color"
                    :key="o.code"
                    :value="o.label"
                    :label="o.label"
                  />
                </el-select> </el-form-item
            ></el-col>
            <el-col v-if="!isQuickInk || quickMore || commonFieldRequired('brand')" :span="12"
              ><el-form-item label="品牌" :required="commonFieldRequired('brand')">
                <el-select v-model="form.brand" clearable filterable style="width: 100%"
                  ><el-option
                    v-for="o in dictionaries.brand"
                    :key="o.code"
                    :value="o.code"
                    :label="o.label"
                /></el-select> </el-form-item
            ></el-col>
            <el-col v-if="!isQuickInk && !form.measurementPolicy" :span="12"
              ><el-form-item label="现有库存单位" required>
                <el-select v-model="form.unit" filterable style="width: 100%"
                  ><el-option
                    v-for="o in dictionaries.unit"
                    :key="o.code"
                    :value="o.code"
                    :label="`${o.label}/${o.code}`"
                /></el-select> </el-form-item
            ></el-col>
          </el-row>
          <el-form-item v-if="isQuickInk" label="计量" data-test="ink-unit-summary">
            <span>库存：克（G） · 计价：{{ form.measurementPolicy?.priceUnit === 'KG' ? '公斤（KG）' : '克（G）' }}</span>
          </el-form-item>
          <el-button v-if="isQuickInk" link type="primary" class="ink-more-toggle" @click="quickMore = !quickMore">
            {{ quickMore ? '收起更多设置' : '更多设置（品牌、供应商、计价、保质期）' }}
          </el-button>
          <MaterialMeasurementPolicyEditor
            v-if="!isQuickInk || quickMore"
            :gram-pricing="isQuickInk"
            v-model="form.measurementPolicy"
            :units="dictionaries.unit || []"
            :default-unit="form.unit"
            :default-policy="configuration?.schema.measurement_defaults"
          />
          <el-form-item v-if="form.measurementPolicy && !isQuickInk" label="换算试算">
            <el-input-number
              v-model="measurementQuantity"
              :min="0"
              :precision="4"
              style="width: 135px"
            />
            <span style="margin: 0 8px">{{ form.measurementPolicy.physicalUnit }}</span>
            <template
              v-if="form.measurementPolicy.mode === MeasurementModeEnum.MEASURED_WEIGHT.value"
            >
              <el-input-number
                v-model="measurementWeight"
                :min="0"
                :precision="4"
                style="width: 135px"
              />
              KG净重
            </template>
            <el-button
              :loading="measurementLoading"
              style="margin-left: 8px"
              @click="previewMeasurement"
              >试算</el-button
            >
            <div v-if="measurementPreview" style="width: 100%">
              {{ measurementPreview.physicalQuantity }} {{ measurementPreview.physicalUnit }} =
              {{ measurementPreview.priceQuantity }} {{ measurementPreview.priceUnit }}；{{
                measurementPreview.formula
              }}
            </div>
            <div v-if="measurementError" style="width: 100%; color: var(--el-color-danger)">
              {{ measurementError }}
            </div>
          </el-form-item>
          <el-form-item v-if="!isQuickInk" label="尺寸">
            <MaterialSizeEditor
              v-model="dimensions"
              :dimension-fields="configuration?.schema.spec_pattern?.fields"
              @valid-change="sizeValid = $event"
            />
          </el-form-item>
          <el-row v-if="!isQuickInk" :gutter="12">
            <el-col :span="8">
              <el-form-item label="克重(g/m²)">
                <el-input-number
                  v-model="form.grammage"
                  :min="0"
                  :precision="2"
                  :controls="false"
                  style="width: 100%"
                  aria-label="克重"
                />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="厚度公差(±mm)">
                <el-input-number
                  v-model="form.thicknessTolerance"
                  :min="0"
                  :precision="4"
                  :controls="false"
                  style="width: 100%"
                  aria-label="厚度公差"
                />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="规格口径">
                <el-input :model-value="specBasisLabel" readonly aria-label="规格口径" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item v-if="!isQuickInk || quickMore" label="档案标记">
            <el-checkbox v-model="form.isCustomerSupplied">客供专用</el-checkbox
            ><el-checkbox v-model="form.isSample">样品专用</el-checkbox>
          </el-form-item>
          <template v-if="configuration && (!isQuickInk || quickMore || configuration.schema.fields.some(field => field.required))">
            <el-divider content-position="left">规格属性</el-divider>
            <!-- 单块渲染全部属性：不再按常用/低频分组，避免字段被分组逻辑吃掉（dev-20261030-013） -->
            <MaterialAttributeFields v-model="form.attributeJson" :schema="configuration.schema" :required-only="isQuickInk && !quickMore" />
          </template>
          <el-collapse v-if="!isQuickInk || quickMore" v-model="expanded">
            <el-collapse-item title="库存、采购与保质期参数" name="parameters">
              <el-row :gutter="16">
                <el-col v-for="field in numericFields" :key="field.key" :span="12">
                  <el-form-item
                    :label="
                      field.key === 'standardPrice' && form.measurementPolicy
                        ? `${field.label}/${form.measurementPolicy.priceUnit}`
                        : field.label
                    "
                    ><el-input-number
                      v-model="form[field.key]"
                      :min="0"
                      :precision="field.precision"
                  /></el-form-item>
                </el-col>
              </el-row>
              <el-form-item label="批次管理"
                ><el-switch v-model="form.batchControl"
              /></el-form-item>
            </el-collapse-item>
          </el-collapse>

          <el-form-item label="业务备注"
            ><el-input v-model="form.remark" type="textarea" maxlength="1000" :rows="2"
          /></el-form-item>
        </section>

        <!-- 三项结果集中编辑/查看；生成规则仍由现有服务提供。 -->
        <aside class="master-preview" data-test="master-preview">
          <div class="preview-title">物料信息</div>
          <div class="preview-sub result-intro">{{ isQuickInk ? '核对油墨名称与颜色，保存后回填当前配方行。' : '填写左侧资料，在此核对名称、型号与规格。' }}</div>
          <el-form-item label="名称" label-position="top" required data-test="material-name-field">
            <el-input
              :model-value="form.materialName"
              type="textarea"
              :autosize="{ minRows: 2, maxRows: 4 }"
              maxlength="200"
              data-test="material-name"
              @update:model-value="onNameInput"
            />
            <div class="field-hint" :class="{ manual: form.nameManual }">
              {{
                form.nameManual
                  ? '已手动修改，名称不再自动同步。'
                  : '自动生成，随录入资料更新；也可直接修改。'
              }}
            </div>
            <div v-if="configuration && !hasNameRule" class="field-hint">
              该品类未配置命名规则，使用默认命名方式；也可手工填写名称。
            </div>
            <el-button
              v-if="canEditMaterial && !isQuickInk"
              size="small"
              link
              type="primary"
              data-test="material-name-generate"
              :disabled="saving || configurationLoading || !!loadError"
              @click="restoreAutoName"
              >按规则生成</el-button
            >
            <el-button
              v-if="canEditMaterial && canRevertName"
              size="small"
              link
              type="primary"
              data-test="material-name-revert"
              @click="revertName"
              >撤销修改</el-button
            >
            <details v-if="!isQuickInk" data-test="naming-rule-preview" class="rule-details">
              <summary>查看命名规则</summary>
              <div class="preview-sub">
                {{ nameRuleText || '该品类未配置命名规则，使用默认命名方式。' }}
              </div>
            </details>
          </el-form-item>
          <el-form-item
            v-if="!isQuickInk || quickMore || commonFieldRequired('model')"
            :label="isQuickInk ? '厂家型号' : '型号'"
            label-position="top"
            :required="commonFieldRequired('model')"
            data-test="material-model-field"
          >
            <el-input
              v-model="form.model"
              maxlength="100"
              data-test="material-model"
              @input="onModelInput"
              @blur="onModelBlur"
            >
              <template v-if="canRegenerateModel && !isQuickInk" #append>
                <el-button
                  data-test="material-model-regenerate"
                  :disabled="saving || configurationLoading || !!loadError"
                  @click="regenerateModel"
                >
                  {{ form.materialId ? '按规则重算' : '重新生成' }}
                </el-button>
              </template>
            </el-input>
            <div v-if="modelDuplicate" class="field-hint model-duplicate">
              型号已存在（物料编码 {{ modelDuplicate.materialCode }}）
            </div>
            <div v-if="!isQuickInk" class="field-hint" :class="{ manual: modelManual }">{{ modelHint }}</div>
            <div v-if="!isQuickInk && configuration && !modelPatternFields.length" class="field-hint">
              该品类未配置型号规则，请手工填写型号。
            </div>
            <div v-if="!isQuickInk" class="model-restore">
              <el-button
                v-if="canEditMaterial && !form.materialId && modelManual && canRestoreAutoModel"
                link
                type="primary"
                size="small"
                data-test="material-model-restore-auto"
                @click="restoreAutoModel"
                >恢复按规则生成</el-button
              >
              <el-button
                v-if="canEditMaterial && canRevertModel"
                link
                type="primary"
                size="small"
                data-test="material-model-revert"
                @click="revertModel"
                >{{ form.materialId ? '撤销修改' : '撤销手改' }}</el-button
              >
            </div>
            <div v-if="!isQuickInk && modelBasisText" class="field-hint">依据：{{ modelBasisText }}</div>
            <el-button v-if="!isQuickInk && !modelPatternFields.length" link type="primary" @click="goNamingRule">
              去配置「型号规则」
            </el-button>
          </el-form-item>
          <el-form-item
            label="规格"
            label-position="top"
            :required="commonFieldRequired('specification')"
            data-test="material-spec-field"
          >
            <div class="preview-value specification-result" role="status">
              {{ specificationPreview || (isQuickInk ? '选择颜色与油墨属性后生成' : '填写尺寸与规格属性后生成') }}
            </div>
            <div class="field-hint">{{ isQuickInk ? '按颜色与油墨属性生成。' : '由规则生成；请在左侧修改尺寸和规格属性。' }}</div>
          </el-form-item>
          <div class="preview-block">
            <div class="preview-label">分类 / 材质</div>
            <div class="preview-sub">{{ configuration?.path?.[0]?.categoryName || '未归类' }}</div>
            <div class="preview-sub">{{ materialLabel || '材质未选' }}</div>
          </div>
          <div class="preview-note">
            生成结果与保存使用相同规则，保存时仍会校验必填项与型号唯一性。
          </div>
        </aside>
      </el-form>
    </div>
    <template #footer>
      <el-button :disabled="saving" @click="visible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="saving"
        :disabled="loading || configurationLoading || !!loadError || !configuration"
        @click="save"
        >保存物料</el-button
      >
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { materialMasterApi } from '@/api/inventory/materialMaster'
import { materialApi } from '@/api/inventory/material'
import type { InventoryMaterial } from '@/types/inventory/material'
import type { SysTag } from '@/types/system/tag'
import type {
  MaterialDictionaries,
  MaterialMasterCategory,
  MaterialMasterConfiguration,
  MaterialMasterForm,
  MaterialRequiredFields,
  MaterialRequiredFieldKey,
} from '@/types/inventory/materialMaster'
import MaterialAttributeFields from './MaterialAttributeFields.vue'
import MaterialSizeEditor from './MaterialSizeEditor.vue'
import MaterialMeasurementPolicyEditor from './MaterialMeasurementPolicyEditor.vue'
import { materialMeasurementApi } from '@/api/inventory/measurement'
import { MeasurementModeEnum } from '@/enums/inventory/MeasurementEnum'
import { measurementPolicyError } from '@/utils/measurementPolicy'
import type { MeasurementResult } from '@/types/inventory/measurement'
import SupplierSelector from '@/components/Selector/SupplierSelector.vue'
import WarehouseSelector from '@/components/Selector/WarehouseSelector.vue'
import { emptyMaterialSize, parseMaterialSize2, renderMaterialDimensions } from './materialSize'
import type { MaterialSizeValue } from './materialSize'
import {
  applyCopySource,
  attributeVisible,
  changeMasterCategory,
  effectiveMasterName,
  emptyMasterForm,
  previewMasterName,
  previewMasterSpecification,
  pruneAttributes,
  readMeasurementPolicy,
  materialWarehouseCode,
} from './materialMasterModel'
import {
  MAX_MATERIAL_COLORS,
  normalizeMaterialColorSelection,
  resolveMaterialColorLabels,
  serializeMaterialColors,
} from './materialColors'
import { usePermission } from '@/composables/usePermission'
import { Permissions } from '@/enums/permissions'

const router = useRouter()

const props = defineProps<{
  modelValue: boolean
  readonly?: boolean
  materialId?: number | null
  /** 复制新增：带入该物料档案信息，清空编码/名称/型号（dev-20261107-016） */
  copyFromId?: number | null
  /** 来自 BOM 快速建档：后端对该入口放宽“颜色必填”（dev-20261029-016） */
  fromBom?: boolean
  presetData?: {
    materialName?: string
    specification?: string
    unit?: string
    supplierId?: number
    supplierName?: string
    materialMeta?: string
  }
  /** 可选范围：INK=油墨原料（保存/详情走 ink:edit、默认单位 G、材质锁 INK、仓库锁 WH-RAW）。 */
  scope?: 'INK' | 'INVENTORY'
  quickInk?: boolean
}>()
const isQuickInk = computed(() => props.quickInk === true && props.scope === 'INK' && !props.materialId)
const quickMore = ref(false)
const { hasPermission } = usePermission()
const canEditMaterial = computed(() => {
  if (props.readonly) return false
  if (props.scope === 'INK') return hasPermission('ink:edit')
  return hasPermission(
    props.materialId ? Permissions.INVENTORY_MATERIAL_EDIT : Permissions.INVENTORY_MATERIAL_ADD
  )
})
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'success', material: InventoryMaterial): void
}>()
/** 入口预设的材质（如油墨原料固定 INK）：新建时锁定，切品类/参考物料也不覆盖。 */
const presetMaterialMeta = computed(() => {
  // 油墨原料入口：新建与编辑都锁定 materialMeta=INK，不能让表单改成非 INK。
  if (props.scope === 'INK') return 'INK'
  return props.materialId || props.copyFromId ? '' : (props.presetData?.materialMeta || '').trim()
})
const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
const form = reactive<MaterialMasterForm>({ ...emptyMasterForm(), ...emptyMaterialSize() })
const warehouseChoiceManual = ref(false)
/** 编辑已有历史多色物料时，即使品类已关多选也允许保留原多选，避免保存时丢色。 */
const originalColorCount = ref(0)
function applyWarehouseSuggestion(warehouse: import('@/types/inventory/warehouse').InventoryWarehouse | null) {
  if (!warehouseSuggestionCode.value) return
  if (warehouse && warehouse.warehouseCode !== warehouseSuggestionCode.value) return
  form.defaultWarehouseId = warehouse?.warehouseId
}
const defaultWarehouseIdModel = computed({
  get: () => form.defaultWarehouseId ?? undefined,
  set: (value: number | string | undefined) => {
    form.defaultWarehouseId = value == null || value === '' ? undefined : Number(value)
  },
})
const dimensions = computed<MaterialSizeValue>({
  get: () => ({
    widthMm: form.widthMm ?? null,
    lengthMm: form.lengthMm ?? null,
    thicknessMm: form.thicknessMm ?? null,
  }),
  set: (value) => Object.assign(form, value),
})
const measurementQuantity = ref(1)
const measurementWeight = ref<number | null>(null)
const measurementPreview = ref<MeasurementResult>()
const measurementError = ref('')
const measurementLoading = ref(false)
let measurementRequest = 0
watch(
  () => [
    props.modelValue,
    form.measurementPolicy,
    form.widthMm,
    form.lengthMm,
    form.grammage,
    measurementQuantity.value,
    measurementWeight.value,
  ],
  () => {
    measurementRequest++
    measurementPreview.value = undefined
    measurementError.value = ''
    measurementLoading.value = false
  },
  { deep: true }
)
async function previewMeasurement() {
  if (!form.measurementPolicy) return
  const request = ++measurementRequest
  measurementLoading.value = true
  measurementError.value = ''
  try {
    const response = await materialMeasurementApi.preview({
      policy: { ...form.measurementPolicy },
      actual: {
        physicalQuantity: measurementQuantity.value,
        widthMm: form.widthMm,
        lengthMm: form.lengthMm,
        // 档案尺寸统一为mm；卷材试算接口接收每卷长度m，实际收货仍按当次录入尺寸。
        rollLengthM: form.measurementPolicy.physicalUnit === 'ROLL' && form.lengthMm != null
          ? form.lengthMm / 1000 : undefined,
        grammage: form.grammage,
        actualWeightKg:
          form.measurementPolicy.mode === MeasurementModeEnum.MEASURED_WEIGHT.value
            ? measurementWeight.value
            : null,
      },
    })
    if (request === measurementRequest) measurementPreview.value = response.data ?? undefined
  } catch (error) {
    if (request === measurementRequest)
      measurementError.value = error instanceof Error ? error.message : '换算试算失败'
  } finally {
    if (request === measurementRequest) measurementLoading.value = false
  }
}
const categories = ref<MaterialMasterCategory[]>([])
const dictionaries = ref<MaterialDictionaries>({})
const configuration = ref<MaterialMasterConfiguration>()
const requiredFields = ref<MaterialRequiredFields>()
const selectedCategory = computed(() => categories.value.find((c) => c.categoryId === form.categoryId))
const colorMultiEnabled = computed(
  () => selectedCategory.value?.colorMulti === true || originalColorCount.value > 1
)
const colorModel = computed<string | string[]>({
  get: () => (colorMultiEnabled.value ? form.color : (form.color[0] ?? '')),
  set: (value) => {
    const values = Array.isArray(value) ? value : value ? [String(value)] : []
    form.color = normalizeMaterialColorSelection(
      values,
      dictionaries.value.color,
      colorMultiEnabled.value ? MAX_MATERIAL_COLORS : 1
    )
  },
})
function setLoadedColors(raw: string | undefined, editing = false) {
  const labels = resolveMaterialColorLabels(raw, dictionaries.value.color)
  const allowMulti = selectedCategory.value?.colorMulti === true || (editing && labels.length > 1)
  form.color = allowMulti ? labels : labels.slice(0, 1)
  originalColorCount.value = editing ? labels.length : 0
}
function commonFieldRequired(key: MaterialRequiredFieldKey) {
  return (
    key !== 'material_grade' &&
    !props.materialId &&
    !form.materialId &&
    !(props.fromBom && key === 'color') &&
    requiredFields.value?.[key] === true
  )
}
const tags = ref<SysTag[]>([])
const loading = ref(false)
const configurationLoading = ref(false)
const saving = ref(false)
const sizeValid = ref(true)
/** 口径由服务端按「填了克重→GRAMMAGE，有厚度→THICKNESS，否则 SIZE」判定，这里只回显。 */
function onSupplierChange(id?: string | number | null) {
  form.supplierId = id == null || id === '' ? null : Number(id)
  if (form.supplierId == null) form.supplierName = ''
}

const specBasisLabel = computed(() => {
  if (form.grammage) return '克重（GRAMMAGE）'
  return form.thicknessMm != null ? '厚度（THICKNESS）' : '仅尺寸（SIZE）'
})
const loadError = ref('')
const copySourceName = ref('')
const referenceMaterialId = ref<number | null>(null)
const referenceCandidates = ref<InventoryMaterial[]>([])
const referenceLoading = ref(false)
const referenceApplying = ref(false)
let referenceSearchRequest = 0
let referenceApplyRequest = 0
const expanded = ref<string[]>([])
let session = 0
let categoryRequest = 0
async function searchReferenceMaterials(value: string) {
  const keyword = value.trim()
  const request = ++referenceSearchRequest
  if (!keyword) {
    referenceCandidates.value = []
    referenceLoading.value = false
    return
  }
  referenceLoading.value = true
  try {
    const params = { pageNum: 1, pageSize: 20, materialName: keyword }
    const response = props.scope
      ? await materialApi.page(params, props.scope)
      : await materialApi.page(params)
    if (request === referenceSearchRequest && visible.value)
      referenceCandidates.value = response.data?.records || []
  } catch (error) {
    if (request === referenceSearchRequest && visible.value) {
      referenceCandidates.value = []
      ElMessage.error(error instanceof Error ? error.message : '搜索参考物料失败')
    }
  } finally {
    if (request === referenceSearchRequest) referenceLoading.value = false
  }
}
function applySimplePresetDimensions() {
  if (!props.presetData?.specification?.trim()) return
  const parsed = parseMaterialSize2(props.presetData?.specification)
  if (!parsed) return
  if (parsed.width) form.widthMm = Number(parsed.width)
  if (parsed.length) form.lengthMm = Number(parsed.length)
  if (parsed.thickness) form.thicknessMm = Number(parsed.thickness)
  if (parsed.round) form.lengthMm = null
}
async function selectReferenceMaterial(id: number) {
  if (!id || props.materialId || !canEditMaterial.value) return
  const request = ++referenceApplyRequest
  const currentSession = session
  referenceApplying.value = true
  try {
    const response = props.scope
      ? await materialMasterApi.detail(id, props.scope)
      : await materialMasterApi.detail(id)
    if (request !== referenceApplyRequest || currentSession !== session || !visible.value) return
    const detail = response.data
    if (!detail?.configuration || !detail.material.categoryId)
      throw new Error('参考物料缺少品类模板，无法带入')
    const requiredResponse = await materialMasterApi.requiredFields(detail.material.categoryId)
    if (request !== referenceApplyRequest || currentSession !== session || !visible.value) return
    if (!requiredResponse.data) throw new Error('参考物料必填规则加载失败')
    const currentName = form.materialName
    const manualWarehouseId = form.defaultWarehouseId
    const keepManualWarehouse = warehouseChoiceManual.value
    categoryRequest++
    modelRequest++
    applyCopySource(form, detail)
    setLoadedColors(detail.material.color)
    if (presetMaterialMeta.value) form.materialMeta = presetMaterialMeta.value
    if (keepManualWarehouse) form.defaultWarehouseId = manualWarehouseId
    warehouseChoiceManual.value = keepManualWarehouse || detail.material.defaultWarehouseId != null
    form.materialName = currentName.trim() || detail.material.materialName || ''
    form.nameManual = Boolean(form.materialName.trim())
    // BOM 行仅在规格为简单尺寸时覆盖参考物料的尺寸，其余属性仍取参考档案。
    if (props.fromBom) applySimplePresetDimensions()
    configuration.value = detail.configuration
    if (isQuickInk.value) applyQuickInkDefaults(true)
    requiredFields.value = requiredResponse.data
    const category = categories.value.find((item) => item.categoryId === form.categoryId)
    parentCategoryId.value =
      category?.parentId != null && hasChildren(category.parentId)
        ? category.parentId
        : (form.categoryId ?? null)
    copySourceName.value = detail.material.materialName || ''
    referenceMaterialId.value = id
    modelManual.value = false
    modelDuplicate.value = null
    modelAutoValue.value = ''
  } catch (error) {
    if (request === referenceApplyRequest && currentSession === session && visible.value)
      ElMessage.error(error instanceof Error ? error.message : '带入参考物料失败')
  } finally {
    if (request === referenceApplyRequest) referenceApplying.value = false
  }
}
const leafCategories = computed(() => categories.value.filter((c) => c.selectable))
/** 品类下拉：可选叶子 + 有子类的父级（第 4 级子类只在子类下拉里出现）。 */
const parentCategoryId = ref<number | null>(null)
const warehouseSuggestionCode = computed(() => {
  if (props.scope === 'INK') return visible.value ? 'WH-RAW' : undefined
  if (props.materialId || form.materialId || loading.value || !visible.value || !canEditMaterial.value || warehouseChoiceManual.value) return undefined
  return materialWarehouseCode(form.categoryId ?? parentCategoryId.value, categories.value)
})
const hasChildren = (id?: number | null) =>
  id != null && categories.value.some((c) => c.parentId === id)
const parentCategoryOptions = computed(() =>
  categories.value.filter((c) => {
    const level = c.categoryLevel ?? 0
    // 品类下拉只到第 3 级：第 4 级子类只在「子类」下拉里出现，避免父子重复；
    // 一级里只有可选的叶子（有模板的根，如半成品/成品）直接出现，有子类的一级父类不出现。
    if (level === 1) return !!c.selectable
    return (level === 2 || level === 3) && (c.selectable || hasChildren(c.categoryId))
  })
)
const subCategoryOptions = computed(() =>
  parentCategoryId.value == null
    ? []
    : categories.value.filter((c) => c.parentId === parentCategoryId.value && c.selectable)
)
/** 选品类：有子类则等子类再加载模板，没有子类就直接按叶子加载。 */
async function selectParentCategory(id: number) {
  parentCategoryId.value = id
  if (hasChildren(id)) {
    categoryRequest++
    modelRequest++
    configuration.value = undefined
    requiredFields.value = undefined
    configurationLoading.value = false
    form.categoryId = null
    form.attributeJson = {}
    return
  }
  await selectCategory(id)
}
const materialOptions = computed(() =>
  (dictionaries.value.material_meta || []).filter((o) =>
    configuration.value?.schema.meta_options.includes(o.code)
  )
)
/** 仅控制表单显示与草稿同步，最终落值由后端按模板确定。 */
const categoryMaterialMeta = computed(() => {
  if (presetMaterialMeta.value) return null
  if (props.materialId || form.materialId) return null
  const schema = configuration.value?.schema
  return schema?.meta_required === true &&
    schema.meta_options.length === 1 &&
    schema.default_meta === schema.meta_options[0]
    ? schema.default_meta
    : null
})
watch(
  () => [categoryMaterialMeta.value, form.materialMeta, presetMaterialMeta.value],
  () => {
    if (presetMaterialMeta.value) {
      if (form.materialMeta !== presetMaterialMeta.value) form.materialMeta = presetMaterialMeta.value
      return
    }
    if (categoryMaterialMeta.value) form.materialMeta = categoryMaterialMeta.value
  }
)
/** 型号预览只用于新建；手改后停止同步，异步旧响应不能覆盖手改或新会话。 */
const modelManual = ref(false)
/** 最近一次按规则生成的型号：「撤销手改」的本地回退点（新建态）。 */
const modelAutoValue = ref('')
/** 打开弹窗时的原型号：「撤销修改」的回退点（编辑态）。 */
const modelBaseline = ref('')
const modelHint = computed(() => {
  if (modelManual.value) return '已手动修改，型号不再自动同步。'
  if (props.materialId || form.materialId)
    return '保留现有型号；修改其他资料不会自动重生成，可直接修改型号。'
  return configuration.value?.schema.model_pattern?.fields.length
    ? '按当前品类规则自动生成，也可直接修改。'
    : '该品类未配置型号生成规则，请直接填写。'
})
const modelDuplicate = ref<{ materialCode?: string } | null>(null)
const modelPatternFields = computed(() => isQuickInk.value ? [] : configuration.value?.schema.model_pattern?.fields || [])
const modelBasisText = computed(() => {
  if (!modelPatternFields.value.length) return ''
  const prefix = configuration.value?.category?.modelPrefix || ''
  return [prefix ? '前缀 ' + prefix : '', modelPatternFields.value.join(' + ')]
    .filter(Boolean)
    .join('，')
})
const canRegenerateModel = computed(() => canEditMaterial.value)
/** 只有新建态能「恢复自动生成」：编辑态永不自动重算，避免历史型号被悄悄改掉。 */
const canRestoreAutoModel = computed(() => !form.materialId && modelPatternFields.value.length > 0)
/** 撤销入口只在「当前值与回退点不同」时出现，避免无意义的按钮。 */
const canRevertModel = computed(() => {
  const baseline = form.materialId ? modelBaseline.value : modelAutoValue.value
  return !!baseline && form.model !== baseline
})
/** 恢复按规则生成：回到自动同步并立即按当前资料重算（无二次确认）。 */
async function restoreAutoModel() {
  if (!canRestoreAutoModel.value) return
  modelManual.value = false
  modelDuplicate.value = null
  modelRequest++
  if (!(await refreshModel(true))) return
  void onModelBlur()
}
/** 撤销手改：只回退到回退点，不请求规则接口（程序赋值不触发 blur，需主动查重）。 */
function revertModel() {
  const baseline = form.materialId ? modelBaseline.value : modelAutoValue.value
  if (!baseline) return
  modelRequest++
  form.model = baseline
  modelDuplicate.value = null
  if (!form.materialId) modelManual.value = false
  void onModelBlur()
}
async function onModelBlur() {
  const value = form.model.trim()
  if (!value) {
    modelDuplicate.value = null
    return
  }
  try {
    const response = await materialMasterApi.checkModel(value, form.materialId)
    modelDuplicate.value = response.data || null
  } catch {
    modelDuplicate.value = null
  }
}
async function regenerateModel() {
  if (!canEditMaterial.value || saving.value || configurationLoading.value || loadError.value)
    return
  if (!modelPatternFields.value.length) {
    ElMessage.info(form.categoryId ? '该品类未配置型号规则，请手工填写型号' : '请先选择品类')
    return
  }
  if (form.materialId) {
    try {
      await ElMessageBox.confirm(
        '按当前品类型号规则重算型号？保存后仍会校验唯一性。',
        '按规则重算型号',
        { type: 'warning' }
      )
    } catch {
      return
    }
  }
  modelManual.value = false
  modelDuplicate.value = null
  try {
    await refreshModel(true)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '型号生成失败')
  }
}
function goNamingRule() {
  router.push('/inventory/material-admin/naming-rule')
}
let modelRequest = 0
let namingRequest = 0
let modelTimer: ReturnType<typeof setTimeout> | undefined
function onModelInput() {
  modelManual.value = true
  modelRequest++
}
function modelDraft() {
  return {
    materialId: form.materialId,
    measurementPolicy: form.measurementPolicy,
    materialMeta: form.materialMeta,
    materialForm: form.materialForm,
    unit: form.unit,
    brand: form.brand,
    color: serializeMaterialColors(form.color, dictionaries.value.color),
    widthMm: form.widthMm,
    lengthMm: form.lengthMm,
    thicknessMm: form.thicknessMm,
    grammage: form.grammage,
    attributeJson: form.attributeJson,
    supplierId: form.supplierId,
    supplierName: form.supplierName,
    isCustomerSupplied: form.isCustomerSupplied,
    isSample: form.isSample,
  }
}
async function refreshModel(force = false) {
  if (isQuickInk.value) return true
  if (measurementPolicyError(form.measurementPolicy)) return false
  if (
    (!force && (props.materialId || form.materialId)) ||
    (!force && modelManual.value) ||
    !form.categoryId ||
    !configuration.value?.schema.model_pattern?.fields.length
  )
    return true
  const request = ++modelRequest
  const currentSession = session
  const categoryId = form.categoryId
  const response = await materialMasterApi.renderModel(categoryId, modelDraft())
  if (
    request === modelRequest &&
    currentSession === session &&
    categoryId === form.categoryId &&
    (force || (!props.materialId && !form.materialId && !modelManual.value)) &&
    visible.value
  ) {
    form.model = response.data || ''
    modelAutoValue.value = form.model
    return true
  }
  return (
    currentSession === session &&
    categoryId === form.categoryId &&
    visible.value &&
    modelManual.value
  )
}
watch(
  () => [
    visible.value,
    loading.value,
    form.categoryId,
    JSON.stringify(modelDraft()),
    JSON.stringify(configuration.value?.schema.model_pattern),
  ],
  () => {
    modelRequest++
    if (modelTimer) clearTimeout(modelTimer)
    if (measurementPolicyError(form.measurementPolicy)) return
    if (!visible.value || loading.value || props.materialId || form.materialId || modelManual.value)
      return
    modelTimer = setTimeout(() => {
      void refreshModel().catch((error) =>
        ElMessage.error(error instanceof Error ? error.message : '型号生成失败')
      )
    }, 300)
  }
)
onBeforeUnmount(() => {
  referenceSearchRequest++
  referenceApplyRequest++
  modelRequest++
  if (modelTimer) clearTimeout(modelTimer)
  if (ruleTimer) clearTimeout(ruleTimer)
  namingRequest++
})
/** 规格模板生成结果（后端统一实现，dev-20261029-027） */
const specText = ref('')
const specificationPreview = computed(() => {
  if (configuration.value?.schema?.spec_pattern?.fields?.length) return specText.value
  const schema = configuration.value?.schema
  if (!schema?.fields.length) return ''
  const attributes = { ...form.attributeJson }
  delete attributes.thickness_mm
  const text = previewMasterSpecification(schema, attributes, {
    thickness: String(form.grammage ?? form.thicknessMm ?? ''),
  })
  const size = renderMaterialDimensions(
    dimensions.value,
    false,
    configuration.value?.schema.spec_pattern?.fields
  )
  return [text, size ? `尺寸:${size}` : ''].filter(Boolean).join('；')
})
/** 命名规则文本：字段名带各自 1 字符分隔符，便于操作员看懂当前规则 */
const nameRuleText = computed(() => {
  const pattern = configuration.value?.schema?.name_pattern
  if (!pattern || !pattern.fields?.length) return ''
  const labelOf = (key: string) => {
    const fixed: Record<string, string> = {
      brand: '品牌',
      model: '型号',
      color: '颜色',
      meta: '材质',
      form: '形态',
      unit: '单位',
      width: '宽',
      length: '长',
      thickness_mm: '厚',
      grammage: '克重',
    }
    return (
      fixed[key] || configuration.value?.schema?.fields?.find((f) => f.key === key)?.label || key
    )
  }
  return pattern.fields
    .map((key, index) => {
      const sep = pattern.separators?.[key] ?? (index === 0 ? '' : (pattern.separator ?? ' '))
      const token = sep === ' ' ? '␠' : sep
      return `${token}${labelOf(key)}`
    })
    .join(' ')
})

/** 按规则生成的名字（后端无状态渲染，单一实现） */
const ruleName = ref('')
let ruleTimer: ReturnType<typeof setTimeout> | undefined
watch(
  () => [
    form.categoryId,
    form.materialMeta,
    form.materialForm,
    form.model,
    form.color,
    form.brand,
    form.unit,
    JSON.stringify(form.measurementPolicy),
    form.widthMm,
    form.lengthMm,
    form.thicknessMm,
    form.grammage,
    JSON.stringify(form.attributeJson || {}),
    JSON.stringify(configuration.value?.schema.spec_pattern),
  ],
  () => {
    if (
      !form.categoryId ||
      (!configuration.value?.schema?.name_pattern &&
        !configuration.value?.schema?.spec_pattern?.fields.length)
    ) {
      ruleName.value = ''
      specText.value = ''
      return
    }
    if (measurementPolicyError(form.measurementPolicy)) {
      ruleName.value = ''
      specText.value = ''
      return
    }
    if (ruleTimer) clearTimeout(ruleTimer)
    ruleTimer = setTimeout(async () => {
      const request = ++namingRequest
      try {
        const draft = {
          materialId: form.materialId,
          measurementPolicy: form.measurementPolicy,
          materialMeta: form.materialMeta,
          materialForm: form.materialForm,
          model: form.model,
          color: serializeMaterialColors(form.color, dictionaries.value.color),
          brand: form.brand,
          unit: form.unit,
          widthMm: form.widthMm ?? null,
          lengthMm: form.lengthMm ?? null,
          thicknessMm: form.thicknessMm ?? null,
          grammage: form.grammage ?? null,
          attributeJson: form.attributeJson || {},
        }
        try {
          const specResponse = await materialMasterApi.renderSpec(form.categoryId!, draft)
          if (request === namingRequest) specText.value = specResponse.data || ''
        } catch {
          if (request === namingRequest) specText.value = ''
        }
        if (request !== namingRequest) return
        if (configuration.value?.schema.name_pattern) {
          const response = await materialMasterApi.renderNaming(form.categoryId!, draft)
          if (request === namingRequest) ruleName.value = response.data || ''
        } else ruleName.value = ''
      } catch {
        ruleName.value = ''
      }
    }, 300)
  },
  { immediate: true }
)
const materialLabel = computed(
  () =>
    dictionaries.value.material_meta?.find((o) => o.code === form.materialMeta)?.label ||
    form.materialMeta ||
    ''
)

// 编辑回退到打开时名称；新增保留第一次手改前的名称和自动同步状态。
const nameBaseline = ref('')
const nameUndo = ref<{ value: string; manual: boolean } | null>(null)
function rememberName() {
  if (!form.materialId && !nameUndo.value)
    nameUndo.value = { value: form.materialName, manual: !!form.nameManual }
}
function onNameInput(value: string) {
  rememberName()
  form.nameManual = true
  form.materialName = value
}
/** 自动命名：优先按品类命名规则生成，未配置规则才回落旧逻辑（dev-20261029-026） */
const autoName = computed(() => ruleName.value || previewMasterName(form, dictionaries.value))
const nameRevertValue = computed(() =>
  form.materialId
    ? nameBaseline.value
    : nameUndo.value?.manual
      ? nameUndo.value.value
      : autoName.value
)
const canRevertName = computed(
  () => !!(form.materialId || nameUndo.value) && form.materialName !== nameRevertValue.value
)

function revertName() {
  const value = nameRevertValue.value
  // 历史名称必须原样保留，不能因当前规则不同而再次被自动命名覆盖。
  form.nameManual = form.materialId ? true : (nameUndo.value?.manual ?? false)
  form.materialName = value
  nameUndo.value = null
}

const hasNameRule = computed(() => !!configuration.value?.schema.name_pattern?.fields.length)
async function restoreAutoName() {
  if (!canEditMaterial.value || saving.value || configurationLoading.value || loadError.value)
    return
  if (!form.categoryId) return void ElMessage.info('请先选择品类')
  if (hasNameRule.value) {
    const currentSession = session
    const categoryId = form.categoryId
    try {
      const response = await materialMasterApi.renderNaming(categoryId, {
        ...modelDraft(),
        model: form.model,
      })
      if (currentSession !== session || categoryId !== form.categoryId || !visible.value) return
      ruleName.value = response.data || ''
    } catch (error) {
      return void ElMessage.error(error instanceof Error ? error.message : '名称生成失败')
    }
  } else {
    ElMessage.info('该品类未配置命名规则，使用默认命名方式；也可手工填写名称')
  }
  rememberName()
  form.nameManual = false
  form.materialName = autoName.value
}

// 未手动命名时随材料/型号/颜色/品牌实时同步（dev-20261024-004）
watch(
  () =>
    [
      form.materialMeta,
      form.model,
      form.color,
      form.brand,
      form.nameManual,
      autoName.value,
    ] as const,
  () => {
    if (!form.nameManual) form.materialName = autoName.value
  },
  { immediate: true }
)
type NumericKey =
  | 'safeStock'
  | 'maxStock'
  | 'reorderPoint'
  | 'standardPrice'
  | 'leadTime'
  | 'shelfLife'
  | 'expiryAlertDays'
const numericFields: { key: NumericKey; label: string; precision: number }[] = [
  { key: 'safeStock', label: '安全库存', precision: 4 },
  { key: 'maxStock', label: '最高库存', precision: 4 },
  { key: 'reorderPoint', label: '再订货点', precision: 4 },
  { key: 'standardPrice', label: '标准单价', precision: 4 },
  { key: 'leadTime', label: '采购周期(天)', precision: 0 },
  { key: 'shelfLife', label: '保质期(天)', precision: 0 },
  { key: 'expiryAlertDays', label: '预警天数', precision: 0 },
]

async function selectCategory(id: number) {
  const request = ++categoryRequest
  const currentSession = session
  const hadAttributes = Object.keys(form.attributeJson || {}).length > 0
  configuration.value = undefined
  requiredFields.value = undefined
  configurationLoading.value = true
  form.categoryId = id
  form.attributeJson = {}
  if (hadAttributes) ElMessage.info('已按新分类清理不适用的属性，请重新选择该分类的属性')
  try {
    const [response, requiredResponse] = await Promise.all([
      materialMasterApi.configuration(id),
      props.materialId || form.materialId
        ? Promise.resolve(null)
        : materialMasterApi.requiredFields(id),
    ])
    if (request !== categoryRequest || currentSession !== session) return
    if (!response.data) throw Error('品类模板加载失败')
    if (!props.materialId && !form.materialId && !requiredResponse?.data)
      throw Error('必填字段加载失败，请重新选择品类')
    requiredFields.value = requiredResponse?.data ?? undefined
    configuration.value = response.data
    changeMasterCategory(form, response.data)
    if (!colorMultiEnabled.value && form.color.length > 1) form.color = form.color.slice(0, 1)
    if (presetMaterialMeta.value) form.materialMeta = presetMaterialMeta.value
  } catch (error) {
    if (request === categoryRequest && currentSession === session)
      ElMessage.error(error instanceof Error ? error.message : '品类模板加载失败')
  } finally {
    if (request === categoryRequest && currentSession === session)
      configurationLoading.value = false
  }
}

function applyQuickInkDefaults(preservePricing = false) {
  if (!isQuickInk.value) return
  const priceUnit = preservePricing ? (form.measurementPolicy?.priceUnit || form.unit || 'G') : 'G'
  if (!['G', 'KG'].includes(priceUnit)) throw new Error('参考油墨的计价单位须为 G 或 KG，请选择其它档案')
  form.materialMeta = 'INK'
  form.unit = 'G'
  form.measurementPolicy = { physicalUnit: 'G', priceUnit,
    mode: priceUnit === 'KG' ? MeasurementModeEnum.GRAM_KILOGRAM.value : MeasurementModeEnum.SAME.value }
  form.widthMm = form.lengthMm = form.thicknessMm = form.grammage = form.thicknessTolerance = null
  form.defaultWarehouseId = undefined
  warehouseChoiceManual.value = false
  modelManual.value = true
  modelRequest++
}

async function initialize() {
  warehouseChoiceManual.value = false
  referenceSearchRequest++
  referenceApplyRequest++
  referenceMaterialId.value = null
  referenceCandidates.value = []
  referenceLoading.value = false
  referenceApplying.value = false
  sizeValid.value = true
  nameBaseline.value = ''
  nameUndo.value = null
  modelManual.value = false
  modelAutoValue.value = ''
  modelBaseline.value = ''
  modelRequest++
  if (modelTimer) clearTimeout(modelTimer)
  const currentSession = ++session
  categoryRequest++
  loading.value = true
  loadError.value = ''
  originalColorCount.value = 0
  configuration.value = undefined
  requiredFields.value = undefined
  configurationLoading.value = false
  Object.assign(form, emptyMasterForm(), emptyMaterialSize(), {
    materialId: undefined,
    materialCode: undefined,
    supplierId: null,
    defaultWarehouseId: null,
    defaultLocationId: null,
  })
  expanded.value = []
  quickMore.value = false
  copySourceName.value = ''
  parentCategoryId.value = null
  try {
    const [categoryResponse, dictResponse, tagResponse, detailResponse] = await Promise.all([
      materialMasterApi.categories(),
      materialMasterApi.dictionaries(),
      materialApi.getTags(),
      props.materialId
        ? (props.scope ? materialMasterApi.detail(props.materialId, props.scope) : materialMasterApi.detail(props.materialId))
        : props.copyFromId
          ? (props.scope ? materialMasterApi.detail(props.copyFromId, props.scope) : materialMasterApi.detail(props.copyFromId))
          : Promise.resolve(null),
    ])
    if (currentSession !== session) return
    categories.value = categoryResponse.data || []
    dictionaries.value = dictResponse.data || {}
    tags.value = tagResponse.data || []
    if (detailResponse?.data && !props.materialId && props.copyFromId) {
      const detail = detailResponse.data
      applyCopySource(form, detail)
      setLoadedColors(detail.material.color)
      warehouseChoiceManual.value = detail.material.defaultWarehouseId != null
      configuration.value = detail.configuration ?? undefined
      const requiredResponse = await materialMasterApi.requiredFields(form.categoryId!)
      if (currentSession !== session) return
      requiredFields.value = requiredResponse.data ?? undefined
      copySourceName.value = detail.material.materialName || ''
    } else if (detailResponse?.data) {
      const detail = detailResponse.data
      const material = detail.material
      for (const key of Object.keys(form) as (keyof MaterialMasterForm)[]) {
        if (key in material)
          Object.assign(form, { [key]: material[key as keyof typeof material] ?? form[key] })
      }
      form.measurementPolicy = readMeasurementPolicy(material.measurementPolicyJson)
      form.materialId = material.materialId
      form.materialCode = material.materialCode
      form.materialName = material.materialName || ''
      nameBaseline.value = form.materialName
      // 历史名称无论是否碰巧等于默认生成值，都须显式点击后才重算。
      form.nameManual = true
      form.attributeJson = detail.attributes
      delete form.attributeJson.thickness_mm
      form.tagIds = detail.tags.flatMap((tag) => (tag.tagId == null ? [] : [tag.tagId]))
      setLoadedColors(material.color, true)
      configuration.value = detail.configuration ?? undefined
      if (!detail.configuration) form.categoryId = null
      modelBaseline.value = form.model || ''
    } else if (props.presetData) {
      if (props.presetData.materialName) {
        form.materialName = props.presetData.materialName
        form.nameManual = true
      }
      form.unit = props.presetData.unit || ''
      form.supplierName = props.presetData.supplierName || ''
      if (props.presetData.supplierId != null) form.supplierId = Number(props.presetData.supplierId)
      if (props.presetData.materialMeta) form.materialMeta = props.presetData.materialMeta.trim()
      // 只解析 BOM 行中可明确识别的简单尺寸；复杂规格保留原文，不猜属性。
      applySimplePresetDimensions()
    }
    // 油墨原料新建：未显式带单位时默认克（G），单位扩展仍以后端单位字典为准。
    if (!detailResponse?.data && props.scope === 'INK' && !form.unit) {
      form.unit = 'G'
    }
    if (isQuickInk.value) {
      if (!detailResponse?.data) {
        const inkCategory = categories.value.find(category => category.categoryCode === 'RAW_INK' && category.selectable)
        if (!inkCategory) throw new Error('未找到启用的油墨末级分类模板，请维护品类后重试')
        await selectCategory(inkCategory.categoryId)
        if (!configuration.value) throw new Error('油墨分类模板读取失败，请重试')
      }
      applyQuickInkDefaults(!!detailResponse?.data)
    }
    // 编辑和复制共用回显口径，不触发品类切换以免清空带入的属性。
    const self = categories.value.find((c) => c.categoryId === form.categoryId)
    parentCategoryId.value =
      self?.parentId != null && hasChildren(self.parentId)
        ? self.parentId
        : (form.categoryId ?? null)
  } catch (error) {
    if (currentSession === session)
      loadError.value = error instanceof Error ? error.message : '物料数据加载失败，请关闭后重试'
  } finally {
    if (currentSession === session) loading.value = false
  }
}

async function save() {
  if (!form.categoryId)
    return void ElMessage.warning(parentCategoryId.value != null ? '请选择子类' : '请选择品类')
  if (!sizeValid.value) return void ElMessage.warning('请先修正尺寸')
  if (form.grammage && form.thicknessMm != null)
    return void ElMessage.warning('克重与厚度只能选一种口径，请清掉尺寸里的厚度')
  if (
    saving.value ||
    !configuration.value ||
    loadError.value ||
    loading.value ||
    configurationLoading.value
  )
    return
  // 保存前刷新尚未手改的型号，避免在 300ms 预览防抖窗口内提交旧值。
  saving.value = true
  try {
    if (modelTimer) clearTimeout(modelTimer)
    if (!(await refreshModel())) return void ElMessage.warning('物料信息已变化，请重试保存')
    if (
      !form.materialId &&
      configuration.value.schema.model_pattern?.fields.length &&
      !form.nameManual &&
      configuration.value.schema.name_pattern
    ) {
      const response = await materialMasterApi.renderNaming(form.categoryId, {
        ...modelDraft(),
        model: form.model,
      })
      ruleName.value = response.data || ''
    }
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '型号预览失败，请重试')
    return
  } finally {
    saving.value = false
  }
  const finalName =
    (form.nameManual ? '' : ruleName.value || '').trim() ||
    effectiveMasterName(form, dictionaries.value).trim()
  if (!finalName) return void ElMessage.warning('请填写名称，或先选择材料/型号/颜色自动生成')
  if (!form.unit && !form.measurementPolicy)
    return void ElMessage.warning('请选择库存单位或配置双单位')
  if (!props.materialId && !form.materialId) {
    if (!requiredFields.value) return void ElMessage.warning('必填字段尚未加载，请重新选择品类')
    const values: Record<Exclude<MaterialRequiredFieldKey, 'material_grade'>, string> = {
      model: form.model,
      color: form.color.length ? form.color.join('+') : '',
      specification: '',
      brand: form.brand,
    }
    if (commonFieldRequired('specification')) {
      // 保存前取当前草稿的后端规格，避免防抖中的旧预览导致误报。
      saving.value = true
      try {
        const response = await materialMasterApi.renderSpec(form.categoryId, {
          ...form,
          color: serializeMaterialColors(form.color, dictionaries.value.color),
        })
        values.specification = response.data || ''
      } catch (error) {
        ElMessage.error(error instanceof Error ? error.message : '规格预览失败，请重试')
        return
      } finally {
        saving.value = false
      }
    }
    const labels: Record<Exclude<MaterialRequiredFieldKey, 'material_grade'>, string> = {
      model: '型号',
      color: '颜色',
      specification: '规格',
      brand: '品牌',
    }
    const missingField = (Object.keys(labels) as (keyof typeof labels)[]).find(
      (key) => commonFieldRequired(key) && !values[key]?.trim()
    )
    if (missingField)
      return void ElMessage.warning(
        `${labels[missingField]}不能为空（${configuration.value.category.categoryName} 必填）`
      )
  }
  const missing = configuration.value.schema.fields.find(
    (f) =>
      f.required &&
      f.key !== 'thickness_mm' &&
      attributeVisible(f, form.attributeJson) &&
      (form.attributeJson[f.key] == null ||
        form.attributeJson[f.key] === '' ||
        (Array.isArray(form.attributeJson[f.key]) &&
          !(form.attributeJson[f.key] as string[]).length))
  )
  if (missing) return void ElMessage.warning(`请填写${missing.label}`)
  // 入口预设材质最终兜底，避免异步/遗留赋值导致新建物料落成其它材质。
  if (presetMaterialMeta.value) form.materialMeta = presetMaterialMeta.value
  saving.value = true
  try {
    const { size: _size, nameManual: _nameManual, defaultWarehouseId, ...fields } = form
    const payload = {
      ...fields,
      color: serializeMaterialColors(form.color, dictionaries.value.color),
      ...(defaultWarehouseId == null ? {} : { defaultWarehouseId }),
      materialName: finalName,
      attributeJson: pruneAttributes(configuration.value.schema, form.attributeJson),
      fromBom: props.fromBom === true,
      inkQuickCreate: isQuickInk.value,
    }
    delete payload.attributeJson.thickness_mm
    let response
    let syncedReferences = false
    try {
      response = props.scope
        ? await materialMasterApi.save(payload, props.scope)
        : await materialMasterApi.save(payload)
    } catch (error) {
      const message = error instanceof Error ? error.message : ''
      if (!message.includes('需确认同步更新 BOM 行单位')) throw error
      await ElMessageBox.confirm(message, '修改库存单位确认', {
        confirmButtonText: '同步更新引用并保存',
        cancelButtonText: '取消',
        type: 'warning',
      })
      const synced = { ...payload, syncReferences: true }
      syncedReferences = true
      response = props.scope
        ? await materialMasterApi.save(synced, props.scope)
        : await materialMasterApi.save(synced)
    }
    if (!response.data?.materialId) throw Error('保存响应缺少物料信息')
    ElMessage.success('物料保存成功' + (syncedReferences ? '；BOM 行单位已同步，数量请复核' : ''))
    visible.value = false
    emit('success', response.data)
  } catch (error) {
    if (error === 'cancel') return
    ElMessage.error(error instanceof Error ? error.message : '物料保存失败')
  } finally {
    saving.value = false
  }
}

watch(
  () => [props.modelValue, props.materialId, props.copyFromId] as const,
  ([open]) => {
    if (open) void initialize()
    else {
      session++
      categoryRequest++
      referenceSearchRequest++
      referenceApplyRequest++
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.el-collapse {
  margin-bottom: 18px;
}
.master-layout {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.master-form {
  width: 100%;
}
.master-fields {
  flex: 1 1 auto;
  min-width: 0;
}
.master-preview {
  flex: 0 0 340px;
  box-sizing: border-box;
  position: sticky;
  top: 12px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 12px;
  background: #fafcff;
}
.preview-title {
  font-weight: 600;
  margin-bottom: 10px;
}
.preview-block {
  margin-bottom: 12px;
}
.preview-label {
  font-size: 12px;
  color: #909399;
  margin-bottom: 4px;
}
.preview-value {
  font-size: 14px;
  color: #303133;
  word-break: break-all;
  line-height: 1.5;
}
.preview-sub {
  font-size: 12px;
  color: #606266;
}
.preview-tag {
  display: inline-block;
  margin-top: 4px;
  font-size: 11px;
  color: #e6a23c;
}
.preview-note {
  font-size: 12px;
  color: #606266;
  line-height: 1.6;
}
.result-intro {
  margin-bottom: 16px;
}
.rule-details {
  width: 100%;
  margin-top: 8px;
}
.rule-details summary {
  cursor: pointer;
  font-size: 12px;
  color: #606266;
}
.specification-result {
  width: 100%;
}
@media (max-width: 1000px) {
  .master-layout {
    flex-direction: column;
  }
  .master-fields,
  .master-preview {
    width: 100%;
    box-sizing: border-box;
  }
  .master-preview {
    flex: none;
    position: static;
  }
}
@media (max-width: 600px) {
  .master-fields :deep(.el-col) {
    flex: 0 0 100%;
    max-width: 100%;
  }
}
.model-duplicate {
  color: var(--el-color-danger);
}

.field-hint {
  margin-top: 4px;
  font-size: 12px;
  color: #909399;
}
.field-hint.manual {
  color: #e6a23c;
}
.model-restore {
  display: flex;
  gap: 12px;
  margin-top: 2px;
}
.ink-default-hint { margin-left: 12px; color: var(--el-text-color-secondary); font-size: 12px; }
.ink-more-toggle { margin: 0 0 12px; }
</style>
