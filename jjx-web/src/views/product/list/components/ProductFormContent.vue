<template>
  <el-form ref="formRef" :model="formData" :rules="rules" label-width="120px" class="product-form">
    <!-- ==================== 基本信息 ==================== -->
    <el-divider content-position="left">基本信息</el-divider>

    <el-row :gutter="20">
      <!-- <el-col :span="12">
        <el-form-item label="产品分类" prop="categoryId" required>
          <el-cascader
            v-model="formData.categoryId"
            :options="categoryTree"
            :props="cascaderProps"
            placeholder="请选择产品分类"
            clearable
            filterable
            style="width: 100%"
            @change="handleCategoryChange(formData.categoryId)"
          >
            <template #default="{ data }">
              <span>{{ data.categoryName }}</span>
              <span v-if="data.categoryCode" class="option-code"> ({{ data.categoryCode }}) </span>
            </template>
          </el-cascader>
          <div class="form-tip">支持分类编码/名称搜索，选择后自动生成产品编码</div>
        </el-form-item>
      </el-col> -->
      <el-col :span="24">
        <el-form-item label="客户" prop="codeCustomerId" required>
          <CustomerSelector
            :disabled="props.mode === 'draft'"
            :model-value="formData.codeCustomerId ?? null"
            value-type="customerId"
            placeholder="请选择客户"
            @update:model-value="
              (val: any) => {
                formData.codeCustomerId = val ?? undefined
              }
            "
            @change="handleCustomerChange"
          />
        </el-form-item>
      </el-col>
      <el-col :span="12">
        <el-form-item label="客户物料号" prop="customerMaterialNo">
          <el-input v-model="formData.customerMaterialNo" maxlength="100" placeholder="在产品档案维护，订单只读带入" />
        </el-form-item>
      </el-col>
    </el-row>

    <!-- 编码构成要素（客户选择 + 公共编码生成组件 2026-08-12；序号格在组件里，2026-09-30 dev-20260930-011） -->
    <el-row :gutter="20"> </el-row>
    <ProductCodeGenerator
      ref="codeGenRef"
      :customer-short="selectedCustomerShortName"
      :fetch-serial="fetchProductSerial"
      v-model:state="codeState"
      :emit-params="true"
      v-model:params="codeParams"
      hide-short-name
      :serial-editable="props.mode !== 'draft' && !isEdit"
      :hide-generate="props.mode === 'draft'"
      @change="onCodeChange"
    />

    <el-form-item v-if="props.mode === 'draft'" label="锁定序号">
      <el-input v-model="lockedSerial" maxlength="4" placeholder="留空自动预览；手填即锁定" @blur="previewDraftSerial">
        <template #append><el-button @click="previewDraftSerial">取号</el-button></template>
      </el-input>
      <div class="form-tip">上方序号为显示预览；保存时重新分配真实号。手填锁定号将在确认和保存时校验。</div>
      <div v-if="codeError" class="form-tip is-error">{{ codeError }}</div>
    </el-form-item>

    <el-form-item label="机种号">
      <el-input :model-value="parseProductCode(formData.productCode)?.machineModel || ''" readonly placeholder="由产品编码派生" />
    </el-form-item>
    <!-- 产品编码由后端保存时生成（dev-20260918）：表单不显示，创建成功后提示里给出 -->
    <el-row :gutter="20">
      <el-col :span="12">
        <el-form-item label="产品名称" prop="productName">
          <el-input v-model="formData.productName" placeholder="留空默认等于产品编码" />
        </el-form-item>
      </el-col>
    </el-row>

    <!-- ==================== 订货与交期 ==================== -->
    <el-divider content-position="left">订货与交期</el-divider>

    <el-row :gutter="20">
      <el-col :span="12">
        <el-form-item label="最小起订量">
          <el-input-number
            v-model="formData.minOrderQty"
            :min="1"
            placeholder="最小起订量"
            style="width: 100%"
          />
        </el-form-item>
      </el-col>
      <el-col :span="12">
        <el-form-item label="标准交期(天)">
          <el-input-number
            v-model="formData.leadTime"
            :min="1"
            placeholder="标准交期"
            style="width: 100%"
          />
        </el-form-item>
      </el-col>
    </el-row>

    <el-row :gutter="20">
      <el-col :span="24">
        <el-form-item label="备注" prop="remark">
          <el-input v-model="formData.remark" placeholder="请输入备注" type="textarea" />
        </el-form-item>
      </el-col>
    </el-row>
  </el-form>
</template>

<script setup lang="ts">
import { ref, computed, reactive, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { productApi } from '@/api/product'
import type {
  ProductVo,
  ProductFormData,
  CategoryTree,
  RoutingSimpleVo,
  UnitVo,
} from '@/types/product'
import type { BomSimpleVo } from '@/types/product/bom'
import type { CustomerSearchVO } from '@/types/sales/customer'

const props = defineProps<{
  productId?: number
  mode?: 'persist' | 'draft'
  customerId?: number
  customerShortName?: string
  initialDraft?: Partial<ProductFormData> & Partial<ProductCodeResult>
  serialRequests?: Array<string | undefined>
  serialIndex?: number
}>()

const emit = defineEmits<{
  success: []
  cancel: []
  'draft-confirm': [draft: ProductFormData & ProductCodeResult]
}>()

const isEdit = computed(() => !!props.productId)
const formRef = ref()
const submitting = ref(false)
const generatingCode = ref(false)
const codeError = ref('')
const lockedSerial = ref('')

// 辅助数据
const categoryTree = ref<CategoryTree[]>([])
const bomList = ref<BomSimpleVo[]>([])
const routingList = ref<RoutingSimpleVo[]>([])
const unitList = ref<UnitVo[]>([])

// 客户数据
const selectedCustomerShortName = ref('')
const selectedCustomer = ref<CustomerSearchVO | null>(null)

// 选中的对象
const selectedBom = ref<BomSimpleVo | null>(null)
const selectedRouting = ref<RoutingSimpleVo | null>(null)

// 编码结构要素已收敛到公共组件 codeState（2026-08-12）

// 规格参数
const specData = reactive({
  length: 0,
  width: 0,
  height: 0,
  unit: 'mm',
  keyCount: 0,
  hasBacklight: false,
  ipGrade: '',
})

// 表单数据
const formData = reactive<Partial<ProductFormData>>({
  productCode: '',
  productName: '',
  customerMaterialNo: '',
  categoryId: undefined,
  productStatus: 1,
  unit: 'PCS',
  minOrderQty: 1,
  leadTime: 15,
  remark: '',
  currentBomId: undefined,
  currentRouteId: undefined,
  // 编码结构字段
  codeCustomerId: undefined,
  codeSerialNo: '',
})

// 客户简称显示
// 编码生成器（公共组件 2026-08-12）
import ProductCodeGenerator from '@/components/ProductCodeGenerator/index.vue'
import type { ProductCodeState, ProductCodeResult } from '@/composables/useProductCode'
import { composeProductCode, parseProductCode } from '@/composables/useProductCode'
const codeGenRef = ref<InstanceType<typeof ProductCodeGenerator>>()
const codeState = ref<ProductCodeState>({
  serialNo: '',
  panelType: '',
  panelFeature: '',
  circuitType: '',
  circuitFeature: '',
})
const codeParams = ref<ProductCodeResult | null>(null)

// 编码生成回调：同步流水号/产品编码/错误提示
function onCodeChange(data: string | ProductCodeResult) {
  const result = typeof data === 'string' ? null : data
  formData.codeSerialNo = codeState.value.serialNo
  if (result) {
    formData.productCode = result.productCode
    codeError.value = ''
  } else {
    formData.productCode = ''
    codeError.value = '请完整选择面板结构/特征、线路类型/特征'
  }
}

// 级联选择器配置
const cascaderProps = {
  value: 'categoryId',
  label: 'categoryName',
  children: 'children',
  emitPath: false,
  checkStrictly: true,
}

// 表单验证规则
const rules = {
  categoryId: [{ required: true, message: '请选择产品分类', trigger: 'change' }],
  productCode: [
    { required: true, message: '请生成产品编码', trigger: 'blur' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        callback(parseProductCode(value) ? undefined : new Error('编码格式不正确，请重新生成'))
      },
      trigger: 'blur',
    },
  ],
  codeCustomerId: [{ required: true, message: '请选择客户', trigger: 'change' }],
  codeSerialNo: [
    { required: true, message: '请点「取号」自动取号，或手填 1~4 位序号', trigger: 'change' },
    {
      pattern: /^\d{3,4}$/,
      message: '序号只能是 3~4 位数字（1~2 位会自动补 0，超过 999 用 4 位）',
      trigger: 'blur',
    },
  ],
}

// 客户选择变化 - 生成流水号（公共组件自动取号，2026-08-12）
const handleCustomerChange = async (
  value: number | string | null,
  customer: CustomerSearchVO | null
) => {
  if (!value || !customer) {
    formData.codeSerialNo = ''
    formData.customerId = undefined
    formData.customerName = ''
    selectedCustomer.value = null
    selectedCustomerShortName.value = ''
    codeState.value = {
      serialNo: '',
      panelType: '',
      panelFeature: '',
      circuitType: '',
      circuitFeature: '',
    }
    return
  }

  // 保存选中的客户对象（2026-08-10：同时写入 customerId/customerName 落库关联）
  selectedCustomer.value = customer
  selectedCustomerShortName.value = customer.customerShortName || ''
  formData.customerId = customer.customerId
  formData.customerName = customer.customerName

  // 取流水号 + 拼码（组件 fetchSerial 按客户ID调用后端）
  codeGenRef.value?.generate()
}

// 产品表单专用取流水号：按客户ID（保持原有接口）
async function fetchProductSerial(short: string) {
  if (!formData.codeCustomerId) return '001'
  try {
    const res: any = await productApi.generateSerialNo(formData.codeCustomerId)
    return res?.data || '001'
  } catch {
    return '001'
  }
}

async function refreshDraftSerial() {
  if (!props.customerId) throw new Error('请先选择客户')
  const serials = [...(props.serialRequests || [])]
  const index = props.serialIndex ?? serials.length
  serials[index] = lockedSerial.value.trim()
  const res = await productApi.previewOrderSerials(props.customerId, serials)
  const serial = res.data?.[index]
  if (!serial) throw new Error('未取得产品预览序号，请重试')
  codeState.value = { ...codeState.value, serialNo: serial }
  const code = composeProductCode(selectedCustomerShortName.value, codeState.value)
  if (code) onCodeChange(code)
}

async function previewDraftSerial() {
  try {
    await refreshDraftSerial()
    codeError.value = ''
  } catch (error: any) {
    codeError.value = error?.message || '产品取号失败'
    codeState.value = { ...codeState.value, serialNo: '' }
    formData.productCode = ''
    ElMessage.error(codeError.value)
  }
}

// 获取分类树
const loadCategoryTree = async () => {
  const res = await productApi.category.getProductCategoryTree()
  categoryTree.value = res.data || []
}

// 从产品编码反解编码构成要素（编辑回显）
// 口径统一在 useProductCode.parseProductCode（2026-09-30 dev-20260930-011）：右起 4 位=结构位，其左连续数字=序号(3~4位)
function parseCodeElements(code?: string | null) {
  const parsed = parseProductCode(code)
  // 编辑沿用原编码前缀，不依赖客户选择框的用户变更事件，也不重新取号。
  selectedCustomerShortName.value = parsed?.customerShort || ''
  codeState.value = {
    serialNo: parsed?.serialNo || '',
    panelType: parsed?.panelType || '',
    panelFeature: parsed?.panelFeature || '',
    circuitType: parsed?.circuitType || '',
    circuitFeature: parsed?.circuitFeature || '',
  }
  formData.codeSerialNo = parsed?.serialNo || ''
}

// 加载产品详情
const loadProductDetail = async () => {
  if (!props.productId) return
  const res = await productApi.info(props.productId)
  const data = res.data
  Object.assign(formData, data)

  // dev-20261019-005：产品类型（成品/样品）已无业务意义，表单不再展示/提交该字段；
  // 编辑回显的值原样保留在 formData，仅提交前剔除，避免改写历史数据（新增落列默认 '1'）。

  // 2026-08-10：编辑回显客户（CustomerSelector 用 codeCustomerId 显示，自动加载客户名）
  if (data.customerId) {
    formData.codeCustomerId = data.customerId
  }

  // 2026-08-10：从产品编码反解编码构成要素（面板/线路/流水号），编码=简称(1-3)+流水(3)+面板结构(1)+面板特征(1)+线路类型(1)+线路特征(1)
  parseCodeElements(data.productCode)

  // 解析规格参数
  if (data.specJson) {
    try {
      const spec = JSON.parse(data.specJson)
      Object.assign(specData, spec)
    } catch (e) {}
  }

  // 设置选中项
  if (formData.currentBomId) {
    selectedBom.value = bomList.value.find((b) => b.bomId === formData.currentBomId) || null
  }
  if (formData.currentRouteId) {
    selectedRouting.value =
      routingList.value.find((r) => r.routingId === formData.currentRouteId) || null
  }
}

// 分类变化时自动生成编码
const handleCategoryChange = (categoryId?: number) => {
  // 分类变化不再自动生成编码，编码由结构要素决定
}

// 提交表单
const handleSubmit = async () => {
  if (submitting.value) return
  // 每次确认重新读档案校验锁定号，不能仅依赖打开弹窗时的预览。
  if (props.mode === 'draft') {
    try { await refreshDraftSerial() }
    catch (error: any) {
      codeError.value = error?.message || '产品序号校验失败'
      ElMessage.error(codeError.value)
      throw error
    }
  }
  if (!formData.productName?.trim()) formData.productName = formData.productCode || ''
  try {
    await formRef.value?.validate()
  } catch {
    // 验证失败，抛出异常让父组件知道
    throw new Error('表单验证失败')
  }

  // 新增：产品编码由后端生成，需先备齐构成要素（客户 + 四选）
  if (!isEdit.value) {
    if (!formData.codeCustomerId) {
      ElMessage.error('请选择客户（产品编码需要客户简称）')
      throw new Error('缺少客户')
    }
    if (
      !codeState.value.panelType ||
      !codeState.value.panelFeature ||
      !codeState.value.circuitType ||
      !codeState.value.circuitFeature
    ) {
      ElMessage.error('请完整选择面板结构/特征、线路类型/特征')
      throw new Error('编码要素不完整')
    }
  }

  if (isEdit.value) {
    const result = composeProductCode(selectedCustomerShortName.value, codeState.value)
    if (!result) {
      ElMessage.error('请完整选择面板结构/特征、线路类型/特征，并确认原产品编码有效')
      throw new Error('编码要素不完整')
    }
    // 保存前直接计算，防止响应式回调未执行或要素缺失时沿用旧编码。
    onCodeChange(result)
  }

  // 组装规格参数JSON
  const specJson = JSON.stringify(specData)
  // 新增不提交产品编码（后端按规则生成）；只把构成要素带上
  const submitData: any = {
    ...formData,
    specJson,
    panelType: codeState.value.panelType,
    panelFeature: codeState.value.panelFeature,
    circuitType: codeState.value.circuitType,
    circuitFeature: codeState.value.circuitFeature,
  }
  // dev-20261019-005：产品类型不再随表单提交（新增/编辑/订单草稿都不带）。
  // 后端编辑 null 跳过不改原值；新增由 product_type 列默认值 '1' 落库。
  delete submitData.productType
  if (props.mode === 'draft') {
    const code = composeProductCode(selectedCustomerShortName.value, codeState.value)
    if (!code || !props.customerId || formData.codeCustomerId !== props.customerId) {
      throw new Error('请检查客户和产品编码')
    }
    emit('draft-confirm', { ...submitData, ...code, serialNo: lockedSerial.value.trim() ? code.serialNo : '', customerId: props.customerId })
    return
  }
  // 详情可能带回价格，普通产品编辑始终不提交这两个字段。
  delete submitData.basePrice
  delete submitData.costPrice
  if (!isEdit.value) {
    delete submitData.productCode
    // dev-20260929-028：把序号带给后端拼码（后端不再只按最大值自动取号）
    submitData.serialNo = codeState.value.serialNo || undefined
  }

  submitting.value = true
  try {
    if (isEdit.value) {
      await productApi.edit(submitData as ProductFormData)
      ElMessage.success('更新成功')
    } else {
      const res: any = await productApi.add(submitData as ProductFormData)
      let code = ''
      try {
        const id = res?.data
        if (id) {
          const info: any = await productApi.info(id)
          code = info?.data?.productCode || ''
        }
      } catch {
        code = ''
      }
      ElMessage.success(code ? `创建成功，产品编码：${code}` : '创建成功')
    }
    emit('success')
  } finally {
    submitting.value = false
  }
}

// 重置表单
const resetForm = () => {
  lockedSerial.value = ''
  Object.assign(formData, {
    productCode: '',
    productName: '',
    customerMaterialNo: '',
    categoryId: undefined,
    productStatus: 1,
    unit: 'PCS',
    minOrderQty: 1,
    leadTime: 15,
    remark: '',
    currentBomId: undefined,
    currentRouteId: undefined,
    codeCustomerId: undefined,
    codeSerialNo: '',
  })
  codeState.value = {
    serialNo: '',
    panelType: '',
    panelFeature: '',
    circuitType: '',
    circuitFeature: '',
  }
  codeParams.value = null
  selectedCustomer.value = null
  selectedCustomerShortName.value = ''
  Object.assign(specData, {
    length: 0,
    width: 0,
    height: 0,
    unit: 'mm',
    keyCount: 0,
    hasBacklight: false,
    ipGrade: '',
  })
  codeError.value = ''
  formRef.value?.resetFields()
}

// 初始化加载
const init = async () => {
  await loadCategoryTree()
  if (props.mode === 'draft') {
    Object.assign(formData, props.initialDraft || {}, {
      customerId: props.customerId,
      codeCustomerId: props.customerId,
    })
    selectedCustomerShortName.value = props.customerShortName || ''
    const draft = props.initialDraft
    lockedSerial.value = draft?.serialNo || ''
    if (draft) {
      codeState.value = {
        serialNo: draft.serialNo || '',
        panelType: draft.panelType || '',
        panelFeature: draft.panelFeature || '',
        circuitType: draft.circuitType || '',
        circuitFeature: draft.circuitFeature || '',
      }
      if (draft.specJson) {
        try {
          Object.assign(specData, JSON.parse(draft.specJson))
        } catch {
          /* 保留默认规格 */
        }
      }
    }
    await previewDraftSerial()
    return
  }
  if (isEdit.value) {
    await loadProductDetail()
  }
}

// 暴露方法和属性给父组件
defineExpose({
  formRef,
  formData,
  submitting,
  handleSubmit,
  resetForm,
  init,
  isEdit,
})

// 组件挂载时初始化
onMounted(() => {
  init()
})
</script>

<style scoped lang="scss">
.product-form {
  max-height: 70vh;
  overflow-y: auto;
  padding-right: 10px;

  .form-tip {
    font-size: 12px;
    color: #909399;
    margin-top: 4px;

    &.is-error {
      color: #f56c6c;
    }
  }

  .option-code {
    font-size: 12px;
    color: #909399;
    margin-left: 8px;
  }

  .select-option {
    display: flex;
    align-items: center;
    gap: 8px;
    width: 100%;

    .option-desc {
      font-size: 12px;
      color: #909399;
    }
  }

  .selected-info {
    margin-top: 8px;

    .bom-info,
    .routing-info {
      display: flex;
      align-items: center;
      gap: 16px;
      font-size: 13px;
    }
  }
}

:deep(.el-divider) {
  margin: 20px 0;
}

:deep(.el-form-item) {
  margin-bottom: 18px;
}

/* 编码结构卡片样式 */
.code-structure-card {
  margin-bottom: 18px;
  border: 1px solid #e4e7ed;

  :deep(.el-card__header) {
    padding: 10px 16px;
    background-color: #f5f7fa;
    border-bottom: 1px solid #e4e7ed;
  }

  .card-title {
    font-size: 14px;
    font-weight: 600;
    color: #303133;
  }

  :deep(.el-form-item) {
    margin-bottom: 0;
  }
}

/* 编码预览样式 */
.code-preview {
  display: flex;
  align-items: center;
  gap: 2px;
  font-size: 20px;
  font-weight: bold;
  font-family: 'Courier New', Courier, monospace;
  letter-spacing: 2px;

  .code-part {
    padding: 4px 6px;
    border-radius: 4px;

    &.customer {
      color: #409eff;
      background-color: #ecf5ff;
    }

    &.serial {
      color: #67c23a;
      background-color: #f0f9eb;
    }

    &.panel {
      color: #e6a23c;
      background-color: #fdf6ec;
    }

    &.circuit {
      color: #f56c6c;
      background-color: #fef0f0;
    }
  }
}
</style>
