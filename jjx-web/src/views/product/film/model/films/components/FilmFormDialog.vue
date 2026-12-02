<template>
  <AppDialog
    :model-value="modelValue"
    :title="isEdit ? '编辑档案' : '新建档案'"
    width="min(920px, 92vw)"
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
            <el-table-column label="色号" width="150">
              <template #default="{ row }">
                <span v-if="row.styleId">{{ row.colorNo || '-' }}</span>
                <PrintFieldAutocomplete v-else v-model="row.colorNo" field="colorNo" width="100%" />
              </template>
            </el-table-column>
            <el-table-column label="油墨" width="170">
              <template #default="{ row }">
                <span v-if="row.styleId">{{ row.inkNo || '-' }}</span>
                <InkInput v-else :ink-no="row.inkNo" :ink-material-id="row.inkMaterialId" @change="(v: any) => onRowInk(row, v)" />
              </template>
            </el-table-column>
            <el-table-column label="印法" width="100">
              <template #default="{ row }">
                <span v-if="row.styleId">{{ row.printSide || '-' }}</span>
                <el-select v-else v-model="row.printSide" clearable placeholder="选择">
                  <el-option label="正印" value="正印" />
                  <el-option label="反印" value="反印" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="表面效果" width="110">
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
                <span v-if="row.styleId" class="muted">随样式</span>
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
    <el-alert type="info" :closable="false" show-icon title="先选图片，再为每张图选择归属的样式行；一张图可以同时归给多行。" />
    <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" multiple :on-change="onBatchFiles">
      <el-button :icon="Plus">选择图片（可多选）</el-button>
    </el-upload>
    <el-table :data="batchItems" size="small" border style="margin-top: 10px">
      <el-table-column label="图片" width="90">
        <template #default="{ row }"><el-image :src="row.preview" fit="cover" style="width: 48px; height: 48px" /></template>
      </el-table-column>
      <el-table-column prop="name" label="文件名" min-width="160" show-overflow-tooltip />
      <el-table-column label="归属样式行" min-width="260">
        <template #default="{ row }">
          <el-select v-model="row.rows" multiple collapse-tags placeholder="选择样式行" style="width: 100%">
            <el-option v-for="(style, index) in rows" :key="index" :value="index" :label="style.name || `第 ${index + 1} 行（未填名称）`" />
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
      <el-table-column prop="inkNo" label="油墨" width="130" show-overflow-tooltip />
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

  <el-dialog v-model="styleEditVisible" title="编辑引用样式" width="560px" append-to-body>
    <el-alert type="warning" :closable="false" show-icon title="修改会同步影响引用该样式的其他档案；已被实体片或网版引用时后端会拒绝。" style="margin-bottom: 12px" />
    <el-form label-width="90px">
      <el-form-item label="样式编号"><span>{{ styleEdit.styleNo }}</span></el-form-item>
      <el-form-item label="名称" required><el-input v-model="styleEdit.name" maxlength="200" /></el-form-item>
      <el-form-item label="色号"><PrintFieldAutocomplete v-model="styleEdit.colorNo" field="colorNo" width="100%" /></el-form-item>
      <el-form-item label="油墨"><InkInput :ink-no="styleEdit.inkNo" :ink-material-id="styleEdit.inkMaterialId" @change="onStyleEditInk" /></el-form-item>
      <el-form-item label="印法">
        <el-select v-model="styleEdit.printSide" clearable placeholder="选择" style="width: 100%">
          <el-option label="正印" value="正印" />
          <el-option label="反印" value="反印" />
        </el-select>
      </el-form-item>
      <el-form-item label="表面效果"><el-input v-model="styleEdit.finish" maxlength="100" /></el-form-item>
      <el-form-item label="目数"><el-input-number v-model="styleEdit.mesh" :min="1" :max="10000" controls-position="right" style="width: 100%" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="styleEditVisible = false">取消</el-button>
      <el-button type="primary" :loading="styleEditSaving" @click="saveStyleEdit">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/** 档案新建/编辑统一表单（dev-20261202-021）：同一套样式表格，create/edit 只差预填与提交接口。 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi } from '@/api/product/film'
import { StyleStatusEnum } from '@/enums/product/film'
import PrintFieldAutocomplete from '@/components/print/PrintFieldAutocomplete.vue'
import InkInput from '@/components/printing/InkInput.vue'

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
  return { styleId: undefined as number | undefined, styleNo: '', name: '', colorNo: '', inkNo: '', inkMaterialId: undefined as number | undefined, printSide: '', finish: '', mesh: undefined as number | undefined, image: null as any }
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
      colorNo: style.colorNo || '',
      inkNo: style.inkNo || '',
      inkMaterialId: style.inkMaterialId ?? undefined,
      printSide: style.printSide || '',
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

function onRowInk(row: any, value: { inkNo: string; inkMaterialId: number | null }) {
  row.inkNo = value.inkNo || ''
  row.inkMaterialId = value.inkMaterialId ?? undefined
}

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
    inkNo: row.inkNo || '',
    inkMaterialId: row.inkMaterialId ?? undefined,
    printSide: row.printSide || '',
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

// 从样式库挑选：只让选 ACTIVE 且未在表格中的样式。
const pickVisible = ref(false)
const pickKeyword = ref('')
const pickRows = ref<any[]>([])
const pickLoading = ref(false)
const pickPageNum = ref(1)
const pickPageSize = ref(10)
const pickTotal = ref(0)
const pickSelection = ref<any[]>([])
function canPickStyle(row: any) { return row.status === 'ACTIVE' && !pickedStyleIds.value.has(Number(row.styleId)) }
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
    if (!styleId || pickedStyleIds.value.has(styleId)) continue
    rows.value.push({
      styleId,
      styleNo: style.styleNo,
      name: style.name,
      colorNo: style.colorNo || '',
      inkNo: style.inkNo || '',
      inkMaterialId: style.inkMaterialId ?? undefined,
      printSide: style.printSide || '',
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

// 引用行编辑：先问后端能不能改，不能改就提示原因并引导复制。
const styleEditVisible = ref(false)
const styleEditSaving = ref(false)
const styleEdit = reactive({ styleId: 0, styleNo: '', name: '', colorNo: '', inkNo: '', inkMaterialId: undefined as number | undefined, printSide: '', finish: '', mesh: undefined as number | undefined, revision: 0 })
function onStyleEditInk(value: { inkNo: string; inkMaterialId: number | null }) {
  styleEdit.inkNo = value.inkNo || ''
  styleEdit.inkMaterialId = value.inkMaterialId ?? undefined
}
async function openStyleEdit(row: any) {
  try {
    const result: any = await filmModelApi.styleEditable(Number(row.styleId))
    const data = result?.data
    if (!data?.editable) {
      const reason = data?.reason || '该样式当前不可编辑'
      try {
        await ElMessageBox.confirm(reason, '不可编辑', { confirmButtonText: '复制为新样式', cancelButtonText: '取消', type: 'warning' })
        copyStyleRow(row)
      } catch { /* 取消 */ }
      return
    }
  } catch (error: any) {
    ElMessage.error(error?.message || '校验编辑权限失败')
    return
  }
  const list: any = await filmModelApi.styles({ keyword: row.styleNo, pageNum: 1, pageSize: 50 })
  const target = (list?.data?.records || []).find((item: any) => Number(item.styleId) === Number(row.styleId))
  Object.assign(styleEdit, {
    styleId: Number(row.styleId),
    styleNo: row.styleNo || target?.styleNo || '',
    name: target?.name ?? row.name ?? '',
    colorNo: target?.colorNo ?? row.colorNo ?? '',
    inkNo: target?.inkNo ?? row.inkNo ?? '',
    inkMaterialId: target?.inkMaterialId ?? row.inkMaterialId ?? undefined,
    printSide: target?.printSide ?? row.printSide ?? '',
    finish: target?.finish ?? row.finish ?? '',
    mesh: target?.mesh ?? row.mesh ?? undefined,
    revision: Number(target?.revision ?? 0),
  })
  styleEditVisible.value = true
}
async function saveStyleEdit() {
  if (styleEditSaving.value) return
  if (!styleEdit.name.trim()) return ElMessage.warning('请填写样式名称')
  styleEditSaving.value = true
  try {
    await filmModelApi.updateStyle(styleEdit.styleId, {
      name: styleEdit.name.trim(),
      colorNo: styleEdit.colorNo.trim() || undefined,
      inkNo: styleEdit.inkNo.trim() || undefined,
      inkMaterialId: styleEdit.inkMaterialId,
      printSide: styleEdit.printSide || undefined,
      finish: styleEdit.finish.trim() || undefined,
      mesh: styleEdit.mesh || undefined,
      expectedRevision: styleEdit.revision,
    })
    const row = rows.value.find((item) => Number(item.styleId) === styleEdit.styleId)
    if (row) {
      row.name = styleEdit.name.trim()
      row.colorNo = styleEdit.colorNo.trim()
      row.inkNo = styleEdit.inkNo.trim()
      row.inkMaterialId = styleEdit.inkMaterialId
      row.printSide = styleEdit.printSide
      row.finish = styleEdit.finish.trim()
      row.mesh = styleEdit.mesh
    }
    styleEditVisible.value = false
    ElMessage.success('样式已保存')
  } catch (error: any) {
    ElMessage.error(error?.message || '样式保存失败')
  } finally {
    styleEditSaving.value = false
  }
}

function stylePayload() {
  return rows.value
    .filter((row) => row.styleId || (row.name && String(row.name).trim()))
    .map((row) =>
      row.styleId
        ? { styleId: Number(row.styleId) }
        : {
            name: String(row.name).trim(),
            colorNo: row.colorNo?.trim() || undefined,
            inkNo: row.inkNo?.trim() || undefined,
            inkMaterialId: row.inkMaterialId || undefined,
            printSide: row.printSide || undefined,
            finish: row.finish?.trim() || undefined,
            mesh: row.mesh || undefined,
          },
    )
}

async function uploadDesign(targetFilmId: number, file: File) {
  const uploaded: any = await attachmentApi.upload(file, 'print_film', targetFilmId)
  return Number(uploaded?.data)
}

/** 图片只能在样式建好后上传：同一张图归多行时只上传一次、共用同一附件 ID。 */
async function uploadRowImages(targetRows: any[], orderedStyleIds: number[], done: number) {
  const uploaded = new Map<any, number>()
  for (let index = 0; index < targetRows.length; index += 1) {
    const row: any = targetRows[index]
    const styleId = orderedStyleIds[index + done]
    if (!row?.image || !styleId || row.styleId) continue
    let fileId = uploaded.get(row.image)
    if (!fileId) {
      const result: any = await attachmentApi.upload(row.image.file, 'film-style', styleId)
      fileId = Number(result?.data || 0)
      if (fileId) uploaded.set(row.image, fileId)
    }
    if (fileId)
      await filmModelApi.updateStyle(styleId, {
        name: String(row.name).trim(),
        colorNo: row.colorNo?.trim() || undefined,
        inkNo: row.inkNo?.trim() || undefined,
        inkMaterialId: row.inkMaterialId || undefined,
        printSide: row.printSide || undefined,
        finish: row.finish?.trim() || undefined,
        mesh: row.mesh || undefined,
        imageFileId: fileId,
        clearImage: false,
        expectedRevision: 0,
      })
  }
}

async function save() {
  if (saving.value) return
  if (!isEdit.value) return saveCreate()
  return saveEdit()
}

async function saveCreate() {
  if (!form.designFile) return ElMessage.warning('请上传完整菲林设计图')
  const leafStyles = form.kind === 'LEAF' ? stylePayload() : []
  if (form.kind === 'LEAF' && !leafStyles.length) return ElMessage.warning('没有样式的图案不能加入档案')
  if (form.kind === 'COMPOSITE' && form.childFilmIds.length < 2) return ElMessage.warning('组合至少选择两个成员')
  saving.value = true
  try {
    const created: any = await filmModelApi.createFilm({
      filmNo: form.filmNo.trim() || undefined,
      name: form.name.trim() || undefined,
      styles: form.kind === 'LEAF' ? leafStyles : undefined,
      childFilmIds: form.kind === 'COMPOSITE' ? [...form.childFilmIds] : undefined,
    })
    const newFilmId = Number(created?.data?.filmId)
    const styleIds: number[] = (created?.data?.styleIds || []).map((id: any) => Number(id))
    if (form.kind === 'LEAF' && styleIds.length) await uploadRowImages(rows.value.filter((row) => !row.styleId), styleIds, 0)
    if (newFilmId && form.designFile) {
      const designFileId = await uploadDesign(newFilmId, form.designFile)
      await filmModelApi.updateFilm(newFilmId, { name: form.name.trim() || undefined, designFileId, expectedRevision: 0 })
    }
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
    // 编辑时新建行的图片：update 只返回新建样式的 styleIds（按入参顺序）。
    const createdIds: number[] = (updated?.data?.styleIds || []).map((id: any) => Number(id))
    if (createdIds.length) await uploadRowImages(rows.value.filter((row) => !row.styleId && row.name), createdIds, 0)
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
