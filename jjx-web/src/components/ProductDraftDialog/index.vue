<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="1200px"
    append-to-body
    destroy-on-close
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <ProductFormContent
      v-if="modelValue"
      ref="content"
      mode="draft"
      :customer-id="customerId"
      :customer-short-name="customerShort"
      :initial-draft="initialDraft"
      :serial-requests="serialRequests"
      :serial-index="serialIndex"
      @draft-confirm="emit('confirm', $event)"
    />
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" @click="confirm">{{ confirmText }}</el-button>
    </template>
  </el-dialog>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import ProductFormContent from '@/views/product/list/components/ProductFormContent.vue'
import type { ProductFormData } from '@/types/product'
import type { ProductCodeResult } from '@/composables/useProductCode'

/**
 * 单据行内新建产品的统一弹窗（dev-20261216-035）。
 * 内容以销售订单新增/编辑页为准：直接复用产品管理的 ProductFormContent 草稿模式，
 * 客户锁定、编码要素/锁定序号预览、产品名称留空默认等于编码；订单、报价、打样共用。
 */
const props = withDefaults(
  defineProps<{
    modelValue: boolean
    customerId?: number
    customerShort: string
    initialDraft?: Partial<ProductFormData> & Partial<ProductCodeResult>
    serialRequests?: Array<string | undefined>
    serialIndex?: number
    title?: string
    confirmText?: string
  }>(),
  {
    title: '新建产品',
    confirmText: '确认并回填',
  }
)
const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirm: [value: ProductFormData & ProductCodeResult]
}>()
const content = ref<InstanceType<typeof ProductFormContent>>()
async function confirm() {
  try {
    await content.value?.handleSubmit()
  } catch {
    /* 校验失败保留表单 */
  }
}
</script>
