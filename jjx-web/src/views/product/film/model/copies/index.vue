<template>
  <div class="app-container film-copies">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item v-if="filmId" label="所属档案">
          <el-tag closable @close="clearFilmFilter">{{ filmLabel }}</el-tag>
        </el-form-item>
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
        <el-table-column prop="copyNo" label="菲林片编号" width="150" />
        <el-table-column prop="filmNo" label="所属档案" width="150" />
        <el-table-column prop="filmName" label="档案名称" min-width="150" show-overflow-tooltip />
        <el-table-column prop="requestNo" label="出片申请号" width="160"><template #default="{ row }">{{ row.requestNo || (row.parentCopyId ? '拆片生成' : '-') }}</template></el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="location" label="存放位置" min-width="140" show-overflow-tooltip />
        <el-table-column label="覆盖样式" width="100" align="center">
          <template #default="{ row }">{{ row.styleCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="操作" width="210"><template #default="{ row }">
          <el-button link type="primary" @click="openTimeline(Number(row.copyId))">完整履历</el-button>
          <el-button v-if="row.status === statusEnum.REQUESTED.value" v-hasPermi="['engineering:film:edit']" link type="warning" :disabled="acting !== null" @click="changeState(row, actions.CANCEL.value)">取消申请</el-button>
          <el-button v-if="[statusEnum.AVAILABLE.value, statusEnum.REMAINING.value].includes(row.status)" v-hasPermi="['engineering:film:edit']" link :disabled="acting !== null" @click="changeState(row, actions.ARCHIVE.value)">封存</el-button>
          <el-button v-if="[statusEnum.AVAILABLE.value, statusEnum.REMAINING.value, statusEnum.EXHAUSTED.value, statusEnum.ARCHIVED.value].includes(row.status)" v-hasPermi="['engineering:film:edit']" link type="danger" :disabled="acting !== null" @click="changeState(row, actions.DESTROY.value)">销毁</el-button>
        </template></el-table-column>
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
    <FilmCopyTimeline v-model="timelineVisible" :copy-id="timelineId" @navigate="openTimeline" />
  </div>
</template>

<script setup lang="ts">
/** 印刷实体底片列表（dev-20261202-003）：出片产物，按覆盖样式展示。 */
import { onActivated, onBeforeUnmount, onDeactivated, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { filmModelApi } from '@/api/product/film'
import { FilmCopyStatusEnum, FilmCopyActionEnum as actions } from '@/enums/product/film'
import FilmCopyTimeline from '@/components/printing/FilmCopyTimeline.vue'

defineOptions({ name: 'FilmCopies' })

const statusEnum = FilmCopyStatusEnum
const route = useRoute(), router = useRouter()
const filmId = ref<number | undefined>()
const filmLabel = ref('')
const keyword = ref('')
const status = ref('')
const loading = ref(false)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const acting = ref<number | null>(null), timelineVisible = ref(false), timelineId = ref<number | null>(null)
const operationIds = new Map<string, string>()
let loadGeneration = 0, inactive = false
function openTimeline(id: number) { timelineId.value = id; timelineVisible.value = true }
async function changeState(row: any, action: string) {
  if (acting.value !== null) return
  let reason = ''
  try { const answer = await ElMessageBox.prompt('请填写原因；这次变化会保留在菲林片履历中。', actions.getLabel(action), { inputType: 'textarea', inputValidator: (value: string) => !!value?.trim() && value.trim().length <= 300 || '原因必填且不超过300字' }); reason = answer.value.trim() } catch { return }
  const signature = JSON.stringify([row.copyId, row.revision, action, reason])
  if (!operationIds.has(signature)) operationIds.set(signature, globalThis.crypto?.randomUUID?.() || `copy-${Date.now()}-${Math.random().toString(16).slice(2)}`)
  acting.value = Number(row.copyId)
  try { await filmModelApi.copyAction(Number(row.copyId), { action, expectedRevision: Number(row.revision), reason, operationId: operationIds.get(signature)! }); ElMessage.success('菲林片状态已更新'); await load() }
  catch (cause) { ElMessage.error(cause instanceof Error ? cause.message : '操作失败，请刷新后重试') }
  finally { acting.value = null }
}

async function load() {
  const generation = ++loadGeneration
  loading.value = true
  try {
    const result: any = await filmModelApi.copies({ keyword: keyword.value.trim() || undefined, status: status.value || undefined, filmId: filmId.value, pageNum: pageNum.value, pageSize: pageSize.value })
    if (generation !== loadGeneration) return
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    if (generation !== loadGeneration) return
    rows.value = []
    ElMessage.error(error?.message || '菲林片加载失败')
  } finally {
    if (generation === loadGeneration) loading.value = false
  }
}

function reset() {
  keyword.value = ''
  status.value = ''
  pageNum.value = 1
  if (route.query.filmId != null) clearFilmFilter()
  else void load()
}

function clearFilmFilter() {
  const query = { ...route.query }
  delete query.filmId
  delete query.filmNo
  void router.replace({ path: route.path, query })
}

function applyRouteFilter() {
  if (inactive || route.path !== '/engineering/film-model-copies') return
  const id = Number(route.query.filmId)
  filmId.value = Number.isSafeInteger(id) && id > 0 ? id : undefined
  filmLabel.value = typeof route.query.filmNo === 'string' ? route.query.filmNo : `档案 ${id}`
  keyword.value = ''
  status.value = ''
  pageNum.value = 1
  void load()
}

watch(() => [route.path, route.query.filmId, route.query.filmNo], applyRouteFilter, { immediate: true })
onDeactivated(() => { inactive = true; loadGeneration++ })
onActivated(() => { if (inactive) { inactive = false; applyRouteFilter() } })
onBeforeUnmount(() => { loadGeneration++ })
</script>

<style scoped>
.search-card { margin-bottom: 16px; }
</style>
