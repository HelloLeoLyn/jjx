<template>
  <el-dialog
    :model-value="visible"
    title="半成品入库 · 按工单勾选项目"
    width="780px"
    append-to-body
    :close-on-click-modal="false"
    @update:model-value="emit('update:visible', $event)"
  >
    <el-alert
      title="工单停工或完工时登记：勾选的项目即这个半成品的组成，系统自动建档并生成「待确认入库」单，仓库确认选库位后才过账。"
      type="info"
      :closable="false"
      show-icon
    />
    <el-form label-width="100px" class="semi-form">
      <el-form-item label="来源工单" required>
        <el-input v-if="presetOrder" :model-value="presetOrder.orderNo" readonly />
        <el-select
          v-else
          v-model="form.orderId"
          filterable
          remote
          :remote-method="searchOrders"
          :loading="orderLoading"
          placeholder="输入工单号搜索"
          style="width: 100%"
        >
          <el-option
            v-for="o in orders"
            :key="o.orderId"
            :label="`${o.orderNo} · ${o.productName || ''}`"
            :value="o.orderId"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="项目" required>
        <el-select
          v-model="form.processIds"
          multiple
          filterable
          placeholder="勾选组成这个半成品的项目（一个或多个）"
          style="width: 100%"
        >
          <el-option-group v-for="group in processGroups" :key="group.name" :label="group.name">
            <el-option
              v-for="p in group.items"
              :key="p.processId"
              :label="`${p.processName}（${p.processCode}）`"
              :value="p.processId"
            />
          </el-option-group>
        </el-select>
      </el-form-item>
      <el-form-item label="半成品">
        <el-input :model-value="previewName" readonly placeholder="选择工单与项目后自动生成" />
      </el-form-item>
      <el-form-item label="入库数量" required>
        <el-input-number
          v-model="form.quantity"
          :min="0.0001"
          :precision="4"
          :controls="false"
          style="width: 180px"
        />
        <span class="semi-tip">不校验工单累计合格数，按实物填写</span>
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="form.remark" placeholder="如：车间停工，半成品入架" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="emit('update:visible', false)">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="submit">
        生成待确认入库单
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * 半成品入库弹窗（dev-20261213-025）。
 * 工单是产品级，半成品不是工单产出：由人在停工/完工时勾选项目登记，
 * 勾选结果即半成品身份，档案由后端按（机种+项目集合）自动建档或复用。
 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { inboundApi } from '@/api/inventory/inbound'
import { getProductionOrderPage } from '@/api/production/order'
import { standardProcessApi } from '@/api/product/standardProcess'
import type { StandardProcessItem } from '@/types/product/standardProcess'
import type { ProductionOrderVO } from '@/types/production/order'

interface PresetOrder {
  orderId: string | number
  orderNo: string
  productCode?: string
  productName?: string
}

const props = defineProps<{ visible: boolean; presetOrder?: PresetOrder | null }>()
const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'success'): void
}>()

const orders = ref<ProductionOrderVO[]>([])
const orderLoading = ref(false)
const processes = ref<StandardProcessItem[]>([])
const submitting = ref(false)
const form = reactive<{
  orderId?: string | number
  processIds: number[]
  quantity: number
  remark: string
}>({ orderId: undefined, processIds: [], quantity: 1, remark: '' })

const selectedOrder = computed(
  () => orders.value.find((o) => String(o.orderId) === String(form.orderId)) || null
)

/** 项目按标准工序分类分组展示，避免 49 个选项平铺 */
const processGroups = computed(() => {
  const map = new Map<string, StandardProcessItem[]>()
  for (const p of processes.value) {
    const key = p.processCategoryName || '其他'
    if (!map.has(key)) map.set(key, [])
    map.get(key)!.push(p)
  }
  return [...map.entries()].map(([name, items]) => ({ name, items }))
})

/** 预览名称与后端命名规则一致：<机种号> <项目名+项目名> */
const previewName = computed(() => {
  const model = selectedOrder.value?.productCode || props.presetOrder?.productCode
  if (!model || !form.processIds.length) return ''
  const names = form.processIds
    .map((id) => processes.value.find((p) => p.processId === id)?.processName || '')
    .filter(Boolean)
  return names.length ? `${model} ${names.join('+')}` : ''
})

const canSubmit = computed(
  () => !!form.orderId && form.processIds.length > 0 && Number(form.quantity) > 0
)

async function searchOrders(keyword: string) {
  const query = (keyword || '').trim()
  if (!query) {
    orders.value = []
    return
  }
  orderLoading.value = true
  try {
    const res = await getProductionOrderPage({ pageNum: 1, pageSize: 20, orderNo: query })
    orders.value = res.data?.records || []
  } catch {
    orders.value = []
  } finally {
    orderLoading.value = false
  }
}

async function loadProcesses() {
  if (processes.value.length) return
  try {
    const res = await standardProcessApi.getEnabledProcesses()
    processes.value = res.data || []
  } catch {
    processes.value = []
  }
}

watch(
  () => props.visible,
  (visible) => {
    if (!visible) return
    loadProcesses()
    // 从工单行带过来时直接用该工单，不再让操作人员搜索（dev-20261213-031）
    form.orderId = props.presetOrder?.orderId
    form.processIds = []
    form.quantity = 1
    form.remark = ''
    orders.value = []
  }
)

async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    await inboundApi.createSemiFromProduction({
      orderId: form.orderId as string | number,
      processIds: form.processIds,
      quantity: Number(form.quantity),
      remark: form.remark,
    })
    ElMessage.success('已生成半成品待确认入库单，请到列表确认入库')
    emit('update:visible', false)
    emit('success')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '半成品入库单生成失败')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.semi-form {
  margin-top: 12px;
}
.semi-tip {
  margin-left: 8px;
  color: #909399;
  font-size: 12px;
}
</style>
