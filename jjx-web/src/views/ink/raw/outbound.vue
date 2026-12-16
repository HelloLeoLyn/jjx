<template>
  <OutboundList scope="INK" base-path="/ink/raw/outbound" />
</template>

<script setup lang="ts">
import OutboundList from '@/views/inventory/outbound/index.vue'

defineOptions({ name: 'InkRawOutbound' })
</script>
