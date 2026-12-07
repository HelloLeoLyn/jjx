<template>
  <el-tooltip :content="`演示值：${tip}`" placement="top">
    <span class="film-demo-value">{{ text }}</span>
  </el-tooltip>
</template>

<script setup lang="ts">
defineProps<{
  text: string | number
  tip: string
}>()
</script>

<style scoped>
.film-demo-value {
  color: #606266;
  border-bottom: 1px dashed #c0c4cc;
  cursor: help;
}
</style>
