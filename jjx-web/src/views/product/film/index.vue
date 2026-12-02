<template>
  <div class="legacy-film-page">
    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="本页已由「菲林档案」取代（工程管理 → 菲林档案），此处仅保留历史查询与回滚入口。"
    />
    <FilmManagement />
  </div>
</template>

<script setup lang="ts">
import FilmManagement from './components/FilmManagement.vue'
defineOptions({ name: 'EngineeringFilm' })
</script>

<style scoped>
.legacy-film-page :deep(.el-alert) {
  margin-bottom: 12px;
}
</style>
