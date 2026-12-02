<template>
  <div class="execution-page">
    <!-- 页面标题 -->
    <div class="page-header">
      <h1 class="page-title">工序执行</h1>
      <div class="page-actions">
        <el-button
          icon="Document"
          v-hasPermi="['production:work-report:view']"
          @click="openMyReports"
          >我的报工</el-button
        >
        <el-button
          type="primary"
          icon="Stamp"
          v-hasPermi="['production:work-report:approve']"
          @click="openPendingApproval"
          >待我审批</el-button
        >
      </div>
    </div>

    <WorkOrderPanel
      v-if="scopeReady"
      :can-view-all="canViewAll"
      :initial-order-id="initialOrderId"
      @select="handleOrderSelect"
      @completed="handleOrderCompleted"
    />

    <TaskTreePanel
      v-if="selectedOrder"
      :key="`${selectedOrder.orderId}-${selectedScope}-${selectedTab}`"
      :rows="taskList"
      :loading="loading"
      :query="taskFilterForm"
      :load-root="getList"
      :load-children="loadTaskChildren"
      :can-report="canReportInAllView"
      :can-start="canStartTaskRow"
      :rework-map="reworkMap"
      :paginated="selectedScope === 'all'"
      :page-num="allQueryParams.pageNum"
      :page-size="allQueryParams.pageSize"
      :total="total"
      @update:query="Object.assign(taskFilterForm, $event)"
      @update:page-num="allQueryParams.pageNum = $event"
      @update:page-size="allQueryParams.pageSize = $event"
      @query="handleQuery"
      @reset="handleReset"
      @approval="openPendingApproval"
      @start="handleTaskStart"
      @report="handleTaskReport"
      @detail="handleTaskView"
      @completion="openTaskCompletionDetails"
    />
    <el-card v-else shadow="never">
      <el-empty description="请选择上方工单" />
    </el-card>

    <el-dialog
      v-model="equipmentDialogVisible"
      title="选择开工设备"
      width="480px"
      :close-on-click-modal="false"
      :show-close="false"
      append-to-body
    >
      <el-alert
        v-if="!equipmentLoading && !equipmentOptions.length"
        title="当前没有可用设备，可按无设备工序继续开工"
        type="info"
        :closable="false"
        show-icon
        style="margin-bottom: 16px"
      />
      <el-form label-width="80px">
        <el-form-item label="设备">
          <el-select
            v-model="selectedStartEquipmentId"
            v-loading="equipmentLoading"
            clearable
            filterable
            placeholder="手工工序可不选择"
            style="width: 100%"
          >
            <el-option
              v-for="equipment in equipmentOptions"
              :key="equipment.equipmentId"
              :value="equipment.equipmentId"
              :label="`${equipment.equipmentNo} · ${equipment.equipmentName}`"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="finishEquipmentChoice(false)">取消</el-button>
        <el-button type="primary" :disabled="equipmentLoading" @click="finishEquipmentChoice(true)">确认开工</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="taskCompletionVisible"
      :title="`${taskCompletionTarget?.taskNo || '任务'} · 完成明细`"
      width="760px"
      append-to-body
    >
      <el-table v-loading="taskCompletionLoading" :data="taskCompletionList" size="small">
        <el-table-column prop="reporterName" label="报工人" width="100" />
        <el-table-column prop="taskAssigneeName" label="任务执行人" width="110" />
        <el-table-column label="合格" width="80" align="right">
          <template #default="{ row }">{{ fmtQty(row.qualifiedQuantity) }}</template>
        </el-table-column>
        <el-table-column label="不良" width="80" align="right">
          <template #default="{ row }">{{ fmtQty(row.defectiveQuantity) }}</template>
        </el-table-column>
        <el-table-column label="完成数量" width="95" align="right">
          <template #default="{ row }">{{ fmtQty(row.reportQuantity) }}</template>
        </el-table-column>
        <el-table-column label="报工时间" width="150">
          <template #default="{ row }">{{ fmtTime(row.reportTime) }}</template>
        </el-table-column>
        <el-table-column prop="reviewerName" label="审批人" width="100" />
      </el-table>
      <el-empty
        v-if="!taskCompletionLoading && !taskCompletionList.length"
        description="暂无已审批完成明细"
        :image-size="50"
      />
    </el-dialog>

    <!-- ============ 详情 Drawer（Tabs） ============ -->
    <el-drawer v-model="detailOpen" size="760px" append-to-body>
      <template #header>
        <div class="detail-header">
          <div>
            <div class="detail-title">
              {{ detailForm.orderNo || '-' }} · {{ detailForm.processName || '未命名工序' }}
            </div>
            <div class="detail-subtitle">
              序 {{ detailForm.processOrder || '-' }} ·
              {{ fmtTime(detailForm.plannedStartTime) }} 至 {{ fmtTime(detailForm.plannedEndTime) }}
            </div>
          </div>
          <div class="detail-header-actions">
            <el-button
              v-if="canStartExecution"
              type="primary"
              icon="VideoPlay"
              :loading="startingExecution"
              @click="handleStartExecution"
              >开始工序</el-button
            >
            <el-tag :type="statusTag(detailForm.executionStatus)">{{
              statusLabel(detailForm.executionStatus)
            }}</el-tag>
          </div>
        </div>
      </template>

      <!-- dev-20260929-022：作业说明（返工要求/工序说明）—— 工人点开工序就能看到要做什么 -->
      <WorkInstructionPanel :params="detailInstruction" />

      <div class="metric-grid">
        <div class="metric-card">
          <span>计划数量</span><strong>{{ fmtQty(detailForm.inputQuantity) }}</strong>
        </div>
        <div class="metric-card">
          <span>已分配</span><strong>{{ fmtQty(detailRootTask?.assignedQuantity) }}</strong>
        </div>
        <div class="metric-card warning">
          <span>待审批</span
          ><strong>{{
            fmtQty(detailRootTask?.pendingQuantity ?? detailForm.pendingApprovalQuantity)
          }}</strong>
        </div>
        <div class="metric-card success">
          <span>已完成（仅已审批报工）</span
          ><strong>{{
            fmtQty(detailRootTask?.completedQuantity ?? detailForm.outputQuantity)
          }}</strong>
        </div>
        <div class="metric-card primary">
          <span>剩余可分配</span><strong>{{ fmtQty(detailRootTask?.remainingQuantity) }}</strong>
        </div>
      </div>

      <el-card class="responsibility-card" shadow="never">
        <template #header>
          <div class="section-head">
            <span>责任摘要</span>
            <el-button type="primary" link @click="goDispatchManagement">进入派工管理</el-button>
          </div>
        </template>
        <div v-if="detailRootTask" class="root-summary">
          <div>
            主任务 #{{ detailRootTask.taskId }} ·
            {{ detailRootTask.statusLabel || detailRootTask.status }}
          </div>
          <div class="text-muted">
            直接责任 {{ detailChildren.length }} 人，未继续分配
            {{ fmtQty(detailRootTask.remainingQuantity) }}
          </div>
          <div v-if="detailChildren.length" class="responsibility-list">
            <el-tag v-for="child in detailChildren" :key="child.taskId" effect="plain">
              {{ child.assigneeName || '未分配' }} · {{ fmtQty(child.taskQuantity) }}
            </el-tag>
          </div>
        </div>
        <el-empty
          v-else-if="!contextLoading"
          description="暂无责任任务或无查看权限"
          :image-size="42"
        />
      </el-card>

      <el-tabs v-model="detailTab">
        <!-- 基本信息 -->
        <el-tab-pane label="基本信息" name="base">
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="工单">{{ detailForm.orderNo }}</el-descriptions-item>
            <el-descriptions-item label="工序"
              >{{ detailForm.processName }}（序
              {{ detailForm.processOrder }}）</el-descriptions-item
            >
            <!-- dev-20260923-031：返工工序要有身份——来源不良单 + 一句人话（原来和正常工序长得一样） -->
            <el-descriptions-item v-if="detailRework" label="返工" :span="2">
              <el-tag type="danger" size="small">返工</el-tag>
              <span class="rework-tip">
                来自 {{ detailRework.ncrNo || '-' }}（不良
                {{ fmtQty(detailRework.reworkQuantity) }} 件）·
                {{ detailRework.statusText || '' }}
              </span>
            </el-descriptions-item>
            <el-descriptions-item label="状态">{{
              statusLabel(detailForm.executionStatus)
            }}</el-descriptions-item>
            <el-descriptions-item label="设备">{{
              detailForm.equipmentName || '不限'
            }}</el-descriptions-item>
            <el-descriptions-item label="操作员（旧）">{{
              detailForm.operatorName || '-'
            }}</el-descriptions-item>
            <el-descriptions-item label="计划数量">{{
              fmtQty(detailForm.inputQuantity)
            }}</el-descriptions-item>
            <el-descriptions-item label="累计合格">{{
              fmtQty(detailForm.qualifiedQuantity)
            }}</el-descriptions-item>
            <el-descriptions-item label="累计不良">{{
              fmtQty(detailForm.defectiveQuantity)
            }}</el-descriptions-item>
            <el-descriptions-item label="累计产出">{{
              fmtQty(detailForm.outputQuantity)
            }}</el-descriptions-item>
            <el-descriptions-item label="人工工时"
              >{{ fmtQty(detailForm.actualLaborHours) }}h</el-descriptions-item
            >
            <el-descriptions-item label="机器工时"
              >{{ fmtQty(detailForm.actualMachineHours) }}h</el-descriptions-item
            >
            <el-descriptions-item label="开始时间" :span="2">{{
              fmtTime(detailForm.actualStartTime)
            }}</el-descriptions-item>
            <el-descriptions-item label="完成时间" :span="2">{{
              fmtTime(detailForm.actualEndTime)
            }}</el-descriptions-item>
          </el-descriptions>
          <div class="detail-print-actions">
            <el-button type="primary" icon="Printer" @click="openExecutionPrint('daily-report')"
              >打印生产日报</el-button
            >
            <el-button type="warning" icon="Printer" @click="openExecutionPrint('first-piece')"
              >打印首件检查表</el-button
            >
          </div>
          <div style="color: #909399; font-size: 12px; margin-top: 8px">
            数量/工时由报工记录自动汇总，不可直接编辑。
          </div>
        </el-tab-pane>

        <el-tab-pane :label="`我的任务 (${detailMyTasks.length})`" name="mine">
          <el-table :data="detailMyTasks" size="small">
            <el-table-column label="责任来源" min-width="130">
              <template #default="{ row }">{{ row.parentAssigneeName || '主任务' }}</template>
            </el-table-column>
            <el-table-column label="任务数量" width="90" align="right"
              ><template #default="{ row }">{{
                fmtQty(row.taskQuantity)
              }}</template></el-table-column
            >
            <el-table-column label="已完成" width="90" align="right"
              ><template #default="{ row }">{{
                fmtQty(row.completedQuantity)
              }}</template></el-table-column
            >
            <el-table-column label="待审批" width="90" align="right"
              ><template #default="{ row }">{{
                fmtQty(row.pendingQuantity)
              }}</template></el-table-column
            >
            <!-- dev-20260923（补报）：已完成任务剩余为 0，但损耗额度内仍可能可补报，一并显示 -->
            <el-table-column label="可报数量" width="120" align="right"
              ><template #default="{ row }"
                >{{ fmtQty(row.remainingQuantity)
                }}<span
                  v-if="Number(row.supplementAllowance || 0) > 0"
                  class="supplement-allowance-tip"
                  >（可补 {{ fmtQty(row.supplementAllowance) }}）</span
                ></template
              ></el-table-column
            >
            <el-table-column label="操作" width="90">
              <template #default="{ row }"
                ><el-button type="primary" link @click="openReportDialog(detailForm, row.taskId)"
                  >{{ Number(row.remainingQuantity || 0) > 0 ? '报工' : '补报' }}</el-button
                ></template
              >
            </el-table-column>
          </el-table>
          <el-empty
            v-if="!detailMyTasks.length"
            description="当前工序没有本人可报工任务"
            :image-size="50"
          />
        </el-tab-pane>

        <!-- 报工记录 -->
        <el-tab-pane label="报工记录" name="reports">
          <el-table v-loading="reportsLoading" :data="reportList" size="small">
            <el-table-column label="报工单号" prop="reportNo" min-width="160" />
            <el-table-column label="报工时间" width="120">
              <template #default="{ row }">{{ fmtTime(row.reportTime) }}</template>
            </el-table-column>
            <el-table-column label="报工人" prop="reporterName" width="90" />
            <el-table-column label="合格" width="70" align="right">
              <template #default="{ row }">{{ fmtQty(row.qualifiedQuantity) }}</template>
            </el-table-column>
            <el-table-column label="不良" width="70" align="right">
              <template #default="{ row }">{{ fmtQty(row.defectiveQuantity) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag
                  v-if="row.reportStatus === WorkReportStatus.CANCELLED"
                  size="small"
                  type="danger"
                  effect="plain"
                  >已撤销</el-tag
                >
                <el-tag
                  v-else-if="row.reportStatus === WorkReportStatus.REJECTED"
                  size="small"
                  type="warning"
                  effect="plain"
                  >已驳回</el-tag
                >
                <el-tag
                  v-else-if="row.reportStatus === WorkReportStatus.APPROVED"
                  size="small"
                  type="success"
                  effect="plain"
                  >已通过</el-tag
                >
                <el-tag v-else size="small" type="info" effect="plain">待审批</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="130">
              <template #default="{ row }">
                <el-button link size="small" type="primary" @click="openReportDetail(row)"
                  >详情</el-button
                >
                <el-button link size="small" type="primary" @click="printWorkReport(row)"
                  >打印</el-button
                >
                <el-button
                  v-if="canCancelReport(row)"
                  link
                  size="small"
                  type="danger"
                  @click="openCancelReport(row)"
                  >撤销</el-button
                >
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!reportList.length" description="暂无报工记录" :image-size="50" />
        </el-tab-pane>

        <el-tab-pane :label="`质检记录 (${qualityList.length})`" name="quality">
          <el-table :data="qualityList" size="small">
            <el-table-column label="类型" prop="inspectionTypeName" min-width="90" />
            <el-table-column label="检验数量" prop="totalQty" width="90" align="right" />
            <el-table-column label="合格" prop="passQty" width="70" align="right" />
            <el-table-column label="不良" prop="failQty" width="70" align="right" />
            <el-table-column label="结果" prop="resultName" width="80" />
            <el-table-column label="检验人" prop="inspector" min-width="90" />
          </el-table>
          <el-empty v-if="!qualityList.length" description="暂无质检记录" :image-size="50" />
        </el-tab-pane>

        <el-tab-pane :label="`用版历史 (${useSegments.length})`" name="printUse">
          <el-table :data="useSegments" size="small" border>
            <el-table-column label="网版" width="140">
              <template #default="{ row }">{{ row.plateNo || row.plateId || '-' }}</template>
            </el-table-column>
            <el-table-column label="网框" width="110">
              <template #default="{ row }">{{ row.frameNo || '-' }}</template>
            </el-table-column>
            <el-table-column label="菲林版本" min-width="180">
              <template #default="{ row }">
                {{ row.artworkNo || '' }} {{ row.versionNo || (row.versionId ?? '') }}
              </template>
            </el-table-column>
            <el-table-column label="开始" prop="startTime" width="160" />
            <el-table-column label="结束" width="160">
              <template #default="{ row }">{{ row.endTime || '使用中' }}</template>
            </el-table-column>
            <el-table-column label="操作人" prop="operatorName" width="100" />
            <el-table-column label="原因" prop="reason" min-width="140" show-overflow-tooltip />
          </el-table>
          <el-empty v-if="!useSegments.length" description="暂无用版记录" :image-size="50" />
        </el-tab-pane>

        <!-- 操作记录（现有 Timeline 能力，P2-D 不接线） -->
        <el-tab-pane label="操作记录" name="ops">
          <el-empty description="操作记录（P4 Trace 统一接线）" :image-size="50" />
        </el-tab-pane>
      </el-tabs>
    </el-drawer>

    <!-- 报工详情弹窗 -->
    <el-dialog v-model="reportDetailVisible" title="报工详情" width="460px" append-to-body>
      <el-descriptions v-if="reportDetail" :column="1" border size="small">
        <el-descriptions-item label="报工单号">{{
          reportDetail.reportNo || '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="报工人">{{ reportDetail.reporterName }}</el-descriptions-item>
        <el-descriptions-item label="合格数量">{{
          fmtQty(reportDetail.qualifiedQuantity)
        }}</el-descriptions-item>
        <el-descriptions-item label="不良数量">{{
          fmtQty(reportDetail.defectiveQuantity)
        }}</el-descriptions-item>
        <el-descriptions-item label="不良原因">{{
          reportDetail.defectReason || '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="人工工时"
          >{{ fmtQty(reportDetail.laborHours) }}h</el-descriptions-item
        >
        <el-descriptions-item label="机器工时"
          >{{ fmtQty(reportDetail.machineHours) }}h</el-descriptions-item
        >
        <el-descriptions-item label="设备">{{
          reportDetail.equipmentName || '不限'
        }}</el-descriptions-item>
        <el-descriptions-item label="生产区间"
          >{{ fmtTime(reportDetail.workStartTime) }} ~
          {{ fmtTime(reportDetail.workEndTime) }}</el-descriptions-item
        >
        <el-descriptions-item label="报工时间">{{
          fmtTime(reportDetail.reportTime)
        }}</el-descriptions-item>
        <el-descriptions-item label="备注">{{ reportDetail.remark || '-' }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{
          reportDetail.reportStatusLabel
        }}</el-descriptions-item>
        <template
          v-if="
            reportDetail.reportStatus === WorkReportStatus.APPROVED ||
            reportDetail.reportStatus === WorkReportStatus.REJECTED
          "
        >
          <el-descriptions-item label="审批人">{{
            reportDetail.reviewerName || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="审批时间">{{
            fmtTime(reportDetail.reviewTime)
          }}</el-descriptions-item>
          <el-descriptions-item label="审批备注">{{
            reportDetail.reviewRemark || '-'
          }}</el-descriptions-item>
        </template>
        <template v-if="reportDetail.reportStatus === WorkReportStatus.CANCELLED">
          <el-descriptions-item label="撤销人">{{
            reportDetail.cancelledByName
          }}</el-descriptions-item>
          <el-descriptions-item label="撤销时间">{{
            fmtTime(reportDetail.cancelledAt)
          }}</el-descriptions-item>
          <el-descriptions-item label="撤销原因">{{
            reportDetail.cancelReason
          }}</el-descriptions-item>
        </template>
      </el-descriptions>
      <div style="color: #909399; font-size: 12px; margin-top: 8px">
        报工为不可覆盖的生产事实，不允许编辑。
      </div>
    </el-dialog>

    <!-- 撤销确认弹窗 -->
    <el-dialog v-model="cancelVisible" title="撤销报工" width="440px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="报工">
          <span
            >{{ cancelTarget?.reporterName }}：合格 {{ fmtQty(cancelTarget?.qualifiedQuantity) }} /
            不良 {{ fmtQty(cancelTarget?.defectiveQuantity) }}</span
          >
        </el-form-item>
        <el-form-item label="撤销原因" required>
          <el-input v-model="cancelReason" type="textarea" :rows="3" placeholder="必填" />
        </el-form-item>
        <div style="color: #f56c6c; font-size: 12px">
          撤销后该报工不计入累计，但历史保留（显示已撤销）。
        </div>
      </el-form>
      <template #footer>
        <el-button @click="cancelVisible = false">取消</el-button>
        <el-button type="danger" :loading="cancelling" @click="handleCancelReport"
          >确认撤销</el-button
        >
      </template>
    </el-dialog>

    <!-- 质检（保留现状） -->
    <el-dialog v-model="qcVisible" title="质量检查" width="480px" append-to-body>
      <el-form label-width="100px">
        <el-form-item label="检查类型">
          <el-radio-group v-model="qcForm.checkType">
            <el-radio value="first_piece">首检</el-radio>
            <el-radio value="patrol">巡检</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="抽检数量">
          <el-input-number v-model="qcForm.checkQty" :min="1" />
        </el-form-item>
        <el-form-item label="合格数量">
          <el-input-number v-model="qcForm.passQty" :min="0" :max="qcForm.checkQty" />
        </el-form-item>
        <el-form-item label="结果">
          <el-radio-group v-model="qcForm.result">
            <el-radio value="pass">✅ 合格</el-radio>
            <el-radio value="fail">❌ 不合格</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="不良描述">
          <el-input
            v-model="qcForm.defectDesc"
            type="textarea"
            :rows="2"
            placeholder="不合格时描述"
            maxlength="500"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="qcVisible = false">取消</el-button>
        <el-button type="primary" @click="submitQc">提交</el-button>
      </template>
    </el-dialog>

    <!-- 报工提交 Dialog（P6：仅当前 Task 执行人可报；数量 <= 任务剩余） -->
    <el-dialog v-model="reportOpen" title="报工" width="560px" append-to-body>
      <template v-if="reportExec">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="工单">{{ reportExec.orderNo || '-' }}</el-descriptions-item>
          <el-descriptions-item label="工序">{{
            reportExec.processName || '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="累计合格">{{
            fmtQty(reportExec.qualifiedQuantity)
          }}</el-descriptions-item>
          <el-descriptions-item label="累计不良">{{
            fmtQty(reportExec.defectiveQuantity)
          }}</el-descriptions-item>
          <!-- dev-20260923-028：把工单口径摆出来，责任人才能看懂「为什么还要报」 -->
          <el-descriptions-item label="工单计划">{{
            reportCompletion ? fmtQty(reportCompletion.plannedQuantity) : '-'
          }}</el-descriptions-item>
          <el-descriptions-item label="工单还缺">{{
            reportCompletion ? fmtQty(reportCompletion.shortfallQuantity) : '-'
          }}</el-descriptions-item>
        </el-descriptions>
        <!-- dev-20260929-022：报工前先让工人看到作业说明（返工要求） -->
        <WorkInstructionPanel :params="reportTaskInstruction" />
        <el-alert
          v-if="Number(reportCompletion?.shortfallQuantity || 0) > 0"
          class="supplement-alert"
          type="warning"
          :closable="false"
          show-icon
          :title="`工单还缺 ${fmtQty(reportCompletion?.shortfallQuantity)} 件${
            Number(reportCompletion?.scrappedQuantity || 0) > 0
              ? `（检验报废 ${fmtQty(reportCompletion?.scrappedQuantity)} 件已处置）`
              : ''
          }——本次「补报」填这个数即可补齐计划`"
        />
        <el-form label-width="96px" style="margin-top: 12px">
          <el-form-item label="我的任务" required>
            <el-select
              v-model="reportTaskId"
              placeholder="选择本次报工对应的任务"
              style="width: 100%"
              :loading="reportTaskLoading"
              @change="applySupplementContext"
            >
              <el-option
                v-for="t in reportTasks"
                :key="t.taskId"
                :value="t.taskId"
                :label="`${t.taskNo || '-'} · 责任 ${fmtQty(t.taskQuantity)} · 剩余 ${fmtQty(
                  t.remainingQuantity
                )}${
                  Number(t.supplementAllowance || 0) > 0
                    ? ` · 可补 ${fmtQty(t.supplementAllowance)}`
                    : ''
                }`"
              />
            </el-select>
            <div class="text-muted tip">
              报工必须选择由本人执行且正在进行的任务；报工数量不能超过任务剩余数量。
            </div>
          </el-form-item>
          <el-form-item label="合格数量" required>
            <el-input-number
              v-model="reportForm.qualifiedQuantity"
              :min="0"
              :precision="2"
              :step="1"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="不良数量">
            <el-input-number
              v-model="reportForm.defectiveQuantity"
              :min="0"
              :precision="2"
              :step="1"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item v-if="Number(reportForm.defectiveQuantity) > 0" label="不良原因" required>
            <el-input
              v-model="reportForm.defectReason"
              type="textarea"
              :rows="2"
              placeholder="不良数量大于 0 时必填"
            />
          </el-form-item>
          <el-form-item label="人工工时">
            <el-input-number
              v-model="reportForm.laborHours"
              :min="0"
              :precision="2"
              :step="0.5"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="机器工时">
            <el-input-number
              v-model="reportForm.machineHours"
              :min="0"
              :precision="2"
              :step="0.5"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="生产区间">
            <el-date-picker
              v-model="reportTimeRange"
              type="datetimerange"
              range-separator="至"
              start-placeholder="开始"
              end-placeholder="结束"
              value-format="YYYY-MM-DD HH:mm:ss"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="reportForm.remark" type="textarea" :rows="2" />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="reportOpen = false">取消</el-button>
        <el-button
          type="primary"
          :loading="reportLoading"
          :disabled="!canSubmitReport"
          @click="handleReportSubmit"
          >提交报工</el-button
        >
      </template>
    </el-dialog>

    <!-- 我的报工 Drawer -->
    <el-drawer v-model="myReportsOpen" title="我的报工" size="720px" append-to-body>
      <el-table v-loading="myReportsLoading" :data="myReports" size="small">
        <el-table-column label="报工单号" prop="reportNo" min-width="160" />
        <el-table-column label="工单/工序" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.orderNo || '-' }} · {{ row.executionId }}</template>
        </el-table-column>
        <el-table-column label="合格" width="70" align="right">
          <template #default="{ row }">{{ fmtQty(row.qualifiedQuantity) }}</template>
        </el-table-column>
        <el-table-column label="不良" width="70" align="right">
          <template #default="{ row }">{{ fmtQty(row.defectiveQuantity) }}</template>
        </el-table-column>
        <el-table-column label="报工时间" width="120">
          <template #default="{ row }">{{ fmtTime(row.reportTime) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">{{ row.reportStatusLabel || row.reportStatus }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button
              v-if="row.reportStatus === WorkReportStatus.PENDING"
              link
              size="small"
              type="danger"
              @click="openCancelReport(row)"
              >撤销</el-button
            >
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="myReportsPage"
          v-model:page-size="myReportsPageSize"
          :total="myReportsTotal"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @size-change="loadMyReports"
          @current-change="loadMyReports"
        />
      </div>
    </el-drawer>

    <!-- 待我审批（弹窗 + 批量审批，dev-20260916-010） -->
    <el-dialog v-model="pendingOpen" title="待我审批" width="980px" append-to-body>
      <div class="pending-toolbar">
        <el-button
          type="success"
          :loading="batchApproving"
          :disabled="!pendingSelection.length"
          @click="handleBatchApprove"
          >批量审批通过（已选 {{ pendingSelection.length }} 条）</el-button
        >
        <span class="pending-tip">勾选多条可一次通过；单条可用「通过 / 驳回」（驳回原因必填）</span>
      </div>
      <el-table
        v-loading="pendingLoading"
        :data="pendingList"
        size="small"
        @selection-change="handlePendingSelectionChange"
      >
        <el-table-column type="selection" width="46" />
        <el-table-column label="报工单号" prop="reportNo" min-width="160" />
        <el-table-column label="工单/工序" min-width="130" show-overflow-tooltip>
          <template #default="{ row }"
            >{{ row.orderNo || '-' }} · {{ row.processName || row.executionId }}</template
          >
        </el-table-column>
        <el-table-column label="报工人" prop="reporterName" width="90" />
        <el-table-column label="合格" width="70" align="right">
          <template #default="{ row }">{{ fmtQty(row.qualifiedQuantity) }}</template>
        </el-table-column>
        <el-table-column label="不良" width="70" align="right">
          <template #default="{ row }">{{ fmtQty(row.defectiveQuantity) }}</template>
        </el-table-column>
        <el-table-column label="报工时间" width="120">
          <template #default="{ row }">{{ fmtTime(row.reportTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button link size="small" type="success" @click="openApprove(row)">通过</el-button>
            <el-button link size="small" type="danger" @click="openReject(row)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="pendingPage"
          v-model:page-size="pendingPageSize"
          :total="pendingTotal"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @size-change="loadPendingApproval"
          @current-change="loadPendingApproval"
        />
      </div>
    </el-dialog>

    <!-- 审批通过（备注可选） -->
    <el-dialog v-model="approveVisible" title="审批通过" width="440px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="报工">
          <span
            >{{ approveTarget?.reporterName }}：合格
            {{ fmtQty(approveTarget?.qualifiedQuantity) }} / 不良
            {{ fmtQty(approveTarget?.defectiveQuantity) }}</span
          >
        </el-form-item>
        <el-form-item label="审批备注">
          <el-input v-model="approveRemark" type="textarea" :rows="2" placeholder="可空" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button type="success" :loading="approveLoading" @click="handleApprove"
          >确认通过</el-button
        >
      </template>
    </el-dialog>

    <!-- 审批驳回（原因必填） -->
    <el-dialog v-model="rejectVisible" title="审批驳回" width="440px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="报工">
          <span
            >{{ rejectTarget?.reporterName }}：合格 {{ fmtQty(rejectTarget?.qualifiedQuantity) }} /
            不良 {{ fmtQty(rejectTarget?.defectiveQuantity) }}</span
          >
        </el-form-item>
        <el-form-item label="驳回原因" required>
          <el-input v-model="rejectReason" type="textarea" :rows="3" placeholder="必填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button
          type="danger"
          :loading="rejectLoading"
          :disabled="!rejectReason.trim()"
          @click="handleReject"
          >确认驳回</el-button
        >
      </template>
    </el-dialog>

    <!-- P10：印刷工序开工选实体网版（dev-20261125-017） -->
    <el-dialog v-model="plateDialogVisible" title="选择实体网版" width="720px" append-to-body>
      <div class="plate-tip">选择已放行、未洗版且覆盖本工序冻结样式及工艺要求的实体网版。</div>
      <PrintResourceSelector
        scene="PRODUCTION"
        :execution-id="pendingStart?.executionId"
        v-model="pickedPlate"
        size="small"
        placeholder="按菲林 / 版本 / 网版号搜索"
        @select="onPickPlate"
      />
      <div v-if="pickedPlate" class="plate-tip">
        已选：{{ pickedPlate.plateNo || '-' }} / 框 {{ pickedPlate.frameNo || '-' }} /
        {{ pickedPlate.artworkNo || '' }} {{ pickedPlate.versionNo || '' }}
      </div>
      <template #footer>
        <el-button @click="plateDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!pickedPlate?.plateId" @click="confirmPlateAndStart">
          开始工序
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { operationExecutionApi } from '@/api/production/operationExecution'
import PrintResourceSelector from '@/components/Selector/PrintResourceSelector.vue'
import { printingUseApi, type PrintUseSegment } from '@/api/production/printingUse'
import type { PrintSearchRow } from '@/api/engineering/printingSearch'
import { getEquipmentList, type ProductionEquipment } from '@/api/production/equipment'
import {
  cancelWorkReport,
  submitWorkReport,
  approveWorkReport,
  rejectWorkReport,
  getMyWorkReports,
  getPendingApprovalWorkReports,
  getWorkReportsByExecution,
  type WorkReportVO,
} from '@/api/production/workReport'
import {
  getExecutionRootTask,
  getMyTasks,
  getTaskChildren,
  getTaskCompletionDetails,
  getTaskTreePage,
  getProductionExecutionScope,
  type TaskTreeQuery,
} from '@/api/production/task'
import { qualityLotApi, toQualityLotView, type QualityLotView } from '@/api/quality/lot'
import { InspectionType } from '@/enums/quality'
import type { TaskTreeRow, TaskCompletionDetail } from '@/types/production/task'
import type {
  OperationExecutionVO,
  OrderCompletionStatusVO,
  ReworkTraceVO,
} from '@/types/production/operationExecution'
import { reworkTraceApi } from '@/api/production/rework'
import type { ProductionOrderVO } from '@/types/production/order'
import {
  AVAILABLE_EQUIPMENT_STATUSES,
  ExecutionStatusEnum,
  ProductionTaskStatus,
  WorkReportStatus,
} from '@/enums/production'
import TaskTreePanel from './components/TaskTreePanel.vue'
import WorkInstructionPanel from './components/WorkInstructionPanel.vue'
import WorkOrderPanel from './components/WorkOrderPanel.vue'
import { fmtQty } from './utils'

defineOptions({ name: 'ProductionExecutionList' })

const router = useRouter()
const route = useRoute()

function statusLabel(s?: number): string {
  return s === undefined ? '未知' : ExecutionStatusEnum.getLabel(s)
}
function statusTag(s?: number) {
  return s === undefined ? 'info' : ExecutionStatusEnum.getTagProps(s).type
}
function fmtTime(t?: string | null): string {
  if (!t) return '-'
  return t.replace('T', ' ').slice(0, 16)
}

const loading = ref(false)
type AllTaskRow = TaskTreeRow

const taskList = ref<AllTaskRow[]>([])
const myTaskExecutionIds = ref<Set<number>>(new Set())
/** 返工链投影（按 executionId 索引）—— dev-20260923-031：给工序/任务行贴「返工」身份 */
const reworkMap = ref<Record<number, ReworkTraceVO>>({})
/** 当前抽屉所选工序的返工链（有值即说明这是返工工序） */
const detailRework = ref<ReworkTraceVO | null>(null)
const loadReworkTrace = async (orderId?: number) => {
  if (!orderId) {
    reworkMap.value = {}
    return
  }
  try {
    const res: any = await reworkTraceApi.trace({ orderId })
    const rows: ReworkTraceVO[] = res?.data || []
    const map: Record<number, ReworkTraceVO> = {}
    rows.forEach((row) => {
      if (row.executionId) map[row.executionId] = row
    })
    reworkMap.value = map
  } catch {
    // 取不到返工链不影响工序列表（只少一个标签）
    reworkMap.value = {}
  }
}
const canViewAll = ref(false)
const scopeReady = ref(false)
const selectedOrder = ref<ProductionOrderVO | null>(null)
/** dev-20260923-033：从不良台账「去派工」跳进来时带的目标（工单 + 返工工序） */
const initialOrderId = ref<number | null>(null)
const pendingExecutionId = ref<number | null>(null)
const selectedScope = ref<'mine' | 'all'>('mine')
const selectedTab = ref<'current' | 'history'>('current')
const total = ref(0)
const equipmentDialogVisible = ref(false)
const equipmentLoading = ref(false)
const equipmentOptions = ref<ProductionEquipment[]>([])
const selectedStartEquipmentId = ref<number | undefined>()
/**
 * 开工设备选择结果：显式区分「取消」与「无设备」。
 * 注意（dev-20260924-008 修复）：不能用 null 兼作取消哨兵 —— 执行记录的 equipmentId 本身
 * 可能就是 null（未绑设备），两者混用会让「确认开工」被当成「取消」而静默返回。
 */
type EquipmentChoice = { kind: 'cancel' } | { kind: 'confirm'; equipmentId: number | null }
let equipmentChoiceResolver: ((value: EquipmentChoice) => void) | null = null

const chooseStartEquipment = async (currentEquipmentId?: number | null) => {
  equipmentLoading.value = true
  selectedStartEquipmentId.value = currentEquipmentId ?? undefined
  equipmentDialogVisible.value = true
  try {
    const result: any = await getEquipmentList()
    const list: ProductionEquipment[] = result?.data || []
    equipmentOptions.value = list.filter((item) =>
      AVAILABLE_EQUIPMENT_STATUSES.includes(item.status as 0 | 1)
    )
  } catch (e: any) {
    equipmentOptions.value = []
    ElMessage.warning(e?.message || '设备列表加载失败，可按无设备工序继续开工')
  } finally {
    equipmentLoading.value = false
  }
  return new Promise<EquipmentChoice>((resolve) => {
    equipmentChoiceResolver = resolve
  })
}

const finishEquipmentChoice = (confirmed: boolean) => {
  equipmentDialogVisible.value = false
  equipmentChoiceResolver?.(
    confirmed
      ? { kind: 'confirm', equipmentId: selectedStartEquipmentId.value ?? null }
      : { kind: 'cancel' }
  )
  equipmentChoiceResolver = null
}
const allQueryParams = reactive<TaskTreeQuery>({ pageNum: 1, pageSize: 10 })
const taskFilterForm = reactive({ keyword: '', status: '' })

const handleOrderSelect = async (
  order: ProductionOrderVO | null,
  scope: 'mine' | 'all',
  tab: 'current' | 'history'
) => {
  selectedOrder.value = order
  selectedScope.value = scope
  selectedTab.value = tab
  allQueryParams.pageNum = 1
  Object.assign(taskFilterForm, { keyword: '', status: '' })
  taskList.value = []
  total.value = 0
  if (order) getList()
  // dev-20260923-033：从不良台账「去派工」跳进来时，顺手把返工工序的抽屉打开（用户直接看到该派工的那条任务）
  if (order && pendingExecutionId.value) {
    const target = pendingExecutionId.value
    pendingExecutionId.value = null
    try {
      const res: any = await operationExecutionApi.getInfo(target)
      if (res?.data) await handleView(res.data)
    } catch {
      // 工序可能已被取消/改派：忽略，用户仍落在该工单上
    }
  }
}

/** 工单级收口成功：刷新下区任务树 */
const handleOrderCompleted = () => {
  getList()
}

const getList = async () => {
  if (!selectedOrder.value) return
  loading.value = true
  // 整单拿一次返工链，按 executionId 贴「返工」身份（dev-20260923-031）
  void loadReworkTrace(Number(selectedOrder.value.orderId))
  try {
    if (selectedScope.value === 'mine') {
      const res: any = await getMyTasks(undefined, true)
      const tasks: AllTaskRow[] = res?.data || []
      myTaskExecutionIds.value = new Set(
        tasks
          // dev-20260923（补报）：已完成任务只要还有损耗额度内可补的量，也算"可报工"
          .filter(
            (task) =>
              Number(task.remainingQuantity || 0) > 0 || Number(task.supplementAllowance || 0) > 0
          )
          .map((task) => task.executionId)
      )
      const keyword = taskFilterForm.keyword.trim().toLowerCase()
      taskList.value = tasks.filter((task) => {
        const matchesKeyword =
          !keyword ||
          [task.orderNo, task.processName, task.taskNo].some((value) =>
            String(value || '')
              .toLowerCase()
              .includes(keyword)
          )
        return (
          task.orderNo === selectedOrder.value?.orderNo &&
          matchesKeyword &&
          (!taskFilterForm.status || task.status === taskFilterForm.status)
        )
      })
      total.value = taskList.value.length
      return
    }
    const res: any = await getTaskTreePage({
      ...allQueryParams,
      keyword: selectedOrder.value.orderNo,
      status: taskFilterForm.status || undefined,
    })
    const data = res?.data
    const filterKeyword = taskFilterForm.keyword.trim().toLowerCase()
    taskList.value = (data?.records || []).filter(
      (task: TaskTreeRow) =>
        !filterKeyword ||
        [task.orderNo, task.processName, task.taskNo].some((value) =>
          String(value || '')
            .toLowerCase()
            .includes(filterKeyword)
        )
    )
    try {
      const myTasksResult: any = await getMyTasks()
      myTaskExecutionIds.value = new Set(
        (myTasksResult?.data || [])
          // dev-20260923（补报）：同上，含可补报额度的已完成任务
          .filter(
            (task: TaskTreeRow) =>
              Number(task.remainingQuantity || 0) > 0 || Number(task.supplementAllowance || 0) > 0
          )
          .map((task: TaskTreeRow) => task.executionId)
      )
    } catch {
      myTaskExecutionIds.value = new Set()
    }
    total.value = data?.total || 0
  } catch {
    taskList.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}
const loadTaskChildren = async (
  row: AllTaskRow,
  _treeNode: unknown,
  resolve: (children: AllTaskRow[]) => void
) => {
  try {
    const result: any = await getTaskChildren(row.taskId)
    resolve(result?.data || [])
  } catch (e: any) {
    ElMessage.error(e?.message || '任务加载失败')
    resolve([])
  }
}

const taskCompletionVisible = ref(false)
const taskCompletionLoading = ref(false)
const taskCompletionTarget = ref<AllTaskRow | null>(null)
const taskCompletionList = ref<TaskCompletionDetail[]>([])
const openTaskCompletionDetails = async (row: AllTaskRow) => {
  taskCompletionTarget.value = row
  taskCompletionList.value = []
  taskCompletionVisible.value = true
  taskCompletionLoading.value = true
  try {
    const result: any = await getTaskCompletionDetails(row.taskId)
    taskCompletionList.value = result?.data || []
  } catch (e: any) {
    ElMessage.error(e?.message || '完成明细加载失败')
  } finally {
    taskCompletionLoading.value = false
  }
}
const canReportInAllView = (row: AllTaskRow) =>
  !!row.executionId &&
  (row.status === ProductionTaskStatus.ACTIVE
    ? myTaskExecutionIds.value.has(row.executionId)
    // dev-20260923（补报）：已完成任务只要还有损耗额度内可补的量，也允许报工（按钮显示「补报」）
    : row.status === ProductionTaskStatus.COMPLETED && Number(row.supplementAllowance || 0) > 0)
const taskAsExecution = (row: AllTaskRow): OperationExecutionVO => ({
  executionId: row.executionId,
  orderNo: row.orderNo,
  processName: row.processName,
  processOrder: row.processOrder,
  executionStatus:
    row.status === ProductionTaskStatus.ACTIVE ? ExecutionStatusEnum.EXECUTING.value : undefined,
  inputQuantity: row.taskQuantity,
})
const handleTaskReport = (row: AllTaskRow) => openReportDialog(taskAsExecution(row), row.taskId)
const handleTaskView = (row: AllTaskRow) => handleView(taskAsExecution(row))

/**
 * 列表行「开始工序」条件 —— 与后端门禁一致（待执行 / 已暂停），
 * 不再靠任务状态推断（2026-09-21 dev-20260921-025）。
 * 工单本身没开工时后端会给明确提示，这里不隐藏按钮（隐藏了用户反而找不到入口）。
 */
const canStartTaskRow = (row: AllTaskRow) =>
  !!row.executionId &&
  (Number(row.executionStatus) === ExecutionStatusEnum.PENDING.value ||
    Number(row.executionStatus) === ExecutionStatusEnum.PAUSED.value)
/** P10：印刷工序开工前必须先选实体网版 */
const plateDialogVisible = ref(false)
const pickedPlate = ref<PrintSearchRow | null>(null)
const pendingStart = ref<{
  executionId: number
  label: string
  equipmentId?: number
  confirmEquipmentChange: boolean
} | null>(null)

function onPickPlate(item: PrintSearchRow) {
  if (!item?.plateId) {
    ElMessage.warning('请选择带实体网版的候选（菲林/图纸候选不能用于开工）')
    return
  }
  pickedPlate.value = item
}

async function doStart(
  executionId: number,
  plateId: number | undefined,
  equipmentId: number | undefined,
  confirmChange: boolean,
  label: string
) {
  try {
    await operationExecutionApi.start(executionId, {
      plateId,
      equipmentId: equipmentId ?? undefined,
      confirmEquipmentChange: confirmChange,
    })
    ElMessage.success(`已开始：${label}，现在可以报工了`)
    await getList()
  } catch (e: any) {
    ElMessage.error(e?.message || '开始工序失败')
  }
}

async function confirmPlateAndStart() {
  const plateId = Number(pickedPlate.value?.plateId || 0)
  if (!plateId || !pendingStart.value) return
  const task = pendingStart.value
  pendingStart.value = null
  plateDialogVisible.value = false
  await doStart(task.executionId, plateId, task.equipmentId, task.confirmEquipmentChange, task.label)
}

const handleTaskStart = async (row: AllTaskRow) => {
  const executionId = Number(row.executionId)
  if (!executionId) return
  const label = row.processName || `工序执行 ${executionId}`
  let currentEquipmentId: number | null | undefined
  try {
    const info: any = await operationExecutionApi.getInfo(executionId)
    currentEquipmentId = info?.data?.equipmentId
  } catch {
    // 开工接口仍会完成最终校验；详情加载失败不阻断无设备工序。
  }
  const choice = await chooseStartEquipment(currentEquipmentId)
  if (choice.kind === 'cancel') return
  const equipmentId = choice.equipmentId
  const confirmChange = !!currentEquipmentId && equipmentId !== currentEquipmentId
  if (String((row as any).majorCategory || '') === 'PRINT') {
    pendingStart.value = { executionId, label, equipmentId: equipmentId ?? undefined, confirmEquipmentChange: confirmChange }
    pickedPlate.value = null
    plateDialogVisible.value = true
    return
  }
  await doStart(executionId, undefined, equipmentId ?? undefined, confirmChange, label)
}
const handleQuery = () => {
  if (selectedScope.value === 'all') allQueryParams.pageNum = 1
}
const handleReset = () => {
  Object.assign(taskFilterForm, { keyword: '', status: '' })
  if (selectedScope.value === 'all') allQueryParams.pageNum = 1
}

// ============ 详情 Drawer ============
const detailOpen = ref(false)
const detailTab = ref('base')
const detailForm = reactive<Record<string, any>>({})
const contextLoading = ref(false)
const detailRootTask = ref<TaskTreeRow | null>(null)
const detailChildren = ref<TaskTreeRow[]>([])
const detailMyTasks = ref<TaskTreeRow[]>([])
const qualityList = ref<QualityLotView[]>([])
const useSegments = ref<PrintUseSegment[]>([])

const loadExecutionContext = async (row: OperationExecutionVO) => {
  if (!row.executionId) return
  contextLoading.value = true
  Object.assign(detailForm, row)
  // 抽屉里显示返工身份（dev-20260923-031）：先查整单缓存，没有再按工序查一次
  detailRework.value = reworkMap.value[Number(row.executionId)] || null
  detailRootTask.value = null
  detailChildren.value = []
  detailMyTasks.value = []
  qualityList.value = []
  useSegments.value = []
  const [execResult, rootResult, mineResult, reportResult, qualityResult, useResult] =
    await Promise.allSettled([
      operationExecutionApi.getInfo(row.executionId),
      getExecutionRootTask(row.executionId),
      getMyTasks(row.executionId),
      getWorkReportsByExecution(row.executionId),
      qualityLotApi.page({ pageNum: 1, pageSize: 100, lotType: InspectionType.FQC, executionId: row.executionId }),
      printingUseApi.listByExecution(Number(row.executionId)),
    ])
  // 真实工序状态（不要用任务状态推断；报工/开工都看它）
  if (execResult.status === 'fulfilled') {
    const real: any = (execResult.value as any)?.data
    if (real && real.executionStatus !== undefined && real.executionStatus !== null) {
      detailForm.executionStatus = real.executionStatus
      detailForm.actualStartTime = real.actualStartTime ?? detailForm.actualStartTime
      detailExecution.value = real
    }
  }
  if (rootResult.status === 'fulfilled') {
    detailRootTask.value = (rootResult.value as any)?.data || null
    if (detailRootTask.value?.taskId) {
      try {
        const childRes: any = await getTaskChildren(detailRootTask.value.taskId)
        detailChildren.value = childRes?.data || []
      } catch {
        detailChildren.value = []
      }
    }
  }
  if (mineResult.status === 'fulfilled') detailMyTasks.value = (mineResult.value as any)?.data || []
  if (reportResult.status === 'fulfilled')
    reportList.value = (reportResult.value as any)?.data || []
  if (qualityResult.status === 'fulfilled') {
    const data: any = (qualityResult.value as any)?.data
    const records = Array.isArray(data) ? data : data?.records || []
    qualityList.value = records.map(toQualityLotView)
  }
  if (useResult.status === 'fulfilled') useSegments.value = (useResult.value as any)?.data || []
  contextLoading.value = false
}

const startingExecution = ref(false)
const detailExecution = ref<OperationExecutionVO | null>(null)
/** 工序可开始：待执行 / 已暂停（与后端 canStartExecution 门禁一致；「准备中」后端会拒，故不再算可开始） */
const canStartExecution = computed(() => {
  const st = detailExecution.value?.executionStatus ?? detailForm.executionStatus
  return (
    st === ExecutionStatusEnum.PENDING.value || st === ExecutionStatusEnum.PAUSED.value
  )
})
/** 开始工序（PC 入口，dev-20260918）：工序开工后才可报工 */
const handleStartExecution = async () => {
  const executionId = Number(detailForm.executionId)
  if (!executionId) return
  const currentEquipmentId = detailExecution.value?.equipmentId ?? detailForm.equipmentId
  const choice = await chooseStartEquipment(currentEquipmentId)
  if (choice.kind === 'cancel') return
  const equipmentId = choice.equipmentId
  startingExecution.value = true
  try {
    await operationExecutionApi.start(executionId, {
      equipmentId: equipmentId ?? undefined,
      confirmEquipmentChange: !!currentEquipmentId && equipmentId !== currentEquipmentId,
    })
    ElMessage.success('工序已开始，现在可以报工了')
    const info: any = await operationExecutionApi.getInfo(executionId)
    const real: any = info?.data
    if (real) {
      detailExecution.value = real
      detailForm.executionStatus = real.executionStatus
      detailForm.actualStartTime = real.actualStartTime ?? detailForm.actualStartTime
    }
  } catch (e: any) {
    ElMessage.error(e?.msg || e?.message || '开始工序失败')
  } finally {
    startingExecution.value = false
  }
}

const handleView = async (row: OperationExecutionVO) => {
  detailTab.value = 'base'
  detailOpen.value = true
  await loadExecutionContext(row)
}

const goDispatchManagement = () => {
  router.push({
    path: '/production/dispatch',
    query: { executionId: String(detailForm.executionId || ''), keyword: detailForm.orderNo || '' },
  })
}

const openExecutionPrint = (page: 'daily-report' | 'first-piece') => {
  if (!detailForm.executionId) return
  window.open(
    router.resolve({
      path: `/production/quality-print/${page}`,
      query: { executionId: detailForm.executionId },
    }).href,
    '_blank'
  )
}

// ============ 报工历史 ============
const reportsLoading = ref(false)
const reportList = ref<WorkReportVO[]>([])

const loadReports = async () => {
  if (!detailForm.executionId) return
  reportsLoading.value = true
  try {
    const res: any = await getWorkReportsByExecution(detailForm.executionId)
    reportList.value = res?.data || []
  } catch {
    reportList.value = []
  } finally {
    reportsLoading.value = false
  }
}

const canCancelReport = (row: WorkReportVO) => {
  // P3：仅 PENDING 可撤销；APPROVED 为有效完成事实禁止普通撤销（更正走 P4 冲销）
  return row.reportStatus === WorkReportStatus.PENDING
}

// 报工详情
const reportDetailVisible = ref(false)
const reportDetail = ref<WorkReportVO | null>(null)
const openReportDetail = (row: WorkReportVO) => {
  reportDetail.value = row
  reportDetailVisible.value = true
}

// 打印工票（DEV-1247：报工单打印页）
const printWorkReport = (row: WorkReportVO) => {
  if (!row.reportId) {
    ElMessage.error('报工单ID缺失，无法打印')
    return
  }
  const { href } = router.resolve(`/production/report/print/${row.reportId}`)
  window.open(href, '_blank')
}

// 撤销
const cancelVisible = ref(false)
const cancelling = ref(false)
const cancelTarget = ref<WorkReportVO | null>(null)
const cancelReason = ref('')

const openCancelReport = (row: WorkReportVO) => {
  cancelTarget.value = row
  cancelReason.value = ''
  cancelVisible.value = true
}

const handleCancelReport = async () => {
  if (!cancelReason.value.trim()) {
    ElMessage.warning('撤销原因必填')
    return
  }
  cancelling.value = true
  try {
    await cancelWorkReport(cancelTarget.value!.reportId, {
      cancelReason: cancelReason.value.trim(),
    })
    ElMessage.success('已撤销')
    cancelVisible.value = false
    loadReports()
    getList()
    if (myReportsOpen.value) loadMyReports()
    if (pendingOpen.value) loadPendingApproval()
  } catch (e: any) {
    ElMessage.error(e?.message || '撤销失败')
  } finally {
    cancelling.value = false
  }
}

// P3-D：跳转质检管理页并按当前工序过滤（FQC/IPQC 记录）
const goQualityRecords = (row: OperationExecutionVO) => {
  const query: Record<string, string> = {}
  if (row.executionId) query.executionId = String(row.executionId)
  if (row.orderId) query.orderId = String(row.orderId)
  router.push({ path: '/production/quality', query })
}

// ============ 质检（保留现状） ============
const qcVisible = ref(false)
const qcForm = reactive({
  checkType: 'first_piece',
  checkQty: 5,
  passQty: 5,
  result: 'pass',
  defectDesc: '',
  inspector: '',
})
let qcCurrentRow: any = null

const handleQualityCheck = (row: any) => {
  qcCurrentRow = row
  Object.assign(qcForm, {
    checkType: 'first_piece',
    checkQty: 5,
    passQty: 5,
    result: 'pass',
    defectDesc: '',
  })
  qcVisible.value = true
}

const submitQc = async () => {
  if (qcForm.passQty > qcForm.checkQty) {
    ElMessage.warning('合格数量不能大于抽检数量')
    return
  }
  if (!qcCurrentRow?.executionId) return
  try {
    const checkResult = qcForm.result === 'pass' ? 'PASS' : 'FAIL' // case-gate-allow：qcForm.result 是本页表单内部值域（'pass'/'fail'），不属跨层结果比较
    const checkItems = `抽检${qcForm.checkQty}件/合格${qcForm.passQty}件${qcForm.defectDesc ? '/' + qcForm.defectDesc : ''}`
    await operationExecutionApi.qualityCheck(
      qcCurrentRow.executionId,
      qcForm.checkType === 'first_piece' ? 'FIRST' : 'PATROL',
      checkResult,
      checkItems,
      qcForm.defectDesc || undefined
    )
    ElMessage.success('质检完成')
    qcVisible.value = false
    if (qcForm.result === 'fail') ElMessage.warning('不合格，工序已自动暂停，请排查问题！') // case-gate-allow：qcForm.result 是本页表单内部值域（'pass'/'fail'），不属跨层结果比较
    getList()
  } catch (e: any) {
    ElMessage.error(e?.message || '质检提交失败')
  }
}

// ============ P6 报工提交 ============
const reportOpen = ref(false)
const reportLoading = ref(false)
const reportExec = ref<OperationExecutionVO | null>(null)
/**
 * 作业说明来源（dev-20260929-022）：优先取工序执行 VO，缺失时回退到任务行（后端已把 customProcessParams 下发到任务行，
 * 覆盖"从任务树点报工""抽屉里点报工"等只拿任务行的入口）。
 */
const reportTaskInstruction = computed(
  () =>
    (reportTasks.value.find((t: any) => t.taskId === reportTaskId.value)?.customProcessParams as string) ||
    (reportExec.value as any)?.customProcessParams ||
    ''
)
const detailInstruction = computed(() => {
  const fromExec = (detailForm as any)?.customProcessParams as string
  if (fromExec) return fromExec
  const execId = Number((detailForm as any)?.executionId || 0)
  const row = (taskList.value || []).find((t: any) => Number(t.executionId) === execId)
  return (row?.customProcessParams as string) || ''
})
const reportTasks = ref<TaskTreeRow[]>([])
const reportTaskLoading = ref(false)
const reportTaskId = ref<number | null>(null)
const reportTimeRange = ref<[string, string] | null>(null)
/** 工单完工口径（计划/良品/缺口/报废）—— 仅「补报」场景拉取，dev-20260923-028 */
const reportCompletion = ref<OrderCompletionStatusVO | null>(null)
const reportForm = reactive({
  qualifiedQuantity: 0,
  defectiveQuantity: 0,
  defectReason: '',
  laborHours: 0,
  machineHours: 0,
  remark: '',
})

const reportTaskRow = computed(
  () => reportTasks.value.find((t) => t.taskId === reportTaskId.value) || null
)

/**
 * dev-20260923-028：已完成任务走「补报」时，把工单口径摆出来并按**缺口**预填。
 * 原来的界面只有「剩余 0（可补 12）」——12 是损耗封顶不是缺口，责任人看不出为什么要补、该补几件。
 */
const applySupplementContext = async () => {
  reportCompletion.value = null
  const task = reportTaskRow.value
  const orderId = Number(reportExec.value?.orderId || detailForm.orderId || 0)
  if (!task || !orderId) return
  const isSupplement =
    Number(task.remainingQuantity || 0) <= 0 && Number(task.supplementAllowance || 0) > 0
  if (!isSupplement) return
  try {
    const res: any = await operationExecutionApi.getOrderCompletionStatus([orderId])
    const st: OrderCompletionStatusVO | null = (res?.data || [])[0] || null
    reportCompletion.value = st
    const cap = Number(task.remainingQuantity || 0) + Number(task.supplementAllowance || 0)
    const fill = Math.min(Number(st?.shortfallQuantity || 0), cap)
    if (fill > 0) reportForm.qualifiedQuantity = fill
  } catch {
    // 取不到工单口径就不预填，不影响报工本身
  }
}

const formatLocalDateTime = (date: Date): string => {
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

const normalizeDateTime = (value?: string): string | null =>
  value ? value.replace('T', ' ').slice(0, 19) : null

const hoursBetween = (start: string, end: string): number => {
  const startAt = new Date(start.replace(' ', 'T')).getTime()
  const endAt = new Date(end.replace(' ', 'T')).getTime()
  if (!Number.isFinite(startAt) || !Number.isFinite(endAt) || endAt <= startAt) return 0
  return Math.round(((endAt - startAt) / 3_600_000) * 100) / 100
}

const canSubmitReport = computed(() => {
  if (!reportTaskId.value) return false
  const q = Number(reportForm.qualifiedQuantity || 0)
  const d = Number(reportForm.defectiveQuantity || 0)
  if (q + d <= 0) return false
  if (d > 0 && !reportForm.defectReason.trim()) return false
  const task = reportTasks.value.find((t) => t.taskId === reportTaskId.value)
  // dev-20260923（补报）：已完成任务的可报数量 = 剩余 0 + 可补报额度（后端会按 计划量×(1+损耗率) 再校验一次）
  if (task && q + d > Number(task.remainingQuantity || 0) + Number(task.supplementAllowance || 0))
    return false
  const start = reportTimeRange.value?.[0]
  const end = reportTimeRange.value?.[1]
  if (!!start !== !!end) return false
  return true
})

const openReportDialog = async (row: OperationExecutionVO, preferredTaskId?: number) => {
  reportExec.value = row
  reportTasks.value = []
  reportTaskId.value = null
  reportCompletion.value = null
  Object.assign(reportForm, {
    qualifiedQuantity: 0,
    defectiveQuantity: 0,
    defectReason: '',
    laborHours: 0,
    machineHours: 0,
    remark: '',
  })
  const startTime = normalizeDateTime(row.actualStartTime)
  const endTime = formatLocalDateTime(new Date())
  reportTimeRange.value = startTime ? [startTime, endTime] : null
  if (startTime) reportForm.laborHours = hoursBetween(startTime, endTime)
  reportOpen.value = true
  if (!row.executionId) return
  reportTaskLoading.value = true
  try {
    // dev-20260923-028：必须带 includeCompleted——「补报」的对象正是已完成任务，
    // 不带该参数时后端会把 COMPLETED 过滤掉，弹窗里选不到任务（表现为"当前工序没有可报工任务"）。
    const res: any = await getMyTasks(row.executionId, true)
    reportTasks.value = res?.data || []
    if (preferredTaskId && reportTasks.value.some((t) => t.taskId === preferredTaskId))
      reportTaskId.value = preferredTaskId
    if (!reportTasks.value.length) {
      ElMessage.warning('当前工序没有可报工的任务，请确认任务已分配给您且正在进行中')
    }
    // 完成任务走补报时，自动摆出工单口径并按缺口预填（dev-20260923-028）
    await applySupplementContext()
  } catch (e: any) {
    ElMessage.error(e?.message || '我的任务加载失败')
  } finally {
    reportTaskLoading.value = false
  }
}

const handleReportSubmit = async () => {
  const exec = reportExec.value
  if (!exec?.executionId || !reportTaskId.value) return
  const qualified = Number(reportForm.qualifiedQuantity || 0)
  const defective = Number(reportForm.defectiveQuantity || 0)
  if (qualified + defective <= 0) {
    ElMessage.warning('合格与不良数量之和必须大于 0')
    return
  }
  if (defective > 0 && !reportForm.defectReason.trim()) {
    ElMessage.warning('不良数量大于 0 时，不良原因必填')
    return
  }
  reportLoading.value = true
  try {
    const result: any = await submitWorkReport({
      executionId: exec.executionId,
      taskId: reportTaskId.value,
      qualifiedQuantity: qualified,
      defectiveQuantity: defective,
      laborHours: Number(reportForm.laborHours || 0) || undefined,
      machineHours: Number(reportForm.machineHours || 0) || undefined,
      workStartTime: reportTimeRange.value?.[0] || undefined,
      workEndTime: reportTimeRange.value?.[1] || undefined,
      defectReason: defective > 0 ? reportForm.defectReason.trim() : undefined,
      remark: reportForm.remark.trim() || undefined,
    })
    if (!result?.data) throw new Error(result?.msg || '报工提交失败')
    ElMessage.success('报工已提交，等待审批')
    reportOpen.value = false
    getList()
  } catch (e: any) {
    ElMessage.error(e?.message || '报工提交失败')
  } finally {
    reportLoading.value = false
  }
}

// ============ P6 我的报工 ============
const myReportsOpen = ref(false)
const myReportsLoading = ref(false)
const myReports = ref<WorkReportVO[]>([])
const myReportsPage = ref(1)
const myReportsPageSize = ref(10)
const myReportsTotal = ref(0)

const loadMyReports = async () => {
  myReportsLoading.value = true
  try {
    const res: any = await getMyWorkReports({
      pageNum: myReportsPage.value,
      pageSize: myReportsPageSize.value,
    })
    const data = res?.data
    myReports.value = Array.isArray(data) ? data : data?.records || []
    myReportsTotal.value = Array.isArray(data) ? data.length : data?.total || 0
  } catch (e: any) {
    ElMessage.error(e?.message || '我的报工加载失败')
    myReports.value = []
  } finally {
    myReportsLoading.value = false
  }
}

const openMyReports = () => {
  myReportsOpen.value = true
  loadMyReports()
}

// ============ P6 待我审批 ============
const pendingOpen = ref(false)
const pendingLoading = ref(false)
const pendingList = ref<WorkReportVO[]>([])
const pendingPage = ref(1)
const pendingPageSize = ref(10)
const pendingTotal = ref(0)

const loadPendingApproval = async () => {
  pendingLoading.value = true
  try {
    const res: any = await getPendingApprovalWorkReports({
      pageNum: pendingPage.value,
      pageSize: pendingPageSize.value,
    })
    const data = res?.data
    pendingList.value = Array.isArray(data) ? data : data?.records || []
    pendingTotal.value = Array.isArray(data) ? data.length : data?.total || 0
  } catch (e: any) {
    ElMessage.error(e?.message || '待审批列表加载失败')
    pendingList.value = []
  } finally {
    pendingLoading.value = false
  }
}

const openPendingApproval = () => {
  pendingOpen.value = true
  pendingSelection.value = []
  loadPendingApproval()
}

// 批量审批通过（dev-20260916-010）：逐条串行调用审批接口，避免并发抢占任务数量校验；
// 逐条记录失败原因，最后汇总提示（部分成功也保留已成功的记录）
const pendingSelection = ref<WorkReportVO[]>([])
const batchApproving = ref(false)

const handlePendingSelectionChange = (rows: WorkReportVO[]) => {
  pendingSelection.value = rows
}

const handleBatchApprove = async () => {
  const rows = [...pendingSelection.value]
  if (!rows.length) return
  try {
    await ElMessageBox.confirm(
      `确认批量审批通过选中的 ${rows.length} 条报工？审批后将推进任务进度且不可撤销。`,
      '批量审批通过',
      { type: 'warning', confirmButtonText: '批量通过', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  batchApproving.value = true
  const failed: string[] = []
  try {
    for (const row of rows) {
      try {
        await approveWorkReport(row.reportId, {})
      } catch (e: any) {
        failed.push(`${row.reportNo || row.reportId}：${e?.message || '审批失败'}`)
      }
    }
  } finally {
    batchApproving.value = false
  }
  if (failed.length) {
    ElMessage.warning(
      `批量审批完成：成功 ${rows.length - failed.length} 条，失败 ${failed.length} 条（${failed
        .slice(0, 3)
        .join('；')}${failed.length > 3 ? ' 等' : ''}）`
    )
  } else {
    ElMessage.success(`批量审批通过 ${rows.length} 条`)
  }
  pendingSelection.value = []
  loadPendingApproval()
}

// 审批通过
const approveVisible = ref(false)
const approveLoading = ref(false)
const approveTarget = ref<WorkReportVO | null>(null)
const approveRemark = ref('')

const openApprove = (row: WorkReportVO) => {
  approveTarget.value = row
  approveRemark.value = ''
  approveVisible.value = true
}

const handleApprove = async () => {
  const target = approveTarget.value
  if (!target) return
  approveLoading.value = true
  try {
    await approveWorkReport(target.reportId, {
      reviewRemark: approveRemark.value.trim() || undefined,
    })
    ElMessage.success('审批通过')
    approveVisible.value = false
    loadPendingApproval()
  } catch (e: any) {
    ElMessage.error(e?.message || '审批失败')
  } finally {
    approveLoading.value = false
  }
}

// 审批驳回
const rejectVisible = ref(false)
const rejectLoading = ref(false)
const rejectTarget = ref<WorkReportVO | null>(null)
const rejectReason = ref('')

const openReject = (row: WorkReportVO) => {
  rejectTarget.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

const handleReject = async () => {
  const target = rejectTarget.value
  if (!target) return
  if (!rejectReason.value.trim()) {
    ElMessage.warning('驳回原因必填')
    return
  }
  rejectLoading.value = true
  try {
    await rejectWorkReport(target.reportId, { reviewRemark: rejectReason.value.trim() })
    ElMessage.success('已驳回')
    rejectVisible.value = false
    loadPendingApproval()
  } catch (e: any) {
    ElMessage.error(e?.message || '驳回失败')
  } finally {
    rejectLoading.value = false
  }
}

onMounted(async () => {
  // dev-20260923-033：支持从不良台账「去派工」带参跳转（?orderId=&executionId=），
  // 必须在 scopeReady 之前设好，工作单面板挂载时才会自动选中目标工单
  const qOrder = Number(route.query.orderId)
  const qExecution = Number(route.query.executionId)
  if (Number.isFinite(qOrder) && qOrder > 0) initialOrderId.value = qOrder
  if (Number.isFinite(qExecution) && qExecution > 0) pendingExecutionId.value = qExecution
  try {
    const scope: any = await getProductionExecutionScope()
    canViewAll.value = Boolean(scope?.data?.global)
  } catch {
    canViewAll.value = false
  } finally {
    scopeReady.value = true
  }
})
</script>

<style scoped>
.execution-page {
  padding: 16px;
}
.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.page-actions {
  display: flex;
  gap: 8px;
}
.page-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
}
.pagination-wrap {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
/* 待我审批弹窗工具条（dev-20260916-010 批量审批） */
.pending-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.pending-tip {
  color: #909399;
  font-size: 12px;
}
.detail-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  padding-right: 12px;
}
.detail-title {
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.detail-subtitle {
  margin-top: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.metric-grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 10px;
  margin-bottom: 14px;
}
.metric-card {
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-light);
}
.metric-card span {
  display: block;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.metric-card strong {
  display: block;
  margin-top: 5px;
  font-size: 20px;
}
.metric-card.warning strong {
  color: var(--el-color-warning);
}
.metric-card.success strong {
  color: var(--el-color-success);
}
.metric-card.primary strong {
  color: var(--el-color-primary);
}
.responsibility-card {
  margin-bottom: 14px;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.root-summary {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.responsibility-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}
/* dev-20260923-028：补报时的工单缺口提示 */
.supplement-alert {
  margin-top: 12px;
}
/* dev-20260923-031：返工身份的说明文字 */
.rework-tip {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.text-muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
@media (max-width: 900px) {
  .metric-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
