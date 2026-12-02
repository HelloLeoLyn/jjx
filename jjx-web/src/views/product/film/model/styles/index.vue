<template>
  <div class="app-container film-styles">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="样式编号 / 名称 / 色号" style="width: 240px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button type="success" :icon="Plus" @click="openCreate">新增样式</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="rows" v-loading="loading" border stripe size="small">
        <el-table-column label="图片" width="80" align="center">
          <template #default="{ row }">
            <el-image
              v-if="row.imageFileId"
              :src="attachmentApi.downloadUrl(row.imageFileId)"
              :preview-src-list="[attachmentApi.downloadUrl(row.imageFileId)]"
              preview-teleported
              fit="cover"
              style="width: 44px; height: 44px"
            />
            <span v-else class="muted">无</span>
          </template>
        </el-table-column>
        <el-table-column prop="styleNo" label="样式编号" width="150" />
        <el-table-column prop="name" label="名称" min-width="140" show-overflow-tooltip />
        <el-table-column prop="colorNo" label="色号" width="110" />
        <el-table-column prop="printSide" label="印法" width="90" />
        <el-table-column prop="finish" label="表面效果" width="120" show-overflow-tooltip />
        <el-table-column prop="mesh" label="目数" width="80" align="center" />
        <el-table-column label="产品" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.productName || '-' }}</template>
        </el-table-column>
        <el-table-column label="所属菲林" width="100" align="center">
          <template #default="{ row }">{{ row.filmRefCount ?? 0 }} 张</template>
        </el-table-column>
        <el-table-column label="片覆盖" width="80" align="center">
          <template #default="{ row }">{{ row.copyRefCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="网版引用" width="90" align="center">
          <template #default="{ row }">{{ row.plateRefCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status === statusEnum.DRAFT.value"
              link
              type="success"
              size="small"
              @click="changeStatus(row, 'ACTIVE')"
            >
              启用
            </el-button>
            <el-button
              v-else-if="row.status === statusEnum.ACTIVE.value"
              link
              type="warning"
              size="small"
              @click="changeStatus(row, 'DISABLED')"
            >
              停用
            </el-button>
            <el-button
              v-if="canDelete(row)"
              v-hasPermi="['engineering:film:edit']"
              link type="danger" size="small"
              :loading="removingId === row.styleId" :disabled="removingId !== null"
              @click="removeStyle(row)"
            >删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        style="margin-top: 12px; justify-content: flex-end"
        @current-change="load"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="form.styleId ? '编辑样式' : '新增样式'" width="620px" append-to-body>
      <el-alert
        v-if="form.locked"
        type="warning"
        :closable="false"
        show-icon
        title="已被实体片或网版引用：名称/色号/印法/表面效果/目数已锁定，只能停用后另建"
        style="margin-bottom: 12px"
      />
      <el-form label-width="96px">
        <el-form-item label="样式图片">
          <div class="image-field">
            <el-image
              v-if="imagePreview"
              :src="imagePreview"
              :preview-src-list="[imagePreview]"
              preview-teleported
              fit="cover"
              class="image-preview"
            />
            <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" :on-change="onFileChange">
              <el-button :icon="Upload">{{ imagePreview ? '更换图片' : '上传图片' }}</el-button>
            </el-upload>
            <el-button v-if="imagePreview" link type="danger" @click="clearImage">移除</el-button>
          </div>
        </el-form-item>
        <el-form-item label="名称" required><el-input v-model="form.name" maxlength="200" :disabled="form.locked" /></el-form-item>
        <el-form-item label="色号">
          <PrintFieldAutocomplete v-model="form.colorNo" field="colorNo" width="100%" />
        </el-form-item>
        <el-form-item label="印法">
          <el-select v-model="form.printSide" clearable placeholder="正印/反印" style="width: 100%" :disabled="form.locked">
            <el-option label="正印" value="正印" />
            <el-option label="反印" value="反印" />
          </el-select>
        </el-form-item>
        <el-form-item label="表面效果"><el-input v-model="form.finish" maxlength="100" :disabled="form.locked" /></el-form-item>
        <el-form-item label="目数"><el-input-number v-model="form.mesh" :min="1" :max="10000" :disabled="form.locked" /></el-form-item>
        <el-form-item v-if="form.styleId" label="状态">
          <el-tag size="small" :type="statusEnum.getTagProps(form.status).type">{{ statusEnum.getLabel(form.status) }}</el-tag>
        </el-form-item>
        <el-form-item label="产品">
          <el-select
            v-model="form.productId"
            filterable
            remote
            clearable
            :remote-method="searchProducts"
            :loading="productsLoading"
            placeholder="搜索产品编码或名称"
            style="width: 100%"
          >
            <el-option v-for="product in products" :key="product.productId" :value="product.productId" :label="`${product.productCode} ${product.productName}`" />
          </el-select>
        </el-form-item>
        <el-form-item label="菲林">
          <el-select
            v-model="form.filmIds"
            multiple
            filterable
            remote
            :remote-method="searchFilms"
            :loading="filmsLoading"
            placeholder="搜索菲林编号或名称"
            style="width: 100%"
          >
            <el-option v-for="film in films" :key="film.filmId" :value="film.filmId" :label="`${film.filmNo} ${film.name || ''}`" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/** 印刷样式列表（dev-20261202-003 / 013）：样式是独立对象，可被多张菲林复用；可挂图片、产品与菲林。 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search, Upload } from '@element-plus/icons-vue'
import { filmModelApi } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'
import { listProductPage, searchProduct } from '@/api/product'
import { StyleStatusEnum } from '@/enums/product/film'
import PrintFieldAutocomplete from '@/components/print/PrintFieldAutocomplete.vue'

defineOptions({ name: 'FilmStyles' })

const statusEnum = StyleStatusEnum
const keyword = ref('')
const loading = ref(false)
const saving = ref(false)
const removingId = ref<number | null>(null)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)

const dialogVisible = ref(false)
const form = reactive({
  styleId: 0,
  name: '',
  colorNo: '',
  inkNo: '',
  inkMaterialId: undefined as number | undefined,
  printSide: '',
  finish: '',
  mesh: undefined as number | undefined,
  imageFileId: undefined as number | undefined,
  productId: undefined as number | undefined,
  filmIds: [] as number[],
  status: StyleStatusEnum.DRAFT.value as string,
  revision: 0,
  locked: false,
  clearImage: false,
})
const pendingImage = ref<File | null>(null)
const imagePreview = ref('')

const films = ref<{ filmId: number; filmNo: string; name?: string }[]>([])
const filmsLoading = ref(false)
const products = ref<{ productId: number; productCode: string; productName: string }[]>([])
const productsLoading = ref(false)

async function load() {
  loading.value = true
  try {
    const result: any = await filmModelApi.styles({ keyword: keyword.value.trim() || undefined, pageNum: pageNum.value, pageSize: pageSize.value })
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    rows.value = []
    ElMessage.error(error?.message || '样式加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  pageNum.value = 1
  load()
}

async function searchFilms(keywordText = '') {
  filmsLoading.value = true
  try {
    const result: any = await filmModelApi.films({ keyword: keywordText.trim() || undefined, pageNum: 1, pageSize: 100 })
    films.value = result?.data?.records || []
  } catch {
    films.value = []
  } finally {
    filmsLoading.value = false
  }
}

async function searchProducts(keywordText = '') {
  productsLoading.value = true
  try {
    const result: any = keywordText.trim()
      ? await searchProduct(keywordText.trim())
      : await listProductPage({ pageNum: 1, pageSize: 50 })
    products.value = result?.data?.records || result?.data?.list || result?.data || []
  } catch {
    products.value = []
  } finally {
    productsLoading.value = false
  }
}

function openCreate() {
  Object.assign(form, {
    styleId: 0,
    name: '',
    colorNo: '',
    inkNo: '',
    inkMaterialId: undefined,
    printSide: '',
    finish: '',
    mesh: undefined,
    imageFileId: undefined,
    productId: undefined,
    filmIds: [],
    status: StyleStatusEnum.DRAFT.value,
    revision: 0,
    locked: false,
    clearImage: false,
  })
  pendingImage.value = null
  imagePreview.value = ''
  void searchFilms('')
  void searchProducts('')
  dialogVisible.value = true
}

function fillFormFrom(row: any) {
  Object.assign(form, {
    styleId: Number(row.styleId),
    name: row.name || '',
    colorNo: row.colorNo || '',
    inkNo: row.inkNo || '',
    inkMaterialId: row.inkMaterialId ?? undefined,
    printSide: row.printSide || '',
    finish: row.finish || '',
    mesh: row.mesh ?? undefined,
    imageFileId: row.imageFileId ?? undefined,
    productId: row.productId ?? undefined,
    filmIds: Array.isArray(row.filmIds) ? [...row.filmIds] : [],
    status: row.status || StyleStatusEnum.DRAFT.value,
    revision: Number(row.revision || 0),
    locked: Number(row.copyRefCount || 0) + Number(row.plateRefCount || 0) > 0,
    clearImage: false,
  })
  pendingImage.value = null
  imagePreview.value = row.imageFileId ? attachmentApi.downloadUrl(Number(row.imageFileId)) : ''
  void searchFilms('')
  void searchProducts('')
}

/** 复制为新样式：字段预填，样式号与状态由后端重新生成（草稿）。 */
function copyAsNew(row: any) {
  fillFormFrom({ ...row, styleId: 0, inkNo: '', inkMaterialId: undefined, revision: 0, status: StyleStatusEnum.DRAFT.value })
  form.styleId = 0
  form.revision = 0
  form.status = StyleStatusEnum.DRAFT.value
  form.name = `${row.name || ''}（副本）`.slice(0, 200)
  dialogVisible.value = true
}

async function openEdit(row: any) {
  try {
    const result: any = await filmModelApi.styleEditable(Number(row.styleId))
    const data = result?.data
    if (!data?.editable) {
      const reason = data?.reason || '该样式当前不可编辑'
      try {
        await ElMessageBox.confirm(reason, '不可编辑', {
          confirmButtonText: '复制为新样式',
          cancelButtonText: '取消',
          type: 'warning',
        })
        copyAsNew(row)
      } catch {
        /* 用户取消 */
      }
      return
    }
  } catch (error: any) {
    ElMessage.error(error?.message || '校验编辑权限失败')
    return
  }
  fillFormFrom(row)
  dialogVisible.value = true
}

async function changeStatus(row: any, target: 'ACTIVE' | 'DISABLED') {
  const label = target === 'ACTIVE' ? '启用' : '停用'
  try {
    await ElMessageBox.confirm(
      target === 'ACTIVE' ? '启用后样式将被锁定，身份字段不可再修改，确定启用？' : '停用后该样式只能另建替代，确定停用？',
      `${label}样式`,
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    if (target === 'ACTIVE') await filmModelApi.activateStyle(Number(row.styleId))
    else await filmModelApi.disableStyle(Number(row.styleId))
    ElMessage.success(`已${label}`)
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || `${label}失败`)
  }
}

function canDelete(row: any) {
  return row.status === statusEnum.DRAFT.value
    && Number(row.filmRefCount || 0) === 0
    && Number(row.copyRefCount || 0) === 0
    && Number(row.plateRefCount || 0) === 0
}

async function removeStyle(row: any) {
  if (removingId.value !== null || !canDelete(row)) return
  removingId.value = Number(row.styleId)
  try {
    try {
      await ElMessageBox.confirm(`确定删除草稿样式“${row.styleNo} ${row.name}”？删除后无法恢复。`, '删除样式', { type: 'warning' })
    } catch {
      return
    }
    try {
      await filmModelApi.deleteStyle(Number(row.styleId), Number(row.revision))
      ElMessage.success('样式已删除')
      if (rows.value.length === 1 && pageNum.value > 1) pageNum.value--
      await load()
    } catch (error: any) {
      ElMessage.error(error?.message || '样式删除失败')
    }
  } finally {
    removingId.value = null
  }
}

function onFileChange(file: any) {
  const raw: File | undefined = file?.raw
  if (!raw) return
  if (raw.size > 10 * 1024 * 1024) return ElMessage.warning('图片不能超过 10MB')
  pendingImage.value = raw
  imagePreview.value = URL.createObjectURL(raw)
  form.clearImage = false
}

function clearImage() {
  pendingImage.value = null
  imagePreview.value = ''
  form.imageFileId = undefined
  form.clearImage = true
}

async function save() {
  if (saving.value) return
  if (!form.name.trim()) return ElMessage.warning('请填写样式名称')
  saving.value = true
  try {
    const payload: any = {
      name: form.name.trim(),
      imageFileId: form.imageFileId,
      clearImage: form.clearImage,
      productId: form.productId,
      filmIds: [...form.filmIds],
      colorNo: form.colorNo.trim() || undefined,
      printSide: form.printSide || undefined,
      finish: form.finish.trim() || undefined,
      mesh: form.mesh || undefined,
    }
    if (form.styleId) {
      // 原样保留兼容元数据；新样式不再录入或继承旧油墨关联。
      payload.inkNo = form.inkNo || undefined
      payload.inkMaterialId = form.inkMaterialId
      payload.status = form.status
      payload.expectedRevision = form.revision
      if (pendingImage.value) {
        const uploaded: any = await attachmentApi.upload(pendingImage.value, 'film-style', form.styleId)
        payload.imageFileId = Number(uploaded?.data || 0) || form.imageFileId
        payload.clearImage = false
      }
      await filmModelApi.updateStyle(form.styleId, payload)
    } else {
      const created: any = await filmModelApi.createStyle(payload)
      const styleId = Number(created?.data?.styleId || 0)
      if (pendingImage.value && styleId) {
        const uploaded: any = await attachmentApi.upload(pendingImage.value, 'film-style', styleId)
        const fileId = Number(uploaded?.data || 0)
        if (fileId) await filmModelApi.updateStyle(styleId, { ...payload, imageFileId: fileId, clearImage: false, expectedRevision: 0 })
      }
    }
    dialogVisible.value = false
    ElMessage.success('样式已保存')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '样式保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
.muted { color: #c0c4cc; font-size: 12px; }
.image-field { display: flex; align-items: center; gap: 12px; }
.image-preview { width: 64px; height: 64px; border-radius: 4px; }
</style>
