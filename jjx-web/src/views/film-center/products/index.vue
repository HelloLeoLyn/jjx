<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="菲林台账"
      desc="一个产品一张菲林；左侧选产品，右侧看头卡与样式明细。改色只动被选中的行，其它行版本不变。"
      active="products"
    />

    <div class="ledger-layout">
      <el-card shadow="never" class="product-card">
        <template #header>
          <div class="card-title">
            产品 <span class="muted">演示 {{ products.length }} 个</span>
            <el-button link type="primary" size="small" class="new-film-btn" @click="openCreate">+ 新建菲林</el-button>
          </div>
        </template>
        <div class="product-list">
          <div
            v-for="item in products"
            :key="item.id"
            class="product-item"
            :class="{ 'is-active': item.id === selectedProductId }"
            @click="selectProduct(item.id)"
          >
            <div class="product-code">{{ item.code }}</div>
            <div class="product-name">{{ item.name }}</div>
            <div class="product-meta">菲林 {{ item.filmNo }} · {{ styleCount(item.id) }} 个样式行</div>
          </div>
        </div>
        <p class="card-hint">演示数据：产品、菲林编号、版本均为本地 mock，不查询后端。</p>
      </el-card>

      <div v-if="product" class="ledger-main">
        <el-card shadow="never" class="head-card">
          <div class="head-top">
            <div>
              <div class="head-title">{{ product.code }} {{ product.name }}</div>
              <div class="head-sub">{{ product.category }} · 最近更新 {{ product.updatedAt }}</div>
            </div>
            <el-tag type="success" effect="plain">菲林档案已建立</el-tag>
          </div>
          <el-descriptions :column="4" border size="small" class="head-desc">
            <el-descriptions-item label="产品">{{ product.code }} {{ product.name }}</el-descriptions-item>
            <el-descriptions-item label="菲林编号">{{ product.filmNo }}</el-descriptions-item>
            <el-descriptions-item label="当前生效版本">
              <DemoValue
                :text="`V${summary.latest}（按行生效）`"
                tip="取已发布最大版本；每个样式行仍按自己的生效版本出片、晒版、齐套"
              />
            </el-descriptions-item>
            <el-descriptions-item label="变更状态">
              <el-tag size="small" :type="summary.draftChanges ? 'warning' : 'success'">
                {{ summary.draftChanges ? `有 ${summary.draftChanges} 张草稿变更` : '无待处理变更' }}
              </el-tag>
              <span class="muted"> 已生效 {{ summary.effectiveChanges }} 张</span>
            </el-descriptions-item>
          </el-descriptions>
          <p class="head-note">
            按行生效：{{ summary.v2Count }} 行已切 V{{ summary.latest }}，{{ summary.v1Count }} 行仍在 V1。
            <el-tooltip content="演示值：由 mock 样式行的 effectiveVersion 汇总，改一行不会推动其它行">
              <span class="dashed">为什么不是整单换版？</span>
            </el-tooltip>
          </p>
        </el-card>

        <el-card shadow="never">
          <template #header>
            <div class="card-title">样式明细 <span class="muted">共 {{ summary.styleCount }} 行</span></div>
          </template>
          <el-table :data="styles" border stripe size="small" row-key="id" @row-click="openDetail">
            <el-table-column label="缩略图" width="72" align="center">
              <template #default="{ row }">
                <el-image
                  :src="row.image"
                  :preview-src-list="[row.image]"
                  preview-teleported
                  fit="cover"
                  class="thumb"
                />
              </template>
            </el-table-column>
            <el-table-column prop="styleNo" label="样式号" width="132" />
            <el-table-column label="名称" min-width="96">
              <template #default="{ row }">
                <div>{{ row.name }}</div>
                <div v-if="row.previousName" class="muted">原 {{ row.previousName }}</div>
              </template>
            </el-table-column>
            <el-table-column label="色号" width="96">
              <template #default="{ row }">
                <div>{{ row.colorNo }}</div>
                <div v-if="row.previousColorNo" class="muted">原 {{ row.previousColorNo }}</div>
              </template>
            </el-table-column>
            <el-table-column prop="printMethod" label="印法" width="72" />
            <el-table-column prop="surface" label="表面效果" width="88" />
            <el-table-column label="目数" width="72" align="center">
              <template #default="{ row }">{{ row.mesh }} 目</template>
            </el-table-column>
            <el-table-column label="状态" width="86" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="styleStateEnum.getTagProps(row.status).type">
                  {{ styleStateEnum.getLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生效版本" width="86" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.effectiveVersion > 1 ? 'warning' : 'info'">
                  V{{ row.effectiveVersion }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="可用实体片" width="94" align="center">
              <template #default="{ row }">
                <DemoValue
                  :text="availableCopiesForStyle(row).length"
                  tip="演示值：mock 中状态=可用、且覆盖该行当前版本的实体片数量"
                />
              </template>
            </el-table-column>
            <el-table-column label="可用网版" width="86" align="center">
              <template #default="{ row }">
                <DemoValue
                  :text="availablePlatesForStyle(row).length"
                  tip="演示值：mock 中状态=已放行、且覆盖该行当前版本的网版数量"
                />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="186" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openChange(row)">改色</el-button>
                <el-button link type="success" @click.stop="openIssue(row)">出片</el-button>
                <el-button link @click.stop="openDetail(row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>
          <p class="table-note">
            点「改色」会带着该样式行跳到变更单新建；提交并选择立即生效后，只有这一行切到新版本，其它行保持原版本。
          </p>
        </el-card>
      </div>
    </div>

    <el-dialog
      v-model="createVisible"
      title="新建菲林"
      width="760px"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-form label-width="88px">
        <el-form-item label="产品" required>
          <el-select
            v-model="form.productCode"
            filterable
            placeholder="选一个尚未建立菲林的产品"
            style="width: 100%"
            @change="onProductChange"
          >
            <el-option
              v-for="candidate in candidates"
              :key="candidate.code"
              :label="`${candidate.code} ${candidate.name}`"
              :value="candidate.code"
              :disabled="hasFilm(candidate.code)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="菲林名称">
          <el-input v-model="form.filmName" maxlength="100" placeholder="默认取产品名称" />
        </el-form-item>
        <el-form-item label="样式行" required>
          <el-table :data="form.rows" size="small" border row-key="key" class="create-style-table">
            <el-table-column label="样式名称" min-width="130">
              <template #default="{ row }">
                <el-input v-model="row.name" size="small" placeholder="必填，例如：覆黑" />
              </template>
            </el-table-column>
            <el-table-column label="色号" width="110">
              <template #default="{ row }">
                <el-input v-model="row.colorNo" size="small" placeholder="如 9001" />
              </template>
            </el-table-column>
            <el-table-column label="印法" width="110">
              <template #default="{ row }">
                <el-select v-model="row.printMethod" size="small">
                  <el-option label="丝印" value="丝印" />
                  <el-option label="柯印" value="柯印" />
                  <el-option label="烫金" value="烫金" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="目数" width="100">
              <template #default="{ row }">
                <el-input-number v-model="row.mesh" size="small" :min="0" :max="10000" controls-position="right" />
              </template>
            </el-table-column>
            <el-table-column label="表面效果" width="120">
              <template #default="{ row }">
                <el-input v-model="row.surface" size="small" placeholder="哑光/亮光" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="64" align="center">
              <template #default="{ $index }">
                <el-button link type="danger" size="small" @click="removeStyleRow($index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-button link type="primary" class="create-add-row" @click="addStyleRow">+ 加一行</el-button>
        </el-form-item>
      </el-form>
      <p class="table-note">
        原型：建档后生成菲林主档与首版 V1，所有样式行的生效版本都指向 V1；不写库、不调后端。
      </p>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">建档并发布 V1</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import DemoValue from '../components/DemoValue.vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import {
  FILM_CANDIDATE_PRODUCTS,
  availableCopiesForStyle,
  availablePlatesForStyle,
  createDemoFilm,
  filmCenterStore,
  openChangeForStyle,
  productById,
  productStyles,
  productSummary,
} from '../mock'
import type { FilmStyle } from '../mock'
import { FilmCenterStyleStateEnum as styleStateEnum } from '../enums'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')

const product = computed(() => productById(selectedProductId.value))
const styles = computed(() => productStyles(selectedProductId.value))
const summary = computed(() => productSummary(selectedProductId.value))

function styleCount(productId: string): number {
  return productStyles(productId).length
}

function selectProduct(productId: string) {
  selectedProductId.value = productId
  filmCenterStore.ui.focusProductId = productId
}

/** 台账改色入口：只记录预选行，改色由变更单页完成。 */
function openChange(style: FilmStyle) {
  openChangeForStyle(style.id)
  go('/film-center/changes')
}

function openIssue(style: FilmStyle) {
  filmCenterStore.ui.focusProductId = style.productId
  filmCenterStore.ui.focusStyleId = style.id
  go('/film-center/issue')
}

function openDetail(style: FilmStyle) {
  filmCenterStore.ui.focusProductId = style.productId
  filmCenterStore.ui.focusStyleId = style.id
  go('/film-center/styles')
}

/* 新建菲林（原型 dev-20261208-001）：一张表单建主档 + 首版 V1，不写库 */
const candidates = FILM_CANDIDATE_PRODUCTS
const createVisible = ref(false)
const form = reactive({
  productCode: '',
  filmName: '',
  rows: [] as { key: number; name: string; colorNo: string; printMethod: string; surface: string; mesh: number }[],
})
let rowSeq = 0

function hasFilm(productCode: string): boolean {
  return filmCenterStore.products.some((product) => product.id === productCode)
}

function addStyleRow() {
  rowSeq += 1
  form.rows.push({ key: rowSeq, name: '', colorNo: '', printMethod: '丝印', surface: '', mesh: 300 })
}

function removeStyleRow(index: number) {
  form.rows.splice(index, 1)
}

function openCreate() {
  form.productCode = ''
  form.filmName = ''
  form.rows = []
  addStyleRow()
  createVisible.value = true
}

function onProductChange(productCode: string) {
  const candidate = candidates.find((item) => item.code === productCode)
  form.filmName = candidate ? candidate.name : ''
}

function submitCreate() {
  if (!form.productCode) {
    ElMessage.warning('请选择产品')
    return
  }
  const candidate = candidates.find((item) => item.code === form.productCode)
  if (!candidate) {
    ElMessage.warning('请选择产品')
    return
  }
  try {
    const product = createDemoFilm({
      productCode: candidate.code,
      productName: candidate.name,
      category: candidate.category,
      filmName: form.filmName || candidate.name,
      styleRows: form.rows.map((row) => ({
        name: row.name,
        colorNo: row.colorNo,
        printMethod: row.printMethod,
        surface: row.surface,
        mesh: row.mesh,
      })),
    })
    ElMessage.success(`已建档：${product.filmNo}，首版 V1 已发布`)
    selectedProductId.value = product.id
    filmCenterStore.ui.focusProductId = product.id
    createVisible.value = false
  } catch (error: any) {
    ElMessage.warning(error?.message || '建档失败')
  }
}

defineExpose({ selectProduct, openChange, openIssue, openDetail, openCreate, submitCreate })
</script>

<style scoped>
.ledger-layout {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}
.product-card {
  position: sticky;
  top: 12px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.new-film-btn {
  float: right;
  font-weight: 400;
}
.create-add-row {
  margin-top: 6px;
}
.card-hint,
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.product-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.product-item {
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.15s;
}
.product-item:hover {
  border-color: #c6e2ff;
  background: #f5faff;
}
.product-item.is-active {
  border-color: #409eff;
  background: #ecf5ff;
}
.product-code {
  font-weight: 600;
  color: #303133;
}
.product-name {
  margin-top: 2px;
  color: #606266;
}
.product-meta {
  margin-top: 6px;
  color: #909399;
  font-size: 12px;
}
.ledger-main {
  min-width: 0;
}
.head-card {
  margin-bottom: 14px;
}
.head-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.head-title {
  font-size: 17px;
  font-weight: 600;
  color: #303133;
}
.head-sub {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
}
.head-note {
  margin: 10px 0 0;
  color: #606266;
  font-size: 12px;
}
.thumb {
  width: 44px;
  height: 44px;
  border-radius: 4px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.dashed {
  border-bottom: 1px dashed #c0c4cc;
  cursor: help;
}
</style>
