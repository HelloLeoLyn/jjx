<template>
  <el-dialog
    :model-value="modelValue"
    title="停用样式影响确认"
    width="min(980px, 96vw)"
    append-to-body
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
    @open="load"
  >
    <div v-loading="loading">
      <el-alert v-if="error" type="error" :title="error" :closable="false" />
      <template v-if="data">
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          :title="`停用后该样式不可再用于新业务；以下 ${totalCount} 项受影响，请逐项处置`"
        />
        <el-descriptions :column="3" border size="small" style="margin-top: 10px">
          <el-descriptions-item label="样式">{{ data.style?.styleNo }} {{ data.style?.name }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ data.style?.status }}</el-descriptions-item>
          <el-descriptions-item label="产品">{{ data.productId || '未关联' }}</el-descriptions-item>
        </el-descriptions>

        <div v-for="group in data.groups" :key="group.type" class="impact-group">
          <h4>
            {{ group.label }}（{{ group.items.length }}）
            <el-tag v-if="!group.writable" size="small" type="info">只读</el-tag>
          </h4>
          <el-table :data="group.items" size="small" border>
            <el-table-column label="编号" width="160">
              <template #default="{ row }">{{ row.routeLabel || row.filmNo || row.copyNo || row.plateNo || row.versionNo || row.itemId }}</template>
            </el-table-column>
            <el-table-column label="名称/说明" min-width="160">
              <template #default="{ row }">{{ row.name || row.processName || row.detail || '-' }}</template>
            </el-table-column>
            <el-table-column v-if="group.writable" label="处置" width="280">
              <template #default="{ row }">
                <el-select
                  :model-value="actionOf(row, group.type)"
                  style="width: 100%"
                  @update:model-value="(value: any) => setAction(row, group.type, value)"
                >
                  <el-option v-for="item in row.allowedActions || ['KEEP']" :key="item" :value="item"
                    :label="item === 'KEEP' ? '保持引用' : '换绑到其它样式'" />
                </el-select>
                <el-select
                  v-if="actionOf(row, group.type) === 'REBIND'"
                  :model-value="rebindOf(row, group.type)"
                  placeholder="选择目标样式"
                  @update:model-value="(value: any) => setRebind(row, group.type, value)"
                  style="width: 100%; margin-top: 6px"
                  filterable
                >
                  <el-option v-for="style in candidates" :key="style.styleId" :value="Number(style.styleId)"
                    :label="`${style.styleNo} ${style.name || ''}`" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column v-else label="处置" width="160"><template #default>只读保留</template></el-table-column>
          </el-table>
        </div>

        <el-form label-width="90px" style="margin-top: 12px">
          <el-form-item label="停用原因" required>
            <el-input v-model="reason" maxlength="300" type="textarea" :rows="2" placeholder="必填，例如：色号录错，改用新样式" />
          </el-form-item>
        </el-form>
      </template>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="!data || !!error" @click="submit">确认停用</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/** 样式停用影响确认（dev-20261202-017 阶段一）：五组影响，档案保持/换绑，其余只读。 */
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { filmModelApi } from '@/api/product/film'

defineOptions({ name: 'StyleDisableImpactDialog' })

const props = defineProps<{ modelValue: boolean; styleId: number | null }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void; (e: 'applied'): void }>()

const loading = ref(false)
const saving = ref(false)
const error = ref('')
const reason = ref('')
const data = ref<any>(null)
const candidates = ref<any[]>([])
const selection = reactive<Record<string, { action: string; rebindStyleId?: number }>>({})

function rowId(row: any, type: string) {
  return Number(type === 'ROUTING_ITEM' ? row.itemId : row.filmId)
}

function rowKey(row: any, type: string) {
  return `${type}:${rowId(row, type)}`
}

const totalCount = computed(() => {
  const summary = data.value?.summary || {}
  return Object.values(summary).reduce((sum: number, value: any) => sum + Number(value || 0), 0)
})

function actionOf(row: any, type: string) {
  return selection[rowKey(row, type)]?.action || row.recommended || 'KEEP'
}

function setAction(row: any, type: string, action: string) {
  const key = rowKey(row, type)
  selection[key] = { action, rebindStyleId: action === 'REBIND' ? selection[key]?.rebindStyleId : undefined }
}

function rebindOf(row: any, type: string) {
  return selection[rowKey(row, type)]?.rebindStyleId
}

function setRebind(row: any, type: string, value: number) {
  const key = rowKey(row, type)
  selection[key] = { action: 'REBIND', rebindStyleId: value }
}

function newRequestId() {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `style-disable-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

async function load() {
  if (!props.styleId) return
  loading.value = true
  error.value = ''
  data.value = null
  reason.value = ''
  candidates.value = []
  Object.keys(selection).forEach((key) => delete selection[Number(key)])
  try {
    const response: any = await filmModelApi.disableImpact(Number(props.styleId))
    data.value = response?.data || null
    if (!data.value) throw new Error('预览未返回影响数据')
    for (const group of data.value.groups || []) {
      if (!group.writable) continue
      for (const item of group.items || []) {
        selection[rowKey(item, group.type)] = { action: item.recommended || 'KEEP' }
      }
    }
    const styles: any = await filmModelApi.styles({ pageSize: 200 })
    const productId = data.value.productId
    candidates.value = (styles?.data?.records || []).filter(
      (item: any) =>
        item.status === 'ACTIVE' &&
        Number(item.styleId) !== Number(props.styleId) &&
        (!productId || Number(item.productId) === Number(productId)),
    )
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '影响预览失败，请重试'
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!data.value) return
  if (!reason.value.trim()) {
    ElMessage.warning('请填写停用原因')
    return
  }
  const items: { type: string; id: number; action: string; rebindStyleId?: number }[] = []
  for (const group of data.value.groups || []) {
    if (!group.writable) continue
    for (const item of group.items || []) {
      const action = actionOf(item, group.type)
      const rebindStyleId = rebindOf(item, group.type)
      if (action === 'REBIND' && !rebindStyleId) {
        ElMessage.warning(`${group.label} ${item.filmNo || item.processName || item.itemId} 尚未选择换绑目标样式`)
        return
      }
      items.push({ type: group.type, id: rowId(item, group.type), action, rebindStyleId })
    }
  }
  saving.value = true
  try {
    await filmModelApi.applyDisableImpact(Number(props.styleId), {
      requestId: newRequestId(),
      expectedRevision: Number(data.value.style?.revision),
      reason: reason.value.trim(),
      items,
    })
    ElMessage.success('样式已停用，档案处置已生效')
    emit('applied')
    emit('update:modelValue', false)
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : '停用失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.impact-group { margin-top: 14px; }
.impact-group h4 { margin: 0 0 6px; font-weight: 500; display: flex; align-items: center; gap: 8px; }
</style>
