<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    :width="width"
    append-to-body
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
  >
    <div v-loading="loading" class="pick-preview-shell__body">
      <el-alert
        v-if="error"
        type="error"
        :closable="false"
        show-icon
        :title="error"
        style="margin-bottom: 12px"
      />
      <slot />
      <div v-if="empty && !loading && !error" class="pick-preview-shell__empty">
        <slot name="empty">{{ emptyText }}</slot>
      </div>
    </div>
    <slot name="dialogs" />
    <template #footer>
      <slot name="footer-extra" />
      <el-button :disabled="cancelDisabled" @click="close">{{ cancelText }}</el-button>
      <el-button
        type="primary"
        :loading="submitLoading"
        :disabled="submitDisabled"
        @click="emit('submit')"
      >
        {{ submitText }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * 领料预览公共弹窗外壳：统一弹窗、加载/错误/空态与提交底栏。
 * 业务按钮放在 footer-extra 插槽（取消/提交由外壳渲染），嵌套弹窗放在 dialogs 插槽。
 */
defineOptions({ name: 'PickPreviewShell' })

withDefaults(
  defineProps<{
    modelValue: boolean
    title: string
    width?: string
    loading?: boolean
    error?: string
    empty?: boolean
    emptyText?: string
    cancelText?: string
    submitText?: string
    submitLoading?: boolean
    submitDisabled?: boolean
    cancelDisabled?: boolean
  }>(),
  {
    width: 'min(1200px, 96vw)',
    loading: false,
    error: '',
    empty: false,
    emptyText: '暂无领料明细',
    cancelText: '取消',
    submitText: '确定',
    submitLoading: false,
    submitDisabled: false,
    cancelDisabled: false,
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  submit: []
  cancel: []
}>()

function close() {
  emit('update:modelValue', false)
  emit('cancel')
}
</script>

<style scoped>
.pick-preview-shell__body {
  overflow-x: auto;
  max-height: 70vh;
  overflow-y: auto;
  padding: 4px;
}
.pick-preview-shell__empty {
  padding: 24px 0;
  text-align: center;
  color: var(--el-text-color-secondary);
}
</style>
