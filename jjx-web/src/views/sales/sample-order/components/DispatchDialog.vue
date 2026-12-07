<template>
  <el-dialog
    v-model="visible"
    title="派单给工程"
    width="520px"
    append-to-body
    :close-on-click-modal="false"
  >
    <el-form label-width="96px">
      <el-form-item label="样品需求单">{{ order?.orderNo || '—' }}</el-form-item>
      <el-form-item label="当前派单">
        <span v-if="order?.dispatchToName">
          {{ order.dispatchToName }}
          <span class="muted">（{{ order.dispatchBy || '—' }} 派于 {{ order.dispatchTime || '—' }}）</span>
        </span>
        <span v-else class="muted">尚未派单</span>
      </el-form-item>
      <el-form-item label="派给">
        <el-select
          v-model="toUserId"
          filterable
          remote
          clearable
          :remote-method="searchUsers"
          :loading="loading"
          placeholder="输入姓名搜索工程人员"
          style="width: 100%"
        >
          <el-option v-for="user in users" :key="user.userId" :label="labelOf(user)" :value="user.userId" />
        </el-select>
      </el-form-item>
    </el-form>
    <p class="hint">
      派单只登记被派人，不改变样品单状态；被派人才能点「发起变更需求」，改派会覆盖上一任。
    </p>
    <template #footer>
      <el-button v-if="order?.dispatchToId" :loading="saving" @click="handleCancel">撤回派单</el-button>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">确定派单</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { userApi } from '@/api/system/user'
import { sampleOrderApi } from '@/api/sales/sampleOrder'

const props = defineProps<{ modelValue: boolean; order: Record<string, any> | null }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; saved: [] }>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const loading = ref(false)
const saving = ref(false)
const users = ref<Record<string, any>[]>([])
const toUserId = ref<number | null>(null)

function labelOf(user: Record<string, any>): string {
  const name = user.nickName || user.userName || `#${user.userId}`
  return user.userName && user.nickName ? `${name}（${user.userName}）` : name
}

async function searchUsers(keyword: string) {
  loading.value = true
  try {
    const result: any = await userApi.list({ userName: keyword || undefined, pageNum: 1, pageSize: 20 } as never)
    users.value = result?.data?.records || []
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!props.order?.orderId) return
  if (!toUserId.value) {
    ElMessage.warning('请选择被派单的工程人员')
    return
  }
  const picked = users.value.find((user) => Number(user.userId) === Number(toUserId.value))
  if (!picked) {
    ElMessage.warning('请重新选择被派单人员')
    return
  }
  saving.value = true
  try {
    await sampleOrderApi.dispatchEngineering(
      Number(props.order.orderId),
      Number(picked.userId),
      String(picked.nickName || picked.userName || '')
    )
    ElMessage.success('已派单')
    emit('saved')
    visible.value = false
  } catch (error: any) {
    ElMessage.error(error?.message || '派单失败')
  } finally {
    saving.value = false
  }
}

async function handleCancel() {
  if (!props.order?.orderId) return
  await ElMessageBox.confirm('撤回后该样品单没有被派人，未派单时不能发起变更需求。确认撤回？', '撤回派单', {
    type: 'warning',
  })
  saving.value = true
  try {
    await sampleOrderApi.cancelDispatch(Number(props.order.orderId))
    ElMessage.success('已撤回派单')
    emit('saved')
    visible.value = false
  } catch (error: any) {
    ElMessage.error(error?.message || '撤回失败')
  } finally {
    saving.value = false
  }
}

defineExpose({ searchUsers })
</script>

<style scoped>
.muted {
  color: #909399;
  font-size: 12px;
}
.hint {
  margin: 0;
  color: #909399;
  font-size: 12px;
  line-height: 20px;
}
</style>
