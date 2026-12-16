<template>
  <div class="material-category-config">
    <el-tabs v-model="activeTab" class="category-config-tabs">
      <el-tab-pane label="分类" name="category">
        <CategoryPage />
      </el-tab-pane>
      <el-tab-pane label="属性模板" name="template" lazy>
        <AttributeTemplatePage v-if="visited.template" />
      </el-tab-pane>
      <el-tab-pane label="命名与规格" name="naming" lazy>
        <NamingRulePage v-if="visited.naming" />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import CategoryPage from './category.vue'
import AttributeTemplatePage from './attribute-template.vue'
import NamingRulePage from './naming-rule.vue'

defineOptions({ name: 'MaterialCategoryConfig' })

type CategoryConfigTab = 'category' | 'template' | 'naming'

const activeTab = ref<CategoryConfigTab>('category')
// 首次进入页签才挂载，离开后保留组件实例与未保存草稿；复用原页面组件，不重复发请求。
const visited = reactive<Record<CategoryConfigTab, boolean>>({
  category: true,
  template: false,
  naming: false,
})
watch(
  activeTab,
  (tab) => {
    visited[tab] = true
  },
  { flush: 'sync' }
)
</script>

<style scoped>
.material-category-config {
  padding: 12px 16px 20px;
}
.material-category-config :deep(.category-config-tabs > .el-tabs__content) {
  overflow: visible;
}
</style>
