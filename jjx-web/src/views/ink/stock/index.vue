<template>
  <div class="ink-stock-page">
    <el-tabs v-model="tab">
      <!-- dev-20261213-006拥有页面骨架及位置页签；007在此接入独立库存页签组件。 -->
      <el-tab-pane label="位置" name="location"><InkLocationPanel /></el-tab-pane>
    </el-tabs>
  </div>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import InkLocationPanel from './components/InkLocationPanel.vue'
defineOptions({ name: 'InkStock' })
const tab = ref('location')
</script>
<style scoped>
.ink-stock-page {
  padding: 20px;
}
</style>
