<template>
  <div class="app-container">
    <el-alert type="info" show-icon :closable="false" title="旧「菲林管理」已退役，正在转到「菲林档案」…" />
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'

defineOptions({ name: 'EngineeringFilm' })
const router = useRouter()
onMounted(() => { void router.replace('/engineering/film-model-records') })
</script>
