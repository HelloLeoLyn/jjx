<template>
  <el-dialog
    v-bind="$attrs"
    v-model="visible"
    :title="title"
    :width="dialogWidth"
    :top="dialogTop"
    :class="['app-dialog', { 'is-maximized': maximized }]"
    :show-close="showClose"
    :append-to-body="appendToBody"
    :destroy-on-close="destroyOnClose"
    :close-on-click-modal="closeOnClickModal"
    :close-on-press-escape="closeOnPressEscape && !maximized"
    @closed="handleClosed"
  >
    <template #header>
      <div class="app-dialog__header">
        <span class="app-dialog__title">{{ title }}</span>
        <el-button
          v-if="maximizable"
          text
          class="app-dialog__maximize"
          :aria-label="maximized ? '还原' : '最大化'"
          :title="maximized ? '还原' : '最大化'"
          @click="toggle"
        >
          <el-icon><FullScreen /></el-icon>
          <span class="app-dialog__maximize-text">{{ maximized ? '还原' : '最大化' }}</span>
        </el-button>
      </div>
    </template>

    <slot />

    <template v-if="$slots.footer" #footer>
      <slot name="footer" />
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * 统一弹窗外壳：宽度档位 + 最大化。
 * 宽度默认 min(1100px, 90vw)，按内容传 min(...) 覆盖；最大化 96vw × 90vh，Esc 先还原。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { FullScreen } from '@element-plus/icons-vue'

defineOptions({ name: 'AppDialog' })

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    title?: string
    /** 普通状态宽度，可传 min(920px, 92vw) 这类表达式 */
    width?: string
    top?: string
    maximizable?: boolean
    defaultMaximized?: boolean
    showClose?: boolean
    appendToBody?: boolean
    destroyOnClose?: boolean
    closeOnClickModal?: boolean
    closeOnPressEscape?: boolean
  }>(),
  {
    title: '',
    width: 'min(1100px, 90vw)',
    top: '5vh',
    maximizable: true,
    defaultMaximized: false,
    showClose: true,
    appendToBody: true,
    destroyOnClose: false,
    closeOnClickModal: true,
    closeOnPressEscape: true,
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
}>()

const maximized = ref(props.defaultMaximized)

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const dialogWidth = computed(() => (maximized.value ? '96vw' : props.width))
const dialogTop = computed(() => (maximized.value ? '4vh' : props.top))

function toggle() {
  maximized.value = !maximized.value
}

function handleClosed() {
  maximized.value = props.defaultMaximized
}

/** 最大化时 Esc 只还原，不直接关窗；捕获阶段先于 Element Plus 的关闭处理。 */
function onKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape' || !maximized.value) return
  event.preventDefault()
  event.stopPropagation()
  maximized.value = false
}

watch(
  maximized,
  (value) => {
    if (typeof document === 'undefined') return
    if (value) document.addEventListener('keydown', onKeydown, true)
    else document.removeEventListener('keydown', onKeydown, true)
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  if (typeof document !== 'undefined') document.removeEventListener('keydown', onKeydown, true)
})
</script>

<style>
/* 弹窗 teleport 到 body，样式不能用 scoped；统一挂在 .app-dialog 前缀下。 */
.app-dialog__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 24px;
  padding-right: 36px;
}

.app-dialog__title {
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
  color: var(--el-text-color-primary);
}

.app-dialog__maximize {
  flex: none;
}

.app-dialog__maximize-text {
  margin-left: 4px;
  font-size: 13px;
}

.app-dialog.is-maximized {
  display: flex;
  flex-direction: column;
  width: 96vw;
  height: calc(100vh - 10vh);
  max-width: calc(100vw - 24px);
  max-height: calc(100vh - 10vh);
  margin-bottom: 16px;
}

.app-dialog.is-maximized .el-dialog__header {
  flex: none;
}

.app-dialog.is-maximized .el-dialog__body {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
}

.app-dialog.is-maximized .el-dialog__footer {
  flex: none;
}
</style>
