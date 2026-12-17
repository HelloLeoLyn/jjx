<template>
  <div class="wb-page">
    <!-- 样品单信息（含接单/拒单 + 图纸上传，dev-20260811-008） -->
    <SampleInfoCard
      ref="infoCardRef"
      :readonly="!canWriteCurrent"
      :display-round="Number(activeRound) || card.sampleRound || 1"
      :card="card"
      :done-count="doneCount"
      :plan-count="totalCount"
      :summary="summary"
      :saving="saving"
      :customer-file-list="customerFileList"
      @return="returnVisible = true"
      @history-copy="handleOpenCopy"
      @clear="handleClearCurrentRound"
      @transfer="runCurrentAction(handleTransfer)"
      @back="goBack"
      @reject="handleReject"
      @view-inquiry="openInquiryDetail"
      @view-quotation="openQuotationDetail"
    />
    <SamplePickDialog ref="samplePickDialog" @success="loadPickStatus" />
    <SampleReturnDialog
      v-model="returnVisible"
      :sample-order-id="orderId"
      :sample-order-no="card.orderNo"
      @success="refreshReturnStock"
    />
    <!-- 轮次切换（全局，冲型组装/印刷共用，2026-08-12 布局调整） -->
    <el-tabs v-model="activeRound" style="margin-bottom: 10px">
      <el-tab-pane
        v-for="r in roundList"
        :key="r.roundNo"
        :name="String(r.roundNo)"
        :label="`Round ${r.roundNo}${r.roundNo === (card.sampleRound || 1) ? '（当前）' : ''}`"
      />
    </el-tabs>

    <el-tabs v-model="activeView" class="view-tabs">
      <el-tab-pane label="方案编制" name="plan" />
      <el-tab-pane label="打样执行" name="execution" />
    </el-tabs>

    <template v-if="isCurrentRound">
      <div v-if="canViewInk && activeView === 'plan'" class="wb-ink-entry">
        <el-button size="small" @click="openInk()">打样油墨</el-button>
      </div>
      <el-alert
        v-if="planEditor.hasUnsavedChanges"
        type="warning"
        :closable="false"
        show-icon
        title="工序计划有未保存修改，请在方案编制中保存；切换视图会保留当前修改。"
        style="margin-bottom: 12px"
      />
      <SamplePlanView
        v-show="activeView === 'plan'"
        v-model:major-category="majorCategory"
        :can-pick="canGeneratePick"
        @generate-pick="openSamplePick"
      >
        <template #assembly>
          <SampleProcessPlanEditor
            :readonly="readonlyMode"
            :controller="planEditor"
            v-model:active-plan-tab="activePlanTab"
          />
        </template>
        <template #print>
          <PrintProcessPanel
            :readonly="readonlyMode"
            :product-id="productId"
            :print-list="printList"
            :saving-plan="savingPlan"
            :parse-materials="parseMaterials"
            :add-print-row="addPrintRow"
            :remove-print-row="removePrintRow"
            :move-print-row="movePrintRow"
            :save-plan="savePlan"
          />
        </template>
        <template #materials>
          <BomPanel
            :readonly="readonlyMode"
            :bom-list="bomList"
            :projects="allProcesses"
            :show-transfer="false"
            @update="updateMaterial"
            @remove="removeMaterial"
            @add="addMaterial"
            @select="onBomMaterialSelected"
            @clear="clearBomMaterial"
          />
        </template>
        <template #note>
          <p class="save-hint">「保存打样方案」一起保存工序、印刷、BOM和工程备注。</p>
          <NoteFilesPanel :readonly="readonlyMode" v-model="form.note" :saving="savingPlan" />
        </template>
      </SamplePlanView>
      <!-- 打样执行视图 -->
      <SampleExecutionView
        v-show="activeView === 'execution'"
        :readonly="readonlyMode"
        :order-id="orderId"
        :round-no="card.sampleRound || 1"
        :plan-list="planList"
        :print-list="printList"
        :format-time="formatTime"
        :parse-materials="parseMaterials"
        :saving="saving"
        :advance-print="advancePrint"
        :advance-plan="advancePlan"
        :exec-block-reason="execBlockReason"
        :print-block-reason="printBlockReason"
        :pick-status="pickStatus"
        :can-pick="canGeneratePick"
        :open-ink="openInk"
        @generate-pick="openSamplePick"
        @mark-ready="runCurrentAction(handleMarkReady)"
        @view-files="showFiles"
      />
    </template>
    <template v-else>
      <el-tabs v-model="majorCategory">
        <el-tab-pane label="🛠 冲型组装" name="ASSEMBLY">
          <div class="round-readonly">
            <el-alert
              type="info"
              :closable="false"
              show-icon
              style="margin-bottom: 12px"
              title="历史轮次（只读）"
              description="该轮次已归档，如需调整请在当前轮次重新打样"
            />
            <div v-if="activeRoundData" style="margin-bottom: 12px">
              <el-tag
                :type="
                  activeRoundData.result === 'confirmed'
                    ? 'success'
                    : activeRoundData.result === 'rejected'
                      ? 'danger'
                      : 'info'
                "
              >
                {{
                  activeRoundData.result === 'confirmed'
                    ? '✅ 已确认'
                    : activeRoundData.result === 'rejected'
                      ? '⛔ 已退回'
                      : '🔄 进行中'
                }}
              </el-tag>
              <span
                v-if="activeRoundData.rejectReason"
                style="margin-left: 8px; color: #f56c6c; font-size: 13px"
              >
                退回原因：{{ activeRoundData.rejectReason }}
              </span>
              <span
                v-if="activeRoundData.engineeringNote"
                style="margin-left: 12px; color: #606266; font-size: 13px"
              >
                工艺参数：{{ activeRoundData.engineeringNote }}
              </span>
            </div>
            <el-card shadow="never" style="margin-bottom: 16px">
              <template #header><span style="font-weight: 600">📜 工序快照</span></template>
              <el-timeline v-if="activeRoundProcesses.length" style="padding-left: 2px">
                <el-timeline-item
                  v-for="(p, i) in activeRoundProcesses"
                  :key="i"
                  :timestamp="formatTime(p.startTime)"
                  placement="top"
                  :type="i === activeRoundProcesses.length - 1 ? 'primary' : 'info'"
                >
                  <div style="font-size: 13px">
                    <span style="font-weight: 600">{{ p.processName }}</span>
                    <span
                      v-if="p.durationMinutes"
                      style="margin-left: 8px; color: #606266; font-size: 12px"
                      >⏱ {{ p.durationMinutes }}分钟</span
                    >
                    <span
                      v-if="p.operator"
                      style="margin-left: 8px; color: #909399; font-size: 12px"
                      >操作人：{{ p.operator }}</span
                    >
                    <div
                      v-if="p.processNote"
                      style="color: #606266; font-size: 12px; margin-top: 2px"
                    >
                      🔧 {{ p.processNote }}
                    </div>
                    <div v-if="p.materials" style="margin-top: 2px">
                      <el-tag
                        v-for="(m, mi) in parseMaterials(p.materials)"
                        :key="mi"
                        size="small"
                        type="info"
                        style="margin-right: 4px"
                        >{{ m.name }}{{ m.spec ? ' ' + m.spec : ''
                        }}{{ m.qty ? ' ×' + m.qty : '' }}</el-tag
                      >
                    </div>
                  </div>
                </el-timeline-item>
              </el-timeline>
              <div v-else style="color: #999; font-size: 13px">该轮次无工序快照</div>
            </el-card>
            <el-card shadow="never">
              <template #header><span style="font-weight: 600">🧾 BOM 物料快照</span></template>
              <el-table
                v-if="activeRoundBom.length"
                :data="activeRoundBom"
                size="small"
                border
                style="width: 100%"
              >
                <el-table-column prop="process" label="工序" width="90" />
                <el-table-column prop="name" label="材料" min-width="140" />
                <el-table-column label="项目" min-width="130">
                  <template #default="{ row }">{{ roundBomProjects(row) }}</template>
                </el-table-column>
                <el-table-column prop="spec" label="规格" min-width="110" />
                <el-table-column prop="moduleQty" label="模数" width="70" />
                <el-table-column label="跳距" width="100">
                  <template #default="{ row }">{{ row.split || '—' }}</template>
                </el-table-column>
                <el-table-column prop="baseQty" label="基数" width="70" />
                <el-table-column prop="unit" label="单位" width="70" />
              </el-table>
              <div v-else style="color: #999; font-size: 13px">该轮次无物料快照</div>
            </el-card>
          </div>
        </el-tab-pane>
        <el-tab-pane label="🖨️ 印刷" name="PRINT">
          <div class="round-readonly">
            <el-alert
              type="info"
              :closable="false"
              show-icon
              style="margin-bottom: 12px"
              title="历史轮次（只读）"
              description="该轮次已归档，印刷工序请查看下方快照"
            />
            <el-card shadow="never">
              <template #header><span style="font-weight: 600">🖨️ 印刷工序快照</span></template>
              <el-table
                v-if="activeRoundPrintList.length"
                :data="activeRoundPrintList"
                size="small"
                border
                style="width: 100%"
              >
                <el-table-column prop="processName" label="印刷名称" min-width="130" />
                <el-table-column label="参数" min-width="200">
                  <template #default="{ row }">
                    <el-tag
                      v-for="(v, k) in printParamsOf(row)"
                      :key="k"
                      size="small"
                      type="info"
                      style="margin-right: 4px"
                      >{{ k }}: {{ v }}</el-tag
                    >
                  </template>
                </el-table-column>
                <el-table-column label="材料" min-width="160">
                  <template #default="{ row }">
                    <el-tag
                      v-for="(m, i) in parseMaterials(row.materials)"
                      :key="i"
                      size="small"
                      style="margin-right: 4px"
                      >{{ m.name }}</el-tag
                    >
                    <span v-if="!parseMaterials(row.materials).length" style="color: #c0c4cc"
                      >无</span
                    >
                  </template>
                </el-table-column>
                <el-table-column label="状态" width="80" align="center">
                  <template #default="{ row }">
                    <el-tag
                      :type="
                        row.status === SampleProcessStatusEnum.DONE.value
                          ? 'success'
                          : row.status === SampleProcessStatusEnum.DOING.value
                            ? 'warning'
                            : 'info'
                      "
                      size="small"
                    >
                      {{
                        row.status === SampleProcessStatusEnum.DONE.value
                          ? '完成'
                          : row.status === SampleProcessStatusEnum.DOING.value
                            ? '进行中'
                            : '待做'
                      }}
                    </el-tag>
                  </template>
                </el-table-column>
              </el-table>
              <div v-else style="color: #999; font-size: 13px">该轮次无印刷工序</div>
            </el-card>
          </div>
        </el-tab-pane>
      </el-tabs>
      <DefectRecordPanel readonly compact :order-id="orderId" :round-no="Number(activeRound)" />
    </template>

    <!-- 打样油墨闭环：来源校验、预占、记用墨、按原记录退回；入口只在当前轮次 -->
    <el-dialog v-model="inkVisible" title="打样油墨" width="min(1120px, 96vw)" append-to-body destroy-on-close>
      <SampleInkPanel
        v-if="inkVisible"
        :order-id="orderId"
        :round-no="Number(activeRound) || card.sampleRound || 1"
        :print-list="printList"
        :sample-status="card.sampleStatus"
        :readonly="readonlyMode"
        :focus-process-id="inkFocusProcessId"
      />
    </el-dialog>
    <!-- 来源单据查看弹窗：有销售查看权限 → 复用询价/报价单列表页同一套详情组件；无权限（工程角色）→ 收敛摘要弹窗（任务1438，不离开工作台） -->
    <QuotationDetailDialog
      v-model="quotationDetailVisible"
      :quotation-id="quotationDetailId"
      :is-sensitive="false"
    />
    <InquiryDetailDialog v-model="inquiryDetailVisible" :inquiry-id="inquiryDetailId" />
    <SourceDocSummaryDialog
      v-model="sourceDocVisible"
      :doc-type="sourceDocType"
      :order-id="orderId"
    />

    <!-- 卡片标准工序追加选择器（多选，任意结构） -->
    <el-dialog
      v-model="cardPickerVisible"
      title="＋ 添加标准工序（可多选）"
      width="620px"
      append-to-body
    >
      <WorkProjectPicker v-model="cardPickerIds" @confirm="onCardPickerConfirm" />
    </el-dialog>

    <!-- 下标输入弹窗（DEV-777，仿工艺路线） -->
    <el-dialog v-model="indexDialogVisible" title="输入下标数字" width="380px" append-to-body>
      <div style="font-size: 13px; color: #606266; margin-bottom: 12px">
        标准工序 <b>{{ indexDialogName }}</b> 带下标，请输入下标数字（正整数）：
      </div>
      <el-input-number
        v-model="indexDialogValue"
        :min="1"
        :max="999"
        :precision="0"
        controls-position="right"
        style="width: 100%"
        placeholder="如 4 显示为 ④"
      />
      <template #footer>
        <el-button @click="indexDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!indexDialogValue" @click="confirmIndexDialog"
          >确定</el-button
        >
      </template>
    </el-dialog>

    <!-- 物料建档弹窗 -->
    <MaterialFormDialog
      v-model="materialCreateVisible"
      :preset-data="materialPreset"
      @success="onMaterialCreated"
    />

    <!-- 打样转标准·轻量版弹窗（DEV-764：资料转移统一入口） -->
    <SampleTransferDialog
      v-model="transferDialogVisible"
      :order-id="orderId"
      @success="onTransferSuccess"
    />

    <!-- 复制打样方案弹窗（2026-09-05：本单历史轮 / 其他样品单 两源统一） -->
    <el-dialog v-model="historyCopyVisible" title="📋 复制打样方案" width="680px" append-to-body>
      <div v-if="planSources.length" class="saved-plan-sources">
        <b>本轮已导入来源（保存后保留）</b>
        <p v-for="source in planSources" :key="source.sourceKey">
          <template v-if="source.type === 'PRODUCT'">{{ source.productCode }} · 规范 {{ source.workSpecVersionNo }}（ID {{ source.workSpecVersionId }}） · BOM {{ source.bomVersion }} · 路线 {{ source.routingVersion }}</template>
          <template v-else>样品单 ID {{ source.orderId }} · Round {{ source.roundNo }}</template>
          · {{ source.importedAt || '待保存' }}
        </p>
      </div>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="复制工序计划（工序/分组/材料/印刷参数）到当前轮，追加到现有卡片后面，保存后生效"
        style="margin-bottom: 12px"
      />
      <el-tabs v-model="copySourceTab">
        <!-- 来源1：本单历史轮次（退回重做迭代：可任选历史某轮） -->
        <el-tab-pane v-if="Number(card.sampleRound || 1) > 1" label="本单历史轮" name="round">
          <el-table
            :data="roundList.filter((r: any) => Number(r.roundNo) < Number(card.sampleRound || 1))"
            size="small"
            border
            stripe
            max-height="300"
            highlight-current-row
            @current-change="(row: any) => (historySelectedRound = row)"
          >
            <el-table-column width="46" align="center">
              <template #default="{ row }">
                <el-radio
                  :model-value="historySelectedRound?.roundNo"
                  :value="row.roundNo"
                  @change="historySelectedRound = row"
                  ><span
                /></el-radio>
              </template>
            </el-table-column>
            <el-table-column prop="roundNo" label="轮次" width="80" align="center" />
            <el-table-column label="结果" width="120">
              <template #default="{ row }">
                <el-tag v-if="row.result === 'rejected'" size="small" type="danger"
                  >⛔ 已退回</el-tag
                >
                <el-tag v-else-if="row.result === 'confirmed'" size="small" type="success"
                  >✅ 已确认</el-tag
                >
                <el-tag v-else size="small" type="info">进行中</el-tag>
              </template>
            </el-table-column>
            <el-table-column
              prop="rejectReason"
              label="退回原因"
              min-width="200"
              show-overflow-tooltip
            />
          </el-table>
        </el-tab-pane>
        <!-- 来源2：其他样品单（跨单借鉴，原名"从历史打样复制"） -->
        <el-tab-pane label="其他样品单" name="order">
          <el-table
            v-loading="historyLoading"
            :data="historyOrders"
            size="small"
            border
            stripe
            max-height="300"
            highlight-current-row
            @current-change="(row: any) => (historySelected = row)"
          >
            <el-table-column width="46" align="center">
              <template #default="{ row }">
                <el-radio
                  :model-value="historySelected?.orderId"
                  :value="row.orderId"
                  @change="historySelected = row"
                  ><span
                /></el-radio>
              </template>
            </el-table-column>
            <el-table-column prop="orderNo" label="样品单号" width="150" />
            <el-table-column prop="customerName" label="客户" min-width="130" />
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag size="small" :type="sampleStatusTag(row.sampleStatus)">
                  {{ sampleStatusText(row.sampleStatus) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="sampleRound" label="轮次" width="70" align="center" />
            <el-table-column prop="orderDate" label="日期" width="110" />
          </el-table>
        </el-tab-pane>
        <!-- 来源3：成品方案（该产品同一已发布规范的 BOM + 工艺路线，只读带出） -->
        <el-tab-pane label="成品方案" name="product">
          <div v-loading="productPlanLoading" style="min-height: 80px">
            <template v-if="productPlan && productPlan.eligible">
              <p>已发布作业规范：{{ productPlan.workSpecVersionNo }}（ID {{ productPlan.workSpecVersionId }}） · 产品 ID {{ productPlan.productId }}</p>
              <el-descriptions :column="2" border size="small">
                <el-descriptions-item label="产品">
                  {{ productPlan.productCode || '-' }} {{ productPlan.productName || '' }}
                </el-descriptions-item>
                <el-descriptions-item label="BOM">
                  {{ productPlan.bomVersion || '-' }}（ID {{ productPlan.bomId }}）
                  <el-tag size="small" type="success">已批准</el-tag>
                </el-descriptions-item>
                <el-descriptions-item label="工艺路线">
                  {{ productPlan.routingVersion || '-' }}（ID {{ productPlan.routingId }}）
                  <el-tag size="small" type="success">已批准</el-tag>
                </el-descriptions-item>
                <el-descriptions-item label="带出内容">
                  工序 {{ productPlan.processCount || 0 }} 道 · 材料
                  {{ planMaterialTotal }} 条
                  <template v-if="planUnlinkedCount === planMaterialTotal"
                    >（完整带入独立材料，保留关联项目）</template
                  >
                  <template v-else-if="planUnlinkedCount"
                    >（其中 {{ planUnlinkedCount }} 条未分配，带出后进「独立材料」）</template
                  >
                </el-descriptions-item>
              </el-descriptions>
              <div style="font-size: 12px; color: #909399; margin-top: 10px; line-height: 1.6">
                带出的是<b>可编辑参考行</b>，保存后生效；产品后续升版不会自动同步。材料编码随行携带。
              </div>
              <el-alert
                v-if="(productPlan.unlinkedMaterials?.length || 0) > 0"
                :type="planPendingNames ? 'warning' : 'info'"
                :closable="false"
                show-icon
                style="margin-top: 10px"
                :title="
                  planPendingNames
                    ? `有 ${planPendingNames.split('、').length} 条材料未挂工序`
                    : `有 ${planCommonNames.split('、').length} 条整单通用材料`
                "
              >
                <div style="font-size: 12px; line-height: 1.6">
                  <template v-if="planPendingNames"
                    >未挂工序：{{ planPendingNames }}<br
                  /></template>
                  <template v-if="planCommonNames">整单通用：{{ planCommonNames }}<br /></template>
                  带出时全部保留，对不上工序的会放进「独立材料」区，请按需分配到工序（不会静默丢失）。
                </div>
              </el-alert>
            </template>
            <el-alert
              v-else-if="!productPlanLoading"
              type="warning"
              :closable="false"
              show-icon
              :title="productPlan?.reason || '该产品无完整已发布规范，不能带出'"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
      <template #footer>
        <el-radio-group v-model="copyOverwrite" size="small" style="margin-right: 12px">
          <el-radio-button :value="false">追加到现有</el-radio-button>
          <el-radio-button :value="true">覆盖当前轮</el-radio-button>
        </el-radio-group>
        <el-button @click="historyCopyVisible = false">取消</el-button>
        <el-button
          v-if="copySourceTab === 'round'"
          type="primary"
          :disabled="!canWriteCurrent || !historySelectedRound"
          :loading="copyPrevLoading"
          @click="runCurrentAction(() => copyRoundFrom(Number(historySelectedRound?.roundNo)))"
        >
          复制选中轮到当前
        </el-button>
        <el-button
          v-else-if="copySourceTab === 'product'"
          type="primary"
          :disabled="!canWriteCurrent || !productPlan?.eligible"
          :loading="productPlanCopying"
          @click="runCurrentAction(confirmProductPlanCopy)"
        >
          复制方案到当前轮
        </el-button>
        <el-button
          v-else
          type="primary"
          :disabled="!canWriteCurrent || !historySelected"
          :loading="historyCopying"
          @click="runCurrentAction(confirmHistoryCopy)"
        >
          复制到当前
        </el-button>
      </template>
    </el-dialog>

    <!-- 批量添加材料弹窗 -->
    <el-dialog v-model="batchMaterialVisible" title="批量添加材料" width="460px" append-to-body>
      <MaterialSelector
        v-if="batchMaterialVisible"
        :material-id="batchMaterial?.materialId"
        :material-name="batchMaterial?.materialName"
        :specification="batchMaterial?.specification"
        :material-code="batchMaterial?.materialCode"
        show-material-code
        browse-on-focus
        :keep-text-on-blur="false"
        :allow-create="false"
        @select="(material) => batchMaterial = material"
        @clear="batchMaterial = null"
      />
      <div style="font-size: 12px; color: #909399; margin-top: 8px">
        将添加到 {{ batchSelected.size }} 张选中卡片的材料列表
      </div>
      <template #footer>
        <el-button @click="batchMaterialVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!batchMaterial" @click="confirmBatchMaterial"
          >添加</el-button
        >
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { sampleOrderApi } from '@/api/sales/sampleOrder'
import { useSampleWorkbench } from './composables/useSampleWorkbench'
import { countPlanMaterials } from './composables/planCounts'
import MaterialFormDialog from '@/components/inventory/MaterialFormDialog.vue'
import WorkProjectPicker from '@/views/sales/sample-order/components/WorkProjectPicker.vue'
import SampleTransferDialog from '@/views/sales/sample-order/components/SampleTransferDialog.vue'
import SampleInfoCard from './components/SampleInfoCard.vue'
import SampleReturnDialog from './components/SampleReturnDialog.vue'
import QuotationDetailDialog from '@/views/sales/quotation/components/QuotationDetailDialog.vue'
import InquiryDetailDialog from '@/views/sales/inquiry/components/InquiryDetailDialog.vue'
import SourceDocSummaryDialog from './components/SourceDocSummaryDialog.vue'
import { hasPermi } from '@/directives'
import SampleProcessPlanEditor from './components/SampleProcessPlanEditor.vue'
import SamplePickDialog from '@/views/sales/sample-order/components/SamplePickDialog.vue'
import SamplePlanView from './components/SamplePlanView.vue'
import SampleExecutionView from './components/SampleExecutionView.vue'
import SampleInkPanel from './components/SampleInkPanel.vue'
import BomPanel from './components/BomPanel.vue'
import MaterialSelector from '@/components/Selector/MaterialSelector.vue'
import NoteFilesPanel from './components/NoteFilesPanel.vue'
import DefectRecordPanel from './components/DefectRecordPanel.vue'
import PrintProcessPanel from './components/PrintProcessPanel.vue'
import { SampleOrderStatusEnum, SampleProcessStatusEnum } from '@/enums/sales'

defineOptions({ name: 'SampleWorkbenchPage' })

function sampleStatusText(status: number | undefined | null): string {
  return status == null ? '未知' : SampleOrderStatusEnum.getLabel(status)
}
function sampleStatusTag(status: number | undefined | null): any {
  return status == null ? 'info' : SampleOrderStatusEnum.getTagProps(status).type || 'info'
}

// 全部状态与逻辑来自 composable（dev-20260811-008 组件化）
const {
  planEditor,
  card,
  orderId,
  productId,
  saving,
  savingPlan,
  form,
  planList,
  majorCategory,
  printList,
  makePrintRow,
  addPrintRow,
  removePrintRow,
  movePrintRow,
  advancePrint,
  execBlockReason,
  printBlockReason,
  pickStatus,
  loadPickStatus,
  frequentMaterials,
  saveStateText,
  markDirty,
  batchMode,
  batchSelected,
  batchCategory,
  toggleBatchMode,
  toggleBatchSelect,
  toggleBatchSelectAll,
  batchSelectedCards,
  applyBatchCategory,
  batchDelete,
  batchMaterialVisible,
  batchMaterial,
  openBatchMaterial,
  confirmBatchMaterial,
  historyCopyVisible,
  historyOrders,
  historyLoading,
  historySelected,
  historyCopying,
  openHistoryCopy,
  confirmHistoryCopy,
  copyPreviousRound,
  copyRoundFrom,
  copyPrevLoading,
  historySelectedRound,
  copyOverwrite,
  planSources,
  productPlan,
  productPlanLoading,
  productPlanCopying,
  confirmProductPlanCopy,
  clearCurrentRound,
  loadFrequentMaterials,
  addFrequentMaterial,
  planTabs,
  activePlanTab,
  cardsByTab,
  typeOptions,
  categoryOptions,
  typeLabel,
  categoryLabel,
  allProcesses,
  loadAllProcesses,
  genUid,
  makeCard,
  savePlan,
  cardPickerVisible,
  cardPickerTarget,
  cardPickerIds,
  openCardPicker,
  onCardPickerConfirm,
  enrichProcess,
  indexDialogVisible,
  indexDialogValue,
  indexDialogName,
  openIndexDialog,
  confirmIndexDialog,
  maybePromptIndex,
  onUpdateIndex,
  parseDragData,
  onPlanDrop,
  onCardDrop,
  onCardDragOver,
  onCardDragLeave,
  clearDragOver,
  removeCardItem,
  removePlanCard,
  advancePlan,
  cancelEdit,
  finishEdit,
  addMaterialRow,
  startEdit,
  onMaterialSelected,
  materialCreateVisible,
  materialPreset,
  openMaterialCreate,
  onMaterialCreated,
  parseMaterials,
  doneCount,
  totalCount,
  summary,
  loadSummary,
  roundList,
  activeRound,
  isCurrentRound,
  activeRoundData,
  activeRoundProcesses,
  activeRoundBom,
  activeRoundPrintList,
  printParamsOf,
  loadRounds,
  bomList,
  updateMaterial,
  removeMaterial,
  addMaterial,
  onBomMaterialSelected,
  clearBomMaterial,
  customerFileList,
  goBack,
  loadDetail,
  formatTime,
  handleAccept,
  handleReject,
  handleTransfer,
  transferDialogVisible,
  onTransferSuccess,
  handleMarkReady,
  loadPlan,
  loadBom,
  refreshCard,
  readonlyMode,
} = useSampleWorkbench()

// 切换视图只改变显示；方案状态与业务动作仍由原 composable 持有。
const returnVisible = ref(false)
async function refreshReturnStock() {
  await Promise.all([refreshCard(), loadBom()])
}
const activeView = ref<'plan' | 'execution'>('plan')
const infoCardRef = ref<InstanceType<typeof SampleInfoCard>>()
const canWriteCurrent = computed(() => isCurrentRound.value && !readonlyMode.value)
// 领料只受当前轮次/编辑权限约束，不使用工序推进的备料门禁。
const canGeneratePick = computed(() => canWriteCurrent.value && hasPermi('inventory:outbound:add'))
const canViewInk = computed(() => hasPermi('ink:view'))
const inkVisible = ref(false)
const inkFocusProcessId = ref<number | null>(null)
function openInk(processId?: number) {
  if (!canViewInk.value) return
  inkFocusProcessId.value = processId != null ? Number(processId) : null
  inkVisible.value = true
}
const samplePickDialog = ref<InstanceType<typeof SamplePickDialog>>()
function openSamplePick() {
  if (!canGeneratePick.value) return
  return samplePickDialog.value?.open({ ...card.value, orderId: orderId.value })
}
function runCurrentAction(action: () => unknown) {
  if (!canWriteCurrent.value) return
  return action()
}
function showFiles() {
  infoCardRef.value?.showFiles()
}

// 历史轮次 BOM 快照：项目ID → 标准工序名（dev-20261015-023）
function roundBomProjects(row: any): string {
  let ids: number[] = []
  const raw = row?.projectIds
  if (Array.isArray(raw)) ids = raw
  else if (typeof raw === 'string' && raw.trim()) {
    try {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed)) ids = parsed
    } catch {
      ids = []
    }
  }
  if (!ids.length) return '-'
  return ids
    .map((id) => allProcesses.value.find((p: any) => p.processId === id)?.processName || String(id))
    .join('、')
}

// 成品方案带出：未挂工序 vs 整单通用(is_common) 分类展示（dev-20261013-049）
const planPendingNames = computed(() =>
  (productPlan.value?.unlinkedMaterials || [])
    .filter((m: any) => !m.isCommon)
    .map((m: any) => m.name)
    .join('、')
)
/** 未挂工序/整单通用的材料条数（材料以 BOM 为准整份带出，这些会进「独立材料」） */
const planUnlinkedCount = computed(() => (productPlan.value?.unlinkedMaterials || []).length)
/** 材料总条数：前端按 rows+unlinkedMaterials 自己算，不用后端的派生字段（dev-20261102-006） */
const planMaterialTotal = computed(() =>
  countPlanMaterials(productPlan.value?.rows, productPlan.value?.unlinkedMaterials)
)
const planCommonNames = computed(() =>
  (productPlan.value?.unlinkedMaterials || [])
    .filter((m: any) => !!m.isCommon)
    .map((m: any) => m.name)
    .join('、')
)

// 复制打样方案弹窗：来源 tab（本单历史轮/其他样品单/成品方案）
const copySourceTab = ref<'round' | 'order' | 'product'>('order')
function handleOpenCopy() {
  if (!canWriteCurrent.value) return
  // 多轮迭代默认进"本单历史轮"；单轮场景默认进"成品方案"（成品已批准则最有用）
  copySourceTab.value = Number(card.value?.sampleRound || 1) > 1 ? 'round' : 'product'
  openHistoryCopy()
}

// 清空当前轮内容（确认后清编辑区，保存后同步后端）
async function handleClearCurrentRound() {
  if (!canWriteCurrent.value) return
  try {
    await ElMessageBox.confirm(
      '确定清空当前轮次的全部工序/印刷内容？清空后需点保存才生效。',
      '清空当前轮',
      {
        confirmButtonText: '清空',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
    if (canWriteCurrent.value) clearCurrentRound()
  } catch {
    // 用户取消
  }
}

// 来源单据查看（工作台：复用询价/报价详情共享组件，弹窗查看不离开工作台）
const quotationDetailVisible = ref(false)
const quotationDetailId = ref<number>(0)
const inquiryDetailVisible = ref(false)
const inquiryDetailId = ref<number>()
// 任务1438：无 sales:quotation:view / sales:inquiry:view（工程角色）→ 走按样品单收敛的来源单据摘要弹窗（服务端已剔敏感数据）
const sourceDocVisible = ref(false)
const sourceDocType = ref<'quotation' | 'inquiry'>('quotation')
async function openQuotationDetail() {
  if (card.value?.sourceType !== 'QUOTATION' || !orderId.value) return
  if (hasPermi('sales:quotation:view')) {
    try {
      const summary: any = await sampleOrderApi.getSourceQuotationSummary(orderId.value)
      if (!summary?.data?.quotationId) return
      quotationDetailId.value = summary.data.quotationId
      quotationDetailVisible.value = true
    } catch (error: any) {
      ElMessage.error(error?.message || '读取来源报价单失败')
    }
  } else {
    sourceDocType.value = 'quotation'
    sourceDocVisible.value = true
  }
}
function openInquiryDetail() {
  if (hasPermi('sales:inquiry:view')) {
    inquiryDetailId.value = card.value?.inquiryId
    inquiryDetailVisible.value = true
  } else {
    sourceDocType.value = 'inquiry'
    sourceDocVisible.value = true
  }
}

// 加载（页面打开即载入）
loadDetail()
</script>

<style scoped>
.save-hint {
  font-size: 12px;
  color: #909399;
  margin: 0 0 8px;
}
.wb-page {
  max-width: 1400px;
  margin: 0 auto;
  padding: 16px 8px;
}

.desc {
  font-size: 12px;
  color: #909399;
  font-weight: 400;
  margin-left: 8px;
}

.wb-card {
  margin-bottom: 14px;
}

/* 汇总（样品单信息底部） */
.summary-inline {
  margin-top: 12px;
  border-top: 1px dashed #e4e7ed;
  padding-top: 10px;
  display: flex;
  align-items: center;
  gap: 36px;
  flex-wrap: wrap;
}
.summary-item {
  text-align: center;
}
.summary-num {
  font-size: 20px;
  font-weight: 700;
  color: #409eff;
}
.summary-item:nth-child(2) .summary-num {
  color: #67c23a;
}
.summary-item:nth-child(3) .summary-num {
  color: #e6a23c;
}
.summary-label {
  font-size: 12px;
  color: #909399;
  margin-top: 2px;
}
.summary-tip {
  font-size: 12px;
  color: #999;
}

.accept-row {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed #e4e7ed;
}

/* 中间左右分栏 */
.mid-row {
  display: flex;
  gap: 14px;
  margin-bottom: 14px;
}
.col-picker {
  width: 400px;
  flex-shrink: 0;
}
.col-plan {
  flex: 1;
  min-width: 0;
}
.picker-actions {
  margin-top: 10px;
  border-top: 1px dashed #e4e7ed;
  padding-top: 10px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

/* 常用物料快捷区 */
.freq-materials {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  padding: 8px 12px;
  margin-bottom: 12px;
  background: #f8fbff;
  border: 1px dashed #b3d8ff;
  border-radius: 8px;
}
.freq-label {
  font-size: 12px;
  font-weight: 600;
  color: #e6a23c;
  margin-right: 2px;
}
.freq-tag {
  cursor: pointer;
  transition: all 0.15s;
}
.freq-tag:hover {
  border-color: #e6a23c;
  color: #e6a23c;
  background: #fdf6ec;
}

/* 保存状态标记 */
.save-state {
  font-size: 12px;
  font-weight: 600;
  flex-shrink: 0;
}
.save-synced {
  color: #67c23a;
}
.save-dirty {
  color: #909399;
}
.save-saving {
  color: #409eff;
}
.save-error {
  color: #f56c6c;
}

/* 批量编辑 */
.batch-check {
  margin-right: 2px;
}
.plan-card.batch-selected {
  border-color: #e6a23c;
  box-shadow: 0 0 0 2px rgba(230, 162, 60, 0.25);
}
.batch-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 10px;
  padding: 10px 14px;
  background: #fdf6ec;
  border: 1px solid #f5dab1;
  border-radius: 8px;
}
.batch-info {
  font-size: 13px;
  color: #b88230;
}
.batch-label {
  font-size: 12px;
  color: #606266;
}

/* 底部左右分栏 */
.bottom-row {
  display: flex;
  gap: 14px;
  margin-bottom: 14px;
}
.col-timeline {
  flex: 1.2;
  min-width: 0;
}
.col-bom {
  flex: 1;
  min-width: 0;
}
.col-note {
  flex: 1.2;
  min-width: 0;
}
.col-files {
  flex: 1;
  min-width: 0;
}

/* 工序卡片（四行布局） */
.plan-scroll {
  max-height: 560px;
  min-height: 260px;
  overflow-y: auto;
  padding-right: 6px;
  padding-bottom: 40px; /* 卡片下方保留空白 drop 区（DEV-768后修复：已有卡片时仍可拖入新建） */
  scrollbar-width: thin;
}
.plan-scroll::-webkit-scrollbar {
  width: 6px;
}
.plan-scroll::-webkit-scrollbar-thumb {
  background: #dcdfe6;
  border-radius: 3px;
}

.plan-card {
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 12px 14px;
  margin-bottom: 12px;
  box-shadow: 0 1px 4px rgba(31, 45, 61, 0.05);
  transition:
    box-shadow 0.2s,
    border-color 0.2s;
}
.plan-card.drag-over {
  border-color: #409eff;
  box-shadow: 0 0 0 2px rgba(64, 158, 255, 0.25);
  background: #f5f9ff;
}

.plan-drop-hint {
  border: 2px dashed #c0c4cc;
  border-radius: 10px;
  padding: 60px 0;
  text-align: center;
  color: #909399;
  font-size: 16px;
  background: #fafbfc;
}

.plan-card:hover {
  box-shadow: 0 4px 12px rgba(31, 45, 61, 0.1);
  border-color: #c6d9f5;
}

.pc-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.pc-num {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: linear-gradient(135deg, #409eff, #79bbff);
  color: #fff;
  font-size: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  flex-shrink: 0;
}
.pc-head-right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  flex-wrap: wrap;
}

.pc-row {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  margin-bottom: 8px;
}
.pc-row-label {
  font-size: 12px;
  color: #909399;
  width: 72px;
  flex-shrink: 0;
  line-height: 26px;
}
.pc-items {
  flex: 1;
  min-width: 0;
}
.pc-mat {
  flex: 1;
  min-width: 0;
}
.pc-desc-readonly {
  flex: 1;
  font-size: 12px;
  color: #606266;
  line-height: 1.7;
  background: #fafbfc;
  border-radius: 4px;
  padding: 6px 8px;
  min-height: 26px;
  white-space: pre-wrap;
}

.pc-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  border-top: 1px dashed #e8ecf1;
  padding-top: 8px;
}

/* 执行时间线 */
.timeline {
  position: relative;
  padding-left: 20px;
}
.timeline::before {
  content: '';
  position: absolute;
  left: 6px;
  top: 4px;
  bottom: 4px;
  width: 2px;
  background: #e4e7ed;
}
.tl-item {
  position: relative;
  padding-bottom: 16px;
}
.tl-item::before {
  content: '';
  position: absolute;
  left: -17px;
  top: 4px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #c0c4cc;
}
.tl-item.done::before {
  background: #67c23a;
}
.tl-item.doing::before {
  background: #409eff;
  box-shadow: 0 0 0 3px #ecf5ff;
}
.tl-item .t {
  font-size: 13px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.tl-item .s {
  font-size: 12px;
  color: #909399;
  margin-top: 2px;
}
.tl-item .n {
  font-size: 12px;
  color: #606266;
  margin-top: 4px;
  background: #f5f7fa;
  padding: 6px 8px;
  border-radius: 4px;
}

/* BOM 转移区 */
.transfer-zone {
  margin-top: 12px;
  border-top: 1px dashed #e4e7ed;
  padding-top: 10px;
}
.transfer-zone .desc {
  display: block;
  margin-left: 0;
  margin-top: 6px;
  line-height: 1.6;
}
</style>
