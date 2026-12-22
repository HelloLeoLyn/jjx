<template>
  <AppDialog
    class="film-input-dialog"
    v-model="visible"
    :title="
      purpose === 'route'
        ? single
          ? '关联产品色版'
          : '从产品色版添加'
        : purpose === 'co-plate'
          ? '选择已有色版共版'
          : '从色版库挑选'
    "
    width="min(1100px, 96vw)"
    append-to-body
    destroy-on-close
  >
    <p v-if="purpose === 'route'" class="hint">
      仅选本产品启用且有生效版本的色版；选择时展示当前生效版本，提交审核时冻结版本。
    </p>
    <p v-else-if="purpose === 'co-plate'" class="hint">
      按色版号、名称、色号或产品搜索；可选任意已有色版。系统不校验图案、颜色、产品、版本或状态，由操作员自行判断是否共用。
    </p>
    <p v-else class="hint">
      按色版号、名称、色号或产品搜索；可选机种（产品）过滤，清空机种恢复跨产品查询。加入后只复制主数据与图案到当前产品，来源色版不受影响，已加入的不能重复挑选。
    </p>
    <p v-if="purpose === 'co-plate' && coPlateNos.length" class="current-co-plate">
      当前共版：{{ coPlateNos.join('、') }}
    </p>
    <div v-if="purpose === 'co-plate' && localRows.length" class="local-co-plate">
      <span class="muted">本弹窗其他色版行</span>
      <el-button
        v-for="row in localRows"
        :key="row.key"
        size="small"
        plain
        @click="pickLocal(row)"
        >{{ row.label }}</el-button
      >
    </div>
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
      <el-form-item v-if="purpose !== 'route'" label="机种">
        <ProductPicker
          v-model="productFilter"
          value-type="productId"
          :placeholder="purpose === 'co-plate' ? '搜索机种号 / 产品编码 / 名称' : '全部机种（跨产品）'"
          :search-method="purpose === 'co-plate' ? searchFilmStyleProducts : undefined"
          clearable
          style="width: 300px"
          @change="onProductFilterChange"
        />
      </el-form-item>
      <el-form-item>
        <el-button size="large" @click="search">搜索</el-button>
      </el-form-item>
    </el-form>
    <el-table
      v-loading="loading"
      :data="rows"
      row-key="styleId"
      border
      size="large"
      @selection-change="onSelection"
    >
      <el-table-column v-if="single" label="选择" width="60" align="center">
        <template #default="{ row }"
          ><el-radio
            :model-value="selection[0]?.styleId"
            :value="row.styleId"
            :disabled="!canPick(row)"
            :aria-label="`选择${row.name || row.styleNo}`"
            @change="onSelection([row])"
            ><span /></el-radio
        ></template>
      </el-table-column>
      <el-table-column v-else type="selection" width="60" :selectable="canPick" />
      <el-table-column
        v-if="purpose === 'route' || purpose === 'co-plate'"
        label="预览"
        width="76"
        align="center"
        ><template #default="{ row }"
          ><FilmStylePreview :style-id="row.styleId" :image-file-id="row.imageFileId" /></template
      ></el-table-column>
      <el-table-column prop="styleNo" label="色版号" width="140" />
      <el-table-column label="名称" min-width="130">
        <template #default="{ row }">{{ row.name || '—' }}</template>
      </el-table-column>
      <el-table-column label="色号" width="100">
        <template #default="{ row }">{{ row.colorNo || '—' }}</template>
      </el-table-column>
      <el-table-column v-if="purpose === 'route'" label="方向" width="80"
        ><template #default="{ row }">{{
          readPrintRequirements(row.printOptions, row.printSide).direction || '—'
        }}</template></el-table-column
      >
      <el-table-column v-if="purpose === 'route'" prop="mesh" label="目数" width="75" />
      <el-table-column v-if="purpose === 'route'" label="生效版本" width="90"
        ><template #default="{ row }">{{
          row.effectiveVersionNo ? `V${row.effectiveVersionNo}` : '无生效版本'
        }}</template></el-table-column
      >
      <el-table-column v-if="purpose !== 'route'" label="来源产品" min-width="180">
        <template #default="{ row }">
          <span v-if="row.productCode">{{ row.productCode }} </span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="large" :type="statusEnum.getTagProps(row.status).type">{{
            statusEnum.getLabel(row.status)
          }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="purpose !== 'route'" label="变更" width="100">
        <template #default="{ row }">
          <el-tag size="large" :type="changeEnum.getTagProps(changeState(row).value).type">{{
            changeEnum.getLabel(changeState(row).value)
          }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column
        :label="purpose === 'route' ? '提示' : purpose === 'co-plate' ? '提示' : '已在表格'"
        min-width="130"
      >
        <template #default="{ row }">{{ pickReason(row) || '—' }}</template>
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
      <el-alert v-if="error" :title="error" type="error" :closable="false" />
      <el-button v-if="purpose === 'co-plate'" :disabled="!clearable" @click="clearCoPlate"
        >解除共版</el-button
      >
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="!selection.length" @click="confirm">{{
        single ? '确认关联' : '加入表格'
      }}</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import './filmFormControls.css'
import { computed, ref, watch, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import ProductPicker from '@/components/Selector/ProductPicker.vue'
import { searchFilmStyleProducts } from '@/api/product/filmStyleProducts'
import { FilmCenterStyleStateEnum as changeEnum } from '../enums'
import { StyleStatusEnum as statusEnum, isFilmStyleBindable } from '@/enums/product/film'
import { filmModelApi } from '@/api/product/film'
import type { FilmStyleLibraryRow } from '@/api/product/film'
import FilmStylePreview from '@/components/printing/FilmStylePreview.vue'
import { readPrintRequirements } from '@/utils/printRequirements'

/* 任务码 dev-20261209-011：挑选弹窗读真实色版检索，不再读前端 mock；
   状态用既有色版行枚举（真实状态）与变更枚举（草稿未定版 = 变更中）。
   任务码 dev-20261218-012：可选机种（产品）过滤；不传 productId 默认跨产品，清空机种恢复跨产品。 */
const props = withDefaults(
  defineProps<{
    modelValue: boolean
    selectedIds: number[]
    productId?: number | null
    purpose?: 'copy' | 'route' | 'co-plate'
    single?: boolean
    clearable?: boolean
    coPlateNos?: string[]
    /** 共版可选的本表单其他色版行（含未保存行）；只展示标签，选后由父组件记录待保存目标。 */
    localRows?: { key: number; label: string }[]
  }>(),
  { purpose: 'copy', single: false, clearable: false, coPlateNos: () => [], localRows: () => [] }
)
const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  pick: [rows: FilmStyleLibraryRow[]]
  'pick-local': [row: { key: number; label: string }]
  clear: []
}>()
const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
const keyword = ref('')
const productFilter = ref<number | null>(null)
const rows = ref<FilmStyleLibraryRow[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = 10
const loading = ref(false)
const error = ref('')
const selection = ref<FilmStyleLibraryRow[]>([])
const selected = computed(() => new Set(props.selectedIds))
let searchTimer: ReturnType<typeof setTimeout> | undefined
let requestSeq = 0

/** 停用、作废与已加入的行不能勾选；草稿与启用可挑。 */
function pickReason(row: FilmStyleLibraryRow) {
  if (props.purpose === 'co-plate') {
    if (props.selectedIds.includes(Number(row.styleId))) return '本色版'
    return props.coPlateNos.includes(String(row.styleNo || '').trim()) ? '已共版' : ''
  }
  if (selected.value.has(row.styleId)) return '已加入'
  if (props.purpose !== 'route')
    return isFilmStyleBindable(row.status) ? '' : statusEnum.getLabel(row.status)
  if (row.status !== statusEnum.ACTIVE.value) return statusEnum.getLabel(row.status) || '不可选'
  if (!row.effectiveVersionId || !row.effectiveVersionNo) return '无生效版本'
  return ''
}
function canPick(row: FilmStyleLibraryRow) {
  if (props.purpose === 'co-plate') {
    return !props.selectedIds.includes(Number(row.styleId))
      && !props.coPlateNos.includes(String(row.styleNo || '').trim())
  }
  return !pickReason(row)
}
function changeState(row: FilmStyleLibraryRow) {
  return row.draftChanged ? changeEnum.CHANGING : changeEnum.EFFECTIVE
}
async function load() {
  const seq = ++requestSeq
  loading.value = true
  selection.value = []
  rows.value = []
  error.value = ''
  if (props.purpose === 'route' && !props.productId) {
    rows.value = []
    total.value = 0
    error.value = '请先选择产品'
    loading.value = false
    return
  }
  try {
    const params: { keyword?: string; productId?: number; pageNum: number; pageSize: number } = {
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value,
      pageSize,
    }
    if (productFilter.value && productFilter.value > 0)
      params.productId = Number(productFilter.value)
    const result: any = await filmModelApi.styleLibrary(params)
    if (seq !== requestSeq) return
    const data = result?.data || {}
    const records: FilmStyleLibraryRow[] = Array.isArray(data.records) ? data.records : []
    if (props.purpose === 'route') {
      // 选择性/生效版本只取既有路线读模型，库列表仅提供图片和不可选行的展示。
      const route = await filmModelApi.routeFilmStyles({
        productId: props.productId,
        keyword: keyword.value.trim() || undefined,
        pageNum: 1,
        pageSize: 200,
      })
      const eligible = new Map<number, any>(
        (route.data?.records || []).map((row: any) => [Number(row.styleId), row])
      )
      for (const row of records) {
        if (eligible.has(Number(row.styleId)) || row.status !== statusEnum.ACTIVE.value) continue
        const detail = await filmModelApi.routeFilmStyles({
          productId: props.productId,
          keyword: row.styleNo,
          pageNum: 1,
          pageSize: 50,
        })
        const hit = (detail.data?.records || []).find(
          (item: any) => Number(item.styleId) === Number(row.styleId)
        )
        if (hit) eligible.set(Number(row.styleId), hit)
      }
      if (seq !== requestSeq) return
      rows.value = records.map((row) => ({
        ...row,
        ...eligible.get(Number(row.styleId)),
        productId: props.productId!,
        imageFileId: row.imageFileId,
      }))
    } else rows.value = records
    total.value = Number(data.total) || 0
    selection.value = []
  } catch (error: any) {
    if (seq !== requestSeq) return
    rows.value = []
    total.value = 0
    selection.value = []
    const message = error?.message || '色版库查询失败'
    loadError(message)
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}
function loadError(message: string) {
  error.value = message
  ElMessage.warning(message)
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
  selection.value = props.single ? items.filter(canPick).slice(-1) : items.filter(canPick)
}
function confirm() {
  const picked = selection.value.filter(canPick)
  if (!picked.length) return
  emit('pick', picked)
  visible.value = false
}
function clearCoPlate() {
  emit('clear')
  visible.value = false
}
function pickLocal(row: { key: number; label: string }) {
  emit('pick-local', row)
  visible.value = false
}
/** 只在用户输入时防抖，程序复位关键字（打开弹窗）不会触发第二次请求。 */
function scheduleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(search, 300)
}
watch(
  () => props.modelValue,
  (open) => {
    if (!open) {
      requestSeq++
      loading.value = false
      return
    }
    if (searchTimer) clearTimeout(searchTimer)
    keyword.value = ''
    rows.value = []
    total.value = 0
    error.value = ''
    productFilter.value = props.productId && props.productId > 0 ? Number(props.productId) : null
    pageNum.value = 1
    selection.value = []
    load()
  }
)
watch(
  () => props.productId,
  () => {
    if (props.purpose !== 'route' || !props.modelValue) return
    productFilter.value = props.productId || null
    pageNum.value = 1
    selection.value = []
    rows.value = []
    void load()
  }
)
onBeforeUnmount(() => {
  requestSeq++
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<style scoped>
.hint {
  margin: 0 0 12px;
  color: var(--el-text-color-secondary);
}
.current-co-plate {
  margin: 0 0 12px;
  color: var(--el-color-primary);
  font-weight: 600;
}
.local-co-plate {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin: 0 0 12px;
}
.local-co-plate .muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.library-pagination {
  margin-top: 12px;
  justify-content: flex-end;
}
.pick-count {
  margin-right: 12px;
  color: var(--el-text-color-secondary);
}
</style>
