<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="晒版与网版"
      desc="从「可用」实体片晒版，网版继承实体片的覆盖样式；网版状态区分已放行 / 已洗版 / 报废，可回查整链。"
      active="plates"
    />

    <el-card shadow="never" class="expose-card">
      <template #header>
        <div class="card-title">从实体片晒版</div>
      </template>
      <div class="expose-line">
        <span class="field-label">产品</span>
        <el-select v-model="selectedProductId" style="width: 240px" @change="onProductChange">
          <el-option
            v-for="product in products"
            :key="product.id"
            :label="`${product.code} ${product.name}`"
            :value="product.id"
          />
        </el-select>
        <span class="field-label">可用实体片</span>
        <el-select v-model="selectedCopyId" style="width: 340px" placeholder="选择可用实体片">
          <el-option
            v-for="copy in availableCopies"
            :key="copy.id"
            :label="`${copy.no} · 覆盖 ${copy.covers.length} 行 · ${copyVersionLabel(copy)}`"
            :value="copy.id"
          />
        </el-select>
        <el-button type="primary" :icon="Plus" :disabled="!selectedCopy" @click="expose">晒版</el-button>
      </div>
      <div v-if="selectedCopy" class="coverage-preview">
        <span class="field-label">将覆盖</span>
        <el-tag v-for="cover in selectedCopy.covers" :key="`${selectedCopy.id}-${cover.styleId}`" size="small" class="cover-tag">
          {{ styleLabel(cover.styleId) }} · V{{ cover.versionNo }}
        </el-tag>
        <span class="muted">来源片 {{ selectedCopy.no }}</span>
      </div>
      <p v-if="!availableCopies.length" class="muted">当前产品没有「可用」实体片，请先去出片页生成。</p>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">网版列表 <span class="muted">共 {{ filtered.length }} 块（演示）</span></span>
          <div class="filters">
            <el-select v-model="statusFilter" clearable placeholder="全部状态" size="small" style="width: 130px">
              <el-option v-for="item in plateStateEnum.items" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
            <el-input v-model="keyword" clearable size="small" placeholder="网版号 / 来源片" style="width: 180px" />
          </div>
        </div>
      </template>
      <el-table :data="filtered" border stripe size="small" row-key="id">
        <el-table-column prop="no" label="网版号" width="140" />
        <el-table-column label="产品" width="150">
          <template #default="{ row }">{{ productLabel(row.productId) }}</template>
        </el-table-column>
        <el-table-column label="覆盖样式" min-width="280">
          <template #default="{ row }">
            <el-tag v-for="cover in row.covers" :key="`${row.id}-${cover.styleId}`" size="small" class="cover-tag">
              {{ styleLabel(cover.styleId) }} · V{{ cover.versionNo }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="copyId" label="来源实体片" width="132" />
        <el-table-column label="状态" width="88" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="plateStateEnum.getTagProps(row.status).type">
              {{ plateStateEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="晒版 / 洗版时间" width="190">
          <template #default="{ row }">
            <div>{{ row.createdAt }}</div>
            <div v-if="row.washedAt" class="muted">洗版 {{ row.washedAt }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openTrace(row)">追溯链</el-button>
          </template>
        </el-table-column>
      </el-table>
      <p class="table-note">
        演示值：晒版只写 mock；新网版会立即出现在齐套匹配的候选里；已洗版/报废不参与匹配。
      </p>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { FilmCenterCopyStateEnum as copyStateEnum, FilmCenterPlateStateEnum as plateStateEnum } from '../enums'
import {
  copyVersionLabel,
  filmCenterStore,
  plateFromCopy,
  productById,
  styleLabel,
} from '../mock'
import type { FilmPlate } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')
const availableCopies = computed(() =>
  filmCenterStore.copies.filter(
    (copy) => copy.productId === selectedProductId.value && copy.status === copyStateEnum.AVAILABLE.value
  )
)
const initialCopy =
  filmCenterStore.copies.find(
    (copy) =>
      copy.id === filmCenterStore.ui.focusCopyId &&
      copy.productId === selectedProductId.value &&
      copy.status === copyStateEnum.AVAILABLE.value
  ) || availableCopies.value[0]
const selectedCopyId = ref(initialCopy?.id || '')
const statusFilter = ref('')
const keyword = ref('')

const selectedCopy = computed(() => filmCenterStore.copies.find((copy) => copy.id === selectedCopyId.value))
const filtered = computed(() =>
  filmCenterStore.plates.filter((plate) => {
    if (plate.productId !== selectedProductId.value) return false
    if (statusFilter.value && plate.status !== statusFilter.value) return false
    if (keyword.value.trim()) {
      const text = keyword.value.trim().toLowerCase()
      if (!`${plate.no} ${plate.copyId}`.toLowerCase().includes(text)) return false
    }
    return true
  })
)

function onProductChange() {
  selectedCopyId.value = availableCopies.value[0]?.id || ''
  filmCenterStore.ui.focusProductId = selectedProductId.value
}

function productLabel(productId: string): string {
  const product = productById(productId)
  return product ? `${product.code} ${product.name}` : productId
}

function expose() {
  if (!selectedCopy.value) {
    ElMessage.warning('请选择可用实体片')
    return
  }
  try {
    const plate = plateFromCopy(selectedCopy.value.id)
    ElMessage.success(`已晒版 ${plate.no}，覆盖 ${plate.covers.length} 个样式`)
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

function openTrace(plate: FilmPlate) {
  filmCenterStore.ui.focusProductId = plate.productId
  filmCenterStore.ui.focusCopyId = plate.copyId
  go('/film-center/trace')
}

defineExpose({ selectedProductId, selectedCopyId, availableCopies, filtered, expose, onProductChange })
</script>

<style scoped>
.expose-card {
  margin-bottom: 14px;
}
.expose-line {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.field-label {
  font-weight: 600;
  color: #303133;
}
.coverage-preview {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
}
.cover-tag {
  margin: 0;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.filters {
  display: flex;
  gap: 8px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
