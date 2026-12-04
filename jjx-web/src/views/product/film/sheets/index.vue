<template>
  <div class="app-container">
    <el-alert type="info" show-icon :closable="false" title="旧「菲林片」已退役，正在转到「实体底片」…" />
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'

defineOptions({ name: 'FilmSheets' })
const router = useRouter()
onMounted(() => { void router.replace('/engineering/film-model-copies') })
</script>
