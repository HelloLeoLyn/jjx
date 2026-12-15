<template>
  <div class="product-spec-page">
    <!-- 搜索 -->
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="产品编码">
          <el-input
            v-model="query.productCode"
            placeholder="产品编码"
            clearable
            style="width: 160px"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="产品名称">
          <el-input
            v-model="query.productName"
            placeholder="产品名称"
            clearable
            style="width: 160px"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="客户">
          <el-select
            v-model="query.customerId"
            data-test="customer-filter"
            placeholder="全部客户"
            clearable
            filterable
            style="width: 180px"
            @change="search"
          >
            <el-option
              v-for="customer in customerOptions"
              :key="customer.customerId"
              :label="customer.customerName"
              :value="customer.customerId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="制定状态">
          <el-select
            v-model="query.specStatus"
            data-test="spec-status"
            placeholder="全部状态"
            clearable
            style="width: 140px"
            @change="search"
          >
            <el-option
              v-for="option in specStatusOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="制定负责人">
          <el-select
            v-model="query.owner"
            data-test="owner-filter"
            placeholder="全部负责人"
            clearable
            filterable
            style="width: 170px"
            @change="search"
          >
            <el-option label="待我制定" value="me" />
            <el-option
              v-for="owner in ownerOptions"
              :key="owner.id"
              :label="owner.name"
              :value="owner.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 列表：一个产品一行 -->
    <el-card shadow="never">
      <el-table v-loading="loading" :data="rows" border>
        <el-table-column label="产品编码" prop="productCode" min-width="150">
          <template #default="{ row }">
            <el-button link type="primary" @click="openSpec(row, true)">{{
              row.productCode
            }}</el-button>
          </template>
        </el-table-column>
        <el-table-column
          label="产品名称"
          prop="productName"
          min-width="180"
          show-overflow-tooltip
        />
        <el-table-column label="客户" prop="customerName" min-width="150" show-overflow-tooltip />
        <el-table-column label="当前BOM版本" width="120" align="center">
          <template #default="{ row }">{{ (row as any).bomVersion || '-' }}</template>
        </el-table-column>
        <el-table-column label="当前路线版本" width="120" align="center">
          <template #default="{ row }">{{ (row as any).routeVersion || '-' }}</template>
        </el-table-column>
        <el-table-column label="当前规范版本" width="200" align="center">
          <template #default="{ row }">
            <span v-if="statusLoading" class="muted">-</span>
            <span v-else-if="isStatusUnknown(row)" class="status-unknown">状态未知</span>
            <template v-else>
              <el-button link type="primary" @click="openVersions(row)">
                {{ versionInfoMap[Number(row.productId)]?.latestVersionNo || '未定版' }}
              </el-button>
              <span
                v-if="versionInfoMap[Number(row.productId)]?.versionCount"
                class="version-count"
                >共 {{ versionInfoMap[Number(row.productId)]?.versionCount }} 版</span
              >
              <el-tag
                v-if="versionInfoMap[Number(row.productId)]?.hasUnpublishedChanges"
                size="small"
                type="warning"
                effect="plain"
                style="margin-left: 4px"
                >待定版改动</el-tag
              >
            </template>
          </template>
        </el-table-column>
        <el-table-column label="制定状态" width="100" align="center">
          <template #default="{ row }">
            <span v-if="statusLoading" class="muted">-</span>
            <el-tag v-else size="small" :type="specStateTag(row)">{{ specStateLabel(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="制定负责人" width="120" align="center">
          <template #default="{ row }">
            <span v-if="statusLoading" class="muted">-</span>
            <span v-else-if="statusLoadFailed" class="status-unknown">状态未知</span>
            <span v-else>{{ versionInfoMap[Number(row.productId)]?.preparedByName || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" min-width="280" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canContinueSpec(row)"
              v-hasPermi="['engineering:work-spec:edit']"
              link
              type="primary"
              @click="openSpec(row, false)"
              >继续制定</el-button
            >
            <el-button
              v-if="canClaimSpec(row)"
              v-hasPermi="['engineering:work-spec:edit']"
              link
              type="primary"
              :loading="claimingId === Number(row.productId)"
              @click="claimSpec(row)"
              >制定规范</el-button
            >
            <el-button
              v-if="canTransferSpec(row)"
              v-hasPermi="['engineering:work-spec:edit']"
              link
              type="primary"
              @click="openTransfer(row)"
              >{{ isSpecOwner(row) ? '转交' : '改派' }}</el-button
            >
            <!-- <el-button
              v-hasPermi="['engineering:work-spec:publish']"
              link
              type="primary"
              @click="publishVersion(row)"
              >规范定版</el-button
            > -->
            <el-button link type="primary" @click="openVersions(row)">版本维护</el-button>
            <el-button link type="primary" @click="openPreview(row)">预览/打印</el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination
        v-show="total > 0"
        :total="total"
        v-model:page="query.pageNum"
        v-model:limit="query.pageSize"
        @pagination="load"
      />
    </el-card>

    <ProductSpecDrawer ref="specDrawer" @finalize="onSpecFinalize" />
    <ProductSpecDetail ref="specDetail" />

    <!-- 转交/改派制定负责人（dev-20261020-018） -->
    <el-dialog
      v-model="transferVisible"
      :title="transferRow && isSpecOwner(transferRow) ? '转交制定负责人' : '改派制定负责人'"
      width="460px"
      append-to-body
      destroy-on-close
    >
      <p class="transfer-tip">
        当前负责人：{{
          transferRow ? versionInfoMap[Number(transferRow.productId)]?.preparedByName || '-' : '-'
        }}
      </p>
      <el-select
        v-model="transferTarget"
        data-test="transfer-owner"
        filterable
        placeholder="选择新的制定负责人"
        style="width: 100%"
        :disabled="transferLoading || transferSubmitting"
      >
        <el-option
          v-for="person in transferUsers"
          :key="person.id"
          :label="person.name"
          :value="person.id"
        />
      </el-select>
      <template #footer>
        <el-button :disabled="transferSubmitting" @click="transferVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="transferSubmitting"
          :disabled="transferLoading || !transferTarget"
          @click="submitTransfer"
          >确认{{ transferRow && isSpecOwner(transferRow) ? '转交' : '改派' }}</el-button
        >
      </template>
    </el-dialog>

    <!-- 规范定版：列表操作栏入口 -->
    <el-dialog
      v-model="versionsVisible"
      :title="`版本维护 - ${versionsRow?.productCode || ''}`"
      width="1400px"
      top="6vh"
      append-to-body
      destroy-on-close
      @closed="onVersionsClosed"
    >
      <ProductWorkSpecVersionPanel
        v-if="versionsVisible && versionsRow"
        :product-id="Number(versionsRow.productId)"
        :auto-submit="versionsAutoSubmit"
        show-full-page
        @open-version="openVersionFullPage"
        @continue-draft="onContinueDraft"
        @updated="loadVersionsStatus"
        @auto-submit-done="versionsAutoSubmit = false"
      />
    </el-dialog>

    <!-- 预览 / 打印文档集（复用现有 ProductSpecPreview；dev-20261011-028） -->
    <el-dialog
      v-model="previewVisible"
      :title="`预览 / 打印文档集 - ${previewRow?.productCode || ''}`"
      width="94%"
      top="4vh"
      append-to-body
      destroy-on-close
    >
      <ProductSpecPreview
        v-if="previewVisible && previewRow"
        :product-id="Number(previewRow.productId)"
      />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { customerApi } from '@/api/sales/customer'
import { productWorkSpecApi, type WorkSpecListStatus } from '@/api/product/workSpec'
import { WorkSpecDraftState } from '@/enums/product/workSpec'
import { useUserStore } from '@/store/modules/user'
import { usePermission } from '@/composables/usePermission'
import ProductSpecDrawer from '@/components/product/ProductSpecDrawer.vue'
import ProductSpecDetail from '@/components/product/ProductSpecDetail.vue'
import ProductWorkSpecVersionPanel from './components/ProductWorkSpecVersionPanel.vue'
import ProductSpecPreview from './components/ProductSpecPreview.vue'
import type { ProductVo } from '@/types/product'

defineOptions({ name: 'ProductSpec' })

type OwnerFilter = 'me' | number | undefined

const route = useRoute()
const specDrawer = ref<InstanceType<typeof ProductSpecDrawer>>()
const specDetail = ref<InstanceType<typeof ProductSpecDetail>>()
const loading = ref(false)
const rows = ref<ProductVo[]>([])
const total = ref(0)
const query = reactive({
  productCode: '',
  productName: '',
  customerId: undefined as number | undefined,
  specStatus: undefined as string | undefined,
  owner: undefined as OwnerFilter,
  pageNum: 1,
  pageSize: 20,
})
// 前置 dev-20261205-012 已交付「依据已变」字段，故筛选项可见；未交付时不应展示空结果选项。
const specStatusOptions = WorkSpecDraftState.items.filter(
  (item) => item.value !== WorkSpecDraftState.UNKNOWN.value
)
const customerOptions = ref<{ customerId: number; customerName: string }[]>([])
const ownerOptions = ref<{ id: number; name: string }[]>([])
const userStore = useUserStore()
const { hasRole } = usePermission()

// 规范定版（列表操作栏）
const versionsVisible = ref(false)
const versionsRow = ref<any>(null)
const versionsAutoSubmit = ref(false)
// 当前规范版本列（dev-20261011-027）：版本号 + 已发布版本总数（任务码 dev-20261215-001）
const versionInfoMap = ref<Record<number, WorkSpecListStatus>>({})
const statusLoading = ref(false)
const statusLoadFailed = ref(false)
let loadSeq = 0
async function loadVersionsStatus(seq = loadSeq) {
  const ids = rows.value.map((r) => Number(r.productId)).filter((id) => !!id)
  versionInfoMap.value = {}
  statusLoadFailed.value = false
  if (!ids.length) {
    statusLoading.value = false
    return
  }
  statusLoading.value = true
  try {
    const res: any = await productWorkSpecApi.batchStatus(ids)
    if (seq !== loadSeq) return
    const map: Record<number, WorkSpecListStatus> = {}
    for (const item of res?.data || []) map[Number(item.productId)] = item
    versionInfoMap.value = map
  } catch {
    if (seq !== loadSeq) return
    // 状态接口失败只影响状态列：灰显「状态未知」，不能把未读到版本回退成「未定版」。
    statusLoadFailed.value = true
  } finally {
    if (seq === loadSeq) statusLoading.value = false
  }
}
function openVersions(row: any) {
  versionsRow.value = row
  versionsAutoSubmit.value = false
  versionsVisible.value = true
}
/** 抽屉「提交定版」：未保存内容已在抽屉内收口，关闭抽屉后复用版本维护弹窗的提交对话框。 */
function onSpecFinalize(payload: { productId: number; productCode: string }) {
  const productId = Number(payload?.productId || 0)
  if (!productId) return
  specDrawer.value?.closeForFinalize()
  versionsRow.value =
    rows.value.find((row) => Number(row.productId) === productId) || {
      productId,
      productCode: payload.productCode || '',
    }
  versionsAutoSubmit.value = true
  versionsVisible.value = true
}
function onVersionsClosed() {
  versionsAutoSubmit.value = false
}
// 列表制定状态/负责人（dev-20261020-017）：数据来自 batchStatus 的 preparedBy/finalizedVersionId。
const claimingId = ref<number>()
function specInfo(row: any) {
  return versionInfoMap.value[Number(row?.productId)]
}
function isStatusUnknown(row: any) {
  if (statusLoadFailed.value) return true
  if (statusLoading.value) return false
  return !specInfo(row)
}
function specState(row: any): string | null {
  if (statusLoading.value) return null
  if (isStatusUnknown(row)) return WorkSpecDraftState.UNKNOWN.value
  const info = specInfo(row)
  if (info.pendingVersionNo) return WorkSpecDraftState.PENDING_REVIEW.value
  if (info.finalizedVersionId) return WorkSpecDraftState.FINALIZED.value
  if (info.preparedById) return WorkSpecDraftState.PREPARING.value
  return WorkSpecDraftState.UNPREPARED.value
}
function specStateLabel(row: any) {
  const state = specState(row)
  return state ? WorkSpecDraftState.getLabel(state) : '-'
}
function specStateTag(row: any): 'success' | 'warning' | 'info' | 'danger' {
  const state = specState(row)
  const type = state ? WorkSpecDraftState.getTagProps(state).type : 'info'
  return (type || 'info') as 'success' | 'warning' | 'info' | 'danger'
}
function canClaimSpec(row: any) {
  const info = specInfo(row)
  return !!info && !info.preparedById && !info.finalizedVersionId
}
function isSpecOwner(row: any) {
  const info = specInfo(row)
  return !!info?.preparedById && Number(info.preparedById) === Number(userStore.userId)
}
function canContinueSpec(row: any) {
  const info = specInfo(row)
  return !!info && !!info.preparedById && !info.finalizedVersionId && isSpecOwner(row)
}
function canTransferSpec(row: any) {
  const info = specInfo(row)
  return (
    !!info &&
    !!info.preparedById &&
    !info.finalizedVersionId &&
    (isSpecOwner(row) || hasRole('engineering:all'))
  )
}
const transferVisible = ref(false)
const transferRow = ref<any>()
const transferUsers = ref<{ id: number; name: string }[]>([])
const transferTarget = ref<number>()
const transferLoading = ref(false)
const transferSubmitting = ref(false)
const transferRevision = ref('')
async function openTransfer(row: any) {
  const productId = Number(row?.productId)
  if (!productId) return
  transferRow.value = row
  transferTarget.value = undefined
  transferUsers.value = []
  transferRevision.value = ''
  transferVisible.value = true
  transferLoading.value = true
  try {
    const [detail, users] = await Promise.all([
      productWorkSpecApi.get(productId),
      productWorkSpecApi.responsibleUsers(productId),
    ])
    transferRevision.value = String(detail?.data?.revision || '')
    const currentOwner = Number(specInfo(row)?.preparedById)
    transferUsers.value = ((users?.data || []) as { id: number; name: string }[]).filter(
      (person) => Number(person.id) !== currentOwner
    )
  } catch (error: any) {
    ElMessage.error(error?.message || '负责人列表加载失败')
    transferVisible.value = false
  } finally {
    transferLoading.value = false
  }
}
async function submitTransfer() {
  const productId = Number(transferRow.value?.productId)
  const target = Number(transferTarget.value)
  if (!productId || !target || !transferRevision.value || transferSubmitting.value) return
  transferSubmitting.value = true
  try {
    await productWorkSpecApi.transferWorkSpec(productId, {
      revision: transferRevision.value,
      preparedById: target,
      ownerTransferConfirmed: true,
    })
    ElMessage.success(isSpecOwner(transferRow.value) ? '已转交制定负责人' : '已改派制定负责人')
    transferVisible.value = false
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '转交失败，请刷新后重试')
    await load()
  } finally {
    transferSubmitting.value = false
  }
}
async function claimSpec(row: any) {
  const productId = Number(row?.productId)
  if (!productId || claimingId.value) return
  try {
    await ElMessageBox.confirm(
      `确认制定「${row.productCode || row.productName || productId}」的作业规范？制定后由你负责，其他人只能查看。`,
      '制定规范',
      { type: 'warning', confirmButtonText: '确认制定', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  claimingId.value = productId
  try {
    await productWorkSpecApi.claimWorkSpec(productId)
    ElMessage.success('已开始制定，可以编辑作业规范')
    await load()
    openSpec(row, false)
  } catch (error: any) {
    ElMessage.error(error?.message || '制定失败，请刷新后重试')
    await load()
  } finally {
    claimingId.value = undefined
  }
}
// 整页查看：关弹窗 → 打开作业规范抽屉并定位到该版本只读（dev-20261011-029）
function openVersionFullPage(versionId: number) {
  const productId = Number(versionsRow.value?.productId)
  versionsVisible.value = false
  if (productId && versionId) specDetail.value?.open(productId, versionId)
}
// 继续编辑草稿（dev-20261210-003）：关版本维护弹窗，直接打开作业规范抽屉编辑态。
function onContinueDraft() {
  const target = versionsRow.value
  versionsVisible.value = false
  if (target) openSpec(target, false)
}
// 预览 / 打印文档集（列表操作栏；dev-20261011-028）
const previewVisible = ref(false)
const previewRow = ref<any>(null)
function openPreview(row: any) {
  previewRow.value = row
  previewVisible.value = true
}

async function publishVersion(row: any) {
  openVersions(row)
}

function filterParams() {
  return {
    status: query.specStatus,
    preparedById: typeof query.owner === 'number' ? query.owner : undefined,
    mine: query.owner === 'me',
    customerId: query.customerId,
    productCode: query.productCode || undefined,
    productName: query.productName || undefined,
    pageNum: query.pageNum,
    pageSize: query.pageSize,
  }
}

async function load() {
  const seq = ++loadSeq
  loading.value = true
  statusLoading.value = true
  statusLoadFailed.value = false
  versionInfoMap.value = {}
  try {
    // 筛选/分页全部在后端完成（任务码 dev-20261205-013），不拉全表到前端过滤。
    const res: any = await productWorkSpecApi.filterPage(filterParams())
    if (seq !== loadSeq) return
    const page = res?.data || {}
    rows.value = page.records || []
    total.value = Number(page.total || 0)
    if (Array.isArray(page.owners)) ownerOptions.value = page.owners
    await loadVersionsStatus(seq)
  } catch {
    if (seq !== loadSeq) return
    rows.value = []
    total.value = 0
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      statusLoading.value = false
    }
  }
}

// 筛选条件变化必须回到第 1 页并清空上一页数据，避免沿用旧结果。
function search() {
  query.pageNum = 1
  rows.value = []
  total.value = 0
  load()
}

function reset() {
  query.productCode = ''
  query.productName = ''
  query.customerId = undefined
  query.specStatus = undefined
  query.owner = undefined
  search()
}

async function loadCustomerOptions() {
  try {
    const res: any = await customerApi.getCustomerDropdown()
    customerOptions.value = (res?.data || []).map((customer: any) => ({
      customerId: Number(customer.customerId),
      customerName: customer.customerName,
    }))
  } catch {
    /* 客户下拉失败不阻塞列表筛选 */
  }
}

function openSpec(row: Pick<ProductVo, 'productId'>, readOnly = true) {
  specDrawer.value?.open(Number(row.productId), undefined, { readOnly })
}

// 兼容原有带 productId 的作业规范链接。
onMounted(() => {
  load()
  loadCustomerOptions()
  const id = Number(route.query.productId || 0)
  if (id) specDrawer.value?.open(id)
})
</script>

<style scoped>
.product-spec-page {
  padding: 12px;
}
.search-card {
  margin-bottom: 12px;
}
.transfer-tip {
  margin: 0 0 10px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.status-unknown,
.muted {
  color: var(--el-text-color-placeholder);
}
.version-count {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
