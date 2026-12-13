<template>
  <div class="color-page">
    <el-tabs v-model="tab">
      <el-tab-pane label="色号档案" name="archive">
        <el-alert
          title="调墨仅可选择启用的档案色号。屏幕色值仅供参考，以实物签样为准。"
          type="info"
          :closable="false"
        />
        <div class="color-toolbar">
          <el-input
            v-model="keyword"
            placeholder="搜索色号、名称、分组或 HEX"
            clearable
            @keyup.enter="search"
          />
          <el-checkbox v-model="includeDisabled" @change="search">包含停用</el-checkbox>
          <el-button @click="search">查询</el-button>
          <el-button v-hasPermi="['ink:edit']" type="primary" @click="edit()">新增色号</el-button>
        </div>
        <el-alert v-if="error" :title="error" type="error" :closable="false" />
        <el-table v-loading="loading" :data="rows" row-key="id">
          <el-table-column prop="code" label="色号" min-width="180" />
          <el-table-column prop="label" label="名称" min-width="160" />
          <el-table-column prop="group" label="分组" min-width="120" />
          <el-table-column label="屏幕色值" width="170"
            ><template #default="{ row }">
              <span v-if="row.hex" class="archive-swatch" :style="{ backgroundColor: row.hex }" />{{
                row.hex || '未设置'
              }}
            </template></el-table-column
          >
          <el-table-column label="状态" width="90"
            ><template #default="{ row }">
              <el-tag :type="row.active ? 'success' : 'info'">{{
                row.active ? '启用' : '停用'
              }}</el-tag>
            </template></el-table-column
          >
          <el-table-column label="操作" width="160"
            ><template #default="{ row }">
              <el-button v-hasPermi="['ink:edit']" link type="primary" @click="edit(row)"
                >编辑</el-button
              >
              <el-button
                v-hasPermi="['ink:edit']"
                link
                :disabled="busyId === row.id"
                @click="toggle(row)"
                >{{ row.active ? '停用' : '启用' }}</el-button
              >
            </template></el-table-column
          >
        </el-table>
        <el-pagination
          v-model:current-page="page"
          :page-size="20"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </el-tab-pane>
      <el-tab-pane label="参考查色" name="reference" lazy>
        <ColorReferencePanel :active="tab === 'reference'" allow-archive @archive="addReference" />
      </el-tab-pane>
    </el-tabs>
    <AppDialog
      v-model="visible"
      :title="editingId ? '编辑色号' : '新增色号'"
      width="520px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <el-form label-width="90px">
        <el-form-item label="色号" required
          ><el-input v-model="form.code" :disabled="!!editingId" maxlength="50"
        /></el-form-item>
        <el-form-item label="名称"><el-input v-model="form.label" maxlength="100" /></el-form-item>
        <el-form-item label="分组"><el-input v-model="form.group" maxlength="500" /></el-form-item>
        <el-form-item label="屏幕色值"
          ><el-input v-model="form.hex" placeholder="#RRGGBB（可空）" maxlength="7"
        /></el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </AppDialog>
  </div>
</template>
<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import ColorReferencePanel from '@/components/printing/ColorReferencePanel.vue'
import {
  colorArchiveApi,
  type ColorArchiveItem,
  type ColorArchiveInput,
} from '@/api/engineering/colorSample'
import type { ColorReference } from '@/utils/colorReference'
defineOptions({ name: 'InkColor' })
const tab = ref('archive'),
  keyword = ref(''),
  includeDisabled = ref(false)
const page = ref(1),
  total = ref(0),
  rows = ref<ColorArchiveItem[]>([])
const loading = ref(false),
  error = ref(''),
  visible = ref(false),
  saving = ref(false)
const editingId = ref<number>(),
  busyId = ref<number>()
const form = reactive<ColorArchiveInput>({ code: '', label: '', group: '', hex: '' })
let generation = 0
async function load() {
  const token = ++generation
  loading.value = true
  error.value = ''
  try {
    const result = await colorArchiveApi.list({
      keyword: keyword.value.trim() || undefined,
      active: includeDisabled.value ? undefined : true,
      pageNum: page.value,
      pageSize: 20,
    })
    if (token === generation) {
      rows.value = result.data?.records || []
      total.value = result.data?.total || 0
    }
  } catch (e: any) {
    if (token === generation) error.value = e?.message || '色号档案加载失败'
  } finally {
    if (token === generation) loading.value = false
  }
}
function search() {
  page.value = 1
  void load()
}
function edit(row?: ColorArchiveItem) {
  if (saving.value) return
  editingId.value = row?.id
  Object.assign(form, {
    code: row?.code || '',
    label: row?.label || '',
    group: row?.group || '',
    hex: row?.hex || '',
  })
  visible.value = true
}
async function addReference(color: ColorReference) {
  if (saving.value) return
  saving.value = true
  try {
    await colorArchiveApi.create({
      code: color.code.toUpperCase(),
      label: color.name || color.code,
      group: color.book,
      hex: color.hex,
    })
    ElMessage.success('已加入色号档案')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '加入档案失败')
  } finally {
    saving.value = false
  }
}
async function save() {
  if (saving.value) return
  if (!form.code.trim()) return ElMessage.warning('请填写色号')
  if (form.hex && !/^#[0-9a-f]{6}$/i.test(form.hex.trim()))
    return ElMessage.warning('屏幕色值须为 #RRGGBB')
  saving.value = true
  try {
    const input = {
      ...form,
      code: form.code.trim().toUpperCase(),
      hex: form.hex.trim().toUpperCase(),
    }
    if (editingId.value) await colorArchiveApi.update(editingId.value, input)
    else await colorArchiveApi.create(input)
    visible.value = false
    ElMessage.success('色号已保存')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}
async function toggle(row: ColorArchiveItem) {
  if (busyId.value) return
  busyId.value = row.id
  try {
    await ElMessageBox.confirm(`确定${row.active ? '停用' : '启用'}色号 ${row.code}？`, '色号档案')
    await colorArchiveApi.active(row.id, !row.active)
    await load()
  } catch (e: any) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e?.message || '状态更新失败')
  } finally {
    busyId.value = undefined
  }
}
onMounted(load)
onBeforeUnmount(() => {
  generation++
})
</script>
<style scoped>
.color-page {
  padding: 20px;
}
.color-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin: 16px 0;
  align-items: center;
}
.color-toolbar .el-input {
  width: min(320px, 100%);
}
.archive-swatch {
  display: inline-block;
  width: 18px;
  height: 18px;
  margin-right: 8px;
  border: 1px solid var(--el-border-color);
  vertical-align: middle;
}
.el-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
