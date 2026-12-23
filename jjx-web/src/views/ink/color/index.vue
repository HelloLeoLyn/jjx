<template>
  <div class="color-page">
    <el-alert
      title="色号档案以参考色卡为基准；屏幕色值仅供参考，以实物签样为准。停用色号不可被表单选择。"
      type="info"
      :closable="false"
    />
    <div class="color-toolbar">
      <el-select
        v-model="bookFilter"
        clearable
        placeholder="全部色卡"
        aria-label="按色卡筛选"
        data-field="色卡筛选"
        style="width: 180px"
        @change="search"
      >
        <el-option label="全部色卡" value="" />
        <el-option v-for="book in COLOR_BOOKS" :key="book" :label="book" :value="book" />
      </el-select>
      <el-select
        v-model="statusFilter"
        aria-label="按状态筛选"
        data-field="状态筛选"
        style="width: 140px"
        @change="search"
      >
        <el-option label="全部状态" value="" />
        <el-option label="启用" value="active" />
        <el-option label="停用" value="inactive" />
      </el-select>
      <ColorGroupSelect
        v-model="groupFilter"
        :groups="groups"
        include-ungrouped
        placeholder="全部色组"
        aria-label="按色组筛选"
        data-field="色组筛选"
        style="width: 220px"
        @change="search"
      />
      <el-input
        v-model="keyword"
        data-field="关键字"
        placeholder="搜索色号、色组、HEX、色卡或来源"
        clearable
        @keyup.enter="search"
      />
      <el-button @click="search">查询</el-button>
      <el-button v-hasPermi="['ink:edit']" type="primary" @click="edit()">新增色号</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <div class="color-workspace">
      <section class="color-list">
        <el-table
          v-loading="loading"
          :data="rows"
          row-key="id"
          highlight-current-row
          @row-click="selectRow"
        >
          <el-table-column prop="code" label="色号" min-width="200" show-overflow-tooltip>
            <template #default="{ row }"><strong class="color-code">{{ row.code }}</strong></template>
          </el-table-column>
          <el-table-column label="色卡" width="130"
            ><template #default="{ row }">{{ row.book || '-' }}</template></el-table-column
          >
          <el-table-column label="色组" min-width="140">
            <template #default="{ row }">
              <span v-if="row.groups?.length" class="group-tags">
                <el-tag
                  v-for="group in row.groups"
                  :key="group"
                  class="group-tag"
                  size="small"
                  type="info"
                  >{{ group }}</el-tag
                >
              </span>
              <span v-else>未分组</span>
            </template>
          </el-table-column>
          <el-table-column label="色块" width="70"
            ><template #default="{ row }">
              <span class="archive-swatch" :style="swatchStyle(row.hex)" />
            </template></el-table-column
          >
          <el-table-column label="HEX" width="110"
            ><template #default="{ row }">{{ row.hex || '-' }}</template></el-table-column
          >
          <el-table-column label="状态" width="90"
            ><template #default="{ row }">
              <el-tag :type="statusTag(row)">{{ statusLabel(row) }}</el-tag>
            </template></el-table-column
          >
          <el-table-column label="来源" width="110"
            ><template #default="{ row }">{{ sourceLabel(row.source) }}</template></el-table-column
          >
          <el-table-column label="操作" width="140"
            ><template #default="{ row }">
              <el-button v-hasPermi="['ink:edit']" link type="primary" @click.stop="edit(row)"
                >编辑</el-button
              >
              <el-button
                v-hasPermi="['ink:edit']"
                link
                :disabled="busyId === row.id"
                @click.stop="toggle(row)"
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
      </section>
      <aside v-if="selected" class="color-detail" aria-label="色号详情">
        <div
          class="detail-swatch"
          :style="swatchStyle(selected.hex)"
          role="img"
          :aria-label="`${selected.code} 色块 ${selected.hex || '未设置'}`"
        />
        <h3>{{ selected.code }}</h3>
        <dl>
          <div>
            <dt>色卡</dt>
            <dd>{{ selected.book || '-' }}</dd>
          </div>
          <div>
            <dt>色组</dt>
            <dd>
              <span v-if="selected.groups?.length" class="group-tags">
                <el-tag
                  v-for="group in selected.groups"
                  :key="group"
                  class="group-tag"
                  size="small"
                  type="info"
                  >{{ group }}</el-tag
                >
              </span>
              <span v-else>未分组</span>
              <span
                v-if="selected.groups?.length && selected.source === 'REFERENCE'"
                class="group-reference"
                >参考分类</span
              >
            </dd>
          </div>
          <div>
            <dt>HEX</dt>
            <dd class="detail-hex">{{ selected.hex || '-' }}</dd>
          </div>
          <div>
            <dt>RGB</dt>
            <dd>{{ rgbText(selected.hex) }}</dd>
          </div>
          <div>
            <dt>来源</dt>
            <dd>{{ sourceLabel(selected.source) }}</dd>
          </div>
          <div>
            <dt>状态</dt>
            <dd>{{ statusLabel(selected) }}</dd>
          </div>
        </dl>
        <div class="detail-copy">
          <el-button @click="copy(selected.code, '色号')">复制色号</el-button>
          <el-button type="primary" :disabled="!selected.hex" @click="copy(selected.hex, 'HEX')"
            >复制 HEX</el-button
          >
        </div>
      </aside>
    </div>
    <AppDialog
      v-model="visible"
      :title="editingId ? '编辑色号' : '新增色号'"
      width="520px"
      :close-on-click-modal="false"
      :show-close="!saving"
      :close-on-press-escape="!saving"
    >
      <el-form label-width="70px">
        <el-form-item label="色号" required data-field="色号"
          ><el-input v-model="form.code" :disabled="!!editingId" maxlength="50"
        /></el-form-item>
        <el-form-item label="色卡" data-field="色卡">
          <el-select
            v-model="form.book"
            filterable
            allow-create
            clearable
            placeholder="选择或填写色卡"
            style="width: 100%"
          >
            <el-option v-for="book in COLOR_BOOKS" :key="book" :label="book" :value="book" />
          </el-select>
        </el-form-item>
        <el-form-item label="色组" data-field="色组">
          <ColorGroupSelect v-model="form.groups" :groups="groups" creatable placeholder="选择或填写色组" style="width: 100%" />
          <span class="group-help">参考分类用于归类检索，部分参考色号按屏幕色值辅助划分，可人工调整。</span>
        </el-form-item>
        <el-form-item label="来源" data-field="来源">
          <el-select
            v-model="form.source"
            filterable
            allow-create
            clearable
            placeholder="来源"
            style="width: 100%"
          >
            <el-option
              v-for="source in COLOR_SOURCES"
              :key="source.value"
              :label="source.label"
              :value="source.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="色值" data-field="色值"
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
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import ColorGroupSelect from '@/components/printing/ColorGroupSelect.vue'
import {
  colorArchiveApi,
  COLOR_BOOKS,
  COLOR_SOURCES,
  type ColorArchiveInput,
  type ColorArchiveItem,
} from '@/api/engineering/colorSample'
import { copyText } from '@/utils/clipboard'
import { UNGROUPED_COLOR_GROUP } from '@/utils/colorGroup'
import { CommonStatusEnum } from '@/enums/common/StatusEnum'

defineOptions({ name: 'InkColor' })

type StatusFilter = '' | 'active' | 'inactive'

const bookFilter = ref('')
const groupFilter = ref<string[]>([])
const groups = ref<string[]>([])
const statusFilter = ref<StatusFilter>('active')
const keyword = ref('')
const page = ref(1)
const total = ref(0)
const rows = ref<ColorArchiveItem[]>([])
const loading = ref(false)
const error = ref('')
const visible = ref(false)
const saving = ref(false)
const editingId = ref<number>()
const busyId = ref<number>()
const selectedId = ref<number>()
const form = reactive<ColorArchiveInput>({
  code: '',
  groups: [],
  hex: '',
  book: '',
  source: 'MANUAL',
})
let generation = 0

const selected = computed(
  () => rows.value.find((row) => row.id === selectedId.value) || rows.value[0] || null
)

async function load() {
  const token = ++generation
  loading.value = true
  error.value = ''
  try {
    const namedGroups = groupFilter.value.filter((value) => value && value !== UNGROUPED_COLOR_GROUP)
    const ungrouped = groupFilter.value.includes(UNGROUPED_COLOR_GROUP)
    const result = await colorArchiveApi.list({
      keyword: keyword.value.trim() || undefined,
      active: statusFilter.value === '' ? undefined : statusFilter.value === 'active',
      book: bookFilter.value || undefined,
      groups: namedGroups.length ? namedGroups : undefined,
      ungrouped: ungrouped || undefined,
      pageNum: page.value,
      pageSize: 20,
    })
    if (token === generation) {
      rows.value = result.data?.records || []
      total.value = result.data?.total || 0
      groups.value = result.data?.groups || []
      if (!rows.value.some((row) => row.id === selectedId.value)) {
        selectedId.value = rows.value[0]?.id
      }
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
function selectRow(row: ColorArchiveItem) {
  selectedId.value = row.id
}
function edit(row?: ColorArchiveItem) {
  if (saving.value) return
  editingId.value = row?.id
  Object.assign(form, {
    code: row?.code || '',
    groups: row?.groups ? [...row.groups] : [],
    hex: row?.hex || '',
    book: row?.book || '',
    source: row?.source || 'MANUAL',
  })
  visible.value = true
}
async function save() {
  if (saving.value) return
  const code = form.code.trim().replace(/\s+/g, ' ').toUpperCase()
  if (!code) return ElMessage.warning('请填写色号')
  if (code.length > 50) return ElMessage.warning('色号最多 50 字')
  const hex = form.hex.trim().toUpperCase()
  if (hex && !/^#[0-9A-F]{6}$/.test(hex)) return ElMessage.warning('色值须为 #RRGGBB')
  saving.value = true
  try {
    const input: ColorArchiveInput = {
      code,
      groups: [...new Set((form.groups || []).map((group) => group.trim()).filter(Boolean))],
      hex,
      book: form.book?.trim() || '',
      source: form.source?.trim() || 'MANUAL',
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
function statusValue(row: ColorArchiveItem) {
  return row.active ? CommonStatusEnum.NORMAL.value : CommonStatusEnum.DISABLED.value
}
function statusLabel(row: ColorArchiveItem) {
  return row.active ? '启用' : '停用'
}
function statusTag(row: ColorArchiveItem) {
  return CommonStatusEnum.getTagProps(statusValue(row)).type
}
function sourceLabel(source?: string | null) {
  return COLOR_SOURCES.find((item) => item.value === source)?.label || source || '-'
}
function swatchStyle(hex?: string | null) {
  return hex
    ? { backgroundColor: hex, border: '1px solid var(--el-border-color)' }
    : { backgroundColor: 'transparent', border: '1px dashed var(--el-border-color)' }
}
function rgbText(hex?: string | null) {
  if (!hex || !/^#[0-9a-f]{6}$/i.test(hex)) return '-'
  return [1, 3, 5].map((offset) => parseInt(hex.slice(offset, offset + 2), 16)).join(', ')
}
async function copy(value: string | null | undefined, label: string) {
  const text = (value || '').trim()
  if (!text) return ElMessage.warning(`没有可复制的${label}`)
  if (await copyText(text)) ElMessage.success(`已复制${label}：${text}`)
  else ElMessage.warning('复制失败，请手动选择复制')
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
.color-workspace {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(240px, 320px);
  gap: 20px;
  align-items: start;
}
.color-list {
  min-width: 0;
}
.archive-swatch {
  display: inline-block;
  width: 18px;
  height: 18px;
  vertical-align: middle;
}
.color-code {
  font-weight: 600;
  user-select: text;
}
.color-detail {
  padding: 16px;
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
}
.detail-swatch {
  height: 160px;
  border-radius: 6px;
}
.color-detail h3 {
  margin: 14px 0 10px;
  overflow-wrap: anywhere;
}
.color-detail dl {
  font-size: 14px;
  margin: 12px 0 18px;
}
.color-detail dl > div {
  display: flex;
  gap: 12px;
  margin-top: 10px;
}
.color-detail dt {
  width: 40px;
  flex: none;
  color: var(--el-text-color-secondary);
}
.color-detail dd {
  margin: 0;
  user-select: text;
}
.group-tags {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 6px;
  vertical-align: middle;
}
.group-reference, .group-help {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.group-reference { margin-left: 8px; }
.group-help { line-height: 1.5; margin-top: 4px; }
.detail-copy {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.detail-copy .el-button {
  margin-left: 0;
}
.el-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
@media (max-width: 900px) {
  .color-workspace {
    grid-template-columns: 1fr;
  }
}
</style>
