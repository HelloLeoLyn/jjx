<template>
    <el-dialog v-model="inspectVisible" title="网版检验 / 放行" width="560px" append-to-body destroy-on-close :show-close="!inspecting" :close-on-click-modal="!inspecting" :close-on-press-escape="!inspecting">
      <el-form label-width="90px" :disabled="inspecting">
        <el-form-item label="网版">{{ inspectForm.plateNo }}（{{ plateStatusEnum.getLabel(inspectForm.status) }}）</el-form-item>
        <el-form-item label="检验结果">
          <el-radio-group v-model="inspectForm.passed">
            <el-radio :value="true">合格，放行</el-radio>
            <el-radio :value="false">不合格</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="检验记录" required>
          <el-input v-model="inspectForm.inspection" type="textarea" :rows="4" maxlength="500" placeholder="填写实际检验结果" />
        </el-form-item>
      </el-form>
      <p class="muted">制版人不能放行本人制版，放行须由另一位有检验放行权限的操作员完成。</p>
      <template #footer>
        <el-button :disabled="inspecting" @click="inspectVisible = false">取消</el-button>
        <el-button type="primary" :loading="inspecting" @click="submitInspect">确认检验结果</el-button>
      </template>
    </el-dialog>
</template>
<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { engineeringResourceApi } from '@/api/engineering/resource'
import { ScreenPlateStatusEnum as plateStatusEnum } from '@/enums/engineering/resource'
const emit = defineEmits<{ changed: [] }>()
const retiring = ref(false)
const inspectVisible = ref(false)
const inspecting = ref(false)
let inspectRequestId = ''
const inspectForm = reactive({ plateId: 0, plateNo: '', status: '', revision: 0, passed: true, inspection: '' })

function openInspect(row: any) {
  if (inspecting.value) return
  Object.assign(inspectForm, {
    plateId: Number(row.plateId),
    plateNo: row.plateNo,
    status: row.status,
    revision: Number(row.revision ?? 0),
    passed: true,
    inspection: '',
  })
  inspectRequestId = newOperationId()
  inspectVisible.value = true
}

async function submitInspect() {
  if (inspecting.value) return
  const inspection = inspectForm.inspection.trim()
  if (!inspection) {
    ElMessage.warning('请填写实际检验记录')
    return
  }
  inspecting.value = true
  try {
    const command = { requestId: inspectRequestId, expectedRevision: inspectForm.revision, inspection }
    if (inspectForm.passed) await engineeringResourceApi.releasePrintPlate(inspectForm.plateId, command)
    else await engineeringResourceApi.failPrintPlate(inspectForm.plateId, command)
    ElMessage.success(inspectForm.passed ? '网版已检验放行' : '已登记检验不合格')
    inspectVisible.value = false
    emit('changed')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '检验保存失败')
  } finally {
    inspecting.value = false
  }
}

function newOperationId(): string {
  return 'fp-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
}

async function changePlate(plate: any, action: 'wash' | 'scrap') {
  const label = action === 'wash' ? '洗版' : '报废网版'
  if (retiring.value) return
  retiring.value = true
  try { await retirePlate(plate, action, label) } finally { retiring.value = false }
}
async function retirePlate(plate: any, action: 'wash' | 'scrap', label: string) {
  let impact: any = null
  try {
    const result: any = await engineeringResourceApi.printPlateImpact(plate.plateId)
    impact = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '处置影响读取失败')
    return
  }
  if (impact?.plateRevision != null && Number(impact.plateRevision) !== Number(plate.revision)) {
    ElMessage.error('网版资料已变化，请刷新后重新预览')
    emit('changed')
    return
  }
  const orderNos = Array.from(new Set((impact?.gaps || []).map((gap: any) => gap.orderNo))).join('、')
  const summary = `计入合格备用版后，新增缺版工单 ${impact?.orderIds?.length || 0} 张${orderNos ? `（${orderNos}）` : ''}；${impact?.unverified?.length || 0} 道工序要求无法核对。`
  let reason = ''
  try {
    const { value } = await ElMessageBox.prompt(`${summary} 请填写${label}原因`, label, {
      inputPlaceholder: `${label}原因（必填）`,
      inputValidator: (value: string) => (value && value.trim() ? true : '原因不能为空'),
    })
    reason = value.trim()
  } catch {
    return
  }
  try {
    const request = engineeringResourceApi[action === 'wash' ? 'washPrintPlate' : 'scrapPrintPlate']
    await request(plate.plateId, {
      requestId: newOperationId(),
      expectedRevision: Number(plate.revision ?? 0),
      impactToken: impact?.impactToken,
      reason,
    })
    ElMessage.success(`${label}已办理，历史来源与放行时间保持不变`)
    emit('changed')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || `${label}失败，请重新预览`)
  }
}


defineExpose({ openInspect, changePlate })
</script>
