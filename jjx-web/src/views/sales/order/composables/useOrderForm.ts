import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { debounce } from 'lodash-es'
import { orderApi } from '@/api/sales/order'
import type { OrderProductNumberResult } from '@/api/sales/order'
import { customerApi } from '@/api/sales/customer'
import { userApi } from '@/api/system/user'
import type { CustomerSearchVO } from '@/types/sales/customer'
import type { OrderAttachmentDTO, OrderFormData, OrderItem, UseOrderFormOptions } from '@/types/sales/order'
import { formatCurrency } from '@/utils/format'
import { productApi } from '@/api/product'
import type { ProductCodeResult } from '@/composables/useProductCode'
import { composeProductCode, parseProductCode } from '@/composables/useProductCode'
import { useDict } from '@/composables/useDict'
import { duplicateOrderProduct } from './orderProductRules'
import { firstFieldErrorMessage, toastOffset } from './orderFormFeedback'

/** 历史单金额保护基线（dev-20261008-015）：未确认时汇总冻结为原单值，取消改动即回退。 */
type ProtectedAmountBaseline = {
  taxRate: number
  shippingFee: number
  discountAmount: number
  subtotalAmount: number
  taxAmount: number
  totalAmount: number
  finalAmount: number
  items: OrderItem[]
}

/**
 * 随单附件入参（dev-20261016-073 / dev-20261018-018）：页面按「待保存队列」映射后传入，
 * 随订单保存一并提交；字段契约见 types/sales/order.ts 的 OrderAttachmentDTO。
 * 仅新增可选通道，不改既有调用语义（不传 = 现状）。
 */
type OrderAttachmentInput = OrderAttachmentDTO[]

/**
 * 订单金额口径（dev-20261019-020）：
 * - sales_order / sales_quotation 的金额与单价统一按人民币（CNY）存储：后端计算器不做换算，
 *   报价转订单只透传币种/汇率（QuotationServiceImpl 的既有口径：“订单金额仍为 CNY 口径，币种/汇率仅记录溯源”）。
 * - exchange_rate 方向：1 外币 = N 人民币；仅用于溯源和「折合原币」展示。
 * - 汇率缺失/非正时不得按 1 冒充：原币返回 null，由界面明确提示。
 * - 本文件只做展示换算，不写库、不改历史金额。
 */
export interface OrderMoneyView {
  currency: string
  cny: number
  original: number | null
  rateValid: boolean
}

/** 金额四舍五入到 2 位（HALF_UP）。 */
export function roundAmount(value: number): number {
  if (!Number.isFinite(value)) return 0
  return Math.round((value + Number.EPSILON) * 100) / 100
}

/** 同一金额的「人民币 + 折合原币」视图。 */
export function orderMoneyView(
  amount: number | string | null | undefined,
  currency?: string | null,
  exchangeRate?: number | string | null,
): OrderMoneyView {
  const cny = roundAmount(Number(amount ?? 0))
  const cur = String(currency || 'CNY').trim().toUpperCase() || 'CNY'
  if (cur === 'CNY') return { currency: 'CNY', cny, original: cny, rateValid: true }
  const rate = Number(exchangeRate)
  if (!Number.isFinite(rate) || rate <= 0) return { currency: cur, cny, original: null, rateValid: false }
  return { currency: cur, cny, original: roundAmount(cny / rate), rateValid: true }
}

export function formatAmount(value?: number | string | null): string {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  if (!Number.isFinite(n)) return '—'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

/** 人民币金额（系统金额字段口径）。 */
export function formatCny(view: OrderMoneyView): string {
  return `¥${formatAmount(view.cny)}`
}

/** 折合原币；人民币单直接显示人民币，外币单汇率缺失时明确提示。 */
export function formatOriginal(view: OrderMoneyView): string {
  if (view.currency === 'CNY') return `¥${formatAmount(view.cny)}`
  if (!view.rateValid || view.original == null) return '汇率缺失，无法折算原币'
  return `${view.currency} ${formatAmount(view.original)}`
}

/** 列表/详情的一行金额文案：人民币为主，外币单附折合原币。 */
export function moneyPair(
  amount: number | string | null | undefined,
  currency?: string | null,
  exchangeRate?: number | string | null,
): string {
  const view = orderMoneyView(amount, currency, exchangeRate)
  if (view.currency === 'CNY') return formatCny(view)
  return `${formatCny(view)}（${formatOriginal(view)}）`
}

export function useOrderForm(options: UseOrderFormOptions = {}) {
  const { isEdit = false, initialData = {} } = options

  // 表单引用
  const orderFormRef = ref<FormInstance>()

  // 加载状态
  const customerLoading = ref(false)
  const productLoading = ref(false)
  const submitting = ref(false)
  const loading = ref(false)
  const productNumberResults = ref<OrderProductNumberResult[]>([])

  // 选项数据
  const customerOptions = ref<Array<CustomerSearchVO>>([])
  const productOptions = ref<
    Array<{ productCode: string; productName: string; productId: number }>
  >([])

  // 产品搜索缓存
  const productSearchCache = ref<
    Map<
      string,
      {
        data: Array<{ productCode: string; productName: string; productId: number }>
        timestamp: number
      }
    >
  >(new Map())
  // 缓存有效期（5分钟）
  const CACHE_EXPIRY_TIME = 5 * 60 * 1000

  // 订单类型固定标准单（2026-08-11 简化：销售订单不再支持样品单，样品单走独立模块）
  // 销售负责人选项
  const salesPersonOptions = ref<Array<{ userId: number; nickName: string; userName: string }>>([])

  // 加载销售负责人列表（角色ID=4）
  const loadSalesPersons = async () => {
    try {
      // 2026-08-11 改为后端专用接口：按 role_key 前缀 sales 匹配（不依赖角色ID，角色重建不失效）
      const res = await userApi.salesPersons()
      if (res.code === 200 && res.data) {
        salesPersonOptions.value = res.data.map((user: any) => ({
          userId: user.userId,
          nickName: user.nickName || '',
          userName: user.userName,
        }))
      }
    } catch (error) {
      console.error('加载销售负责人失败:', error)
    }
  }

  // 销售负责人选择变化
  const salesPersonChanged = (userId: number) => {
    const selected = salesPersonOptions.value.find((item) => item.userId === userId)
    if (selected) {
      form.salesPersonName = selected.nickName
    }
  }

  // 字典选项
  const currencyOptions = ref([
    { value: 'CNY', label: '人民币' },
    { value: 'USD', label: '美元' },
    { value: 'EUR', label: '欧元' },
    { value: 'JPY', label: '日元' },
    { value: 'HKD', label: '港币' },
  ])

  const paymentTermsOptions = ref([
    { value: 'prepaid', label: '预付' },
    { value: 'cod', label: '货到付款' },
    { value: 'net30', label: '月结30天' },
    { value: 'net60', label: '月结60天' },
  ])

  // 运输方式统一取系统字典 sales_delivery_method（销售交货方式，与发货弹窗同一真源）
  // value 用 item_key（code 口径，兼容存量单 express/logistics/self_pickup）
  const { options: shippingMethodDict } = useDict('sales_delivery_method')
  const shippingMethodOptions = computed(() =>
    (shippingMethodDict.value || []).map((d) => ({
      value: d.itemKey,
      label: d.label || d.itemValue,
    })),
  )

  // 表单数据
  const form = reactive<OrderFormData>({
    orderId: undefined,
    orderNo: '',
    customerId: undefined,
    customerName: '',
    contactPerson: '',
    contactPhone: '',
    email: '',
    creditLimit: 0,
    orderDate: '',
    deliveryDate: '',
    orderType: 1,
    currency: 'CNY',
    exchangeRate: 1.0,
    paymentTerms: 'prepaid',
    shippingMethod: 'express',
    shippingAddress: '',
    subtotalAmount: 0,
    taxRate: 0,
    taxAmount: 0,
    shippingFee: 0,
    amountBreakdownConfirmed: true,
    finalAmount: 0,
    discountAmount: 0,
    totalAmount: 0,
    totalQuantity: 0, // 总数量
    orderStatus: 1,
    prodStatus: 1,
    paymentStatus: 1,
    salesPersonId: undefined,
    salesPersonName: '',
    remark: '',
    items: [],
    ...initialData,
  })

  // 表单验证规则
  const rules = reactive<FormRules>({
    customerId: [{ required: true, message: '请选择客户', trigger: 'change' }],
    orderDate: [{ required: true, message: '请选择订单日期', trigger: 'change' }],
    deliveryDate: [{ required: true, message: '请选择交货日期', trigger: 'change' }],
    salesPersonId: [{ required: true, message: '请选择销售负责人', trigger: 'change' }],
    currency: [{ required: true, message: '请选择币种', trigger: 'change' }],
    paymentTerms: [{ required: true, message: '请选择付款条件', trigger: 'change' }],
    shippingMethod: [{ required: true, message: '请选择运输方式', trigger: 'change' }],
    shippingAddress: [{ required: true, message: '请输入收货地址', trigger: 'blur' }],
  })

  // 搜索客户
  const searchCustomer = (query: string) => {
    if (!query || query.trim().length < 2) {
      customerOptions.value = []
      return
    }

    customerLoading.value = true
    customerApi
      .searchCustomers(query)
      .then((response) => {
        if (response.code === 200 && response.data) {
          customerOptions.value = response.data
        } else {
          customerOptions.value = []
        }
      })
      .catch((error) => {
        console.error('搜索客户失败:', error)
        customerOptions.value = []
      })
      .finally(() => {
        customerLoading.value = false
      })
  }

  // 客户选择变化时，自动填充联系人、联系电话、收货地址
  // （2026-08-11 修复：直接用组件回传的 customer 对象，不再依赖空的 customerOptions 反查）
  // （2026-08-27：地址联动完整化——客户省市/邮编随客户变更带出；已填信息时确认后覆盖，防止误覆盖手改值）
  const customerChanged = async (customerId: number, customer?: any) => {
    const selectedCustomer = customer || customerOptions.value.find(
      (c: any) => c.customerId === customerId
    )
    form.items.forEach(clearProductIdentity)
    productOptions.value = []
    productSearchCache.value.clear()
    if (!selectedCustomer) {
      form.customerName = ''
      return
    }
    // 覆盖策略：订单已填写过联系人/电话/收货地址/付款条件，且客户确实发生变更 → 确认后才覆盖
    const hasManualInfo = !!(
      form.contactPerson || form.contactPhone || form.shippingAddress || form.paymentTerms
    )
    let syncCustomerInfo = true
    if (hasManualInfo && form.customerId && form.customerId !== customerId) {
      try {
        await ElMessageBox.confirm('客户已变更，是否同步更新联系人/电话/收货地址/付款条件？', '提示', {
          type: 'warning',
          confirmButtonText: '同步更新',
          cancelButtonText: '保留原值',
        })
      } catch {
        syncCustomerInfo = false
      }
    }
    form.customerName = selectedCustomer.customerName
    if (!syncCustomerInfo) return
    form.contactPerson = selectedCustomer.contactPerson || ''
    form.contactPhone = selectedCustomer.contactPhone || ''
    // 完整地址联动：客户档案 国家/省/市/详细地址/邮编 → 订单收货地址（InternationalAddress JSON）
    const address = {
      country: selectedCustomer.country || '',
      province: selectedCustomer.province || '',
      city: selectedCustomer.city || '',
      street: selectedCustomer.address || '',
      zipCode: selectedCustomer.postalCode || '',
    }
    form.shippingAddress = Object.values(address).some((v) => v)
      ? JSON.stringify(address)
      : ''
    // 2026-09-07：付款条件随客户带入（客户档案 payment_method 1预付/2货到付款/3月结30天/4月结60天）
    const paymentMap: Record<number, string> = { 1: 'prepaid', 2: 'cod', 3: 'net30', 4: 'net60' }
    if (selectedCustomer.paymentMethod != null && paymentMap[selectedCustomer.paymentMethod]) {
      form.paymentTerms = paymentMap[selectedCustomer.paymentMethod]
    }

  }

  /**
   * 从缓存获取产品搜索结果
   */
  const getProductFromCache = (query: string) => {
    const normalizedQuery = query.trim().toLowerCase()
    const cacheItem = productSearchCache.value.get(normalizedQuery)

    if (cacheItem) {
      const now = Date.now()
      // 检查缓存是否过期
      if (now - cacheItem.timestamp < CACHE_EXPIRY_TIME) {
        return cacheItem.data
      } else {
        // 缓存过期，删除
        productSearchCache.value.delete(normalizedQuery)
      }
    }
    return null
  }

  /**
   * 保存产品搜索结果到缓存
   */
  const saveProductToCache = (
    query: string,
    data: Array<{ productCode: string; productName: string; productId: number }>
  ) => {
    const normalizedQuery = query.trim().toLowerCase()
    productSearchCache.value.set(normalizedQuery, {
      data,
      timestamp: Date.now(),
    })
  }

  /**
   * 清理过期缓存
   */
  const cleanupExpiredCache = () => {
    const now = Date.now()
    // 使用 Array.from 来避免迭代器问题
    const entries = Array.from(productSearchCache.value.entries())
    for (const [key, cacheItem] of entries) {
      if (now - cacheItem.timestamp >= CACHE_EXPIRY_TIME) {
        productSearchCache.value.delete(key)
      }
    }
  }

  /**
   * 实际执行产品搜索的函数
   */
  const performProductSearch = async (query: string) => {
    if (!query || query.trim().length === 0) {
      productOptions.value = []
      productLoading.value = false
      return
    }

    const normalizedQuery = query.trim()

    // 1. 检查缓存
    const cachedData = getProductFromCache(normalizedQuery)
    if (cachedData) {
      productOptions.value = cachedData
      productLoading.value = false
      return
    }

    // 2. 执行API搜索
    try {
      productLoading.value = true
      const res = await productApi.search(normalizedQuery, form.customerId)

      if (res.code === 200 && res.data) {
        const productData = res.data.map((item: any) => ({
          productCode: item.productCode,
          productName: item.productName,
          productId: item.productId,
        }))

        // 保存到缓存
        saveProductToCache(normalizedQuery, productData)
        productOptions.value = productData
      } else {
        productOptions.value = []
      }
    } catch (error) {
      console.error('搜索产品失败:', error)
      productOptions.value = []
      ElMessage.error('搜索产品失败，请稍后重试')
    } finally {
      productLoading.value = false
    }
  }

  // 防抖搜索函数（300ms）
  const debouncedSearchProduct = debounce(performProductSearch, 300)

  // 搜索产品（带防抖和缓存）
  const searchProduct = (query: string, row: any) => {
    if (!query || query.trim().length < 2) {
      productOptions.value = []
      return
    }

    // 触发防抖搜索
    debouncedSearchProduct(query)
  }

  // 组件卸载时清理防抖函数
  onUnmounted(() => {
    if (debouncedSearchProduct && debouncedSearchProduct.cancel) {
      debouncedSearchProduct.cancel()
    }
  })

  // 只清产品身份与档案快照；数量、价格、交期、客户物料号等订单字段保留。
  const clearProductIdentity = (item: OrderItem) => {
    item.productDraft = undefined
    item.productId = null
    item.productCode = ''
    item.productName = ''
    item.customerMaterialNo = ''
    item.specification = ''
    item.workSpecVersionId = null
    item.serialNo = undefined
    item.panelType = undefined
    item.panelFeature = undefined
    item.circuitType = undefined
    item.circuitFeature = undefined
  }

  const applyNewProduct = async (item: OrderItem, params: ProductCodeResult & Partial<import('@/types/product').ProductFormData>, stillValid: () => boolean = () => true) => {
    if (!form.customerId) return false
    const customerId = form.customerId
    const drafts = form.items.filter(row => row === item || (!row.productId && row.productDraft))
    // 后端统一计算全部新产品的显示号，同时排除在后续行出现的锁定号。
    const res = await productApi.previewOrderSerials(form.customerId,
      drafts.map(row => row === item ? params.serialNo : row.serialNo))
    if (form.customerId !== customerId || !form.items.includes(item) || !stillValid()) return false
    const serials = res.data
    if (!serials || serials.length !== drafts.length) throw new Error('未取得完整产品预览号，请重试')
    const previews = drafts.map((row, index) => {
      const source = row === item ? params : row
      const parsed = parseProductCode(source.productCode)
      const code = composeProductCode(params.customerShort || parsed?.customerShort || '', {
        serialNo: serials[index], panelType: source.panelType || parsed?.panelType || '',
        panelFeature: source.panelFeature || parsed?.panelFeature || '',
        circuitType: source.circuitType || parsed?.circuitType || '',
        circuitFeature: source.circuitFeature || parsed?.circuitFeature || '',
      })
      if (!code) throw new Error('产品预览编码不完整，请重新确认')
      return { row, code, oldCode: source.productCode }
    })
    clearProductIdentity(item)
    const { productCode, serialNo, panelType, panelFeature, circuitType, circuitFeature } = params
    Object.assign(item, { productCode, serialNo, panelType, panelFeature, circuitType, circuitFeature })
    item.productName = params.productName?.trim() || productCode
    item.customerMaterialNo = params.customerMaterialNo || ''
    item.specification = params.specJson || ''
    item.productDraft = { ...params }
    for (const preview of previews) {
      if (preview.row.productName === preview.oldCode) preview.row.productName = preview.code.productCode
      preview.row.productCode = preview.code.productCode
      if (preview.row.productDraft) Object.assign(preview.row.productDraft, {
        productCode: preview.code.productCode, productName: preview.row.productName,
      })
    }
    item.unit = item.unit || 'PCS'
    calculateItemAmount(item)
    return true
  }

  const handleProductChange = (item: OrderItem, val?: any, product?: any) => {
    if (product && duplicateOrderProduct(form.items, product, item)) {
      ElMessage.warning(`产品[${product.productCode}]已在订单中，同一产品只保留一行`)
      return
    }
    const sameProduct = !!product?.productId && item.productId === product.productId
    const oldCustomerMaterialNo = item.customerMaterialNo
    const versionId = sameProduct ? item.workSpecVersionId : null
    clearProductIdentity(item)
    if (product?.productId) {
      item.productId = product.productId
      item.productCode = product.productCode
      item.productName = product.productName
      item.customerMaterialNo = sameProduct ? oldCustomerMaterialNo : (product.customerMaterialNo || '')
      item.specification = product.specification || product.specJson || ''
      item.unit = 'PCS'
      item.workSpecVersionId = versionId
    }
    calculateItemAmount(item)
  }

  // 计算明细金额
  const calculateItemAmount = (item: OrderItem) => {
    item.amount = roundMoney((item.quantity || 0) * (item.unitPrice || 0))
    // 经价格变更入口：保护态下弹窗确认，非保护态直接重算（dev-20261008-015）
    onPricingChange()
  }

  const roundMoney = (value: number) => roundAmount(value)
  let originalPricing = ''
  const pricingSnapshot = () => JSON.stringify({
    taxRate: Number(form.taxRate || 0),
    shippingFee: Number(form.shippingFee || 0),
    discountAmount: Number(form.discountAmount || 0),
    items: form.items.map((item) => [item.productId, Number(item.quantity), Number(item.unitPrice)]),
  })

  // ===== 历史单金额保护（dev-20261008-015） =====
  // 未确认时汇总整块冻结为原单值；用户一旦改动价格/数量/运费/折扣，弹窗确认后才切换为
  // 「已确认」并按新组成重算，取消则回退基线。避免半新半旧的汇总，也避免静默改写历史金额。
  let protectedBaseline: ProtectedAmountBaseline | null = null
  let pricingConfirmPending = false

  const captureProtectedBaseline = () => {
    protectedBaseline = {
      taxRate: Number(form.taxRate || 0),
      shippingFee: Number(form.shippingFee || 0),
      discountAmount: Number(form.discountAmount || 0),
      subtotalAmount: Number(form.subtotalAmount || 0),
      taxAmount: Number(form.taxAmount || 0),
      totalAmount: Number(form.totalAmount || 0),
      finalAmount: Number(form.finalAmount || 0),
      items: form.items.map((item) => ({ ...item })),
    }
  }

  const restoreProtectedBaseline = () => {
    if (!protectedBaseline) return
    form.taxRate = protectedBaseline.taxRate
    form.shippingFee = protectedBaseline.shippingFee
    form.discountAmount = protectedBaseline.discountAmount
    form.items.splice(0, form.items.length, ...protectedBaseline.items.map((item) => ({ ...item })))
    form.subtotalAmount = protectedBaseline.subtotalAmount
    form.taxAmount = protectedBaseline.taxAmount
    form.totalAmount = protectedBaseline.totalAmount
    form.finalAmount = protectedBaseline.finalAmount
    form.totalQuantity = form.items.reduce((sum, item) => sum + Number(item.quantity || 0), 0)
  }

  // 明细为未税价；运费单列；折扣只从含税总额扣一次。
  const calculateTotalAmount = () => {
    form.totalQuantity = form.items.reduce((sum, item) => sum + Number(item.quantity || 0), 0)
    // 保护态：汇总整块冻结，不随明细联动
    if (!form.amountBreakdownConfirmed) {
      if (protectedBaseline) {
        form.subtotalAmount = protectedBaseline.subtotalAmount
        form.taxAmount = protectedBaseline.taxAmount
        form.totalAmount = protectedBaseline.totalAmount
        form.finalAmount = protectedBaseline.finalAmount
      }
      return
    }
    form.subtotalAmount = roundMoney(form.items.reduce((sum, item) => sum + Number(item.amount || 0), 0))
    form.taxAmount = roundMoney((form.subtotalAmount * Number(form.taxRate || 0)) / 100)
    form.totalAmount = roundMoney(form.subtotalAmount + form.taxAmount + Number(form.shippingFee || 0))
    form.finalAmount = roundMoney(form.totalAmount - Number(form.discountAmount || 0))
  }

  /**
   * 价格相关输入变更入口（dev-20261008-015）：已确认直接重算；
   * 保护态弹窗确认是否按新组成重算，确认则重算、取消则回退原单定价。
   */
  const onPricingChange = async () => {
    if (form.amountBreakdownConfirmed) {
      calculateTotalAmount()
      return
    }
    if (pricingConfirmPending) return
    pricingConfirmPending = true
    try {
      await ElMessageBox.confirm(
        '当前订单的历史金额组成尚未确认，修改价格/数量/运费/折扣后将按新组成重新计算金额。是否继续？',
        '确认重新计算',
        {
          type: 'warning',
          confirmButtonText: '确认并重新计算',
          cancelButtonText: '取消',
        },
      )
      form.amountBreakdownConfirmed = true
      protectedBaseline = null
      calculateTotalAmount()
    } catch {
      restoreProtectedBaseline()
      calculateTotalAmount()
    } finally {
      pricingConfirmPending = false
    }
  }

  // 添加明细
  const addItem = (orderId?: number) => {
    form.items.push({
      productCode: '',
      productName: '',
      specification: '',
      customerMaterialNo: '',
      customerVersion: '',
      changeDescription: '',
      lineRemark: '',
      unit: 'PCS',
      quantity: 1,
      unitPrice: 0,
      amount: 0,
      deliveryDays: 30,
      customRequirements: '',
      orderId: orderId,
    })
    onPricingChange()
  }

  // 删除明细
  const removeItem = (index: number) => {
    form.items.splice(index, 1)
    onPricingChange()
  }

  // 重置表单
  const resetForm = () => {
    if (orderFormRef.value) {
      orderFormRef.value.resetFields()
    }
    Object.assign(form, {
      orderId: undefined,
      orderNo: '',
      customerId: undefined,
      customerName: '',
      contactPerson: '',
      contactPhone: '',
      email: '',
      creditLimit: 0,
      orderDate: '',
      deliveryDate: '',
      orderType: 1,
      currency: 'CNY',
      exchangeRate: 1.0,
      paymentTerms: 'prepaid',
      shippingMethod: 'express',
      shippingAddress: '',
      subtotalAmount: 0,
      taxRate: 0,
      taxAmount: 0,
      shippingFee: 0,
    amountBreakdownConfirmed: true,
    finalAmount: 0,
      discountAmount: 0,
      totalAmount: 0,
      totalQuantity: 0, // 总数量
      orderStatus: 1,
      prodStatus: 1,
      paymentStatus: 1,
      salesPersonId: undefined,
      salesPersonName: '',
      remark: '',
      traceId: '',
      items: [],
    })
  }

  // 生成订单号（新增时使用）
  const generateOrderNo = async () => {
    try {
      const response = await orderApi.generateOrderNo()
      if (response.data) {
        form.orderNo = response.data
      }
    } catch (error) {
      console.error('生成订单号失败:', error)
    }
  }

  // 加载订单数据（编辑时使用）
  const loadOrderData = async (orderId: number) => {
    loading.value = true
    try {
      // 1. 加载订单基本信息
      const orderResponse = await orderApi.getOrder(orderId)
      if (orderResponse.code === 200 && orderResponse.data) {
        const data = orderResponse.data
        Object.assign(form, data)
        // 订单类型固定标准单（2026-08-11）
        form.orderType = 1
        // 收货地址回显：后端 deliveryAddress（InternationalAddress JSON）→ 表单 shippingAddress
        form.shippingAddress = data.deliveryAddress || ''
        // 2. 将后端字段映射为表单字段
        form.salesPersonId = data.salesManagerId
        form.salesPersonName = data.salesManagerName
        // 3. 金额组成确认判定（dev-20261008-015）：
        //    - 已写入运费（shippingFee != null）→ 已确认；
        //    - 否则按「明细未税小计 + 税额 + 运费 - 折扣 == final_amount」判定金额自洽；
        //      自洽（正常单）直接视为已确认、自动重算；不自洽（如历史单金额有差额）才进保护态。
        const shippingFee = data.shippingFee != null ? Number(data.shippingFee) : 0
        const discountAmount = Number(data.discountAmount ?? 0)
        const taxRate = Number(data.taxRate ?? 0)
        form.shippingFee = shippingFee
        form.discountAmount = discountAmount
        form.taxRate = taxRate
        const dbFinal = Number(data.finalAmount ?? data.totalAmount ?? 0)
        const itemsSum = roundMoney(
          form.items.reduce(
            (sum, item) =>
              sum + Number(item.amount ?? Number(item.quantity || 0) * Number(item.unitPrice || 0)),
            0,
          ),
        )
        const computedFinal = roundMoney(
          itemsSum + roundMoney((itemsSum * taxRate) / 100) + shippingFee - discountAmount,
        )
        const consistent = Math.abs(computedFinal - dbFinal) < 0.005
        form.amountBreakdownConfirmed = data.shippingFee != null || consistent
        if (form.amountBreakdownConfirmed) {
          // 已确认：正常重算
          calculateTotalAmount()
        } else {
          // 保护态：展示原单金额并冻结汇总，改动需用户确认后重算
          form.subtotalAmount = itemsSum
          form.taxAmount = Number(data.taxAmount ?? 0)
          form.totalAmount = Number(data.totalAmount ?? dbFinal)
          form.finalAmount = dbFinal
        }
        captureProtectedBaseline()
        originalPricing = pricingSnapshot()
      } else {
        ElMessage.error('加载订单数据失败')
        return false
      }
    } catch (error) {
      console.error('加载订单数据失败:', error)
      ElMessage.error('加载订单数据失败')
      return false
    } finally {
      loading.value = false
    }
    return true
  }

  // 提交表单验证
  const validateForm = async (): Promise<boolean> => {
    if (!orderFormRef.value) return false

    try {
      await orderFormRef.value.validate()
    } catch (error) {
      // 页面很长，字段红字常在视口外：提交时兜底弹一条居中提示（dev-20261211-014）。
      const message = firstFieldErrorMessage(error)
      ElMessage.error({
        message: message ? `请检查表单：${message}` : '请检查表单填写',
        offset: toastOffset(),
        duration: 4000,
        grouping: true,
      })
      return false
    }

    if (!form.amountBreakdownConfirmed && originalPricing !== pricingSnapshot()) {
      ElMessage.warning('请确认运费、折扣等金额组成后再修改金额或明细价格数量')
      return false
    }
    if (form.amountBreakdownConfirmed && form.finalAmount < 0) {
      ElMessage.warning('折扣金额不能超过含税总金额')
      return false
    }

    // 验证明细
    if (form.items.length === 0) {
      ElMessage.warning('请至少添加一条订单明细')
      return false
    }

    const duplicate = duplicateOrderProduct(form.items)
    if (duplicate) {
      ElMessage.warning(`产品[${duplicate.productCode}]重复，同一产品只保留一行`)
      return false
    }
    // 验证明细数据
    for (const item of form.items) {
      if (!item.productCode?.trim() || !item.productName?.trim()) {
        ElMessage.warning('请填写完整的产品信息')
        return false
      }
      if (item.quantity <= 0) {
        ElMessage.warning('数量必须大于0')
        return false
      }
      if (item.unitPrice < 0) {
        ElMessage.warning('单价不能为负数')
        return false
      }
    }

    // 验证总数量（与后端验证保持一致）
    if (form.totalQuantity <= 0) {
      ElMessage.warning('总数量至少为1')
      return false
    }

    return true
  }

  // 提交新增订单
  const submitAdd = async (attachments?: OrderAttachmentInput): Promise<boolean> => {
    if (!(await validateForm())) return false

    submitting.value = true
    try {
      // 1. 构建提交数据，将表单字段映射为后端DTO字段
      const submitData = {
        ...form,
        shippingFee: form.amountBreakdownConfirmed ? form.shippingFee : null,
        salesManagerId: form.salesPersonId,
        salesManagerName: form.salesPersonName,
        // 收货地址：前端表单字段 shippingAddress → 后端 DTO deliveryAddress
        deliveryAddress: form.shippingAddress || '',
      } as any
      delete (submitData as any).shippingAddress
      // 随单附件（dev-20261016-073）：仅页面传入时附加，落定由后端在保存事务内完成
      if (attachments && attachments.length) (submitData as any).attachments = attachments
      // 1. 保存订单基本信息
      const orderResponse = await orderApi.addOrder(submitData as any)
      if (orderResponse.code !== 200) {
        ElMessage.error('新增订单失败')
        return false
      }
      ElMessage.success('新增成功')
      return true
    } catch (error) {
      console.error('新增订单失败:', error)
      ElMessage.error('新增订单失败')
      return false
    } finally {
      submitting.value = false
    }
  }

  // 提交编辑订单
  const submitEdit = async (attachments?: OrderAttachmentInput): Promise<boolean> => {
    if (!(await validateForm())) return false

    submitting.value = true
    try {
      // 1. 构建提交数据，将表单字段映射为后端DTO字段
      const submitData = {
        ...form,
        shippingFee: form.amountBreakdownConfirmed ? form.shippingFee : null,
        salesManagerId: form.salesPersonId,
        salesManagerName: form.salesPersonName,
        // 收货地址：前端表单字段 shippingAddress → 后端 DTO deliveryAddress
        deliveryAddress: form.shippingAddress || '',
      } as any
      delete (submitData as any).shippingAddress
      // 随单附件（dev-20261016-073）：仅页面传入时附加，落定由后端在保存事务内完成
      if (attachments && attachments.length) (submitData as any).attachments = attachments
      // 1. 更新订单基本信息
      const orderResponse = await orderApi.updateOrder(submitData as any)
      if (orderResponse.code !== 200) {
        ElMessage.error('修改订单失败')
        return false
      }
      productNumberResults.value = orderResponse.data?.productNumbers || []
      ElMessage.success('修改成功')
      return true
    } catch (error) {
      console.error('修改订单失败:', error)
      ElMessage.error('修改订单失败')
      return false
    } finally {
      submitting.value = false
    }
  }

  // 根据模式提交
  const submitForm = async (attachments?: OrderAttachmentInput): Promise<boolean> => {
    if (isEdit) {
      return await submitEdit(attachments)
    } else {
      return await submitAdd(attachments)
    }
  }

  return {
    // 引用
    orderFormRef,

    // 状态
    customerLoading,
    productLoading,
    submitting,
    loading,
    productNumberResults,

    // 数据
    customerOptions,
    productOptions,
    currencyOptions,
    paymentTermsOptions,
    shippingMethodOptions,
    salesPersonOptions,
    form,
    rules,

    // 方法
    searchCustomer,
    customerChanged,
    loadSalesPersons,
    salesPersonChanged,
    searchProduct,
    handleProductChange,
    applyNewProduct,
    calculateItemAmount,
    calculateTotalAmount,
    onPricingChange,
    addItem,
    removeItem,
    resetForm,
    generateOrderNo,
    loadOrderData,
    validateForm,
    submitAdd,
    submitEdit,
    submitForm,

    // 工具函数
    formatCurrency,
  }
}
