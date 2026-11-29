<template>
  <el-dialog :model-value="true" title="基于此版修订" width="min(1000px, 96vw)" :show-close="!busy" :close-on-click-modal="false" :close-on-press-escape="!busy" @close="emit('cancel')">
    <p>来源：{{ artwork.artworkNo }} / {{ source.versionNo }}。保存为新草稿，原版本及当前生效版本保持不变。</p>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-form label-width="100px" :disabled="saving || loading" @submit.prevent="save">
      <el-form-item label="图纸选择" required>
        <el-radio-group v-model="drawingMode" :disabled="busy">
          <el-radio value="REUSE" :disabled="!source.drawingFileId">沿用来源图纸</el-radio>
          <el-radio value="REPLACE">不沿用，可上传新图纸</el-radio>
        </el-radio-group>
      </el-form-item>
      <p v-if="drawingMode === 'REUSE'">沿用图纸：{{ source.drawingFileName || `图纸 #${source.drawingFileId}` }}</p>
      <FilmVersionFields ref="fields" :draft="draft" v-model:styles="styles" :draft-id="`film-derive-${requestId}`" :drawing-file-name="drawingMode === 'REUSE' ? source.drawingFileName : undefined" :locked="saving || loading" @uploaded="uploaded" @remove="removeDrawing" />
      <el-form-item label="修订原因" required><el-input v-model="reason" aria-label="修订原因" type="textarea" maxlength="500" /></el-form-item>
    </el-form>
    <template #footer><el-button :disabled="busy" @click="emit('cancel')">取消</el-button><el-button type="primary" :loading="saving" :disabled="busy && !saving" @click="save">保存修订草稿</el-button></template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { printingArtworkApi as api } from '@/api/product/film'
import type { ArtworkDerivationCommand, ArtworkVersion, ArtworkView } from '@/types/engineering/printingArtwork'
import { readStyles, type FilmStyle } from '@/components/printing/printStyles'
import { filmError, newFilmRequestId } from '../composables/useFilmManagement'
import FilmVersionFields from './FilmVersionFields.vue'

const props=defineProps<{ artwork: ArtworkView; source: ArtworkVersion }>()
const emit=defineEmits<{ saved: [versionId: number]; cancel: [] }>()
const requestId=newFilmRequestId(), fields=ref<InstanceType<typeof FilmVersionFields>>()
const reason=ref(''), drawingMode=ref<''|'REUSE'|'REPLACE'>(''), error=ref(''), loading=ref(true), saving=ref(false)
const draft=reactive({versionNo:'',technicalSpec:props.source.technicalSpec || '',drawingFileId:undefined as number|undefined})
const styles=ref<FilmStyle[]>([])
let malformed=false
try { styles.value=readStyles(props.source.stylesJson).map(({ styleNo: _old, ...style })=>({...style})) }
catch { malformed=true;error.value='来源样式资料格式异常，请重新加载来源版本' }
const busy=computed(()=>saving.value || loading.value || !!fields.value?.uploading)
onMounted(async()=>{
  try { draft.versionNo=(await api.nextVersion(props.artwork.artworkId)).data.versionNo }
  catch(failure) { error.value=filmError(failure,'版本号建议读取失败，可手工填写版本号') }
  finally { loading.value=false }
})
function uploaded(payload:{attachmentId:number}) { drawingMode.value='REPLACE';draft.drawingFileId=payload.attachmentId }
function removeDrawing() { drawingMode.value='REPLACE';draft.drawingFileId=undefined;fields.value?.clearPending() }
async function save() {
  if(busy.value || malformed) return
  if(!drawingMode.value) return ElMessage.warning('请选择沿用或替换图纸')
  if(!reason.value.trim()) return ElMessage.warning('请填写修订原因')
  if(!draft.versionNo.trim()) return ElMessage.warning('请填写版本号')
  const pending=fields.value?.getPendingEntries() || []
  if(pending.length>1) return ElMessage.warning('一个版本只保存一份图纸')
  if(drawingMode.value==='REPLACE' && pending.length && !pending[0].documentType) return ElMessage.warning('请选择图纸资料类型（二级）')
  if(drawingMode.value==='REUSE' && pending.length) return ElMessage.warning('已上传新图纸，请选择不沿用来源图纸')
  const command:ArtworkDerivationCommand={sourceRevision:props.source.revision || 0,drawingMode:drawingMode.value,draft:{
    requestId,expectedRevision:props.artwork.revision || 0,versionNo:draft.versionNo.trim(),reason:reason.value.trim(),
    technicalSpec:draft.technicalSpec,stylesJson:JSON.stringify(styles.value),
    drawingFileId:drawingMode.value==='REUSE'?props.source.drawingFileId || undefined:pending[0]?.attachmentId,
    drawingDocumentType:drawingMode.value==='REPLACE'?pending[0]?.documentType || undefined:undefined,
  }}
  saving.value=true;error.value=''
  try {
    const result=await api.revise(props.source.versionId,command)
    fields.value?.clearPending();emit('saved',Number(result.data.versionId));ElMessage.success('修订草稿已保存')
  } catch(failure) { error.value=filmError(failure,'修订失败，输入已保留') }
  finally { saving.value=false }
}
defineExpose({busy})
</script>
