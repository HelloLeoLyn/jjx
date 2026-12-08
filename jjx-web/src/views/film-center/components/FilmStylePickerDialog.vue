<template>
  <AppDialog class="film-input-dialog" v-model="visible" title="从色版库挑选" width="min(960px, 96vw)" append-to-body destroy-on-close>
    <p class="hint">复制主数据与图案到当前产品；可在表格中修改，不影响来源色版。已加入的色版不能重复挑选。</p>
    <el-form size="large" inline @submit.prevent>
      <el-form-item label="关键字">
        <el-input v-model="keyword" clearable placeholder="色版号 / 名称 / 色号 / 产品" style="width: 280px" />
      </el-form-item>
    </el-form>
    <el-table :data="library" row-key="id" border size="large" @selection-change="onSelection">
      <el-table-column type="selection" width="64" :selectable="canPick" />
      <el-table-column prop="styleNo" label="色版号" width="140" />
      <el-table-column prop="name" label="名称" min-width="140" />
      <el-table-column prop="colorNo" label="色号" width="100" />
      <el-table-column label="来源产品" min-width="140">
        <template #default="{ row }">{{ productById(row.productId)?.name || row.productId }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="large" :type="styleStateEnum.getTagProps(row.status).type">{{ styleStateEnum.getLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="已在表格" width="100">
        <template #default="{ row }">{{ selected.has(row.id) ? '已加入' : '—' }}</template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="!selection.length" @click="confirm">加入表格</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import './filmFormControls.css'
import { computed, ref, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import { FilmCenterStyleStateEnum as styleStateEnum } from '../enums'
import { productById, searchFilmStyleLibrary } from '../mock'
import type { FilmStyle } from '../mock'

const props = defineProps<{ modelValue: boolean; selectedIds: string[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; pick: [ids: string[]] }>()
const visible = computed({ get: () => props.modelValue, set: (value) => emit('update:modelValue', value) })
const keyword = ref('')
const selection = ref<FilmStyle[]>([])
const library = computed(() => searchFilmStyleLibrary(keyword.value))
const selected = computed(() => new Set(props.selectedIds))
function canPick(row: FilmStyle) {
  return row.status !== styleStateEnum.DISABLED.value && !selected.value.has(row.id)
}
function onSelection(rows: FilmStyle[]) { selection.value = rows.filter(canPick) }
function confirm() {
  emit('pick', selection.value.filter(canPick).map((row) => row.id))
  visible.value = false
}
watch(() => props.modelValue, (open) => {
  if (open) { keyword.value = ''; selection.value = [] }
})
</script>

<style scoped>
.hint { margin: 0 0 12px; color: var(--el-text-color-secondary); }
</style>
