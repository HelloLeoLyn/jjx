<template>
  <el-dialog
    :model-value="modelValue"
    title="新建半成品"
    width="640px"
    append-to-body
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert
      title="半成品 = 机种 + 项目集合。选机种后勾选该机种 BOM 里的项目，编码和名称按规则自动生成；同一组合已存在时直接复用已有档案。"
      type="info"
      :closable="false"
      show-icon
    />
    <el-form label-width="88px" class="semi-create-form">
      <el-form-item label="机种" required>
        <ProductSelector
          v-model="form.productId"
          value-type="productId"
          placeholder="搜索并选择机种"
          style="width: 100%"
          @change="onProductChange"
        />
      </el-form-item>
      <el-form-item label="项目" required>
        <el-select
          v-model="form.processIds"
          multiple
          filterable
          :disabled="!form.productId || projectLoading || !projectOptions.length"
          :loading="projectLoading"
          placeholder="选择该机种 BOM 里的项目（可多选）"
          style="width: 100%"
        >
          <el-option
            v-for="p in projectOptions"
            :key="p.processId"
            :label="`${p.processName}（${p.processCode}）`"
            :value="p.processId"
          />
        </el-select>
        <div v-if="form.productId && !projectLoading && !projectOptions.length" class="semi-create-tip">
          该机种当前 BOM 没有项目，请先在 BOM 里补项目
        </div>
      </el-form-item>
      <el-form-item label="半成品">
        <el-input
          :model-value="previewName"
          readonly
          placeholder="选择机种和项目后自动生成"
        />
        <div v-if="previewCode" class="semi-create-tip">编码：{{ previewCode }}</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="submit">
        确认新建
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * 新建半成品弹窗（dev-20261218-005）。
 *
 * <p>半成品 = 机种 + 项目集合（BOM 项目严格子集）；编码/名称由后端规则生成，不允许手改；
 * 同一组合已存在时由 ensure 接口幂等复用。</p>
 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import ProductSelector from '@/components/Selector/ProductSelector.vue'
import { productBomApi } from '@/api/product/bom'
import { standardProcessApi } from '@/api/product/standardProcess'
import { materialApi } from '@/api/inventory/material'
import type { ProductItem } from '@/types/product'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'success'): void
}>()

interface ProjectOption {
  processId: number
  processCode: string
  processName: string
}

const form = reactive<{
  productId: number | string | null
  productCode: string
  processIds: number[]
}>({ productId: null, productCode: '', processIds: [] })

const projectOptions = ref<ProjectOption[]>([])
const projectLoading = ref(false)
const submitting = ref(false)
let processCache: ProjectOption[] | null = null

function reset() {
  form.productId = null
  form.productCode = ''
  form.processIds = []
  projectOptions.value = []
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) reset()
  }
)

async function loadProcesses(): Promise<ProjectOption[]> {
  if (processCache) return processCache
  const res: any = await standardProcessApi.getEnabledProcesses()
  const list: any[] = res.data || []
  processCache = list.map((p) => ({
    processId: Number(p.processId),
    processCode: p.processCode || '',
    processName: p.processName || '',
  }))
  return processCache
}

function onProductChange(_value: any, product: ProductItem | null) {
  form.productCode = product?.productCode || ''
  form.processIds = []
  projectOptions.value = []
  loadProjects()
}

async function loadProjects() {
  if (!form.productId || !form.productCode) return
  projectLoading.value = true
  try {
    const processes = await loadProcesses()
    const idToProcess = new Map(processes.map((p) => [p.processId, p]))
    const pageRes: any = await productBomApi.getProductBomPage({
      pageNum: 1,
      pageSize: 50,
      productCode: form.productCode,
    })
    const rows: any[] = pageRes.data?.records || []
    const row = rows.find(
      (r) => r.outputType === 'PRODUCT' && Number(r.outputId) === Number(form.productId)
    )
    const currentId = row?.currentId
    if (!currentId) {
      projectOptions.value = []
      return
    }
    const itemsRes: any = await productBomApi.listEngineeringBomItem(currentId)
    const items: any[] = Array.isArray(itemsRes?.data)
      ? itemsRes.data
      : itemsRes?.data?.items || []
    const seen = new Set<number>()
    const options: ProjectOption[] = []
    for (const item of items) {
      if (item?.processId == null) continue
      const key = Number(item.processId)
      if (seen.has(key)) continue
      seen.add(key)
      const process = idToProcess.get(key)
      options.push(
        process || {
          processId: key,
          processCode: '',
          processName: item.processName || '',
        }
      )
    }
    projectOptions.value = options
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '项目加载失败')
    projectOptions.value = []
  } finally {
    projectLoading.value = false
  }
}

function normalizeProcessCode(code: string) {
  const value = (code || '').trim().toUpperCase()
  return value.startsWith('SP-') ? value.slice(3) : value
}

const selectedProjects = computed(
  () =>
    form.processIds
      .map((id) => projectOptions.value.find((p) => p.processId === id))
      .filter(Boolean) as ProjectOption[]
)

const previewCode = computed(() => {
  if (!form.productCode || !selectedProjects.value.length) return ''
  return (
    'SFG-' +
    form.productCode +
    '-' +
    selectedProjects.value.map((p) => normalizeProcessCode(p.processCode)).join('-')
  )
})

const previewName = computed(() => {
  if (!form.productCode || !selectedProjects.value.length) return ''
  return form.productCode + ' ' + selectedProjects.value.map((p) => p.processName).join('+')
})

const canSubmit = computed(
  () => !!form.productId && form.processIds.length > 0 && !projectLoading.value
)

async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    const res: any = await materialApi.ensureSemi({
      productId: Number(form.productId),
      processIds: form.processIds,
    })
    const data = res.data || {}
    ElMessage.success(
      data.created
        ? `已新建半成品档案 ${data.materialCode || ''}`
        : `已存在，已定位到该半成品档案 ${data.materialCode || ''}`
    )
    emit('update:modelValue', false)
    emit('success')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '新建半成品失败')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.semi-create-form {
  margin-top: 12px;
}
.semi-create-tip {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
}
</style>
