<template>
  <div class="material-category-config">
    <CategoryPage
      v-if="listMounted"
      v-show="!categoryId"
      @attribute-config="openAttributeConfig"
    />
    <AttributeConfigPage
      v-if="categoryId"
      :key="categoryId"
      :category-id="categoryId"
      @back="backToList"
    />
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: 'MaterialCategoryConfig' })
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import CategoryPage from './category.vue'
import AttributeConfigPage from './attribute-config.vue'

const route = useRoute()
const router = useRouter()

function parseCategoryId(value: unknown): number | undefined {
  const raw = Array.isArray(value) ? value[0] : value
  const id = Number(raw)
  return Number.isInteger(id) && id > 0 ? id : undefined
}

const categoryId = computed(() => parseCategoryId(route.query.categoryId))
// 从列表进入子页时保留列表实例（筛选条件不丢失）；直接打开 ?categoryId= 时先不挂载列表，返回时再加载。
const listMounted = ref(!categoryId.value)
watch(categoryId, (id) => {
  if (!id) listMounted.value = true
})

function changeCategoryQuery(id?: number) {
  const query: LocationQueryRaw = { ...route.query }
  if (id == null) delete query.categoryId
  else query.categoryId = String(id)
  router.push({ path: route.path, query })
}

function openAttributeConfig(id: number) {
  changeCategoryQuery(id)
}

function backToList() {
  changeCategoryQuery()
}
</script>

<style scoped>
.material-category-config {
  padding: 12px 16px 20px;
}
</style>
