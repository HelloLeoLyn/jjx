<template>
  <el-card shadow="never" class="film-page-header">
    <div class="film-head-row">
      <div class="film-head-main">
        <el-breadcrumb separator="/">
          <el-breadcrumb-item>菲林中心</el-breadcrumb-item>
          <el-breadcrumb-item>{{ title }}</el-breadcrumb-item>
        </el-breadcrumb>
        <h2 class="film-page-title">{{ title }}</h2>
        <p class="film-page-desc">{{ desc }}</p>
      </div>
      <el-tag type="warning" effect="plain" class="film-proto-tag">原型 · 演示数据</el-tag>
    </div>
    <div class="film-nav">
      <el-button
        v-for="menu in menus"
        :key="menu.key"
        link
        class="film-nav-item"
        :class="{ 'is-active': menu.key === active }"
        @click="go(menu.path)"
      >
        {{ menu.label }}
      </el-button>
    </div>
  </el-card>
</template>

<script setup lang="ts">
import { FILM_CENTER_MENUS, useFilmCenterNav } from '../nav'

defineProps<{
  title: string
  desc: string
  active: string
}>()

const menus = FILM_CENTER_MENUS
const { go } = useFilmCenterNav()
</script>

<style scoped>
.film-page-header {
  margin-bottom: 14px;
}
.film-head-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.film-head-main {
  min-width: 0;
}
.film-page-title {
  margin: 8px 0 4px;
  font-size: 20px;
  font-weight: 600;
  color: #303133;
}
.film-page-desc {
  margin: 0;
  color: #909399;
  font-size: 12px;
  line-height: 20px;
}
.film-proto-tag {
  flex: none;
  margin-top: 4px;
}
.film-nav {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 14px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
}
.film-nav-item {
  padding: 0;
  font-size: 13px;
  color: #606266;
}
.film-nav-item.is-active {
  color: var(--el-color-primary);
  font-weight: 600;
}
</style>
