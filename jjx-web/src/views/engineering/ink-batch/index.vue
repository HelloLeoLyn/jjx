<template>
  <div class="app-container">
    <el-alert title="一次调配一个罐号；剩余量人工维护，剩余为0记为用完，生产不自动扣量。溶剂说明不计入配方总重，需计量时录入原料行。" type="info" :closable="false" />
    <el-form inline @submit.prevent="load(1)">
      <el-form-item label="罐号/色号"><el-input v-model="keyword" clearable /></el-form-item>
      <el-button :loading="loading" @click="load(1)">查询</el-button>
      <el-button v-if="canEdit" type="primary" @click="open()">新建调配</el-button>
    </el-form>
    <el-alert v-if="error" type="error" :title="error" :closable="false" />
    <el-table :data="rows" v-loading="loading" border>
      <el-table-column prop="tankNo" label="罐号" /><el-table-column prop="colorNo" label="色号" />
      <el-table-column prop="machineType" label="机种" /><el-table-column prop="worker" label="调墨员" />
      <el-table-column prop="mixedDate" label="调墨日期" /><el-table-column prop="remainingGrams" label="剩余(g)" />
      <el-table-column label="状态"><template #default="{ row }"><el-tag :type="InkBatchStatusEnum.getTagProps(row.status).type">{{ InkBatchStatusEnum.getLabel(row.status) }}</el-tag></template></el-table-column>
      <el-table-column label="操作" min-width="230"><template #default="{ row }">
        <el-button link @click="open(row, true)">详情/履历</el-button>
        <el-button v-if="canEdit && row.status !== InkBatchStatusEnum.VOID.value" link @click="open(row)">编辑</el-button>
        <el-button v-if="canEdit" link @click="copy(row)">复制配方</el-button>
      </template></el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :page-size="20" :total="total" layout="total, prev, pager, next" @current-change="load" />
    <el-dialog v-model="visible" :title="readOnly ? '调配详情与履历' : editingId ? '编辑调配' : '新建调配'" width="min(1000px, 96vw)" append-to-body :close-on-click-modal="false" @closed="detailGeneration++">
      <div v-loading="detailLoading">
        <el-alert v-if="formError" type="error" :title="formError" :closable="false" />
        <el-form label-width="100px" :disabled="readOnly || saving || detailLoading">
          <div class="fields">
            <el-form-item label="罐号" required><el-input v-model="form.tankNo" :disabled="!!editingId" maxlength="64" /></el-form-item>
            <el-form-item label="色号" required><el-input v-model="form.colorNo" maxlength="100" /></el-form-item>
            <el-form-item label="色样"><el-input v-model="form.colorSample" maxlength="500" placeholder="色样说明或颜色值" /><el-color-picker v-model="form.colorSample" /></el-form-item>
            <el-form-item label="机种"><el-input v-model="form.machineType" maxlength="100" /></el-form-item>
            <el-form-item label="调墨员" required><el-input v-model="form.worker" maxlength="100" /></el-form-item>
            <el-form-item label="调墨日期" required><el-date-picker v-model="form.mixedDate" type="date" value-format="YYYY-MM-DD" /></el-form-item>
            <el-form-item label="剩余(g)" required><el-input-number v-model="form.remainingGrams" :min="0" :precision="3" /></el-form-item>
            <el-form-item label="状态"><el-select v-model="form.status"><el-option v-for="item in InkBatchStatusEnum.items" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
          </div>
          <el-form-item label="溶剂说明"><el-input v-model="form.solvent" maxlength="300" /></el-form-item>
          <el-table :data="form.materials" border>
            <el-table-column label="原料" min-width="330"><template #default="{ row }">
              <MaterialSelector :model-value="row.materialId" :material-name="row.name" :disabled="readOnly || saving || detailLoading" @select="(material: any) => selectMaterial(row, material)" @clear="row.materialId = undefined" />
              <el-input v-if="!row.materialId" v-model="row.name" :disabled="readOnly || saving || detailLoading" placeholder="或手工填写原料名称" maxlength="200" />
              <small v-else>{{ row.name }}</small>
            </template></el-table-column>
            <el-table-column label="重量(g)" width="190"><template #default="{ row }"><el-input-number v-model="row.weight" :disabled="readOnly || saving || detailLoading" :min="0.001" :precision="3" @change="row.percentage = undefined" /></template></el-table-column>
            <el-table-column label="百分比"><template #default="{ row }">{{ row.percentage === undefined ? '保存后计算' : row.percentage + '%' }}</template></el-table-column>
            <el-table-column v-if="!readOnly" label="操作" width="80"><template #default="{ $index }"><el-button link :disabled="saving || detailLoading || form.materials.length <= 1" @click="form.materials.splice($index, 1)">删除</el-button></template></el-table-column>
          </el-table>
          <el-button v-if="!readOnly" :disabled="form.materials.length >= 100" @click="form.materials.push({ name: '', weight: 1 })">添加原料</el-button>
          <el-form-item v-if="editingId" label="修改原因" required><el-input v-model="form.reason" maxlength="300" /></el-form-item>
        </el-form>
        <el-collapse v-if="history.length"><el-collapse-item title="修改履历（包含当时配方与剩余量）">
          <div v-for="(entry, index) in history" :key="index"><strong>{{ entry.at }} · {{ entry.by }} · {{ entry.reason }}</strong><pre>{{ JSON.stringify(entry, null, 2) }}</pre></div>
        </el-collapse-item></el-collapse>
      </div>
      <template #footer><el-button :disabled="saving" @click="visible = false">关闭</el-button><el-button v-if="!readOnly" type="primary" :disabled="detailLoading || !!formError" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>
<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import MaterialSelector from '@/components/Selector/MaterialSelector.vue'
import { inkBatchApi, type InkBatch, type InkBatchSave, type InkMaterial } from '@/api/engineering/inkBatch'
import { InkBatchStatusEnum } from '@/enums/product/inkBatch'
import { useUserStore } from '@/store/modules/user'
import { useRoute } from 'vue-router'
const user = useUserStore(), canEdit = computed(() => user.hasPermission('engineering:film:edit'))
const empty = (): InkBatchSave => ({ tankNo: '', colorNo: '', colorSample: '', machineType: '', solvent: '', worker: '', mixedDate: '', remainingGrams: 0, status: InkBatchStatusEnum.AVAILABLE.value, materials: [{ name: '', weight: 1 }] })
const form = ref(empty()), rows = ref<InkBatch[]>([]), history = ref<NonNullable<InkBatch['history']>>([])
const route = useRoute()
const keyword = ref(String(route.query.colorNo || '')), page = ref(1), total = ref(0), loading = ref(false), error = ref('')
const visible = ref(false), editingId = ref<number>(), readOnly = ref(false), saving = ref(false), detailLoading = ref(false), formError = ref('')
let generation = 0, detailGeneration = 0
async function load(value = 1) {
  const current = ++generation; page.value = value; loading.value = true; error.value = ''
  try { const response = await inkBatchApi.list({ keyword: keyword.value, pageNum: value, pageSize: 20 }); if (current === generation) { if (!response.data) throw new Error('查询未返回调配清单'); rows.value = response.data.records; total.value = response.data.total } }
  catch (cause) { if (current === generation) error.value = cause instanceof Error ? cause.message : '加载失败，请重试' }
  finally { if (current === generation) loading.value = false }
}
async function open(row?: InkBatch, view = false, copying = false) {
  const current = ++detailGeneration; form.value = empty(); history.value = []; formError.value = ''; detailLoading.value = false
  editingId.value = copying ? undefined : row?.batchId; readOnly.value = view; visible.value = true
  if (!row) return
  detailLoading.value = true
  try {
    const response = await inkBatchApi.detail(row.batchId)
    if (current !== detailGeneration || !visible.value) return
    if (!response.data) throw new Error('调配记录不存在')
    const { batchId, revision, history: audit, ...content } = response.data
    form.value = { ...content, expectedRevision: revision, reason: '' }; history.value = audit || []
    if (copying) { form.value.tankNo = ''; form.value.mixedDate = ''; form.value.worker = ''; form.value.expectedRevision = undefined; form.value.status = InkBatchStatusEnum.AVAILABLE.value; form.value.remainingGrams = 0; history.value = [] }
  } catch (cause) { if (current === detailGeneration) formError.value = cause instanceof Error ? cause.message : '读取失败，请关闭后重试' }
  finally { if (current === detailGeneration) detailLoading.value = false }
}
function copy(row: InkBatch) { void open(row, false, true) }
function selectMaterial(row: InkMaterial, material: { materialId: number; materialName: string }) { row.materialId = material.materialId; row.name = material.materialName }
async function save() {
  if (saving.value || detailLoading.value) return
  if (!form.value.tankNo.trim() || !form.value.colorNo.trim() || !form.value.worker.trim() || !form.value.mixedDate) { ElMessage.warning('请填写罐号、色号、调墨员和日期'); return }
  saving.value = true
  try { if (editingId.value) await inkBatchApi.update(editingId.value, form.value); else await inkBatchApi.create(form.value); ElMessage.success('调配记录已保存'); visible.value = false; await load(page.value) }
  catch (cause) { ElMessage.error(cause instanceof Error ? cause.message : '保存失败') }
  finally { saving.value = false }
}
onMounted(() => load())
onBeforeUnmount(() => { generation++; detailGeneration++ })
</script>
<style scoped>
.fields { display: grid; grid-template-columns: repeat(auto-fit, minmax(280px, 1fr)); }
.el-form { margin-top: 16px; } pre { white-space: pre-wrap; overflow-wrap: anywhere; } small { color: var(--el-text-color-secondary); }
</style>
