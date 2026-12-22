<template>
    <el-dialog v-model="dialogVisible" :title="form.styleId ? '编辑样式' : draftOnly ? '上传样式图片' : '新增样式'" width="620px" append-to-body :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving">
      <div v-if="draftOnly" class="draft-image-hint">
        图片先作为临时附件保存在当前印刷行，保存工艺路线时再绑定到色版；放弃路线或删除行不会生成正式附件。
      </div>
      <el-form label-width="96px">
        <el-form-item v-if="form.styleNo" label="样式编号"><span>{{ form.styleNo }}</span></el-form-item>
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
        <template v-if="!imageOnly">
        <el-form-item label="名称" required><el-input v-model="form.name" maxlength="200" /></el-form-item>
        <el-form-item label="色号">
          <ColorCodePicker v-model="form.colorNo" allow-manual placeholder="选择色号或手工输入" />
        </el-form-item>
        <el-form-item label="印刷方式">
          <el-select :model-value="printMethodText(form.printSide)" clearable @update:model-value="form.printOptions = preservePrintDirection(form.printOptions, form.printSide); form.printSide = $event">
            <el-option v-for="method in ['丝印', '柯印', '烫金']" :key="method" :value="method" :label="method" />
          </el-select>
        </el-form-item>
        <el-form-item label="印法 / 要求"><PrintRequirementsEditor v-model="form.printOptions" :legacy-method="form.printSide" /></el-form-item>
        <el-form-item label="色版备注"><el-input v-model="form.finish" type="textarea" maxlength="100" /></el-form-item>
        <el-form-item label="目数"><el-input-number v-model="form.mesh" :min="1" :max="10000" /></el-form-item>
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
        </template>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
</template>

<script setup lang="ts">
/** 样式唯一编辑入口：主列表和档案表单共用字段、回读、图片及保存。 */
import { onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import { filmModelApi } from '@/api/product/film'
import { attachmentApi } from '@/api/system/attachment'
import { attachmentRefApi } from '@/api/system/attachmentRef'
import { listProductPage, searchProduct } from '@/api/product'
import { StyleStatusEnum } from '@/enums/product/film'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import PrintRequirementsEditor from '@/components/printing/PrintRequirementsEditor.vue'
import { printMethodText, preservePrintDirection } from '@/utils/printRequirements'
const props = withDefaults(defineProps<{ imageOnly?: boolean }>(), { imageOnly: false })
const emit = defineEmits<{ saved: [style: any, previousFilmIds: number[]] }>()
const statusEnum = StyleStatusEnum
const saving = ref(false)
const dialogVisible = ref(false)
/** 路线未保存行的临时图片模式：只上传到图片草稿，不创建/更新样式。 */
const draftOnly = ref(false)
const draftKey = ref('')
const form = reactive({
  styleId: 0,
  styleNo: '',
  name: '',
  colorNo: '',
  inkNo: '',
  inkMaterialId: undefined as number | undefined,
  printSide: '',
  printOptions: '',
  finish: '',
  mesh: undefined as number | undefined,
  imageFileId: undefined as number | undefined,
  productId: undefined as number | undefined,
  filmIds: [] as number[],
  status: StyleStatusEnum.DRAFT.value as string,
  revision: 0,
  clearImage: false,
})
const pendingImage = ref<File | null>(null)
const imagePreview = ref('')

const films = ref<{ filmId: number; filmNo: string; name?: string }[]>([])
const filmsLoading = ref(false)
const products = ref<{ productId: number; productCode: string; productName: string }[]>([])
const productsLoading = ref(false)
let openSequence = 0
let filmSequence = 0
let productSequence = 0
let previousFilmIds: number[] = []
let pinnedFilms: { filmId: number; filmNo: string; name?: string }[] = []
let pinnedProducts: { productId: number; productCode: string; productName: string }[] = []
let objectUrl = ''

function releasePreview() {
  if (objectUrl) URL.revokeObjectURL(objectUrl)
  objectUrl = ''
}
onBeforeUnmount(() => { openSequence++; filmSequence++; productSequence++; releasePreview() })

async function searchFilms(keywordText = '') {
  const sequence = ++filmSequence
  filmsLoading.value = true
  try {
    const result: any = await filmModelApi.films({ keyword: keywordText.trim() || undefined, pageNum: 1, pageSize: 100 })
    if (sequence !== filmSequence) return
    films.value = [...new Map([...pinnedFilms, ...(result?.data?.records || [])].map(row => [Number(row.filmId), row])).values()]
  } catch (error: any) {
    if (sequence === filmSequence) ElMessage.error(error?.message || '菲林选项加载失败')
  } finally {
    if (sequence === filmSequence) filmsLoading.value = false
  }
}
async function searchProducts(keywordText = '') {
  const sequence = ++productSequence
  productsLoading.value = true
  try {
    // 与档案表单同口径：未发布产品也要能选（dev-20261205-003）。
    const result: any = keywordText.trim()
      ? await searchProduct(keywordText.trim(), undefined, 'active')
      : await listProductPage({ pageNum: 1, pageSize: 50 })
    if (sequence !== productSequence) return
    const rows = result?.data?.records || result?.data?.list || result?.data || []
    products.value = [...new Map([...pinnedProducts, ...rows].map(row => [Number(row.productId), row])).values()]
  } catch (error: any) {
    if (sequence === productSequence) ElMessage.error(error?.message || '产品选项加载失败')
  } finally {
    if (sequence === productSequence) productsLoading.value = false
  }
}
function fillFormFrom(row: any) {
  draftOnly.value = false
  releasePreview()
  Object.assign(form, {
    styleId: Number(row.styleId || 0), styleNo: row.styleNo || '', name: row.name || '',
    colorNo: row.colorNo || '', inkNo: row.inkNo || '', inkMaterialId: row.inkMaterialId ?? undefined,
    printSide: row.printSide || '', printOptions: row.printOptions || '', finish: row.finish || '', mesh: row.mesh ?? undefined,
    imageFileId: row.imageFileId ?? undefined, productId: row.productId ?? undefined,
    filmIds: Array.isArray(row.filmIds) ? row.filmIds.map(Number) : [],
    status: row.status || StyleStatusEnum.DRAFT.value, revision: Number(row.revision || 0),
    clearImage: false,
  })
  previousFilmIds = [...form.filmIds]
  pinnedFilms = row.films || []
  pinnedProducts = row.productId ? [{ productId: Number(row.productId), productCode: row.productCode || '', productName: row.productName || String(row.productId) }] : []
  films.value = [...pinnedFilms]; products.value = [...pinnedProducts]
  pendingImage.value = null
  imagePreview.value = row.imageFileId ? attachmentApi.downloadUrl(Number(row.imageFileId)) : ''
  void searchFilms(); void searchProducts()
}
function openCreate() {
  if (saving.value) return
  openSequence++
  fillFormFrom({})
  dialogVisible.value = true
}
function copyAsNew(row: any) {
  if (saving.value) return
  openSequence++
  fillFormFrom({ ...row, styleId: 0, styleNo: '', inkNo: '', inkMaterialId: undefined, revision: 0, status: StyleStatusEnum.DRAFT.value })
  previousFilmIds = []
  form.name = `${row.name || ''}（副本）`.slice(0, 200)
  dialogVisible.value = true
}
async function openEdit(row: any) {
  if (saving.value) return
  const sequence = ++openSequence
  dialogVisible.value = false
  try {
    const [detail, editable]: any[] = await Promise.all([
      filmModelApi.styleDetail(Number(row.styleId)),
      props.imageOnly ? Promise.resolve({ data: { editable: true } }) : filmModelApi.styleEditable(Number(row.styleId)),
    ])
    if (sequence !== openSequence) return
    const style = detail?.data
    if (!style || Number(style.styleId) !== Number(row.styleId)) throw new Error('样式详情不完整，请刷新后重试')
    if (props.imageOnly && style.status !== StyleStatusEnum.DRAFT.value) throw new Error('样式已启用或停用，图片不可更换')
    if (!editable?.data?.editable) {
      try {
        await ElMessageBox.confirm(editable?.data?.reason || '该样式当前不可编辑', '不可编辑', {
          confirmButtonText: '复制为新样式', cancelButtonText: '取消', type: 'warning',
        })
      } catch { return }
      if (sequence === openSequence) copyAsNew(style)
      return
    }
    fillFormFrom(style)
    dialogVisible.value = true
  } catch (error: any) {
    if (sequence === openSequence) ElMessage.error(error?.message || '样式加载失败')
  }
}
function openDraftImage(options: { productId?: number | null; draftKey: string; imageFileId?: number | null }) {
  if (saving.value) return
  openSequence++
  releasePreview()
  Object.assign(form, {
    styleId: 0, styleNo: '', name: '', colorNo: '', inkNo: '', inkMaterialId: undefined,
    printSide: '', printOptions: '', finish: '', mesh: undefined,
    imageFileId: options.imageFileId ?? undefined, productId: options.productId ?? undefined,
    filmIds: [], status: StyleStatusEnum.DRAFT.value, revision: 0, clearImage: false,
  })
  previousFilmIds = []
  pinnedFilms = []
  pinnedProducts = []
  films.value = []
  products.value = []
  pendingImage.value = null
  imagePreview.value = options.imageFileId ? attachmentApi.downloadUrl(Number(options.imageFileId)) : ''
  draftOnly.value = true
  draftKey.value = options.draftKey
  dialogVisible.value = true
}
function dismiss() {
  openSequence++
  if (!saving.value) dialogVisible.value = false
}
defineExpose({ openCreate, openEdit, openDraftImage, copyAsNew, dismiss })


function onFileChange(file: any) {
  const raw: File | undefined = file?.raw
  if (!raw) return
  if (!raw.type.startsWith('image/')) return ElMessage.warning('请选择图片文件')
  if (raw.size > 10 * 1024 * 1024) return ElMessage.warning('图片不能超过 10MB')
  releasePreview()
  pendingImage.value = raw
  objectUrl = URL.createObjectURL(raw)
  imagePreview.value = objectUrl
  form.clearImage = false
}

function clearImage() {
  releasePreview()
  pendingImage.value = null
  imagePreview.value = ''
  form.imageFileId = undefined
  form.clearImage = true
}

function draftUploadKey() {
  return `rp-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}-${Math.random().toString(36).slice(2, 12)}`
}

async function save() {
  if (saving.value) return
  if (!draftOnly.value) {
    if (!form.name.trim()) return ElMessage.warning('请填写样式名称')
    if (!form.productId) return ElMessage.warning('请选择产品')
  } else if (!pendingImage.value && !form.imageFileId && !form.clearImage) {
    return ElMessage.warning('请选择样式图片')
  }
  saving.value = true
  try {
    if (draftOnly.value) {
      let imageId = form.clearImage ? 0 : Number(form.imageFileId) || 0
      let uploaded = false
      if (pendingImage.value) {
        if (!form.productId) throw new Error('请先选择产品后再上传样式图片')
        const response: any = await attachmentRefApi.tempUpload(
          pendingImage.value,
          draftUploadKey(),
          undefined,
          null,
          { sourceType: 'film-style', productId: form.productId, draftKey: draftKey.value }
        )
        imageId = Number(response?.data)
        if (!imageId) throw new Error('图片上传未返回文件ID')
        uploaded = true
      }
      form.imageFileId = imageId || undefined
      pendingImage.value = null
      dialogVisible.value = false
      ElMessage.success(
        uploaded ? '图片已上传，保存工艺路线后绑定' : imageId ? '图片未变更' : '已移除样式图片'
      )
      emit('saved', {
        styleId: 0,
        draft: true,
        draftKey: draftKey.value,
        imageFileId: imageId || null,
        clearImage: form.clearImage,
        name: form.name,
        colorNo: form.colorNo,
        revision: 0,
      }, [])
      return
    }
    const payload: any = {
      name: form.name.trim(),
      imageFileId: form.imageFileId,
      clearImage: form.clearImage,
      productId: form.productId,
      filmIds: [...form.filmIds],
      colorNo: form.colorNo.trim() || undefined,
      printSide: form.printSide || undefined,
      printOptions: form.printOptions || undefined,
      finish: form.finish.trim() || undefined,
      mesh: form.mesh || undefined,
    }
    const existed = Boolean(form.styleId)
    let result: any
    if (!existed) {
      result = await filmModelApi.createStyle(payload)
      form.styleId = Number(result?.data?.styleId)
      if (!form.styleId) throw new Error('新增样式未返回ID')
      form.styleNo = result?.data?.styleNo || ''
      form.revision = Number(result?.data?.revision || 0)
    }
    if (existed || pendingImage.value) {
      payload.inkNo = form.inkNo || undefined
      payload.inkMaterialId = form.inkMaterialId
      payload.status = form.status
      payload.expectedRevision = form.revision
      if (pendingImage.value) {
        const uploaded: any = await attachmentApi.upload(pendingImage.value, 'film-style', form.styleId)
        const imageId = Number(uploaded?.data)
        if (!imageId) throw new Error('图片上传未返回文件ID')
        form.imageFileId = payload.imageFileId = imageId
        pendingImage.value = null
        payload.clearImage = false
      }
      result = await filmModelApi.updateStyle(form.styleId, payload)
    }
    const saved = { ...form, ...result?.data, filmIds: [...form.filmIds] }
    saved.films = films.value.filter(row => saved.filmIds.includes(Number(row.filmId)))
    const product = products.value.find(row => Number(row.productId) === Number(saved.productId))
    saved.productCode = product?.productCode; saved.productName = product?.productName
    form.revision = Number(saved.revision)
    dialogVisible.value = false
    ElMessage.success('样式已保存')
    emit('saved', saved, [...previousFilmIds])
  } catch (error: any) {
    ElMessage.error(error?.message || (draftOnly.value ? '图片上传失败，请重试' : '样式保存失败'))
  } finally {
    saving.value = false
  }
}

</script>
<style scoped>
.draft-image-hint { margin-bottom: 12px; color: var(--el-text-color-secondary); font-size: 12px; line-height: 18px; }
.image-field { display: flex; align-items: center; gap: 12px; }
.image-preview { width: 64px; height: 64px; border-radius: 4px; }
</style>
