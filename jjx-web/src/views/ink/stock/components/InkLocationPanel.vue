<template>
  <el-alert
    title="位置复用油墨仓档案，每位容量为1个可用批次。换位请移库，移库保留原批次及色号结存。"
    type="info"
    :closable="false"
  />
  <div class="toolbar">
    <el-input
      v-model="keyword"
      placeholder="编码、区域、批次或色号"
      clearable
      @keyup.enter="load"
    />
    <el-checkbox v-model="onlyFree">只看启用空位</el-checkbox>
    <el-button @click="load">刷新</el-button>
    <el-button v-hasPermi="['ink:edit']" type="primary" @click="edit()">新增位置</el-button>
    <el-tag>启用空位 {{ freeCount }} / 位置 {{ rows.length }}</el-tag>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <el-table v-loading="loading" :data="displayRows" row-key="locationId">
    <el-table-column prop="code" label="编码" min-width="150" />
    <el-table-column prop="name" label="位置名称" min-width="130" />
    <el-table-column prop="area" label="区域" min-width="100" />
    <el-table-column prop="capacity" label="容量（批）" width="100" />
    <el-table-column label="状态" width="110"
      ><template #default="{ row }"
        ><el-tag v-bind="LocationStatusEnum.getTagProps(row.status)">{{
          LocationStatusEnum.getLabel(row.status)
        }}</el-tag
        ><span v-if="!row.enabled && row.status === LocationStatusEnum.NORMAL.value"
          >（上级停用/非末级）</span
        ></template
      ></el-table-column
    >
    <el-table-column label="当前占用" min-width="240"
      ><template #default="{ row }"
        ><span v-if="row.batchId"
          >{{ row.batchNo }} · {{ row.colorNo }} · 剩余 {{ row.remainingGrams }} g</span
        ><span v-else>{{ row.enabled ? '空位' : '无占用' }}</span></template
      ></el-table-column
    >
    <el-table-column label="操作" width="220"
      ><template #default="{ row }">
        <el-button v-hasPermi="['ink:edit']" link @click="edit(row)">编辑</el-button>
        <el-button
          v-hasPermi="['ink:edit']"
          link
          :disabled="busy || (!row.free && row.status === LocationStatusEnum.NORMAL.value)"
          @click="toggle(row)"
          >{{ row.status === LocationStatusEnum.NORMAL.value ? '停用' : '启用' }}</el-button
        >
        <el-button
          v-if="row.batchId"
          v-hasPermi="['ink:edit']"
          link
          type="primary"
          @click="openMove(row)"
          >移库</el-button
        >
        <el-button link @click="showHistory(row.code)">历史</el-button>
      </template></el-table-column
    >
  </el-table>
  <el-divider>旧文本位置归类</el-divider>
  <p>迁移会自动建立历史位置档案；如仍有未归类批次，可在此选定目标空位，原位置保留在移库历史。</p>
  <el-table :data="legacyRows" empty-text="没有未归类批次">
    <el-table-column prop="batchNo" label="批次" /><el-table-column
      prop="legacyText"
      label="旧位置"
    />
    <el-table-column label="操作"
      ><template #default="{ row }"
        ><el-button v-hasPermi="['ink:edit']" link @click="openLegacy(row)"
          >归类到位置</el-button
        ></template
      ></el-table-column
    >
  </el-table>
  <AppDialog
    v-model="editing"
    :title="editingCode ? '编辑位置' : '新增位置'"
    width="500px"
    :close-on-click-modal="false"
  >
    <el-form label-width="90px">
      <el-form-item label="编码" required
        ><el-input v-model="form.code" :disabled="!!editingCode" maxlength="50"
      /></el-form-item>
      <el-form-item label="位置名称" required
        ><el-input v-model="form.name" maxlength="100"
      /></el-form-item>
      <el-form-item label="区域" required
        ><el-input v-model="form.area" maxlength="100"
      /></el-form-item>
      <el-form-item label="容量">1 个可用批次</el-form-item>
    </el-form>
    <template #footer
      ><el-button :disabled="busy" @click="editing = false">取消</el-button
      ><el-button type="primary" :loading="busy" @click="save">保存</el-button></template
    >
  </AppDialog>
  <AppDialog
    v-model="moving"
    title="移库 / 旧位置归类"
    width="520px"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-form label-width="90px">
      <el-form-item label="批次">{{ movingBatch?.batchNo }}</el-form-item>
      <el-form-item label="原位置">{{ movingBatch?.fromCode }}</el-form-item>
      <el-form-item label="目标空位" required
        ><InkLocationPicker v-if="moving" v-model="moveForm.toCode"
      /></el-form-item>
      <el-form-item label="原因" required
        ><el-input v-model="moveForm.reason" type="textarea" maxlength="300"
      /></el-form-item>
    </el-form>
    <template #footer
      ><el-button :disabled="busy" @click="moving = false">取消</el-button
      ><el-button type="primary" :loading="busy" @click="move">确认移库</el-button></template
    >
  </AppDialog>
  <AppDialog v-model="historyVisible" :title="`位置历史 · ${historyCode}`" width="900px">
    <el-table v-loading="historyLoading" :data="historyRows">
      <el-table-column prop="moveTime" label="时间" min-width="160" /><el-table-column
        prop="batchId"
        label="批次ID"
        width="90"
      />
      <el-table-column prop="operator" label="操作人" /><el-table-column
        prop="fromCode"
        label="从"
        min-width="120"
      />
      <el-table-column prop="toCode" label="到" min-width="120" /><el-table-column
        prop="reason"
        label="原因"
        min-width="150"
      />
    </el-table>
    <p>显示最近200条记录。</p>
  </AppDialog>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import { LocationStatusEnum } from '@/enums/inventory/LocationEnum'
import {
  inkLocationApi,
  type InkLocation,
  type InkLocationMove,
  type LegacyInkLocation,
} from '@/api/engineering/inkLocation'
import InkLocationPicker from './InkLocationPicker.vue'
const keyword = ref(''),
  onlyFree = ref(false),
  freeCount = ref(0)
const rows = ref<InkLocation[]>([]),
  legacyRows = ref<LegacyInkLocation[]>([])
const loading = ref(false),
  busy = ref(false),
  error = ref(''),
  editing = ref(false),
  editingCode = ref('')
const form = reactive({ code: '', name: '', area: '' })
const displayRows = computed(() =>
  rows.value.filter((row) => !onlyFree.value || (row.enabled && row.free))
)
const moving = ref(false),
  movingBatch = ref<{ batchId: number; batchNo?: string; fromCode: string; revision: number }>()
const moveForm = reactive({ toCode: '', reason: '' })
const historyVisible = ref(false),
  historyLoading = ref(false),
  historyCode = ref(''),
  historyRows = ref<InkLocationMove[]>([])
let generation = 0,
  historyGeneration = 0
async function load() {
  const current = ++generation
  loading.value = true
  error.value = ''
  try {
    const [result, legacy] = await Promise.all([
      inkLocationApi.list({ keyword: keyword.value.trim() || undefined }),
      inkLocationApi.legacy(),
    ])
    if (current === generation) {
      rows.value = result.data?.records || []
      freeCount.value = result.data?.freeCount || 0
      legacyRows.value = legacy.data || []
    }
  } catch (e: any) {
    if (current === generation) error.value = e?.message || '位置加载失败'
  } finally {
    if (current === generation) loading.value = false
  }
}
function edit(row?: InkLocation) {
  if (busy.value) return
  editingCode.value = row?.code || ''
  Object.assign(form, { code: row?.code || '', name: row?.name || '', area: row?.area || '' })
  editing.value = true
}
async function save() {
  if (busy.value) return
  if (!form.code.trim() || !form.name.trim() || !form.area.trim())
    return ElMessage.warning('请填写编码、位置名称和区域')
  busy.value = true
  try {
    const input = { code: form.code.trim(), name: form.name.trim(), area: form.area.trim() }
    if (editingCode.value) await inkLocationApi.update(editingCode.value, input)
    else await inkLocationApi.create(input)
    editing.value = false
    ElMessage.success('位置已保存')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '位置保存失败')
  } finally {
    busy.value = false
  }
}
async function toggle(row: InkLocation) {
  if (busy.value) return
  busy.value = true
  try {
    const enabled = row.status !== LocationStatusEnum.NORMAL.value
    await ElMessageBox.confirm(`确定${enabled ? '启用' : '停用'}位置 ${row.code}？`, '位置档案')
    await inkLocationApi.status(row.code, enabled)
    await load()
  } catch (e: any) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e?.message || '位置状态修改失败')
  } finally {
    busy.value = false
  }
}
function openMove(row: InkLocation) {
  if (!row.batchId || row.revision == null || busy.value) return
  movingBatch.value = {
    batchId: row.batchId,
    batchNo: row.batchNo,
    fromCode: row.code,
    revision: row.revision,
  }
  Object.assign(moveForm, { toCode: '', reason: '' })
  moving.value = true
}
function openLegacy(row: LegacyInkLocation) {
  if (busy.value) return
  movingBatch.value = {
    batchId: row.batchId,
    batchNo: row.batchNo,
    fromCode: row.legacyText,
    revision: row.revision,
  }
  Object.assign(moveForm, { toCode: '', reason: '旧文本位置归类' })
  moving.value = true
}
async function move() {
  if (busy.value || !movingBatch.value) return
  if (!moveForm.toCode || !moveForm.reason.trim())
    return ElMessage.warning('请选择目标空位并填写原因')
  busy.value = true
  try {
    await inkLocationApi.move(movingBatch.value.batchId, {
      toCode: moveForm.toCode,
      expectedRevision: movingBatch.value.revision,
      reason: moveForm.reason.trim(),
    })
    moving.value = false
    ElMessage.success('移库完成，批次及结存保留')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '移库失败，请刷新后重试')
  } finally {
    busy.value = false
  }
}
async function showHistory(code: string) {
  const current = ++historyGeneration
  historyCode.value = code
  historyRows.value = []
  historyVisible.value = true
  historyLoading.value = true
  try {
    const result = await inkLocationApi.history(code)
    if (current === historyGeneration) historyRows.value = result.data || []
  } catch (e: any) {
    if (current === historyGeneration) ElMessage.error(e?.message || '历史加载失败')
  } finally {
    if (current === historyGeneration) historyLoading.value = false
  }
}
onMounted(load)
onBeforeUnmount(() => {
  generation++
  historyGeneration++
})
</script>
<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  align-items: center;
  margin: 16px 0;
}
.toolbar .el-input {
  width: min(320px, 100%);
}
</style>
