<template>
  <el-dialog v-model="visible" title="登记客户回签" width="640px" append-to-body destroy-on-close>
    <el-alert
      v-if="!latestSentDocument"
      class="receipt-alert"
      type="warning"
      :closable="false"
      show-icon
      title="确认书尚未发送，发送确认书后才能登记客户回签"
    />
    <el-alert
      v-else
      class="receipt-alert"
      type="info"
      :closable="false"
      show-icon
      :title="`客户回签对应最新已发送确认书 V${latestSentDocument.versionNo}`"
    />
    <el-form label-width="110px">
      <el-form-item label="客户确认人" required>
        <el-input v-model="form.confirmedBy" maxlength="100" placeholder="客户确认人" />
      </el-form-item>
      <el-form-item label="确认方式" required>
        <ConfirmMethodSelect v-model="form.confirmMethod" />
      </el-form-item>
      <el-form-item label="确认时间" required>
        <el-date-picker
          v-model="form.confirmedAt"
          type="datetime"
          value-format="YYYY-MM-DDTHH:mm:ss"
          placeholder="客户确认时间"
        />
      </el-form-item>
      <el-form-item label="回签件" required>
        <AttachmentUploader
          v-if="visible && orderId && latestSentDocument"
          :key="`receipt-${orderId}-${latestSentDocument.id}`"
          biz-type="sales_order_confirmation_document"
          :biz-id="latestSentDocument.id"
          :multiple="false"
          :accept="['.pdf', '.png', '.jpg', '.jpeg']"
          button-text="上传客户回签件"
          @success="onReceiptUploaded"
        />
        <div v-if="form.attachmentId" class="muted-line">已上传回签件 #{{ form.attachmentId }}</div>
        <div v-else-if="!latestSentDocument" class="muted-line">请先在订单列表行操作发送确认书</div>
      </el-form-item>
      <el-form-item label="确认来源（规范）">
        <div class="version-snapshot">
          <div v-for="line in confirmationImages" :key="line.itemId">
            {{ line.productCode }} {{ line.productName }}：{{ line.versionNo || '无版本' }}
            <template v-if="line.versionStatus">
              （{{ WorkSpecVersionStatus.getLabel(line.versionStatus) }}）
            </template>
          </div>
          <div v-if="!confirmationImages.length" class="muted-line">订单无产品明细</div>
        </div>
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="form.remark" type="textarea" :rows="3" maxlength="1000" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="submitting"
        :disabled="!form.attachmentId || !latestSentDocument"
        @click="submit"
      >
        登记客户确认
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import ConfirmMethodSelect from '@/components/ConfirmMethodSelect.vue'
import { customerReceiptApi, type OrderConfirmationImageLine } from '@/api/sales/customerReceipt'
import {
  confirmationDocumentApi,
  type ConfirmationDocumentVersion,
} from '@/api/sales/confirmationDocument'
import { WorkSpecVersionStatus } from '@/enums/product/workSpec'

const props = defineProps<{ modelValue: boolean; orderId: number }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void; (e: 'success'): void }>()

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
const submitting = ref(false)
const confirmationImages = ref<OrderConfirmationImageLine[]>([])
const documentVersions = ref<ConfirmationDocumentVersion[]>([])
const latestSentDocument = computed(() => {
  const sent = documentVersions.value.filter((item) => Boolean(item.sentTime))
  if (!sent.length) return null
  return sent.slice().sort((a, b) => b.versionNo - a.versionNo)[0]
})
const form = ref({
  confirmedBy: '',
  confirmMethod: '',
  confirmedAt: '',
  remark: '',
  attachmentId: null as number | null,
})

function resetForm() {
  form.value = { confirmedBy: '', confirmMethod: '', confirmedAt: '', remark: '', attachmentId: null }
}

function onReceiptUploaded(id: number | string) {
  form.value.attachmentId = Number(id)
}

async function loadVersions() {
  if (!props.orderId) {
    confirmationImages.value = []
    documentVersions.value = []
    return
  }
  const [imagesResult, versionsResult] = await Promise.all([
    customerReceiptApi.images(props.orderId).catch((error) => {
      console.warn('读取确认图版本失败', error)
      return { data: [] as OrderConfirmationImageLine[] }
    }),
    confirmationDocumentApi.versions(props.orderId).catch((error) => {
      console.warn('读取确认书发送版本失败', error)
      return { data: [] as ConfirmationDocumentVersion[] }
    }),
  ])
  confirmationImages.value = imagesResult?.data ?? []
  documentVersions.value = Array.isArray(versionsResult?.data) ? versionsResult.data : []
}

async function submit() {
  if (submitting.value) return
  if (!latestSentDocument.value) {
    ElMessage.warning('确认书尚未发送，请先发送确认书后再登记客户回签')
    return
  }
  if (!form.value.attachmentId) {
    ElMessage.warning('请先上传客户回签件')
    return
  }
  if (!form.value.confirmedBy.trim() || !form.value.confirmMethod.trim() || !form.value.confirmedAt) {
    ElMessage.warning('请填写客户确认人、确认方式和确认时间')
    return
  }
  submitting.value = true
  try {
    await customerReceiptApi.confirm(props.orderId, {
      documentId: latestSentDocument.value.id,
      confirmMethod: form.value.confirmMethod.trim(),
      confirmedBy: form.value.confirmedBy.trim(),
      confirmedAt: form.value.confirmedAt,
      remark: form.value.remark.trim(),
      attachmentId: form.value.attachmentId,
    })
    ElMessage.success('客户回签已登记，订单已确认')
    visible.value = false
    emit('success')
  } catch (error) {
    console.error('登记客户回签失败', error)
    ElMessage.error('登记客户回签失败')
  } finally {
    submitting.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      resetForm()
      loadVersions()
    }
  },
  { immediate: true },
)

defineExpose({ form, confirmationImages, documentVersions, latestSentDocument, submitting, submit })
</script>

<style scoped>
.receipt-alert {
  margin-bottom: 12px;
}
.muted-line {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
.version-snapshot {
  color: #606266;
  font-size: 13px;
  line-height: 1.8;
}
</style>
