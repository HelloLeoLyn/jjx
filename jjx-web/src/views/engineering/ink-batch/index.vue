<template>
  <div class="app-container ink-batch-page">
    <header class="page-heading">
      <div>
        <h2>油墨调配</h2>
        <p>管理调配配方、存放位置与剩余量</p>
      </div>
      <div class="heading-actions">
        <el-popover placement="bottom-end" :width="360" trigger="click">
          <template #reference><el-button text>使用说明</el-button></template>
          <div class="usage-guide">
            <strong>调配与库存</strong>
            <p>一次调配对应一个存放位置，保存后按原料合计入库，并扣减原料库存。</p>
            <p>剩余量随领用、撤销、报废和盘点自动更新；换位请到「油墨库位」移库。</p>
            <p>溶剂说明不计入原料合计，需要计量时请录入原料行。</p>
          </div>
        </el-popover>
        <el-button v-if="canEdit" type="primary" @click="open()">＋ 新建调配</el-button>
      </div>
    </header>
    <el-alert v-if="productFilter" type="info" :closable="false" class="product-filter-tip">
      当前仅显示产品{{ productFilterLabel }}的调配记录。
      <el-button link type="primary" @click="clearProductFilter">查看全部</el-button>
    </el-alert>
    <el-form inline class="filter-bar" @submit.prevent="load(1)">
      <el-form-item label="位置 / 色号"
        ><el-input v-model="keyword" clearable placeholder="输入位置编码或色号"
      /></el-form-item>
      <el-form-item label="产品">
        <ProductSelector
          :model-value="productFilter ?? null"
          valueType="productId"
          status-scope="active"
          clearable
          allow-remote-with-options
          :options="productFilterOptions"
          placeholder="按产品筛选（等价机种）"
          class="product-filter"
          @change="onProductFilterChange"
        />
      </el-form-item>
      <div class="filter-actions">
        <el-button type="primary" :loading="loading" @click="load(1)">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>
    </el-form>
    <el-alert v-if="error" type="error" :title="error" :closable="false" class="list-error" />
    <section class="list-card">
      <div class="list-heading">
        <strong>调配记录</strong><span>共 {{ total }} 条</span>
      </div>
      <el-table :data="rows" v-loading="loading" class="batch-table">
        <el-table-column prop="batchNo" label="调配单号" min-width="140"
          ><template #default="{ row }">
            <el-button link type="primary" class="batch-number" @click="open(row, true)">{{
              row.batchNo || '查看调配单'
            }}</el-button>
          </template></el-table-column
        >
        <el-table-column label="色号" min-width="130" show-overflow-tooltip
          ><template #default="{ row }">
            <div class="list-color">
              <span
                class="color-swatch list-swatch"
                :class="{ empty: !isHexColor(row.colorSample) }"
                :style="colorSwatchStyle(row.colorSample)"
                aria-hidden="true"
              /><strong>{{ row.colorNo || '未指定色号' }}</strong>
            </div>
          </template></el-table-column
        >
        <el-table-column label="当前位置" min-width="145" show-overflow-tooltip
          ><template #default="{ row }">
            <div class="cell-stack">
              <span class="location-code">{{ row.tankNo || '未设置' }}</span
              ><small>{{ row.slotNo != null ? `小格 ${row.slotNo}` : '整格' }}</small>
            </div>
          </template></el-table-column
        >
        <el-table-column label="关联产品 / 机种" min-width="130" show-overflow-tooltip
          ><template #default="{ row }">
            <div class="cell-stack">
              <span>{{ row.productName || '未关联产品' }}</span
              ><small v-if="row.machineType">{{ row.machineType }}</small>
            </div>
          </template></el-table-column
        >
        <el-table-column label="调配信息" min-width="110" show-overflow-tooltip
          ><template #default="{ row }">
            <div class="cell-stack">
              <span>{{ row.worker || '—' }}</span
              ><small>{{ row.mixedDate || '—' }}</small>
            </div>
          </template></el-table-column
        >
        <el-table-column label="剩余量" min-width="105" align="right"
          ><template #default="{ row }"
            ><span class="balance-value">{{ formatGrams(row.remainingGrams) }}</span
            ><span class="weight-unit">g</span></template
          ></el-table-column
        >
        <el-table-column label="状态" width="75" align="center"
          ><template #default="{ row }"
            ><el-tag :type="InkBatchStatusEnum.getTagProps(row.status).type" effect="light">{{
              InkBatchStatusEnum.getLabel(row.status)
            }}</el-tag></template
          ></el-table-column
        >
        <el-table-column label="操作" width="160" fixed="right"
          ><template #default="{ row }">
            <el-button link type="primary" @click="open(row, true)">详情</el-button>
            <el-button v-if="canEdit && canEditBatch(row)" link @click="open(row)">编辑</el-button>
            <el-dropdown
              v-if="canEdit"
              trigger="click"
              class="row-more"
              popper-class="ink-batch-actions"
            >
              <el-button link aria-label="更多调配操作"
                >更多 <span aria-hidden="true">⌄</span></el-button
              >
              <template #dropdown
                ><el-dropdown-menu>
                  <el-dropdown-item @click="copy(row)">复制调配</el-dropdown-item>
                  <el-dropdown-item
                    v-if="canCancelBatch(row)"
                    divided
                    class="warning-action"
                    @click="cancelBatch(row)"
                    >撤销调配</el-dropdown-item
                  >
                  <el-dropdown-item
                    v-if="canVoidBatch(row)"
                    :divided="!canCancelBatch(row)"
                    class="danger-action"
                    @click="voidBatch(row)"
                    >报废</el-dropdown-item
                  >
                </el-dropdown-menu></template
              >
            </el-dropdown>
          </template></el-table-column
        >
        <template #empty
          ><el-empty
            :description="
              keyword || productFilter
                ? '没有符合条件的调配记录，请调整筛选条件'
                : '暂无调配记录，点击右上角新建调配'
            "
            :image-size="72"
        /></template>
      </el-table>
      <div class="list-footer">
        <el-pagination
          v-model:current-page="page"
          :page-size="20"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </div>
    </section>

    <el-dialog
      v-model="visible"
      :title="readOnly ? '调配详情与履历' : editingId ? '编辑调配' : '新建调配'"
      width="min(1280px, 96vw)"
      top="6vh"
      class="ink-batch-dialog"
      append-to-body
      :close-on-click-modal="false"
      @closed="detailGeneration++"
    >
      <div v-loading="detailLoading" class="batch-dialog">
        <el-alert
          v-if="currentStatusAlert"
          :type="currentStatusAlert.type"
          :title="currentStatusAlert.title"
          :closable="false"
          class="status-alert"
        />
        <div v-if="!readOnly && !editingId" class="mix-entry">
          <el-button @click="demandPickerVisible = true">选需求</el-button>
          <span v-if="mixContext" class="mix-entry-text"
            >参与 {{ mixDemandCount }} 行，建议 {{ mixSuggestedGrams.toFixed(3) }} g</span
          >
          <el-button v-if="mixContext" link @click="clearDemandPicker">清除</el-button>
          <span v-else class="mix-entry-text">未选需求时按普通新建保存</span>
        </div>
        <DemandLinePicker
          v-model="demandPickerVisible"
          :color-no="form.colorNo"
          @confirm="onDemandPicked"
        />
        <el-alert v-if="formError" type="error" :title="formError" :closable="false" />
        <el-alert
          v-if="mixContext"
          type="info"
          :closable="false"
          class="mix-tip"
          :title="`按需求合并调墨：色号 ${form.colorNo || '-'}，参与 ${mixDemandCount} 行，建议 ${mixSuggestedGrams.toFixed(3)} g；实调总重可小于建议值，差额留待补调。`"
        />
        <el-form
          label-width="88px"
          :disabled="readOnly || saving || detailLoading"
          class="batch-form"
          label-position="top"
        >
          <el-card shadow="never" class="section basics-section">
            <template #header><span class="section-step">01</span> 色号与存放</template>
            <el-row :gutter="20">
              <el-col v-if="editingId" :span="12"
                ><el-form-item label="调配单号"
                  ><el-input :model-value="currentBatchNo" disabled /></el-form-item
              ></el-col>
              <el-col :span="24">
                <el-form-item label="油墨位置" required>
                  <InkLocationPicker
                    v-model="form.locationId"
                    v-model:slot-no="form.slotNo"
                    :disabled="readOnly || saving || detailLoading"
                    :location-disabled="!!editingId"
                    :exclude-batch-id="editingId"
                  />
                  <div class="field-tip">
                    小格号 1-99，留空=整格；整格与按序号占用互斥。
                    <span v-if="editingId">换位请到油墨管理「油墨库位」移库。</span>
                  </div>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="色号" required>
                  <div class="sample-row">
                    <ColorCodePicker
                      v-model="form.colorNo"
                      :disabled="readOnly || saving || detailLoading"
                      style="flex: 1"
                      @pick="onColorPick"
                    />
                    <el-button
                      v-if="!readOnly"
                      :disabled="saving || detailLoading"
                      @click="openStylePicker"
                      >从样式选</el-button
                    >
                  </div>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="色样">
                  <div class="sample-row">
                    <span
                      class="color-swatch"
                      :class="{ empty: !sampleHex }"
                      :style="sampleSwatchStyle"
                    />
                    <span class="color-sample-text">{{
                      form.colorSample || '色号档案无色值'
                    }}</span>
                  </div>
                  <div class="field-tip">只读：由色号档案带出，说明在「更多」里</div>
                </el-form-item>
              </el-col>
              <template v-if="!mixContext">
                <el-col :span="12"
                  ><el-form-item label="产品"
                    ><ProductSelector
                      :model-value="form.productId ?? null"
                      valueType="productId"
                      status-scope="active"
                      allow-remote-with-options
                      :options="productOptions"
                      :disabled="readOnly || saving || detailLoading"
                      style="width: 100%"
                      @update:model-value="
                        (value: number | null) => (form.productId = value ?? null)
                      "
                      @change="onProductChange" /></el-form-item
                ></el-col>
                <el-col :span="12"
                  ><el-form-item label="机种"
                    ><el-input
                      :model-value="form.machineType"
                      disabled
                      :placeholder="
                        form.productId ? '由产品机种号派生' : '未选产品时为空'
                      " /></el-form-item
                ></el-col>
                <el-col :span="12"
                  ><el-form-item label="用途"
                    ><EnumSelect
                      :model-value="form.purpose ?? ''"
                      :enum-obj="InkBatchPurposeEnum"
                      placeholder="请选择用途"
                      @update:model-value="
                        (value: string) => (form.purpose = value)
                      " /></el-form-item
                ></el-col>
              </template>
              <el-col v-if="colorHint" :span="24"
                ><el-alert
                  :type="colorHint.type"
                  :title="colorHint.text"
                  :closable="false"
                  show-icon
              /></el-col>
              <el-col :span="24">
                <div v-if="!readOnly" class="more-toggle">
                  <el-button link @click="moreOpen = !moreOpen">{{
                    moreOpen ? '收起色样说明' : '更多'
                  }}</el-button>
                </div>
                <div v-show="readOnly ? !!form.colorSampleNote : moreOpen" class="more-fields">
                  <el-form-item label="色样说明"
                    ><el-input
                      v-model="form.colorSampleNote"
                      maxlength="500"
                      placeholder="如：客户样卡偏红，实物以签样为准"
                  /></el-form-item>
                </div>
              </el-col>
            </el-row>
          </el-card>

          <el-card shadow="never" class="section mixing-section">
            <template #header><span class="section-step">02</span> 调配信息</template>
            <el-row :gutter="20">
              <el-col :span="12"
                ><el-form-item label="调墨员" required
                  ><el-input
                    v-model="form.worker"
                    maxlength="100"
                    disabled
                    title="当前操作员，不可修改" /></el-form-item
              ></el-col>
              <el-col :span="12"
                ><el-form-item label="调墨日期" required
                  ><el-date-picker
                    v-model="form.mixedDate"
                    type="date"
                    value-format="YYYY-MM-DD"
                    style="width: 100%" /></el-form-item
              ></el-col>
              <el-col :span="12"
                ><el-form-item label="计划调墨量(g)"
                  ><el-input-number
                    v-model="form.plannedGrams"
                    :min="0"
                    :precision="3"
                    placeholder="可留空"
                    style="width: 100%"
                  />
                  <div class="field-tip">默认带出建议值；普通新建可留空</div></el-form-item
                ></el-col
              >
              <el-col :span="12"
                ><el-form-item label="原料合计（入库量）"
                  ><el-input :model-value="`${materialTotal.toFixed(3)} g`" disabled />
                  <div class="field-tip">保存时按原料合计入库，服务端重算</div></el-form-item
                ></el-col
              >
              <el-col v-if="totalHint" :span="24"
                ><el-alert
                  :type="totalHint.type"
                  :title="totalHint.text"
                  :closable="false"
                  show-icon
              /></el-col>
              <el-col :span="24">
                <details class="supplementary-fields" :open="!!form.solvent">
                  <summary>溶剂说明（不计入原料合计）</summary>
                  <el-form-item label="溶剂说明"
                    ><el-input
                      v-model="form.solvent"
                      maxlength="300"
                      placeholder="需要计量的溶剂请录入原料行"
                  /></el-form-item>
                </details>
              </el-col>
            </el-row>
          </el-card>

          <el-card shadow="never" class="section materials-section">
            <template #header>
              <div class="material-header">
                <span><span class="section-step">03</span> 原料配方</span>
                <div v-if="!readOnly" class="formula-actions">
                  <template v-if="!editingId && form.colorNo.trim()">
                    <el-button size="small" :loading="formulaLoading" @click="applyStandardFormula"
                      >按标准配方带出</el-button
                    >
                    <el-button size="small" :loading="formulaLoading" @click="copyPreviousBatch"
                      >复制上一罐</el-button
                    >
                    <span class="formula-hint">计划量有值时按计划量换算，留空按原配方量</span>
                  </template>
                  <el-button
                    v-if="canEdit"
                    size="small"
                    :disabled="saving || detailLoading"
                    @click="openFormulaLibrarySave"
                    >保存到配方库</el-button
                  >
                </div>
              </div>
            </template>
            <div class="field-tip">
              原料按克填写，保存时自动扣减原料库存。库存不足的原料会标红。
            </div>
            <el-alert
              v-if="stockError"
              :title="stockError"
              type="error"
              :closable="false"
              show-icon
              class="stock-error"
            />
            <el-table
              :data="form.materials"
              border
              size="small"
              show-summary
              :summary-method="materialSummary"
              :row-class-name="materialRowClass"
            >
              <el-table-column label="原料（搜索选择或新建油墨物料）" min-width="300"
                ><template #default="{ row, $index }">
                  <MaterialSelector
                    :key="$index + '-' + materialSelectorRevision"
                    :material-id="row.materialId"
                    :material-name="row.name"
                    material-meta="INK"
                    :create-permissions="materialCreatePermissions"
                    :disabled="readOnly || saving || detailLoading"
                    placeholder="输入油墨名称/编码搜索"
                    @select="(material: InventoryMaterial) => selectMaterial(row, material)"
                    @clear="clearMaterial(row)"
                    @create="(keyword: string) => openMaterialCreate(row, keyword)"
                  /> </template
              ></el-table-column>
              <el-table-column label="重量(g)" width="170"
                ><template #default="{ row }"
                  ><el-input-number
                    v-model="row.weight"
                    :disabled="readOnly || saving || detailLoading"
                    :min="0.001"
                    :precision="3"
                    :controls="false"
                    placeholder="必填"
                    style="width: 100%"
                    @change="row.percentage = undefined" /></template
              ></el-table-column>
              <el-table-column label="原料仓可用" width="230"
                ><template #default="{ row }">
                  <span v-if="!Number(row.materialId)" class="stock-muted">选择物料后查询</span>
                  <span
                    v-else-if="rawStockOf(row)"
                    :class="{ 'stock-short': materialShort(row) }"
                    >{{ materialStockText(row) }}</span
                  >
                  <span v-else class="stock-muted">查询中…</span>
                </template></el-table-column
              >
              <el-table-column label="百分比" width="130"
                ><template #default="{ row }">{{
                  row.percentage === undefined ? '保存后计算' : row.percentage + '%'
                }}</template></el-table-column
              >
              <el-table-column v-if="!readOnly" label="操作" width="80"
                ><template #default="{ $index }"
                  ><el-button
                    link
                    :disabled="saving || detailLoading || form.materials.length <= 1"
                    @click="form.materials.splice($index, 1)"
                    >删除</el-button
                  ></template
                ></el-table-column
              >
            </el-table>
            <el-button
              v-if="!readOnly"
              class="add-row"
              :disabled="form.materials.length >= 100"
              @click="form.materials.push({ name: '', weight: undefined })"
              >添加原料</el-button
            >
          </el-card>

          <el-form-item v-if="editingId && !readOnly" label="修改原因" required
            ><el-input v-model="form.reason" maxlength="300"
          /></el-form-item>
        </el-form>
        <section
          v-if="editingId && (form.sourceType || form.sourceNo || form.sourceProcess)"
          class="source-info"
        >
          <strong>调配来源</strong>
          <el-tag
            v-if="form.sourceType"
            :type="InkSourceTypeEnum.getTagProps(form.sourceType).type"
            >{{ InkSourceTypeEnum.getLabel(form.sourceType) }}</el-tag
          >
          <span v-if="form.sourceNo">{{ form.sourceNo }}</span
          ><span v-if="form.sourceProcess">{{ form.sourceProcess }}</span>
        </section>
        <BatchHistory :entries="history" />
      </div>
      <template #footer>
        <div class="dialog-footer">
          <div v-if="!readOnly" class="save-overview">
            <div class="save-metrics">
              <span
                >计划量
                <strong>{{
                  form.plannedGrams == null ? '未设置' : `${formatGrams(form.plannedGrams)} g`
                }}</strong></span
              ><span
                >原料合计
                <strong class="total-weight">{{ formatGrams(materialTotal) }} g</strong></span
              >
            </div>
            <span class="save-summary">{{ saveSummary }}</span>
          </div>
          <div v-else class="save-metrics">
            <span
              >当前剩余
              <strong class="total-weight">{{ formatGrams(form.remainingGrams) }} g</strong></span
            >
          </div>
          <div class="dialog-actions">
            <el-button :disabled="saving || voiding || cancelling" @click="visible = false"
              >关闭</el-button
            >
            <el-button
              v-if="!readOnly"
              type="primary"
              :disabled="detailLoading || productLoading || !!formError"
              :loading="saving"
              @click="save"
              >保存</el-button
            >
          </div>
        </div>
      </template>
    </el-dialog>

    <el-dialog
      v-model="formulaLibVisible"
      title="保存到配方库"
      width="min(720px, 96vw)"
      append-to-body
      :close-on-click-modal="false"
    >
      <div class="formula-lib-dialog">
        <el-alert
          v-if="formulaLibError"
          :title="formulaLibError"
          type="error"
          :closable="false"
          show-icon
          class="formula-lib-error"
        />
        <el-alert
          v-if="formulaLibEnabledCount > 0"
          :title="`该色号已有 ${formulaLibEnabledCount} 条启用配方；带出时取最近更新的一条`"
          type="warning"
          :closable="false"
          show-icon
          class="formula-lib-tip"
        />
        <el-form label-width="96px" :disabled="formulaLibSaving" class="formula-lib-form">
          <el-form-item label="色号" required>
            <el-input :model-value="formulaLibForm.colorNo" disabled />
          </el-form-item>
          <el-form-item label="配方名称" required>
            <el-input v-model="formulaLibForm.name" maxlength="200" placeholder="填写配方名称" />
          </el-form-item>
          <el-form-item label="状态">
            <EnumSelect v-model="formulaLibForm.status" :enum-obj="formulaStatusEnum" />
            <div class="field-tip">停用后调配页不再按标准配方带出该配方，可随时到配方库重新启用。</div>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="formulaLibForm.remark" type="textarea" :rows="2" maxlength="500" />
          </el-form-item>
          <el-form-item label="原料行">
            <el-table :data="formulaLibLines" border size="small" class="formula-lib-lines">
              <el-table-column label="原料" min-width="240">
                <template #default="{ row }">{{ row.name || '—' }}</template>
              </el-table-column>
              <el-table-column label="克数(g)" width="140" align="right">
                <template #default="{ row }">{{ formatGrams(row.grams) }}</template>
              </el-table-column>
            </el-table>
            <div class="field-tip">
              原料行只读预览；保存到配方库不扣料、不创建调配单，也不改动当前调配表单。
            </div>
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button :disabled="formulaLibSaving" @click="formulaLibVisible = false">取消</el-button>
        <el-button type="primary" :loading="formulaLibSaving" @click="submitFormulaLibrarySave"
          >保存到配方库</el-button
        >
      </template>
    </el-dialog>

    <el-dialog v-model="stylePickerVisible" title="从样式选择色号" width="720px" append-to-body>
      <el-form inline @submit.prevent="searchStyles">
        <el-form-item label="样式"
          ><el-input
            v-model="styleKeyword"
            clearable
            placeholder="样式号/名称/色号"
            @keyup.enter="searchStyles"
        /></el-form-item>
        <el-button :loading="styleLoading" @click="searchStyles">查询</el-button>
      </el-form>
      <el-table :data="styleOptions" v-loading="styleLoading" border size="small" height="360">
        <el-table-column prop="styleNo" label="样式号" width="160" />
        <el-table-column prop="name" label="名称" min-width="160" />
        <el-table-column prop="colorNo" label="色号" width="120" />
        <el-table-column label="操作" width="90"
          ><template #default="{ row }"
            ><el-button link :disabled="!row.colorNo" @click="pickStyle(row)"
              >选择</el-button
            ></template
          ></el-table-column
        >
      </el-table>
    </el-dialog>

    <MaterialFormDialog
      v-model="materialFormVisible"
      :preset-data="materialPreset"
      @success="handleMaterialCreated"
    />
  </div>
</template>
<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import BatchHistory from './components/BatchHistory.vue'
import { colorSwatchStyle, formatGrams, isHexColor } from './batchPresentation'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  inkBatchApi,
  type InkBatch,
  type InkBatchSave,
  type InkRawStock,
} from '@/api/engineering/inkBatch'
import { inkFormulaApi, type InkFormulaSave } from '@/api/engineering/inkFormula'
import { inkDemandApi, type DemandLineSelection } from '@/api/engineering/inkDemand'
import type { ProductItem } from '@/types/product'
import type { InventoryMaterial } from '@/types/inventory/material'
import { productApi } from '@/api/product'
import { filmModelApi } from '@/api/product/film'
import {
  InkBatchPurposeEnum,
  InkBatchStatusEnum,
  InkSourceTypeEnum,
} from '@/enums/product/inkBatch'
import { CommonStatusEnum } from '@/enums/common/StatusEnum'
import { Permissions } from '@/enums/permissions'
import ProductSelector from '@/components/Selector/ProductSelector.vue'
import MaterialSelector from '@/components/Selector/MaterialSelector.vue'
import MaterialFormDialog from '@/components/inventory/MaterialFormDialog.vue'
import EnumSelect from '@/components/EnumSelect.vue'
import InkLocationPicker from '@/views/ink/stock/components/InkLocationPicker.vue'
import ColorCodePicker from '@/components/printing/ColorCodePicker.vue'
import DemandLinePicker from '@/components/printing/DemandLinePicker.vue'
import { colorSampleApi } from '@/api/engineering/colorSample'
import { newRequestId } from '@/utils/requestId'
import { useUserStore } from '@/store/modules/user'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
const user = useUserStore(),
  canEdit = computed(() => user.hasPermission('ink:edit'))
function todayText() {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
}
/** 调墨员固定为当前登录人，弹窗里不可改（任务 dev-20261209-038）。 */
function currentOperator() {
  return user.nickName || user.userName || ''
}
/** 列表/提示展示位置编码 + 小格号；整格（空序号）只显示库位编码。 */
function batchLocationLabel(row: Pick<InkBatch, 'tankNo' | 'slotNo'>) {
  return row.slotNo != null ? `${row.tankNo}-${row.slotNo}` : row.tankNo
}
/** 原料行草稿：新建默认空行，重量未填时保持 undefined，保存前统一校验。 */
type InkMaterialDraft = { materialId?: number; name: string; weight?: number; percentage?: number }
/** 编辑表单保留服务端百分比显示；API提交时仅提取原料写入字段。 */
type InkBatchForm = Omit<InkBatchSave, 'materials'> & { materials: InkMaterialDraft[] }
const empty = (): InkBatchForm => ({
  tankNo: '',
  locationId: undefined,
  slotNo: undefined,
  colorNo: '',
  colorSample: '',
  colorSampleNote: '',
  machineType: '',
  productId: null,
  sourceType: undefined,
  sourceId: undefined,
  sourceNo: '',
  sourceProcess: '',
  solvent: '',
  worker: currentOperator(),
  mixedDate: todayText(),
  remainingGrams: 0,
  status: InkBatchStatusEnum.AVAILABLE.value,
  purpose: InkBatchPurposeEnum.STOCK.value,
  plannedGrams: undefined,
  materials: [{ name: '', weight: undefined }],
})
const form = ref(empty()),
  rows = ref<InkBatch[]>([]),
  history = ref<NonNullable<InkBatch['history']>>([])
const productOptions = ref<ProductItem[]>([]),
  productLoading = ref(false)
const route = useRoute()
const router = useRouter()
const keyword = ref(String(route.query.colorNo || '')),
  page = ref(1),
  total = ref(0),
  loading = ref(false),
  error = ref('')
const productFilter = ref<number | undefined>(queryProductId())
const productFilterName = ref(queryProductName())
const productFilterOptions = ref<ProductItem[]>([])
function queryProductId() {
  const value = Number(route.query.productId)
  return Number.isFinite(value) && value > 0 ? value : undefined
}
function queryProductName() {
  const value = route.query.productName
  return String(Array.isArray(value) ? value[0] || '' : value || '')
}
const productFilterLabel = computed(() =>
  productFilterName.value ? `「${productFilterName.value}」` : ` ID ${productFilter.value}`
)
const visible = ref(false),
  editingId = ref<number>(),
  readOnly = ref(false),
  saving = ref(false),
  voiding = ref(false),
  cancelling = ref(false),
  detailLoading = ref(false),
  formError = ref(''),
  currentBatchNo = ref('')
/** 当前弹窗批次的状态：详情/编辑时用于决定显示撤销/报废入口，新建为空。 */
const currentStatus = ref('')
/** 011：撤销只对未领用的可用记录开放；报废与原「作废」一致，但已撤销/已报废互斥且不可再操作。 */
function canCancelStatus(status: string) {
  return status === InkBatchStatusEnum.AVAILABLE.value
}
function canVoidStatus(status: string) {
  return status !== InkBatchStatusEnum.VOID.value && status !== InkBatchStatusEnum.CANCELLED.value
}
function canCancelBatch(row: Pick<InkBatch, 'status'>) {
  return canCancelStatus(row.status)
}
function canVoidBatch(row: Pick<InkBatch, 'status'>) {
  return canVoidStatus(row.status)
}
function canEditBatch(row: Pick<InkBatch, 'status'>) {
  return canVoidStatus(row.status)
}
/** 详情/编辑弹窗展示当前状态与最近一次状态变更原因（撤销/报废）。 */
const currentStatusAlert = computed<{ type: 'error' | 'warning' | 'info'; title: string } | null>(
  () => {
    const status = currentStatus.value
    if (!status || status === InkBatchStatusEnum.AVAILABLE.value) return null
    const reason = history.value.length ? history.value[history.value.length - 1]?.reason : ''
    const type =
      status === InkBatchStatusEnum.VOID.value
        ? 'error'
        : status === InkBatchStatusEnum.CANCELLED.value
          ? 'warning'
          : 'info'
    return {
      type,
      title: `调配单状态：${InkBatchStatusEnum.getLabel(status)}${reason ? `（原因：${reason}）` : ''}`,
    }
  }
)
const moreOpen = ref(false)
/** 008：原料行在 WH-RAW 的可用量（按物料 ID 缓存；一次批量请求所有原料行，不逐行请求）。 */
const rawStock = ref<Record<number, InkRawStock>>({})
const stockError = ref('')
let rawStockGeneration = 0
function rawStockOf(row: InkMaterialDraft): InkRawStock | undefined {
  const id = Number(row.materialId)
  return Number.isInteger(id) && id > 0 ? rawStock.value[id] : undefined
}
function materialShort(row: InkMaterialDraft) {
  const stock = rawStockOf(row)
  if (!stock) return false
  if (!stock.supported) return true
  return Number(row.weight) > 0 && Number(stock.available) < Number(row.weight)
}
function materialRowClass({ row }: { row: InkMaterialDraft }) {
  return materialShort(row) ? 'material-shortage-row' : ''
}
function materialStockText(row: InkMaterialDraft) {
  const stock = rawStockOf(row)
  if (!stock) return ''
  if (!stock.supported) return stock.message || `单位${stock.unit || '空'}不支持，仅支持克（G）`
  const available = Number(stock.available) || 0
  const weight = Number(row.weight) || 0
  return weight > available
    ? `可用 ${available.toFixed(3)} g（缺 ${(weight - available).toFixed(3)} g）`
    : `可用 ${available.toFixed(3)} g`
}
function shortageMessage(row: InkMaterialDraft) {
  const stock = rawStockOf(row)
  if (!stock) return ''
  if (!stock.supported)
    return stock.message || `原料「${row.name}」单位${stock.unit || '空'}不支持按克（G）扣减`
  const available = Number(stock.available) || 0
  const weight = Number(row.weight) || 0
  return `原料库存不足：${row.name || row.materialId} 缺 ${(weight - available).toFixed(3)} g（WH-RAW 可用 ${available.toFixed(3)} g）`
}
const materialIdsKey = computed(() =>
  Array.from(
    new Set(
      form.value.materials
        .map((row) => Number(row.materialId))
        .filter((id) => Number.isInteger(id) && id > 0)
    )
  )
    .sort((a, b) => a - b)
    .join(',')
)
async function refreshRawStock() {
  const current = ++rawStockGeneration
  const ids = Array.from(
    new Set(
      form.value.materials
        .map((row) => Number(row.materialId))
        .filter((id) => Number.isInteger(id) && id > 0)
    )
  )
  if (!ids.length) {
    rawStock.value = {}
    return
  }
  try {
    const response = await inkBatchApi.rawStock(ids)
    if (current !== rawStockGeneration || !visible.value) return
    const next: Record<number, InkRawStock> = {}
    for (const item of response.data || []) next[Number(item.materialId)] = item
    rawStock.value = next
  } catch {
    // 查询失败不阻断保存：保存接口仍会按 WH-RAW 库存严格校验。
  }
}
watch(materialIdsKey, () => {
  stockError.value = ''
  void refreshRawStock()
})
/** 原料建档：材质固定 INK；权限与后端 POST /inventory/material/master 实际校验的 OR 列表一致。 */
const materialCreatePermissions = [
  Permissions.INVENTORY_MATERIAL_ADD,
  'engineering:bom:add',
  'engineering:bom:edit',
]
const materialFormVisible = ref(false)
const materialPreset = ref<{ materialName: string; materialMeta: string }>({
  materialName: '',
  materialMeta: 'INK',
})
const materialSelectorRevision = ref(0)
let creatingMaterialRow: InkMaterialDraft | undefined
/** 历史记录已有色样说明时自动展开「更多」，只读详情也能看到说明。 */
watch(
  () => form.value.colorSampleNote,
  (value) => {
    if (value) moreOpen.value = true
  }
)
const demandPickerVisible = ref(false)
const mixColorNo = ref('')
/** 009：从「油墨需求-合并调墨」带入的分配计划；创建成功后生成需求行 PLANNED 分配。 */
const mixContext = ref<{ requestId: string; lineIds: number[] }>()
const mixSuggestedGrams = ref(0)
const mixDemandCount = ref(0)
/** 选需求回填：色号 + 参与行 + 建议克数；保存沿用 mixCreate，不另造提交逻辑。 */
function onDemandPicked(selection: DemandLineSelection) {
  if (!selection.lineIds.length) return
  form.value.colorNo = selection.colorNo
  mixColorNo.value = String(selection.colorNo || '')
    .trim()
    .toUpperCase()
  mixContext.value = { requestId: newRequestId(), lineIds: [...selection.lineIds] }
  mixSuggestedGrams.value = Number(selection.suggestedGrams) || 0
  mixDemandCount.value = selection.lineIds.length
  form.value.plannedGrams = mixSuggestedGrams.value > 0 ? mixSuggestedGrams.value : undefined
  formError.value = ''
  void checkColor(selection.colorNo)
  void applyColorNo(selection.colorNo)
}
function clearDemandPicker() {
  demandPickerVisible.value = false
  mixContext.value = undefined
  mixSuggestedGrams.value = 0
  mixDemandCount.value = 0
  mixColorNo.value = ''
  form.value.plannedGrams = undefined
}
/** 手动改色号后所选需求失效：清掉计划，避免把调配单记到另一色号的需求行上。 */
watch(
  () => form.value.colorNo,
  (value) => {
    if (!mixContext.value) return
    if (
      String(value || '')
        .trim()
        .toUpperCase() === mixColorNo.value
    )
      return
    clearDemandPicker()
    ElMessage.warning('色号已变更，已清除所选需求；保存将按普通新建处理')
  }
)
/** 原料合计=入库量：服务端按配方总重重算，前端只做展示与对比。 */
const materialTotal = computed(() =>
  form.value.materials.reduce((sum, row) => sum + (Number(row.weight) || 0), 0)
)
/** 对比基准：合并调墨按建议值；普通新建按计划调墨量（留空则只显示合计）。 */
const comparisonTarget = computed<number | null>(() => {
  if (mixContext.value) return mixSuggestedGrams.value > 0 ? mixSuggestedGrams.value : null
  const planned = form.value.plannedGrams
  return planned === undefined || planned === null || Number.isNaN(Number(planned))
    ? null
    : Number(planned)
})
const totalHint = computed<{ type: 'warning' | 'info' | 'success'; text: string } | null>(() => {
  const target = comparisonTarget.value
  if (target === null) return null
  const diff = Number((materialTotal.value - target).toFixed(3))
  if (diff < 0) return { type: 'warning', text: `差额 ${(-diff).toFixed(3)} g 留待补调` }
  if (diff > 0) return { type: 'info', text: `多余 ${diff.toFixed(3)} g 计入库存` }
  return {
    type: 'success',
    text: mixContext.value ? '原料合计与建议量一致' : '原料合计与计划量一致',
  }
})
/** 保存按钮旁摘要：合并调墨给出分配/留库存拆分，普通新建只给入库量。 */
const saveSummary = computed(() => {
  const total = materialTotal.value
  if (!mixContext.value) return `入库 ${total.toFixed(3)} g`
  const allocated = Math.min(total, mixSuggestedGrams.value)
  const stock = Math.max(0, total - allocated)
  return `入库 ${total.toFixed(3)} g，其中 ${allocated.toFixed(3)} g 分配 ${mixDemandCount.value} 条需求，${stock.toFixed(3)} g 留库存`
})
const sampleHex = computed(() => (isHexColor(form.value.colorSample) ? form.value.colorSample : ''))
const sampleSwatchStyle = computed(() =>
  sampleHex.value
    ? { backgroundColor: sampleHex.value, border: '1px solid var(--el-border-color)' }
    : { backgroundColor: 'transparent', border: '1px dashed var(--el-border-color)' }
)
/** 表尾合计：第 1 列标签、第 2 列克数，其余列留空。 */
function materialSummary({ columns }: { columns: { property?: string }[] }): string[] {
  return columns.map((_, index) =>
    index === 0 ? '合计' : index === 1 ? `${materialTotal.value.toFixed(3)} g` : ''
  )
}
function onProductChange(_value: unknown, product: ProductItem | null) {
  productGeneration++
  productLoading.value = false
  productOptions.value = product ? [product] : []
  form.value.machineType = product?.machineModel || ''
}
async function loadLinkedProduct(productId: number) {
  const target = form.value,
    current = ++productGeneration
  productLoading.value = true
  try {
    const response = await productApi.info(productId)
    if (current !== productGeneration || !visible.value || form.value !== target) return
    const product = response.data as ProductItem | null
    if (!product || product.productId !== productId) throw new Error('产品不存在')
    target.productId = product.productId
    target.machineType = product.machineModel || ''
    productOptions.value = [product]
  } catch {
    if (current === productGeneration && visible.value && form.value === target) {
      target.productId = null
      target.machineType = ''
      productOptions.value = []
      ElMessage.warning('产品信息加载失败，请重新选择产品')
    }
  } finally {
    if (current === productGeneration) productLoading.value = false
  }
}
const colorHint = ref<{ type: 'success' | 'warning'; text: string } | null>(null)
const stylePickerVisible = ref(false),
  styleKeyword = ref(''),
  styleLoading = ref(false),
  styleOptions = ref<any[]>([])
let generation = 0,
  detailGeneration = 0,
  colorGeneration = 0,
  productGeneration = 0
async function load(value = 1) {
  const current = ++generation
  page.value = value
  loading.value = true
  error.value = ''
  try {
    const response = await inkBatchApi.list({
      keyword: keyword.value,
      productId: productFilter.value,
      pageNum: value,
      pageSize: 20,
    })
    if (current === generation) {
      if (!response.data) throw new Error('查询未返回调配清单')
      rows.value = response.data.records
      total.value = response.data.total
    }
  } catch (cause) {
    if (current === generation)
      error.value = cause instanceof Error ? cause.message : '加载失败，请重试'
  } finally {
    if (current === generation) loading.value = false
  }
}
let productFilterGeneration = 0
/** 名称只用于选择器回显；列表筛选本身按 productId（与机种等价）。 */
async function loadProductFilterOption(productId: number) {
  if (productFilterOptions.value.some((item) => item.productId === productId)) return
  const current = ++productFilterGeneration
  try {
    const response = await productApi.info(productId)
    if (current !== productFilterGeneration || productFilter.value !== productId) return
    const product = response.data as ProductItem | null
    if (product?.productId === productId) productFilterOptions.value = [product]
  } catch {
    /* 名称回显失败不影响按 productId 筛选 */
  }
}
function applyProductFilter(productId: number | undefined, name = '') {
  productFilter.value = productId
  productFilterName.value = productId ? name : ''
  if (productId) void loadProductFilterOption(productId)
}
function syncProductFilterQuery(clearColor = false) {
  const query: LocationQueryRaw = { ...route.query }
  if (clearColor) delete query.colorNo
  if (productFilter.value) {
    query.productId = productFilter.value
    if (productFilterName.value) query.productName = productFilterName.value
    else delete query.productName
  } else {
    delete query.productId
    delete query.productName
  }
  void router.replace({ query })
}
function onProductFilterChange(_value: unknown, product: ProductItem | null) {
  const id = Number(product?.productId)
  applyProductFilter(Number.isInteger(id) && id > 0 ? id : undefined, product?.productName || '')
  syncProductFilterQuery()
  void load(1)
}
function resetFilters() {
  keyword.value = ''
  applyProductFilter(undefined)
  syncProductFilterQuery(true)
  void load(1)
}
function clearProductFilter() {
  applyProductFilter(undefined)
  syncProductFilterQuery()
  void load(1)
}
watch(
  () => route.query.productId,
  (value) => {
    const id = Number(value)
    const next = Number.isFinite(id) && id > 0 ? id : undefined
    if (next === productFilter.value) return
    applyProductFilter(next, next ? queryProductName() : '')
    void load(1)
  }
)
async function open(row?: InkBatch, view = false, copying = false) {
  const current = ++detailGeneration
  form.value = empty()
  history.value = []
  formError.value = ''
  detailLoading.value = false
  colorHint.value = null
  currentBatchNo.value = ''
  currentStatus.value = ''
  moreOpen.value = false
  stockError.value = ''
  rawStock.value = {}
  materialFormVisible.value = false
  creatingMaterialRow = undefined
  formulaLibGeneration++
  formulaLibVisible.value = false
  formulaLibSaving.value = false
  formulaLibError.value = ''
  formulaLibEnabledCount.value = 0
  productGeneration++
  productLoading.value = false
  productOptions.value = []
  demandPickerVisible.value = false
  mixColorNo.value = ''
  mixContext.value = undefined
  mixSuggestedGrams.value = 0
  mixDemandCount.value = 0
  editingId.value = copying ? undefined : row?.batchId
  readOnly.value = view
  visible.value = true
  if (!row) return
  currentStatus.value = row.status
  detailLoading.value = true
  try {
    const response = await inkBatchApi.detail(row.batchId)
    if (current !== detailGeneration || !visible.value) return
    if (!response.data) throw new Error('调配记录不存在')
    const { batchId, revision, history: audit, ...content } = response.data
    currentBatchNo.value = response.data.batchNo || ''
    currentStatus.value = response.data.status || row.status
    delete content.location
    delete content.batchNo
    form.value = { ...content, expectedRevision: revision, reason: '' }
    history.value = audit || []
    if (copying) {
      form.value.tankNo = ''
      form.value.locationId = undefined
      form.value.slotNo = undefined
      currentBatchNo.value = ''
      form.value.mixedDate = todayText()
      form.value.worker = currentOperator()
      form.value.expectedRevision = undefined
      form.value.status = InkBatchStatusEnum.AVAILABLE.value
      form.value.remainingGrams = 0
      currentStatus.value = ''
      history.value = []
    }
    moreOpen.value = !!form.value.colorSampleNote
    void checkColor(form.value.colorNo)
  } catch (cause) {
    if (current === detailGeneration)
      formError.value = cause instanceof Error ? cause.message : '读取失败，请关闭后重试'
  } finally {
    if (current === detailGeneration) detailLoading.value = false
  }
}
function copy(row: InkBatch) {
  void open(row, false, true)
}
/** 原料只允许关联档案物料：选中回填 materialId 与名称，清空则同时清掉两者。 */
function selectMaterial(row: InkMaterialDraft, material: InventoryMaterial) {
  row.materialId = material.materialId
  row.name = material.materialName
}
function clearMaterial(row: InkMaterialDraft) {
  row.materialId = undefined
  row.name = ''
}
/** 原料「新建物料」：以搜索关键词预填名称，材质固定 INK。 */
function openMaterialCreate(row: InkMaterialDraft, keyword: string) {
  creatingMaterialRow = row
  materialPreset.value = { materialName: String(keyword || '').trim(), materialMeta: 'INK' }
  materialFormVisible.value = true
}
/** 建档成功：回填当前行 materialId 与名称，并让选择器按受控 props 刷新选中与回显。 */
function handleMaterialCreated(material: InventoryMaterial) {
  const row = creatingMaterialRow
  creatingMaterialRow = undefined
  if (!row || !material.materialId || !form.value.materials.includes(row)) return
  row.materialId = material.materialId
  row.name = material.materialName || row.name
  materialSelectorRevision.value++
  formError.value = ''
}
/** dev-20261216-018：标准配方/上一罐带出。只替换原料行草稿，保存仍走 008 自动扣料与缺料校验。 */
const formulaLoading = ref(false)
function hasFilledMaterials() {
  return form.value.materials.some(
    (row) => Number(row.materialId) > 0 || !!String(row.name || '').trim() || Number(row.weight) > 0
  )
}
async function confirmReplaceMaterials(source: string) {
  if (!hasFilledMaterials()) return true
  try {
    await ElMessageBox.confirm(
      `带出「${source}」会覆盖当前已填写的原料行，是否继续？`,
      '覆盖原料行',
      {
        confirmButtonText: '确认覆盖',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
    return true
  } catch {
    return false
  }
}
function scaledMaterialRows(
  rows: Array<{ materialId?: number | null; name?: string; weight?: number }>,
  planned: number | null | undefined
) {
  const total = rows.reduce((sum, row) => sum + (Number(row.weight) || 0), 0)
  if (!(total > 0)) return null
  const plannedValue = planned === undefined || planned === null ? undefined : Number(planned)
  const factor =
    plannedValue !== undefined && Number.isFinite(plannedValue) && plannedValue > 0
      ? plannedValue / total
      : 1
  const scaled = rows.map((row) => ({
    materialId: row.materialId ?? undefined,
    name: String(row.name || ''),
    weight: Number(((Number(row.weight) || 0) * factor).toFixed(3)),
  }))
  if (scaled.some((row) => !(row.weight > 0))) return null
  return scaled
}
async function applyStandardFormula() {
  const colorNo = form.value.colorNo.trim()
  if (!colorNo || readOnly.value || editingId.value || formulaLoading.value) return
  formulaLoading.value = true
  try {
    const response = await inkFormulaApi.enabled(colorNo)
    const result = response.data
    const formula = result?.formula
    if (!formula) {
      ElMessage.warning(result?.message || '该色号暂无启用标准配方，可手工填写原料')
      return
    }
    const rows = scaledMaterialRows(
      (formula.lines || []).map((line) => ({
        materialId: line.materialId,
        name: line.materialName,
        weight: Number(line.grams) || 0,
      })),
      form.value.plannedGrams
    )
    if (!rows) {
      ElMessage.warning('计划调墨量无法换算原料行，请调整计划量后重试')
      return
    }
    if (!(await confirmReplaceMaterials('标准配方'))) return
    form.value.materials = rows
    if (result?.message) ElMessage.info(result.message)
    ElMessage.success(
      `已按标准配方「${formula.name || formula.colorNo}」带出 ${rows.length} 行原料`
    )
  } catch {
    // 全局响应拦截器已提示；不阻断手工填写原料。
  } finally {
    formulaLoading.value = false
  }
}
async function copyPreviousBatch() {
  const colorNo = form.value.colorNo.trim()
  if (!colorNo || readOnly.value || editingId.value || formulaLoading.value) return
  formulaLoading.value = true
  try {
    const response = await inkFormulaApi.lastBatch(colorNo)
    const previous = response.data
    if (!previous) {
      ElMessage.warning('该色号暂无上一罐配方记录，可手工填写原料')
      return
    }
    const rows = scaledMaterialRows(
      (previous.materials || []).map((material) => ({
        materialId: material.materialId,
        name: material.name,
        weight: Number(material.weight) || 0,
      })),
      form.value.plannedGrams
    )
    if (!rows) {
      ElMessage.warning('计划调墨量无法换算上一罐配方，请调整计划量后重试')
      return
    }
    if (!(await confirmReplaceMaterials('上一罐配方'))) return
    form.value.materials = rows
    ElMessage.success(
      `已复制上一罐配方${previous.batchNo ? ` ${previous.batchNo}` : ''}，共 ${rows.length} 行原料`
    )
  } catch {
    // 全局响应拦截器已提示；不阻断手工填写原料。
  } finally {
    formulaLoading.value = false
  }
}
/** dev-20261216-029：保存到配方库只写 018 配方主档/原料行，不触发调配扣料，也不改当前表单。 */
const formulaStatusEnum = {
  ...CommonStatusEnum,
  items: [CommonStatusEnum.NORMAL, CommonStatusEnum.DISABLED],
}
const formulaLibVisible = ref(false)
const formulaLibSaving = ref(false)
const formulaLibError = ref('')
const formulaLibEnabledCount = ref(0)
let formulaLibGeneration = 0
type FormulaLibLine = { materialId: number; name: string; grams: number }
const formulaLibForm = ref({
  colorNo: '',
  name: '',
  status: CommonStatusEnum.NORMAL.value as number,
  remark: '',
})
const formulaLibLines = ref<FormulaLibLine[]>([])
/** 本地校验与后端 018 校验同口径：色号必填、每行物料与克数有效、同配方原料不重复。 */
function formulaLibraryValidationMessage(): string {
  if (!form.value.colorNo.trim()) return '请先填写色号，再保存到配方库'
  const rows = form.value.materials
  if (!rows.length) return '请至少添加一条原料，再保存到配方库'
  const missing = rows
    .map((row, index) => ({ id: Number(row.materialId), index }))
    .filter((item) => !Number.isInteger(item.id) || item.id <= 0)
  if (missing.length)
    return `保存到配方库失败：第 ${missing.map((item) => item.index + 1).join('、')} 行原料未选择物料，请从物料选择器选择油墨物料`
  const invalidWeights = rows
    .map((row, index) => ({ weight: Number(row.weight), index }))
    .filter((item) => !(item.weight > 0))
  if (invalidWeights.length)
    return `保存到配方库失败：第 ${invalidWeights.map((item) => item.index + 1).join('、')} 行原料克数须大于 0`
  const seen = new Map<number, number>()
  for (const [index, row] of rows.entries()) {
    const id = Number(row.materialId)
    const first = seen.get(id)
    if (first !== undefined)
      return `保存到配方库失败：同一配方原料不能重复（第 ${first + 1} 行与第 ${index + 1} 行）`
    seen.set(id, index)
  }
  return ''
}
function openFormulaLibrarySave() {
  if (readOnly.value || !canEdit.value || formulaLibSaving.value) return
  const message = formulaLibraryValidationMessage()
  if (message) {
    ElMessage.warning(message)
    return
  }
  const colorNo = form.value.colorNo.trim()
  const current = ++formulaLibGeneration
  formulaLibForm.value = {
    colorNo,
    name: `${colorNo} 标准配方`,
    status: CommonStatusEnum.NORMAL.value,
    remark: '',
  }
  formulaLibLines.value = form.value.materials.map((row) => ({
    materialId: Number(row.materialId),
    name: String(row.name || '').trim(),
    grams: Number(row.weight),
  }))
  formulaLibError.value = ''
  formulaLibEnabledCount.value = 0
  formulaLibVisible.value = true
  void loadFormulaLibraryEnabled(colorNo, current)
}
async function loadFormulaLibraryEnabled(colorNo: string, current: number) {
  try {
    const response = await inkFormulaApi.enabled(colorNo)
    if (
      current !== formulaLibGeneration ||
      !formulaLibVisible.value ||
      formulaLibForm.value.colorNo !== colorNo
    )
      return
    formulaLibEnabledCount.value = Number(response.data?.enabledCount) || 0
  } catch {
    // 查询已有启用配方失败不阻止保存；后端仍会校验。
  }
}
async function submitFormulaLibrarySave() {
  if (readOnly.value || !canEdit.value || formulaLibSaving.value) return
  const value = formulaLibForm.value
  const name = value.name.trim()
  if (!name) {
    ElMessage.warning('请填写配方名称')
    return
  }
  if (name.length > 200) {
    ElMessage.warning('配方名称不能超过200字')
    return
  }
  if (!formulaLibLines.value.length) {
    ElMessage.warning('请至少添加一条原料')
    return
  }
  const payload: InkFormulaSave = {
    colorNo: value.colorNo.trim(),
    name,
    status: value.status,
    remark: value.remark.trim(),
    lines: formulaLibLines.value.map((line) => ({
      materialId: Number(line.materialId),
      grams: Number(line.grams),
    })),
  }
  formulaLibSaving.value = true
  formulaLibError.value = ''
  try {
    await inkFormulaApi.create(payload)
    ElMessage.success('已保存到配方库，可在「油墨管理 → 配方库」查看')
    formulaLibVisible.value = false
  } catch (cause) {
    // 全局响应拦截器已提示一次；弹窗内保留后端错误信息，修正后可直接重试。
    formulaLibError.value =
      cause instanceof Error && cause.message ? cause.message : '保存到配方库失败，请重试'
  } finally {
    formulaLibSaving.value = false
  }
}
function openStylePicker() {
  stylePickerVisible.value = true
  styleKeyword.value = form.value.colorNo || ''
  void searchStyles()
}
async function searchStyles() {
  styleLoading.value = true
  try {
    const response: any = await filmModelApi.styles({
      keyword: styleKeyword.value,
      pageNum: 1,
      pageSize: 50,
    })
    styleOptions.value = response?.data?.records || []
  } catch {
    styleOptions.value = []
  } finally {
    styleLoading.value = false
  }
}
function pickStyle(row: any) {
  form.value.colorNo = row.colorNo
  stylePickerVisible.value = false
  void checkColor(row.colorNo)
  void applyColorNo(row.colorNo)
  const productId = Number(row.productId)
  if (Number.isInteger(productId) && productId > 0) void loadLinkedProduct(productId)
  ElMessage.success(`已带入色号 ${row.colorNo}`)
}

/** 取色入口共用：仅补合法色值，替换文字时保留到说明，不覆盖人工色值。 */

function onColorPick(sample: { code?: string; hex?: string | null }) {
  void applyColorNo(sample.code ?? form.value.colorNo, sample.hex)
}

async function applyColorNo(colorNo?: string, pickedHex?: string | null) {
  const current = ++colorGeneration,
    target = form.value,
    detail = detailGeneration
  const value = (colorNo || '').trim(),
    original = target.colorSample
  if (!value || !visible.value || readOnly.value || isHexColor(original)) return
  const apply = (hex: unknown) => {
    if (
      !isHexColor(hex) ||
      current !== colorGeneration ||
      detail !== detailGeneration ||
      form.value !== target ||
      !visible.value ||
      readOnly.value ||
      target.colorNo.trim() !== value ||
      target.colorSample !== original
    )
      return
    if (original)
      target.colorSampleNote = target.colorSampleNote
        ? `${target.colorSampleNote}\n${original}`
        : original
    target.colorSample = hex
    moreOpen.value = !!target.colorSampleNote
  }
  if (isHexColor(pickedHex)) {
    apply(pickedHex)
    return
  }
  try {
    const response = await colorSampleApi.list({ keyword: value, limit: 20 })
    apply((response.data || []).find((item) => item.code === value)?.hex)
  } catch {
    /* 色卡不可用时保持原值，不影响保存。 */
  }
}
async function checkColor(colorNo?: string) {
  const value = (colorNo || '').trim()
  if (!value) {
    colorHint.value = null
    return
  }
  try {
    const response = await inkBatchApi.list({ keyword: value, pageNum: 1, pageSize: 50 })
    const available = (response.data?.records || []).filter(
      (item: InkBatch) =>
        item.colorNo === value &&
        item.status === InkBatchStatusEnum.AVAILABLE.value &&
        Number(item.remainingGrams) > 0
    )
    colorHint.value = available.length
      ? {
          type: 'success',
          text: `该色号已有 ${available.length} 个可用油墨位置：${available.map((item: InkBatch) => batchLocationLabel(item)).join('、')}`,
        }
      : { type: 'warning', text: '该色号暂无可用油墨，不影响本单保存与生产规范展示' }
  } catch {
    colorHint.value = null
  }
}
/** 表单 → 保存命令：只提交协议内字段，原料重量统一转数字。 */
function formSaveCommand(overrides: { status?: string; reason?: string } = {}): InkBatchSave {
  const value = form.value
  return {
    tankNo: value.tankNo.trim(),
    locationId:
      value.locationId == null || value.locationId === '' ? undefined : Number(value.locationId),
    slotNo: value.slotNo ?? undefined,
    colorNo: value.colorNo.trim(),
    colorSample: value.colorSample,
    colorSampleNote: value.colorSampleNote,
    machineType: value.machineType,
    productId: value.productId ?? null,
    sourceType: value.sourceType,
    sourceId: value.sourceId,
    sourceNo: value.sourceNo,
    sourceProcess: value.sourceProcess,
    solvent: value.solvent,
    worker: value.worker,
    mixedDate: value.mixedDate,
    remainingGrams: Number(value.remainingGrams || 0),
    status: overrides.status ?? value.status,
    // 合并调墨不显示用途，也不替用户填一个不准确的用途（整键省略，避免写入空用途）。
    ...(mixContext.value ? {} : { purpose: value.purpose ?? undefined }),
    plannedGrams: value.plannedGrams ?? undefined,
    expectedRevision: value.expectedRevision,
    reason: overrides.reason ?? value.reason,
    materials: value.materials.map((row) => ({
      materialId: row.materialId,
      name: String(row.name || '').trim(),
      weight: Number(row.weight),
    })),
  }
}
/** 详情 → 报废命令：update 要求完整 Save + expectedRevision，先取详情再提交。 */
function voidSaveCommand(batch: InkBatch, reason: string): InkBatchSave {
  return {
    tankNo: batch.tankNo,
    locationId: batch.locationId ?? undefined,
    slotNo: batch.slotNo ?? undefined,
    colorNo: batch.colorNo,
    colorSample: batch.colorSample,
    colorSampleNote: batch.colorSampleNote ?? '',
    machineType: batch.machineType,
    productId: batch.productId ?? null,
    sourceType: batch.sourceType ?? undefined,
    sourceId: batch.sourceId ?? undefined,
    sourceNo: batch.sourceNo ?? undefined,
    sourceProcess: batch.sourceProcess ?? undefined,
    solvent: batch.solvent,
    worker: batch.worker,
    mixedDate: batch.mixedDate,
    remainingGrams: Number(batch.remainingGrams || 0),
    status: InkBatchStatusEnum.VOID.value,
    purpose: batch.purpose ?? undefined,
    plannedGrams: batch.plannedGrams ?? undefined,
    expectedRevision: batch.revision,
    reason,
    materials: (batch.materials || []).map(({ materialId, name, weight }) => ({
      materialId,
      name,
      weight: Number(weight),
    })),
  }
}
/** 报废：填原因后按详情 revision 提交 status=VOID，后端仍走 InkLedgerService.writeOff（WRITE_OFF 流水），原料不退。 */
async function voidBatch(target?: InkBatch) {
  const batchId = target?.batchId ?? editingId.value
  const status = target?.status ?? currentStatus.value
  if (!batchId || !canEdit.value || !status || !canVoidStatus(status)) return
  let reason = ''
  try {
    const result = await ElMessageBox.prompt(
      '报废后剩余量清零并写 WRITE_OFF 流水，原料不退，原始配方保留，操作不可撤销。',
      '报废调配记录',
      {
        confirmButtonText: '确认报废',
        cancelButtonText: '取消',
        inputPlaceholder: '请填写报废原因（必填，最多 300 字）',
        inputValidator: (value: string) => {
          const text = String(value ?? '').trim()
          if (!text) return '请填写报废原因'
          return text.length <= 300 || '报废原因不能超过 300 字'
        },
      }
    )
    reason = String(result.value ?? '').trim()
  } catch {
    return
  }
  voiding.value = true
  try {
    const response = await inkBatchApi.detail(batchId)
    if (!response.data) throw new Error('调配记录不存在')
    await inkBatchApi.update(batchId, voidSaveCommand(response.data, reason))
    ElMessage.success('调配记录已报废，剩余量已清零')
    visible.value = false
    await load(page.value)
  } catch {
    // 全局响应拦截器已提示一次；失败时保留弹窗，便于刷新后重试。
  } finally {
    voiding.value = false
  }
}
/** 撤销调配：只在未领用且原料出库可红冲时可用；后端同事务红冲油墨入库与原料出库，原单保留。 */
async function cancelBatch(target?: InkBatch) {
  const batchId = target?.batchId ?? editingId.value
  const status = target?.status ?? currentStatus.value
  if (!batchId || !canEdit.value) return
  if (status === InkBatchStatusEnum.CANCELLED.value) {
    ElMessage.info('该调配记录已撤销')
    return
  }
  if (!status || !canCancelStatus(status)) {
    ElMessage.warning('只有未领用的可用调配单才能撤销调配')
    return
  }
  let reason = ''
  try {
    const result = await ElMessageBox.prompt(
      '撤销后原料库存退回原批次/库位（红冲原料出库单），油墨入库写 REVERSE 红冲流水，原单据保留；已领用或已报废的调配单不能撤销。',
      '撤销调配',
      {
        confirmButtonText: '确认撤销',
        cancelButtonText: '取消',
        inputPlaceholder: '请填写撤销原因（必填，最多 300 字）',
        inputValidator: (value: string) => {
          const text = String(value ?? '').trim()
          if (!text) return '请填写撤销原因'
          return text.length <= 300 || '撤销原因不能超过 300 字'
        },
      }
    )
    reason = String(result.value ?? '').trim()
  } catch {
    return
  }
  cancelling.value = true
  try {
    await inkBatchApi.cancel(batchId, reason)
    ElMessage.success('调配记录已撤销，原料与油墨结存已红冲')
    visible.value = false
    await load(page.value)
  } catch {
    // 全局响应拦截器已提示一次；失败时保留弹窗，便于刷新后重试。
  } finally {
    cancelling.value = false
  }
}
async function save() {
  if (readOnly.value || saving.value || detailLoading.value) return
  const value = form.value
  if (!value.locationId || !value.colorNo.trim() || !value.worker.trim() || !value.mixedDate) {
    ElMessage.warning('请选择油墨位置并填写色号、调墨员和日期')
    return
  }
  if (!value.materials.length) {
    ElMessage.warning('请至少添加一条原料')
    return
  }
  if (value.materials.some((row) => !String(row.name || '').trim() || !(Number(row.weight) > 0))) {
    ElMessage.warning('原料明细不能为空：请填写每条原料的名称和重量（g）')
    return
  }
  if (value.materials.some((row) => !(Number(row.materialId) > 0))) {
    ElMessage.warning(
      '原料明细必须选择物料：请从物料选择器选择油墨物料，或先新建物料，不能只填写名称'
    )
    return
  }
  stockError.value = ''
  // 008：原料行已加载到 WH-RAW 可用量时先在前端拦缺料/非克单位；未加载时交给保存接口兜底校验。
  const shortageRow = value.materials.find((row) => Number(row.weight) > 0 && materialShort(row))
  if (shortageRow) {
    ElMessage.warning(shortageMessage(shortageRow))
    return
  }
  if (
    value.plannedGrams !== undefined &&
    value.plannedGrams !== null &&
    Number(value.plannedGrams) < 0
  ) {
    ElMessage.warning('计划调墨量不能为负数')
    return
  }
  saving.value = true
  try {
    if (editingId.value) {
      await inkBatchApi.update(editingId.value, formSaveCommand())
      ElMessage.success('调配记录已保存')
    } else if (mixContext.value) {
      // 009：合并调墨与调配单入库同一事务；成功后逐行生成需求分配。
      const mixed = await inkDemandApi.mixCreate(formSaveCommand(), mixContext.value)
      ElMessage.success(
        mixed.data?.replayed
          ? `合并请求已处理，沿用调配单 ${mixed.data?.batchNo || mixed.data?.batchId}`
          : `调配已入库，${mixContext.value.lineIds.length} 条需求行已生成分配计划`
      )
    } else {
      await inkBatchApi.create(formSaveCommand())
      ElMessage.success('调配记录已保存')
    }
    mixContext.value = undefined
    visible.value = false
    await load(page.value)
  } catch (cause) {
    // 全局响应拦截器已提示一次；缺料/单位错误同时留在弹窗内，修正后可直接重试，页面不重复弹错。
    const message = cause instanceof Error ? cause.message : ''
    if (
      message &&
      (message.includes('库存不足') ||
        message.includes('WH-RAW') ||
        message.includes('materialMeta') ||
        message.includes('仅支持按克'))
    ) {
      stockError.value = message
      void refreshRawStock()
    }
  } finally {
    saving.value = false
  }
}
onMounted(() => {
  void load()
  if (productFilter.value) void loadProductFilterOption(productFilter.value)
  applyQueryPrefill()
})

/** 116A：三个发起入口用 query 预填；create=1 时直接打开新建弹窗。 */
function applyQueryPrefill() {
  const q = route.query
  if (!q || q.create !== '1') return
  productGeneration++
  productLoading.value = false
  productOptions.value = []
  form.value = empty()
  form.value.colorNo = String(q.colorNo || '')
  const productId = Number(q.productId)
  if (Number.isInteger(productId) && productId > 0) {
    form.value.productId = productId
    void loadLinkedProduct(productId)
  }
  const sourceType = String(q.sourceType || '')
  if (Object.values(InkSourceTypeEnum.items).some((item) => item.value === sourceType))
    form.value.sourceType = sourceType
  form.value.sourceId = q.sourceId ? Number(q.sourceId) : undefined
  form.value.sourceNo = String(q.sourceNo || '')
  form.value.sourceProcess = String(q.sourceProcess || '')
  // 009：需求页合并调墨入口带入的分配计划；没有该参数时保持普通新建。
  const mixRequestId = String(q.mixRequestId || '')
  const mixLineIds = String(q.demandLineIds || '')
    .split(',')
    .map((value) => Number(value))
    .filter((value) => Number.isInteger(value) && value > 0)
  mixContext.value =
    mixRequestId && mixLineIds.length ? { requestId: mixRequestId, lineIds: mixLineIds } : undefined
  mixDemandCount.value = mixContext.value ? mixLineIds.length : 0
  mixSuggestedGrams.value = Number(q.suggestedGrams) || 0
  form.value.plannedGrams =
    mixContext.value && mixSuggestedGrams.value > 0 ? mixSuggestedGrams.value : undefined
  mixColorNo.value = mixContext.value
    ? String(q.colorNo || '')
        .trim()
        .toUpperCase()
    : ''
  editingId.value = undefined
  readOnly.value = false
  currentStatus.value = ''
  history.value = []
  formError.value = ''
  moreOpen.value = false
  visible.value = true
  void checkColor(form.value.colorNo)
  void applyColorNo(form.value.colorNo)
}
onBeforeUnmount(() => {
  generation++
  detailGeneration++
  colorGeneration++
  productGeneration++
  productFilterGeneration++
})
</script>
<style scoped>
.product-filter-tip {
  margin: 8px 0;
}
.batch-form {
  margin-top: 4px;
}
.section {
  margin-bottom: 12px;
}
.section :deep(.el-card__header) {
  padding: 8px 14px;
  font-weight: 600;
}
.section :deep(.el-card__body) {
  padding: 14px 14px 0;
}
.sample-row {
  display: flex;
  gap: 8px;
  align-items: center;
  width: 100%;
}
.sample-row .el-input {
  flex: 1;
}
.color-swatch {
  width: 32px;
  height: 32px;
  border-radius: 4px;
  flex: none;
}
.color-swatch.empty {
  background-image: linear-gradient(
    45deg,
    var(--el-fill-color-light) 25%,
    transparent 25%,
    transparent 75%,
    var(--el-fill-color-light) 75%
  );
  background-size: 8px 8px;
}
.color-sample-text {
  color: var(--el-text-color-regular);
  font-size: 13px;
  overflow-wrap: anywhere;
}
.more-toggle {
  margin: 0 0 6px;
}
.more-fields {
  padding-left: 0;
}
.add-row {
  margin: 10px 0 14px;
}
.dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.dialog-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
}
.save-summary {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  text-align: left;
}
.el-form {
  margin-top: 16px;
}
pre {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
small {
  color: var(--el-text-color-secondary);
}
.field-tip {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.mix-tip {
  margin-bottom: 8px;
}
.mix-entry {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.mix-entry-text {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.stock-muted {
  color: var(--el-text-color-secondary);
}
.stock-short {
  color: var(--el-color-danger);
  font-weight: 600;
}
.stock-error {
  margin: 8px 0;
}
:deep(.material-shortage-row td) {
  background: var(--el-color-danger-light-9) !important;
}
.status-alert {
  margin-bottom: 10px;
}
.material-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.formula-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-weight: 400;
}
.formula-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.formula-lib-error,
.formula-lib-tip {
  margin-bottom: 10px;
}
.formula-lib-form {
  margin-top: 4px;
}

.ink-batch-page {
  padding: 24px;
}
.page-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 20px;
  margin-bottom: 22px;
}
.page-heading h2 {
  margin: 0 0 6px;
  font-size: 22px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.page-heading p {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.heading-actions,
.filter-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}
.heading-actions .el-button + .el-button,
.filter-actions .el-button + .el-button {
  margin-left: 0;
}
.usage-guide {
  line-height: 1.7;
  color: var(--el-text-color-regular);
}
.usage-guide p {
  margin: 8px 0 0;
}
.ink-batch-page .filter-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px 24px;
  margin: 0 0 18px;
  padding: 20px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
}
.filter-bar :deep(.el-form-item) {
  margin: 0;
}
.filter-bar :deep(.el-input) {
  width: 250px;
}
.filter-bar .product-filter {
  width: 280px;
}
.list-error {
  margin-bottom: 12px;
}
.list-card {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  overflow: hidden;
}
.list-heading {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 18px 20px;
}
.list-heading strong {
  font-size: 15px;
}
.list-heading > span {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.batch-table :deep(th.el-table__cell) {
  background: var(--el-fill-color-light);
  font-weight: 500;
  color: var(--el-text-color-secondary);
}
.batch-table :deep(td.el-table__cell) {
  padding: 16px 0;
}
.batch-table :deep(.cell) {
  padding-left: 12px;
  padding-right: 12px;
  white-space: nowrap;
}
.batch-number {
  font-variant-numeric: tabular-nums;
}
.list-color {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.list-color strong {
  overflow: hidden;
  text-overflow: ellipsis;
  font-weight: 600;
}
.list-swatch {
  width: 26px;
  height: 26px;
  border-radius: 6px;
}
.cell-stack {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
  line-height: 1.5;
}
.cell-stack > * {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.cell-stack small {
  font-size: 12px;
}
.location-code {
  font-variant-numeric: tabular-nums;
}
.balance-value {
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}
.weight-unit {
  margin-left: 5px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.row-more {
  margin-left: 12px;
  vertical-align: middle;
}
:global(.ink-batch-actions .warning-action) {
  color: var(--el-color-warning);
}
:global(.ink-batch-actions .danger-action) {
  color: var(--el-color-danger);
}
.list-footer {
  display: flex;
  justify-content: flex-end;
  padding: 16px 20px;
}
.batch-dialog {
  max-height: calc(88vh - 180px);
  overflow-y: auto;
  padding: 0 6px 0 0;
}
.batch-form {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(320px, 1fr);
  gap: 16px;
  margin-top: 12px;
}
.batch-form .section {
  margin: 0;
  min-width: 0;
  border-radius: 8px;
}
.batch-form .section :deep(.el-card__header) {
  padding: 14px 18px;
  background: var(--el-fill-color-extra-light);
}
.batch-form .section :deep(.el-card__body) {
  padding: 18px 18px 0;
}
.batch-form :deep(.el-form-item__label) {
  line-height: 1.5;
  height: auto;
  margin-bottom: 8px;
}
.batch-form :deep(.el-form-item) {
  margin-bottom: 18px;
}
.section-step {
  display: inline-block;
  color: var(--el-color-primary);
  font-size: 12px;
  margin-right: 8px;
  font-variant-numeric: tabular-nums;
}
.materials-section,
.batch-form > .el-form-item {
  grid-column: 1 / -1;
}
.materials-section {
  border-color: var(--el-color-primary-light-7);
}
.materials-section .field-tip {
  margin-bottom: 12px;
}
.materials-section :deep(.el-table) {
  margin-top: 12px;
}
.supplementary-fields {
  margin: 0 0 18px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.supplementary-fields summary {
  cursor: pointer;
  padding: 4px 0;
}
.supplementary-fields .el-form-item {
  margin-top: 10px;
}
.source-info {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 16px 0 0;
  color: var(--el-text-color-regular);
}
.source-info > strong {
  font-size: 13px;
  margin-right: 4px;
}
.dialog-footer {
  border-top: 1px solid var(--el-border-color-lighter);
  padding-top: 16px;
}
.save-overview {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.save-metrics {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 12px 24px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.save-metrics strong {
  margin-left: 8px;
  color: var(--el-text-color-primary);
  font-size: 15px;
  font-variant-numeric: tabular-nums;
}
.save-metrics .total-weight {
  font-size: 21px;
  color: var(--el-color-primary);
}
@media (max-width: 1100px) {
  .batch-form {
    grid-template-columns: minmax(0, 1fr);
  }
  .filter-bar .product-filter {
    width: 250px;
  }
}
@media (max-width: 600px) {
  .ink-batch-page {
    padding: 14px;
  }
  .page-heading {
    align-items: flex-start;
    flex-direction: column;
    gap: 12px;
  }
  .heading-actions {
    width: 100%;
    justify-content: flex-end;
  }
  .ink-batch-page .filter-bar {
    padding: 14px;
  }
  .filter-bar :deep(.el-form-item) {
    width: 100%;
  }
  .filter-bar :deep(.el-form-item__content) {
    flex: 1;
    min-width: 0;
  }
  .filter-bar :deep(.el-input),
  .filter-bar .product-filter {
    width: 100%;
  }
  .batch-form :deep(.el-col-12) {
    max-width: 100%;
    flex-basis: 100%;
  }
  .dialog-footer {
    align-items: stretch;
    flex-direction: column;
  }
  .save-metrics {
    gap: 8px 16px;
  }
  .save-metrics .total-weight {
    font-size: 18px;
  }
}
</style>
