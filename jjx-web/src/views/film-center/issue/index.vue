<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="出片"
      desc="选产品 → 勾样式行（可多选）→ 选版本 → 生成实体片。只出勾选行；一张片可以覆盖多行，后续晒版按覆盖样式走。"
      active="issue"
    />

    <el-card shadow="never" class="selector-card">
      <div class="selector-line">
        <span class="selector-label">产品</span>
        <el-select v-model="selectedProductId" style="width: 280px" @change="onProductChange">
          <el-option
            v-for="product in products"
            :key="product.id"
            :label="`${product.code} ${product.name}`"
            :value="product.id"
          />
        </el-select>
        <span class="selector-label">出片版本</span>
        <el-radio-group v-model="versionMode">
          <el-radio v-for="option in versionOptions" :key="option.value" :value="option.value">
            {{ option.label }}
          </el-radio>
        </el-radio-group>
      </div>
    </el-card>

    <el-card shadow="never" class="style-card">
      <template #header>
        <div class="card-head">
          <span class="card-title">样式行 <span class="muted">已选 {{ selectedCount }} 行</span></span>
          <div class="card-actions">
            <el-button link type="primary" @click="selectAll">全选</el-button>
            <el-button link @click="clearSelection">清空</el-button>
            <el-button type="primary" :icon="Plus" :disabled="!selectedCount" @click="generate">生成实体片</el-button>
          </div>
        </div>
      </template>
      <el-table :data="styles" border size="small" row-key="id">
        <el-table-column width="52" align="center">
          <template #default="{ row }">
            <el-checkbox
              :model-value="selectedIds.includes(row.id)"
              @change="toggleStyle(row.id)"
            />
          </template>
        </el-table-column>
        <el-table-column label="缩略图" width="66" align="center">
          <template #default="{ row }">
            <el-image :src="row.image" fit="cover" class="thumb" />
          </template>
        </el-table-column>
        <el-table-column prop="styleNo" label="样式号" width="132" />
        <el-table-column prop="name" label="名称" width="100" />
        <el-table-column prop="colorNo" label="色号" width="88" />
        <el-table-column prop="printMethod" label="印法" width="76" />
        <el-table-column label="当前生效版本" width="116" align="center">
          <template #default="{ row }">V{{ row.effectiveVersion }}</template>
        </el-table-column>
        <el-table-column label="本单出片版本" width="116" align="center">
          <template #default="{ row }">
            <el-tag size="small" type="info">V{{ versionForRow(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="88" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="styleStateEnum.getTagProps(row.status).type">
              {{ styleStateEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
      <p class="table-note">
        演示值：出片不调用后端，直接写入模块内 mock；「按行生效版本」会为每行取自己的生效版本。
      </p>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">实体片列表 <span class="muted">该产品共 {{ copies.length }} 张（本次新增会高亮）</span></span>
          <el-button link type="primary" @click="goCopies">去实体片页</el-button>
        </div>
      </template>
      <el-table :data="copies" border stripe size="small">
        <el-table-column prop="no" label="片号" width="140">
          <template #default="{ row }">
            <span>{{ row.no }}</span>
            <el-tag v-if="lastIssued.includes(row.id)" size="small" type="success" class="new-tag">本次新增</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="覆盖样式" min-width="260">
          <template #default="{ row }">
            <el-tag v-for="cover in row.covers" :key="`${row.id}-${cover.styleId}`" size="small" class="cover-tag">
              {{ styleById(cover.styleId)?.styleNo || cover.styleId }} · V{{ cover.versionNo }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="92" align="center">
          <template #default="{ row }">{{ copyVersionLabel(row) }}</template>
        </el-table-column>
        <el-table-column prop="sourceLabel" label="来源" min-width="200" show-overflow-tooltip />
        <el-table-column label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="copyStateEnum.getTagProps(row.status).type">
              {{ copyStateEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="登记时间" width="160" />
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { FilmCenterCopyStateEnum as copyStateEnum, FilmCenterStyleStateEnum as styleStateEnum } from '../enums'
import {
  copyVersionLabel,
  filmCenterStore,
  issueFilmCopies,
  productStyles,
  styleById,
} from '../mock'
import type { FilmStyle, IssueVersionMode } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')
const styles = computed(() => productStyles(selectedProductId.value))
const selectedIds = ref<string[]>([])
const versionMode = ref<IssueVersionMode>('ROW')
const versionOptions = [
  { value: 'ROW', label: '按行生效版本' },
  { value: 'V1', label: '统一 V1' },
  { value: 'V2', label: '统一 V2' },
] as const

const selectedCount = computed(() => selectedIds.value.length)
const copies = computed(() =>
  filmCenterStore.copies
    .filter((copy) => copy.productId === selectedProductId.value)
    .slice()
    .sort((left, right) => right.createdAt.localeCompare(left.createdAt))
)
const lastIssued = computed(() => filmCenterStore.ui.lastIssuedCopyIds)

function versionForRow(style: FilmStyle): number {
  return versionMode.value === 'ROW' ? style.effectiveVersion : Number(versionMode.value.slice(1))
}

function toggleStyle(styleId: string) {
  if (selectedIds.value.includes(styleId)) {
    selectedIds.value = selectedIds.value.filter((id) => id !== styleId)
  } else {
    selectedIds.value = [...selectedIds.value, styleId]
  }
}

function selectAll() {
  selectedIds.value = styles.value.map((style) => style.id)
}

function clearSelection() {
  selectedIds.value = []
}

function onProductChange() {
  selectedIds.value = []
  filmCenterStore.ui.focusProductId = selectedProductId.value
}

function generate() {
  try {
    const copy = issueFilmCopies({
      productId: selectedProductId.value,
      styleIds: selectedIds.value,
      versionMode: versionMode.value,
    })
    ElMessage.success(`已生成实体片 ${copy.no}（覆盖 ${copy.covers.length} 行）`)
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

function goCopies() {
  filmCenterStore.ui.focusProductId = selectedProductId.value
  go('/film-center/copies')
}

defineExpose({
  selectedProductId,
  selectedIds,
  versionMode,
  copies,
  toggleStyle,
  selectAll,
  clearSelection,
  onProductChange,
  generate,
})
</script>

<style scoped>
.selector-card {
  margin-bottom: 14px;
}
.selector-line {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.selector-label {
  font-weight: 600;
  color: #303133;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.card-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.thumb {
  width: 40px;
  height: 40px;
  border-radius: 4px;
}
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.new-tag {
  margin-left: 6px;
}
.cover-tag {
  margin: 2px 4px 2px 0;
}
.muted {
  color: #909399;
  font-size: 12px;
  font-weight: 400;
}
</style>
