<template>
  <div class="app-container film-copies">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="片号 / 档案编号 / 名称" style="width: 240px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 130px">
            <el-option v-for="item in statusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="rows" v-loading="loading" border stripe size="small">
        <el-table-column prop="copyNo" label="实体片编号" width="150" />
        <el-table-column prop="filmNo" label="所属档案" width="150" />
        <el-table-column prop="filmName" label="档案名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="location" label="存放位置" min-width="140" show-overflow-tooltip />
        <el-table-column label="覆盖样式" width="100" align="center">
          <template #default="{ row }">{{ row.styleCount ?? 0 }}</template>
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
  </div>
</template>

<script setup lang="ts">
/** 印刷实体底片列表（dev-20261202-003）：出片产物，按覆盖样式展示。 */
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { filmModelApi } from '@/api/product/film'
import { FilmCopyStatusEnum } from '@/enums/product/film'

defineOptions({ name: 'FilmCopies' })

const statusEnum = FilmCopyStatusEnum
const keyword = ref('')
const status = ref('')
const loading = ref(false)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)

async function load() {
  loading.value = true
  try {
    const result: any = await filmModelApi.copies({ keyword: keyword.value.trim() || undefined, status: status.value || undefined, pageNum: pageNum.value, pageSize: pageSize.value })
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    rows.value = []
    ElMessage.error(error?.message || '实体片加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  status.value = ''
  pageNum.value = 1
  load()
}

onMounted(load)
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
</style>
