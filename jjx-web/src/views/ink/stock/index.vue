<template>
  <div class="ink-stock-page">
    <el-tabs v-model="tab">
      <!-- 007：库存页签按色号记账；006 的位置页签保留，移库不产生流水。 -->
      <el-tab-pane label="库存" name="stock"><InkStockPanel /></el-tab-pane>
      <el-tab-pane label="位置" name="location"><InkLocationPanel /></el-tab-pane>
    </el-tabs>
  </div>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import InkLocationPanel from './components/InkLocationPanel.vue'
import InkStockPanel from './components/InkStockPanel.vue'
defineOptions({ name: 'InkStock' })
const tab = ref('stock')
</script>
<style scoped>
.ink-stock-page {
  padding: 20px;
}
</style>
