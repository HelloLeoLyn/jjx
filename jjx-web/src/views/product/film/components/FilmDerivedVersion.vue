<template>
  <el-dialog :model-value="true" :title="independent ? '复制为新菲林' : '基于此版修订'" width="min(1000px, 96vw)" :show-close="!busy" :close-on-click-modal="false" :close-on-press-escape="!busy" @close="emit('cancel')">
    <p>来源：{{ artwork.artworkNo }} / {{ source.versionNo }}。{{ independent ? '建立独立档案与初始草稿，请重新填写编号、名称并选择产品。' : '保存为新草稿，原版本及当前生效版本保持不变。' }}</p>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-form label-width="100px" :disabled="saving || loading" @submit.prevent="save">
      <template v-if="independent">
        <el-form-item label="新菲林编号"><el-input v-model="basic.artworkNo" aria-label="新菲林编号" maxlength="64" placeholder="留空自动生成（产品系列-AW-001）" /></el-form-item>
        <el-form-item label="新菲林名称" required><el-input v-model="basic.name" aria-label="新菲林名称" maxlength="200" /></el-form-item>
        <el-form-item label="类别" required><el-select v-model="basic.family"><el-option v-for="family in ['面板','上线','下线']" :key="family" :value="family" :label="family" /></el-select></el-form-item>
        <el-form-item label="适用产品" required><el-select v-model="basic.productIds" multiple filterable remote :remote-method="searchProducts" :loading="productsLoading" @visible-change="visible => visible && searchProducts('')" style="width:100%" placeholder="重新选择适用产品"><el-option v-for="product in products" :key="product.productId" :value="product.productId" :label="`${product.productCode} ${product.productName}`" /></el-select></el-form-item>
      </template>
      <el-form-item label="图纸选择" required>
        <el-radio-group v-model="drawingMode" :disabled="busy">
          <el-radio value="REUSE" :disabled="!source.drawingFileId">沿用来源图纸</el-radio>
          <el-radio value="REPLACE">不沿用，可上传新图纸</el-radio>
        </el-radio-group>
      </el-form-item>
      <p v-if="drawingMode === 'REUSE'">沿用图纸：{{ source.drawingFileName || `图纸 #${source.drawingFileId}` }}</p>
      <FilmVersionFields ref="fields" :draft="draft" v-model:styles="styles" :draft-id="`film-derive-${requestId}`" :drawing-file-name="drawingMode === 'REUSE' ? source.drawingFileName : undefined" :locked="saving || loading" @uploaded="uploaded" @remove="removeDrawing" />
      <el-form-item :label="independent ? '复制原因' : '修订原因'" required><el-input v-model="reason" :aria-label="independent ? '复制原因' : '修订原因'" type="textarea" maxlength="500" /></el-form-item>
    </el-form>
    <template #footer><el-button :disabled="busy" @click="emit('cancel')">取消</el-button><el-button type="primary" :loading="saving" :disabled="busy && !saving" @click="save">{{ independent ? '保存新菲林' : '保存修订草稿' }}</el-button></template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { printingArtworkApi as api } from '@/api/product/film'
import { listProductPage, searchProduct } from '@/api/product'
import type { ProductItem } from '@/types/product'
import type { ArtworkDerivationCommand, ArtworkVersion, ArtworkView } from '@/types/engineering/printingArtwork'
import { readStyles, type FilmStyle } from '@/components/printing/printStyles'
import { filmError, newFilmRequestId } from '../composables/useFilmManagement'
import FilmVersionFields from './FilmVersionFields.vue'

const props=defineProps<{ artwork: ArtworkView; source: ArtworkVersion; independent?: boolean }>()
const emit=defineEmits<{ saved: [versionId: number, artworkId?: number]; cancel: [] }>()
const requestId=newFilmRequestId(), fields=ref<InstanceType<typeof FilmVersionFields>>()
const reason=ref(''), drawingMode=ref<''|'REUSE'|'REPLACE'>(''), error=ref(''), loading=ref(true), saving=ref(false)
const draft=reactive({versionNo:'',technicalSpec:props.source.technicalSpec || '',drawingFileId:undefined as number|undefined})
const styles=ref<FilmStyle[]>([])
const basic=reactive({artworkNo:'',name:'',family:props.artwork.family || '面板',productIds:[] as number[]})
const products=ref<ProductItem[]>([]),productsLoading=ref(false)
let productGeneration=0
async function searchProducts(keyword='') {
  const generation=++productGeneration;productsLoading.value=true
  try {
    const result=keyword.trim()?await searchProduct(keyword.trim()):await listProductPage({pageNum:1,pageSize:50})
    if(generation!==productGeneration) return
    const incoming:ProductItem[]=keyword.trim()?result.data || []:(result.data as any)?.records || []
    products.value=Array.from(new Map([...products.value.filter(p=>basic.productIds.includes(p.productId)),...incoming].map(p=>[p.productId,p])).values())
  } catch(failure) { if(generation===productGeneration) error.value=filmError(failure,'产品查询失败，请重试') }
  finally { if(generation===productGeneration) productsLoading.value=false }
}
onBeforeUnmount(()=>{productGeneration++})
let malformed=false
try { styles.value=readStyles(props.source.stylesJson).map(({ styleNo: _old, ...style })=>({...style})) }
catch { malformed=true;error.value='来源样式资料格式异常，请重新加载来源版本' }
const busy=computed(()=>saving.value || loading.value || !!fields.value?.uploading)
onMounted(async()=>{
  if(props.independent) {draft.versionNo='V1';loading.value=false;return}
  try { draft.versionNo=(await api.nextVersion(props.artwork.artworkId)).data.versionNo }
  catch(failure) { error.value=filmError(failure,'版本号建议读取失败，可手工填写版本号') }
  finally { loading.value=false }
})
function uploaded(payload:{attachmentId:number}) { drawingMode.value='REPLACE';draft.drawingFileId=payload.attachmentId }
function removeDrawing() { drawingMode.value='REPLACE';draft.drawingFileId=undefined;fields.value?.clearPending() }
async function save() {
  if(busy.value || malformed) return
  if(!drawingMode.value) return ElMessage.warning('请选择沿用或替换图纸')
  if(!reason.value.trim()) return ElMessage.warning(props.independent?'请填写复制原因':'请填写修订原因')
  if(props.independent && (!basic.name.trim() || !basic.productIds.length)) return ElMessage.warning('请填写新菲林名称并重新选择适用产品')
  if(!draft.versionNo.trim()) return ElMessage.warning('请填写版本号')
  const pending=fields.value?.getPendingEntries() || []
  if(pending.length>1) return ElMessage.warning('一个版本只保存一份图纸')
  if(drawingMode.value==='REPLACE' && pending.length && !pending[0].documentType) return ElMessage.warning('请选择图纸资料类型（二级）')
  if(drawingMode.value==='REUSE' && pending.length) return ElMessage.warning('已上传新图纸，请选择不沿用来源图纸')
  const command:ArtworkDerivationCommand={sourceRevision:props.source.revision || 0,drawingMode:drawingMode.value,draft:{
    requestId,expectedRevision:props.independent?0:props.artwork.revision || 0,versionNo:draft.versionNo.trim(),reason:reason.value.trim(),
    ...(props.independent?{artworkNo:basic.artworkNo.trim() || undefined,name:basic.name.trim(),family:basic.family,productIds:[...basic.productIds]}:{}),
    technicalSpec:draft.technicalSpec,stylesJson:JSON.stringify(styles.value),
    drawingFileId:drawingMode.value==='REUSE'?props.source.drawingFileId || undefined:pending[0]?.attachmentId,
    drawingDocumentType:drawingMode.value==='REPLACE'?pending[0]?.documentType || undefined:undefined,
  }}
  saving.value=true;error.value=''
  try {
    const result=await (props.independent?api.copy(props.source.versionId,command):api.revise(props.source.versionId,command))
    fields.value?.clearPending()
    if(props.independent) emit('saved',Number(result.data.versionId),Number(result.data.artworkId))
    else emit('saved',Number(result.data.versionId))
    ElMessage.success(props.independent?'独立菲林草稿已保存':'修订草稿已保存')
  } catch(failure) { error.value=filmError(failure,'修订失败，输入已保留') }
  finally { saving.value=false }
}
defineExpose({busy})
</script>
