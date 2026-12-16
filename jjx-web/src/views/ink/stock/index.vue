<template>
  <div class="ink-stock-page">
    <InkStockPanel />
  </div>
</template>
<script setup lang="ts">
import InkStockPanel from './components/InkStockPanel.vue'
defineOptions({ name: 'InkStock' })
</script>
<style scoped>
.ink-stock-page {
  padding: 20px;
}
</style>
