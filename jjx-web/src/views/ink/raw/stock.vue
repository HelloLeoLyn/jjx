<template>
  <InventoryStockList scope="INK" transaction-path="/ink/raw/transaction" />
</template>

<script setup lang="ts">
import InventoryStockList from '@/views/inventory/stock/index.vue'

defineOptions({ name: 'InkRawStock' })
</script>
