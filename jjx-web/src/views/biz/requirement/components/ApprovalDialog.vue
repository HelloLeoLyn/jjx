<template>
  <el-dialog v-model="dialogVisible" title="审核需求" width="620px" append-to-body>
    <div v-if="req" class="req-head">
      <el-tag size="small" type="info">{{ req.requirementNo }}</el-tag>
      <span class="req-title">{{ req.title }}</span>
      <div v-if="req.requirementStatus === RequirementStatusEnum.REVIEWING.value" class="req-tip">
        审核通过后进入执行；驳回则退回申请人修改后重提。
      </div>
    </div>

    <template v-if="req && req.requirementStatus === RequirementStatusEnum.REVIEWING.value">
      <el-input
        v-model="comment"
        type="textarea"
        :rows="3"
        maxlength="200"
        show-word-limit
        placeholder="审核意见（驳回时必填）"
      />
      <div class="sign-btns">
        <el-button type="success" :loading="signing" @click="sign(true)">同意</el-button>
        <el-button type="danger" :loading="signing" @click="sign(false)">驳回</el-button>
      </div>
    </template>

    <el-descriptions v-else-if="req" :column="2" border size="small">
      <el-descriptions-item label="状态">
        {{ req.requirementStatus === RequirementStatusEnum.APPROVED.value ? '已通过' : '已驳回' }}
      </el-descriptions-item>
      <el-descriptions-item label="审核人">{{ req.reviewerName || '-' }}</el-descriptions-item>
      <el-descriptions-item label="审核意见" :span="2">{{ req.reviewRemark || '-' }}</el-descriptions-item>
    </el-descriptions>

    <template #footer>
      <el-button @click="dialogVisible = false">关 闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { signApproval } from '@/api/biz/requirement'
import { RequirementStatusEnum } from '@/enums/biz/RequirementEnum'

const props = defineProps<{ visible: boolean; requirement: any }>()
const emit = defineEmits<{ (e: 'update:visible', v: boolean): void; (e: 'signed'): void }>()

const dialogVisible = ref(false)
const req = ref<any>(null)
const comment = ref('')
const signing = ref(false)

watch(
  () => props.visible,
  (v) => {
    dialogVisible.value = v
    if (v && props.requirement) {
      req.value = props.requirement
      comment.value = ''
    }
  }
)
watch(dialogVisible, (v) => emit('update:visible', v))

async function sign(approved: boolean) {
  if (!req.value) return
  if (!approved && !comment.value.trim()) {
    ElMessage.warning('驳回请填写审核意见')
    return
  }
  signing.value = true
  try {
    const res: any = await signApproval(req.value.requirementId, approved, comment.value.trim() || '')
    if (res?.code === 200) {
      ElMessage.success(approved ? '已通过' : '已驳回（退回申请人）')
      emit('signed')
      dialogVisible.value = false
    }
  } catch (e: any) {
    ElMessage.error(e?.message || '审核失败')
  } finally {
    signing.value = false
  }
}
</script>

<style scoped>
.req-head {
  margin-bottom: 12px;
  line-height: 1.6;
}
.req-title {
  margin-left: 8px;
  font-weight: 600;
}
.req-tip {
  color: #909399;
  font-size: 12px;
  margin-top: 4px;
}
.sign-btns {
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
