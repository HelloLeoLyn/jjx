<template>
  <el-dialog
    :model-value="modelValue"
    title="跨资源搜索"
    width="1000px"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
    @open="onOpen"
  >
    <el-input
      :model-value="keyword"
      clearable
      placeholder="菲林、版本、菲林片、网版或网框编号"
      @input="onInput"
      @keyup.enter="runSearch(keyword)"
      @clear="runSearch('')"
    >
      <template #append>
        <el-button :loading="loading" @click="runSearch(keyword)">搜索</el-button>
      </template>
    </el-input>
    <el-alert
      v-if="failed"
      type="warning"
      :closable="false"
      show-icon
      class="search-failed"
      title="资源搜索失败"
    >
      <el-button link type="primary" @click="retry()">重试</el-button>
    </el-alert>
    <el-table :data="items" v-loading="loading" class="resource-table" @row-click="choose">
      <el-table-column label="匹配资源" min-width="280">
        <template #default="{ row }"><PrintResourceSearchOption :item="row" /></template>
      </el-table-column>
      <el-table-column label="菲林编号" prop="artworkNo" width="140" />
      <el-table-column label="操作" width="110">
        <template #default="{ row }">
          <el-button v-if="row.artworkId" link type="primary" @click.stop="choose(row)"
            >打开菲林</el-button
          >
        </template>
      </el-table-column>
    </el-table>
    <div v-if="items.length && items.length < total" class="load-more">
      <el-button :loading="loadingMore" @click="loadMore()">加载更多（{{ items.length }}/{{ total }}）</el-button>
    </div>
    <el-empty
      v-if="searched && !loading && !items.length"
      description="没有匹配的印刷资源"
      :image-size="60"
    />
  </el-dialog>
</template>

<script setup lang="ts">
/** 图案页跨资源搜索弹窗（dev-20261201-013）：复用印刷资源搜索接口与结果行组件，
 *  点击结果交由页面定位到对应图案的版本；不重复实现搜索/分页/迟到响应逻辑。 */
import { ElMessage } from 'element-plus'
import PrintResourceSearchOption from '@/components/Selector/PrintResourceSearchOption.vue'
import { usePrintResourceSearch } from '@/components/Selector/usePrintResourceSearch'
import type { PrintSearchRow } from '@/api/engineering/printingSearch'

const props = defineProps<{ modelValue: boolean; initialQuery?: string }>()
const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  select: [row: PrintSearchRow]
}>()

const { keyword, items, loading, loadingMore, failed, total, searched, search, loadMore, retry } =
  usePrintResourceSearch({ pageSize: 30 })

function runSearch(value: string) {
  search(String(value || ''))
}
function onInput(value: string | number) {
  runSearch(String(value ?? ''))
}
function onOpen() {
  runSearch(props.initialQuery?.trim() || '')
}
function choose(row: PrintSearchRow) {
  if (!row.artworkId) {
    ElMessage.warning('该结果未关联菲林图案，无法定位')
    return
  }
  emit('select', row)
  emit('update:modelValue', false)
}
</script>

<style scoped>
.search-failed {
  margin-top: 12px;
}
.resource-table {
  margin-top: 12px;
  cursor: pointer;
}
.load-more {
  margin-top: 12px;
  text-align: center;
}
</style>
