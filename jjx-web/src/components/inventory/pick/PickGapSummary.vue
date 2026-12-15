<template>
  <div class="pick-gap-summary">
    <div v-if="showCounts" class="pick-gap-summary__counts">
      共 {{ total ?? 0 }} 行 · 缺料 {{ shortage ?? 0 }} 行 · 替代 {{ substitute ?? 0 }} 行
    </div>
    <el-alert
      v-if="(unmatched ?? 0) > 0"
      type="warning"
      :closable="false"
      :title="unmatchedTitle || `有 ${unmatched} 行物料未匹配`"
      style="margin-top: 8px"
    />
    <slot />
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

/**
 * 领料预览的缺口/未匹配汇总：计数由业务预览传入，组件只负责展示。
 */
defineOptions({ name: 'PickGapSummary' })

const props = withDefaults(
  defineProps<{
    total?: number
    shortage?: number
    substitute?: number
    unmatched?: number
    unmatchedTitle?: string
  }>(),
  {
    total: undefined,
    shortage: undefined,
    substitute: undefined,
    unmatched: undefined,
    unmatchedTitle: '',
  }
)

const showCounts = computed(
  () => props.total !== undefined || props.shortage !== undefined || props.substitute !== undefined
)
</script>
