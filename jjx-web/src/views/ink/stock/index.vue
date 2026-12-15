<template>
  <div class="ink-stock-page">
    <el-tabs v-model="tab">
      <!-- 007：库存页签按色号记账；位置页签已迁到油墨管理下的独立菜单“油墨库位”。 -->
      <el-tab-pane label="库存" name="stock"><InkStockPanel /></el-tab-pane>
    </el-tabs>
  </div>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import InkStockPanel from './components/InkStockPanel.vue'
defineOptions({ name: 'InkStock' })
const tab = ref('stock')
</script>
<style scoped>
.ink-stock-page {
  padding: 20px;
}
</style>
