<template>
  <AppDialog class="film-input-dialog" v-model="visible" title="从色版库挑选" width="min(1100px, 96vw)" append-to-body destroy-on-close>
    <p class="hint">按色版号、名称、色号或产品搜索；可选机种（产品）过滤，清空机种恢复跨产品查询。加入后只复制主数据与图案到当前产品，来源色版不受影响，已加入的不能重复挑选。</p>
    <el-form size="large" inline @submit.prevent>
      <el-form-item label="关键字">
        <el-input
          v-model="keyword"
          clearable
          placeholder="色版号 / 名称 / 色号 / 产品"
          style="width: 300px"
          @input="scheduleSearch"
          @clear="search"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item label="机种">
        <ProductPicker
          v-model="productFilter"
          value-type="productId"
          placeholder="全部机种（跨产品）"
          clearable
          style="width: 300px"
          @change="onProductFilterChange"
        />
      </el-form-item>
      <el-form-item>
        <el-button size="large" @click="search">搜索</el-button>
      </el-form-item>
    </el-form>
    <el-table v-loading="loading" :data="rows" row-key="styleId" border size="large" @selection-change="onSelection">
      <el-table-column type="selection" width="60" :selectable="canPick" />
      <el-table-column prop="styleNo" label="色版号" width="140" />
      <el-table-column label="名称" min-width="130">
        <template #default="{ row }">{{ row.name || '—' }}</template>
      </el-table-column>
      <el-table-column label="色号" width="100">
        <template #default="{ row }">{{ row.colorNo || '—' }}</template>
      </el-table-column>
      <el-table-column label="来源产品" min-width="180">
        <template #default="{ row }">
          <span v-if="row.productCode || row.productName">{{ row.productCode }} {{ row.productName }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="large" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="变更" width="100">
        <template #default="{ row }">
          <el-tag
            size="large"
            :type="changeEnum.getTagProps(changeState(row).value).type"
          >{{ changeEnum.getLabel(changeState(row).value) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="已在表格" width="100">
        <template #default="{ row }">{{ selected.has(row.styleId) ? '已加入' : '—' }}</template>
      </el-table-column>
    </el-table>
    <el-empty v-if="!loading && !rows.length" description="没有匹配的色版行" :image-size="70" />
    <el-pagination
      v-if="total > 0"
      class="library-pagination"
      :current-page="pageNum"
      :page-size="pageSize"
      :total="total"
      layout="total, prev, pager, next"
      @current-change="onPageChange"
    />
    <template #footer>
      <span class="pick-count">已选 {{ selection.length }} 行</span>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="!selection.length" @click="confirm">加入表格</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import './filmFormControls.css'
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import ProductPicker from '@/components/Selector/ProductPicker.vue'
import { FilmCenterStyleStateEnum as changeEnum } from '../enums'
import { StyleStatusEnum as statusEnum, isFilmStyleBindable } from '@/enums/product/film'
import { filmModelApi } from '@/api/product/film'
import type { FilmStyleLibraryRow } from '@/api/product/film'

/* 任务码 dev-20261209-011：挑选弹窗读真实色版检索，不再读前端 mock；
   状态用既有色版行枚举（真实状态）与变更枚举（草稿未定版 = 变更中）。
   任务码 dev-20261218-012：可选机种（产品）过滤；不传 productId 默认跨产品，清空机种恢复跨产品。 */
const props = defineProps<{ modelValue: boolean; selectedIds: number[]; productId?: number | null }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; pick: [rows: FilmStyleLibraryRow[]] }>()
const visible = computed({ get: () => props.modelValue, set: (value) => emit('update:modelValue', value) })
const keyword = ref('')
const productFilter = ref<number | null>(null)
const rows = ref<FilmStyleLibraryRow[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = 10
const loading = ref(false)
const selection = ref<FilmStyleLibraryRow[]>([])
const selected = computed(() => new Set(props.selectedIds))
let searchTimer: ReturnType<typeof setTimeout> | undefined
let requestSeq = 0

/** 停用、作废与已加入的行不能勾选；草稿与启用可挑。 */
function canPick(row: FilmStyleLibraryRow) {
  return isFilmStyleBindable(row.status) && !selected.value.has(row.styleId)
}
function changeState(row: FilmStyleLibraryRow) {
  return row.draftChanged ? changeEnum.CHANGING : changeEnum.EFFECTIVE
}
async function load() {
  const seq = ++requestSeq
  loading.value = true
  try {
    const params: { keyword?: string; productId?: number; pageNum: number; pageSize: number } = {
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value,
      pageSize,
    }
    if (productFilter.value && productFilter.value > 0) params.productId = Number(productFilter.value)
    const result: any = await filmModelApi.styleLibrary(params)
    if (seq !== requestSeq) return
    const data = result?.data || {}
    rows.value = Array.isArray(data.records) ? data.records : []
    total.value = Number(data.total) || 0
    selection.value = []
  } catch (error: any) {
    if (seq !== requestSeq) return
    rows.value = []
    total.value = 0
    selection.value = []
    ElMessage.warning(error?.message || '色版库查询失败')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}
function search() {
  if (searchTimer) clearTimeout(searchTimer)
  pageNum.value = 1
  load()
}
/** 机种变更（含清空）：回到第一页重新查询；清空后不传 productId，恢复跨产品。 */
function onProductFilterChange() {
  search()
}
function onPageChange(page: number) {
  pageNum.value = page
  load()
}
function onSelection(items: FilmStyleLibraryRow[]) {
  selection.value = items.filter(canPick)
}
function confirm() {
  const picked = selection.value.filter(canPick)
  if (!picked.length) return
  emit('pick', picked)
  visible.value = false
}
/** 只在用户输入时防抖，程序复位关键字（打开弹窗）不会触发第二次请求。 */
function scheduleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(search, 300)
}
watch(() => props.modelValue, (open) => {
  if (!open) return
  if (searchTimer) clearTimeout(searchTimer)
  keyword.value = ''
  productFilter.value = props.productId && props.productId > 0 ? Number(props.productId) : null
  pageNum.value = 1
  selection.value = []
  load()
})
</script>

<style scoped>
.hint { margin: 0 0 12px; color: var(--el-text-color-secondary); }
.library-pagination { margin-top: 12px; justify-content: flex-end; }
.pick-count { margin-right: 12px; color: var(--el-text-color-secondary); }
</style>
