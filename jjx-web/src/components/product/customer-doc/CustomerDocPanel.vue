<template>
  <div class="customer-doc-panel" v-loading="loading">
    <div class="panel-heading">
      <div>
        <h3>客供资料</h3>
        <p v-if="!readonly">
          可直接在这里上传；勾选“定版打印”的文件进入打印清单。来源记录为产品作业规范 + 当前版本号。
        </p>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="warning" :closable="false" class="panel-notice" />

    <!-- 上传：与产品资料同一入口（sys_attachment_ref，source_type=product），上传后立刻回到本列表 -->
    <div v-if="!readonly" class="upload-area">
      <AttachmentCenter
        source-type="product"
        :source-id="productId"
        :source-no="sourceNo"
        variant="upload-only"
        :edit-perm="editPerm"
        view-perm="product:view"
        :allowed-document-types="customerTypeCodes.length ? customerTypeCodes : undefined"
        title="上传客供资料"
        @changed="onUploadChanged"
        @error="onUploadError"
      />
    </div>

    <div class="filters">
      <el-select v-model="sourceFilter" placeholder="全部来源" clearable style="width: 170px">
        <el-option label="询价单" value="询价单" />
        <el-option label="报价单" value="报价单" />
        <el-option label="销售订单" value="销售订单" />
        <el-option label="产品资料" value="产品资料" />
        <el-option label="产品作业规范" value="产品作业规范" />
      </el-select>
      <el-input v-model="keyword" placeholder="搜索文件名或单据号" clearable style="width: 250px" />
      <el-button @click="loadFiles">刷新</el-button>
    </div>

    <el-table :data="visibleFiles" border size="small" row-key="key">
      <el-table-column label="文件名" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link
            type="primary"
            :title="
              row.originalFileName !== row.fileName
                ? `原文件名：${row.originalFileName}`
                : row.fileName
            "
            @click="openFile(row.id)"
            >{{ row.fileName }}</el-link
          >
        </template>
      </el-table-column>
      <el-table-column label="来源" width="110">
        <template #default="{ row }">
          <el-tag size="small" type="info">{{ row.source }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="来源单号" prop="sourceNo" min-width="150" show-overflow-tooltip />
      <el-table-column label="类别" prop="category" min-width="110" />
      <el-table-column label="定版打印" width="100" align="center">
        <template #default="{ row }">
          <el-checkbox
            v-if="canEditPrint"
            :model-value="printIds.includes(row.id)"
            :disabled="savingPrint || !isPrintable(row)"
            @change="(value) => togglePrint(row, !!value)"
          />
          <el-tag v-else size="small" :type="printIds.includes(row.id) ? 'success' : 'info'">
            {{ printIds.includes(row.id) ? '已勾选' : '未勾选' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="上传人" prop="createBy" width="100" />
      <el-table-column label="上传时间" prop="createTime" width="160" />
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openFile(row.id)">查看</el-button>
          <el-button
            v-if="canRemove(row)"
            v-hasPermi="[editPerm]"
            link
            type="danger"
            @click="removeRow(row)"
            >移除</el-button
          >
        </template>
      </el-table-column>
      <template #empty><el-empty description="暂无客供资料" :image-size="60" /></template>
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AttachmentCenter from '@/components/attachment/AttachmentCenter.vue'
import { attachmentApi } from '@/api/system/attachment'
import { attachmentRefApi } from '@/api/system/attachmentRef'
import { normalizeWorkSpec, productWorkSpecApi } from '@/api/product/workSpec'

interface CustomerFile {
  key: string
  id: number
  /** 引用行主键：移除按引用解除，不删物理文件 */
  refId: number
  /** 引用来源：product=本页直接上传；其余来自销售单据 */
  bizType: string
  fileName: string
  originalFileName: string
  fileType: string
  source: string
  sourceNo: string
  category: string
  createBy: string
  createTime: string
}

const props = withDefaults(
  defineProps<{
    productId: number
    productCode: string
    readonly?: boolean
    /** 上传/移除需要的权限点；与产品资料页一致 */
    editPerm?: string
    /** 是否允许勾选“定版打印”；由抽屉按 engineering:work-spec:edit 传入，避免面板自取 store */
    printEditable?: boolean
  }>(),
  {
    readonly: false,
    editPerm: 'product:edit',
    printEditable: true,
  }
)
const emit = defineEmits<{ updated: []; busy: [value: boolean] }>()

const files = ref<CustomerFile[]>([])
const loading = ref(false)
const error = ref('')
const sourceFilter = ref('')
const keyword = ref('')
/** 上传只允许客户资料一级分类下的二级类型，避免把工程图误传到客供列表（列表按同一规则过滤） */
const customerTypeCodes = ref<string[]>([])
const revision = ref('')
const versionNo = ref('')
const printIds = ref<number[]>([])
const savingPrint = ref(false)
let requestId = 0

const canEditPrint = computed(() => !props.readonly && props.printEditable)
const sourceNo = computed(() =>
  versionNo.value ? `${props.productCode} ${versionNo.value}` : `${props.productCode} 草稿`
)

const visibleFiles = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  return files.value.filter(
    (file) =>
      (!sourceFilter.value || file.source === sourceFilter.value) &&
      (!term ||
        `${file.fileName} ${file.originalFileName} ${file.sourceNo}`.toLowerCase().includes(term))
  )
})

function text(value: unknown): string {
  return value == null || value === '' ? '-' : String(value)
}

/** 图片/PDF 才能进定版打印；“其他”类置灰。 */
function isPrintable(row: CustomerFile): boolean {
  const mime = (row.fileType || '').toLowerCase()
  if (mime === 'application/pdf' || mime.startsWith('image/')) return true
  return /\.(png|jpe?g|gif|webp|bmp|pdf)$/i.test(row.fileName || '')
}

/** 只有本页直接上传的引用才能在这里解除；单据来源的文件回单据维护。 */
function canRemove(row: CustomerFile): boolean {
  return !props.readonly && row.bizType === 'product' && row.refId > 0
}

/** 客供资料归集：单据归集 + 本页直接上传的产品资料引用（dev-20261209-034，同一后端查询） */
async function loadFiles() {
  const current = ++requestId
  files.value = []
  error.value = ''
  if (!props.productId) {
    loading.value = false
    return
  }
  loading.value = true
  try {
    const res: any = await attachmentApi.customerDocs(props.productId)
    if (current !== requestId) return
    const rows: CustomerFile[] = []
    const seen = new Set<string>()
    for (const item of res?.data || []) {
      const id = Number(item.id)
      if (!id) continue
      const source = text(item.sourceType ?? item.sourcetype)
      const key = `${source}-${item.ref_id ?? item.refId ?? id}-${id}`
      if (seen.has(key)) continue
      seen.add(key)
      rows.push({
        key,
        id,
        refId: Number(item.ref_id ?? item.refId ?? 0),
        bizType: String(item.biz_type ?? item.bizType ?? ''),
        fileName: text(item.display_name || item.displayName || item.file_name || item.fileName),
        originalFileName: text(item.file_name ?? item.fileName),
        fileType: String(item.file_type ?? item.fileType ?? ''),
        source,
        sourceNo: text(item.sourceNo ?? item.sourceno),
        category: text(item.category),
        createBy: text(item.create_by ?? item.createBy),
        createTime: text(item.create_time ?? item.createTime),
      })
    }
    files.value = rows.sort((a, b) => b.createTime.localeCompare(a.createTime))
  } catch {
    error.value = '单据归集加载失败，请刷新重试。'
  } finally {
    if (current === requestId) loading.value = false
  }
}

async function loadSpec() {
  if (!props.productId) return
  try {
    const [response, versions] = await Promise.all([
      productWorkSpecApi.get(props.productId),
      productWorkSpecApi.listVersions(props.productId).catch(() => null),
    ])
    const spec = normalizeWorkSpec(response?.data || {})
    revision.value = spec.revision || ''
    const draft = ((versions as any)?.data || []).find((row: any) => row.status === 'DRAFT')
    versionNo.value = draft?.versionNo || spec.versionNo || spec.specVersionNo || ''
    printIds.value = [...(spec.customerPrintAttachmentIds || [])]
  } catch {
    // 上传/列表仍可用；打印勾选保存会由后端校验 revision。
  }
}

function onUploadChanged() {
  void loadFiles()
  void loadSpec()
  emit('updated')
}

function onUploadError(payload: { message?: string }) {
  error.value = payload?.message || '上传失败'
}

async function loadCustomerTypes() {
  if (props.readonly) return
  try {
    const res: any = await attachmentRefApi.documentTypes()
    const list = (res?.data || []) as { code: string; parentCode?: string | null }[]
    customerTypeCodes.value = list
      .filter((type) => type.parentCode === 'CUSTOMER_DOC')
      .map((type) => type.code)
  } catch {
    // 类型字典失败不影响上传：退回该来源允许的全部类型
    customerTypeCodes.value = []
  }
}

async function togglePrint(row: CustomerFile, value: boolean) {
  if (!canEditPrint.value || savingPrint.value || !isPrintable(row)) return
  if (!revision.value) {
    ElMessage.warning('作业规范尚未加载，请刷新后重试')
    return
  }
  const previous = [...printIds.value]
  const next = new Set(printIds.value)
  if (value) next.add(row.id)
  else next.delete(row.id)
  printIds.value = [...next]
  savingPrint.value = true
  emit('busy', true)
  try {
    const response = await productWorkSpecApi.saveCustomerPrint(props.productId, revision.value, [
      ...next,
    ])
    const spec = normalizeWorkSpec(response?.data || {})
    revision.value = spec.revision || revision.value
    printIds.value = [...(spec.customerPrintAttachmentIds || [])]
    emit('updated')
  } catch (e: any) {
    printIds.value = previous
    ElMessage.error(e?.response?.data?.message || e?.message || '定版打印保存失败')
  } finally {
    savingPrint.value = false
    emit('busy', false)
  }
}

async function removeRow(row: CustomerFile) {
  try {
    await ElMessageBox.confirm(
      `解除引用「${row.fileName}」？文件仍保留在服务器，可恢复。`,
      '移除客供资料',
      { type: 'warning' }
    )
  } catch {
    return
  }
  try {
    await attachmentRefApi.unbind(row.refId)
    ElMessage.success('已移除引用')
    await loadFiles()
    emit('updated')
  } catch (e: any) {
    error.value = e?.response?.data?.message || e?.message || '移除失败，请刷新重试。'
  }
}

function openFile(id: number) {
  window.open(attachmentApi.downloadUrl(id), '_blank', 'noopener,noreferrer')
}

watch(
  () => [props.productId, props.productCode],
  () => {
    void loadCustomerTypes()
    void loadSpec()
    void loadFiles()
  },
  { immediate: true }
)
</script>

<style scoped>
.customer-doc-panel {
  padding: 8px 0 16px;
}
.panel-heading {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  justify-content: space-between;
  margin-bottom: 16px;
}
.panel-heading h3 {
  margin: 0 0 4px;
  font-size: 17px;
}
.panel-heading p {
  margin: 0;
  color: #909399;
  font-size: 12px;
}
.upload-area {
  margin-bottom: 14px;
}
.filters {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.panel-notice {
  margin-bottom: 14px;
}
</style>
