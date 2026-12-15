<template>
  <div class="ink-location-page">
    <InkLocationPanel />
  </div>
</template>
<script setup lang="ts">
import InkLocationPanel from '@/views/ink/stock/components/InkLocationPanel.vue'
defineOptions({ name: 'InkLocation' })
</script>
<style scoped>
.ink-location-page {
  padding: 20px;
}
</style>
