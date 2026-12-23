<template>
  <div class="bom-item-editor">
    <!-- 操作按钮区域 -->
    <div class="editor-header">
      <div class="header-left">
        <el-button type="primary" :icon="Plus" :disabled="readonly" @click="handleAddItem">
          添加物料
        </el-button>
        <el-button
          type="danger"
          plain
          :disabled="
            readonly || !items.length || syncLoading || refreshLoading || clearConfirmPending
          "
          @click="handleClearAllItems"
          >清空明细</el-button
        >
        <el-button
          type="info"
          :icon="Refresh"
          :loading="refreshLoading"
          :disabled="readonly"
          @click="handleRefresh"
        >
          刷新
        </el-button>
        <el-button
          v-if="!readonly"
          type="warning"
          :icon="Link"
          :loading="syncLoading"
          @click="handleSyncMaterials"
        >
          全量同步
        </el-button>
      </div>

      <div class="header-right">
        <el-tag type="info" size="small">{{ draftRows.length }} 行材料</el-tag>
        <el-button
          v-if="unlinkedRows.length"
          link
          type="warning"
          @click="locatePending(unlinkedRows, '待关联物料档案')"
        >
          {{ unlinkedRows.length }} 行待关联
        </el-button>
        <el-button
          v-if="incompleteRows.length"
          link
          type="warning"
          @click="locatePending(incompleteRows, '待补名称、项目或用料参数')"
        >
          {{ incompleteRows.length }} 行待补资料
        </el-button>
      </div>
    </div>

    <BomEntryTools
      :rows="items"
      :readonly="readonly"
      :output-unit="outputUnit"
      :output-length-mm="outputLengthMm"
      @change="emitChange"
      v-slot="{ resultFor, showConversions, loading }"
    >
      <!-- 明细表格 -->
      <el-table
        ref="tableRef"
        v-loading="tableLoading"
        :data="items"
        border
        style="width: 100%"
        row-key="itemId"
        highlight-current-row
        :current-row-key="currentRowKey"
        @selection-change="handleSelectionChange"
        @row-click="handleRowClick"
        :span-method="comboSpan"
        :row-class-name="rowClassName"
        :cell-style="layoutExpandCellStyle"
        :expand-row-keys="visibleLayoutExpandKeys"
        @expand-change="handleLayoutExpand"
        class="bom-item-table"
      >
        <!-- 序号列：只显示编号（拖拽手柄已移到操作列，dev-20261124-004） -->
        <el-table-column label="序号" width="50" align="center" fixed="left">
          <template #default="scope">
            <span class="row-index">{{ comboNoOf(scope.$index) || scope.$index }}</span>
          </template>
        </el-table-column>

        <el-table-column label="项目 *" prop="processName" width="80">
          <template #default="scope">
            <StandardProcessSelector
              :mode="PROJECT_PICKER_MODE"
              :model-value="scope.row.processId ?? scope.row.processName"
              :process-name="scope.row.processName"
              :disabled="readonly"
              size="small"
              @change="(val: number | string | undefined) => handleProjectChange(scope.row, val)"
            />
          </template>
        </el-table-column>
        <!-- 输入即搜索；未选候选时保存原文，选中时关联档案身份。 -->
        <el-table-column label="物料名称" prop="materialName" min-width="140">
          <template #default="scope">
            <div class="material-name-cell">
              <span v-if="readonly">{{ scope.row.materialName }}</span>
              <MaterialSelector
                v-else
                :material-id="scope.row.materialId"
                :material-name="scope.row.materialName"
                allow-raw-text
                @raw-input="(text) => handleMaterialNameInput(scope.row, text)"
                @select="(material) => handleMaterialSelect(material, scope.row)"
                @clear="handleMaterialClear(scope.row)"
                @create="(keyword) => handleCreateMaterial(scope.row, keyword)"
              />
              <el-tag
                v-if="
                  !readonly &&
                  hasDraftContent(scope.row) &&
                  !isPendingRemove(scope.row) &&
                  !(Number(scope.row.materialId) > 0)
                "
                type="warning"
                size="small"
                >待关联</el-tag
              >
            </div>
          </template>
        </el-table-column>
        <el-table-column v-if="hasLayoutMaterialDrafts" type="expand">
          <template #default="scope">
            <div v-if="hasLayoutMaterialDraft(scope.row)" style="padding: 12px">
              <p>制造BOM投入明细仅保留在本窗口，需另存为制造BOM；普通行没有此明细。</p>
              <el-button
                v-if="!readonly && layoutMaterialDrafts[String(scope.row.itemId)]?.length === 1"
                link
                type="danger"
                @click="emit('remove-layout-material', scope.row)"
                >移除此制造BOM投入草稿</el-button
              >
              <el-table
                :data="layoutMaterialDrafts[String(scope.row.itemId)]"
                border
                :row-class-name="draftRowClassName"
              >
                <el-table-column label="制造BOM投入物料" min-width="200">
                  <template #default="child">
                    <MaterialSelector
                      v-if="!readonly"
                      :material-id="child.row.materialId"
                      :material-name="child.row.materialName"
                      :allow-create="false"
                      confirm-selection
                      @draft-change="
                        (draft) => {
                          if (!readonly) child.row.searchPending = draft.pending
                        }
                      "
                      @select="(material) => selectLayoutMaterial(child.row, material)"
                      @clear="clearLayoutMaterial(child.row)"
                    />
                    <span v-else>{{ child.row.materialName }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="宽度(mm)" width="170">
                  <template #default="child"
                    ><el-input-number
                      v-model="child.row.widthMm"
                      :disabled="readonly"
                      :min="0.01"
                      :precision="2"
                      :controls="false"
                  /></template>
                </el-table-column>
                <el-table-column label="跳距(mm)" width="170">
                  <template #default="child"
                    ><el-input-number
                      v-model="child.row.pitchMm"
                      :disabled="readonly"
                      :min="0.01"
                      :precision="2"
                      :controls="false"
                  /></template>
                </el-table-column>
                <el-table-column label="每跳片数" width="100">
                  <template #default="child">{{ child.row.pcsPerPitch }}</template>
                </el-table-column>
              </el-table>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="规格" prop="specification" width="180">
          <template #default="scope">
            <span v-if="Number(scope.row.materialId) > 0">{{ autoSpecOf(scope.row) }}</span>
            <el-input
              v-else-if="!readonly"
              v-model="scope.row.specification"
              :disabled="readonly"
              placeholder="选填"
              size="small"
              maxlength="500"
            />
            <span v-else>{{ scope.row.specification }}</span>
          </template>
        </el-table-column>
        <!-- 行审核状态（dev-20261020-029） -->
        <el-table-column label="行状态" width="80" align="center">
          <template #default="scope">
            <el-icon v-if="scope.row.materialId" size="small" color="#15bf15">
              <Check />
            </el-icon>
            <el-icon v-else size="small" color="#e56706">
              <WarningFilled />
            </el-icon>
            <div class="row-status-cell">
              <el-tooltip :content="scope.row.rejectReason || '无'" placement="top">
                <el-tag
                  :type="BomItemReviewStatusEnum.getTagProps(rowReviewStatus(scope.row)).type"
                  size="small"
                >
                  {{ BomItemReviewStatusEnum.getLabel(rowReviewStatus(scope.row)) }}
                </el-tag>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>
        <!-- 模数（恢复原义：每份材料可产出产品数量；用量 = 基数 ÷ 模数）；允许 >0 正小数，最多4位 -->
        <el-table-column label="模数" prop="moduleQty" align="center" width="65">
          <template #default="scope">
            <el-input-number
              v-if="!hasPitchValues(scope.row)"
              v-model="scope.row.moduleQty"
              :min="0"
              :precision="4"
              :controls="false"
              :disabled="readonly"
              size="small"
              @change="handleModuleQtyChange(scope.row)"
            />
            <span v-else class="muted-hint">—</span>
          </template>
        </el-table-column>
        <!-- 基数 -->
        <el-table-column label="用量（基数）" prop="baseQty" align="center" width="105">
          <template #header>
            <span>基数</span>
            <el-tooltip content="产品单位用量/每个项目标准用量" placement="top">
              <el-icon class="info-icon"><InfoFilled /></el-icon>
            </el-tooltip>
          </template>
          <template #default="scope">
            <el-input-number
              v-if="!hasPitchValues(scope.row)"
              v-model="scope.row.baseQty"
              :controls="false"
              :min="0"
              :precision="4"
              :disabled="readonly"
              size="small"
              @change="handleBaseQtyChange(scope.row)"
            />
            <span v-else class="muted-hint">—</span>
          </template>
        </el-table-column>
        <!-- 卷材裁切：跳距 + 每跳片数（dev-20261112-008） -->
        <!-- <el-table-column label="跳距(mm)" width="100" align="center">
          <template #default="scope">
            <el-input-number
              v-if="!hasRatioValues(scope.row)"
              v-model="scope.row.pitchMm"
              :min="0"
              :precision="2"
              :controls="false"
              :disabled="readonly"
              size="small"
              @change="emitChange()"
            />
            <span v-else class="muted-hint">—</span>
          </template>
        </el-table-column>
        <el-table-column label="每跳片数" width="95" align="center">
          <template #default="scope">
            <el-input-number
              v-if="!hasRatioValues(scope.row)"
              v-model="scope.row.pcsPerPitch"
              placeholder="1"
              :min="1"
              :precision="0"
              :controls="false"
              :disabled="readonly"
              size="small"
              @change="emitChange()"
            />
            <span v-else class="muted-hint">—</span>
          </template>
        </el-table-column> -->
        <!-- 已选物料单位只读；未建档快速草稿仍可提供计量单位。旧单位不静默改写。 -->
        <el-table-column label="单位" prop="unit" width="80">
          <template #default="scope">
            <span v-if="Number(scope.row.materialId) > 0">{{ scope.row.unit || '—' }}</span>
            <el-select
              v-else
              v-model="scope.row.unit"
              :disabled="readonly"
              size="small"
              filterable
              allow-create
            >
              <el-option
                v-for="item in unitOptions"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </template>
        </el-table-column>

        <!-- 损耗率 -->
        <el-table-column label="损耗率(%)" prop="lossRate" align="center" width="100">
          <template #default="scope">
            <el-input-number
              v-model="scope.row.lossRate"
              :min="0"
              :max="100"
              :precision="2"
              :step="0.01"
              :disabled="readonly"
              size="small"
              controls-position="right"
              @change="handleLossRateChange(scope.row)"
            >
              <template #append>%</template>
            </el-input-number>
          </template>
        </el-table-column>
        <el-table-column label="每件用量" width="100" align="right">
          <template #default="scope"
            ><el-tooltip :content="resultFor(scope.row)?.message || '每件净用量，不含损耗'"
              ><span>{{
                resultFor(scope.row)?.valid
                  ? resultFor(scope.row)?.unitConsumption
                  : loading
                    ? '试算中'
                    : '—'
              }}</span></el-tooltip
            ></template
          >
        </el-table-column>
        <el-table-column label="总需求" width="110" align="right">
          <template #default="scope"
            ><el-tooltip
              :content="resultFor(scope.row)?.message || '按试算产出数量与原始参数计入损耗'"
              ><strong>{{
                resultFor(scope.row)?.valid
                  ? resultFor(scope.row)?.totalConsumption
                  : loading
                    ? '试算中'
                    : '—'
              }}</strong></el-tooltip
            ></template
          >
        </el-table-column>
        <el-table-column v-if="showConversions" label="折算米" width="105" align="right">
          <template #default="scope">{{ resultFor(scope.row)?.metres ?? '—' }}</template>
        </el-table-column>
        <el-table-column v-if="showConversions" label="预计卷数（参考）" width="130" align="right">
          <template #default="scope"
            ><el-tooltip
              :content="`按${resultFor(scope.row)?.referenceRollLengthM ?? '未填写'}m参考；不代表实际领卷`"
              ><span>{{ resultFor(scope.row)?.referenceRollCount ?? '—' }}</span></el-tooltip
            ></template
          >
        </el-table-column>

        <!-- 操作列 -->
        <el-table-column label="操作" min-width="200" align="left" fixed="right">
          <template #default="scope">
            <!-- 拖拽手柄：整组拖动，只在组合首行显示；其余行留位对齐（dev-20261124-004） -->
            <span v-if="!readonly" class="drag-handle" title="拖动排序" aria-label="拖动排序">
              <el-icon><Rank /></el-icon>
            </span>
            <span v-else class="drag-handle-placeholder" aria-hidden="true"></span>
            <el-button
              link
              type="primary"
              size="small"
              :disabled="readonly"
              @click="handleCopyItem(scope.row)"
              >复制</el-button
            >

            <el-button
              v-if="isPendingRemove(scope.row)"
              link
              type="warning"
              size="small"
              :disabled="readonly"
              @click="handleUndoRemove(scope.row)"
              >撤销移除</el-button
            >
            <el-button
              v-if="!isPendingRemove(scope.row)"
              link
              size="small"
              type="danger"
              :disabled="readonly"
              @click="handleDeleteItem(scope.row)"
              >删除</el-button
            >
            <el-button
              v-if="
                showManufacturing(scope.row) &&
                (!hasLayoutMaterialDraft(scope.row) || Number(scope.row.subBomId) > 0)
              "
              link
              type="primary"
              size="small"
              :disabled="readonly"
              @click="handleManufacturing(scope.row)"
              >{{ manufacturingLabel(scope.row) }}</el-button
            >
            <el-button
              v-if="
                scope.row.materialId &&
                hasLayoutMaterialDraft(scope.row) &&
                !(Number(scope.row.subBomId) > 0) &&
                !isPendingRemove(scope.row)
              "
              link
              type="primary"
              size="small"
              :disabled="readonly"
              @click="emit('save-manufacturing-draft', scope.row)"
              >保存BOM方案</el-button
            >
            <el-button
              v-if="!scope.row.materialId && !isPendingRemove(scope.row)"
              link
              type="primary"
              size="small"
              :disabled="readonly"
              @click="handleCreateMaterial(scope.row, scope.row.materialName || '')"
              >建档</el-button
            >
          </template>
        </el-table-column>
      </el-table>
    </BomEntryTools>
    <MaterialFormDialog
      v-model="materialFormVisible"
      :preset-data="materialPreset"
      from-bom
      @success="handleMaterialCreated"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Plus,
  Delete,
  Refresh,
  CopyDocument,
  Rank,
  Link,
  WarningFilled,
} from '@element-plus/icons-vue'
import { debounce } from 'lodash-es'
import type { EngineeringBomItem, BomMaterialMatchItem } from '@/types/product/bom'
import type { BomLayoutMaterial } from '@/views/product/bom/components/bomLayoutImport'
import { BomItemReviewStatusEnum } from '@/enums/product'
import BomEntryTools from '@/components/bom/BomEntryTools.vue'
import { bomGroupRows } from '@/utils/bomGroups'
import { autoSpecOf } from './bomSpecMode'
import {
  hasPitchValues,
  hasRatioValues,
  unitMismatch,
  consumptionInputError,
} from '@/components/bom/consumptionMode'
import { generateBomSpecification, specificationSource } from './bomSpecification'
import type { InventoryMaterial } from '@/types/inventory/material'
import MaterialSelector from '@/components/Selector/MaterialSelector.vue'
import StandardProcessSelector from '@/components/Selector/StandardProcessSelector.vue'
import { useEnabledProcesses } from '@/composables/useEnabledProcesses'
import { productBomApi } from '@/api/product/bom'
import MaterialFormDialog from '@/components/inventory/MaterialFormDialog.vue'
import { materialMasterApi } from '@/api/inventory/materialMaster'
import { hasPermi } from '@/directives'
import Sortable from 'sortablejs'

// ==================== Props & Emits ====================

interface Props {
  modelValue: EngineeringBomItem[]
  bomId?: number
  readonly?: boolean
  outputUnit?: string
  outputLengthMm?: number | null
  maxItems?: number
  /** 是否显示「生产BOM」入口（权限/只读由父级判定；默认显示） */
  canManufacturing?: boolean
  /** 临时子料草稿，独立于产品BOM明细，不由getItems返回。 */
  layoutMaterialDrafts?: Record<string, BomLayoutMaterial[]>
}

interface Emits {
  (e: 'update:modelValue', value: EngineeringBomItem[]): void
  (e: 'change', value: EngineeringBomItem[]): void
  (e: 'validate', valid: boolean): void
  /** 打开独立生产BOM窗口（dev-20261111-005）：只传行，不在这里改分组或制造关系 */
  (e: 'manufacturing', row: EngineeringBomItem): void
  (e: 'save-manufacturing-draft', row: EngineeringBomItem): void
  (e: 'remove-layout-material', row: EngineeringBomItem): void
  (e: 'cleared'): void
}

const props = withDefaults(defineProps<Props>(), {
  modelValue: () => [],
  bomId: undefined,
  readonly: false,
  outputUnit: '',
  outputLengthMm: null,
  maxItems: 500,
  canManufacturing: true,
  layoutMaterialDrafts: () => ({}),
})

const emit = defineEmits<Emits>()

function selectLayoutMaterial(child: BomLayoutMaterial, material: InventoryMaterial) {
  if (props.readonly) return
  child.materialId = material.materialId
  child.materialCode = material.materialCode || ''
  child.materialName = material.materialName || ''
  child.specification = material.specification || ''
  child.unit = material.unit || ''
  child.searchPending = false
}

function clearLayoutMaterial(child: BomLayoutMaterial) {
  if (props.readonly) return
  child.materialId = 0
  child.materialCode = ''
  child.materialName = ''
  child.specification = ''
  child.unit = undefined
  child.searchPending = false
}

// ==================== 响应式数据 ====================

const tableRef = ref()
const errorRowKey = ref<number | string | null>(null)
const currentRowKey = ref<number | string | undefined>(undefined)
const items = ref<EngineeringBomItem[]>([])
const selectedItems = ref<EngineeringBomItem[]>([])
const tableLoading = ref(false)
const refreshLoading = ref(false)
const tableHeight = ref(400)
const clearConfirmPending = ref(false)
/** 只有实际制造BOM草稿行才允许展开；空数组和普通行没有入口。 */
const hasLayoutMaterialDraft = (row: EngineeringBomItem): boolean =>
  (props.layoutMaterialDrafts[String(row.itemId)]?.length || 0) > 0
const hasLayoutMaterialDrafts = computed(() => items.value.some(hasLayoutMaterialDraft))
const expandedLayoutRows = ref<string[]>([])
const visibleLayoutExpandKeys = computed(() =>
  expandedLayoutRows.value.filter((key) =>
    items.value.some((row) => String(row.itemId) === String(key) && hasLayoutMaterialDraft(row))
  )
)
const layoutExpandCellStyle = ({
  row,
  column,
}: {
  row: EngineeringBomItem
  column: { type?: string }
}) =>
  column.type === 'expand' && !hasLayoutMaterialDraft(row)
    ? { visibility: 'hidden' as const, pointerEvents: 'none' as const }
    : {}
function handleLayoutExpand(_row: EngineeringBomItem, expanded: EngineeringBomItem[] | boolean) {
  if (!Array.isArray(expanded)) return
  expandedLayoutRows.value = expanded
    .filter(hasLayoutMaterialDraft)
    .map((row) => String(row.itemId))
}
const specErrors = ref<Record<string, boolean>>({})
const specRequests = new Map<string, Promise<void>>()
const specVersions = new Map<string, number>()

function handleMaterialNameInput(row: EngineeringBomItem, text: string) {
  if (props.readonly || text === row.materialName) return
  // 改写已关联名称即转为未关联原文，不能让新名称继续使用旧ID、档案规格或制造引用。
  if (Number(row.materialId) > 0) {
    resetMaterialConsumption(row, true)
    handleMaterialClear(row)
  }
  row.materialName = text
}
/** 行审核状态（历史数据缺省按草稿展示） */
const rowReviewStatus = (row: EngineeringBomItem): number =>
  row.reviewStatus ?? BomItemReviewStatusEnum.DRAFT.value

const isPendingRemove = (row: EngineeringBomItem): boolean =>
  rowReviewStatus(row) === BomItemReviewStatusEnum.PENDING_REMOVE.value

const isApprovedRow = (row: EngineeringBomItem): boolean =>
  rowReviewStatus(row) === BomItemReviewStatusEnum.APPROVED.value

/**
 * 独立生产BOM入口（dev-20261111-005）：只对有物料档案、未待移除且非只读的行开放；
 * 未建档行先去建档（物料身份是产出身份的前提），不从行内容推断制造关系。
 * 已有下层方案时进入查看；没有下层方案时进入该物料的候选并新建（只读不允许新建）。
 */
const showManufacturing = (row: EngineeringBomItem): boolean =>
  !props.readonly &&
  Boolean(props.canManufacturing) &&
  Number(row.materialId) > 0 &&
  !isPendingRemove(row)

const handleManufacturing = (row: EngineeringBomItem) => {
  if (!showManufacturing(row)) return
  emit('manufacturing', row)
}

/**
 * 「生产BOM」入口文案（dev-20261114-009）：本行已挂下层生产BOM → 编辑；无编辑权只能查看；
 * 未挂 → 新建。按钮本身已按只读/权限隐藏，这里只区分已挂与未挂。
 * hasPermi 读用户 store：单测直接挂载组件时没有 pinia，按无编辑权（查看）处理，不抛错。
 */
const canEditProductionBom = (): boolean => {
  try {
    return hasPermi('engineering:bom:edit')
  } catch {
    return false
  }
}

const manufacturingLabel = (row: EngineeringBomItem): string => {
  if (!(Number(row.subBomId) > 0)) return '新建生产BOM'
  return canEditProductionBom() ? '编辑生产BOM' : '查看生产BOM'
}

// 项目选择器交互模式：'dropdown' 内联下拉 / 'dialog' 分组网格弹窗
// （2026-10-12 两模式并存，实际效果对比后再定用哪个）
const PROJECT_PICKER_MODE: 'dropdown' | 'dialog' = 'dropdown'

// 项目可关联启用的标准工序（全局单例缓存，多实例只请求一次），也可只保存用户填写的名称。
const { processes: processOptions } = useEnabledProcesses()
// 工序加载完成后，为仅填了名称的明细行回填 processId
watch(processOptions, () => walkTree(items.value, matchProjectByName))

// 仅完整名称唯一匹配时关联ID；不存在或重名都保留原文，供用户手动选择。
function matchProjectByName(row: EngineeringBomItem) {
  if (row.processId != null || !row.processName) return
  const matches = processOptions.value.filter((p) => p.processName === row.processName)
  if (matches.length === 1) {
    row.processId = matches[0].processId
    row.isCommon = false // 解析到工序 → 非通用（dev-1792056991945）
  }
}

const handleProjectChange = (row: EngineeringBomItem, value: number | string | undefined) => {
  if (typeof value === 'number') {
    const p = processOptions.value.find((x) => x.processId === value)
    if (!p) return
    row.processId = p.processId
    row.processName = p.processName
    row.isCommon = false // 选了工序即非通用（dev-20261012-039）
  } else {
    row.processId = undefined
    row.processName = value ?? ''
    matchProjectByName(row)
    row.isCommon = row.processId == null && !(row.processName || '').trim()
  }
}

// 单位选项
const unitOptions = [
  { value: 'PCS', label: '个(PCS)' },
  { value: 'KG', label: '千克(KG)' },
  { value: 'M', label: '米(M)' },
  { value: 'M²', label: '平方米(M²)' },
  { value: 'L', label: '升(L)' },
  { value: 'SET', label: '套(SET)' },
]

// ==================== 计算属性 ====================

const hasSelected = computed(() => selectedItems.value.length > 0)

// ======== 明细行工具：界面平铺，连续同项目行的组合关系写入 parent_material_id ========

// 新增/复制行分配的临时负数 id：唯一、稳定，供 el-table row-key 与拖拽使用；
// 提交时保留临时编号供组合引用，后端统一映射为数据库生成的真实行号。
let tempItemIdSeq = -1
const nextTempItemId = () => tempItemIdSeq--

/** 外部平铺数据 → 内部行（补稳定临时 id） */
function toFlatItems(list: EngineeringBomItem[]): EngineeringBomItem[] {
  const flat = (list || []).map((it) => {
    const copy: EngineeringBomItem = { ...it }
    delete copy.children
    if (Number(it.materialId) > 0 && it.materialSpecificationSource)
      copy.materialSpecification = autoSpecOf(it)
    if (copy.reviewStatus == null) copy.reviewStatus = BomItemReviewStatusEnum.DRAFT.value
    // 待移除行回填时必须继续带 removeRequested，否则保存会被当成“撤销移除”
    copy.removeRequested =
      copy.reviewStatus === BomItemReviewStatusEnum.PENDING_REMOVE.value ||
      copy.removeRequested === true
    if (copy.itemId == null) copy.itemId = nextTempItemId()
    return copy
  })
  return flat
}

/** 默认单位、零用量和临时行号不代表已录入；已保存行始终保留，避免误删历史/审核明细。 */
function hasDraftContent(row: EngineeringBomItem): boolean {
  if (Number(row.itemId) > 0 || Number(row.materialId) > 0 || hasLayoutMaterialDraft(row))
    return true
  const texts = [
    row.materialName,
    row.materialCode,
    row.specification,
    row.processName,
    row.remark,
    row.split,
    row.unitFactorBasis,
    row.unitFactorSource,
  ]
  if (texts.some((value) => String(value ?? '').trim())) return true
  const values = [
    row.processId,
    row.subBomId,
    row.moduleQty,
    row.baseQty,
    row.pitchMm,
    row.widthMm,
    row.lengthMm,
    row.unitFactor,
    row.minIssueQty,
    row.unitConsumption,
  ]
  return (
    values.some((value) => value != null) ||
    (Number(row.quantity) || 0) !== 0 ||
    (Number(row.lossRate) || 0) !== 0 ||
    (row.pcsPerPitch != null && row.pcsPerPitch !== 1) ||
    row.sourceType === 'make' ||
    (Number(row.actualIssueQty) || 0) !== 0 ||
    Boolean(row.unit && row.unit !== 'PCS')
  )
}
const draftRows = computed(() =>
  items.value.filter((row) => hasDraftContent(row) && !isPendingRemove(row))
)
const unlinkedRows = computed(() => draftRows.value.filter((row) => !(Number(row.materialId) > 0)))
const incompleteRows = computed(() =>
  draftRows.value.filter(
    (row) =>
      !row.materialName?.trim() ||
      !(Number(row.processId) > 0) ||
      (!hasRatioValues(row) && !hasPitchValues(row)) ||
      Boolean(consumptionInputError(row))
  )
)
function locatePending(rows: EngineeringBomItem[], reason: string) {
  const current = rows.findIndex((row) => row.itemId === currentRowKey.value)
  const row = rows[(current + 1) % rows.length]
  if (!row) return
  currentRowKey.value = row.itemId ?? undefined
  void markRowError(
    row,
    `第 ${items.value.indexOf(row) + 1} 行【${row.materialName || '未命名材料'}】${reason}`
  )
}

/**
 * 内部行 → 提交/对外数据（保序、写回 sortOrder）。
 * dev-20261022-017：保留负数临时 itemId 与 parentMaterialId —— 后端用临时 id 映射父子关系，
 * 新增子行必须能指到同批新增的父行。
 */
function toSubmitItems(list: EngineeringBomItem[], omitEmpty = false): EngineeringBomItem[] {
  return (list || [])
    .filter((row) => !omitEmpty || hasDraftContent(row))
    .map((it, idx) => {
      const copy: EngineeringBomItem = { ...it }
      if (Number(it.materialId) > 0 && it.materialSpecificationSource)
        copy.materialSpecification = autoSpecOf(it)
      delete copy.children
      // 组合：同一「项目」连续多行视为一组，组内除首行外都挂到首行（落库 parent_material_id）
      const leader = comboLeaderOf(it)
      copy.parentMaterialId = leader && leader !== it ? (leader.itemId ?? null) : null
      copy.sortOrder = idx + 1
      copy.removeRequested = !!it.removeRequested
      return copy
    })
}

/** 遍历树（含所有层级） */
/** 组合判定：连续且「项目」相同的行视为同一组合（项目为空视为未分组） */
const draftGroups = computed(() => bomGroupRows(items.value))

/** 每行的组合首行（组内其它行都挂到它），未分组返回 null */
const comboLeaderOf = (row: EngineeringBomItem): EngineeringBomItem | null => {
  const idx = items.value.indexOf(row)
  if (idx < 0) return null
  const entry = draftGroups.value[idx]
  const leader = draftGroups.value.find((group) => group.groupKey === entry.groupKey)?.item
  return leader && leader !== row ? leader : null
}

/** 序号列：组合序号（连续同项目为一组，1、2、3…）+ 组内合并 */
const comboRuns = computed(() => {
  return draftGroups.value
    .filter((group) => group.span > 0)
    .map((group) => ({ start: group.index, size: group.span, no: group.displayNumber }))
})

const comboNoOf = (index: number): number => {
  const run = comboRuns.value.find((r) => index >= r.start && index < r.start + r.size)
  return run ? run.no : 0
}

/** 拖拽手柄只在组合首行显示：整组拖动语义不变（dev-20261124-004）。 */
const isComboRunFirst = (index: number): boolean => {
  const run = comboRuns.value.find((r) => index >= r.start && index < r.start + r.size)
  return !run || index === run.start
}

/** 序号列合并：同一组合合并成一个单元格 */
const comboSpan = ({ rowIndex, columnIndex }: { rowIndex: number; columnIndex: number }) => {
  if (columnIndex !== 0) return [1, 1]
  const run = comboRuns.value.find((r) => rowIndex >= r.start && rowIndex < r.start + r.size)
  if (!run || run.size <= 1) return [1, 1]
  if (rowIndex !== run.start) return [0, 0]
  return [run.size, 1]
}

function walkTree(tree: EngineeringBomItem[], fn: (row: EngineeringBomItem) => void) {
  const walk = (nodes: EngineeringBomItem[]) => {
    nodes.forEach((n) => {
      fn(n)
      if (n.children?.length) walk(n.children)
    })
  }
  walk(tree || [])
}

/** 在树中查找节点 */
function findInTree(tree: EngineeringBomItem[], itemId: number): EngineeringBomItem | null {
  let found: EngineeringBomItem | null = null
  walkTree(tree, (n) => {
    if (Number(n.itemId) === itemId) found = n
  })
  return found
}

// ==================== 初始化 & 监听 ====================

// 初始化数据（使用浅比较避免无限循环）
let isUpdating = false

// 防抖处理内部变化（树 → 平铺提交）
const emitChange = debounce(() => {
  if (isUpdating) return
  isUpdating = true
  emit('update:modelValue', toSubmitItems(items.value))
  nextTick(() => {
    isUpdating = false
  })
}, 300)

watch(
  items,
  () => {
    emitChange()
  },
  { deep: true }
)

onMounted(() => {
  nextTick(() => {
    initSortable()
  })
})

onUnmounted(() => {
  emitChange.cancel()
  destroySortable()
  disposed = true
})

// ==================== 物料选择处理 ====================

/** 换料/解除档案身份时旧定额失效；首次关联原文保留原始比例。 */
function resetMaterialConsumption(row: EngineeringBomItem, identityChanged: boolean) {
  row.baseQty = undefined
  row.moduleQty = undefined
  row.pitchMm = null
  row.pcsPerPitch = 1
  row.quantity = 0
  row.appliedQty = undefined
  row.actualIssueQty = undefined
  row.minIssueQty = 0
  if (identityChanged) {
    row.subBomId = null
    row.sourceType = undefined
    row.split = ''
  }
  row.unitFactor = null
  row.unitFactorBasis = ''
  row.unitFactorSource = ''
}

/**
 * 物料选择处理
 */
const handleMaterialSelect = (material: InventoryMaterial, row: EngineeringBomItem) => {
  if (!material || props.readonly) return
  const identityChanged = Number(row.materialId) !== Number(material.materialId)
  // 首次关联只补齐物料档案，保留导入或手填的定额；已有物料换料/换单位才清理旧定额。
  if (
    Number(row.materialId) > 0 &&
    (identityChanged ||
      String(row.unit).toUpperCase() !== String(material.unit || 'PCS').toUpperCase())
  ) {
    resetMaterialConsumption(row, identityChanged)
  }
  row.archiveUnit = material.unit

  row.materialId = material.materialId || 0
  row.materialCode = material.materialCode
  row.materialName = material.materialName
  const autoSpec = material.specification ?? ''
  delete row.materialSpecificationSource
  row.materialSpecification = autoSpec
  row.specification = autoSpec
  row.unit = material.unit || 'PCS'
  row.materialType = material.rootType || undefined
  row.create = false
  recalcAppliedIssue(row)
  void loadAutoSpec(row)
}

/** 详情只更新档案对照值，不覆盖 BOM 行规格和用户输入。 */
function loadAutoSpec(row: EngineeringBomItem): Promise<void> {
  const key = String(row.itemId)
  const materialId = row.materialId
  const version = (specVersions.get(key) || 0) + 1
  specVersions.set(key, version)
  const request = (async () => {
    try {
      const response = await materialMasterApi.detail(materialId)
      if (!response.data) throw new Error('物料详情为空')
      const current = items.value.find((item) => String(item.itemId) === key)
      if (
        disposed ||
        !current ||
        current.materialId !== materialId ||
        specVersions.get(key) !== version
      )
        return
      const source = specificationSource(response.data)
      current.materialSpecificationSource = source
      current.materialSpecification = generateBomSpecification(source)
      current.archiveUnit = response.data.material?.unit || current.archiveUnit
      delete specErrors.value[key]
    } catch (error) {
      if (specVersions.get(key) === version) {
        specErrors.value[key] = true
        console.error('BOM物料档案读取失败:', error)
      }
    } finally {
      if (specVersions.get(key) === version) specRequests.delete(key)
    }
  })()
  specRequests.set(key, request)
  return request
}

let disposed = false

async function prepareSpecifications(): Promise<boolean> {
  await Promise.all(specRequests.values())
  await Promise.all(
    items.value
      .filter((row) => Number(row.materialId) > 0 && !isPendingRemove(row))
      .map((row) => loadAutoSpec(row))
  )
  const failed = items.value.find(
    (row) => !isPendingRemove(row) && specErrors.value[String(row.itemId)]
  )
  if (failed) {
    await markRowError(failed, `物料「${failed.materialName}」物料档案读取失败，请刷新重试`)
    return false
  }
  return true
}

/**
 * 模数变化时自动计算数量
 * 数量 = 基数 ÷ 模数
 */
const handleModuleQtyChange = (row: EngineeringBomItem) => {
  recalcAppliedIssue(row)
}

/**
 * 基数变化时自动计算数量
 * 数量 = 基数 ÷ 模数
 */
const handleBaseQtyChange = (row: EngineeringBomItem) => {
  recalcAppliedIssue(row)
}

/** 损耗率变化：重算应用料/实际投料 */
const handleLossRateChange = (row: EngineeringBomItem) => {
  recalcAppliedIssue(row)
}

/** 原始比例/损耗编辑只使旧快照失效；显示由只读接口返回，保存仍交后端重算。 */
const recalcAppliedIssue = (row: EngineeringBomItem) => {
  // 不在前端计算或回填派生数量；显示走只读接口，保存走原始模数/基数。
  row.quantityStale = true
}

/** 数量格式化（只读列展示） */
const formatQty = (v: any): string => {
  if (v === null || v === undefined || v === '') return '-'
  const n = Number(v)
  return Number.isNaN(n) ? String(v) : String(n)
}

// 监听外部数据变化，初始化数据（平铺 → 树形）
watch(
  () => props.modelValue,
  (newVal) => {
    if (isUpdating) return
    if (JSON.stringify(newVal) !== JSON.stringify(toSubmitItems(items.value))) {
      items.value = toFlatItems(newVal)
      expandedLayoutRows.value = []
      walkTree(items.value, matchProjectByName)
      // 初始化保留已保存快照；本次显示由只读试算接口返回。
    }
  },
  { immediate: true, deep: true }
)

// ==================== 物料操作 ====================

/**
 * 添加物料
 */
const handleAddItem = () => {
  if (items.value.length >= props.maxItems) {
    ElMessage.warning(`最多只能添加 ${props.maxItems} 个物料`)
    return
  }

  const newItem: EngineeringBomItem = {
    itemId: nextTempItemId(),
    bomId: props.bomId,
    parentMaterialId: null, // 根节点
    materialId: 0,
    materialCode: '',
    materialName: '',
    specification: '',
    unit: 'PCS',
    quantity: 0,
    lossRate: 0,
    appliedQty: 0,
    actualIssueQty: 0,
    moduleQty: undefined,
    baseQty: undefined,
    pitchMm: null,
    pcsPerPitch: 1,
    isCommon: true, // dev-1792056991945：新增行默认「整单通用」，选工序会自动取消
    remark: '',
    sortOrder: items.value.length + 1,
    create: false,
    reviewStatus: BomItemReviewStatusEnum.DRAFT.value,
    removeRequested: false,
  }

  items.value.push(newItem)

  // 滚动到新添加的行
  nextTick(() => {
    const lastRow = tableRef.value?.$el?.querySelector('.el-table__body tr:last-child')
    lastRow?.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
  })
}

/** 只重置编辑器草稿；不发业务删除请求，已有审核行由原保存流程处理。 */
function clearEditorItems() {
  emitChange.cancel()
  for (const [key, version] of specVersions) specVersions.set(key, version + 1)
  specRequests.clear()
  specErrors.value = {}
  syncFlags.value = {}
  creatingRow = null
  errorRowKey.value = null
  currentRowKey.value = undefined
  expandedLayoutRows.value = []
  selectedItems.value = []
  items.value = []
}

const handleClearAllItems = async () => {
  if (
    props.readonly ||
    !items.value.length ||
    clearConfirmPending.value ||
    syncLoading.value ||
    refreshLoading.value
  )
    return
  const keys = items.value.map((row) => row.itemId)
  const approved = items.value.filter(isApprovedRow).length
  const drafts = items.value.reduce(
    (total, row) => total + (props.layoutMaterialDrafts[String(row.itemId)]?.length || 0),
    0
  )
  const message =
    `将清空当前 ${keys.length} 条明细，BOM表头保留。请重新录入或导入后再保存。` +
    (drafts ? `同时丢弃 ${drafts} 条尚未另存的制造BOM投入草稿。` : '') +
    (approved ? `其中 ${approved} 条已审核明细保存后仍走移除审核流程。` : '')
  clearConfirmPending.value = true
  try {
    try {
      await ElMessageBox.confirm(message, '清空BOM明细', {
        confirmButtonText: '确认清空',
        cancelButtonText: '取消',
        type: 'warning',
        closeOnClickModal: false,
      })
    } catch {
      return
    }
    if (props.readonly) return
    if (
      syncLoading.value ||
      refreshLoading.value ||
      keys.length !== items.value.length ||
      items.value.some((row, index) => row.itemId !== keys[index])
    ) {
      ElMessage.warning('明细已变化或正在更新，请重新确认清空')
      return
    }
    clearEditorItems()
    emit('cleared')
    await nextTick()
    emitChange.flush()
    ElMessage.success('已清空当前明细，请重新录入或导入后保存')
  } finally {
    clearConfirmPending.value = false
  }
}

/**
 * 复制物料（平铺：复制为一行追加到末尾）
 */
const handleCopyItem = (item: EngineeringBomItem) => {
  const copyItem: EngineeringBomItem = JSON.parse(JSON.stringify(item))
  delete copyItem.children
  copyItem.itemId = nextTempItemId()
  copyItem.parentMaterialId = null
  copyItem.sortOrder = items.value.length + 1
  // 复制行重新走审核（dev-20261020-029）
  copyItem.reviewStatus = BomItemReviewStatusEnum.DRAFT.value
  copyItem.rejectReason = undefined
  copyItem.approvedFingerprint = undefined
  copyItem.approvedBy = undefined
  copyItem.approvedTime = undefined
  copyItem.removeConfirmed = false
  copyItem.removeRequested = false
  items.value.push(copyItem)
  ElMessage.success('复制成功')
}

/**
 * 删除物料（平铺列表）
 */
const handleDeleteItem = async (row: EngineeringBomItem) => {
  if (isPendingRemove(row)) {
    ElMessage.info('该行已标记待移除，需审核员确认')
    return
  }
  const approved = isApprovedRow(row)
  try {
    await ElMessageBox.confirm(
      approved
        ? `物料 "${row.materialName || row.materialCode || ''}" 已审核通过，删除将标记为「待移除」，审核员确认后才物理删除。确定继续吗？`
        : `确定要删除物料 "${row.materialName || row.materialCode || ''}" 吗？`,
      '提示',
      {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
    if (approved) {
      // 已通过行先标记待移除，保留行ID供审核员确认（dev-20261020-029 B）
      row.removeRequested = true
      row.reviewStatus = BomItemReviewStatusEnum.PENDING_REMOVE.value
      row.removeConfirmed = false
      ElMessage.success('已标记待移除，保存后由审核员确认')
      return
    }
    // 平铺列表：按行引用定位，失败兜底按 id（失败不谎报成功）
    let idx = items.value.indexOf(row)
    if (idx < 0) idx = items.value.findIndex((it) => Number(it.itemId) === Number(row.itemId))
    if (idx >= 0) {
      items.value.splice(idx, 1)
      ElMessage.success('删除成功')
    } else {
      ElMessage.warning('该行已不在列表中，删除未生效')
    }
  } catch {
    // 用户取消
  }
}

/** 撤销「待移除」：保存后后端按指纹恢复为审核通过/待审核 */
const handleUndoRemove = (row: EngineeringBomItem) => {
  row.removeRequested = false
  row.reviewStatus = row.approvedFingerprint
    ? BomItemReviewStatusEnum.APPROVED.value
    : BomItemReviewStatusEnum.PENDING.value
  ElMessage.success('已撤销移除，保存后生效')
}

/**
 * 重新排序
 */
const reorderItems = () => {
  items.value.forEach((item, idx) => {
    item.sortOrder = idx + 1
  })
}

// ==================== 拖拽排序（2026-10-10 dev-20261010-017：平铺表恢复 Sortable） ====================

let sortableInstance: Sortable | null = null
watch(
  () => props.readonly,
  (readonly) => {
    sortableInstance?.option('disabled', readonly)
  }
)

/** 初始化拖拽排序（拖手柄 .drag-handle；拖动后重排 items 并回写 sortOrder） */
const initSortable = () => {
  const el = tableRef.value?.$el?.querySelector(
    '.el-table__body-wrapper tbody'
  ) as HTMLElement | null
  if (!el) {
    // 表格未渲染完成时延迟重试
    setTimeout(() => initSortable(), 200)
    return
  }
  destroySortable()
  sortableInstance = Sortable.create(el, {
    disabled: props.readonly,
    handle: '.drag-handle',
    animation: 150,
    easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)',
    ghostClass: 'sortable-ghost',
    dragClass: 'sortable-drag',
    onStart: () => {
      tableRef.value?.$el?.classList.add('is-dragging')
    },
    onEnd: (evt: Sortable.SortableEvent) => {
      tableRef.value?.$el?.classList.remove('is-dragging')
      if (props.readonly) return
      const { oldIndex, newIndex } = evt
      if (oldIndex === undefined || newIndex === undefined || oldIndex === newIndex) return
      const newItems = [...items.value]
      const [moved] = newItems.splice(oldIndex, 1)
      newItems.splice(newIndex, 0, moved)
      newItems.forEach((it, idx) => {
        it.sortOrder = idx + 1
      })
      items.value = newItems
    },
  })
}

const destroySortable = () => {
  if (sortableInstance) {
    sortableInstance.destroy()
    sortableInstance = null
  }
}

/**
 * 刷新
 */
const handleRefresh = async () => {
  refreshLoading.value = true
  try {
    if (await prepareSpecifications()) ElMessage.success('物料档案对照值已刷新')
  } finally {
    refreshLoading.value = false
  }
}

// ==================== 全量同步（库存物料自动关联，dev-20261010-002） ====================
// 仅对「未关联」行按【名称+规格】回查物料库：唯一命中自动回填 materialId/materialCode/单位；
// 未匹配 / 多义行不进 item 对象，只记在 syncFlags，避免污染提交 payload。
const syncLoading = ref(false)
const syncFlags = ref<Record<string, 'AMBIGUOUS' | 'NOT_FOUND'>>({})

/** 当前行未关联物料（无 materialId 或无 materialCode） */
const isRowUnlinked = (row: EngineeringBomItem) =>
  !row.materialId || Number(row.materialId) <= 0 || !row.materialCode?.trim()

const handleSyncMaterials = async () => {
  if (!items.value.length) {
    ElMessage.warning('没有可同步的物料')
    return
  }
  // 只收集未关联的行（已关联的不动）
  const targets: EngineeringBomItem[] = []
  walkTree(items.value, (row) => {
    if (isRowUnlinked(row)) targets.push(row)
  })
  if (!targets.length) {
    syncFlags.value = {}
    ElMessage.info('没有未关联的物料，无需同步')
    return
  }

  syncLoading.value = true
  try {
    const payload: BomMaterialMatchItem[] = targets.map((row, i) => ({
      index: i,
      name: row.materialName || '',
      spec: row.specification || '',
    }))
    const res = await productBomApi.matchMaterials(payload)
    const results = res.data || []

    let matched = 0
    let notFound = 0
    let ambiguous = 0
    const flags: Record<string, 'AMBIGUOUS' | 'NOT_FOUND'> = {}
    results.forEach((r) => {
      const row = targets[r.index]
      if (!row) return
      if (r.status === 'MATCHED' && r.materialId) {
        // 唯一命中：回填 materialId / materialCode / 单位（名称保留 Excel 原文）
        row.materialId = r.materialId
        row.materialCode = r.materialCode || ''
        if (r.unit) row.unit = r.unit
        matched++
      } else if (r.status === 'AMBIGUOUS') {
        flags[String(row.itemId)] = 'AMBIGUOUS'
        ambiguous++
      } else {
        flags[String(row.itemId)] = 'NOT_FOUND'
        notFound++
      }
    })
    syncFlags.value = flags
    ElMessage.success(`同步完成：命中 ${matched}，未匹配 ${notFound}，多义待确认 ${ambiguous}`)
  } catch (error) {
    console.error('物料全量同步失败:', error)
    ElMessage.error('物料全量同步失败')
  } finally {
    syncLoading.value = false
  }
}

/** 未关联物料档案（导入/手工原文常见）：整行标红只作提示，不改变草稿保存规则。 */
const isMaterialUnlinked = (row: EngineeringBomItem): boolean => !(Number(row.materialId) > 0)

/** 制造BOM投入草稿行：未关联档案同样整行标红。 */
const draftRowClassName = ({ row }: { row: BomLayoutMaterial }): string =>
  Number(row.materialId) > 0 ? '' : 'bom-row-unlinked'

/** 行样式优先级：校验错误 > 单位不一致 > 待移除 > 未关联 > 全量同步提示 */
const rowClassName = ({ row }: { row: EngineeringBomItem }) => {
  if (errorRowKey.value != null && String(row.itemId) === String(errorRowKey.value)) {
    return 'bom-row-error'
  }
  if (unitMismatch(row)) return 'bom-row-error'
  if (isPendingRemove(row)) return 'bom-row-pending-remove'
  if (isMaterialUnlinked(row)) return 'bom-row-unlinked'
  const flag = syncFlags.value[String(row.itemId)]
  if (flag === 'AMBIGUOUS') return 'bom-row-ambiguous'
  if (flag === 'NOT_FOUND') return 'bom-row-unmatched'
  return ''
}

/** 校验失败：红行 + 滚动到可见；toast 只作补充。 */
async function markRowError(item: EngineeringBomItem, message: string) {
  errorRowKey.value = item.itemId ?? null
  currentRowKey.value = item.itemId ?? undefined
  ElMessage.warning(message)
  await nextTick()
  const table = tableRef.value?.$el as HTMLElement | undefined
  const row =
    table?.querySelector<HTMLElement>('tr.current-row') ||
    table?.querySelector<HTMLElement>('tr.bom-row-error')
  row?.scrollIntoView({ block: 'center', behavior: 'smooth' })
  row?.querySelector<HTMLInputElement>('.material-name-cell input')?.focus()
}

function handleRowClick(row: EngineeringBomItem) {
  currentRowKey.value = row.itemId ?? undefined
  if (errorRowKey.value != null && String(errorRowKey.value) === String(row.itemId)) {
    errorRowKey.value = null
  }
}

/** 行标黄原因（悬浮提示） */
const syncReasonText = (row: EngineeringBomItem): string => {
  const flag = syncFlags.value[String(row.itemId)]
  if (flag === 'AMBIGUOUS') return '库中存在多条同名同规格物料，请手动选择'
  if (flag === 'NOT_FOUND') return '库中未匹配到同名同规格物料'
  return ''
}

// 物料建档：保存独立物料档案后回填当前行
const materialFormVisible = ref(false)
const materialPreset = ref({ materialName: '', specification: '', unit: 'PCS' })

let creatingRow: EngineeringBomItem | null = null

const handleMaterialClear = (row: EngineeringBomItem) => {
  if (props.readonly) return
  row.materialId = 0
  row.materialCode = ''
  row.materialName = ''
  row.specification = ''
  row.materialSpecification = undefined
  delete row.materialSpecificationSource
  specVersions.set(String(row.itemId), (specVersions.get(String(row.itemId)) || 0) + 1)
  specRequests.delete(String(row.itemId))
  delete specErrors.value[String(row.itemId)]
  row.unit = 'PCS'
  row.archiveUnit = undefined
  row.subBomId = null
  row.sourceType = undefined
  row.unitFactor = null
  row.unitFactorBasis = ''
  row.unitFactorSource = ''
  row.materialType = undefined
  row.create = false
}

const handleCreateMaterial = (row: EngineeringBomItem, keyword: string) => {
  creatingRow = row
  materialPreset.value = {
    materialName: keyword,
    specification: row.specification || '',
    unit: row.unit || 'PCS',
  }
  materialFormVisible.value = true
}

const handleMaterialCreated = (material: InventoryMaterial) => {
  if (!material.materialId) {
    ElMessage.warning('物料已建档，请按名称搜索后选择')
    return
  }
  // 父表回填可能重建行对象，按稳定的明细ID找到当前行。
  const row =
    creatingRow?.itemId == null ? creatingRow : findInTree(items.value, Number(creatingRow.itemId))
  if (row) handleMaterialSelect(material, row)
  creatingRow = null
}

/**
 * 复制 物料名 · 规格 · 编码 到剪贴板
 * （物料名称是 el-select，文本选不中，给个显式复制）
 */
function copyMaterial(row: EngineeringBomItem) {
  const text = [row.materialName, row.specification, row.materialCode]
    .filter((v) => v != null && String(v).trim() !== '')
    .join(' · ')
  if (!text) {
    ElMessage.warning('无内容可复制')
    return
  }
  const done = () => ElMessage.success(`已复制：${text}`)
  const clip = navigator.clipboard
  if (clip && typeof clip.writeText === 'function') {
    clip
      .writeText(text)
      .then(done)
      .catch(() => {
        if (fallbackCopy(text)) done()
        else ElMessage.warning('复制失败，请手动选择')
      })
  } else if (fallbackCopy(text)) {
    done()
  } else {
    ElMessage.warning('复制失败，请手动选择')
  }
}

/** 非安全上下文（http 内网）下 navigator.clipboard 不可用时的兜底 */
function fallbackCopy(text: string): boolean {
  try {
    const ta = document.createElement('textarea')
    ta.value = text
    ta.style.position = 'fixed'
    ta.style.opacity = '0'
    document.body.appendChild(ta)
    ta.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(ta)
    return ok
  } catch {
    return false
  }
}

// ==================== 表格事件 ====================

const handleSelectionChange = (selection: EngineeringBomItem[]) => {
  selectedItems.value = selection
}

// ==================== 批量重置 ====================

/**
 * 重置所有行的宽度为0
 */
const resetAllWidth = () => {
  walkTree(items.value, (item) => {
    item.widthMm = 0
  })
  ElMessage.success('已重置所有宽度为0')
}

/**
 * 重置所有行的长度为0
 */
const resetAllLength = () => {
  walkTree(items.value, (item) => {
    item.lengthMm = 0
  })
  ElMessage.success('已重置所有长度为0')
}

// ==================== 工具函数 ====================

/**
 * 根据单位获取数量步进值
 * 个(PCS)、套(SET) 为整数步进，其他为小数步进
 */
const getQuantityStep = (unit: string) => {
  return unit === 'PCS' || unit === 'SET' ? 1 : 0.1
}

// ==================== 暴露方法 ====================

defineExpose({
  prepareSpecifications,
  getItems: () => toSubmitItems(items.value, true),
  /** 采用制造方案后按稳定 itemId 回填该行（只改指定行，不动其他行/分组） */
  updateItem: (itemId: number, patch: Partial<EngineeringBomItem>): boolean => {
    const row = items.value.find((item) => Number(item.itemId) === Number(itemId))
    if (!row) return false
    Object.assign(row, patch)
    return true
  },
  showManufacturing,
  handleManufacturing,
  clearItems: clearEditorItems,
  validateItems: (): boolean => {
    if (toSubmitItems(items.value, true).length === 0) {
      ElMessage.warning('请至少添加一个物料')
      return false
    }

    const failures: Array<{ item: EngineeringBomItem; message: string }> = []
    walkTree(items.value, (item) => {
      if (failures.length) return
      if (isPendingRemove(item) || !hasDraftContent(item)) return
      if (specRequests.has(String(item.itemId)) || specErrors.value[String(item.itemId)]) {
        failures.push({
          item,
          message: `物料「${item.materialName}」物料档案尚未读取，请稍后或刷新重试`,
        })
        return
      }
      const inputError = consumptionInputError(item)
      if (inputError) {
        failures.push({ item, message: `物料 "${item.materialName}" ${inputError}` })
        return
      }
      if (Number(item.materialId) > 0 && (item.specification ?? '') !== autoSpecOf(item)) {
        failures.push({ item, message: '规格与物料档案不一致，请在物料名称列重新选料' })
        return
      }
      // 草稿允许缺名称、档案或项目；提交/审核由后端统一检查完整性。
    })

    if (failures.length) {
      const [failure] = failures
      void markRowError(failure.item, failure.message)
      return false
    }
    errorRowKey.value = null
    return true
  },
  reorderItems,
})
</script>

<style scoped lang="scss">
/* 编辑行/错误行（dev-20261022-020）：点中=系统浅蓝，聚焦=蓝色左边框，错误=红色优先 */
.bom-item-table :deep(.el-table__body tr:focus-within > td) {
  background: #ecf5ff !important;
}
.bom-item-table :deep(.el-table__body tr:focus-within) {
  box-shadow: inset 3px 0 0 #409eff;
}
.bom-item-table :deep(.el-table__body tr.bom-row-error > td) {
  background: #fef0f0 !important;
}
.bom-item-table :deep(.el-table__body tr.bom-row-error) {
  box-shadow: inset 3px 0 0 #f56c6c;
}

.bom-item-table :deep(.el-input-number) {
  width: 100%;
}
.material-code {
  display: block;
  color: var(--el-text-color-secondary);
  font-size: 11px;
  margin-top: 4px;
}
.bom-item-editor {
  width: 100%;
  background: #fff;
  border-radius: 8px;
  padding: 16px;
}

.split-unit {
  margin-left: 4px;
  font-size: 12px;
  color: #909399;
}

.editor-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  padding: 12px 16px;
  background: linear-gradient(135deg, #f5f7fa 0%, #f0f2f5 100%);
  border-radius: 8px;

  .header-left {
    display: flex;
    gap: 12px;
  }

  .header-right {
    display: flex;
    gap: 16px;
    align-items: center;
  }
}

.bom-item-table {
  overflow-x: auto;

  // 拖拽相关样式
  :deep(.el-table__row) {
    &.sortable-ghost {
      opacity: 0.4;
      background-color: #e6f7ff !important;
    }

    &.sortable-drag {
      background-color: #f0f9ff !important;
      box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
    }
  }

  &.is-dragging :deep(.el-table__body-wrapper tbody tr) {
    cursor: grabbing;
  }

  :deep(.el-input-number) {
    width: 100%;

    .el-input-number__decrease,
    .el-input-number__increase {
      background: #f5f7fa;
    }
  }

  :deep(.el-input) {
    width: 100%;
  }

  // [MOD] 表格 cell padding 设为 0，消除表格与组件间的间距
  :deep(.el-table__cell) {
    padding: 0 !important;
    .cell {
      padding: 0 !important;
    }
  }

  :deep(.el-table__row:hover) {
    background-color: #f5f7fa;
  }

  // 全量同步：未匹配标浅黄 / 多义待确认标深黄（dev-20261010-002）
  :deep(.el-table__body tr.bom-row-unmatched > td) {
    background-color: #fdf6ec !important;
  }

  :deep(.el-table__body tr.bom-row-ambiguous > td) {
    background-color: #ffe7ba !important;
  }

  // 未关联物料档案：整行标红（快速模式导入/手工原文，dev-20261205-004）
  :deep(.el-table__body tr.bom-row-unlinked > td) {
    background-color: #fef0f0 !important;
    color: #f56c6c;
  }

  :deep(.el-table__body tr.bom-row-unlinked) {
    box-shadow: inset 3px 0 0 #f56c6c;
  }

  // 待移除行：整行置灰并禁用编辑（保留可见，等待审核员确认）
  :deep(.el-table__body tr.bom-row-pending-remove > td) {
    background-color: #f4f4f5 !important;
    color: #909399;
  }

  :deep(.el-table__body tr.bom-row-pending-remove > td:not(:last-child)) {
    opacity: 0.6;
    pointer-events: none;
  }

  .sync-warn-icon {
    margin-left: 4px;
    color: #e6a23c;
    vertical-align: middle;
    cursor: help;
  }

  // 表头列按钮样式
  .column-header {
    display: flex;
    align-items: center;
    gap: 2px;
    white-space: nowrap;

    :deep(.el-button) {
      padding: 0;
      min-height: auto;
      font-size: 12px;
    }
  }
}

// 序号：纯编号，居中
.row-index {
  font-size: 13px;
  color: #606266;
  min-width: 16px;
  text-align: center;
}

// 拖拽手柄（操作列最左）：整组拖动入口
.drag-handle {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  margin-right: 8px;
  border-radius: 4px;
  color: #c0c4cc;
  cursor: grab;
  user-select: none;
  vertical-align: middle;
  transition:
    color 0.2s,
    background-color 0.2s;

  .el-icon {
    font-size: 16px;
  }

  &:hover {
    color: #409eff;
    background-color: #ecf5ff;
  }

  &:active {
    cursor: grabbing;
  }
}

// 非组合首行（或只读）留位，保证操作按钮对齐
.drag-handle-placeholder {
  display: inline-block;
  width: 24px;
  margin-right: 8px;
  vertical-align: middle;
}

// 响应式适配
@media (max-width: 768px) {
  .bom-item-editor {
    padding: 12px;
  }

  .editor-header {
    flex-direction: column;
    gap: 12px;

    .header-left,
    .header-right {
      width: 100%;
      justify-content: center;
    }
  }
}

.group-parent-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.material-name-cell {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 4px;
}
.material-name-cell > :first-child {
  flex: 1;
  min-width: 0;
}

.row-status-cell {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.reject-icon {
  color: var(--el-color-danger);
  cursor: help;
}
.bom-item-table :deep(.el-table__body-wrapper .el-scrollbar__view) {
  padding-bottom: 12px;
}
</style>
