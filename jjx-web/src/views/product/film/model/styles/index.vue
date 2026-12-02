<template>
  <div class="app-container film-styles">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="样式编号 / 名称 / 色号" style="width: 240px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button type="success" :icon="Plus" @click="openCreate">新增样式</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="rows" v-loading="loading" border stripe size="small">
        <el-table-column prop="styleNo" label="样式编号" width="150" />
        <el-table-column prop="name" label="名称" min-width="140" show-overflow-tooltip />
        <el-table-column prop="colorNo" label="色号" width="110" />
        <el-table-column prop="inkNo" label="油墨" width="130" show-overflow-tooltip />
        <el-table-column prop="printSide" label="印法" width="90" />
        <el-table-column prop="finish" label="表面效果" width="120" show-overflow-tooltip />
        <el-table-column prop="mesh" label="目数" width="80" align="center" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="被引用" width="90" align="center">
          <template #default="{ row }">{{ row.filmRefCount ?? 0 }} 档案</template>
        </el-table-column>
        <el-table-column label="操作" width="100" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        style="margin-top: 12px; justify-content: flex-end"
        @current-change="load"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="form.styleId ? '编辑样式' : '新增样式'" width="560px" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="名称" required><el-input v-model="form.name" maxlength="200" /></el-form-item>
        <el-form-item label="色号"><el-input v-model="form.colorNo" maxlength="100" /></el-form-item>
        <el-form-item label="油墨"><el-input v-model="form.inkNo" maxlength="200" /></el-form-item>
        <el-form-item label="印法">
          <el-select v-model="form.printSide" clearable placeholder="正印/反印" style="width: 100%">
            <el-option label="正印" value="正印" />
            <el-option label="反印" value="反印" />
          </el-select>
        </el-form-item>
        <el-form-item label="表面效果"><el-input v-model="form.finish" maxlength="100" /></el-form-item>
        <el-form-item label="目数"><el-input-number v-model="form.mesh" :min="1" :max="10000" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/** 印刷样式列表（dev-20261202-003）：样式是独立对象，可被多张档案复用。 */
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { filmModelApi } from '@/api/product/film'
import { FilmRecordStatusEnum } from '@/enums/product/film'

defineOptions({ name: 'FilmStyles' })

const statusEnum = FilmRecordStatusEnum
const keyword = ref('')
const loading = ref(false)
const saving = ref(false)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)

const dialogVisible = ref(false)
const form = reactive({ styleId: 0, name: '', colorNo: '', inkNo: '', printSide: '', finish: '', mesh: undefined as number | undefined })

async function load() {
  loading.value = true
  try {
    const result: any = await filmModelApi.styles({ keyword: keyword.value.trim() || undefined, pageNum: pageNum.value, pageSize: pageSize.value })
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    rows.value = []
    ElMessage.error(error?.message || '样式加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  pageNum.value = 1
  load()
}

function openCreate() {
  Object.assign(form, { styleId: 0, name: '', colorNo: '', inkNo: '', printSide: '', finish: '', mesh: undefined })
  dialogVisible.value = true
}

function openEdit(row: any) {
  Object.assign(form, {
    styleId: Number(row.styleId),
    name: row.name || '',
    colorNo: row.colorNo || '',
    inkNo: row.inkNo || '',
    printSide: row.printSide || '',
    finish: row.finish || '',
    mesh: row.mesh ?? undefined,
  })
  dialogVisible.value = true
}

async function save() {
  if (saving.value) return
  if (!form.name.trim()) return ElMessage.warning('请填写样式名称')
  saving.value = true
  try {
    const payload = {
      name: form.name.trim(),
      colorNo: form.colorNo.trim() || undefined,
      inkNo: form.inkNo.trim() || undefined,
      printSide: form.printSide || undefined,
      finish: form.finish.trim() || undefined,
      mesh: form.mesh || undefined,
    }
    if (form.styleId) await filmModelApi.updateStyle(form.styleId, payload)
    else await filmModelApi.createStyle(payload)
    dialogVisible.value = false
    ElMessage.success('样式已保存')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '样式保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
</style>
