<template>
  <div class="route-item-icon-editor">
    <el-divider content-position="left">工序明细（拖拽图标到表格添加工序）</el-divider>

    <!-- 大类 Tabs（2026-08-12：与打样平台一致，印刷工序独立表格） -->
    <el-tabs v-model="majorCategoryTab">
      <el-tab-pane label="🛠 冲型组装" name="ASSEMBLY">
        <!-- 上方：图标选择区（Tabs + 拖拽源） -->
        <div class="icon-selector-area">
          <div class="selector-toolbar">
            <el-input
              v-model="searchKeyword"
              placeholder="搜索工序名称/编码..."
              clearable
              size="small"
              style="width: 240px"
            >
              <template #prefix>
                <el-icon><Search /></el-icon>
              </template>
            </el-input>
          </div>
          <el-tabs v-model="activeTab" type="border-card">
            <el-tab-pane
              v-for="group in groupedProcesses"
              :key="group.key"
              :label="group.label"
              :name="group.key"
            >
              <div class="icon-grid">
                <div
                  v-for="process in group.options"
                  :key="process.processId"
                  class="icon-item"
                  draggable="true"
                  @dragstart="handleDragStart($event, process)"
                  @dragend="clearDragState"
                  @click="addToNewGroup(process)"
                >
                  <SvgIcon v-if="process.icon" :name="process.icon" :size="32" />
                  <span class="icon-name">{{ process.processName }}</span>
                </div>
              </div>
              <el-empty
                v-if="group.options.length === 0"
                description="该分类下暂无工序"
                :image-size="60"
              />
            </el-tab-pane>
          </el-tabs>
        </div>

        <!-- 下方：组合工序表格（拖拽目标）-->
        <el-tabs v-model="assemblyActiveTab" type="border-card">
          <el-tab-pane
            v-for="tab in ASSEMBLY_TABS"
            :key="tab.value"
            :name="tab.value"
            :label="`${tab.label}（${assemblyGroupsByTab(tab.value).length}）`"
          >
            <div
              class="table-drop-zone"
              @dragover.prevent="handleDragOver"
              @dragleave="handleDragLeave"
              @drop="handleDropOnTable"
              :class="{ 'drag-over': isDragOverTable }"
            >
              <el-table
                :ref="(el: any) => (assemblyTableRefs[tab.value] = el)"
                :data="assemblyGroupsByTab(tab.value)"
                border
                stripe
                style="width: 100%"
                max-height="500"
                @dragover.prevent="handleDragOver"
                @drop="handleDropOnTable"
              >
                <!-- 空数据时显示拖拽提示 -->
                <template #empty>
                  <div
                    class="drop-zone-empty"
                    @dragover.prevent="handleDragOver"
                    @drop="handleDropOnTable"
                  >
                    <el-empty description="拖拽图标到此处新增组合" :image-size="80" />
                  </div>
                </template>
                <el-table-column type="index" label="序号" width="60" align="center" />

                <el-table-column label="组合工序" min-width="280">
                  <template #default="scope">
                    <div
                      class="group-items"
                      @dragover.prevent="handleDragOverGroup($event, groupIndex(scope.row))"
                      @drop="handleDropOnGroup($event, groupIndex(scope.row))"
                      :class="{
                        'drag-over': dragOverGroupIndex === groupIndex(scope.row),
                        'is-modern': modernOperation,
                      }"
                    >
                      <template v-if="modernOperation">
                        <ProcessOperation
                          :items="toOperationItems(scope.row.items)"
                          :group-key="groupIndex(scope.row)"
                          :sync-token="groupSyncToken[groupIndex(scope.row)] ?? 0"
                          draggable
                          editable
                          @items-reordered="handleItemsReordered"
                          @item-added="handleItemAdded"
                          @item-removed="handleItemRemoved"
                          @update:work-instruction="
                            (itemIndex: number, value: string) =>
                              onUpdateWorkInstruction(
                                groupIndex(scope.row),
                                scope.row.items[itemIndex],
                                value
                              )
                          "
                          @remove="
                            (itemIndex: number) =>
                              removeItemFromGroup(groupIndex(scope.row), itemIndex)
                          "
                        />
                      </template>
                      <div
                        v-else
                        v-for="(item, itemIndex) in scope.row.items"
                        :key="item.itemId ?? `${item.processId}_${itemIndex}`"
                        class="group-item-row"
                      >
                        <EngineeringRoutingItem
                          mode="edit"
                          :item="item"
                          @remove="removeItemFromGroup(groupIndex(scope.row), Number(itemIndex))"
                        />
                      </div>
                      <span class="drop-hint">拖拽图标到此处加入组</span>
                    </div>
                  </template>
                </el-table-column>

                <el-table-column label="作业说明" width="220">
                  <template #default="{ row }">
                    <div class="work-instruction-cell">
                      <el-input
                        v-for="(item, itemIndex) in row.items"
                        :key="item.itemId ?? itemIndex"
                        v-model="item.workInstruction"
                        size="small"
                        maxlength="500"
                        placeholder="如：冲窗口灯孔"
                        @input="syncToParent"
                      />
                    </div>
                  </template>
                </el-table-column>

                <el-table-column label="备注" width="280">
                  <template #default="scope">
                    <RouteRemarkAutocomplete
                      v-model="scope.row.remark"
                      :process-category="scope.row.processCategory"
                      :process-ids="remarkProcessIds(scope.row)"
                      @update:model-value="syncToParent"
                    />
                  </template>
                </el-table-column>

                <el-table-column label="工艺参数" min-width="200">
                  <template #default="scope">
                    <el-input
                      v-model="scope.row.customProcessParams"
                      size="small"
                      :placeholder="printParamsHint(scope.row)"
                      @input="syncToParent"
                    />
                  </template>
                </el-table-column>

                <el-table-column label="总人工工时" width="120" align="center">
                  <template #default="scope">
                    <el-input-number
                      v-model="scope.row.totalLaborHours"
                      :min="0"
                      :precision="2"
                      :step="0.1"
                      size="small"
                      controls-position="right"
                      style="width: 100px"
                      @change="
                        (val: number | undefined) =>
                          handleGroupTotalChange(groupIndex(scope.row), 'labor', val)
                      "
                    />
                  </template>
                </el-table-column>

                <el-table-column label="总机器工时" width="120" align="center">
                  <template #default="scope">
                    <el-input-number
                      v-model="scope.row.totalMachineHours"
                      :min="0"
                      :precision="2"
                      :step="0.1"
                      size="small"
                      controls-position="right"
                      style="width: 100px"
                      @change="
                        (val: number | undefined) =>
                          handleGroupTotalChange(groupIndex(scope.row), 'machine', val)
                      "
                    />
                  </template>
                </el-table-column>

                <el-table-column label="操作" min-width="120" align="center" fixed="right">
                  <template #default="scope">
                    <el-button
                      link
                      type="primary"
                      icon="Top"
                      @click="moveGroupUp(scope.row)"
                      :disabled="scope.$index === 0"
                    />
                    <el-button
                      link
                      type="primary"
                      icon="Bottom"
                      @click="moveGroupDown(scope.row)"
                      :disabled="scope.$index === assemblyGroupsByTab(tab.value).length - 1"
                    />
                    <el-button
                      link
                      type="danger"
                      icon="Delete"
                      @click="removeGroup(groupIndex(scope.row))"
                    />
                  </template>
                </el-table-column>
              </el-table>
              <div
                class="table-bottom-drop-zone"
                @dragover.prevent="handleDragOver"
                @dragleave="handleDragLeave"
                @drop="handleDropOnTable"
                :class="{ 'drag-over': isDragOverTable }"
              >
                <span class="drop-zone-text">+ 拖拽图标到此处新增组合</span>
              </div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </el-tab-pane>

      <!-- 印刷 tab：独立印刷工序表格（2026-08-12，与打样平台一致：按结构 Tabs 分） -->
      <el-tab-pane label="🖨️ 印刷" name="PRINT">
        <div class="print-area">
          <div
            class="print-toolbar"
            style="
              display: flex;
              justify-content: space-between;
              align-items: center;
              margin-bottom: 8px;
            "
          >
            <span class="print-desc"
              >每行一道印刷；可直接录入，或从本产品色版添加。选择时展示生效版本，提交审核时冻结。</span
            >
            <div class="print-buttons">
              <el-button type="primary" size="small" icon="Plus" @click="addPrintRow"
                >新增印刷工序</el-button
              >
              <el-button size="small" icon="Files" @click="openStyleLibrary"
                >从产品色版添加</el-button
              >
            </div>
          </div>
          <div v-if="printIssues.length" class="print-issues" aria-label="印刷工序待处理项">
            <details>
              <summary>
                {{ new Set(printIssues.map((issue) => issue.row)).size }}道印刷工序待处理 ·
                {{ printIssues.length }}项 <small>未关联色版可先存草稿</small>
              </summary>
              <button
                v-for="(issue, index) in printIssues"
                :key="index"
                type="button"
                @click="focusPrintRow(issue.row)"
              >
                {{ printIssueLabel(issue.row) }}：{{ issue.message }}
              </button>
            </details>
          </div>
          <el-tabs v-model="printActiveTab" type="border-card">
            <el-tab-pane
              v-for="tab in PRINT_TABS"
              :key="tab.value"
              :name="tab.value"
              :label="`${tab.label}（${filteredPrintRows(tab.value).length}）`"
            >
              <el-table
                :ref="(el: any) => (printTableRefs[tab.value] = el)"
                :data="filteredPrintRows(tab.value)"
                :row-class-name="
                  ({ row }: any) =>
                    row === focusedPrintRow ||
                    (row.itemId != null && row.itemId === focusedPrintRow?.itemId)
                      ? 'print-focused-row'
                      : ''
                "
                class="compact-print-table"
                size="small"
                border
                stripe
                style="width: 100%"
              >
                <el-table-column label="顺序" width="56" align="center">
                  <template #default="{ $index }"
                    ><span class="print-drag-handle" title="拖动调整顺序">⋮⋮</span>
                    {{ $index + 1 }}</template
                  >
                </el-table-column>
                <el-table-column label="预览" width="76" align="center">
                  <template #default="{ row }"
                    ><FilmStylePreview
                      :style-id="boundStyleId(row.filmStyleJson)"
                      :snapshot="row.filmVersionJson || row.filmStyleJson"
                      :frozen="!!row.filmVersionId"
                  /></template>
                </el-table-column>
                <el-table-column label="工序 / 色版" min-width="270">
                  <template #default="{ row }">
                    <el-input
                      v-model="row.processName"
                      size="small"
                      placeholder="如：丝印/移印/网印"
                      aria-label="名称"
                      :class="{ 'print-invalid': !row.processName?.trim() }"
                      :disabled="isStyleLibraryRow(row)"
                      @change="onPrintNameChange(row)"
                    />
                    <PrintChainSelector
                      :film-id="row.filmId"
                      :film-style-json="row.filmStyleJson"
                      :requirements="row.printRequirements"
                      :process-name="row.processName"
                      :product-id="productId"
                      :film-version-id="row.filmVersionId"
                      :film-version-no="row.filmVersionNo"
                      :effective-version-no="getPrintEffectiveVersion(row)"
                      :existing-style-ids="existingBoundStyleIds"
                      :legacy-label="
                        [row.artworkNo, row.artworkVersionNo].filter(Boolean).join(' / ')
                      "
                      @select="(style) => replacePrintStyle(row, style)"
                      @change="(patch) => onFilmBindingChange(row, patch)"
                    />
                    <small v-if="isStyleLibraryRow(row)" class="source-label">来源：产品色版</small>
                  </template>
                </el-table-column>
                <el-table-column label="印刷方向" width="110">
                  <template #default="{ row }"
                    ><el-select
                      :model-value="getPrintDirection(row)"
                      size="small"
                      clearable
                      placeholder="正印 / 反印"
                      :disabled="isStyleLibraryRow(row)"
                      @update:model-value="(value) => setPrintDirection(row, value)"
                      ><el-option label="正印" value="正印" /><el-option
                        label="反印"
                        value="反印" /></el-select
                  ></template>
                </el-table-column>
                <el-table-column label="色号" min-width="155">
                  <template #default="{ row }"
                    ><ColorCodePicker
                      :model-value="getPrintColor(row)"
                      :disabled="isStyleLibraryRow(row)"
                      size="small"
                      placeholder="选择色号"
                      @update:model-value="(value: string) => setPrintColor(row, value)"
                  /></template>
                </el-table-column>
                <el-table-column label="目数" width="110">
                  <template #default="{ row }"
                    ><el-input-number
                      :model-value="getPrintMesh(row)"
                      :min="0"
                      :max="10000"
                      size="small"
                      controls-position="right"
                      style="width: 100%"
                      :disabled="isStyleLibraryRow(row)"
                      @update:model-value="(value: number | undefined) => setPrintMesh(row, value)"
                  /></template>
                </el-table-column>
                <el-table-column label="印刷说明" min-width="180">
                  <template #default="{ row }"
                    ><el-button
                      link
                      type="primary"
                      class="print-summary"
                      :title="printSummary(row)"
                      @click="openPrintDescription(row)"
                      >{{ printSummary(row) }}</el-button
                    ></template
                  >
                </el-table-column>
                <el-table-column label="操作" width="140" fixed="right" align="center">
                  <template #default="{ row }">
                    <el-button size="small" link type="primary" @click="openPrintEdit(row)"
                      >编辑</el-button
                    >
                    <el-dropdown
                      trigger="click"
                      @command="(command) => onPrintCommand(row, command)"
                      ><el-button size="small" link>更多</el-button
                      ><template #dropdown
                        ><el-dropdown-menu
                          ><el-dropdown-item command="details">关联资料 / 固定要求</el-dropdown-item
                          ><el-dropdown-item command="attachment">附件</el-dropdown-item
                          ><el-dropdown-item command="up" :disabled="isFirstPrint(row)"
                            >上移</el-dropdown-item
                          ><el-dropdown-item command="down" :disabled="isLastPrint(row)"
                            >下移</el-dropdown-item
                          ><el-dropdown-item command="delete" divided
                            >删除工序</el-dropdown-item
                          ></el-dropdown-menu
                        ></template
                      ></el-dropdown
                    >
                  </template>
                </el-table-column>
              </el-table>
              <div
                v-if="!filteredPrintRows(tab.value).length"
                style="text-align: center; color: #c0c4cc; padding: 16px 0; font-size: 13px"
              >
                暂无印刷工序，点击右上角【新增印刷工序】录入
              </div>
            </el-tab-pane>
          </el-tabs>
        </div>
      </el-tab-pane>
    </el-tabs>

    <FilmStylePickerDialog
      v-model="styleLibraryVisible"
      purpose="route"
      :selected-ids="existingBoundStyleIds"
      :product-id="productId"
      @pick="onStyleLibraryPick"
    />
    <FilmPrintDescriptionDialog
      v-model="descriptionVisible"
      :title="`印刷说明 · ${descriptionRow?.processName || '未命名工序'}`"
      :print-method="descriptionRow ? getPrintMethod(descriptionRow) : ''"
      :print-options="descriptionRow ? getPrintOptions(descriptionRow) : ''"
      :note="descriptionRow?.remark"
      :disabled="descriptionRow ? isStyleLibraryRow(descriptionRow) : false"
      note-placeholder="填写当前印刷工序备注"
      save-hint="确定后回填当前工序；取消保留原值，随整条工艺路线统一保存。"
      confirm-text="确定"
      @save="savePrintDescription"
    />
    <el-dialog
      v-model="printEditVisible"
      :title="`编辑印刷工序 · ${editingPrintRow?.processName || '未命名工序'}`"
      width="min(500px,94vw)"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
    >
      <el-form label-width="115px" size="small">
        <el-form-item label="人工工时(h)"
          ><el-input-number
            v-model="printEditDraft.customLaborHours"
            :min="0"
            :precision="2"
            :step="0.1"
            controls-position="right"
        /></el-form-item>
        <el-form-item label="机器工时(h)"
          ><el-input-number
            v-model="printEditDraft.customMachineHours"
            :min="0"
            :precision="2"
            :step="0.1"
            controls-position="right"
        /></el-form-item>
        <el-form-item label="备注"
          ><el-input
            v-model="printEditDraft.remark"
            type="textarea"
            :rows="3"
            maxlength="100"
            :disabled="editingPrintRow ? isStyleLibraryRow(editingPrintRow) : false"
        /></el-form-item>
      </el-form>
      <p class="print-desc">确定后回填当前行，随整条工艺路线统一保存。</p>
      <template #footer
        ><el-button @click="printEditVisible = false">取消</el-button
        ><el-button type="primary" @click="savePrintEdit">确定</el-button></template
      >
    </el-dialog>
    <PrintPlateDetails
      v-if="detailRow"
      ref="printDetailsRef"
      :row="detailRow"
      :read-only="false"
      :show-styles="false"
      :show-trigger="false"
      @update:requirements="updateDetailRequirements"
    />
    <StyleFormDialog
      v-if="attachmentRow"
      ref="styleAttachmentRef"
      image-only
      @saved="onStyleAttachmentSaved"
    />

    <!-- 作业说明弹窗：仅新增带作业说明的工序时使用；图标点击默认不弹层 -->
    <el-dialog v-model="indexDialogVisible" title="填写作业说明" width="380px" append-to-body>
      <div style="font-size: 13px; color: #606266; margin-bottom: 12px">
        工序 <b>{{ indexDialogProcessName }}</b> 需要作业说明，请填写：
      </div>
      <el-input
        v-model="instructionDialogValue"
        maxlength="500"
        clearable
        placeholder="如：冲窗口灯孔、线路外形"
      />
      <template #footer>
        <el-button @click="indexDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!instructionDialogValue.trim()" @click="confirmPrompt"
          >确定</el-button
        >
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import PrintChainSelector from './PrintChainSelector.vue'
import FilmStylePickerDialog from '@/views/film-center/components/FilmStylePickerDialog.vue'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import FilmPrintDescriptionDialog from '@/views/film-center/components/FilmPrintDescriptionDialog.vue'
import FilmStylePreview from '@/components/printing/FilmStylePreview.vue'
import { printMethodText, readPrintRequirements } from '@/utils/printRequirements'
import {
  boundStyleId,
  buildChainFields,
  buildStylePrintFields,
  snapshotStyles,
  parseChainSnapshot,
} from './printChain'
import { h, ref, reactive, computed, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import Sortable from 'sortablejs'
import RouteRemarkAutocomplete from './RouteRemarkAutocomplete.vue'
import { moveWithinSubset, reorderSubset } from './routePrintOrder'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import PrintPlateDetails from '@/components/printing/PrintPlateDetails.vue'
import StyleFormDialog from '@/views/product/film/model/components/StyleFormDialog.vue'
import { filmModelApi, type FilmStyleLibraryRow } from '@/api/product/film'
import { StyleStatusEnum } from '@/enums/product/film'
import type { PrintSearchRow } from '@/api/engineering/printingSearch'
import type { StandardProcessOption } from '@/types/product'
import type { EngineeringRoutingItemVO } from '@/types/product/routing'
import { ProcessCategoryEnum } from '@/enums/product'
import {
  ROUTE_STRUCTURE_TABS,
  groupProcessesByCategory,
  routeStructureTabValue,
} from './routeProcessTabs'
import EngineeringRoutingItem from '@/components/product/EngineeringRoutingItem.vue'
import ProcessOperation from '@/components/ProcessOperation/index.vue'
import type { ProcessOperationItem } from '@/components/ProcessOperation/types'

// ==================== 类型定义 ====================

/** 组合工序 */
interface RouteItemGroup {
  groupOrder: number
  items: EngineeringRoutingItemVO[]
  /** 回填的真实父工序，保留其ID和自身字段，不能借用第一个子项的ID。 */
  parentItem?: EngineeringRoutingItemVO
  totalLaborHours: number
  totalMachineHours: number
  remark: string
  /** 工序类别（字典表 process_category） */
  processCategory?: string
}

// ==================== Props & Emits ====================

const props = defineProps<{
  modelValue: EngineeringRoutingItemVO[]
  standardProcesses: StandardProcessOption[]
  modernOperation?: boolean
  /** 当前产品，用于样式链按产品过滤（任务码 dev-20261203-020）。 */
  productId?: number | null
}>()

const modernOperation = computed(() => props.modernOperation === true)

function remarkProcessIds(group: RouteItemGroup): number[] {
  return group.items.map((item) => item.processId).filter((id): id is number => id != null)
}

function toOperationItems(items: EngineeringRoutingItemVO[]): ProcessOperationItem[] {
  return items.map((item, index) => ({
    key: item.itemId ?? `${item.processId}_${index}`,
    icon: item.icon,
    processName: item.processName,
    indexNumber: item.hasIndex === 1 ? item.indexNumber : null,
    hasIndex: item.hasIndex,
    hasWorkInstruction: item.hasWorkInstruction,
    workInstruction: (item as EngineeringRoutingItemVO & { workInstruction?: string })
      .workInstruction,
  }))
}

const emit = defineEmits<{
  'update:modelValue': [items: EngineeringRoutingItemVO[]]
}>()

// ==================== 状态 ====================

/** 搜索关键字（按名称/编码过滤图标） */
const searchKeyword = ref('')

// ==================== 印刷工序（2026-08-12：独立表格，与打样平台一致） ====================
/** 大类 Tab：ASSEMBLY冲型组装 / PRINT印刷 */
const majorCategoryTab = ref<'ASSEMBLY' | 'PRINT'>('ASSEMBLY')
/** 印刷工序行（majorCategory=PRINT，参数存 customProcessParams JSON） */
const printRows = ref<EngineeringRoutingItemVO[]>([])
const detailRow = ref<EngineeringRoutingItemVO | null>(null)
const printDetailsRef = ref<InstanceType<typeof PrintPlateDetails>>()
const styleAttachmentRef = ref<InstanceType<typeof StyleFormDialog>>()
const attachmentRow = ref<EngineeringRoutingItemVO | null>(null)

async function openPrintDetails(row: EngineeringRoutingItemVO) {
  detailRow.value = row
  await nextTick()
  printDetailsRef.value?.open()
}
function updateDetailRequirements(value: string) {
  if (!detailRow.value) return
  detailRow.value.printRequirements = value
  syncToParent()
}
async function openStyleAttachment(row: EngineeringRoutingItemVO) {
  const styleId = boundStyleId(row.filmStyleJson)
  if (!styleId) return ElMessage.warning('请先保存工艺路线，生成菲林样式后再上传图片')
  try {
    const response = await filmModelApi.styleDetail(styleId)
    if (response.data?.status !== StyleStatusEnum.DRAFT.value)
      return ElMessage.warning('样式已启用或停用，图片已锁定；请复制新样式后维护')
    attachmentRow.value = row
    await nextTick()
    await styleAttachmentRef.value?.openEdit({ styleId })
  } catch (error: any) {
    ElMessage.error(error?.message || '样式加载失败')
  }
}
function onStyleAttachmentSaved(style: any) {
  if (
    !attachmentRow.value ||
    boundStyleId(attachmentRow.value.filmStyleJson) !== Number(style.styleId)
  )
    return
  const snapshot = JSON.parse(attachmentRow.value.filmStyleJson || '{}')
  if (snapshot.model === 'ROUTE_DRAFT' && snapshot.styles?.length === 1) {
    snapshot.styles[0] = {
      ...snapshot.styles[0],
      name: style.name,
      colorNo: style.colorNo,
      inkColor: style.colorNo,
      revision: style.revision,
      imageFileId: style.imageFileId,
    }
    attachmentRow.value.filmStyleJson = JSON.stringify(snapshot)
    attachmentRow.value.processName = style.name
    setPrintColor(attachmentRow.value, style.colorNo || '')
  }
  attachmentRow.value = null
}

/** 印刷子结构 Tabs（业务上印刷按结构分：面板/上线/下线/未分类，与打样一致，2026-08-12） */
const PRINT_TABS = ROUTE_STRUCTURE_TABS
const printActiveTab = ref('PANEL')
/** 印刷表格实例：按子结构 tab 存一份，供拖拽排序初始化（dev-20261019-015） */
const printTableRefs = reactive<Record<string, any>>({})

const ASSEMBLY_TABS = ROUTE_STRUCTURE_TABS
const assemblyActiveTab = ref('PANEL')

function assemblyGroupsByTab(value: string) {
  return groups.value.filter((group) => routeStructureTabValue(group.processCategory) === value)
}

function groupIndex(group: RouteItemGroup) {
  return groups.value.indexOf(group)
}

function filteredPrintRows(value: string) {
  return printRows.value.filter((row) => routeStructureTabValue(row.processCategory) === value)
}

/** 印刷空行的初始字段；新增与从样式加载共用。 */
function createPrintRow(): any {
  return {
    itemId: generateTempItemId(),
    routingId: 0,
    processOrder: 0,
    customLaborHours: 0,
    customMachineHours: 0,
    customProcessParams: JSON.stringify({
      printName: '',
      colorNo: '',
      printMethod: '',
      printOptions: '',
      mesh: null,
    }),
    description: '',
    createTime: '',
    updateTime: '',
    processId: null,
    processCode: '',
    processName: '',
    processType: '',
    processTypeName: '',
    processTypeTagType: '',
    processCategory: printActiveTab.value,
    processCategoryName: '',
    processCategoryTagType: '',
    standardLaborHours: 0,
    standardMachineHours: 0,
    processParamTemplate: '',
    skillRequirement: '',
    equipmentType: '',
    qualityStandard: '',
    isEnabled: 1,
    isEnabledName: '启用',
    isEnabledTagType: 'success',
    displayOrder: 0,
    icon: '',
    hasIndex: 0,
    indexNumber: null,
  }
}

/** 新增印刷空行（归属当前子结构 tab） */
function addPrintRow() {
  printRows.value.push(createPrintRow())
  syncToParent()
}

const existingBoundStyleIds = computed(() =>
  printRows.value.map((row) => boundStyleId(row.filmStyleJson)).filter((id) => id > 0)
)
const STYLE_LIBRARY_SOURCE = 'STYLE_LIBRARY'
const styleLibraryVisible = ref(false)
function openStyleLibrary() {
  if (!props.productId) return ElMessage.warning('请先选择产品后再从产品色版添加')
  styleLibraryVisible.value = true
}
function routeStyleSelectable(style: FilmStyleLibraryRow) {
  return (
    Number(style.productId) === Number(props.productId) &&
    style.status === StyleStatusEnum.ACTIVE.value &&
    Number(style.effectiveVersionId) > 0 &&
    Number(style.effectiveVersionNo) > 0
  )
}
async function onStyleLibraryPick(styles: FilmStyleLibraryRow[]) {
  let added = 0,
    skipped = 0
  for (const style of styles) {
    if (
      !routeStyleSelectable(style) ||
      existingBoundStyleIds.value.includes(Number(style.styleId))
    ) {
      skipped++
      continue
    }
    const row = createPrintRow()
    applySelectedStyle(row, style)
    printRows.value.push(row)
    added++
  }
  if (added) syncToParent()
  ElMessage[added ? 'success' : 'warning'](
    `已加入 ${added} 道印刷工序${skipped ? `，跳过 ${skipped} 项（不可选或已添加）` : ''}`
  )
}
function applySelectedStyle(row: any, style: FilmStyleLibraryRow) {
  const oldStyle = snapshotStyles(row.filmStyleJson)[0]
  const fields = buildChainFields(
    style,
    row.printRequirements,
    row.processName,
    oldStyle?.name || oldStyle?.styleNo
  )
  if (!fields) return
  Object.assign(row, fields)
  // 换绑后旧冻结身份不再有效；提交时仍由原后端规则重新冻结。
  row.filmVersionId = null
  row.filmVersionNo = null
  row.filmVersionJson = null
  clearLegacyResourceText(row)
  const values = buildStylePrintFields(style)
  setPrintParam(row, 'printName', row.processName || '')
  setPrintParam(row, 'colorNo', style.colorNo || '')
  setPrintParam(row, 'printMethod', values.printMethod)
  setPrintParam(row, 'printOptions', values.printOptions)
  setPrintParam(row, 'mesh', values.mesh ?? null)
  setPrintParam(row, 'effectiveVersionNo', values.effectiveVersionNo ?? null)
  setPrintParam(row, 'styleSource', STYLE_LIBRARY_SOURCE)
  if (!row.remark) row.remark = values.remark
}
async function replacePrintStyle(row: any, style: FilmStyleLibraryRow) {
  if (
    !routeStyleSelectable(style) ||
    printRows.value.some(
      (other) => other !== row && boundStyleId(other.filmStyleJson) === Number(style.styleId)
    )
  )
    return ElMessage.warning('该色版不可选或已添加，请重新选择')
  const product = props.productId
  const old = snapshotStyles(row.filmStyleJson)[0]
  const values = buildStylePrintFields(style)
  const nextName =
    buildChainFields(style, row.printRequirements, row.processName, old?.name || old?.styleNo)
      ?.processName ?? row.processName
  const changes = [
    ['名称', row.processName, nextName],
    ['色号', getPrintColor(row), style.colorNo],
    [
      '印刷方向',
      getPrintDirection(row),
      readPrintRequirements(values.printOptions, values.printMethod).direction,
    ],
    ['目数', getPrintMesh(row), values.mesh],
    [
      '生效版本',
      row.filmVersionNo || getPrintEffectiveVersion(row) || '',
      style.effectiveVersionNo,
    ],
    ['印刷方式', printMethodText(getPrintMethod(row)), printMethodText(values.printMethod)],
    [
      '工艺要求',
      readPrintRequirements(getPrintOptions(row), getPrintMethod(row)).tags.join('、'),
      readPrintRequirements(values.printOptions, values.printMethod).tags.join('、'),
    ],
  ].filter(
    ([, before, after]) =>
      before != null && String(before).trim() && String(before) !== String(after ?? '')
  )
  if (Number(old?.styleId) === Number(style.styleId) && !changes.length) return
  if (
    changes.length ||
    (boundStyleId(row.filmStyleJson) && Number(old?.styleId) !== Number(style.styleId))
  ) {
    try {
      await ElMessageBox.confirm(
        h('div', [
          h(
            'p',
            `关联：${old?.styleNo || '手工录入'} → ${style.styleNo}；手填工序名称、工时、已有备注和固定要求保留。`
          ),
          ...changes.map(([label, before, after]) =>
            h('p', `${label}：${before} → ${after || '空'}`)
          ),
        ]),
        '确认色版资料差异',
        { confirmButtonText: '确认关联', cancelButtonText: '取消', type: 'warning' }
      )
    } catch (cause) {
      if (cause === 'cancel' || cause === 'close') return
      throw cause
    }
  }
  if (props.productId !== product || !printRows.value.includes(row)) return
  applySelectedStyle(row, style)
  syncToParent()
}

const descriptionVisible = ref(false)
const descriptionRow = ref<any>(null)
function printSummary(row: any) {
  const requirements = readPrintRequirements(getPrintOptions(row), getPrintMethod(row))
  return (
    [printMethodText(getPrintMethod(row)), requirements.tags.join('、'), row.remark]
      .filter(Boolean)
      .join(' · ') || '设置'
  )
}
function openPrintDescription(row: any) {
  descriptionRow.value = row
  descriptionVisible.value = true
}
function savePrintDescription(value: { printMethod: string; printOptions: string; note: string }) {
  const row = descriptionRow.value
  if (!row || !printRows.value.includes(row) || isStyleLibraryRow(row)) return
  setPrintParam(row, 'printMethod', value.printMethod)
  setPrintParam(row, 'printOptions', value.printOptions)
  row.remark = value.note
  syncToParent()
}
function getPrintDirection(row: any) {
  return readPrintRequirements(getPrintOptions(row), getPrintMethod(row)).direction
}
function setPrintDirection(row: any, value: string | null | undefined) {
  const requirements = readPrintRequirements(getPrintOptions(row), getPrintMethod(row))
  setPrintParam(
    row,
    'printOptions',
    JSON.stringify({ direction: value || '', tags: requirements.tags })
  )
  if (['正印', '反印'].includes(getPrintMethod(row))) setPrintParam(row, 'printMethod', '')
  syncToParent()
}
const printEditVisible = ref(false)
const editingPrintRow = ref<any>(null)
const printEditDraft = reactive({
  customLaborHours: 0 as number | undefined,
  customMachineHours: 0 as number | undefined,
  remark: '',
})
function openPrintEdit(row: any) {
  editingPrintRow.value = row
  Object.assign(printEditDraft, {
    customLaborHours: row.customLaborHours,
    customMachineHours: row.customMachineHours,
    remark: row.remark || '',
  })
  printEditVisible.value = true
}
function savePrintEdit() {
  const row = editingPrintRow.value
  if (!row || !printRows.value.includes(row)) return
  row.customLaborHours = printEditDraft.customLaborHours
  row.customMachineHours = printEditDraft.customMachineHours
  if (!isStyleLibraryRow(row)) row.remark = printEditDraft.remark
  printEditVisible.value = false
  syncToParent()
}
function onPrintCommand(row: any, command: string) {
  if (command === 'details') void openPrintDetails(row)
  else if (command === 'attachment') void openStyleAttachment(row)
  else if (command === 'up') movePrintRow(row, -1)
  else if (command === 'down') movePrintRow(row, 1)
  else if (command === 'delete') removePrintRow(row)
}
const focusedPrintRow = ref<any>(null)
const serverPrintIssue = ref('')
const printIssues = computed(() => {
  const issues: { row: EngineeringRoutingItemVO; message: string }[] = []
  for (const row of printRows.value) {
    if (!row.processName?.trim()) issues.push({ row, message: '请填写印刷名称' })
    if (
      !boundStyleId(row.filmStyleJson) ||
      parseChainSnapshot(row.filmStyleJson)?.model === 'ROUTE_DRAFT'
    )
      issues.push({ row, message: '待关联正式色版（可先存草稿，提交审核前补齐）' })
  }
  if (serverPrintIssue.value && printRows.value.length)
    issues.unshift({
      row:
        printRows.value.find(
          (row) => row.processName && serverPrintIssue.value.includes(row.processName)
        ) || printRows.value[0],
      message: serverPrintIssue.value,
    })
  return issues
})
function printIssueLabel(row: EngineeringRoutingItemVO) {
  const category = routeStructureTabValue(row.processCategory)
  return `${PRINT_TABS.find((tab) => tab.value === category)?.label || '未分类'} · 第${filteredPrintRows(category).indexOf(row) + 1}道${row.processName ? ` ${row.processName}` : ''}`
}
async function focusPrintRow(row: EngineeringRoutingItemVO) {
  majorCategoryTab.value = 'PRINT'
  printActiveTab.value = routeStructureTabValue(row.processCategory)
  focusedPrintRow.value = row
  await nextTick()
  const index = filteredPrintRows(printActiveTab.value).indexOf(row)
  const element = printTableRefs[printActiveTab.value]?.$el?.querySelectorAll(
    '.el-table__body tbody tr'
  )[index] as HTMLElement | undefined
  element?.scrollIntoView?.({ block: 'center', behavior: 'smooth' })
  element?.querySelector('input')?.focus()
}
function focusPrintIssue(message = '') {
  serverPrintIssue.value = message
  majorCategoryTab.value = 'PRINT'
  const issue = printIssues.value[0]
  if (issue) void focusPrintRow(issue.row)
}

/** 印刷参数读取/写入（customProcessParams JSON） */
function getPrintParam(row: any, key: string): string {
  try {
    const o = JSON.parse(row.customProcessParams || '{}')
    return o[key] || ''
  } catch {
    return ''
  }
}
function setPrintParam(row: any, key: string, val: string | number | null) {
  try {
    const o = JSON.parse(row.customProcessParams || '{}')
    o[key] = val
    row.customProcessParams = JSON.stringify(o)
  } catch {
    row.customProcessParams = JSON.stringify({ [key]: val })
  }
}

function getPrintColor(row: any): string {
  const styles = JSON.parse(row.printRequirements || '{}').styles || []
  return styles.length === 1
    ? Object.prototype.hasOwnProperty.call(styles[0], 'inkColor')
      ? String(styles[0].inkColor ?? '')
      : getPrintParam(row, 'colorNo')
    : getPrintParam(row, 'colorNo')
}
function setPrintColor(row: any, value: string) {
  const requirements = JSON.parse(row.printRequirements || '{}')
  if (requirements.styles?.length === 1) {
    requirements.styles[0].inkColor = value
    row.printRequirements = JSON.stringify(requirements)
  } else setPrintParam(row, 'colorNo', value)
  syncToParent()
}

function getPrintMethod(row: any): string {
  return getPrintParam(row, 'printMethod')
}
function getPrintOptions(row: any): string {
  return getPrintParam(row, 'printOptions')
}
function getPrintMesh(row: any): number | undefined {
  const raw = getPrintParam(row, 'mesh')
  if (raw === '') return undefined
  const value = Number(raw)
  return Number.isFinite(value) ? value : undefined
}
function getPrintEffectiveVersion(row: any): number {
  const value = Number(getPrintParam(row, 'effectiveVersionNo'))
  return Number.isFinite(value) && value > 0 ? value : 0
}
function isStyleLibraryRow(row: any): boolean {
  return getPrintParam(row, 'styleSource') === STYLE_LIBRARY_SOURCE
}
function onPrintNameChange(row: any) {
  setPrintParam(row, 'printName', row.processName || '')
  syncToParent()
}
function setPrintMesh(row: any, value: number | undefined) {
  setPrintParam(row, 'mesh', value == null ? null : value)
  syncToParent()
}

function onFilmBindingChange(row: any, patch: any) {
  const color = getPrintColor(row)
  Object.assign(row, patch)
  if (Object.prototype.hasOwnProperty.call(patch, 'filmId')) {
    clearLegacyResourceText(row)
    if (!patch.filmId) setPrintParam(row, 'colorNo', color)
    setPrintParam(row, 'styleSource', null)
    setPrintParam(row, 'effectiveVersionNo', null)
    row.filmVersionId = null
    row.filmVersionNo = null
    row.filmVersionJson = null
  }
  syncToParent()
}
function clearLegacyResourceText(row: any) {
  try {
    const params = JSON.parse(row.customProcessParams || '{}')
    delete params.filmNo
    delete params.screenNo
    delete params.plateNo
    row.customProcessParams = JSON.stringify(params)
  } catch {
    /* 无法解析的旧参数保留，避免丢失其他工序内容。 */
  }
}
function isFirstPrint(row: any) {
  return filteredPrintRows(routeStructureTabValue(row.processCategory)).indexOf(row) <= 0
}
function isLastPrint(row: any) {
  const subset = filteredPrintRows(routeStructureTabValue(row.processCategory))
  return subset.indexOf(row) >= subset.length - 1
}
function movePrintRow(row: any, dir: number) {
  const subset = filteredPrintRows(routeStructureTabValue(row.processCategory))
  const index = subset.indexOf(row)
  printRows.value = reorderSubset(
    printRows.value,
    subset,
    moveWithinSubset(subset, index, index + dir)
  )
  syncToParent()
}
function removePrintRow(row: any) {
  printRows.value.splice(printRows.value.indexOf(row), 1)
  syncToParent()
}

// ==================== 印刷工序拖拽排序（dev-20261019-015） ====================
let printSortable: Sortable | null = null
let printSortableKey = ''
let printSortableDisposed = false

function destroyPrintSortable() {
  if (printSortable) {
    printSortable.destroy()
    printSortable = null
  }
  printSortableKey = ''
}

/** 给当前子结构 tab 的表格挂 Sortable：只在同一子集内换序，槽位不动 */
function initPrintSortable(value: string) {
  if (printSortableDisposed) return
  const table = printTableRefs[value]
  const el = table?.$el?.querySelector('.el-table__body-wrapper tbody') as HTMLElement | null
  if (!el) {
    setTimeout(() => {
      if (
        !printSortableDisposed &&
        majorCategoryTab.value === 'PRINT' &&
        printActiveTab.value === value
      ) {
        initPrintSortable(value)
      }
    }, 200)
    return
  }
  if (printSortableKey === value && printSortable) return
  destroyPrintSortable()
  printSortableKey = value
  printSortable = Sortable.create(el, {
    handle: '.print-drag-handle',
    animation: 150,
    ghostClass: 'print-sortable-ghost',
    onEnd: (evt) => {
      const { oldIndex, newIndex } = evt
      if (oldIndex == null || newIndex == null || oldIndex === newIndex) return
      const subset = filteredPrintRows(value)
      const ordered = moveWithinSubset(subset, oldIndex, newIndex)
      printRows.value = reorderSubset(printRows.value, subset, ordered)
      syncToParent()
    },
  })
}

// 切大类/切子结构时重挂到对应表格；离开印刷 tab 时销毁，避免实例残留
watch([majorCategoryTab, printActiveTab], ([major, tab]) => {
  if (major !== 'PRINT') {
    destroyPrintSortable()
    return
  }
  nextTick(() => initPrintSortable(tab))
})

onBeforeUnmount(() => {
  printSortableDisposed = true
  destroyPrintSortable()
})

/** 工艺参数列提示 */
function printParamsHint(item: EngineeringRoutingItemVO): string {
  if (!item.customProcessParams) return '工艺参数 JSON（如 {"printName":"丝印","colorNo":"123C"}）'
  try {
    const o = JSON.parse(item.customProcessParams)
    const parts: string[] = []
    if (o.colorNo) parts.push(`色号:${o.colorNo}`)
    if (o.inkNo) parts.push(`油墨:${o.inkNo}`)
    if (o.screenNo) parts.push(`网框:${o.screenNo}`)
    return parts.length ? `🖨️ ${parts.join(' ')}` : item.customProcessParams
  } catch {
    return item.customProcessParams
  }
}

const activeTab = ref('')
const groups = ref<RouteItemGroup[]>([])
const isDragOverTable = ref(false)
const dragOverGroupIndex = ref<number | null>(null)
const groupSyncToken = ref<number[]>([])
const assemblyTableRefs = ref<Record<string, any>>({})
let syncSeq = 0

// 拖拽数据
let draggedProcess: StandardProcessOption | null = null

// ==================== 下标工序弹窗（批次1） ====================
const indexDialogVisible = ref(false)
const instructionDialogValue = ref('')
const indexDialogProcessName = ref('')
let pendingIndexItem: EngineeringRoutingItemVO | null = null

// 仅新增“带作业说明”的工序时提示填写；图标点击不再弹下标数字（dev-20261022-010）
const openInstructionDialog = (item: EngineeringRoutingItemVO) => {
  pendingIndexItem = item
  indexDialogProcessName.value = item.processName || ''
  instructionDialogValue.value = item.workInstruction || ''
  indexDialogVisible.value = true
}

const confirmPrompt = () => {
  if (!pendingIndexItem || !instructionDialogValue.value.trim()) return
  const target = reactive(pendingIndexItem)
  target.workInstruction = instructionDialogValue.value.trim()
  const groupIndex = groups.value.findIndex((group) =>
    group.items.some((item) => item.itemId === target.itemId)
  )
  bumpGroupSyncToken(groupIndex)
  syncToParent()
  indexDialogVisible.value = false
  pendingIndexItem = null
}

const onUpdateWorkInstruction = (
  groupIndex: number,
  item: EngineeringRoutingItemVO,
  value: string
) => {
  ;(item as EngineeringRoutingItemVO & { workInstruction?: string }).workInstruction = value
  bumpGroupSyncToken(groupIndex)
  syncToParent()
}

// 临时 groupId 计数器（用于生成唯一的临时负数ID）
let tempGroupIdCounter = 0

const generateTempItemId = (): number => {
  tempGroupIdCounter++
  return -(Date.now() + tempGroupIdCounter + 100000)
}

// ==================== 计算属性 ====================

// 按工序类别分组的标准工序（固定业务顺序 面板→上线→下线→其他→未分类，支持关键字过滤；2026-08-12 移除类型分组切换）
// 2026-10-19 dev-20261019-014：分组与排序统一走 routeProcessTabs.groupProcessesByCategory，
// 与下方组合工序表格 tab 共用同一份顺序，不再依赖工序数据的到达顺序。
const groupedProcesses = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  const filtered = kw
    ? props.standardProcesses.filter(
        (p) =>
          (p.processName || '').toLowerCase().includes(kw) ||
          (p.processCode || '').toLowerCase().includes(kw)
      )
    : props.standardProcesses
  const result = groupProcessesByCategory(filtered, (p) => p.processCategory)
  // 默认选中第一个tab
  if (result.length > 0 && !activeTab.value) {
    activeTab.value = result[0].key
  }
  return result
})

// ==================== 数据组装 ====================

/**
 * 根据后端返回的 items（含 groupId）重新组装为 groups
 */
const setItemsFromData = (data: EngineeringRoutingItemVO[]) => {
  serverPrintIssue.value = ''
  if (!data.length) focusedPrintRow.value = null
  // 2026-09-05：父子结构优先（父行=工序/children=作业项）；旧平铺数据按 groupId 分组兼容
  const printItems = (data || []).filter((i) => i.majorCategory === 'PRINT')
  const assemblyItems = (data || []).filter((i) => i.majorCategory !== 'PRINT')

  // 印刷行直接进表格（保留参数 JSON）
  printRows.value = printItems.map((i) => ({ ...i }))

  const built: any[] = []
  const hasParentStruct = assemblyItems.some(
    (i) => i.parentId != null || (i.children && i.children.length > 0)
  )

  if (hasParentStruct) {
    // 父子结构：父行 = 工序（组合），children = 作业项
    assemblyItems
      .filter((i) => i.parentId == null)
      .forEach((parent) => {
        const kids = parent.children && parent.children.length ? parent.children : []
        if (!parent.processId && !kids.length) return // 空壳忽略
        const groupItems = kids.length ? kids.map((k) => ({ ...k })) : [{ ...parent }]
        built.push({
          items: groupItems,
          parentItem: { ...parent, children: undefined },
          totalLaborHours: groupItems.reduce(
            (s, i) => s + (i.customLaborHours || i.standardLaborHours || 0),
            0
          ),
          totalMachineHours: groupItems.reduce(
            (s, i) => s + (i.customMachineHours || i.standardMachineHours || 0),
            0
          ),
          // 作业说明属于具体标准工序；备注属于独立工序自身或复合父工序整体。
          remark: parent.remark || '',
          processCategory: parent.processCategory || '',
        })
      })
  } else {
    // 旧格式：按 groupId 分组（无 groupId 各自独立成组）
    const groupMap = new Map<string, EngineeringRoutingItemVO[]>()
    assemblyItems.forEach((item) => {
      const key = item.groupId
        ? `group_${item.groupId}`
        : `independent_${item.itemId || Math.random()}`
      if (!groupMap.has(key)) {
        groupMap.set(key, [])
      }
      groupMap.get(key)!.push(item)
    })
    Array.from(groupMap.entries())
      .sort((a, b) => (a[1][0].groupOrder || 0) - (b[1][0].groupOrder || 0))
      .forEach(([, items]) => {
        built.push({
          items: items.map((i) => ({ ...i })),
          parentItem: items.length === 1 ? { ...items[0] } : undefined,
          totalLaborHours: items.reduce(
            (s, i) => s + (i.customLaborHours || i.standardLaborHours || 0),
            0
          ),
          totalMachineHours: items.reduce(
            (s, i) => s + (i.customMachineHours || i.standardMachineHours || 0),
            0
          ),
          remark: items[0]?.remark || '',
          processCategory: items[0]?.processCategory || '',
        })
      })
  }

  groups.value = built
  syncSeq += 1
  groupSyncToken.value = built.map(() => syncSeq)
  updateGroupOrder()
}

// ==================== 监听 ====================

// 说明：这里不能带 immediate——setup 期同步执行会撞上 setItemsFromData/updateGroupOrder 的 TDZ；
// 初始加载改到 onMounted（此时所有定义均已就绪），watch 只负责后续 modelValue 变化。
watch(
  () => props.modelValue,
  (val) => {
    if (val && val.length > 0 && groups.value.length === 0) {
      // 根据 groupId 重新组装为组合格式
      setItemsFromData(val)
    }
  },
  { deep: false }
)

// 初始加载：等所有 const 定义完成、组件挂载后再组装
onMounted(() => {
  if (props.modelValue && props.modelValue.length > 0 && groups.value.length === 0) {
    setItemsFromData(props.modelValue)
  }
})

// ==================== 拖拽事件 ====================

// 开始拖拽图标
const handleDragStart = (event: DragEvent, process: StandardProcessOption) => {
  draggedProcess = process
  if (event.dataTransfer) {
    event.dataTransfer.setData('text/plain', String(process.processId))
    event.dataTransfer.effectAllowed = 'copy'
  }
}

const clearDragState = () => {
  isDragOverTable.value = false
  dragOverGroupIndex.value = null
  draggedProcess = null
}

// 拖拽经过表格区域
const handleDragOver = (event: DragEvent) => {
  event.preventDefault()
  isDragOverTable.value = true
  if (event.dataTransfer) {
    event.dataTransfer.dropEffect = 'copy'
  }
}

// 拖拽离开表格区域
const handleDragLeave = () => {
  isDragOverTable.value = false
}

// 拖拽经过组合区域
const handleDragOverGroup = (event: DragEvent, groupIndex: number) => {
  event.preventDefault()
  dragOverGroupIndex.value = groupIndex
  if (event.dataTransfer) {
    event.dataTransfer.dropEffect = 'copy'
  }
}

// 拖拽放置到表格空白区域（创建新组合）
const handleDropOnTable = (event: DragEvent) => {
  event.preventDefault()
  isDragOverTable.value = false
  dragOverGroupIndex.value = null

  if (draggedProcess) {
    addToNewGroup(draggedProcess)
    draggedProcess = null
  }
}

// 拖拽放置到组合区域（加入组合）
const handleDropOnGroup = (event: DragEvent, groupIndex: number) => {
  event.preventDefault()
  dragOverGroupIndex.value = null

  if (draggedProcess) {
    addToGroup(groupIndex, draggedProcess)
    draggedProcess = null
  }
}

// ==================== 操作方法 ====================

// 创建标准工序VO
const createItemVO = (process: StandardProcessOption): EngineeringRoutingItemVO => {
  return {
    itemId: generateTempItemId(),
    routingId: 0,
    processOrder: 0,
    customLaborHours: process.standardLaborHours || 0,
    customMachineHours: process.standardMachineHours || 0,
    customProcessParams: process.processParamTemplate || '',
    description: process.description || '',
    createTime: '',
    updateTime: '',
    processId: process.processId,
    processCode: process.processCode,
    processName: process.processName,
    processType: process.processType,
    processTypeName: process.processTypeName,
    processTypeTagType: '',
    processCategory: process.processCategory || '',
    processCategoryName: process.processCategoryName || '',
    processCategoryTagType: '',
    standardLaborHours: process.standardLaborHours || 0,
    standardMachineHours: process.standardMachineHours || 0,
    processParamTemplate: process.processParamTemplate || '',
    skillRequirement: process.skillRequirement || '',
    equipmentType: process.equipmentType || '',
    qualityStandard: process.qualityStandard || '',
    isEnabled: process.isEnabled,
    isEnabledName: process.isEnabled === 1 ? '启用' : '停用',
    isEnabledTagType: process.isEnabled === 1 ? 'success' : 'info',
    displayOrder: process.displayOrder,
    icon: process.icon,
    // 批次1：下标
    hasIndex: process.hasIndex || 0,
    hasWorkInstruction: process.hasWorkInstruction || 0,
    indexNumber: null,
  }
}

// 添加工序后：只有带作业说明的工序提示填写；历史 index_number 不再写入（dev-20261022-010）
const maybePromptIndex = (item: EngineeringRoutingItemVO) => {
  if (item.hasWorkInstruction === 1) openInstructionDialog(item)
}

// 添加到新组合
const addToNewGroup = (process: StandardProcessOption) => {
  const newItem = createItemVO(process)
  newItem.processCategory = assemblyActiveTab.value
  const newGroup = {
    groupOrder: groups.value.length + 1,
    items: [newItem],
    totalLaborHours: process.standardLaborHours || 0,
    totalMachineHours: process.standardMachineHours || 0,
    remark: '',
    processCategory: assemblyActiveTab.value,
  }
  groups.value.push(newGroup)
  groupSyncToken.value.push(0)
  updateGroupOrder()
  syncToParent()
  scrollToAssemblyIndex(assemblyGroupsByTab(assemblyActiveTab.value).length - 1)
  maybePromptIndex(newItem)
}

// 添加到已有组
const addToGroup = (groupIndex: number, process: StandardProcessOption) => {
  const newItem = createItemVO(process)
  groups.value[groupIndex].items.push(newItem)
  recalculateGroupHours(groupIndex)
  bumpGroupSyncToken(groupIndex)
  syncToParent()
  scrollToAssemblyIndex(
    assemblyGroupsByTab(assemblyActiveTab.value).indexOf(groups.value[groupIndex])
  )
  maybePromptIndex(newItem)
}

// 找到真正可滚动的祖先容器并把 rowEl 滚入视野（dev-20261009-044）
function scrollRowIntoView(rowEl: HTMLElement) {
  let el: HTMLElement | null = rowEl.parentElement
  while (el) {
    const st = window.getComputedStyle(el)
    if (/(auto|scroll)/.test(st.overflowY) && el.scrollHeight > el.clientHeight + 1) {
      const delta = rowEl.getBoundingClientRect().top - el.getBoundingClientRect().top
      const rh = rowEl.getBoundingClientRect().height
      if (delta < 0) el.scrollTop += delta - 8
      else if (delta + rh > el.clientHeight) el.scrollTop += delta + rh - el.clientHeight + 8
      return
    }
    el = el.parentElement
  }
  rowEl.scrollIntoView({ block: 'nearest' })
}

// 拖拽落点后：滚动到目标组合并短暂高亮（idx = 当前 tab 内的行下标，dev-20261009-052）
function scrollToAssemblyIndex(idx: number) {
  if (idx < 0) return
  const tab = assemblyActiveTab.value
  let tries = 0
  const run = () => {
    const t = assemblyTableRefs.value[tab]
    const root: HTMLElement | undefined = t?.$el
    const rows = root?.querySelectorAll('.el-table__body .el-table__row')
    const rowEl = rows?.[idx] as HTMLElement | undefined
    if (!root || !rowEl) {
      if (tries++ < 10) window.setTimeout(run, 60)
      return
    }
    scrollRowIntoView(rowEl)
    const mark = (c: string) => {
      rowEl.style.backgroundColor = c
      rowEl.querySelectorAll('td').forEach((td) => ((td as HTMLElement).style.backgroundColor = c))
    }
    mark('#fff5cc')
    window.setTimeout(() => mark(''), 1600)
  }
  nextTick(run)
}

// 从组合中移除工序
const removeItemFromGroup = (groupIndex: number, itemIndex: number) => {
  groups.value[groupIndex].items.splice(itemIndex, 1)
  if (groups.value[groupIndex].items.length === 0) {
    // 如果组合为空，删除该组合
    groups.value.splice(groupIndex, 1)
    groupSyncToken.value.splice(groupIndex, 1)
    updateGroupOrder()
  } else {
    recalculateGroupHours(groupIndex)
    bumpGroupSyncToken(groupIndex)
  }
  syncToParent()
}

type SortableMovePayload = {
  groupKey: number | string
  fromGroupKey: number | string
  oldIndex: number
  newIndex: number
}

const bumpGroupSyncToken = (groupIndex: number) => {
  if (groupIndex < 0 || groupIndex >= groups.value.length) return
  groupSyncToken.value[groupIndex] = (groupSyncToken.value[groupIndex] ?? 0) + 1
}

const handleItemsReordered = (payload: Omit<SortableMovePayload, 'fromGroupKey'>) => {
  const groupIndex = Number(payload.groupKey)
  const items = groups.value[groupIndex]?.items
  if (!items) return
  const [moved] = items.splice(payload.oldIndex, 1)
  if (moved) items.splice(payload.newIndex, 0, moved)
  bumpGroupSyncToken(groupIndex)
  syncToParent()
}

const handleItemRemoved = (_payload: {
  groupKey: number | string
  toGroupKey: number | string
  oldIndex: number
  newIndex: number
}) => {
  // 跨组的数据变更统一由目标组的 item-added 处理，避免 remove/add 双事件重复移动。
}

const handleItemAdded = (payload: SortableMovePayload) => {
  const fromGroupIndex = Number(payload.fromGroupKey)
  const toGroupIndex = Number(payload.groupKey)
  const sourceGroup = groups.value[fromGroupIndex]
  const targetGroup = groups.value[toGroupIndex]
  const item = sourceGroup?.items[payload.oldIndex]
  if (!sourceGroup || !targetGroup || !item) {
    bumpGroupSyncToken(fromGroupIndex)
    bumpGroupSyncToken(toGroupIndex)
    return
  }

  // 检查目标组合是否已有相同工序
  const exists = targetGroup.items.some((i) => i.processId === item.processId)
  if (exists) {
    ElMessage.warning(`工序"${item.processName}"已在目标组合中`)
    bumpGroupSyncToken(fromGroupIndex)
    bumpGroupSyncToken(toGroupIndex)
    return
  }

  sourceGroup.items.splice(payload.oldIndex, 1)
  targetGroup.items.splice(payload.newIndex, 0, item)

  if (sourceGroup.items.length === 0) {
    groups.value.splice(fromGroupIndex, 1)
    groupSyncToken.value.splice(fromGroupIndex, 1)
  } else {
    recalculateGroupHours(fromGroupIndex)
  }
  const currentTargetIndex = groups.value.indexOf(targetGroup)
  recalculateGroupHours(currentTargetIndex)
  updateGroupOrder()
  bumpGroupSyncToken(groups.value.indexOf(sourceGroup))
  bumpGroupSyncToken(currentTargetIndex)
  scrollToAssemblyIndex(assemblyGroupsByTab(assemblyActiveTab.value).indexOf(targetGroup))
  syncToParent()
}

// 上移组合
const moveGroupUp = (group: RouteItemGroup) => {
  const filtered = assemblyGroupsByTab(assemblyActiveTab.value)
  const filteredIndex = filtered.indexOf(group)
  if (filteredIndex <= 0) return
  const index = groupIndex(group)
  const previousIndex = groupIndex(filtered[filteredIndex - 1])
  const temp = groups.value[index]
  groups.value[index] = groups.value[previousIndex]
  groups.value[previousIndex] = temp
  ;[groupSyncToken.value[index], groupSyncToken.value[previousIndex]] = [
    groupSyncToken.value[previousIndex] ?? 0,
    groupSyncToken.value[index] ?? 0,
  ]
  updateGroupOrder()
  syncToParent()
}

// 下移组合
const moveGroupDown = (group: RouteItemGroup) => {
  const filtered = assemblyGroupsByTab(assemblyActiveTab.value)
  const filteredIndex = filtered.indexOf(group)
  if (filteredIndex < 0 || filteredIndex >= filtered.length - 1) return
  const index = groupIndex(group)
  const nextIndex = groupIndex(filtered[filteredIndex + 1])
  const temp = groups.value[index]
  groups.value[index] = groups.value[nextIndex]
  groups.value[nextIndex] = temp
  ;[groupSyncToken.value[index], groupSyncToken.value[nextIndex]] = [
    groupSyncToken.value[nextIndex] ?? 0,
    groupSyncToken.value[index] ?? 0,
  ]
  updateGroupOrder()
  syncToParent()
}

// 删除组合
const removeGroup = (index: number) => {
  groups.value.splice(index, 1)
  groupSyncToken.value.splice(index, 1)
  updateGroupOrder()
  syncToParent()
}

// 重新计算组合工时
const recalculateGroupHours = (groupIndex: number) => {
  const group = groups.value[groupIndex]
  if (!group) return
  group.totalLaborHours = group.items.reduce(
    (sum, item) => sum + (item.customLaborHours || item.standardLaborHours || 0),
    0
  )
  group.totalMachineHours = group.items.reduce(
    (sum, item) => sum + (item.customMachineHours || item.standardMachineHours || 0),
    0
  )
}

/**
 * 组合行"总工时"直接修改：按组内各作业项现有工时占比分摊写回 custom 字段。
 * kind: 'labor' | 'machine'（对应 customLaborHours / customMachineHours）
 */
const handleGroupTotalChange = (
  groupIndex: number,
  kind: 'labor' | 'machine',
  target: number | undefined
) => {
  const group = groups.value[groupIndex]
  if (!group || !Array.isArray(group.items) || group.items.length === 0) return
  const targetVal = Number(target || 0)
  if (targetVal < 0) return
  const field = kind === 'labor' ? 'customLaborHours' : 'customMachineHours'
  const fallbackField = kind === 'labor' ? 'standardLaborHours' : 'standardMachineHours'

  // 分摊基准：作业项现值（custom 优先，无 custom 用 standard 兜底）
  const bases = group.items.map((it: any) => Number(it[field] ?? it[fallbackField] ?? 0))
  const oldSum = bases.reduce((s: number, b: number) => s + b, 0)

  // 无变化直接返回（不触发 sync、不产生脏数据）
  if (Math.abs(oldSum - targetVal) < 0.005) {
    group[field === 'customLaborHours' ? 'totalLaborHours' : 'totalMachineHours'] = oldSum
    return
  }

  let next: number[]
  if (oldSum > 0) {
    // 按占比分摊，保留 2 位小数
    next = bases.map((b) => Math.round((b / oldSum) * targetVal * 100) / 100)
  } else {
    // 旧值全 0：均分，2 位小数
    const each = Math.floor((targetVal / bases.length) * 100) / 100
    next = bases.map(() => each)
  }
  // 尾差吸收到最后一项，保证合计恰好 = targetVal（2 位精度内）
  const sumNext = next.reduce((s, n) => s + n, 0)
  const diff = Math.round((targetVal - sumNext) * 100) / 100
  if (bases.length > 0) {
    next[next.length - 1] = Math.round((next[next.length - 1] + diff) * 100) / 100
  }

  // 写回作业项 custom 字段（reactive 对象直接改属性即可）
  group.items.forEach((it: any, idx: number) => {
    it[field] = next[idx]
  })
  // 组合合计按写回值重算（与 recalculateGroupHours 同口径），再同步父组件
  recalculateGroupHours(groupIndex)
  syncToParent()
}

// 更新组合序号
const updateGroupOrder = () => {
  groups.value.forEach((group, index) => {
    group.groupOrder = index + 1
  })
}

// ==================== 工序类别变更 ====================

/**
 * 工序类别变更时，同步到组合内所有工序
 */
const handleProcessCategoryChange = (groupIndex: number, category: string) => {
  const group = groups.value[groupIndex]
  if (!group) return
  // 将类别同步到组合内所有工序
  group.items.forEach((item) => {
    item.processCategory = category
  })
  syncToParent()
}

// ==================== 父子结构输出（2026-09-05 组合工序模型统一） ====================

/** groups + printRows → 父子结构 items：父行=工序（单作业父行自带作业；组合父行壳+children） */
const toParentItems = (): any[] => {
  const out: any[] = []
  const sumHours = (items: any[], key: string) =>
    items.reduce((s: number, i: any) => s + Number(i[key] || 0), 0)
  groups.value.forEach((group: any) => {
    const items = group.items || []
    if (!items.length) return
    const order = out.length + 1
    if (items.length === 1) {
      // 单作业工序：父行直接带作业
      const p = { ...items[0] }
      p.itemId = group.parentItem?.itemId || p.itemId || 0
      p.routingId = group.parentItem?.routingId || p.routingId || 0
      p.parentId = null
      p.processOrder = order
      p.groupId = null
      p.groupOrder = null
      p.groupName = null
      p.majorCategory = p.majorCategory || 'ASSEMBLY'
      if (group.processCategory) p.processCategory = group.processCategory
      p.remark = group.remark || null
      p.children = []
      out.push(p)
    } else {
      // 组合工序：父行壳（无 processId、名=作业连接名、工时=Σ 作业项）+ children
      const parent: any = { ...(group.parentItem || items[0]) }
      parent.itemId = group.parentItem?.itemId || 0
      parent.routingId = parent.routingId || 0
      parent.processId = undefined
      parent.processCode = ''
      parent.processName =
        items
          .map((i: any) => i.processName)
          .filter(Boolean)
          .join('+') || '组合工序'
      parent.parentId = null
      parent.processOrder = order
      parent.groupId = null
      parent.groupOrder = null
      parent.groupName = null
      parent.majorCategory = 'ASSEMBLY'
      parent.customLaborHours = sumHours(items, 'customLaborHours')
      parent.customMachineHours = sumHours(items, 'customMachineHours')
      if (group.processCategory) parent.processCategory = group.processCategory
      parent.remark = group.remark || null
      parent.children = items.map((it: any) => {
        const c: any = { ...it }
        c.itemId = c.itemId || 0
        c.routingId = c.routingId || 0
        c.parentId = 0 // 占位，落库由后端回填
        c.processOrder = null
        c.groupId = null
        c.groupOrder = null
        c.groupName = null
        c.majorCategory = 'ASSEMBLY'
        delete c.children
        return c
      })
      out.push(parent)
    }
  })
  // 印刷工序（独立父行，PRINT）
  printRows.value.forEach((row: any) => {
    const p = { ...row }
    p.itemId = p.itemId || 0
    p.routingId = p.routingId || 0
    p.parentId = null
    p.processOrder = out.length + 1
    p.groupId = null
    p.groupOrder = null
    p.groupName = null
    p.majorCategory = 'PRINT'
    p.children = []
    out.push(p)
  })
  return out
}

// ==================== 同步数据 ====================

// 同步数据到父组件（保留组合结构 + 印刷行，2026-08-12 合并两大类的工序）
const syncToParent = () => {
  serverPrintIssue.value = ''
  setTimeout(() => {
    emit('update:modelValue', JSON.parse(JSON.stringify(toParentItems())))
  }, 0)
}

// 暴露方法给父组件
defineExpose({
  focusPrintIssue,
  getGroups: () => JSON.parse(JSON.stringify(groups.value)),
  setGroups: (data: RouteItemGroup[]) => {
    groups.value = JSON.parse(JSON.stringify(data))
    syncSeq += 1
    groupSyncToken.value = data.map(() => syncSeq)
  },
  getItems: () => JSON.parse(JSON.stringify(toParentItems())),
  setItems: (data: EngineeringRoutingItemVO[]) => {
    setItemsFromData(data)
  },
})
</script>

<style scoped>
.print-desc,
.source-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 18px;
}
.source-label {
  display: block;
  font-size: 11px;
}
.print-issues {
  padding: 8px 10px;
  margin-bottom: 8px;
  border-radius: 5px;
  background: var(--el-color-warning-light-9);
  font-size: 12px;
}
.print-issues summary {
  cursor: pointer;
  color: var(--el-color-warning-dark-2);
}
.print-issues summary small {
  margin-left: 10px;
  color: var(--el-text-color-secondary);
}
.print-issues button {
  display: block;
  margin-top: 5px;
  border: 0;
  padding: 2px;
  background: none;
  color: var(--el-color-primary);
  text-align: left;
  cursor: pointer;
}
.print-summary {
  display: block;
  width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: left;
  font-size: 12px;
}
.compact-print-table :deep(.el-table__cell) {
  padding: 7px 0;
}
.compact-print-table :deep(.print-focused-row > td) {
  background: var(--el-color-primary-light-9) !important;
}
.print-invalid :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px var(--el-color-danger) inset;
}

.legacy-print-fields {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}
.legacy-print-fields > label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
}
.route-item-icon-editor {
  margin-top: 10px;
}

.print-buttons {
  display: flex;
  gap: 8px;
}

.print-source-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 4px;
}

.work-instruction-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.icon-selector-area {
  margin-bottom: 16px;
}

.selector-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.icon-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(90px, 1fr));
  gap: 8px;
  max-height: 300px;
  overflow-y: auto;
  padding: 8px;
}

/* dev-20261019-015：印刷表格拖拽手柄与拖拽中的占位样式 */
.print-drag-handle {
  cursor: grab;
  user-select: none;
  color: var(--el-text-color-placeholder);
  font-size: 14px;
  line-height: 1;
  display: inline-block;
}
.print-drag-handle:active {
  cursor: grabbing;
}
.print-sortable-ghost {
  opacity: 0.45;
  background: var(--el-color-primary-light-9);
}

.icon-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 12px 4px 8px;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  cursor: grab;
  transition: all 0.2s ease;
  user-select: none;
}

.icon-item:hover {
  border-color: #409eff;
  background-color: #ecf5ff;
  transform: translateY(-2px);
  box-shadow: 0 2px 8px rgba(64, 158, 255, 0.2);
}

.icon-item:active {
  cursor: grabbing;
}

.icon-name {
  margin-top: 6px;
  font-size: 11px;
  color: #606266;
  text-align: center;
  line-height: 1.3;
  word-break: break-all;
}

.table-drop-zone {
  border: 2px dashed #e4e7ed;
  border-radius: 6px;
  padding: 8px;
  transition: all 0.3s ease;
  min-height: 200px;
}

.table-drop-zone.drag-over {
  border-color: #409eff;
  background-color: rgba(64, 158, 255, 0.05);
}

.group-items {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 4px;
  min-height: 36px;
  border-radius: 4px;
  transition: all 0.2s ease;
}

.group-items.drag-over {
  background-color: rgba(64, 158, 255, 0.1);
  outline: 2px dashed #409eff;
}

.group-items.is-modern {
  display: block;
  min-width: 520px;
}

.group-item-tag {
  cursor: grab;
  user-select: none;
}

.group-item-tag:active {
  cursor: grabbing;
}

/* ==================== 批次1：工序行（图标+下标） ==================== */
.group-item-row {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 4px;
  cursor: grab;
  user-select: none;
}

.group-item-row:active {
  cursor: grabbing;
}

.item-icon {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
}

.item-emoji {
  font-size: 16px;
  line-height: 1;
}

.item-name {
  font-size: 12px;
  color: #303133;
  flex-shrink: 0;
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.item-close {
  color: #c0c4cc;
  cursor: pointer;
  flex-shrink: 0;
  margin-left: auto;
}

.item-close:hover {
  color: #f56c6c;
}

.drop-hint {
  color: #c0c4cc;
  font-size: 12px;
  line-height: 28px;
  padding: 0 8px;
}

.empty-tip {
  display: flex;
  justify-content: center;
  padding: 40px 0;
}

/* 底部拖拽放置区 */
.table-bottom-drop-zone {
  margin-top: 12px;
  border: 2px dashed #d9d9d9;
  border-radius: 8px;
  padding: 20px;
  text-align: center;
  cursor: default;
  transition: all 0.3s ease;
  background-color: #fafafa;
}

.table-bottom-drop-zone:hover {
  border-color: #409eff;
  background-color: #ecf5ff;
}

.table-bottom-drop-zone.drag-over {
  border-color: #409eff;
  background-color: rgba(64, 158, 255, 0.08);
  transform: scale(1.02);
}

.drop-zone-text {
  color: #909399;
  font-size: 14px;
  user-select: none;
}

.table-bottom-drop-zone.drag-over .drop-zone-text {
  color: #409eff;
  font-weight: 500;
}
</style>
