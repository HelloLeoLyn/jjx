<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="底片"
      desc="按色版行或拼版出片；覆盖色版可跨产品，来源版本与变更记录随片保存。列表可筛选，详情可追溯已晒网版。"
      active="copies"
    />

    <el-button type="primary" class="issue-button" @click="issueVisible = true">新建底片 / 出片</el-button>
    <AppDialog v-model="issueVisible" title="底片出片" width="min(1180px, 96vw)" destroy-on-close>
      <FilmIssuePanel @created="onIssued" />
    </AppDialog>
    <el-card shadow="never" class="filter-card">
      <el-form inline>
        <el-form-item label="产品">
          <el-select v-model="productFilter" clearable placeholder="全部产品" style="width: 240px">
            <el-option
              v-for="product in products"
              :key="product.id"
              :label="`${product.code} ${product.name}`"
              :value="product.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 140px">
            <el-option v-for="item in copyStateEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="片号 / 色版号" style="width: 200px" />
        </el-form-item>
        <el-form-item>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="card-title">底片列表 <span class="muted">共 {{ filtered.length }} 张（演示）</span></div>
      </template>
      <el-table :data="filtered" border stripe size="small" row-key="id">
        <el-table-column prop="no" label="片号" width="140" />
        <el-table-column label="产品" width="150">
          <template #default="{ row }">{{ coveredProductLabel(row.covers) }}</template>
        </el-table-column>
        <el-table-column label="覆盖色版" min-width="280">
          <template #default="{ row }">
            <div class="cover-list">
              <el-tag v-for="cover in row.covers" :key="`${row.id}-${cover.styleId}`" size="small" class="cover-tag">
                {{ styleName(cover.styleId) }} · V{{ cover.versionNo }}
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="88" align="center">
          <template #default="{ row }">{{ copyVersionLabel(row) }}</template>
        </el-table-column>
        <el-table-column label="来源" min-width="210">
          <template #default="{ row }">
            <span>{{ row.sourceLabel }}</span>
            <el-tag v-if="row.sourceChangeNo" size="small" type="warning" class="change-tag">
              {{ row.sourceChangeNo }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="82" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="copyStateEnum.getTagProps(row.status).type">
              {{ copyStateEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="登记时间" width="160" />
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <p class="table-note">
        演示值：状态、位置、来源均为 mock；「本次新增」由出片页写入模块内状态，刷新后回到种子数据。
      </p>
    </el-card>

    <el-drawer v-model="detailVisible" title="底片详情" size="600px" append-to-body>
      <template v-if="activeCopy">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="片号">{{ activeCopy.no }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="copyStateEnum.getTagProps(activeCopy.status).type">
              {{ copyStateEnum.getLabel(activeCopy.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="产品">{{ coveredProductLabel(activeCopy.covers) }}</el-descriptions-item>
          <el-descriptions-item label="存放位置">{{ activeCopy.location }}</el-descriptions-item>
          <el-descriptions-item label="来源" :span="2">{{ activeCopy.sourceLabel }}</el-descriptions-item>
          <el-descriptions-item v-if="activeCopy.sourceChangeNo" label="来源变更单" :span="2">
            {{ activeCopy.sourceChangeNo }}
          </el-descriptions-item>
          <el-descriptions-item label="登记时间" :span="2">{{ activeCopy.createdAt }}</el-descriptions-item>
        </el-descriptions>

        <h4>覆盖色版行</h4>
        <el-table :data="activeCopy.covers" size="small" border>
          <el-table-column label="色版号" width="132">
            <template #default="{ row }">{{ styleById(row.styleId)?.styleNo || row.styleId }}</template>
          </el-table-column>
          <el-table-column label="名称" width="110">
            <template #default="{ row }">{{ styleById(row.styleId)?.name || '—' }}</template>
          </el-table-column>
          <el-table-column label="色号" width="90">
            <template #default="{ row }">{{ styleById(row.styleId)?.colorNo || '—' }}</template>
          </el-table-column>
          <el-table-column label="版本" width="76" align="center">
            <template #default="{ row }">V{{ row.versionNo }}</template>
          </el-table-column>
          <el-table-column label="来源变更单">
            <template #default="{ row }">{{ changeNoFor(row.styleId, row.versionNo) }}</template>
          </el-table-column>
        </el-table>

        <h4>已晒网版</h4>
        <el-table :data="copyPlates" size="small" border>
          <el-table-column prop="no" label="网版号" width="140" />
          <el-table-column label="状态" width="96">
            <template #default="{ row }">
              <el-tag size="small" :type="plateStateEnum.getTagProps(row.status).type">
                {{ plateStateEnum.getLabel(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createdAt" label="晒版时间" />
        </el-table>
        <p v-if="!copyPlates.length" class="muted">尚未用这张片晒版。</p>

        <div class="drawer-actions">
          <el-button type="primary" plain @click="openTrace">整链追溯</el-button>
          <el-button @click="goPlates">去晒版</el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import FilmIssuePanel from '../components/FilmIssuePanel.vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import {
  FilmCenterCopyStateEnum as copyStateEnum,
  FilmCenterPlateStateEnum as plateStateEnum,
} from '../enums'
import {
  copyVersionLabel,
  coveredProductIds,
  coveredProductLabel,
  filmCenterStore,
  productById,
  styleById,
} from '../mock'
import type { FilmCopy } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const issueVisible = ref(!!filmCenterStore.ui.pendingIssueStyleId)
watch(() => filmCenterStore.ui.pendingIssueStyleId, (id) => { if (id) issueVisible.value = true })
function onIssued(copy: FilmCopy) {
  issueVisible.value = false
  activeCopyId.value = copy.id
  productFilter.value = ''
}
const products = computed(() => filmCenterStore.products)
const productFilter = ref(filmCenterStore.ui.focusProductId || '')
const statusFilter = ref('')
const keyword = ref('')
const detailVisible = ref(false)
const activeCopyId = ref('')

const filtered = computed(() =>
  filmCenterStore.copies.filter((copy) => {
    if (productFilter.value && !coveredProductIds(copy.covers).includes(productFilter.value)) return false
    if (statusFilter.value && copy.status !== statusFilter.value) return false
    if (keyword.value.trim()) {
      const text = keyword.value.trim().toLowerCase()
      const styleText = copy.covers.map((cover) => styleById(cover.styleId)?.styleNo || '').join(' ')
      if (!`${copy.no} ${styleText}`.toLowerCase().includes(text)) return false
    }
    return true
  })
)

const activeCopy = computed(() => filmCenterStore.copies.find((copy) => copy.id === activeCopyId.value))
const copyPlates = computed(() =>
  activeCopy.value ? filmCenterStore.plates.filter((plate) => plate.copyId === activeCopy.value?.id) : []
)

function productLabel(productId: string): string {
  const product = productById(productId)
  return product ? `${product.code} ${product.name}` : productId
}

function styleName(styleId: string): string {
  return styleById(styleId)?.styleNo || styleId
}

function changeNoFor(styleId: string, versionNo: number): string {
  const change = filmCenterStore.changes.find(
    (row) => row.lines.some((line) => line.styleId === styleId && line.newVersion === versionNo)
  )
  return change?.no || '—'
}

function openDetail(copy: FilmCopy) {
  activeCopyId.value = copy.id
  detailVisible.value = true
}

function reset() {
  productFilter.value = ''
  statusFilter.value = ''
  keyword.value = ''
}

function openTrace() {
  if (!activeCopy.value) return
  filmCenterStore.ui.focusProductId = coveredProductIds(activeCopy.value.covers)[0] || ''
  filmCenterStore.ui.focusCopyId = activeCopy.value.id
  go('/film-center/trace')
}

function goPlates() {
  if (!activeCopy.value) return
  filmCenterStore.ui.focusProductId = coveredProductIds(activeCopy.value.covers)[0] || ''
  filmCenterStore.ui.focusCopyId = activeCopy.value.id
  go('/film-center/plates')
}

defineExpose({ productFilter, statusFilter, keyword, filtered, openDetail, activeCopy })
</script>

<style scoped>
.issue-button { margin-bottom: 16px; }
.filter-card {
  margin-bottom: 14px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.cover-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.cover-tag {
  margin: 0;
}
.change-tag {
  margin-left: 6px;
}
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
h4 {
  margin: 18px 0 8px;
  font-weight: 600;
  color: #303133;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.drawer-actions {
  display: flex;
  gap: 8px;
  margin-top: 18px;
}
</style>
