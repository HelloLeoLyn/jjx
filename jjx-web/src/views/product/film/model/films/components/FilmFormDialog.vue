<template>
  <AppDialog
    :model-value="modelValue"
    :title="isEdit ? '编辑档案' : '新建档案'"
    width="min(1180px, 96vw)"
    append-to-body
    destroy-on-close
    :close-on-click-modal="false"
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
  >
    <el-form v-loading="loadingDetail" label-width="110px">
      <el-form-item v-if="!isEdit" label="类型">
        <el-radio-group v-model="form.kind">
          <el-radio value="LEAF">单图案（含样式）</el-radio>
          <el-radio value="COMPOSITE">组合（由多个单图案组成）</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item v-if="!isEdit" label="档案编号">
        <el-input v-model="form.filmNo" maxlength="64" placeholder="留空自动生成 FL-" />
      </el-form-item>
      <el-form-item label="名称"><el-input v-model="form.name" maxlength="200" /></el-form-item>
      <el-form-item label="完整设计图" :required="!isEdit">
        <template v-if="!designLocked">
          <el-upload :auto-upload="false" :limit="1" :on-change="onDesignChange" :on-remove="() => (form.designFile = null)">
            <el-button>{{ isEdit ? '重新上传' : '选择设计图' }}</el-button>
          </el-upload>
          <span v-if="form.designFile" class="picked">已选：{{ form.designFile.name }}</span>
          <span v-else-if="isEdit && existingDesignId" class="picked">已有设计图，可重新上传替换</span>
        </template>
        <el-alert v-else type="warning" :closable="false" show-icon title="已出片，设计图已锁定，不能更换" />
      </el-form-item>

      <template v-if="form.kind === 'LEAF'">
        <el-form-item label="样式">
          <el-table :data="rows" size="small" border style="width: 100%">
            <el-table-column label="名称" min-width="150">
              <template #default="{ row }">
                <span v-if="row.styleId"><el-tag size="small" type="info">引用</el-tag> {{ row.styleNo }} {{ row.name }}</span>
                <el-input v-else v-model="row.name" maxlength="200" placeholder="必填" />
              </template>
            </el-table-column>
            <el-table-column label="产品" width="230">
              <template #default="{ row }">
                <span v-if="row.styleId" class="muted">{{ row.productCode || row.productName || '未关联' }}</span>
                <el-select
                  v-else
                  v-model="row.productId"
                  filterable
                  remote
                  clearable
                  :remote-method="searchProducts"
                  :loading="productsLoading"
                  placeholder="搜索产品编码或名称"
                  style="width: 100%"
                >
                  <el-option
                    v-for="product in products"
                    :key="product.productId"
                    :value="product.productId"
                    :label="`${product.productCode} ${product.productName}`"
                  />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="色号" width="150">
              <template #default="{ row }">
                <span v-if="row.styleId">{{ row.colorNo || '-' }}</span>
                <ColorCodePicker v-else v-model="row.colorNo" allow-manual />
              </template>
            </el-table-column>
            <el-table-column label="用墨参考" width="170">
              <template #default="{ row }">
                <span>{{ row.styleId ? row.inkNo || '-' : '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="印刷方式" width="100">
              <template #default="{ row }">
                <span v-if="row.styleId">{{ row.printSide || '-' }}</span>
                <el-select v-else :model-value="printMethodText(row.printSide)" @update:model-value="row.printOptions = preservePrintDirection(row.printOptions, row.printSide); row.printSide = $event" clearable placeholder="选择">
                  <el-option v-for="method in ['丝印', '柯印', '烫金']" :key="method" :value="method" :label="method" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="印法 / 要求" min-width="250">
              <template #default="{ row }"><PrintRequirementsEditor v-model="row.printOptions" :legacy-method="row.printSide" :disabled="!!row.styleId" /></template>
            </el-table-column>
            <el-table-column label="色版备注" width="110">
              <template #default="{ row }">
                <span v-if="row.styleId">{{ row.finish || '-' }}</span>
                <el-input v-else v-model="row.finish" maxlength="100" />
              </template>
            </el-table-column>
            <el-table-column label="目数" width="110">
              <template #default="{ row }">
                <span v-if="row.styleId">{{ row.mesh ?? '-' }}</span>
                <el-input-number v-else v-model="row.mesh" :min="1" :max="10000" controls-position="right" style="width: 100%" />
              </template>
            </el-table-column>
            <el-table-column label="样式图片" width="120" align="center">
              <template #default="{ row }">
                <el-button v-if="row.styleId" link type="primary" size="small" @click="previewStyleImage(row)">随样式</el-button>
                <div v-else class="row-image">
                  <el-image
                    v-if="row.image"
                    :src="row.image.preview"
                    fit="cover"
                    style="width: 40px; height: 40px; border-radius: 4px"
                    :preview-src-list="[row.image.preview]"
                  />
                  <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" :on-change="(file: any) => onRowImage(row, file)">
                    <el-button link type="primary" size="small">{{ row.image ? '换图' : '上传' }}</el-button>
                  </el-upload>
                  <el-button v-if="row.image" link type="danger" size="small" @click="row.image = null">移除</el-button>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="160" align="center">
              <template #default="{ row, $index }">
                <el-button v-if="row.styleId" link type="primary" size="small" @click="openStyleEdit(row)">编辑</el-button>
                <el-button link type="primary" size="small" @click="copyStyleRow(row)">复制</el-button>
                <el-button link type="danger" size="small" @click="rows.splice($index, 1)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="style-actions">
            <el-button size="small" @click="addStyleRow">＋ 加一行样式</el-button>
            <el-button size="small" @click="openStylePicker">从样式库挑选</el-button>
            <el-button size="small" @click="openBatchImages">批量上传图片</el-button>
          </div>
          <span class="muted" style="margin-left: 8px">一行一个样式；引用行不可改字段，新建行名称必填</span>
        </el-form-item>
      </template>
      <el-form-item v-else label="组合成员" required>
        <el-select v-model="form.childFilmIds" multiple filterable placeholder="选择至少两个单图案档案" style="width: 100%">
          <el-option v-for="film in memberOptions" :key="film.filmId" :value="film.filmId" :label="`${film.filmNo} ${film.name || ''}`" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存</el-button>
    </template>
  </AppDialog>

  <el-dialog v-model="batchVisible" title="批量上传样式图片" width="760px" append-to-body destroy-on-close>
    <el-alert type="info" :closable="false" show-icon title="先选图片，再为每张图选择归属的样式行；一张图可以同时归给多行，一个样式行只能归一张图。" />
    <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" multiple :on-change="onBatchFiles">
      <el-button :icon="Plus">选择图片（可多选）</el-button>
    </el-upload>
    <el-table :data="batchItems" size="small" border style="margin-top: 10px">
      <el-table-column label="图片" width="90">
        <template #default="{ row }"><el-image :src="row.preview" fit="cover" style="width: 48px; height: 48px" /></template>
      </el-table-column>
      <el-table-column prop="name" label="文件名" min-width="160" show-overflow-tooltip />
      <el-table-column label="归属样式行" min-width="260">
        <template #default="{ row, $index }">
          <el-select v-model="row.rows" multiple collapse-tags placeholder="选择样式行" style="width: 100%">
            <el-option
              v-for="(style, index) in rows"
              :key="index"
              :value="index"
              :label="batchStyleLabel(style, index, $index)"
              :disabled="batchStyleOwner(index) !== undefined && batchStyleOwner(index) !== $index"
            />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="70" align="center">
        <template #default="{ $index }"><el-button link type="danger" @click="batchItems.splice($index, 1)">删除</el-button></template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="batchVisible = false">取消</el-button>
      <el-button type="primary" @click="applyBatchImages">应用到样式行</el-button>
    </template>
  </el-dialog>

  <el-image-viewer v-if="styleImageViewerUrl" :url-list="[styleImageViewerUrl]" teleported @close="styleImageViewerUrl = ''" />

  <el-dialog v-model="pickVisible" title="从样式库挑选" width="820px" append-to-body destroy-on-close>
    <el-alert type="info" :closable="false" show-icon title="挑中的样式以「引用」行加入表格，字段不可改；同一档案里一个样式只能出现一次。" />
    <el-form inline style="margin-top: 8px">
      <el-form-item label="关键字">
        <el-input v-model="pickKeyword" clearable placeholder="样式号 / 名称 / 色号" style="width: 220px" @keyup.enter="loadPickStyles(1)" />
      </el-form-item>
      <el-form-item><el-button type="primary" @click="loadPickStyles(1)">查询</el-button></el-form-item>
    </el-form>
    <el-table :data="pickRows" size="small" border v-loading="pickLoading" @selection-change="onPickSelection">
      <el-table-column type="selection" width="46" :selectable="canPickStyle" />
      <el-table-column prop="styleNo" label="样式号" width="130" />
      <el-table-column prop="name" label="名称" min-width="150" show-overflow-tooltip />
      <el-table-column prop="colorNo" label="色号" width="110" />
      <el-table-column prop="inkNo" label="用墨参考" width="130" show-overflow-tooltip />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">{{ styleStatusEnum.getLabel(row.status) }}</template>
      </el-table-column>
      <el-table-column label="已在表格" width="90" align="center">
        <template #default="{ row }">{{ pickedStyleIds.has(Number(row.styleId)) ? '已加入' : '' }}</template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination
        v-model:current-page="pickPageNum"
        :page-size="pickPageSize"
        :total="pickTotal"
        layout="total, prev, pager, next"
        small
        @current-change="(p: number) => loadPickStyles(p)"
      />
    </div>
    <template #footer>
      <el-button @click="pickVisible = false">取消</el-button>
      <el-button type="primary" :disabled="!pickSelection.length" @click="confirmPick">加入表格</el-button>
    </template>
  </el-dialog>

  <StyleFormDialog ref="styleEditor" @saved="onStyleSaved" />

</template>

<script setup lang="ts">
import { printMethodText, preservePrintDirection } from '@/utils/printRequirements'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import PrintRequirementsEditor from '@/components/printing/PrintRequirementsEditor.vue'
/** 档案新建/编辑统一表单（dev-20261202-021）：同一套样式表格，create/edit 只差预填与提交接口。 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi } from '@/api/product/film'
import { listProductPage, searchProduct } from '@/api/product'
import { StyleStatusEnum } from '@/enums/product/film'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import StyleFormDialog from '../../components/StyleFormDialog.vue'

const props = withDefaults(
  defineProps<{ modelValue: boolean; mode?: 'create' | 'edit'; film?: any | null; memberOptions?: any[] }>(),
  { mode: 'create', film: null, memberOptions: () => [] },
)
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; saved: [] }>()

const styleStatusEnum = StyleStatusEnum
const isEdit = computed(() => props.mode === 'edit')
const saving = ref(false)
const loadingDetail = ref(false)
const designLocked = ref(false)
const existingDesignId = ref<number | undefined>(undefined)
const revision = ref(0)
const filmId = ref(0)

const form = reactive({
  kind: 'LEAF' as 'LEAF' | 'COMPOSITE',
  filmNo: '',
  name: '',
  childFilmIds: [] as number[],
  designFile: null as File | null,
})

function emptyStyleRow() {
  return { styleId: undefined as number | undefined, styleNo: '', name: '', productId: undefined as number | undefined, productCode: '', productName: '', colorNo: '', inkNo: '', inkMaterialId: undefined as number | undefined, printSide: '', printOptions: '', finish: '', mesh: undefined as number | undefined, image: null as any }
}

const products = ref<{ productId: number; productCode: string; productName: string }[]>([])
const productsLoading = ref(false)
let productSequence = 0
let pinnedProducts: { productId: number; productCode: string; productName: string }[] = []
async function searchProducts(keywordText = '') {
  const sequence = ++productSequence
  productsLoading.value = true
  try {
    // 建档页统一用 active 口径（含开发中/待审核），否则未发布产品搜不到（dev-20261205-003）。
    const result: any = keywordText.trim()
      ? await searchProduct(keywordText.trim(), undefined, 'active')
      : await listProductPage({ pageNum: 1, pageSize: 50 })
    if (sequence !== productSequence) return
    const rows = result?.data?.records || result?.data?.list || result?.data || []
    products.value = [...new Map([...pinnedProducts, ...rows].map((row: any) => [Number(row.productId), row])).values()]
  } catch (error: any) {
    if (sequence === productSequence) ElMessage.error(error?.message || '产品选项加载失败')
  } finally {
    if (sequence === productSequence) productsLoading.value = false
  }
}
const rows = ref<any[]>([])

const pickedStyleIds = computed(() => {
  const ids = new Set<number>()
  for (const row of rows.value) if (row.styleId) ids.add(Number(row.styleId))
  return ids
})

function reset() {
  filmId.value = 0
  revision.value = 0
  designLocked.value = false
  existingDesignId.value = undefined
  Object.assign(form, { kind: 'LEAF', filmNo: '', name: '', childFilmIds: [], designFile: null })
  rows.value = [emptyStyleRow()]
}

async function prepare() {
  reset()
  if (!isEdit.value) return
  if (!props.film) return
  loadingDetail.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(props.film.filmId))
    const data = result?.data || {}
    filmId.value = Number(data.filmId)
    revision.value = Number(data.revision || 0)
    form.name = data.name || ''
    designLocked.value = (data.requests || []).some((request: any) => request.status !== 'CANCELLED')
    existingDesignId.value = data.designFileId ? Number(data.designFileId) : undefined
    rows.value = (data.styles || []).map((style: any) => ({
      styleId: Number(style.styleId),
      styleNo: style.styleNo || '',
      name: style.name || '',
      productId: style.productId ?? undefined,
      productCode: style.productCode || '',
      productName: style.productName || '',
      colorNo: style.colorNo || '',
      inkNo: style.inkNo || '',
      inkMaterialId: style.inkMaterialId ?? undefined,
      printSide: style.printSide || '',
      printOptions: style.printOptions || '',
      finish: style.finish || '',
      mesh: style.mesh ?? undefined,
      image: null,
    }))
    if (!rows.value.length) rows.value = [emptyStyleRow()]
  } catch (error: any) {
    ElMessage.error(error?.message || '档案详情加载失败')
  } finally {
    loadingDetail.value = false
  }
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) void prepare()
  },
)

function close() { emit('update:modelValue', false) }
function onDesignChange(file: any) { form.designFile = (file?.raw as File) || null }
function addStyleRow() { rows.value.push(emptyStyleRow()) }


function onRowImage(row: any, file: any) {
  const raw = (file?.raw as File) || null
  if (!raw) return
  row.image = { file: raw, preview: URL.createObjectURL(raw) }
}

function copyStyleRow(row: any) {
  rows.value.push({
    styleId: undefined,
    styleNo: '',
    name: row.name ? `${row.name}（副本）`.slice(0, 200) : '',
    colorNo: row.colorNo || '',
    inkNo: '',
    inkMaterialId: undefined,
    productId: row.productId,
    productCode: row.productCode || '',
    productName: row.productName || '',
    printSide: row.printSide || '',
    printOptions: row.printOptions || '',
    finish: row.finish || '',
    mesh: row.mesh ?? undefined,
    image: null,
  })
}

// 批量上传：一张图可归多行（多行共用同一附件，上传只做一次）。
const batchVisible = ref(false)
const batchItems = ref<{ name: string; preview: string; file: File; rows: number[] }[]>([])
function openBatchImages() { batchItems.value = []; batchVisible.value = true }
function onBatchFiles(file: any) {
  const raw = (file?.raw as File) || null
  if (!raw) return
  if (batchItems.value.some((item) => item.file === raw)) return
  batchItems.value.push({ name: raw.name, preview: URL.createObjectURL(raw), file: raw, rows: [] })
}
function applyBatchImages() {
  const picked = batchItems.value.filter((item) => item.rows.length)
  if (!picked.length) return ElMessage.warning('请先给图片选择归属的样式行')
  for (const item of picked) for (const index of item.rows) {
    const row = rows.value[index]
    if (row) row.image = { file: item.file, preview: item.preview }
  }
  batchVisible.value = false
  ElMessage.success('已把图片应用到选中的样式行')
}

/** 一个样式行只能挂一张图：已被某张图占用时，其他图片的下拉里置灰；删掉该图即自动释放。 */
function batchStyleOwner(styleIndex: number) {
  const owner = batchItems.value.findIndex((item) => item.rows.includes(styleIndex))
  return owner >= 0 ? owner : undefined
}
function batchStyleLabel(style: any, index: number, current: number) {
  const base = style.name || `第 ${index + 1} 行（未填名称）`
  const owner = batchStyleOwner(index)
  if (owner === undefined || owner === current) return base
  return `${base}（已被 ${batchItems.value[owner].name} 占用）`
}

/** 引用行的图片随样式库走：点「随样式」查看该样式的样式图片。 */
const styleImageViewerUrl = ref('')
async function previewStyleImage(row: any) {
  if (!row?.styleId) return
  try {
    const result: any = await filmModelApi.styleDetail(Number(row.styleId))
    const fileId = Number(result?.data?.imageFileId || 0)
    if (!fileId) return ElMessage.info('该样式还未上传样式图片')
    styleImageViewerUrl.value = attachmentApi.downloadUrl(fileId)
  } catch (error: any) {
    ElMessage.error(error?.message || '样式图片加载失败')
  }
}

// 从样式库挑选：不限制启用状态，同一档案不重复加入。
const pickVisible = ref(false)
const pickKeyword = ref('')
const pickRows = ref<any[]>([])
const pickLoading = ref(false)
const pickPageNum = ref(1)
const pickPageSize = ref(10)
const pickTotal = ref(0)
const pickSelection = ref<any[]>([])
function canPickStyle(row: any) { return row.status !== styleStatusEnum.DISABLED.value && !pickedStyleIds.value.has(Number(row.styleId)) }
function onPickSelection(list: any[]) { pickSelection.value = list }
function openStylePicker() { pickKeyword.value = ''; pickSelection.value = []; pickPageNum.value = 1; void loadPickStyles(1); pickVisible.value = true }
async function loadPickStyles(page: number) {
  pickLoading.value = true
  try {
    const result: any = await filmModelApi.styles({ keyword: pickKeyword.value.trim() || undefined, pageNum: page, pageSize: pickPageSize.value })
    pickRows.value = result?.data?.records || []
    pickTotal.value = Number(result?.data?.total || 0)
    pickPageNum.value = page
  } catch (error: any) {
    pickRows.value = []
    pickTotal.value = 0
    ElMessage.error(error?.message || '样式库加载失败')
  } finally {
    pickLoading.value = false
  }
}
function confirmPick() {
  if (!pickSelection.value.length) return
  let added = 0
  for (const style of pickSelection.value) {
    const styleId = Number(style.styleId)
    if (!styleId || !canPickStyle(style)) continue
    rows.value.push({
      styleId,
      styleNo: style.styleNo,
      name: style.name,
      colorNo: style.colorNo || '',
      inkNo: style.inkNo || '',
      inkMaterialId: style.inkMaterialId ?? undefined,
      printSide: style.printSide || '',
      printOptions: style.printOptions || '',
      finish: style.finish || '',
      mesh: style.mesh ?? undefined,
      image: null,
    })
    added += 1
  }
  pickVisible.value = false
  pickSelection.value = []
  ElMessage.success(added ? `已加入 ${added} 个样式` : '选中的样式已在表格中')
}

const styleEditor = ref<InstanceType<typeof StyleFormDialog> | null>(null)
watch(() => props.modelValue, visible => { if (!visible) styleEditor.value?.dismiss() })
async function openStyleEdit(row: any) { await styleEditor.value?.openEdit(row) }
function onStyleSaved(style: any, previousFilmIds: number[]) {
  const index = rows.value.findIndex(row => Number(row.styleId) === Number(style.styleId))
  // 在子弹窗解除当前档案的已有绑定时，父表单同步移除，防止再次保存把关联加回来。
  if (isEdit.value && previousFilmIds.includes(filmId.value) && !style.filmIds.includes(filmId.value)) {
    if (index >= 0) rows.value.splice(index, 1)
    return
  }
  const row = { ...style, image: null }
  if (index >= 0) rows.value.splice(index, 1, row)
  else rows.value.push(row)
}

function stylePayloadRows() {
  return rows.value.filter((row) => row.styleId || (row.name && String(row.name).trim()))
}

function stylePayload() {
  return stylePayloadRows().map((row) =>
    row.styleId
      ? { styleId: Number(row.styleId) }
      : {
          name: String(row.name).trim(),
          productId: row.productId || undefined,
          colorNo: row.colorNo?.trim() || undefined,
          printSide: row.printSide || undefined,
          printOptions: row.printOptions || undefined,
          finish: row.finish?.trim() || undefined,
          mesh: row.mesh || undefined,
        },
  )
}

async function uploadDesign(targetFilmId: number, file: File) {
  const uploaded: any = await attachmentApi.upload(file, 'print_film', targetFilmId)
  return Number(uploaded?.data)
}

/**
 * 保存后按行绑定图片：保存接口按入参顺序返回 styleIds，行号一一对应，不再按「新建行」重新数字。
 * revision 取该行当前值再用——写死 0 会被判「样式已变化」；已启用/停用的样式按规则不能换图，跳过并提示。
 */
async function bindRowImages(styleIds: number[], includeNewRows: boolean) {
  const payloadRows = stylePayloadRows()
  const skipped: string[] = []
  const failed: string[] = []
  for (let index = 0; index < payloadRows.length; index += 1) {
    const row: any = payloadRows[index]
    const styleId = Number(styleIds[index] || 0)
    if (!row?.image?.file || !styleId) continue
    if (!includeNewRows && !row.styleId) continue // 新建行的图片由建档接口同事务绑定
    try {
      const detail: any = await filmModelApi.styleDetail(styleId)
      const style = detail?.data || {}
      if (style.status !== styleStatusEnum.DRAFT.value) {
        skipped.push(`${style.styleNo || row.name}（${styleStatusEnum.getLabel(style.status)}）`)
        continue
      }
      const uploaded: any = await attachmentApi.upload(row.image.file, 'film-style', styleId)
      const fileId = Number(uploaded?.data || 0)
      if (!fileId) {
        failed.push(style.styleNo || row.name)
        continue
      }
      await filmModelApi.updateStyle(styleId, {
        name: style.name,
        productId: style.productId ?? undefined,
        colorNo: style.colorNo ?? undefined,
        inkNo: style.inkNo ?? undefined,
        inkMaterialId: style.inkMaterialId ?? undefined,
        printSide: style.printSide ?? undefined,
        printOptions: style.printOptions ?? undefined,
        finish: style.finish ?? undefined,
        mesh: style.mesh ?? undefined,
        imageFileId: fileId,
        expectedRevision: Number(style.revision ?? 0),
      })
    } catch (error: any) {
      failed.push(`${row.name || styleId}（${error?.message || '上传失败'}）`)
    }
  }
  if (skipped.length) ElMessage.warning(`以下样式已启用或停用，图片不能更换：${skipped.join('、')}`)
  if (failed.length) ElMessage.error(`以下样式的图片没存上，请重试：${failed.join('、')}`)
}

async function save() {
  if (saving.value) return
  if (!isEdit.value) return saveCreate()
  return saveEdit()
}

function firstMissingProductRow() {
  return rows.value.find((row) => !row.styleId && String(row.name || '').trim() && !row.productId)
}

async function saveCreate() {
  const designFile = form.designFile
  if (!designFile) return ElMessage.warning('请上传完整菲林设计图')
  if (form.kind === 'LEAF' && firstMissingProductRow()) return ElMessage.warning('新建样式必须选择产品')
  const leafStyles = form.kind === 'LEAF' ? stylePayload() : []
  if (form.kind === 'LEAF' && !leafStyles.length) return ElMessage.warning('没有样式的图案不能加入档案')
  if (form.kind === 'COMPOSITE' && form.childFilmIds.length < 2) return ElMessage.warning('组合至少选择两个成员')
  saving.value = true
  try {
    // 档案、样式、设计图与样式图片一次提交：服务端同事务落库，任一步失败整单回滚，
    // 不会留下“档案已建、图片没传完”的半成品，也不会因重试再建一张（dev-20261205-003）。
    const body = new FormData()
    body.append('command', JSON.stringify({
      filmNo: form.filmNo.trim() || undefined,
      name: form.name.trim() || undefined,
      styles: form.kind === 'LEAF' ? leafStyles : undefined,
      childFilmIds: form.kind === 'COMPOSITE' ? [...form.childFilmIds] : undefined,
    }))
    body.append('design', designFile)
    if (form.kind === 'LEAF') {
      // 图片下标对应 command.styles 的行号；服务端按同一顺序取 styleIds 绑定。
      const payloadRows = stylePayloadRows()
      const slots: number[] = []
      payloadRows.forEach((row, index) => {
        if (row.styleId || !row.image?.file) return
        body.append('images', row.image.file)
        slots.push(index)
      })
      body.append('imageSlots', JSON.stringify(slots))
    }
    const created: any = await filmModelApi.createFilmWithFiles(body)
    await bindRowImages((created?.data?.styleIds || []).map((id: any) => Number(id)), false)
    close()
    ElMessage.success('档案已创建')
    emit('saved')
  } catch (error: any) {
    ElMessage.error(error?.message || '档案创建失败')
  } finally {
    saving.value = false
  }
}

async function saveEdit() {
  if (firstMissingProductRow()) return ElMessage.warning('新建样式必须选择产品')
  const styles = stylePayload()
  if (!styles.length) return ElMessage.warning('没有样式的图案不能保留在档案中')
  saving.value = true
  try {
    let designFileId: number | undefined
    if (form.designFile && !designLocked.value) designFileId = await uploadDesign(filmId.value, form.designFile)
    const updated: any = await filmModelApi.updateFilm(filmId.value, {
      name: form.name.trim() || undefined,
      designFileId,
      styles,
      expectedRevision: revision.value,
    })
    // 图片按行绑定：update 按入参顺序返回全部样式的 styleIds（含引用行），与行号一一对应。
    await bindRowImages((updated?.data?.styleIds || []).map((id: any) => Number(id)), true)
    close()
    ElMessage.success('档案已保存')
    emit('saved')
  } catch (error: any) {
    ElMessage.error(error?.message || '档案保存失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.picked { margin-left: 10px; color: #67c23a; font-size: 12px; }
.muted { color: #909399; font-size: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 8px; }
.row-image { display: flex; align-items: center; gap: 4px; }
.style-actions { display: flex; gap: 8px; margin-top: 6px; }
</style>
