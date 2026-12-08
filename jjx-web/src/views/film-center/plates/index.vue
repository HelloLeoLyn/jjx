<template>
  <div class="app-container film-center-page">
    <FilmPageHeader title="网版" desc="从可用底片晒版，勾选本次实际覆盖的色版；支持跨产品共版。洗版与报废保留来源版本及历史覆盖记录。" active="plates" />
    <el-card shadow="never" class="expose-card">
      <template #header><strong>从底片晒版</strong></template>
      <el-form inline>
        <el-form-item label="产品筛选">
          <el-select v-model="selectedProductId" clearable placeholder="全部产品" style="width: 240px" @change="onProductChange">
            <el-option v-for="product in products" :key="product.id" :label="`${product.code} ${product.name}`" :value="product.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="可用底片">
          <el-select v-model="selectedCopyId" style="width: 360px" placeholder="选择可用底片">
            <el-option v-for="copy in availableCopies" :key="copy.id" :value="copy.id" :label="`${copy.no} · ${coveredProductLabel(copy.covers)} · ${copyVersionLabel(copy)}`" />
          </el-select>
        </el-form-item>
      </el-form>
      <template v-if="selectedCopy">
        <p>本次实际覆盖色版（仅允许选择来源底片中的色版）</p>
        <el-checkbox-group v-model="actualStyleIds" class="actual-covers">
          <el-checkbox v-for="cover in selectedCopy.covers" :key="cover.styleId" :value="cover.styleId">{{ productById(styleById(cover.styleId)?.productId || '')?.name }} · {{ styleLabel(cover.styleId) }} · V{{ cover.versionNo }}</el-checkbox>
        </el-checkbox-group>
        <el-button type="primary" :disabled="!actualStyleIds.length" @click="expose">晒版并记录实际覆盖</el-button>
      </template>
      <p v-else>暂无可用底片，请在底片页出片。</p>
    </el-card>
    <el-card shadow="never">
      <template #header>
        <div class="list-head"><strong>网版列表 · {{ filtered.length }} 块</strong>
          <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 150px"><el-option v-for="item in plateEnum.items" :key="item.value" :label="item.label" :value="item.value" /></el-select>
          <el-input v-model="keyword" clearable placeholder="网版号 / 来源底片" style="width: 240px" />
        </div>
      </template>
      <el-table :data="filtered" border row-key="id">
        <el-table-column prop="no" label="网版号" width="150" />
        <el-table-column label="覆盖产品" min-width="140"><template #default="{ row }">{{ coveredProductLabel(row.covers) }}</template></el-table-column>
        <el-table-column label="实际覆盖色版与来源版本" min-width="250"><template #default="{ row }"><div v-for="cover in row.covers" :key="cover.styleId">{{ styleLabel(cover.styleId) }} · V{{ cover.versionNo }} <span v-if="cover.sourceChangeNo">· {{ cover.sourceChangeNo }}</span></div></template></el-table-column>
        <el-table-column prop="copyId" label="来源底片" width="150" />
        <el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="plateEnum.getTagProps(row.status).type">{{ plateEnum.getLabel(row.status) }}</el-tag></template></el-table-column>
        <el-table-column label="操作历史" min-width="230"><template #default="{ row }"><div>晒版 {{ row.createdAt }}</div><div v-for="(event, index) in row.history || []" :key="index">{{ plateEnum.getLabel(event.from) }} → {{ plateEnum.getLabel(event.to) }} {{ event.at }}</div><div v-if="row.washedAt && !row.history?.length">洗版 {{ row.washedAt }}</div></template></el-table-column>
        <el-table-column label="操作" width="220" fixed="right"><template #default="{ row }">
          <el-button v-if="row.status === plateEnum.RELEASED.value" link @click="changePlate(row, plateEnum.WASHED.value)">洗版</el-button>
          <el-button v-if="row.status !== plateEnum.SCRAPPED.value" link type="danger" @click="changePlate(row, plateEnum.SCRAPPED.value)">报废</el-button>
          <el-button link type="primary" @click="openTrace(row)">追溯链</el-button>
        </template></el-table-column>
      </el-table>
      <p class="hint">原型：晒版、洗版、报废仅写 mock；已洗版或报废的网版不参与可用匹配，历史覆盖色版不删除。</p>
    </el-card>
  </div>
</template>
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { FilmCenterCopyStateEnum as copyEnum, FilmCenterPlateStateEnum as plateEnum } from '../enums'
import { copyVersionLabel, coveredProductIds, coveredProductLabel, filmCenterStore, plateFromCopy, productById, scrapFilmPlate, styleById, styleLabel, washFilmPlate } from '../mock'
import type { FilmPlate } from '../mock'
import { useFilmCenterNav } from '../nav'
const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref('')
const availableCopies = computed(() => filmCenterStore.copies.filter((copy) => copy.status === copyEnum.AVAILABLE.value && (!selectedProductId.value || coveredProductIds(copy.covers).includes(selectedProductId.value))))
const selectedCopyId = ref(availableCopies.value.find((row) => row.id === filmCenterStore.ui.focusCopyId)?.id || availableCopies.value[0]?.id || '')
const selectedCopy = computed(() => availableCopies.value.find((copy) => copy.id === selectedCopyId.value))
const actualStyleIds = ref<string[]>([])
watch(selectedCopy, (copy) => { actualStyleIds.value = copy?.covers.map((cover) => cover.styleId) || [] }, { immediate: true })
const statusFilter = ref('')
const keyword = ref('')
const filtered = computed(() => filmCenterStore.plates.filter((plate) => {
  if (selectedProductId.value && !coveredProductIds(plate.covers).includes(selectedProductId.value)) return false
  if (statusFilter.value && plate.status !== statusFilter.value) return false
  return `${plate.no} ${plate.copyId}`.toLowerCase().includes(keyword.value.trim().toLowerCase())
}))
function onProductChange() { selectedCopyId.value = availableCopies.value[0]?.id || '' }
function expose() {
  if (!selectedCopy.value) return ElMessage.warning('请选择可用底片')
  try { const plate = plateFromCopy(selectedCopy.value.id, actualStyleIds.value); ElMessage.success(`已晒版 ${plate.no}，实际覆盖 ${plate.covers.length} 行`) }
  catch (error: any) { ElMessage.warning(error.message) }
}
function changePlate(plate: FilmPlate, target: string) {
  try { target === plateEnum.WASHED.value ? washFilmPlate(plate.id) : scrapFilmPlate(plate.id); ElMessage.success('网版状态及历史已记录') }
  catch (error: any) { ElMessage.warning(error.message) }
}
function openTrace(plate: FilmPlate) {
  filmCenterStore.ui.focusProductId = coveredProductIds(plate.covers)[0] || ''
  filmCenterStore.ui.focusCopyId = plate.copyId
  go('/film-center/trace')
}
</script>
<style scoped>
.expose-card { margin-bottom: 16px; }
.actual-covers { display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: 16px; }
.list-head { display: flex; flex-wrap: wrap; gap: 16px; align-items: center; }
.hint { color: var(--el-text-color-secondary); line-height: 24px; }
</style>
