<template>
  <OutboundCreate scope="INK" back-path="/ink/raw/outbound" />
</template>

<script setup lang="ts">
import OutboundCreate from '@/views/inventory/outbound/create.vue'

defineOptions({ name: 'InkRawOutboundCreate' })
</script>
