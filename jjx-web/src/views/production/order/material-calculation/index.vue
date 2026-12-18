<template>
  <div class="calculation-page" v-loading="loading">
    <header class="page-heading">
      <div>
        <el-button link @click="goBack">← {{ isProductionPlan ? '返回转工单' : isSalesOrder ? '返回提交生产' : '返回生产订单' }}</el-button>
        <h1>
          工单用料计算
          <el-tag :type="isSubmitMode ? 'warning' : 'success'" effect="plain" size="small">
            {{ modeLabel }}
          </el-tag>
        </h1>
        <p>先看原始需求，再从实际库存选择本次用料。</p>
      </div>
      <el-button :disabled="!order || loading" @click="reload">重新读取需求与库存</el-button>
    </header>
    <section class="order-card">
      <el-form inline
        ><el-form-item v-if="isWorkOrder" label="生产工单"
          ><el-select
            :model-value="selectedId"
            filterable
            style="width: 360px"
            placeholder="请选择已下达工单"
            @change="chooseOrder"
            ><el-option
              v-for="o in orders"
              :key="o.orderId"
              :value="String(o.orderId)"
              :label="o.orderNo + ' · ' + o.productName" /></el-select
            ></el-form-item
          ><el-form-item v-else :label="isProductionPlan ? '生产计划' : '销售订单'"
            ><span>{{ plan?.sourceNo || '—' }}</span></el-form-item
          >
      </el-form>
      <template v-if="order">
        <div class="order-topline">
          <strong>{{ order.orderNo }}</strong
          ><el-tag effect="plain">{{ isProductionPlan ? '生产计划' : isSalesOrder ? '销售订单' : '生产工单' }}</el-tag
          ><span v-if="isWorkOrder">来源计划 {{ parentNo || '—' }}</span>
        </div>
        <div class="order-meta">
          <div>
            <small>产品</small><b>{{ order.productName }} / {{ order.productCode }}</b>
          </div>
          <div>
            <small>{{ isProductionPlan ? '本次下达数量' : isSalesOrder ? '订单数量' : '工单数量' }}</small
            ><b>{{ fmt(order.plannedQuantity) }} {{ order.productUnit }}</b>
          </div>
          <div>
            <small>需求依据</small
            ><b>成品 → 半成品 → 物料（{{ plan?.bomVersion || plan?.bomCode || '当前BOM' }}）</b>
          </div>
          <div>
            <small>数据读取时间</small><b>{{ loadedAt || '—' }}</b>
          </div>
        </div>
        <el-alert v-if="order.remark" type="info" :closable="false" :title="order.remark" />
      </template>
    </section>
    <el-alert
      v-if="loadError"
      type="error"
      show-icon
      :closable="false"
      :title="loadError"
      class="demo-notice"
    />
    <el-alert
      type="info"
      :closable="false"
      class="demo-notice"
      :title="modeAlert"
    />
    <template v-if="order && !loadError">
      <section v-if="plan" class="plan-layers">
        <div class="section-heading">
          <h3>用料计算链</h3>
          <span>
            BOM版本：<b>{{ plan.bomVersion || '—' }}</b>
            <template v-if="plan.bomCode">（{{ plan.bomCode }}）</template>
            <template v-if="plan.workSpecVersionNo">　·　规范 {{ plan.workSpecVersionNo }}</template>
            　·　消耗顺序：{{ layerOrderText }}
          </span>
        </div>
        <div class="calc-chain">
          <div class="chain-step">
            <div class="step-head">
              <span class="step-no">1</span>
              <div class="step-title">
                <h4>{{ isProductionPlan ? '计划预览需求' : isSalesOrder ? '订单需求' : '工单需求' }}</h4>
                <p>{{ order.orderNo }} · {{ order.productCode }}；这是本次计算的起点。</p>
              </div>
              <div class="step-value">{{ fmt(baseDemand) }} <small>{{ plan.productUnit }}</small></div>
            </div>
          </div>
          <div class="chain-step">
            <div class="step-head">
              <span class="step-no">2</span>
              <div class="step-title">
                <h4>成品库存抵扣</h4>
                <p>
                  库存 {{ fmt(plan.finished?.stockOnHand) }}　·　已预留 {{ fmt(plan.finished?.stockReserved) }}　·　可用 {{ fmt(plan.finished?.availableForDemand) }}
                </p>
              </div>
              <div class="step-value">{{ fmt(plan.finished?.allocatedStock) }} <small>当前方案消耗</small></div>
            </div>
            <div class="step-body">
              <div class="step-edit">
                <span>本次消耗成品</span>
                <el-input-number
                  v-model="finishedConsumeInput"
                  :min="0"
                  :max="Number(plan.finished?.availableForDemand || 0)"
                  :precision="4"
                  :controls="false"
                  style="width: 130px"
                />
                <span>{{ plan.productUnit }}</span>
                <em>调整后请点击“按调整重新测算”</em>
              </div>
              <div class="step-result">消耗后需生产 <b>{{ fmt(finishedRemaining) }}</b> {{ plan.productUnit }}</div>
            </div>
          </div>
          <div class="chain-step">
            <div class="step-head">
              <span class="step-no">3</span>
              <div class="step-title">
                <h4>BOM物料半成品材料抵扣</h4>
                <p>
                  半成品按项目逐项抵扣材料，不要求凑齐整套；点击每行“半成品抵扣”数字可查看半成品组合并修改本次消耗，修改后点击下方“按调整重新测算”。
                </p>
              </div>
            </div>
            <el-table
              :data="deductionDisplayRows"
              size="small"
              border
              row-key="_tableKey"
              :span-method="deductionSpanMethod"
              class="deduction-table"
            >
              <el-table-column label="物料" min-width="240">
                <template #default="{ row }">
                  <div v-if="row._detail" class="semi-detail">
                    <div class="semi-detail-summary">
                      项目 {{ row.parent.projectName || '-' }}：项目覆盖
                      {{ fmt(row.parent.semiCoveredQty) }}，当前行基数 {{ fmt(row.parent.baseQty) }}，材料抵扣
                      {{ fmt(row.parent.semiDeductQty) }}
                    </div>
                    <el-table :data="row.detailRows" size="small" border>
                      <el-table-column label="半成品组合" min-width="170">
                        <template #default="{ row: detail }">{{ projectText(detail) }}</template>
                      </el-table-column>
                      <el-table-column label="半成品" min-width="240" show-overflow-tooltip>
                        <template #default="{ row: detail }">
                          {{ detail.materialCode }} · {{ detail.materialName }}
                        </template>
                      </el-table-column>
                      <el-table-column label="本次消耗" width="150" align="right">
                        <template #default="{ row: detail }">
                          <el-input-number
                            v-model="semiConsumeInputs[String(detail.materialId)]"
                            :min="0"
                            :max="Number(detail.stockAvailable || 0)"
                            :precision="4"
                            :controls="false"
                            size="small"
                            style="width: 115px"
                          />
                        </template>
                      </el-table-column>
                    </el-table>
                    <div v-if="!row.detailRows.length" class="muted-line">该项目没有半成品抵扣</div>
                  </div>
                  <template v-else>
                    <div>{{ row.materialCode || '-' }}</div>
                    <small>{{ row.materialName }}</small>
                  </template>
                </template>
              </el-table-column>
              <el-table-column label="产品规格数量" width="120" align="right">
                <template #default="{ row }">{{ row._detail ? '' : fmt(row.productSpecQty) }}</template>
              </el-table-column>
              <el-table-column label="半成品抵扣（材料）" width="150" align="right">
                <template #default="{ row }">
                  <template v-if="row._detail">{{ '' }}</template>
                  <el-button
                    v-else-if="Number(row.semiDeductQty) > 0"
                    link
                    type="primary"
                    @click="toggleDeduction(row)"
                  >
                    {{ fmt(row.semiDeductQty) }}
                  </el-button>
                  <span v-else>{{ fmt(row.semiDeductQty) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="抵扣后数量" width="120" align="right">
                <template #default="{ row }">{{ row._detail ? '' : fmt(row.afterSemiQty) }}</template>
              </el-table-column>
              <el-table-column label="需求数量" width="110" align="right">
                <template #default="{ row }">
                  {{ row._detail ? '' : fmt(row.requirementQty) }}
                </template>
              </el-table-column>
              <el-table-column label="整数需求数量" width="120" align="right">
                <template #default="{ row }">{{ row._detail ? '' : fmt(row.integerQty) }}</template>
              </el-table-column>
            </el-table>
            <el-collapse v-model="semiStockOpen" class="semi-adjust">
              <el-collapse-item title="查看半成品库存" name="semi">
                <el-table :data="plan.semiCoverage" size="small" border max-height="260">
                  <el-table-column label="项目组合" min-width="150" show-overflow-tooltip>
                    <template #default="{ row }">{{ projectText(row) }}</template>
                  </el-table-column>
                  <el-table-column label="半成品" min-width="180" show-overflow-tooltip>
                    <template #default="{ row }">{{ row.materialCode }} · {{ row.materialName }}</template>
                  </el-table-column>
                  <el-table-column label="库存" width="80" align="right">
                    <template #default="{ row }">{{ fmt(row.stockAvailable) }}</template>
                  </el-table-column>
                </el-table>
              </el-collapse-item>
            </el-collapse>
          </div>
          <div class="chain-step">
            <div class="step-head">
              <span class="step-no">4</span>
              <div class="step-title">
                <h4>物料 / 原料净需求</h4>
                <p>
                  按各项目半成品抵扣后的剩余量分别展开；制造父项库存不足的缺口继续由下层原料承接。
                </p>
              </div>
              <div class="step-value">{{ materialLayerRows.length }} <small>项</small></div>
            </div>
            <el-table :data="materialLayerRows" size="small" border max-height="280">
              <el-table-column prop="materialCode" label="物料编码" width="130" />
              <el-table-column prop="materialName" label="物料名称" min-width="180" />
              <el-table-column label="净需求" width="110" align="right">
                <template #default="{ row }">{{ fmt(row.demand) }} {{ row.unit }}</template>
              </el-table-column>
              <el-table-column label="库存 / 预留 / 可用" width="190" align="right">
                <template #default="{ row }">{{ fmt(row.onHand) }} / {{ fmt(row.reserved) }} / {{ fmt(row.available) }} {{ row.unit }}</template>
              </el-table-column>
              <el-table-column label="在制 / 在途" width="130" align="right">
                <template #default="{ row }">{{ fmt(row.productionSupply) }} / {{ fmt(row.purchaseSupply) }} {{ row.unit }}</template>
              </el-table-column>
              <el-table-column label="缺口" width="100" align="right">
                <template #default="{ row }"><b class="shortage-value">{{ fmt(row.gap) }} {{ row.unit }}</b></template>
              </el-table-column>
            </el-table>
            <div v-if="materialLayerRows.length" class="step-summary">
              <span>净需求 {{ materialLayerRows.length }} 项，其中 {{ netGapCount }} 项有缺口。</span>
            </div>
          </div>
        </div>
        <div class="layer-actions">
          <el-button :loading="recalculating" @click="recalculate">按调整重新测算</el-button>
          <span>修改成品/半成品消耗后，先重新测算，再在下方领料明细调整实际领料量。</span>
        </div>
      </section>
      <div class="summary-line">
        下方是实际领料明细；制造父项只统计库存可领部分，库存不足的缺口由下层原料承接。物料净缺口以上方“物料 / 原料净需求”为准。
      </div>
      <el-empty
        v-if="!demands.length && !loading"
        description="当前工单没有剩余领料需求，或尚无可领BOM材料"
      />
      <section class="allocation-sheet">
        <div class="table-scroll">
          <el-table :data="allocationRows" row-key="key" border class="allocation-table">
            <el-table-column label="BOM 原材料 / 规格" min-width="200">
            <template #default="{ row }">
              <b :style="{ paddingLeft: (row.demand.level === 2 ? 16 : 0) + 'px' }">
                <el-tag v-if="row.demand.produceOnly" size="small" type="success">制造父项</el-tag>
                <el-tag v-else-if="row.demand.level === 2" size="small" type="info">制造用原料</el-tag>
                {{ row.kind === 'bom' ? row.demand.original.name : '↳ 平替 ' + row.demand.original.name }}
              </b>
              <small>{{ row.demand.original.code }} · {{ row.demand.original.spec || '未填规格' }}</small>
            </template>
            </el-table-column>
            <el-table-column label="基数" width="96" align="center">
              <template #default="{ row }">
                <template v-if="row.kind === 'bom'">{{ fmt(row.demand.baseQty) }}</template>
                <el-input-number
                  v-else-if="row.allocation"
                  v-model="row.allocation.baseQty"
                  :min="1"
                  :precision="0"
                  :controls="false"
                  size="small"
                  aria-label="平替材料基数"
                  @change="updateSubstitution(row.allocation, row.demand)"
                />
              </template>
            </el-table-column>
            <el-table-column label="模数" width="96" align="center">
              <template #default="{ row }">
                <template v-if="row.kind === 'bom'">{{ fmt(row.demand.moduleQty) }}</template>
                <el-input-number
                  v-else-if="row.allocation"
                  v-model="row.allocation.moduleQty"
                  :min="1"
                  :precision="0"
                  :controls="false"
                  size="small"
                  aria-label="平替材料模数"
                  @change="updateSubstitution(row.allocation, row.demand)"
                />
              </template>
            </el-table-column>
            <el-table-column label="损耗率" width="100" align="center">
            <template #default="{ row }">
              <template v-if="row.kind === 'bom'">{{ row.demand.lossRate }}%</template>
              <el-input-number
                v-else-if="row.allocation"
                v-model="row.allocation.loss"
                :min="0"
                :max="100"
                :precision="2"
                :controls="false"
                size="small"
                @change="updateSubstitution(row.allocation, row.demand)"
              />
            </template>
            </el-table-column>
            <el-table-column label="本次需求" min-width="130">
            <template #default="{ row }">
              <template v-if="row.kind === 'bom'">
                <template v-if="row.demand.produceOnly">
                  <b>净需求 {{ fmt(row.demand.total) }} {{ row.demand.original.unit }}</b>
                  <small>
                    库存可领 {{ fmt(row.demand.remaining) }} ·
                    缺口 {{ fmt(Math.max(0, row.demand.total - row.demand.remaining)) }} 由下层承接
                  </small>
                </template>
                <template v-else>
                  <b>{{ fmt(row.demand.remaining) }} {{ row.demand.original.unit }}</b>
                  <small>
                    已抵扣 {{ fmt(planned(row.demand)) }} ·
                    <span :class="{ 'shortage-text': row.demand.remaining - planned(row.demand) > 0.00001 }">
                      尚缺 {{ fmt(Math.max(0, row.demand.remaining - planned(row.demand))) }}
                    </span>
                  </small>
                </template>
              </template>
              <span v-else>同上</span>
            </template>
            </el-table-column>
            <el-table-column label="本次安排材料" min-width="220">
            <template #default="{ row }">
              <template v-if="row.allocation">
                <b>{{ materials[row.allocation.materialId]?.name }}</b>
                <small>{{ materials[row.allocation.materialId]?.code }} · {{ materials[row.allocation.materialId]?.spec || '未填规格' }}</small>
                <template v-if="row.kind === 'substitute'">
                  <el-tag size="small" type="warning">替代 {{ row.demand.original.code }}</el-tag>
                  <small>抵扣系数 {{ fmt(row.allocation.ratio) }} {{ row.demand.original.unit }}/{{ materials[row.allocation.materialId]?.unit }}</small>
                </template>
              </template>
              <span v-else>—</span>
            </template>
            </el-table-column>
            <el-table-column label="可用库存" width="120" align="right">
            <template #default="{ row }">
              <template v-if="row.allocation">{{ fmt(materials[row.allocation.materialId]?.available || 0) }} {{ materials[row.allocation.materialId]?.unit }}</template>
              <span v-else>—</span>
            </template>
            </el-table-column>
            <el-table-column label="本次领料量" width="170" align="right">
            <template #default="{ row }">
              <template v-if="row.allocation && materials[row.allocation.materialId]">
                <el-input-number
                  v-model="row.allocation.issueQuantity"
                  :min="0"
                  :max="maxIssueQuantity(row)"
                  :precision="isPieceUnit(materials[row.allocation.materialId]?.unit) ? 0 : 4"
                  :controls="false"
                  size="small"
                  aria-label="本次实际材料领料数量"
                  @change="updateCoverage(row.allocation, row.demand)"
                />
                {{ materials[row.allocation.materialId]?.unit }}
              </template>
              <span v-else>—</span>
            </template>
            </el-table-column>
            <el-table-column label="抵扣原需求" width="130" align="right">
            <template #default="{ row }">
              <b v-if="row.allocation" class="coverage-value">{{ fmt(row.allocation.coverage) }} {{ row.demand.original.unit }}</b>
              <span v-else>—</span>
            </template>
            </el-table-column>
            <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.kind === 'bom'" link type="primary" @click="openPicker(row.demand)">平替材料</el-button>
              <el-button
                v-if="row.allocation"
                link
                type="danger"
                @click="row.demand.allocations = row.demand.allocations.filter((a: Allocation) => a.id !== row.allocation?.id)"
              >移除</el-button>
            </template>
            </el-table-column>
          </el-table>
        </div>
        <p class="formula-note">BOM 需求按工单数量 × 基数 ÷ 模数并计入 BOM 损耗。平替抵扣按领料量、基数/模数换算并计入损耗，最多抵扣该 BOM 剩余需求；最后一件材料可只抵扣剩余缺口。平替损耗默认复制 BOM，可调整。</p>
      </section>
      <section v-if="demands.length" class="shortage-card">
        <div class="section-heading">
          <h3>领料明细中未满足的项</h3>
          <span>共 {{ gapCount }} 项（制造父项缺口已在上方按净需求列出）</span>
        </div>
        <el-table v-if="shortageRows.length" :data="shortageRows" size="small" border>
          <el-table-column label="原 BOM 材料" min-width="220">
            <template #default="{ row }">
              <b>{{ row.demand.original.name }}</b>
              <small>{{ row.demand.original.code }} · {{ row.demand.original.spec || '未填规格' }}</small>
            </template>
          </el-table-column>
          <el-table-column label="本次剩余需求" width="150" align="right">
            <template #default="{ row }">{{ fmt(row.demand.remaining) }} {{ row.demand.original.unit }}</template>
          </el-table-column>
          <el-table-column label="本次已抵扣" width="150" align="right">
            <template #default="{ row }">{{ fmt(row.covered) }} {{ row.demand.original.unit }}</template>
          </el-table-column>
          <el-table-column label="尚缺" width="150" align="right">
            <template #default="{ row }"><b class="shortage-value">{{ fmt(row.gap) }} {{ row.demand.original.unit }}</b></template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="所有领料明细已安排" :image-size="60" />
        <el-alert v-if="errors.length" type="error" :closable="false"
          ><ul class="issue-list">
            <li v-for="error in errors" :key="error">{{ error }}</li>
          </ul></el-alert
        >
      </section>
      <section v-if="demands.length" class="stock-card">
        <div class="section-heading"><h3>所选材料库存合计</h3></div>
        <el-table :data="stockSummaryRows" size="small" border>
          <el-table-column prop="name" label="实际材料" min-width="220" />
          <el-table-column prop="spec" label="规格" min-width="160" />
          <el-table-column label="本次需领" width="140">
            <template #default="{ row }">{{ fmt(row.required) }} {{ row.unit }}</template>
          </el-table-column>
          <el-table-column label="可用库存" width="140">
            <template #default="{ row }">{{ fmt(row.available) }} {{ row.unit }}</template>
          </el-table-column>
          <el-table-column label="校验" width="110">
            <template #default="{ row }">
              <el-tag :type="row.required > row.available ? 'danger' : 'success'">
                {{ row.required > row.available ? '库存不足' : '充足' }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </section>
      <div v-if="plan && !isProductionPlan" class="save-bar">
        <div>
          <el-checkbox v-model="reserveStock">保存时预占库存（默认不勾选）</el-checkbox>
          <small>{{ reserveStock ? '勾选：保存后按本次方案预占库存；不勾选：只保存测算方案，不锁库存。' : '当前未勾选：只保存/测算，不锁库存。' }}</small>
        </div>
        <el-button type="primary" :loading="savingPlan" :disabled="loading || planErrors.length > 0" @click="savePlan"
          >{{ isSubmitMode ? '保存测算方案' : '保存执行方案' }}</el-button
        >
      </div>
      <div v-if="isWorkOrder && demands.length" class="action-bar">
        <div>
          <b>{{ gapCount ? '领料明细中 ' + gapCount + ' 项仍未补足，可先预览部分用料' : '领料明细已安排' }}</b
          ><small>确认后生成领料单，平替行备注会记录抵扣的原材料及数量</small>
        </div>
        <el-button
          type="primary"
          :disabled="loading || errors.length > 0"
          :loading="checking"
          @click="preview"
          >校验并预览领料单</el-button
        >
      </div>
    </template>

    <el-dialog v-model="pickerVisible" title="从实际库存选择材料" width="90%">
      <p v-if="pickerDemand">
        原需求：{{ pickerDemand.original.name }} / {{ pickerDemand.original.spec }}；还需分配
        {{ fmt(Math.max(0, pickerDemand.remaining - planned(pickerDemand))) }}
        {{ pickerDemand.original.unit }}
      </p>
      <el-form inline @submit.prevent="searchStock"
        ><el-form-item label="材料名称"
          ><el-input
            v-model="searchName"
            clearable
            placeholder="输入名称查询，可清空查看所有库存"
            @keyup.enter="searchStock" /></el-form-item
        ><el-button type="primary" @click="searchStock">查询</el-button
        ><el-button @click="showAllStock">查看全部库存</el-button></el-form
      >
      <el-alert v-if="pickerError" type="error" :closable="false" :title="pickerError" />
      <el-table v-loading="pickerLoading" :data="stockRows" border>
        <el-table-column prop="received" label="累计收" width="95" />
        <el-table-column prop="issued" label="累计发" width="95" />
        <el-table-column prop="materialCode" label="材料编码" width="155" /><el-table-column
          prop="materialName"
          label="材料名称"
          min-width="180"
        /><el-table-column
          prop="specification"
          label="实际档案规格"
          min-width="150"
        /><el-table-column prop="unit" label="单位" width="65" /><el-table-column
          prop="totalQuantity"
          label="结存"
          width="95"
        /><el-table-column prop="totalReserved" label="预留" width="90" /><el-table-column
          prop="availableQuantity"
          label="可用"
          width="100"
        />
        <el-table-column label="操作" width="110"
          ><template #default="{ row }"
            ><el-button
              link
              type="primary"
              :disabled="Number(row.availableQuantity) <= 0 || pickerLoading"
              @click="selectMaterial(row)"
              >选择材料</el-button
            ></template
          ></el-table-column
        >
      </el-table>
      <el-pagination
        v-model:current-page="stockPage"
        :total="stockTotal"
        :page-size="20"
        layout="total, prev, pager, next"
        @current-change="loadStocks"
        style="margin-top: 16px"
      />
    </el-dialog>

    <el-dialog v-model="batchVisible" :title="'实际批次 · ' + batchTitle" width="85%">
      <el-alert v-if="batchError" type="error" :closable="false" :title="batchError" />
      <el-table v-loading="batchLoading" :data="batchRows" border
        ><el-table-column prop="batchNo" label="批次" min-width="220" /><el-table-column
          prop="received"
          label="累计入库（流水）"
          width="150" /><el-table-column
          prop="issued"
          label="累计出库（流水）"
          width="150" /><el-table-column
          prop="balance"
          label="批次结存（流水）"
          width="150" /><el-table-column
          prop="availableQuantity"
          label="本库位可用"
          width="115" /><el-table-column prop="lastInboundTime" label="最近入库" min-width="170"
      /></el-table>
      <p>收／发／结存来自库存流水聚合；这里查看库存来源，不锁定或分配发料批次。</p>
    </el-dialog>

    <el-dialog v-if="isWorkOrder" v-model="previewVisible" title="确认本次领料安排" width="92%">
      <div class="preview-header">
        <h2>{{ order?.orderNo }} · {{ order?.productName }}</h2>
        <p>原始规格与本次实际选择并列；库存已重新读取。</p>
      </div>
      <el-table :data="previewRows" border
        ><el-table-column prop="originalName" label="原始材料" min-width="180" /><el-table-column
          prop="originalSpec"
          label="原始工程规格"
          min-width="145" /><el-table-column
          prop="actualName"
          label="实际材料"
          min-width="180" /><el-table-column
          prop="actualSpec"
          label="当前选择规格"
          min-width="145" /><el-table-column
          prop="coverage"
          label="抵扣原需求"
          width="130" /><el-table-column
          prop="issue"
          label="本次需领"
          width="120" /><el-table-column prop="remark" label="领料单备注" min-width="260"
      /></el-table>
      <p v-if="gapCount">仍有 {{ gapCount }} 项未配足，缺口保留在原需求下。</p>
      <template #footer
        ><el-button @click="previewVisible = false">返回继续调整</el-button>
        <el-button type="primary" :loading="submittingPick" @click="submitAllocations">确认生成领料单</el-button></template
      >
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/utils/request'
import { OrderType } from '@/types/production/order'
import type { MaterialPlan } from '@/types/production/materialPlan'
import { previewMaterialPlan, saveMaterialPlan } from '@/api/production/materialPlan'
import type { StockVO, StockItemVO, BatchFlowSummaryVO } from '@/types/inventory/stock'
import {
  allocation,
  buildDemands,
  materialTotals,
  planned,
  quantity,
  validationIssues,
  type Allocation,
  type Demand,
  type Material,
  type Order,
  type PickRow,
} from './model'

defineOptions({ name: 'WorkOrderMaterialCalculation' })
const router = useRouter(),
  route = useRoute()
const orders = ref<Order[]>([]),
  order = ref<Order | null>(null),
  selectedId = ref('')
type MaterialSource = 'salesOrder' | 'workOrder' | 'productionPlan'
function materialSource(value: unknown): MaterialSource {
  return value === 'productionPlan' ? 'productionPlan' : value === 'salesOrder' ? 'salesOrder' : 'workOrder'
}
const sourceType = ref<MaterialSource>(materialSource(route.query.sourceType))
const plan = ref<MaterialPlan | null>(null)
const finishedConsumeInput = ref<number | undefined>(undefined)
const semiConsumeInputs = reactive<Record<string, number>>({})
const semiStockOpen = ref<string[]>([])
const expandedDeductionKeys = ref<Record<string, boolean>>({})
const reserveStock = ref(false)
const savingPlan = ref(false)
const recalculating = ref(false)
const isSalesOrder = computed(() => sourceType.value === 'salesOrder')
const isProductionPlan = computed(() => sourceType.value === 'productionPlan')
const isWorkOrder = computed(() => sourceType.value === 'workOrder')
const mode = computed<'submit' | 'execute'>(() => (isSalesOrder.value ? 'submit' : 'execute'))
const isSubmitMode = computed(() => mode.value === 'submit')
const modeLabel = computed(() => isProductionPlan.value ? '计划用料预览' : (mode.value === 'submit' ? 'submit 测算模式' : 'execute 执行模式'))
const modeAlert = computed(() =>
  isProductionPlan.value ? '按本次下达数量和计划锁定规范预览用料；调整仅用于本次试算，不保存、不预占、不生成领料单。返回转工单后继续安排拆分。' : mode.value === 'submit'
    ? 'submit 测算模式：销售订单来源只做测算，不固定最终生产数量、不自动预占库存；预占默认不勾选，只有勾选并保存才锁库存。最终生产数量与领料由后续工单继续处理。'
    : 'execute 执行模式：生产工单来源按最新库存复核并调整方案；预占默认不勾选，只有勾选并保存才锁库存。'
)
const layerLabels: Record<string, string> = { FINISHED: '成品', SEMI: '半成品', MATERIAL: '物料' }
const layerOrderText = computed(() =>
  (plan.value?.consumptionOrder || []).map((key) => layerLabels[key] || key).join(' → ')
)
const materialLayerRows = computed(() =>
  (plan.value?.materialLines || []).map((line) => ({
    materialCode: line.materialCode,
    materialName: line.materialName,
    unit: line.stockUnit || '',
    demand: Number(line.lossAppliedQtyApprox || 0),
    available: Number(line.availableForDemand || 0),
    productionSupply: Number(line.productionSupply || 0),
    purchaseSupply: Number(line.purchaseSupply || 0),
    onHand: Number(line.stockOnHand || 0),
    reserved: Number(line.stockReserved || 0),
    gap: Number(line.gapQtyApprox || 0),
  }))
)
const materialDeductionRows = computed(() => {
  const productionQty = Number(
    plan.value?.semiDemandQuantity ?? plan.value?.finished?.productionQtyApprox ?? 0
  )
  const projects = new Map(
    (plan.value?.semiProjectCoverage || []).map((item) => [Number(item.projectId), item])
  )
  return (plan.value?.materialRows || [])
    .filter((row) => Number(row.level) === 1 && !row.substitute)
    .map((row) => {
      const projectId = row.processId == null ? undefined : Number(row.processId)
      const project = projectId == null ? undefined : projects.get(projectId)
      const remaining = project ? Number(project.remainingQty ?? productionQty) : productionQty
      const base = Number(row.baseQty ?? 1) || 1
      const demandQty = Number(row.demand ?? 0)
      const key = `semi-${row.rowKey ?? row.bomItemId ?? row.materialId}`
      return {
        ...row,
        _tableKey: key,
        deductionKey: key,
        projectId,
        projectName: row.processName || project?.projectName || '',
        baseQty: base,
        semiCoveredQty: Number(project?.semiCoveredQty ?? 0),
        remainingQty: remaining,
        productSpecQty: productionQty * base,
        semiDeductQty: Math.max(0, productionQty - remaining) * base,
        afterSemiQty: Math.max(0, remaining) * base,
        requirementQty: demandQty,
        integerQty: Math.ceil(demandQty - 1e-9),
      }
    })
})
const deductionDisplayRows = computed(() => {
  const rows: any[] = []
  for (const row of materialDeductionRows.value) {
    rows.push(row)
    if (expandedDeductionKeys.value[row.deductionKey]) {
      rows.push({
        _detail: true,
        _tableKey: `${row.deductionKey}:detail`,
        parent: row,
        detailRows: deductionDetailRows(row),
      })
    }
  }
  return rows
})
function deductionDetailRows(row: any) {
  const projectId = Number(row.projectId)
  return (plan.value?.semiCoverage || []).filter(
    (item) =>
      (item.projectIds || []).map(Number).includes(projectId) &&
      (Number(item.stockAvailable || 0) > 0 || Number(item.allocatedQty || 0) > 0)
  )
}
function toggleDeduction(row: any) {
  const key = row.deductionKey
  expandedDeductionKeys.value = {
    ...expandedDeductionKeys.value,
    [key]: !expandedDeductionKeys.value[key],
  }
}
function deductionSpanMethod({ row, columnIndex }: any) {
  if (row._detail) {
    return columnIndex === 0
      ? { rowspan: 1, colspan: 6 }
      : { rowspan: 0, colspan: 0 }
  }
  return { rowspan: 1, colspan: 1 }
}
function projectText(row: any) {
  if (Array.isArray(row?.projectNames) && row.projectNames.length) return row.projectNames.join(' + ')
  if (Array.isArray(row?.projectCodes) && row.projectCodes.length) return row.projectCodes.join(' + ')
  return row?.kind || '-'
}
const demands = ref<Demand[]>([]),
  materials = reactive<Record<string, Material>>({})
interface AllocationTableRow {
  key: string
  kind: 'bom' | 'substitute'
  demand: Demand
  allocation?: Allocation
}
const allocationRows = computed<AllocationTableRow[]>(() =>
  demands.value.flatMap((d) => {
    const originalAllocation = d.allocations.find((a) => a.materialId === d.original.id)
    const substituteRows = d.allocations
      .filter((a) => a.materialId !== d.original.id)
      .map((allocation) => ({
        key: allocation.id,
        kind: 'substitute' as const,
        demand: d,
        allocation,
      }))
    return [
      {
        key: `${d.id}-bom`,
        kind: 'bom' as const,
        demand: d,
        allocation: originalAllocation,
      },
      ...substituteRows,
    ]
  })
)
const parentNo = ref(''),
  loadedAt = ref(''),
  loading = ref(false),
  loadError = ref(''),
  checking = ref(false)
let generation = 0
async function get<T>(url: string, params?: Record<string, unknown>): Promise<T> {
  const response = await request.get(url, { params })
  return response.data as T
}
const message = (error: unknown) =>
  error instanceof Error ? error.message : '数据读取失败，请重试'
const fmt = (value?: number | null) =>
  Number(value || 0).toLocaleString('zh-CN', { maximumFractionDigits: 4 })
const totals = computed(() => materialTotals(demands.value))
const stockSummaryRows = computed(() => {
  const rows: Array<{
    id: string
    name: string
    spec: string
    unit: string
    required: number
    available: number
  }> = []
  const rowByMaterial = new Map<string, (typeof rows)[number]>()

  for (const row of allocationRows.value) {
    const allocation = row.allocation
    if (!allocation) continue

    const existing = rowByMaterial.get(allocation.materialId)
    if (existing) {
      existing.required = Number((existing.required + quantity(allocation)).toFixed(4))
      continue
    }

    const summaryRow = {
      id: allocation.materialId,
      name: materials[allocation.materialId]?.name || '材料信息加载中',
      spec: materials[allocation.materialId]?.spec || '—',
      unit: materials[allocation.materialId]?.unit || '',
      required: quantity(allocation),
      available: materials[allocation.materialId]?.available || 0,
    }
    rows.push(summaryRow)
    rowByMaterial.set(allocation.materialId, summaryRow)
  }

  return rows
})
const errors = computed(() => validationIssues(demands.value, materials))
const planErrors = computed(() =>
  errors.value.filter((error) => error !== '请至少选择一种实际用料')
)
const baseDemand = computed(() =>
  Number(plan.value?.requestedQuantity ?? plan.value?.sourceQuantity ?? plan.value?.finished?.demandQuantity ?? 0)
)
const finishedRemaining = computed(() =>
  Number(plan.value?.semiDemandQuantity ?? plan.value?.finished?.productionQtyApprox ?? baseDemand.value)
)
const netGapCount = computed(() => materialLayerRows.value.filter((row) => row.gap > 1e-8).length)
const gapCount = computed(() => demands.value.filter((d) => planned(d) < d.remaining - 1e-8).length)
const shortageRows = computed(() => demands.value.flatMap((d) => {
  const covered = planned(d)
  const gap = Math.max(0, d.remaining - covered)
  return gap > 1e-8 ? [{ demand: d, covered, gap }] : []
}))
async function readMaterial(id: string): Promise<Material> {
  const [m, stock] = await Promise.all([
    get<{ materialCode: string; materialName: string; specification: string; unit: string }>(
      '/inventory/material/' + id
    ),
    get<StockVO | null>('/inventory/stock/material/' + id),
  ])
  return {
    id,
    code: m.materialCode,
    name: m.materialName,
    spec: m.specification || '',
    unit: m.unit,
    available: Number(stock?.availableQuantity || 0),
    inventoryItemId: stock?.inventoryItemId ? String(stock.inventoryItemId) : undefined,
  }
}
function applyPlan(next: MaterialPlan) {
  plan.value = next
  // 先清空旧材料库存/可用量，待新方案材料请求完成后才渲染领料输入框，避免按旧库存把最大值钳成 0。
  for (const key of Object.keys(materials)) delete materials[key]
  sourceType.value = materialSource(next.sourceType)
  finishedConsumeInput.value = Number(next.finishedConsume ?? next.finished?.allocatedStock ?? 0)
  for (const key of Object.keys(semiConsumeInputs)) delete semiConsumeInputs[key]
  expandedDeductionKeys.value = {}
  semiStockOpen.value = []
  for (const row of next.semiCoverage || [])
    semiConsumeInputs[String(row.materialId)] = Number(row.allocatedQty ?? 0)
  order.value = {
    orderId: next.sourceId,
    orderNo: next.sourceNo || '-',
    orderType: next.sourceType,
    productName: next.productName || '',
    productCode: next.productCode || '',
    plannedQuantity: Number(next.sourceQuantity || 0),
    productUnit: next.productUnit || '',
    remark: next.remark,
  }
  parentNo.value = next.parentSourceNo || ''
  demands.value = buildDemands(next.materialRows as PickRow[])
  loadedAt.value = new Date().toLocaleTimeString()
}
async function hydrateMaterials() {
  const loaded = await Promise.all(
    [...new Set(demands.value.map((d) => d.original.id))].map(readMaterial)
  )
  for (const m of loaded) materials[m.id] = m
  for (const demand of demands.value) {
    for (const allocation of demand.allocations) {
      // 兜底：材料库存异步到达前若输入值被旧的最大值钳成 0，按本次抵扣量恢复。
      if (Number(allocation.issueQuantity) === 0 && Number(allocation.coverage) > 0) {
        allocation.issueQuantity = Number(allocation.coverage)
      }
    }
  }
}
function semiSelections(): Record<string, number> {
  const result: Record<string, number> = {}
  for (const row of plan.value?.semiCoverage || [])
    result[String(row.materialId)] = Number(semiConsumeInputs[String(row.materialId)] ?? 0)
  return result
}
function selectedMaterialLines() {
  return Object.entries(totals.value)
    .filter(([, qty]) => Number(qty) > 0)
    .map(([materialId, quantity]) => ({ materialId: Number(materialId), quantity: Number(quantity) }))
}
function requestOverrides() {
  return {
    ...(isProductionPlan.value ? { requestedQuantity: Number(route.query.requestedQuantity) } : {}),
    finishedConsume: finishedConsumeInput.value ?? null,
    semiConsume: semiSelections(),
    demandDate: plan.value?.demandDate || null,
    warehouseId: plan.value?.warehouseId || null,
  }
}
async function load(id: string) {
  const run = ++generation
  sourceType.value = materialSource(route.query.sourceType)
  const itemId = typeof route.query.itemId === 'string' && route.query.itemId
    ? Number(route.query.itemId)
    : undefined
  loading.value = true
  loadError.value = ''
  selectedId.value = id
  plan.value = null
  order.value = null
  demands.value = []
  parentNo.value = ''
  loadedAt.value = ''
  reserveStock.value = false
  pickerVisible.value = false
  previewVisible.value = false
  batchVisible.value = false
  for (const key of Object.keys(materials)) delete materials[key]
  try {
    const response = await previewMaterialPlan({
      sourceType: sourceType.value,
      sourceId: Number(id),
      ...(isProductionPlan.value ? { requestedQuantity: Number(route.query.requestedQuantity) } : {}),
      itemId,
      demandDate: typeof route.query.demandDate === 'string' ? route.query.demandDate : null,
      warehouseId: typeof route.query.warehouseId === 'string' ? Number(route.query.warehouseId) : null,
    })
    if (run !== generation) return
    if (!response.data) throw new Error('用料方案为空')
    applyPlan(response.data)
    await hydrateMaterials()
    if (run !== generation) return
  } catch (error) {
    if (run === generation) loadError.value = message(error)
  } finally {
    if (run === generation) loading.value = false
  }
}
async function recalculate() {
  if (!order.value || loading.value || recalculating.value) return
  recalculating.value = true
  const run = generation
  try {
    const response = await previewMaterialPlan({
      sourceType: sourceType.value,
      sourceId: Number(order.value.orderId),
      itemId: plan.value?.itemId,
      ...requestOverrides(),
    })
    if (run !== generation) return
    if (!response.data) throw new Error('用料方案为空')
    applyPlan(response.data)
    await hydrateMaterials()
    if (run !== generation) return
    ElMessage.success('已按本次调整重新测算')
  } catch (error) {
    ElMessage.error(message(error))
  } finally {
    recalculating.value = false
  }
}
function goBack() {
  if (isProductionPlan.value) {
    const token = typeof route.query.conversionDraft === 'string' ? route.query.conversionDraft : undefined
    void router.push({ path: '/production/order', query: token ? { conversionDraft: token } : {} })
  } else if (isSalesOrder.value) router.back()
  else router.push('/production/order')
}
async function savePlan() {
  if (isProductionPlan.value || !plan.value || !order.value || savingPlan.value) return
  if (planErrors.value.length) {
    ElMessage.warning('请先处理页面校验问题')
    return
  }
  savingPlan.value = true
  try {
    const response = await saveMaterialPlan({
      sourceType: sourceType.value,
      sourceId: Number(order.value.orderId),
      itemId: plan.value.itemId,
      ...requestOverrides(),
      materials: selectedMaterialLines(),
      reserve: reserveStock.value,
      previewToken: plan.value.previewToken,
    })
    if (!response.data) throw new Error('保存结果为空')
    plan.value = {
      ...plan.value,
      savedPlanId: response.data.savedPlanId,
      savedReserve: response.data.savedReserve,
      savedAt: response.data.savedAt,
    }
    ElMessage.success(reserveStock.value ? '方案已保存并预占库存' : '方案已保存，未预占库存')
  } catch (error) {
    ElMessage.error(message(error))
  } finally {
    savingPlan.value = false
  }
}
async function chooseOrder(id: string) {
  await router.replace({ path: route.path, query: { sourceType: sourceType.value, orderId: id } })
}
async function reload() {
  try {
    await ElMessageBox.confirm('重新读取会清除本页尚未保存的材料分配，是否继续？', '重新计算', {
      type: 'warning',
    })
  } catch {
    return
  }
  if (selectedId.value) await load(selectedId.value)
}
watch(
  () => [route.query.orderId, route.query.sourceType, route.query.itemId, route.query.requestedQuantity, route.query.demandDate],
  ([id]) => {
    if (route.path === '/production-material/calculation' && typeof id === 'string' && id) void load(id)
  }
)
onMounted(async () => {
  sourceType.value = materialSource(route.query.sourceType)
  const id = typeof route.query.orderId === 'string' ? route.query.orderId : ''
  try {
    if (sourceType.value === 'workOrder') {
      const list = await get<Order[] | { records: Order[] }>('/production/order/list', {
        orderType: OrderType.WORK_ORDER.toUpperCase(),
      })
      orders.value = Array.isArray(list) ? list : list.records
    } else {
      orders.value = []
    }
    if (id) await load(id)
    else if (isWorkOrder.value && orders.value.length === 1)
      await chooseOrder(String(orders.value[0].orderId))
  } catch (error) {
    loadError.value = message(error)
  }
})

const pickerVisible = ref(false),
  pickerLoading = ref(false),
  pickerError = ref('')
const pickerDemand = ref<Demand | null>(null),
  searchName = ref(''),
  stockPage = ref(1),
  stockTotal = ref(0)
const stockRows = ref<(StockVO & { received: string; issued: string })[]>([])
let stockRequest = 0
async function openPicker(d: Demand) {
  pickerDemand.value = d
  searchName.value = d.original.name
  stockPage.value = 1
  pickerVisible.value = true
  await loadStocks()
}
async function searchStock() {
  stockPage.value = 1
  await loadStocks()
}
async function showAllStock() {
  searchName.value = ''
  await searchStock()
}
async function loadStocks() {
  const run = ++stockRequest
  pickerLoading.value = true
  pickerError.value = ''
  try {
    const page = await get<{ records: StockVO[]; total: number }>('/inventory/stock/list', {
      current: stockPage.value,
      pageSize: 20,
      itemType: 'MATERIAL',
      materialName: searchName.value || undefined,
    })
    if (run !== stockRequest) return
    const withFlows = await Promise.all(
      page.records.map(async (stock) => {
        const flows = await get<BatchFlowSummaryVO[]>('/inventory/stock-item/batch-summary', {
          inventoryItemId: stock.inventoryItemId,
        })
        return {
          ...stock,
          received: fmt(flows.reduce((n, f) => n + Number(f.receivedQuantity), 0)),
          issued: fmt(flows.reduce((n, f) => n + Number(f.issuedQuantity), 0)),
        }
      })
    )
    if (run !== stockRequest) return
    stockRows.value = withFlows
    stockTotal.value = Number(page.total)
  } catch (error) {
    if (run === stockRequest) {
      stockRows.value = []
      pickerError.value = message(error)
    }
  } finally {
    if (run === stockRequest) pickerLoading.value = false
  }
}
async function selectMaterial(stock: StockVO) {
  const d = pickerDemand.value,
    run = generation
  if (!d || !stock.materialId) return
  const id = String(stock.materialId)
  if (d.allocations.some((a) => a.materialId === id)) {
    ElMessage.info('本项目已选择该材料，请直接调整已有行')
    return
  }
  pickerLoading.value = true
  try {
    const m = await readMaterial(id)
    if (run !== generation) return
    if (m.available <= 0) {
      ElMessage.warning('该材料已无可用库存，请重新选择')
      return
    }
    materials[id] = m
    const a = allocation(id, Math.max(0, d.remaining - planned(d)))
    d.allocations.push(a)
    if (id !== d.original.id) {
      a.loss = d.lossRate
      updateSubstitution(a, d)
    }
    pickerVisible.value = false
  } catch (error) {
    pickerError.value = message(error)
  } finally {
    pickerLoading.value = false
  }
}
function updateCoverage(a: Allocation, d: Demand) {
  const issue = Number(a.issueQuantity) || 0
  if (a.materialId === d.original.id) {
    a.coverage = issue
    return
  }
  const otherCoverage = d.allocations
    .filter((item) => item.id !== a.id)
    .reduce((sum, item) => sum + (Number(item.coverage) || 0), 0)
  const remainingCoverage = Math.max(0, d.remaining - otherCoverage)
  const calculatedCoverage = a.ratio > 0
    ? Number((issue * a.ratio / (1 + a.loss / 100)).toFixed(4))
    : 0
  a.coverage = Math.min(calculatedCoverage, remainingCoverage)
}
function maxIssueQuantity(row: AllocationTableRow) {
  const a = row.allocation
  if (!a) return 0
  const available = Number(materials[a.materialId]?.available) || 0
  const otherMaterialIssues = demands.value.reduce(
    (sum, demand) =>
      sum + demand.allocations
        .filter((item) => item.id !== a.id && item.materialId === a.materialId)
        .reduce((subtotal, item) => subtotal + quantity(item), 0),
    0
  )
  const stockLimit = Math.max(0, available - otherMaterialIssues)
  const otherCoverage = row.demand.allocations
    .filter((item) => item.id !== a.id)
    .reduce((sum, item) => sum + (Number(item.coverage) || 0), 0)
  const coverageLimit = Math.max(0, row.demand.remaining - otherCoverage)
  const demandLimit = row.kind === 'bom'
    ? coverageLimit
    : a.ratio > 0
      ? coverageLimit * (1 + a.loss / 100) / a.ratio
      : 0
  const pieceUnit = isPieceUnit(materials[a.materialId]?.unit)
  const stockCap = pieceUnit ? Math.floor(stockLimit + 1e-9) : stockLimit
  const demandCap = pieceUnit
    ? row.kind === 'substitute'
      ? Math.ceil(demandLimit - 1e-9)
      : Math.floor(demandLimit + 1e-9)
    : demandLimit
  const limit = Math.max(0, Math.min(stockCap, demandCap))
  return pieceUnit ? Math.floor(limit + 1e-9) : Math.floor(limit * 10000 + 1e-9) / 10000
}
function updateSubstitution(a: Allocation, d: Demand) {
  const originalRate = d.baseQty > 0 && d.moduleQty > 0 ? d.baseQty / d.moduleQty : 0
  const substituteRate = a.baseQty > 0 && a.moduleQty > 0 ? a.baseQty / a.moduleQty : 0
  a.ratio = originalRate > 0 && substituteRate > 0 ? Number((originalRate / substituteRate).toFixed(6)) : 0
  const issueQuantity = a.ratio > 0 && a.coverage > 0
    ? a.coverage * (1 + a.loss / 100) / a.ratio
    : 0
  const calculatedQuantity = isPieceUnit(materials[a.materialId]?.unit)
    ? Math.ceil(issueQuantity - 1e-9)
    : Number(issueQuantity.toFixed(4))
  a.issueQuantity = Math.min(calculatedQuantity, maxIssueQuantity({
    key: a.id,
    kind: 'substitute',
    demand: d,
    allocation: a,
  }))
  updateCoverage(a, d)
}
function isPieceUnit(unit?: string) {
  return unit?.trim().toLowerCase() === 'pcs'
}
function allocationRemark(d: Demand, a: Allocation) {
  return a.materialId === d.original.id
    ? '原 BOM 材料'
    : `替代 BOM 材料 ${d.original.code}；抵扣需求${fmt(a.coverage)} ${d.original.unit}`
}

const batchVisible = ref(false),
  batchLoading = ref(false),
  batchTitle = ref(''),
  batchError = ref('')
const batchRows = ref<(StockItemVO & { received: string; issued: string; balance: string })[]>([])
let batchRequest = 0
async function showBatches(id: string) {
  const run = ++batchRequest
  batchVisible.value = true
  batchLoading.value = true
  batchError.value = ''
  batchRows.value = []
  batchTitle.value = materials[id].name
  try {
    const m = await readMaterial(id)
    const [batches, flows] = await Promise.all([
      get<StockItemVO[]>('/inventory/stock-item/material/' + id),
      m.inventoryItemId
        ? get<BatchFlowSummaryVO[]>('/inventory/stock-item/batch-summary', {
            inventoryItemId: m.inventoryItemId,
          })
        : Promise.resolve([]),
    ])
    if (run !== batchRequest) return
    batchRows.value = batches.map((b) => {
      const f = flows.find((x) => x.batchNo === b.batchNo)
      return {
        ...b,
        received: f ? fmt(f.receivedQuantity) : '—',
        issued: f ? fmt(f.issuedQuantity) : '—',
        balance: f ? fmt(f.balanceQuantity) : '—',
      }
    })
  } catch (error) {
    if (run === batchRequest) batchError.value = message(error)
  } finally {
    if (run === batchRequest) batchLoading.value = false
  }
}
const previewVisible = ref(false)
const submittingPick = ref(false)
const previewRows = ref<
  {
    originalName: string
    originalSpec: string
    actualName: string
    actualSpec: string
    coverage: string
    issue: string
    remark: string
  }[]
>([])
async function refreshForPick() {
  if (!order.value || checking.value || !isWorkOrder.value) return
  checking.value = true
  const run = generation
  try {
    const response = await previewMaterialPlan({
      sourceType: sourceType.value,
      sourceId: Number(order.value.orderId),
      itemId: plan.value?.itemId,
      ...requestOverrides(),
    })
    if (run !== generation) return
    if (!response.data) throw new Error('用料方案为空')
    if (plan.value?.previewToken && response.data.previewToken
        && plan.value.previewToken !== response.data.previewToken) {
      ElMessage.warning('库存/供给或工程基准已变化，请先点击重新测算')
      return
    }
    const loaded = await Promise.all(Object.keys(totals.value).map(readMaterial))
    if (run !== generation) return
    for (const m of loaded) materials[m.id] = m
    loadedAt.value = new Date().toLocaleTimeString()
    if (errors.value.length) {
      ElMessage.warning('库存或分配校验未通过，请处理页面提示')
      return
    }
    previewRows.value = demands.value.flatMap((d) =>
      d.allocations.map((a) => ({
        originalName: d.original.name,
        originalSpec: d.original.spec || '未填写',
        actualName: materials[a.materialId].name,
        actualSpec: materials[a.materialId].spec || '未填写',
        coverage: fmt(a.coverage) + ' ' + d.original.unit,
        issue: fmt(quantity(a)) + ' ' + materials[a.materialId].unit,
        remark: allocationRemark(d, a),
      }))
    )
    previewVisible.value = true
  } catch (error) {
    ElMessage.error(message(error))
  } finally {
    checking.value = false
  }
}
function preview() {
  return refreshForPick()
}
async function submitAllocations() {
  if (!order.value || submittingPick.value || !isWorkOrder.value) return
  if (errors.value.length) {
    ElMessage.warning('请先处理表格中的校验问题')
    return
  }
  submittingPick.value = true
  try {
    const { materialPickApi } = await import('@/api/inventory/materialPick')
    const items = demands.value.flatMap((d) => d.allocations.map((a) => ({
      bomItemId: Number(d.bomItemId),
      materialId: Number(a.materialId),
      quantity: quantity(a),
      coverageQuantity: Number(a.coverage),
      allocationRatio: Number(a.ratio),
      allocationLossRate: Number(a.loss),
    })))
    const response = await materialPickApi.createCalculatedProductionPick(Number(order.value.orderId), items)
    ElMessage.success(`领料单已生成（出库单 ${response?.data}）`)
    previewVisible.value = false
    await load(String(order.value.orderId))
  } catch (error: any) {
    ElMessage.error(error?.message || '生成领料单失败')
  } finally {
    submittingPick.value = false
  }
}
</script>

<style scoped lang="scss">
.calculation-page {
  padding: 24px;
  background: #f4f6f9;
  color: #243247;
  min-height: 100%;
}
.page-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 20px;
}
h1 {
  font-size: 25px;
  margin: 10px 0 8px;
  display: flex;
  align-items: center;
  gap: 14px;
}
h2 {
  font-size: 18px;
  margin: 0 0 8px;
}
h3 {
  font-size: 15px;
  margin: 0;
}
p {
  line-height: 1.7;
}
.page-heading p {
  color: #718096;
  margin: 0;
}
.demo-notice {
  margin-bottom: 20px;
}
.summary-line {
  margin: 8px 0 12px;
  color: #6f7d8e;
  font-size: 13px;
}
.workspace {
  display: grid;
  grid-template-columns: 230px minmax(0, 1fr);
  gap: 22px;
  align-items: start;
}
.scenario-panel {
  background: #fff;
  border: 1px solid #e4e9f0;
  border-radius: 10px;
  overflow: hidden;
  position: sticky;
  top: 16px;
}
.panel-caption {
  padding: 19px 16px;
  font-weight: 700;
  border-bottom: 1px solid #edf0f5;
  display: flex;
  justify-content: space-between;
}
.panel-caption span {
  font-size: 12px;
  color: #8491a3;
  font-weight: 400;
}
.scenario-button {
  width: 100%;
  display: flex;
  gap: 10px;
  align-items: start;
  border: 0;
  border-left: 3px solid transparent;
  background: #fff;
  text-align: left;
  padding: 15px 12px;
  cursor: pointer;
  color: #4a5667;
  font: inherit;
}
.scenario-button:hover {
  background: #f5f8fc;
}
.scenario-button.selected {
  background: #edf5ff;
  border-left-color: #2878da;
  color: #175db3;
}
.scenario-button strong {
  display: block;
  font-size: 13px;
  margin-bottom: 5px;
}
.scenario-button small {
  font-size: 11px;
  color: #7d899b;
}
.scenario-number {
  font-size: 11px;
  padding-top: 2px;
  color: #94a1b3;
}
.scenario-tip {
  margin: 8px 15px 18px;
  font-size: 12px;
  line-height: 1.7;
  color: #8a94a3;
}
.order-card,
.demand-card,
.stock-card,
.shortage-card,
.trace-card {
  background: #fff;
  border: 1px solid #e4e9f0;
  border-radius: 10px;
  margin-bottom: 18px;
  overflow: hidden;
}
.order-card {
  padding: 20px 22px;
}
.order-topline {
  display: flex;
  align-items: center;
  gap: 12px;
}
.order-topline > strong {
  font-size: 17px;
}
.order-topline > span:last-child {
  margin-left: auto;
  color: #6c7a8b;
  font-size: 13px;
}
.order-meta {
  display: grid;
  grid-template-columns: 2fr 1fr 1.3fr 1fr;
  gap: 14px;
  padding: 20px 0;
}
.order-meta small {
  display: block;
  color: #8390a2;
  margin-bottom: 8px;
}
.order-meta b {
  font-size: 13px;
  font-weight: 500;
}
.flow {
  display: flex;
  gap: 22px;
  padding-top: 16px;
  border-top: 1px solid #eef1f5;
  font-size: 12px;
  color: #929cac;
}
.flow b {
  color: #2878da;
}
.scenario-intro {
  padding: 2px 0 12px;
}
.scenario-intro p {
  color: #768195;
  font-size: 13px;
  margin: 0;
}
.summary-grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 12px;
  margin-bottom: 18px;
}
.summary-grid > div {
  padding: 16px;
  background: #fff;
  border: 1px solid #e4e9f0;
  border-radius: 8px;
}
.summary-grid span {
  color: #7e899a;
  font-size: 12px;
}
.summary-grid strong {
  display: block;
  font-size: 26px;
  margin-top: 10px;
  font-variant-numeric: tabular-nums;
}
.summary-grid small {
  font-size: 11px;
  font-weight: 400;
  margin-left: 7px;
  color: #8b97a7;
}
.summary-grid .accent {
  background: #eff6ff;
  border-color: #cde1fb;
  color: #2268ba;
}
.summary-grid .shortage {
  background: #fff8ec;
  border-color: #f5dfb6;
  color: #b87316;
}
.demand-heading {
  padding: 18px 20px 12px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.demand-heading > div {
  display: flex;
  align-items: center;
  gap: 10px;
}
.demand-heading > span {
  color: #8a95a4;
  font-size: 12px;
}
.original-spec {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 24px;
  margin: 0 20px;
  padding: 14px 16px;
  background: #f6f8fb;
  border-radius: 6px;
  font-size: 12px;
  color: #7a8697;
}
.original-spec b {
  color: #48556a;
}
.demand-ledger {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 22px;
  padding: 14px 20px;
  color: #7c8796;
  font-size: 12px;
}
.demand-ledger b {
  color: #33445d;
  margin-left: 5px;
}
.allocation-title {
  padding: 16px 20px;
  display: flex;
  align-items: center;
  gap: 14px;
  border-top: 1px solid #edf0f4;
  font-size: 13px;
}
.allocation-title > span {
  color: #8a95a3;
  font-size: 12px;
}
.allocation-title .el-button {
  margin-left: auto;
}
.table-scroll {
  overflow-x: auto;
}
.allocation-sheet {
  background: #fff;
  border: 1px solid #e4e9f0;
  border-radius: 10px;
  margin-bottom: 18px;
  overflow: hidden;
}
.allocation-table {
  width: 100%;
  min-width: 1420px;
  font-size: 12px;
}
.allocation-table :deep(.el-table__header th) {
  background: #fafbfd;
  text-align: left;
  color: #7e8897;
  font-weight: 500;
  white-space: nowrap;
}
.allocation-table :deep(.el-table__body td) {
  vertical-align: middle;
}
.allocation-table b {
  display: block;
  color: #26384d;
}
.allocation-table :deep(.el-table__body .cell) {
  line-height: 1.45;
}
.allocation-table :deep(.el-table__body .cell > b) {
  white-space: nowrap;
}
.allocation-table small {
  display: block;
  color: #8b95a5;
  margin-top: 7px;
  font-size: 11px;
}
.allocation-table .shortage-text {
  color: #c45656;
  font-weight: 600;
}
.allocation-table .el-input-number {
  width: 80px;
}
.quantity-cell {
  white-space: nowrap;
}
.quantity-cell b {
  font-size: 20px;
  color: #246bbf;
}
.basis-row td {
  padding-bottom: 16px;
  border-bottom: 1px solid #edf0f4;
}
.basis-row td > div {
  display: flex;
  align-items: center;
  gap: 12px;
}
.basis-row span {
  white-space: nowrap;
  color: #8590a0;
}
.basis-row .el-input {
  max-width: 440px;
}
.basis-row small {
  margin: 0;
}
.demand-footer {
  display: flex;
  justify-content: space-between;
  padding: 15px 20px;
  font-size: 12px;
  color: #7c8796;
}
.demand-footer strong {
  color: #27816a;
}
.demand-footer b {
  color: #2878da;
}
.demand-footer .warning-text {
  color: #be7a1e;
}
.stock-card,
.shortage-card,
.trace-card {
  padding: 20px;
}
.section-heading {
  display: flex;
  gap: 16px;
  align-items: center;
  margin-bottom: 16px;
}
.section-heading span {
  font-size: 12px;
  color: #8893a3;
}
.formula-note {
  font-size: 12px;
  color: #8994a4;
  margin: 14px 0 0;
}
.issue-list {
  padding-left: 18px;
  margin: 5px 0;
}
.shortage-card .el-alert {
  margin-top: 12px;
}
.shortage-value {
  color: #c45656;
  font-weight: 700;
}
.trace-event {
  display: flex;
  gap: 12px;
  margin-top: 18px;
  font-size: 12px;
}
.trace-dot {
  height: 8px;
  width: 8px;
  border-radius: 50%;
  background: #98b8da;
  margin-top: 5px;
  flex-shrink: 0;
}
.trace-event p {
  color: #8a95a3;
  margin: 6px 0 0;
}
.action-bar {
  position: sticky;
  bottom: 0;
  z-index: 5;
  background: #fff;
  padding: 16px 20px;
  border: 1px solid #e4e9f0;
  border-radius: 8px;
  box-shadow: 0 -5px 20px #283b5010;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.action-bar b {
  font-size: 13px;
}
.action-bar small {
  display: block;
  margin-top: 6px;
  color: #8a95a3;
  font-size: 11px;
}
.history-card {
  padding: 22px 0 4px;
}
.history-card h3 {
  margin-top: 14px;
}
.history-card p {
  color: #778394;
  font-size: 13px;
}
.plan-layers {
  margin-bottom: 18px;
}
.section-heading b {
  color: #1f3b5c;
}
.calc-chain {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 14px;
}
.chain-step {
  background: #fff;
  border: 1px solid #e4e9f0;
  border-radius: 10px;
  padding: 16px 18px;
}
.step-head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.step-no {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 26px;
  background: #edf5ff;
  color: #2878da;
  font-size: 13px;
  font-weight: 700;
  margin-top: 1px;
}
.step-title {
  flex: 1;
  min-width: 0;
}
.step-title h4 {
  margin: 0 0 4px;
  font-size: 14px;
  color: #26384d;
}
.step-title p {
  margin: 0;
  color: #7b8899;
  font-size: 12px;
  line-height: 1.6;
}
.step-value {
  font-size: 22px;
  font-weight: 700;
  color: #1f3b5c;
  white-space: nowrap;
}
.step-value small {
  font-size: 12px;
  font-weight: 400;
  color: #7b8899;
}
.step-body {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 12px;
}
.step-edit {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: #6f7d8e;
  font-size: 12px;
}
.step-edit em {
  color: #9aa6b5;
  font-style: normal;
}
.step-result {
  padding: 8px 12px;
  border: 1px solid #e2eaf5;
  border-radius: 6px;
  background: #f5f8fc;
  color: #52667d;
  font-size: 13px;
}
.step-result b {
  margin: 0 4px;
  color: #1f4f8f;
  font-size: 16px;
}
.step-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
  margin-top: 10px;
  color: #5e6f83;
  font-size: 13px;
}
.step-summary b {
  color: #1f4f8f;
  font-size: 16px;
}
.chain-step .el-table {
  margin-top: 10px;
}
.layer-grid {
  display: grid;
  grid-template-columns: 1fr 1.35fr;
  gap: 14px;
  margin-bottom: 14px;
}
.layer-card {
  background: #fff;
  border: 1px solid #e4e9f0;
  border-radius: 10px;
  padding: 16px 18px;
}
.layer-card h4 {
  margin: 0 0 10px;
  font-size: 14px;
  color: #26384d;
}
.layer-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 20px;
  margin-bottom: 14px;
  color: #66768c;
  font-size: 12px;
}
.layer-metrics b {
  color: #26384d;
  font-size: 16px;
  margin-left: 5px;
}
.layer-edit {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: #7a8798;
  font-size: 12px;
}
.layer-edit b {
  color: #26384d;
  font-size: 16px;
}
.layer-tip {
  margin: 0 0 10px;
  color: #8a95a3;
  font-size: 12px;
}
.layer-material {
  margin-bottom: 12px;
}
.layer-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  color: #8a95a3;
  font-size: 12px;
  margin-bottom: 8px;
}
.save-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 20px;
  margin-bottom: 14px;
  background: #fff;
  border: 1px solid #e4e9f0;
  border-radius: 8px;
}
.save-bar small {
  display: block;
  margin-top: 5px;
  color: #8a95a3;
  font-size: 11px;
}
@media (max-width: 1000px) {
  .layer-grid {
    grid-template-columns: 1fr;
  }
}
.preview-header {
  text-align: center;
  margin-bottom: 20px;
}
.preview-header p {
  color: #8691a1;
  font-size: 13px;
}
@media (max-width: 1200px) {
  .workspace {
    grid-template-columns: 195px minmax(0, 1fr);
    gap: 14px;
  }
  .calculation-page {
    padding: 16px;
  }
  .summary-grid > div {
    padding: 12px;
  }
  .order-meta {
    grid-template-columns: repeat(2, 1fr);
  }
}
@media (max-width: 800px) {
  .page-heading {
    align-items: start;
    flex-direction: column;
  }
  h1 {
    font-size: 21px;
    flex-wrap: wrap;
  }
  .workspace {
    display: block;
  }
  .scenario-panel {
    position: static;
    display: flex;
    overflow-x: auto;
    margin-bottom: 16px;
  }
  .panel-caption,
  .scenario-tip {
    display: none;
  }
  .scenario-button {
    min-width: 210px;
  }
  .summary-grid {
    grid-template-columns: repeat(3, 1fr);
  }
  .flow {
    gap: 10px;
    flex-wrap: wrap;
  }
  .action-bar {
    position: static;
    align-items: start;
    flex-direction: column;
  }
  .allocation-title > span,
  .demand-heading > span {
    display: none;
  }
  .section-heading {
    align-items: start;
    flex-direction: column;
  }
}
.semi-detail {
  padding: 2px 0 6px;
}
.semi-detail-summary {
  margin-bottom: 8px;
  color: #6b7785;
  font-size: 12px;
}
.semi-adjust {
  margin-top: 12px;
}
</style>
