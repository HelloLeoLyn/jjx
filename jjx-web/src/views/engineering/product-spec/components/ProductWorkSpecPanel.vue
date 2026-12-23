<template>
  <div ref="panelRoot" class="work-spec-panel">
    <div class="work-actions">
      <strong>作业规范</strong>
      <div class="owner-status">
        <el-tag
          size="small"
          :type="draftSession.spec.value.finalizedVersionId ? 'success' : 'info'"
          >{{ draftSession.stateLabel.value }}</el-tag
        >
        <el-tag
          v-if="draftSession.dirty.value && !viewOnly"
          size="small"
          type="warning"
          effect="plain"
          >有未保存改动</el-tag
        >
        <span>制定负责人：{{ draftSession.ownerLabel.value }}</span>
        <el-button
          v-if="!viewOnly && draftSession.canClaim.value"
          :disabled="draftSession.busy.value"
          type="primary"
          @click="ownerAction(false)"
          >制定规范</el-button
        >
        <el-button
          v-if="!viewOnly && draftSession.canTransfer.value"
          :disabled="draftSession.busy.value || editing"
          @click="ownerAction(true)"
          >{{ draftSession.transferLabel.value }}</el-button
        >
      </div>
      <div class="source-actions">
        <el-button :disabled="!data || loading || editing" @click="previewVisible = true"
          >打印预览</el-button
        >
      </div>
    </div>
    <el-alert
      v-if="viewOnly"
      title="只读查看；如需编辑，请从列表点「继续制定」或「制定规范」进入"
      type="info"
      :closable="false"
      show-icon
      class="data-message"
    />
    <!-- 依据新鲜度（dev-20261205-012）：最新定版快照引用的依据已不是当前在用版本 -->
    <el-alert
      v-if="basisChanged"
      type="error"
      :closable="false"
      show-icon
      class="data-message"
      :title="`当前定版依据已变：${basisLabelText}。本页是工作态；定版快照仍按原样只读，请在版本维护查看本版与现行对照。`"
    />
    <el-alert
      v-if="draftSession.readOnlyReason.value"
      :title="draftSession.readOnlyReason.value"
      type="info"
      :closable="false"
      show-icon
      class="data-message"
    />
    <el-alert
      v-if="loadError"
      :title="loadError"
      type="error"
      :closable="false"
      class="data-message"
    >
      <el-button link type="primary" @click="loadData">重新加载</el-button>
    </el-alert>
    <WorkSpecIssuesPanel
      :issues="sourceIssues" :context="issueContext" :can-view="user.hasPermission('product:view')"
      :blocked="loading || editing" locatable @locate="locateIssue"
    />

    <div class="spec-anchor-nav">
      <span class="spec-anchor-label">目录</span>
      <el-button
        v-for="item in SPEC_ANCHORS"
        :key="item.key"
        link
        type="primary"
        @click="scrollToSection(item.key)"
        >{{ item.label }}</el-button
      >
    </div>
    <div v-loading="loading" class="data-sections">
      <template v-if="data">
        <section class="spec-top">
          <div class="spec-top-col" data-issue-target="structure" data-spec-anchor="structure">
            <div class="section-heading">
              <h3>结构图</h3>
              <el-button
                v-if="canEdit && !structureEditing"
                :disabled="loading || editing"
                @click="startStructureEdit"
                >编辑</el-button
              >
              <el-button
                v-else-if="canEdit"
                :disabled="loading || structureUploadBusy"
                @click="structureEditing = false"
                >取消</el-button
              >
            </div>
            <StructureDrawingUpload
              :key="productId"
              :product-id="productId"
              :product-code="productCode"
              :product-name="productName"
              :structure-file-id="data.workSpec.structureFileId"
              :editable="canEdit && structureEditing"
              :disabled="
                loading ||
                savingInline ||
                editorVisible ||
                bomVisible ||
                routeVisible ||
                printSpecBusy ||
                dieSaving
              "
              @busy="structureUploadBusy = $event"
              @updated="structureSaved"
            >
              <img
                v-if="structureImage"
                class="structure-image"
                :src="structureImage"
                :alt="`${productName || productCode} 结构图`"
              />
              <span v-else class="empty-hint">暂无结构图</span>
            </StructureDrawingUpload>
            <p v-if="structureCaption" class="structure-caption">{{ structureCaption }}</p>
            <p v-if="structurePreviewError" class="structure-caption" role="alert">
              {{ structurePreviewError }}
            </p>
          </div>
          <div class="spec-top-col" data-spec-anchor="emboss">
            <div class="section-heading">
              <h3>凹凸条件</h3>
              <el-button
                v-if="canEdit && !embossEditing"
                :disabled="loading || editing"
                @click="startEmbossEdit"
                >编辑</el-button
              >
              <div v-else-if="canEdit">
                <el-button :disabled="savingInline" @click="cancelEmbossEdit">取消</el-button>
                <el-button
                  type="primary"
                  :loading="savingInline"
                  :disabled="loading || savingInline"
                  @click="saveEmboss"
                  >保存</el-button
                >
              </div>
            </div>
            <el-descriptions :column="1" border>
              <el-descriptions-item
                v-for="field in embossFields"
                :key="field.key"
                :label="field.label"
              >
                <el-input
                  v-if="canEdit && embossEditing"
                  size="small"
                  v-model="embossDraft[field.key]"
                  :disabled="savingInline"
                />
                <span v-else>{{ embossDraft[field.key] || '-' }}</span>
              </el-descriptions-item>
            </el-descriptions>
          </div>
          <div class="spec-top-col" data-spec-anchor="note">
            <div class="section-heading">
              <h3>备注</h3>
              <div v-if="noteDraft === null">
                <el-button v-if="canEdit" :disabled="loading" @click="startNoteEdit"
                  >编辑</el-button
                >
              </div>
              <div v-else>
                <el-button :disabled="savingInline" @click="noteDraft = null">取消</el-button>
                <el-button type="primary" :loading="savingInline" @click="saveNote">保存</el-button>
              </div>
            </div>
            <el-input
              v-if="noteDraft !== null"
              v-model="noteDraft"
              type="textarea"
              :rows="6"
              maxlength="2000"
              show-word-limit
              placeholder="选填；整份规范的备注，每项可单独换行"
            />
            <p v-else class="multiline">{{ data.workSpec.engineeringRequirements || '未填写' }}</p>
          </div>
        </section>
        <section class="data-section" data-issue-target="materials" data-spec-anchor="materials">
          <div class="section-heading">
            <h3>项目材料</h3>
            <div v-if="canEdit">
              <el-button
                v-if="projectMaterialDraft === null"
                :disabled="editing"
                title="编辑项目材料内容"
                @click="startProjectMaterials"
                >编辑</el-button
              >
              <el-button
                :disabled="projectMaterialImportDisabled"
                title="选择 BOM 版本和材料行引入项目材料"
                @click="openBomImport"
                >从 BOM 引入</el-button
              >
              <template v-if="projectMaterialDraft !== null">
                <el-button :disabled="!selectedRowIndexes.size" @click="openBatchDiePicker"
                  >关联刀模</el-button
                >
                <el-button :disabled="projectMaterialSaving" @click="cancelProjectMaterials"
                  >取消</el-button
                >
                <el-button :disabled="projectMaterialSaving" @click="addProjectMaterial"
                  >新增</el-button
                >
                <el-button
                  type="primary"
                  :loading="projectMaterialSaving"
                  @click="saveProjectMaterials"
                  >保存</el-button
                >
              </template>
            </div>
          </div>
          <el-alert
            v-if="!data.workSpec.projectMaterials"
            title="未建立项目材料，打印暂沿用 BOM；从 BOM 引入后不再自动同步，也不回写 BOM。"
            type="info"
            :closable="false"
          />
          <el-table
            :data="projectMaterialRows"
            :span-method="projectMaterialSpan"
            border
            size="small"
            empty-text="未纳入项目材料"
          >
            <el-table-column v-if="projectMaterialDraft" width="44" align="center">
              <template #header>
                <el-checkbox
                  :model-value="allRowsSelected"
                  :indeterminate="someRowsSelected"
                  @change="(checked: any) => toggleAllRows(!!checked)"
                />
              </template>
              <template #default="{ $index }">
                <el-checkbox
                  :model-value="selectedRowIndexes.has($index)"
                  @change="(checked: any) => toggleRowSelected($index, !!checked)"
                />
              </template>
            </el-table-column>
            <el-table-column label="序号" width="65" align="center"
              ><template #default="{ $index }">{{
                projectMaterialDisplayNo[$index] || ''
              }}</template></el-table-column
            >
            <el-table-column label="项目" min-width="180"
              ><template #default="{ row, $index }"
                ><StandardProcessSelector
                  v-if="projectMaterialDraft"
                  :model-value="row.processId ?? row.processName"
                  :process-name="row.processName"
                  mode="dropdown"
                  size="small"
                  @change="(value) => handleProjectMaterialChange($index, value)"
                  @select="(item) => handleProjectMaterialSelect($index, item)"
                /><div v-else class="project-material-project">
                  <SvgIcon
                    v-if="projectMaterialIcon($index)"
                    :name="projectMaterialIcon($index)"
                    :size="16"
                  /><span>{{ row.processName || '—' }}</span>
                </div></template
              ></el-table-column
            >
            <el-table-column :label="projectMaterialDraft ? '材料（限当前 BOM）' : '材料'" min-width="200"
              ><template #default="{ row, $index }">
                <el-select
                  v-if="projectMaterialDraft"
                  :model-value="
                    bomRows.findIndex(
                      (item) =>
                        item.materialCode === row.materialCode &&
                        (!row.materialId || row.materialId === item.materialId)
                    ) >= 0
                      ? String(
                          bomRows.findIndex(
                            (item) =>
                              item.materialCode === row.materialCode &&
                              (!row.materialId || row.materialId === item.materialId)
                          )
                        )
                      : undefined
                  "
                  @change="selectProjectMaterial($index, $event)"
                >
                  <el-option
                    v-for="(item, index) in bomRows"
                    :key="index"
                    :value="String(index)"
                    :label="item.materialName + ' (' + item.materialCode + ')'"
                  /> </el-select
                ><span v-else>{{ row.materialName || row.materialCode }}</span>
                <el-tag
                  v-if="!row.manufacturingBomId && !bomRows.some((item) => item.materialCode === row.materialCode)"
                  type="danger"
                  >BOM已移除</el-tag
                >
              </template></el-table-column
            >
            <!-- 与纸张 B 版同口径：规格 / 模数 / 基数 三列分开，规格可手填覆盖（dev-20261102-001） -->
            <el-table-column label="规格" min-width="150"
              ><template #default="{ row }"
                ><template v-if="projectMaterialDraft"
                  ><el-input
                    :model-value="projectMaterialSpecText(row)"
                    maxlength="500"
                    @update:model-value="(value: string) => (row.params = value)" /></template
                ><span v-else class="multiline">{{ projectMaterialSpecText(row) }}</span></template
              ></el-table-column
            >
            <el-table-column label="模数" width="80" align="center"
              ><template #default="{ row }">{{ projectMaterialModule(row) }}</template></el-table-column
            >
            <el-table-column label="基数" width="80" align="center"
              ><template #default="{ row }">{{ projectMaterialBase(row) }}</template></el-table-column
            >

            <el-table-column label="刀模" min-width="170">
              <template #default="{ row, $index }">
                <template v-if="projectMaterialDraft">
                  <template v-if="dieRefAt($index)">
                    <el-button
                      link
                      type="primary"
                      @click="openDiePicker($index, 'row')"
                      >{{ dieRefAt($index)!.dieNo }}</el-button
                    >
                    <span v-if="dieRefAt($index)!.location" class="die-location">{{
                      dieRefAt($index)!.location
                    }}</span>
                    <el-button link type="info" title="清除刀模" @click="clearRowDie($index)"
                      >×</el-button
                    >
                  </template>
                  <template v-else>
                    <el-tag type="warning" class="die-warning">未关联刀模</el-tag>
                    <el-button link type="primary" @click="openDiePicker($index, 'row')"
                      >关联</el-button
                    >
                  </template>
                </template>
                <template v-else>
                  <template v-if="dieRefAt($index)">
                    <el-button
                      link
                      type="primary"
                      @click="showDieDetail(dieRefAt($index)!)"
                      >{{ dieRefAt($index)?.dieNo }}</el-button
                    >
                    <span v-if="dieRefAt($index)?.location" class="die-location">
                      {{ dieRefAt($index)?.location }}
                    </span>
                  </template>
                  <template v-else>
                    <el-tag type="warning" class="die-warning">未关联刀模</el-tag>
                    <span v-if="row.dieLocation || dieMap[dieLocationKey(row)]" class="die-location">
                      {{ row.dieLocation ?? dieMap[dieLocationKey(row)] }}
                    </span>
                  </template>
                </template>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="330"
              ><template #default="{ row, $index }"
                ><template v-if="projectMaterialDraft"
                  ><el-button link @click="addProjectMaterialGroup($index)">新增</el-button
                  ><el-button link @click="restoreProjectMaterialSpec(row)"
                    >恢复规格</el-button
                  ><el-button link type="danger" @click="removeProjectMaterial($index)"
                    >删除</el-button
                  ><el-button link :disabled="$index === 0" @click="moveProjectMaterial($index, -1)"
                    >上移</el-button
                  ><el-button
                    link
                    :disabled="$index === projectMaterialDraft.length - 1"
                    @click="moveProjectMaterial($index, 1)"
                    >下移</el-button
                  ></template
                ><span v-else>—</span></template
              ></el-table-column
            >
          </el-table>
        </section>
        <div data-issue-target="routing" data-spec-anchor="routing">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            class="data-message"
            title="作业流程来自工艺路线（只读）；工序顺序与做法请在工艺路线维护，本页不提供整单编辑。"
          >
            <el-button link type="primary" @click="goRoute">去工艺路线维护</el-button>
          </el-alert>
          <WorkSpecWorkflow
            :items="data.routing.items || []"
            :routing-id="Number(data.routing.routingId) || undefined"
            :editable="false"
            :busy="loading"
          />
        </div>
        <section class="data-section">
          <div class="section-heading">
            <h3>印刷色号需求</h3>
            <!-- 022 选罐入口停用；规范仅定版色号。调配入口已删除（任务码 dev-20261212-004）：实际用墨按工单在油墨调配维护登记。 -->
          </div>
          <el-alert v-for="message in data.workSpec.inkWarnings || []" :key="message" :title="message" type="warning" :closable="false" />
          <el-table :data="inkColorRequirements(data.routing.items || [])" border size="small">
            <el-table-column prop="processName" label="印刷工序" />
            <el-table-column prop="colorNo" label="色号" />
          </el-table>
          <p class="empty-hint">定版只保留印刷行色号；实际用墨按工单登记，打印时读取该工单记录。</p>
          <el-table v-if="data.workSpec.inkBatches?.length" :data="data.workSpec.inkBatches" border size="small">
            <el-table-column prop="tankNo" label="罐号" /><el-table-column prop="colorNo" label="色号" />
            <el-table-column prop="worker" label="调墨员" /><el-table-column prop="mixedDate" label="调墨日期" />
            <el-table-column label="配方原料"><template #default="{ row }">{{ row.materials.map((item: any) => `${item.name} ${item.weight}g`).join('；') }}</template></el-table-column>
          </el-table>
          <p v-if="data.workSpec.inkBatches?.length" class="empty-hint">历史罐快照仅供查看，不代表工单实际用墨，也不再纳入新定版。</p>
        </section>
        <!-- 旧 InkBatchPicker 与处理函数保留，规范入口不再挂载。 -->
        <ProductPrintSpecPanel
          :product-id="productId"
          :work-spec="data.workSpec"
          :routing-items="data.routing.items || []"
          :loading="loading"
          :read-only="!canEdit"
          @busy="printSpecBusy = $event"
          @updated="printRemarksSaved"
        />
        <section class="data-section" data-spec-anchor="issuance">
          <div class="section-heading">
            <h3>变更内容 · 发行单位</h3>
            <div v-if="!issuanceDraft">
              <el-button v-if="canEdit" :disabled="loading" @click="startIssuanceEdit"
                >编辑</el-button
              >
            </div>
            <div v-else>
              <el-button :disabled="savingIssuance" @click="cancelIssuance">取消</el-button>
              <el-button type="primary" :loading="savingIssuance" @click="saveIssuance"
                >保存</el-button
              >
            </div>
          </div>
          <div class="issuance">
            <div class="issuance-col">
              <div class="issuance-head">
                <strong>变更内容</strong>
                <el-button
                  v-if="issuanceDraft"
                  link
                  type="primary"
                  :disabled="issuanceChanges.length >= 100"
                  @click="addIssuanceChange"
                  >添加</el-button
                >
              </div>
              <el-table
                :data="issuanceDraft ? issuanceChanges : data.workSpec.changes"
                border
                size="small"
                empty-text="暂无变更内容"
              >
                <el-table-column label="变更日期" width="140">
                  <template #default="{ row }">
                    <el-date-picker
                      v-if="issuanceDraft"
                      v-model="row.date"
                      type="date"
                      value-format="YYYY-MM-DD"
                      placeholder="选填"
                      style="width: 120px"
                    />
                    <span v-else>{{ row.date || '-' }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="说明" min-width="240">
                  <template #default="{ row }">
                    <el-input
                      v-if="issuanceDraft"
                      v-model="row.text"
                      type="textarea"
                      :rows="2"
                      maxlength="1000"
                      show-word-limit
                      placeholder="供生产阅读的变更说明"
                    />
                    <span v-else class="multiline">{{ row.text || '-' }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="打印" width="70" align="center">
                  <template #default="{ row }">
                    <el-checkbox v-if="issuanceDraft" v-model="row.print" />
                    <span v-else>{{ row.print ? '是' : '否' }}</span>
                  </template>
                </el-table-column>
                <el-table-column v-if="issuanceDraft" label="操作" width="70" align="center">
                  <template #default="{ $index }">
                    <el-button link type="danger" @click="removeIssuanceChange($index)"
                      >删除</el-button
                    >
                  </template>
                </el-table-column>
              </el-table>
            </div>
            <div class="issuance-col">
              <div class="issuance-head"><strong>发行</strong></div>
              <el-descriptions :column="1" border>
                <el-descriptions-item label="发行单位">
                  <el-input
                    v-if="issuanceDraft"
                    v-model="issuanceDraft.issueUnit"
                    maxlength="100"
                    placeholder="工程部"
                    style="width: 160px"
                  />
                  <span v-else>{{ data?.workSpec.issueUnit || '工程部' }}</span>
                </el-descriptions-item>
                <el-descriptions-item label="发行日期">
                  <el-date-picker
                    v-if="issuanceDraft"
                    v-model="issuanceDraft.issueDate"
                    type="date"
                    value-format="YYYY-MM-DD"
                    placeholder="默认今天"
                    :disabled-date="isFutureDate"
                    style="width: 160px"
                  />
                  <span v-else>{{ effectiveIssueDate || '—' }}</span>
                </el-descriptions-item>
                <el-descriptions-item label="发布日期">{{
                  publishedAt || '—'
                }}</el-descriptions-item>
              </el-descriptions>
            </div>
          </div>
        </section>
      </template>
    </div>
    <el-dialog
      v-model="previewVisible"
      title="作业规范 · 打印预览"
      width="92%"
      append-to-body
      destroy-on-close
    >
      <ProductSpecPreview
        v-if="previewVisible"
        :product-id="productId"
        :initial-sections="['spec', 'print']"
      />
    </el-dialog>

    <DiePickerDialog
      v-model="diePickerVisible"
      :title="diePickerTitle"
      :current="diePickerCurrent"
      @pick="applyDie"
    />
    <el-dialog
      v-model="dieDetailVisible"
      title="刀模详情"
      width="560px"
      append-to-body
      destroy-on-close
    >
      <el-descriptions v-if="dieDetailRow" :column="1" border size="small">
        <el-descriptions-item label="刀模编号">{{ dieDetailRow.dieNo || '-' }}</el-descriptions-item>
        <el-descriptions-item label="刀模名称">{{ dieDetailRow.dieName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="规格参数">{{
          dieDetailRow.specification || '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="版本">{{ dieDetailRow.version || '-' }}</el-descriptions-item>
        <el-descriptions-item label="数量">{{ dieDetailRow.quantity ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="存放位置">{{
          dieDetailRow.location || '-'
        }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ dieDetailRow.status || '-' }}</el-descriptions-item>
        <el-descriptions-item label="详情">{{ dieDetailRow.detail || '-' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
    <BomFormDialog
      v-if="data?.bom.bomId"
      v-model="bomVisible"
      :bom-id="Number(data.bom.bomId)"
      @success="sourcesSaved"
    />
    <RouteFormDialog
      v-if="data?.routing.routingId"
      v-model="routeVisible"
      :routing-id="Number(data.routing.routingId)"
      @success="sourcesSaved"
    />
    <ProjectMaterialBomImportDialog
      v-if="bomImportVisible"
      v-model="bomImportVisible"
      :bom-code="bomImportBomCode"
      :current-materials="bomImportCurrentMaterials"
      @confirm="applyBomImport"
    />
  </div>
</template>

<script setup lang="ts">
import InkBatchPicker from '@/components/printing/InkBatchPicker.vue'
import { inkColorRequirements } from './docset'
import type { InkBatch } from '@/api/engineering/inkBatch'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch, toRef } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRouter } from 'vue-router'
import { useUserStore } from '@/store/modules/user'
import {
  normalizeWorkSpec,
  workSpecContent,
  productWorkSpecApi,
  embossFields,
  workSpecColors,
  type ProductWorkSpec,
  type ProjectMaterial,
  nestProjectMaterials,
  flattenProjectMaterials,
} from '@/api/product/workSpec'
import SvgIcon from '@/components/SvgIcon/index.vue'
import StandardProcessSelector from '@/components/Selector/StandardProcessSelector.vue'
import ProductSpecPreview from './ProductSpecPreview.vue'
import { MATERIAL_MODE_ORIGINAL, materialModeRows, materialModeWarnings } from './workSpecMaterialMode'
import StructureDrawingUpload from './StructureDrawingUpload.vue'
import { useWorkSpecAttachmentSession } from './useWorkSpecAttachmentSession'
import ProductPrintSpecPanel from './ProductPrintSpecPanel.vue'
import WorkSpecWorkflow from './WorkSpecWorkflow.vue'
import BomFormDialog from '@/views/product/bom/components/BomFormDialog.vue'
import { engineeringResourceApi } from '@/api/engineering/resource'
import DiePickerDialog from '@/components/engineering/DiePickerDialog.vue'
import { normalizeDieOption, type DieOption } from '@/components/engineering/diePicker'
import RouteFormDialog from '@/views/product/route/components/RouteFormDialog.vue'
import WorkSpecIssuesPanel from './WorkSpecIssuesPanel.vue'
import ProjectMaterialBomImportDialog from './ProjectMaterialBomImportDialog.vue'
import { mergeBomImportMaterials } from './bomMaterialImport'
import { buildWorkSpecIssues, type WorkSpecIssueTarget } from './workSpecIssues'
import {
  documentFileCaption,
  loadDocset,
  plain,
  dieLocationKey,
  dieLocationLabel,
  flattenedBom,
  projectMaterialFromBom,
  groupProjectMaterials,
  groupBomMaterials,
  renderFile,
  type DocsetData,
} from './docset'

const props = withDefaults(
  defineProps<{
    productId: number
    productCode: string
    productName: string
    /** 列表「作业规范」入口以只读查看打开；编辑走「制定规范/继续制定」。 */
    viewOnly?: boolean
    /** 最新已发布版本的定版依据是否已变（dev-20261205-012）。 */
    basisChanged?: boolean
    basisLabels?: string[]
  }>(),
  { viewOnly: false, basisChanged: false, basisLabels: () => [] }
)
const basisLabelText = computed(() =>
  props.basisLabels && props.basisLabels.length
    ? props.basisLabels.join('、')
    : 'BOM / 工艺路线 / 图纸类附件 / 印刷行菲林样式'
)
const emit = defineEmits<{ busy: [value: boolean]; updated: []; locateIssue: [target: WorkSpecIssueTarget] }>()
const inkRouter = useRouter()
const panelRoot = ref<HTMLElement>()
/** 正文锚点（任务码 dev-20261207-008）：长正文按节跳转，不拆页签。 */
const SPEC_ANCHORS = [
  { key: 'structure', label: '结构图' },
  { key: 'emboss', label: '凹凸条件' },
  { key: 'note', label: '备注' },
  { key: 'materials', label: '项目材料' },
  { key: 'routing', label: '作业流程' },
  { key: 'issuance', label: '变更发行' },
]
function scrollToSection(key: string) {
  panelRoot.value
    ?.querySelector<HTMLElement>(`[data-spec-anchor="${key}"]`)
    ?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}
const issueContext = computed(() => ({
  productId: props.productId, productCode: props.productCode, productName: props.productName,
  bom: data.value?.bom, routing: data.value?.routing,
  files: data.value?.files.map((file) => ({ ...file, fileName: file.originalName || file.name, displayName: file.name })),
}))
const sourceIssues = computed(() => buildWorkSpecIssues([
  ...(data.value?.warnings || []),
  ...materialWarnings.value,
  ...(data.value?.workSpec.projectMaterialsCheck?.errors || []),
  ...(data.value?.workSpec.projectMaterialsCheck?.warnings || []),
], issueContext.value))
function locateIssue(target: WorkSpecIssueTarget) {
  if (loading.value || editing.value || !user.hasPermission('product:view')) return
  if (target === 'attachments' || target === 'customer') emit('locateIssue', target)
  else panelRoot.value?.querySelector<HTMLElement>(`[data-issue-target="${target}"]`)?.scrollIntoView({ block: 'center', behavior: 'smooth' })
}
const draftSession = useWorkSpecAttachmentSession(
  toRef(props, 'productId'),
  toRef(props, 'productCode')
)
const saveSpec = (value: ProductWorkSpec) => draftSession.save(value)
const inkPicker = ref<InstanceType<typeof InkBatchPicker>>()
async function selectInkBatch(record: InkBatch) {
  if (!canEdit.value || loading.value || editing.value || savingInline.value) return
  const next = currentSpec()
  if (next.inkBatches?.some(item => item.batchId === record.batchId)) { ElMessage.warning('该罐已在规范中'); return }
  next.inkBatches = [...(next.inkBatches || []), record]
  await persistSpec(next, '油墨调配快照已保存')
}
async function removeInkBatch(id: number) {
  if (!canEdit.value || loading.value || editing.value || savingInline.value) return
  const next = currentSpec(); next.inkBatches = (next.inkBatches || []).filter(item => item.batchId !== id)
  await persistSpec(next, '油墨调配记录已移除')
}
/** 作业规范面板各保存入口共用同一份保存前汇总校验；只读/非负责人先被负责人锁拦截。 */
async function blockInvalidAttachments(): Promise<boolean> {
  const check = await draftSession.validateBeforeSave()
  if (check.ok) return false
  ElMessage.error(check.message)
  return true
}
const user = useUserStore()
// 制定任务锁（dev-20261020-013）：非负责人只能查看，隐藏保存/上传/排序/负责人入口。
const canEdit = computed(
  () =>
    user.hasPermission('engineering:work-spec:edit') && draftSession.canWrite.value && !props.viewOnly
)
async function ownerAction(transfer: boolean) {
  try {
    if (transfer) await draftSession.transfer()
    else await draftSession.claim()
    await loadData()
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close')
      ElMessage.error(cause instanceof Error ? cause.message : '负责人操作失败')
  }
}
// 只读查看、非负责人或已定版时，BOM/工艺路线等正文外编辑入口一并关闭（dev-20261020-019）。
const canEditBom = computed(
  () => !props.viewOnly && draftSession.canWrite.value && user.hasPermission('engineering:bom:edit')
)
const canEditRoute = computed(
  () =>
    !props.viewOnly && draftSession.canWrite.value && user.hasPermission('engineering:routing:edit')
)
const previewVisible = ref(false)
const loading = ref(false)
const loadError = ref('')
const printSpecBusy = ref(false)
let loadGeneration = 0
const data = shallowRef<DocsetData>()
const editorVisible = ref(false)
const embossDraft = reactive<Record<string, string>>({})
const embossEditing = ref(false)
const noteDraft = ref<string | null>(null)
const structureEditing = ref(false)
const savingInline = ref(false)
const publishedAt = ref('')
/** 发行日期展示口径（dev-20261013-029/031）：优先 issueDate；未填且已批准回退 confirmedAt；未批准留空。 */
const effectiveIssueDate = computed(() => effectiveIssueDateOf(data.value?.workSpec))
const editorTab = ref('requirements')
const drawingBusy = ref(false)
const structureUploadBusy = ref(false)
const bomVisible = ref(false)
const routeVisible = ref(false)
const bomImportVisible = ref(false)
const saving = ref(false)
const draft = ref<ProductWorkSpec>(normalizeWorkSpec())
const baseline = ref('')
const savingIssuance = ref(false)
const issuanceDraft = ref<ProductWorkSpec | null>(null)
const issuanceChanges = computed(() => issuanceDraft.value?.changes || [])
const dirty = computed(() => JSON.stringify(workSpecContent(draft.value)) !== baseline.value)
function isStructureDrawing(file: { category: string; documentType?: string | null }): boolean {
  return file.documentType === 'ENG_STR' || file.category === '结构图'
}
const structureOptions = computed(
  () =>
    data.value?.files.filter(
      (file) => file.productFile && isStructureDrawing(file) && file.kind !== 'other'
    ) || []
)
const structureFile = computed(() =>
  data.value?.workSpec.structureFileId
    ? data.value.files.find(
        (file) =>
          file.id === data.value?.workSpec.structureFileId &&
          isStructureDrawing(file) &&
          file.kind !== 'other'
      )
    : undefined
)
const structureImage = ref('')
const structurePreviewError = ref('')
let structurePreviewGeneration = 0
const structureCaption = computed(() =>
  structureFile.value ? documentFileCaption({ ...structureFile.value, name: '' }) : ''
)
async function loadStructureImage() {
  const generation = ++structurePreviewGeneration
  const file = structureFile.value
  structurePreviewError.value = ''
  if (!file) {
    if (structureImage.value) URL.revokeObjectURL(structureImage.value)
    structureImage.value = ''
    return
  }
  try {
    const images = await renderFile(file)
    if (generation !== structurePreviewGeneration) {
      images.forEach((image) => URL.revokeObjectURL(image.url))
      return
    }
    if (structureImage.value) URL.revokeObjectURL(structureImage.value)
    structureImage.value = images[0]?.url || ''
    images.slice(1).forEach((image) => URL.revokeObjectURL(image.url))
  } catch (e) {
    if (generation === structurePreviewGeneration) {
      if (structureImage.value) URL.revokeObjectURL(structureImage.value)
      structureImage.value = ''
      structurePreviewError.value = '结构图预览加载失败，请重新加载'
    }
    console.error('结构图加载失败', e)
  }
}
watch(structureFile, () => {
  void loadStructureImage()
})
const bomRows = computed(() => flattenedBom(data.value?.bom.items))
/** 项目材料固定原模式（任务 dev-20261209-036）：界面不再提供方案/原模式切换。 */
const materialMode = MATERIAL_MODE_ORIGINAL
const materialWarnings = computed(() => data.value ? materialModeWarnings({ ...data.value, materialMode }) : [])
const projectMaterialDraft = ref<ProjectMaterial[] | null>(null)
const projectMaterialSaving = ref(false)
const projectMaterialRows = computed(
  () =>
    projectMaterialDraft.value ??
    materialModeRows((data.value?.workSpec.projectMaterials
      ? flattenProjectMaterials(data.value.workSpec.projectMaterials)
      : bomRows.value), { ...data.value, materialMode }, 'B')
)
const projectMaterialGroups = computed(() =>
  projectMaterialDraft.value !== null || data.value?.workSpec.projectMaterials !== undefined
    ? groupProjectMaterials(projectMaterialRows.value)
    : groupBomMaterials(projectMaterialRows.value)
)
/** 从 BOM 引入弹窗使用的当前项目材料（编辑态草稿优先，否则为已保存项目材料）。 */
const bomImportCurrentMaterials = computed<ProjectMaterial[]>(() => {
  if (projectMaterialDraft.value !== null) return projectMaterialDraft.value
  const source = data.value?.workSpec.projectMaterials
  return source ? flattenProjectMaterials(source) : []
})
const bomImportBomCode = computed(() => String(data.value?.bom?.bomCode || ''))
/** 打开选择弹窗不修改任何数据；确认后才把所选行并入项目材料草稿，仍由用户点保存。 */
function openBomImport() {
  if (!canEdit.value || projectMaterialSaving.value) return
  bomImportVisible.value = true
}
function applyBomImport(payload: { rows: Record<string, any>[]; overwriteExisting: boolean }) {
  const merged = mergeBomImportMaterials(bomImportCurrentMaterials.value, payload.rows, {
    overwriteExisting: payload.overwriteExisting,
    spec: data.value?.workSpec,
  })
  projectMaterialDraft.value = merged
  resetRowSelection()
  ElMessage.success('已引入到项目材料草稿，请点击保存后生效')
}
/** 序号按项目组重新编号（1、2、3…），不沿用同名重复组的 groupNo。 */
const projectMaterialDisplayNo = computed<Record<number, number>>(() => {
  const result: Record<number, number> = {}
  let no = 0
  projectMaterialRows.value.forEach((_, index) => {
    if ((projectMaterialGroups.value[index]?.projectSpan || 0) > 0) result[index] = ++no
  })
  return result
})
/** 项目图标：优先用项目材料自带图标，缺失时回退当前 BOM 同项目行。 */
function projectMaterialIcon(index: number) {
  const group = projectMaterialGroups.value[index]
  if (group?.icon) return group.icon
  return (
    bomRows.value.find((item) => group?.processId != null && item.processId === group.processId)
      ?.icon || ''
  )
}
function projectMaterialSpan({ rowIndex, columnIndex }: { rowIndex: number; columnIndex: number }) {
  // 序号与项目都按项目组合并，每组只显示一个序号/一个项目；编辑态前面多一列勾选框，列号整体后移。
  const offset = projectMaterialDraft.value ? 1 : 0
  if (columnIndex !== offset && columnIndex !== offset + 1) return [1, 1]
  const span = projectMaterialGroups.value[rowIndex]?.projectSpan || 0
  return [span, span ? 1 : 0]
}
/** 项目选择/改名后同步整个项目组，保持合并。 */
function applyProjectMaterialProject(index: number, fields: Partial<ProjectMaterial>) {
  const rows = projectMaterialDraft.value
  if (!rows) return
  const span = projectMaterialGroups.value[index]?.projectSpan || 1
  for (let offset = 0; offset < span; offset++) Object.assign(rows[index + offset], fields)
}
function handleProjectMaterialChange(index: number, value: number | string | undefined) {
  // ID 由 @select 带名称/图标；这里只处理清空与手输名称。
  if (typeof value === 'number') return
  applyProjectMaterialProject(index, { processId: undefined, processName: value || '', icon: '' })
}
function handleProjectMaterialSelect(
  index: number,
  item: { processId: number; processName: string; icon?: string }
) {
  applyProjectMaterialProject(index, {
    processId: item.processId,
    processName: item.processName,
    icon: item.icon || '',
  })
}
function goRoute() {
  inkRouter.push('/product/route')
}
function startProjectMaterials() {
  resetRowSelection()
  // 未建立/空项目材料时用当前 BOM 行初始化，避免“查看有数据、点编辑变空表”。
  const source = data.value?.workSpec.projectMaterials
  if (!source || !source.length) {
    projectMaterialDraft.value = bomRows.value.map((row, index) =>
      projectMaterialFromBom(row, index, data.value?.workSpec)
    )
    return
  }
  projectMaterialDraft.value = JSON.parse(JSON.stringify(flattenProjectMaterials(source)))
}
/** 行外「新增」：追加到最后一个项目组，不新建组。 */
function addProjectMaterial() {
  const row = bomRows.value[0]
  const rows = projectMaterialDraft.value
  if (!row || !rows) {
    ElMessage.warning('当前 BOM 没有可选材料')
    return
  }
  const material = projectMaterialFromBom(row, rows.length, data.value?.workSpec)
  const last = rows[rows.length - 1]
  if (last) {
    material.processId = last.processId
    material.processName = last.processName
    material.icon = last.icon
  }
  rows.push(material)
  resetRowSelection()
}
/** 操作列「新增」：在当前项目组之后插入一行空白项目，形成新的项目组。 */
function addProjectMaterialGroup(index: number) {
  const rows = projectMaterialDraft.value
  if (!rows || !rows[index]) return
  const span = projectMaterialGroups.value[index]?.projectSpan || 1
  const insertAt = index + span
  rows.splice(insertAt, 0, {
    ...rows[index],
    processId: undefined,
    processName: '',
    icon: '',
    params: '',
    sortOrder: insertAt,
  })
  resetRowSelection()
}
function selectProjectMaterial(index: number, selected: string) {
  if (!projectMaterialDraft.value || !bomRows.value[Number(selected)]) return
  projectMaterialDraft.value[index] = projectMaterialFromBom(
    bomRows.value[Number(selected)],
    index,
    data.value?.workSpec
  )
}
/** 恢复规格：清空手动覆盖 params，回到按 BOM 事实计算的规格值。 */
function restoreProjectMaterialSpec(row: ProjectMaterial) {
  row.params = ''
}
/** 规格列：手填覆盖 params 优先，否则 尺寸（宽*长mm 或规格文本）+ 跳距，与纸张 B 版同口径。 */
function projectMaterialSpecText(row: ProjectMaterial | Record<string, any>) {
  if (row.params) return String(row.params)
  const width = Number(row.widthMm)
  const length = Number(row.lengthMm)
  const size =
    Number.isFinite(width) && width > 0 && Number.isFinite(length) && length > 0
      ? `${width}*${length}mm`
      : plain(row.specification)
  const split = plain(row.split)
  return [size, split ? `跳${split}` : ''].filter(Boolean).join(' ')
}
/** 模数列：BOM moduleQty，空值显示 —。 */
function projectMaterialModule(row: Record<string, any>) {
  const raw = row.moduleQty
  if (raw == null || plain(raw) === '') return '—'
  const value = Number(raw)
  return Number.isFinite(value) && value > 0 ? String(Number(value.toFixed(4))) : '—'
}
/** 基数列：BOM baseQty，空值显示 —。 */
function projectMaterialBase(row: Record<string, any>) {
  const raw = row.baseQty
  if (raw == null || plain(raw) === '') return '—'
  const value = Number(raw)
  return Number.isFinite(value) ? String(Number(value.toFixed(4))) : String(raw)
}
function moveProjectMaterial(index: number, delta: number) {
  const rows = projectMaterialDraft.value
  if (!rows || index + delta < 0 || index + delta >= rows.length) return
  const [row] = rows.splice(index, 1)
  rows.splice(index + delta, 0, row)
  resetRowSelection()
}
async function saveProjectMaterials() {
  if (!data.value || !projectMaterialDraft.value || !canEdit.value || projectMaterialSaving.value)
    return
  if (await blockInvalidAttachments()) return
  projectMaterialSaving.value = true
  try {
    const next = normalizeWorkSpec(data.value.workSpec)
    next.projectMaterials = nestProjectMaterials(
      projectMaterialDraft.value.map((row, index) => ({
        ...row,
        sortOrder: index,
      }))
    )
    // 刀模引用（任务码 dev-20261205-019）：分组默认 + 行级覆盖随规范保存，同时把位置写回 dieLocation 供打印取数。
    next.dieRefs = { ...(draftSession.spec.value.dieRefs || {}) }
    next.dieRowRefs = { ...(draftSession.spec.value.dieRowRefs || {}) }
    const locations: Record<string, string> = { ...(next.dieLocation || {}) }
    projectMaterialRows.value.forEach((_row, index) => {
      const ref = dieRefAt(index)
      if (ref) locations[rowDieKey(index)] = ref.location || ''
    })
    next.dieLocation = locations
    await saveSpec(next)
    projectMaterialDraft.value = null
    resetRowSelection()
    await sourcesSaved()
    ElMessage.success('项目材料已保存')
  } catch (error) {
    if (error !== 'cancel' && error !== 'close')
      ElMessage.error(error instanceof Error ? error.message : '项目材料保存失败')
  } finally {
    projectMaterialSaving.value = false
  }
}

const dieRows = computed(() =>
  bomRows.value.map((row) => ({ key: dieLocationKey(row), label: dieLocationLabel(row) }))
)
const dieCurrentKeys = computed(() => new Set(bomRows.value.map((row) => dieLocationKey(row))))
const dieMap = computed<Record<string, string>>(() => data.value?.workSpec.dieLocation || {})
// 刀模关联（dev-20261210-009）：只写行级快照 dieRowRefs；dieRefs 仅保留历史读取兜底。
const diePickerVisible = ref(false)
const diePickerScope = ref<'row' | 'batch'>('row')
const diePickerIndex = ref(0)
const dieDetailVisible = ref(false)
const dieDetailRow = ref<any>(null)
/** 编辑态勾选的材料行（按行号；新增/删除/移动行后清空，避免错位）。 */
const selectedRowIndexes = ref<Set<number>>(new Set())
function projectGroupKeyAt(index: number) {
  const group: any = projectMaterialGroups.value[index]
  return String(
    group?.projectGroupKey ||
      `${group?.processId ?? ''}|${group?.projectName || ''}|${group?.groupNo ?? ''}`
  )
}
function rowDieKey(index: number) {
  const row = projectMaterialRows.value[index]
  return row ? dieLocationKey(row as any) : ''
}
function dieRefAt(index: number) {
  const spec = draftSession.spec.value
  const rowKey = rowDieKey(index)
  const rowRef = rowKey ? (spec.dieRowRefs || {})[rowKey] : undefined
  if (rowRef) return rowRef
  return (spec.dieRefs || {})[projectGroupKeyAt(index)]
}
function openDiePicker(index: number, scope: 'row' | 'batch' = 'row') {
  if (!projectMaterialDraft.value) return
  diePickerIndex.value = index
  diePickerScope.value = scope
  diePickerVisible.value = true
}
function openBatchDiePicker() {
  if (!selectedRowIndexes.value.size) {
    ElMessage.warning('请先勾选要关联刀模的材料行')
    return
  }
  openDiePicker(-1, 'batch')
}
const diePickerTitle = computed(() =>
  diePickerScope.value === 'batch' && selectedRowIndexes.value.size
    ? `关联刀模（已选 ${selectedRowIndexes.value.size} 行）`
    : '关联刀模'
)
/** 打开弹窗时带入的当前已选刀模：行级取该行；批量取所选行的公共值，不一致视为未选。 */
const diePickerCurrent = computed<DieOption | null>(() => {
  const targets =
    diePickerScope.value === 'batch' ? [...selectedRowIndexes.value] : [diePickerIndex.value]
  const refs = targets.map((index) => dieRefAt(index)).filter((ref) => !!ref)
  if (!refs.length) return null
  const first = refs[0]
  if (refs.some((ref) => ref.dieNo !== first.dieNo)) return null
  return {
    dieId: first.dieId,
    dieNo: first.dieNo,
    dieName: first.dieName || '',
    location: first.location || '',
  }
})
function dieSnapshot(die: DieOption) {
  return {
    dieId: die.dieId,
    dieNo: die.dieNo,
    dieName: die.dieName || '',
    location: die.location || '',
  }
}
function applyDie(die: DieOption) {
  const rows = projectMaterialDraft.value
  if (!rows || !die) return
  const spec = draftSession.spec.value
  const ref = dieSnapshot(die)
  const targets =
    diePickerScope.value === 'batch' ? [...selectedRowIndexes.value] : [diePickerIndex.value]
  spec.dieRowRefs = { ...(spec.dieRowRefs || {}) }
  for (const index of targets) {
    const target = rows[index]
    const key = rowDieKey(index)
    if (!target || !key) continue
    spec.dieRowRefs[key] = { ...ref }
    target.dieLocation = ref.location
  }
  if (diePickerScope.value === 'batch') resetRowSelection()
  diePickerVisible.value = false
}
function clearRowDie(index: number) {
  const key = rowDieKey(index)
  if (!key) return
  const spec = draftSession.spec.value
  const next = { ...(spec.dieRowRefs || {}) }
  delete next[key]
  spec.dieRowRefs = next
  const groupRef = (spec.dieRefs || {})[projectGroupKeyAt(index)]
  const target = projectMaterialDraft.value?.[index]
  if (target) target.dieLocation = groupRef?.location || ''
}
function resetRowSelection() {
  selectedRowIndexes.value = new Set()
}
const allRowsSelected = computed(
  () =>
    projectMaterialRows.value.length > 0 &&
    selectedRowIndexes.value.size === projectMaterialRows.value.length
)
const someRowsSelected = computed(
  () => selectedRowIndexes.value.size > 0 && !allRowsSelected.value
)
function toggleRowSelected(index: number, checked: boolean) {
  const next = new Set(selectedRowIndexes.value)
  if (checked) next.add(index)
  else next.delete(index)
  selectedRowIndexes.value = next
}
function toggleAllRows(checked: boolean) {
  selectedRowIndexes.value = checked
    ? new Set(projectMaterialRows.value.map((_row, index) => index))
    : new Set()
}
function cancelProjectMaterials() {
  projectMaterialDraft.value = null
  resetRowSelection()
}
function removeProjectMaterial(index: number) {
  const rows = projectMaterialDraft.value
  if (!rows || !rows[index]) return
  const key = rowDieKey(index)
  if (key) {
    const spec = draftSession.spec.value
    const next = { ...(spec.dieRowRefs || {}) }
    delete next[key]
    spec.dieRowRefs = next
  }
  rows.splice(index, 1)
  resetRowSelection()
}
async function showDieDetail(ref: any) {
  dieDetailRow.value = ref
  dieDetailVisible.value = true
  try {
    const res: any = await engineeringResourceApi.dies({
      keyword: ref?.dieNo || undefined,
      pageNum: 1,
      pageSize: 10,
    })
    const records = res?.data?.records || []
    // 台账列表是下划线字段：按 ID 命中后归一再展示，避免详情里编号/名称空白。
    const found = records.find((row: any) => String(row.die_id ?? row.dieId) === String(ref?.dieId))
    const normalized = normalizeDieOption(found)
    if (found) dieDetailRow.value = normalized ? { ...found, ...normalized } : found
  } catch {
    // 拉取详情失败时保留已保存的编号/位置，不影响只读查看
  }
}
const dieUnmatched = computed(() =>
  Object.entries(dieMap.value)
    .filter(([key, value]) => !dieCurrentKeys.value.has(key) && String(value || '').trim())
    .map(([key, value]) => ({ key, value }))
)
const materialRows = computed(() => [
  ...bomRows.value.map((item, index) => ({
    key: dieLocationKey(item),
    index: index + 1,
    item,
    pending: false,
  })),
  ...dieUnmatched.value.map(({ key }) => ({
    key,
    index: 0,
    item: null as Record<string, any> | null,
    pending: true,
  })),
])
const dieDraft = ref<Record<string, string>>({})
const dieSaving = ref(false)
// 显式编辑/保存模式（dev-20261013-033）：仅点「编辑」后可改，仅点「保存」落库；不动 BOM 表。
const dieEditing = ref(false)
const dieLegacyCleared = ref(false)
const hasLegacyDie = computed(
  () =>
    !!String(data.value?.workSpec.dieLocationText || '').trim() &&
    Object.keys(dieMap.value).length === 0
)
const draftDieUnmatched = computed(() =>
  Object.entries(draft.value.dieLocation || {})
    .filter(([key]) => !dieCurrentKeys.value.has(key))
    .map(([key, value]) => ({ key, value }))
)
function deleteDieKey(key: string) {
  delete draft.value.dieLocation[key]
}
function migrateLegacyDie() {
  if (!data.value || !canEdit.value) return
  const spec = normalizeWorkSpec(JSON.parse(JSON.stringify(data.value.workSpec)))
  const lines = String(spec.dieLocationText || '').split(/\r?\n/)
  const map: Record<string, string> = {}
  bomRows.value.forEach((row, index) => {
    const value = (lines[index] || '').trim()
    if (value) map[dieLocationKey(row)] = value
  })
  dieDraft.value = { ...dieMap.value, ...map }
  dieLegacyCleared.value = true
  dieEditing.value = true
}
function startDieEdit() {
  if (!canEdit.value) return
  dieDraft.value = { ...dieMap.value }
  dieLegacyCleared.value = false
  dieEditing.value = true
}
function cancelDieEdit() {
  dieDraft.value = { ...dieMap.value }
  dieLegacyCleared.value = false
  dieEditing.value = false
}
/** 显式保存：整列一次性保存（不随输入即存），走既有通用保存（含 revision 校验）。 */
async function saveDieLocationAll() {
  const spec = data.value?.workSpec
  if (!spec || dieSaving.value || !canEdit.value) return
  if (await blockInvalidAttachments()) return
  const map: Record<string, string> = {}
  for (const [key, value] of Object.entries(dieDraft.value)) {
    const text = String(value ?? '').trim()
    if (text) map[key] = text
  }
  const next = normalizeWorkSpec(JSON.parse(JSON.stringify(spec)))
  next.dieLocation = map
  if (dieLegacyCleared.value) next.dieLocationText = ''
  dieSaving.value = true
  try {
    await saveSpec(next)
    ElMessage.success('刀模位置已保存')
    dieEditing.value = false
    dieLegacyCleared.value = false
    await sourcesSaved()
  } catch (e) {
    console.error('保存刀模位置失败', e)
    ElMessage.error(e instanceof Error ? e.message : '刀模位置保存失败，请重试')
  } finally {
    dieSaving.value = false
  }
}
watch(
  dieMap,
  (value) => {
    if (!dieEditing.value) dieDraft.value = { ...value }
  },
  { immediate: true }
)
const editing = computed(
  () =>
    structureUploadBusy.value ||
    structureEditing.value ||
    embossEditing.value ||
    savingInline.value ||
    saving.value ||
    savingIssuance.value ||
    noteDraft.value !== null ||
    issuanceDraft.value !== null ||
    dieEditing.value ||
    editorVisible.value ||
    projectMaterialDraft.value !== null ||
    projectMaterialSaving.value ||
    bomVisible.value ||
    routeVisible.value ||
    bomImportVisible.value ||
    printSpecBusy.value ||
    dieSaving.value
)
/** 编辑态可继续打开选择弹窗；仅保存中或其它行内编辑占用时禁用。 */
const projectMaterialImportDisabled = computed(
  () => projectMaterialSaving.value || (projectMaterialDraft.value === null && editing.value)
)
/** 未保存/忙碌来源（dev-20261021-025）：给父级抽屉提示“具体哪里没保存”。 */
const guardDetails = computed(() => {
  const busyReasons: string[] = []
  const dirtyReasons: string[] = []
  if (structureUploadBusy.value) busyReasons.push('结构图正在上传')
  if (savingInline.value) busyReasons.push('凹凸字段正在保存')
  if (saving.value) busyReasons.push('工程规范正在保存')
  if (savingIssuance.value) busyReasons.push('发行信息正在保存')
  if (projectMaterialSaving.value) busyReasons.push('项目材料正在保存')
  if (dieSaving.value) busyReasons.push('刀模位置正在保存')
  if (printSpecBusy.value) busyReasons.push('印刷备注正在保存')
  if (structureEditing.value && !structureUploadBusy.value) dirtyReasons.push('结构图有未保存修改')
  if (embossEditing.value) dirtyReasons.push('凹凸字段有未保存修改')
  if (noteDraft.value !== null) dirtyReasons.push('工程备注有未保存修改')
  if (issuanceDraft.value !== null) dirtyReasons.push('发行信息有未保存修改')
  if (dieEditing.value) dirtyReasons.push('刀模位置有未保存修改')
  if (projectMaterialDraft.value !== null)
    dirtyReasons.push(`项目材料有未保存修改（${projectMaterialDraft.value.length} 行）`)
  if (editorVisible.value)
    dirtyReasons.push(dirty.value ? '工程规范有未保存修改' : '工程规范编辑窗口未关闭')
  if (bomVisible.value) dirtyReasons.push('BOM 窗口未关闭')
  if (routeVisible.value) dirtyReasons.push('工艺路线窗口未关闭')
  if (bomImportVisible.value) dirtyReasons.push('从 BOM 引入窗口未关闭')
  return {
    busy: busyReasons.length > 0,
    dirty: dirtyReasons.length > 0,
    reasons: [...busyReasons, ...dirtyReasons],
  }
})
/** 保存当前所有可自动保存的草稿；无法自动保存的窗口返回 false，由离场拦截留在原处。 */
async function saveIfDirty(): Promise<boolean> {
  if (guardDetails.value.busy) return false
  try {
    if (projectMaterialDraft.value !== null) await saveProjectMaterials()
    if (noteDraft.value !== null) await saveNote()
    if (issuanceDraft.value !== null) await saveIssuance()
    if (embossEditing.value) await saveEmboss()
    if (dieEditing.value) await saveDieLocationAll()
    if (editorVisible.value) {
      if (dirty.value) await save()
      else editorVisible.value = false
    }
    if (
      structureEditing.value ||
      bomVisible.value ||
      routeVisible.value ||
      bomImportVisible.value
    ) {
      ElMessage.warning('结构图、BOM、工艺路线或从 BOM 引入窗口无法自动保存，请先在窗口内保存或取消')
      return false
    }
    return !guardDetails.value.dirty
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '保存未完成')
    return false
  }
}
/** 放弃本次草稿（仅在用户明确选择“放弃修改”后调用）。 */
function discardIfDirty() {
  projectMaterialDraft.value = null
  noteDraft.value = null
  issuanceDraft.value = null
  embossEditing.value = false
  dieEditing.value = false
  editorVisible.value = false
  structureEditing.value = false
  bomVisible.value = false
  routeVisible.value = false
  bomImportVisible.value = false
}
defineExpose({
  guardState: () => guardDetails.value,
  saveIfDirty,
  discardIfDirty,
  locateIssue,
})
async function loadData() {
  const generation = ++loadGeneration
  loading.value = true
  loadError.value = ''
  try {
    const result = await loadDocset(props.productId)
    if (generation === loadGeneration) {
      data.value = result
      draftSession.adopt(result.workSpec)
      syncInline()
    }
    void loadPublishedAt()
  } catch (error) {
    if (generation === loadGeneration)
      loadError.value = error instanceof Error ? error.message : '作业规范加载失败，请重试'
  } finally {
    if (generation === loadGeneration) loading.value = false
  }
}
function edit(tab: string) {
  if (!data.value) return
  draft.value = normalizeWorkSpec(JSON.parse(JSON.stringify(data.value.workSpec)))
  baseline.value = JSON.stringify(workSpecContent(draft.value))
  editorTab.value = tab
  editorVisible.value = true
}
async function closeEditor(done?: () => void) {
  if (saving.value || drawingBusy.value) {
    ElMessage.warning('请先完成保存或图纸维护')
    return
  }
  if (dirty.value) {
    try {
      await ElMessageBox.confirm('工程规范有未保存修改，是否放弃？', '未保存修改', {
        confirmButtonText: '放弃修改',
        cancelButtonText: '继续编辑',
        type: 'warning',
      })
    } catch {
      return
    }
  }
  if (done) done()
  else editorVisible.value = false
}
async function save() {
  if (saving.value || drawingBusy.value) return
  if (await blockInvalidAttachments()) return
  if (draft.value.changes.some((change) => change.text.length > 1000)) {
    ElMessage.warning('请将变更说明整理到1000字以内，原始来源内容会保留')
    return
  }
  for (const field of embossFields) {
    const value = (draft.value.emboss[field.key] || '').trim()
    draft.value.emboss[field.key] = value
  }
  if (
    draft.value.structureFileId &&
    !structureOptions.value.some((file) => file.id === draft.value.structureFileId)
  ) {
    ElMessage.warning('结构图已不可用，请重新选择')
    return
  }
  saving.value = true
  try {
    const response: any = await saveSpec(draft.value)
    if (data.value) data.value = { ...data.value, workSpec: normalizeWorkSpec(response.data) }
    baseline.value = JSON.stringify(workSpecContent(draft.value))
    editorVisible.value = false
    ElMessage.success('工程规范已保存')
    await sourcesSaved()
  } catch (e) {
    console.error('保存工程规范失败', e)
    ElMessage.error(e instanceof Error ? e.message : '保存工程规范失败，请重试')
  } finally {
    saving.value = false
  }
}
function todayString(): string {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
}
/** 仅允许今天及以前（暂不启用“计划未来生效”，dev-20261013-031）。 */
function isFutureDate(date: Date): boolean {
  return date.getTime() > Date.now()
}
/** 发行日期计算口径（与纸张 WorkSpecPaper 一致）。 */
function effectiveIssueDateOf(spec?: ProductWorkSpec | null): string | null {
  return spec?.issueDate || (spec?.approved ? spec?.confirmedAt || null : null)
}
function startIssuanceEdit() {
  if (!data.value || !canEdit.value) return
  const clone = normalizeWorkSpec(JSON.parse(JSON.stringify(data.value.workSpec)))
  // 发行日期默认今天（可改；前端禁止未来）
  if (!clone.issueDate) clone.issueDate = todayString()
  issuanceDraft.value = clone
}
function cancelIssuance() {
  issuanceDraft.value = null
}
function addIssuanceChange() {
  const current = issuanceDraft.value
  if (!current || current.changes.length >= 100) return
  const now = new Date()
  const date =
    now.getFullYear() +
    '-' +
    String(now.getMonth() + 1).padStart(2, '0') +
    '-' +
    String(now.getDate()).padStart(2, '0')
  current.changes.push({
    date,
    text: '',
    color: '#ed00df',
    print: true,
    reason: '',
    sourceLogIds: [],
    sources: [],
  })
}
function removeIssuanceChange(index: number) {
  issuanceDraft.value?.changes.splice(index, 1)
}
async function saveIssuance() {
  const current = issuanceDraft.value
  if (!current || savingIssuance.value) return
  if (await blockInvalidAttachments()) return
  if (current.changes.some((change) => change.text.length > 1000)) {
    ElMessage.warning('请将变更说明整理到1000字以内')
    return
  }
  savingIssuance.value = true
  try {
    const response: any = await saveSpec(current)
    if (data.value) data.value = { ...data.value, workSpec: normalizeWorkSpec(response.data) }
    issuanceDraft.value = null
    ElMessage.success('变更内容 · 发行单位已保存')
    await sourcesSaved()
  } catch (e) {
    console.error('保存变更与发行失败', e)
    ElMessage.error(e instanceof Error ? e.message : '保存变更与发行失败，请重试')
  } finally {
    savingIssuance.value = false
  }
}
async function printRemarksSaved(workSpec: ProductWorkSpec) {
  if (data.value) data.value = { ...data.value, workSpec }
  await sourcesSaved()
}
function syncInline() {
  if (embossEditing.value) return
  const spec = data.value?.workSpec
  Object.keys(embossDraft).forEach((key) => delete embossDraft[key])
  Object.entries(spec?.emboss || {}).forEach(([key, value]) => {
    embossDraft[key] = value
  })
}
function currentSpec(): ProductWorkSpec {
  return normalizeWorkSpec(JSON.parse(JSON.stringify(data.value?.workSpec || {})))
}
async function persistSpec(next: ProductWorkSpec, message: string) {
  if (savingInline.value) return
  if (await blockInvalidAttachments()) return false
  savingInline.value = true
  try {
    const response: any = await saveSpec(next)
    if (data.value) data.value = { ...data.value, workSpec: normalizeWorkSpec(response.data) }
    ElMessage.success(message)
    await sourcesSaved()
    return true
  } catch (e) {
    console.error(message, e)
    ElMessage.error(e instanceof Error ? e.message : message + '失败，请重试')
    return false
  } finally {
    savingInline.value = false
  }
}
function startEmbossEdit() {
  if (!data.value || !canEdit.value || loading.value || editing.value) return
  syncInline()
  embossEditing.value = true
}
function cancelEmbossEdit() {
  if (savingInline.value) return
  embossEditing.value = false
  syncInline()
}
async function saveEmboss() {
  if (!data.value || !canEdit.value || !embossEditing.value || savingInline.value) return
  const spec = currentSpec()
  const values: Record<string, string> = {}
  for (const field of embossFields) {
    const value = (embossDraft[field.key] || '').trim()
    if (value) values[field.key] = value
  }
  spec.emboss = values
  if (await persistSpec(spec, '凹凸条件已保存')) {
    embossEditing.value = false
    syncInline()
  }
}
function startNoteEdit() {
  if (!data.value || !canEdit.value) return
  noteDraft.value = data.value.workSpec.engineeringRequirements || ''
}
async function saveNote() {
  if (noteDraft.value === null) return
  const spec = currentSpec()
  spec.engineeringRequirements = noteDraft.value
  if (await persistSpec(spec, '备注已保存')) noteDraft.value = null
}
function startStructureEdit() {
  if (!data.value || !canEdit.value || editing.value || loading.value) return
  structureEditing.value = true
}
async function structureSaved() {
  structureEditing.value = false
  await sourcesSaved()
}
async function loadPublishedAt() {
  try {
    const response: any = await productWorkSpecApi.listVersions(props.productId)
    const list: any[] = response?.data || []
    const latest = list
      .filter((item) => item?.publishedAt)
      .sort((a, b) => String(b.publishedAt).localeCompare(String(a.publishedAt)))[0]
    publishedAt.value = latest?.publishedAt || ''
  } catch {
    publishedAt.value = ''
  }
}
async function sourcesSaved() {
  await loadData()
  emit('updated')
}
async function refreshDrawings() {
  await loadData()
}
// 冲突后用户可能继续修订文字；显式恢复读取当前输入，而不是第一次失败时的副本。
function collectRecoveryContent(attempt?: ProductWorkSpec) {
  if (editorVisible.value) return normalizeWorkSpec(JSON.parse(JSON.stringify(draft.value)))
  if (issuanceDraft.value) return normalizeWorkSpec(JSON.parse(JSON.stringify(issuanceDraft.value)))
  if (
    !attempt &&
    noteDraft.value === null &&
    !dieEditing.value &&
    !embossEditing.value &&
    projectMaterialDraft.value === null
  )
    return undefined
  const next = normalizeWorkSpec(JSON.parse(JSON.stringify(attempt || data.value?.workSpec || {})))
  if (projectMaterialDraft.value !== null)
    next.projectMaterials = nestProjectMaterials(
      projectMaterialDraft.value.map((row, index) => ({
        ...row,
        sortOrder: index,
      }))
    )
  if (noteDraft.value !== null) next.engineeringRequirements = noteDraft.value
  if (embossEditing.value) next.emboss = { ...embossDraft }
  if (dieEditing.value) {
    next.dieLocation = { ...dieDraft.value }
    if (dieLegacyCleared.value) next.dieLocationText = ''
  }
  return next
}
draftSession.recoveryContent.value = collectRecoveryContent
watch(draftSession.recovered, () => {
  projectMaterialDraft.value = null
  embossEditing.value = false
  noteDraft.value = null
  issuanceDraft.value = null
  dieEditing.value = false
  editorVisible.value = false
  structureEditing.value = false
  bomImportVisible.value = false
  void loadData()
})
watch(
  () => draftSession.spec.value.revision,
  (revision) => {
    if (
      data.value &&
      revision &&
      data.value.workSpec.revision !== revision &&
      !editing.value &&
      !savingInline.value &&
      !saving.value &&
      !savingIssuance.value
    )
      void loadData()
  }
)
watch(
  () => editing.value,
  (value) => emit('busy', value)
)
watch(
  () => props.productId,
  () => {
    projectMaterialDraft.value = null
    embossEditing.value = false
    structureEditing.value = false
    structurePreviewGeneration++
    if (structureImage.value) URL.revokeObjectURL(structureImage.value)
    structureImage.value = ''
    data.value = undefined
    previewVisible.value = false
    bomImportVisible.value = false
    void loadData()
  },
  { immediate: true }
)
onBeforeUnmount(() => {
  if (draftSession.recoveryContent.value === collectRecoveryContent)
    draftSession.recoveryContent.value = undefined
  loadGeneration++
  structurePreviewGeneration++
  if (structureImage.value) URL.revokeObjectURL(structureImage.value)
  emit('busy', false)
})
</script>

<style scoped>
.work-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 12px;
}
.source-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.owner-status {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.work-actions .el-button + .el-button {
  margin-left: 0;
}
.data-sections {
  min-height: 120px;
}
.data-section {
  margin-bottom: 20px;
  padding: 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
}
.section-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.section-heading h3 {
  margin: 0;
  font-size: 15px;
}
.pending-row {
  color: var(--el-color-warning);
  font-weight: 500;
}
.die-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}
.die-head-actions {
  display: flex;
  align-items: center;
}
.die-alert {
  margin-top: 12px;
}
.multiline {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  margin: 0;
  line-height: 1.7;
}
.spec-top {
  display: grid;
  grid-template-columns: 250px auto minmax(0, 1fr);
  gap: 16px;
  align-items: stretch;
  margin-bottom: 20px;
}
.spec-top-col {
  display: flex;
  flex-direction: column;
  min-width: 0;
  height: 321px;
  box-sizing: border-box;
  padding: 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
}
.spec-top-col .section-heading {
  margin-bottom: 12px;
}
.structure-image {
  max-width: 100%;
  max-height: 100%;
  min-height: 0;
  object-fit: contain;
}
.empty-hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.structure-caption {
  margin: 8px 0 0;
  font-size: 12px;
  color: #697586;
  text-align: center;
}
.data-message {
  margin-bottom: 12px;
}
.editor-product {
  margin-bottom: 12px;
  color: #697586;
}
.emboss-fields {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 20px;
}
.change-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.change-row {
  display: grid;
  grid-template-columns: 150px 1fr 90px 65px 45px;
  gap: 10px;
  margin-bottom: 10px;
  align-items: start;
}
.change-row :deep(.el-date-editor) {
  width: 150px;
}
.change-card {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 12px;
  margin-bottom: 12px;
}
.change-tip,
.change-source {
  font-size: 12px;
  color: #697586;
  line-height: 1.6;
}
.change-source {
  margin-top: 8px;
}
.source-options {
  display: block;
  max-height: 420px;
  overflow: auto;
}
.source-option {
  padding: 8px 0;
  border-bottom: 1px solid #ebeef5;
}
.source-option p,
.source-details p {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font-size: 12px;
  margin: 6px 0;
}
.source-details {
  margin-top: 6px;
  font-size: 12px;
  color: #697586;
}
.issue-form {
  margin-top: 24px;
  border-top: 1px solid #ebeef5;
  padding-top: 20px;
}
.issuance {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 16px;
  align-items: start;
}
.issuance-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
@media (max-width: 900px) {
  .issuance {
    grid-template-columns: 1fr;
  }
}
/* 项目材料编辑（dev-20261021-024）：项目图标+名称同一单元格；规格与手动覆盖上下排列 */
.project-material-project {
  display: flex;
  align-items: center;
  gap: 6px;
}
.project-material-project :deep(.el-input) {
  flex: 1;
}
.die-warning {
  margin-right: 6px;
}
.die-location {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.spec-anchor-nav {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
  margin: 6px 0 4px;
}
.spec-anchor-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-right: 4px;
}
</style>
