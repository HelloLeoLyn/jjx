<template>
  <div class="style-copy-status">
    <template v-if="summary">
      <el-button link :type="availabilityEnum.getTagProps(summary.availability).type" @click="emit('view')">
        {{ availabilityEnum.getLabel(summary.availability) }}<template v-if="summary.availableCopyCount"> · {{ summary.availableCopyCount }} 张</template>
      </el-button>
      <div v-if="summary.directCopyCount && summary.sharedCopyCount" class="muted">本行 {{ summary.directCopyCount }} · 共版 {{ summary.sharedCopyCount }}</div>
      <div v-if="summary.pendingIssueCount" class="pending">{{ copyStatusEnum.getLabel(copyStatusEnum.REQUESTED.value) }} {{ summary.pendingIssueCount }} 张</div>
      <div v-if="summary.pendingReceiveCount" class="pending">{{ copyStatusEnum.getLabel(copyStatusEnum.ISSUED.value) }} {{ summary.pendingReceiveCount }} 张</div>
    </template>
    <span v-else class="muted">底片情况未加载</span>
  </div>
</template>
<script setup lang="ts">
import type { FilmStyleCopySummary } from '@/api/product/film'
import { FilmStyleCopyAvailabilityEnum as availabilityEnum, FilmCopyStatusEnum as copyStatusEnum } from '@/enums/product/film'
defineProps<{ summary?: FilmStyleCopySummary | null }>()
const emit = defineEmits<{ view: [] }>()
</script>
<style scoped>
.style-copy-status { line-height: 1.5; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.pending { color: var(--el-color-warning-dark-2); font-size: 12px; }
</style>
