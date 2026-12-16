<template>
  <span class="formula-color" :class="{ large }">
    <span
      class="color-chip"
      :class="{ empty: !hex }"
      :style="chipStyle"
      :title="hex || '未取得档案色值'"
      aria-hidden="true"
    />
    <span class="color-text"
      ><strong>{{ code || '未选择色号' }}</strong
      ><small v-if="large">{{ hex || '未取得档案色值' }}</small></span
    >
  </span>
</template>
<script setup lang="ts">
import { computed } from 'vue'
const props = defineProps<{ code: string; hex?: string | null; large?: boolean }>()
const chipStyle = computed(() => ({
  backgroundColor: props.hex && /^#[0-9a-f]{6}$/i.test(props.hex) ? props.hex : 'transparent',
}))
</script>
<style scoped>
.formula-color {
  display: inline-flex;
  gap: 10px;
  align-items: center;
  min-width: 0;
  max-width: 100%;
}
.color-chip {
  width: 26px;
  height: 26px;
  flex: none;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
}
.color-chip.empty {
  border-style: dashed;
  background-image: linear-gradient(
    45deg,
    var(--el-fill-color-light) 25%,
    transparent 25%,
    transparent 75%,
    var(--el-fill-color-light) 75%
  );
  background-size: 8px 8px;
}
.color-text {
  display: flex;
  flex-direction: column;
  gap: 4px;
  overflow: hidden;
}
.color-text strong {
  font-size: 14px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.color-text small {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.large .color-chip {
  width: 44px;
  height: 44px;
  border-radius: 8px;
}
.large .color-text strong {
  font-size: 18px;
}
</style>
