<template>
  <el-dialog
    v-model="visible"
    title="按确认需求生成单据"
    width="620px"
    :close-on-click-modal="false"
  >
    <el-form label-width="100px">
      <el-form-item label="执行需求" required>
        <el-select v-model="selected" style="width: 100%" @change="resetAction">
          <el-option
            v-for="option in options"
            :key="option.key"
            :value="option.key"
            :label="option.label"
            :disabled="option.created"
          />
        </el-select>
      </el-form-item>
      <template v-if="chosen">
        <el-alert
          :closable="false"
          type="info"
          :title="`本次固定数量 ${formatQty(chosen.quantity)} ${chosen.unit}，按原流程生成草稿后审批。`"
        />
        <template v-if="chosen.type === RequirementDocumentTypeEnum.PRODUCTION.value">
          <el-form-item label="工单编号" required
            ><el-input v-model="form.orderNo" maxlength="50"
          /></el-form-item>
          <el-form-item label="计划开始" required
            ><el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD"
          /></el-form-item>
          <el-form-item label="计划结束" required
            ><el-date-picker v-model="form.endDate" type="date" value-format="YYYY-MM-DD"
          /></el-form-item>
          <el-form-item label="工艺路线">
            <el-select
              v-model="form.routingId"
              clearable
              remote
              filterable
              :remote-method="searchRoutes"
              placeholder="输入路线名称搜索"
              style="width: 100%"
            >
              <el-option
                v-for="route in routes"
                :key="route.routingId"
                :value="route.routingId"
                :label="`${route.routingCode} ${route.routingName}`"
              />
            </el-select>
          </el-form-item>
        </template>
        <template v-else>
          <el-form-item label="供应商" required
            ><SupplierSelector v-model="form.supplierId"
          /></el-form-item>
          <el-form-item label="采购日期" required
            ><el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD"
          /></el-form-item>
          <el-form-item label="预计到货" required
            ><el-date-picker v-model="form.endDate" type="date" value-format="YYYY-MM-DD"
          /></el-form-item>
          <el-form-item :label="`单价（元/${chosen.unit}）`" required
            ><el-input-number v-model="form.unitPrice" :min="0" :precision="4"
          /></el-form-item>
          <el-form-item label="税率（%）"
            ><el-input-number v-model="form.taxRate" :min="0" :max="100" :precision="2"
          /></el-form-item>
          <p class="note">
            卷料或需换算采购单位的物料，如原采购校验要求补充实际参数，请按提示完善后办理。
          </p>
        </template>
      </template>
    </el-form>
    <template #footer
      ><el-button @click="visible = false">关闭</el-button
      ><el-button type="primary" :disabled="!chosen" :loading="saving" @click="save"
        >生成草稿</el-button
      ></template
    >
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import SupplierSelector from '@/components/Selector/SupplierSelector.vue'
import { productRouteApi } from '@/api/product/routing'
import { executeRequirement } from '@/api/production/requirementPlan'
import { RequirementDocumentTypeEnum } from '@/enums/production/requirementPlan'
import { Priority } from '@/types/production/order'
import type { RequirementDetail } from '@/types/production/requirementPlan'
import type { EngineeringRoutingVO } from '@/types/product/routing'
import { formatQty, requestKey } from './planModel'

const props = defineProps<{ detail: RequirementDetail }>()
const emit = defineEmits<{ created: [] }>()
const visible = ref(false)
const selected = ref('')
const saving = ref(false)
const actionKey = ref('')
const routes = ref<EngineeringRoutingVO[]>([])
const form = reactive({
  orderNo: '',
  startDate: '',
  endDate: '',
  routingId: undefined as number | undefined,
  supplierId: undefined as number | string | undefined,
  unitPrice: 0,
  taxRate: 0,
})
const options = computed(() => {
  const result: Array<{
    key: string
    type: string
    label: string
    quantity: number
    unit: string
    created: boolean
  }> = []
  const exists = (key: string, type: string) =>
    props.detail.executions.some((e) => e.nodeKey === key && e.documentType === type)
  for (const node of props.detail.summary.nodes || [])
    if (node.expandQtyApprox > 0) {
      const key = `NODE:${node.nodeId}`
      const type = RequirementDocumentTypeEnum.PRODUCTION.value
      result.push({
        key,
        type,
        label: `生产 ${node.outputCode} ${node.outputName}：${formatQty(node.expandQtyApprox)} ${node.outputUnit}`,
        quantity: node.expandQtyApprox,
        unit: node.outputUnit,
        created: exists(key, type),
      })
    }
  for (const line of props.detail.summary.lines)
    if ((line.purchaseGapQtyApprox || 0) > 0) {
      const key = `BUY:${line.materialId}`
      const type = RequirementDocumentTypeEnum.PURCHASE.value
      result.push({
        key,
        type,
        label: `采购 ${line.materialCode} ${line.materialName}：${formatQty(line.purchaseGapQtyApprox)} ${line.stockUnit}`,
        quantity: line.purchaseGapQtyApprox!,
        unit: line.stockUnit || '',
        created: exists(key, type),
      })
    }
  return result
})
const chosen = computed(() => options.value.find((o) => o.key === selected.value && !o.created))
function resetAction() {
  actionKey.value = requestKey()
}
function open() {
  selected.value = options.value.find((o) => !o.created)?.key || ''
  Object.assign(form, {
    orderNo: '',
    startDate: new Date().toLocaleDateString('sv-SE'),
    endDate: props.detail.request.demandDate,
    routingId: undefined,
    supplierId: undefined,
    unitPrice: 0,
    taxRate: 0,
  })
  resetAction()
  visible.value = true
}
async function searchRoutes(keyword: string) {
  try {
    routes.value =
      (await productRouteApi.listProductRoute({ routingName: keyword, pageNum: 1, pageSize: 30 }))
        .data?.records || []
  } catch {
    routes.value = []
    ElMessage.warning('工艺路线未读取，请稍后重试')
  }
}
async function save() {
  if (!chosen.value) return
  const option = chosen.value
  if (
    !form.startDate ||
    !form.endDate ||
    form.startDate > form.endDate ||
    form.endDate > props.detail.request.demandDate
  )
    return void ElMessage.warning('请填写不晚于需求日期的有效起止日期')
  const isProduction = option.type === RequirementDocumentTypeEnum.PRODUCTION.value
  if (isProduction && !form.orderNo.trim()) return void ElMessage.warning('请填写工单编号')
  if (!isProduction && !form.supplierId) return void ElMessage.warning('请选择供应商')
  saving.value = true
  try {
    await executeRequirement(props.detail.request.id, isProduction ? 'production' : 'purchase', {
      actionKey: actionKey.value,
      nodeKey: option.key,
      ...(isProduction
        ? {
            production: {
              orderNo: form.orderNo.trim(),
              planStartDate: form.startDate,
              planEndDate: form.endDate,
              routingId: form.routingId || null,
              priority: Priority.MEDIUM,
            },
          }
        : {
            purchase: {
              supplierId: Number(form.supplierId),
              orderDate: form.startDate,
              expectedDeliveryDate: form.endDate,
              items: [
                {
                  unitPrice: form.unitPrice,
                  taxRate: form.taxRate,
                  priceUnit: option.unit,
                  purchaseUnit: option.unit,
                  purchaseQuantity: option.quantity,
                },
              ],
            },
          }),
    })
    emit('created')
    visible.value = false
    ElMessage.success('已生成草稿，请按原流程审批')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '开单失败，请核对后重试')
  } finally {
    saving.value = false
  }
}
defineExpose({ open })
</script>
<style scoped>
.note {
  color: #909399;
  font-size: 12px;
}
</style>
