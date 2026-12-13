<template>
  <AppDialog v-model="visible" title="色号查色" width="min(1000px, 96vw)" destroy-on-close>
    <ColorReferencePanel :active="visible" />
    <template #footer><el-button @click="visible = false">关闭</el-button></template>
  </AppDialog>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import ColorReferencePanel from './ColorReferencePanel.vue'
defineOptions({ name: 'ColorReferenceDialog' })
const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
</script>
