<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="色版明细"
      desc="选中一个色版行，看它的版本历史、关联实体片与关联网版；版本按行推进，同一产品其它行可以仍在旧版本。"
      active="styles"
    />

    <div class="style-layout">
      <el-card shadow="never" class="side-card">
        <div class="side-head">产品</div>
        <el-select v-model="selectedProductId" style="width: 100%" @change="onProductChange">
          <el-option
            v-for="product in products"
            :key="product.id"
            :label="`${product.code} ${product.name}`"
            :value="product.id"
          />
        </el-select>
        <div class="side-head side-head-gap">色版行</div>
        <div class="style-list">
          <div
            v-for="style in styles"
            :key="style.id"
            class="style-item"
            :class="{ 'is-active': style.id === selectedStyleId }"
            @click="selectStyle(style.id)"
          >
            <el-image :src="style.image" fit="cover" class="style-thumb" />
            <div class="style-info">
              <div class="style-no">{{ style.styleNo }}</div>
              <div class="style-name">{{ style.name }} · {{ style.colorNo }}</div>
              <div class="style-meta">V{{ style.effectiveVersion }} · {{ styleStateEnum.getLabel(style.status) }}</div>
            </div>
          </div>
        </div>
      </el-card>

      <div v-if="selectedStyle" class="style-main">
        <el-card shadow="never" class="detail-card">
          <div class="detail-head">
            <div>
              <div class="detail-title">{{ selectedStyle.styleNo }} {{ selectedStyle.name }}</div>
              <div class="detail-sub">{{ productLabel(selectedStyle.productId) }} · 菲林 {{ filmNo(selectedStyle.productId) }}</div>
            </div>
            <div class="detail-actions">
              <el-button type="primary" plain @click="openChange(selectedStyle)">改色</el-button>
              <el-button type="success" plain @click="openIssue(selectedStyle)">出片</el-button>
              <el-button @click="openTrace(selectedStyle)">整链追溯</el-button>
            </div>
          </div>
          <el-descriptions :column="4" border size="small">
            <el-descriptions-item label="色版号">{{ selectedStyle.styleNo }}</el-descriptions-item>
            <el-descriptions-item label="名称">
              {{ selectedStyle.name }}
              <span v-if="selectedStyle.previousName" class="muted">（原 {{ selectedStyle.previousName }}）</span>
            </el-descriptions-item>
            <el-descriptions-item label="色号">
              {{ selectedStyle.colorNo }}
              <span v-if="selectedStyle.previousColorNo" class="muted">（原 {{ selectedStyle.previousColorNo }}）</span>
            </el-descriptions-item>
            <el-descriptions-item label="印法">{{ selectedStyle.printMethod }}</el-descriptions-item>
            <el-descriptions-item label="表面效果">{{ selectedStyle.surface }}</el-descriptions-item>
            <el-descriptions-item label="目数">{{ selectedStyle.mesh }} 目</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag size="small" :type="styleStateEnum.getTagProps(selectedStyle.status).type">
                {{ styleStateEnum.getLabel(selectedStyle.status) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="生效版本">
              <el-tag size="small" :type="selectedStyle.effectiveVersion > 1 ? 'warning' : 'info'">
                V{{ selectedStyle.effectiveVersion }}
              </el-tag>
            </el-descriptions-item>
          </el-descriptions>
          <div class="detail-image">
            <el-image
              :src="selectedStyle.image"
              :preview-src-list="[selectedStyle.image]"
              preview-teleported
              fit="cover"
              class="detail-thumb"
            />
            <span class="muted">演示图：本地 SVG，占位用</span>
          </div>
        </el-card>

        <el-row :gutter="14">
          <el-col :span="12">
            <el-card shadow="never" class="section-card">
              <template #header><div class="card-title">版本历史时间线</div></template>
              <el-timeline>
                <el-timeline-item
                  v-for="item in historyDesc"
                  :key="item.versionNo"
                  :timestamp="item.at"
                  placement="top"
                  :type="item.current ? 'primary' : 'info'"
                >
                  <div class="timeline-row">
                    <el-tag size="small" :type="item.current ? 'success' : 'info'">V{{ item.versionNo }}</el-tag>
                    <strong>{{ item.title }}</strong>
                    <el-tag v-if="item.current" size="small" type="warning">当前生效</el-tag>
                  </div>
                  <div class="muted">
                    色号 {{ item.colorNo }}
                    <template v-if="item.changeNo"> · 变更单 {{ item.changeNo }}</template>
                  </div>
                </el-timeline-item>
              </el-timeline>
              <p v-if="!historyDesc.length" class="muted">暂无版本记录</p>
            </el-card>
          </el-col>
          <el-col :span="12">
            <el-card shadow="never" class="section-card">
              <template #header><div class="card-title">关联实体片 <span class="muted">{{ relatedCopies.length }} 张</span></div></template>
              <el-table :data="relatedCopies" size="small" border>
                <el-table-column prop="no" label="片号" width="124" />
                <el-table-column label="覆盖版本" width="84" align="center">
                  <template #default="{ row }">{{ coverVersionLabel(row) }}</template>
                </el-table-column>
                <el-table-column label="状态" width="80" align="center">
                  <template #default="{ row }">
                    <el-tag size="small" :type="copyStateEnum.getTagProps(row.status).type">
                      {{ copyStateEnum.getLabel(row.status) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column prop="createdAt" label="登记时间" min-width="146" />
              </el-table>
            </el-card>
          </el-col>
        </el-row>

        <el-card shadow="never">
          <template #header><div class="card-title">关联网版 <span class="muted">{{ relatedPlates.length }} 块</span></div></template>
          <el-table :data="relatedPlates" size="small" border>
            <el-table-column prop="no" label="网版号" width="136" />
            <el-table-column prop="copyId" label="来源实体片" width="140" />
            <el-table-column label="覆盖版本" width="100" align="center">
              <template #default="{ row }">{{ plateCoverVersionLabel(row) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="96" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="plateStateEnum.getTagProps(row.status).type">
                  {{ plateStateEnum.getLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="晒版时间" min-width="150" />
          </el-table>
        </el-card>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import {
  FilmCenterCopyStateEnum as copyStateEnum,
  FilmCenterPlateStateEnum as plateStateEnum,
  FilmCenterStyleStateEnum as styleStateEnum,
} from '../enums'
import {
  filmCenterStore,
  openChangeForStyle,
  productById,
  productStyles,
  styleById,
  styleVersionHistory,
} from '../mock'
import type { FilmCopy, FilmPlate, FilmStyle } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')
const styles = computed(() => productStyles(selectedProductId.value))
const selectedStyleId = ref(
  styleById(filmCenterStore.ui.focusStyleId)?.productId === selectedProductId.value
    ? filmCenterStore.ui.focusStyleId
    : styles.value[0]?.id || ''
)
const selectedStyle = computed(() => styleById(selectedStyleId.value))
const historyDesc = computed(() => (selectedStyle.value ? styleVersionHistory(selectedStyle.value).slice().reverse() : []))

const relatedCopies = computed<FilmCopy[]>(() => {
  const style = selectedStyle.value
  if (!style) return []
  return filmCenterStore.copies.filter((copy) => copy.covers.some((cover) => cover.styleId === style.id))
})

const relatedPlates = computed<FilmPlate[]>(() => {
  const style = selectedStyle.value
  if (!style) return []
  return filmCenterStore.plates.filter((plate) => plate.covers.some((cover) => cover.styleId === style.id))
})

function selectStyle(styleId: string) {
  selectedStyleId.value = styleId
  filmCenterStore.ui.focusStyleId = styleId
}

function onProductChange() {
  selectedStyleId.value = styles.value[0]?.id || ''
  filmCenterStore.ui.focusProductId = selectedProductId.value
  filmCenterStore.ui.focusStyleId = selectedStyleId.value
}

function productLabel(productId: string): string {
  const product = productById(productId)
  return product ? `${product.code} ${product.name}` : productId
}

function filmNo(productId: string): string {
  return productById(productId)?.filmNo || '—'
}

function coverVersionLabel(copy: FilmCopy): string {
  const style = selectedStyle.value
  if (!style) return '—'
  return copy.covers
    .filter((cover) => cover.styleId === style.id)
    .map((cover) => `V${cover.versionNo}`)
    .join(' / ')
}

function plateCoverVersionLabel(plate: FilmPlate): string {
  const style = selectedStyle.value
  if (!style) return '—'
  return plate.covers
    .filter((cover) => cover.styleId === style.id)
    .map((cover) => `V${cover.versionNo}`)
    .join(' / ')
}

function openChange(style: FilmStyle) {
  openChangeForStyle(style.id)
  go('/film-center/changes')
}

function openIssue(style: FilmStyle) {
  filmCenterStore.ui.focusProductId = style.productId
  filmCenterStore.ui.focusStyleId = style.id
  go('/film-center/issue')
}

function openTrace(style: FilmStyle) {
  filmCenterStore.ui.focusProductId = style.productId
  filmCenterStore.ui.focusStyleId = style.id
  go('/film-center/trace')
}

defineExpose({ selectStyle, onProductChange, selectedStyleId, selectedStyle, historyDesc })
</script>

<style scoped>
.style-layout {
  display: grid;
  grid-template-columns: 300px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}
.side-card {
  position: sticky;
  top: 12px;
}
.side-head {
  margin-bottom: 8px;
  font-weight: 600;
  color: #303133;
}
.side-head-gap {
  margin-top: 16px;
}
.style-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.style-item {
  display: flex;
  gap: 10px;
  padding: 8px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  cursor: pointer;
}
.style-item:hover {
  border-color: #c6e2ff;
}
.style-item.is-active {
  border-color: #409eff;
  background: #ecf5ff;
}
.style-thumb {
  width: 48px;
  height: 48px;
  border-radius: 4px;
  flex: none;
}
.style-info {
  min-width: 0;
}
.style-no {
  font-weight: 600;
  color: #303133;
}
.style-name {
  margin-top: 2px;
  color: #606266;
  font-size: 12px;
}
.style-meta {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
}
.detail-card {
  margin-bottom: 14px;
}
.detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.detail-title {
  font-size: 17px;
  font-weight: 600;
  color: #303133;
}
.detail-sub {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
}
.detail-actions {
  display: flex;
  gap: 8px;
}
.detail-image {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
}
.detail-thumb {
  width: 72px;
  height: 72px;
  border-radius: 6px;
}
.section-card {
  margin-bottom: 14px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.timeline-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
</style>
