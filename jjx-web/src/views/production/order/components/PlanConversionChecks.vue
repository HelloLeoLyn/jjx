<template>
  <section class="conversion-checks" :class="{ 'is-compact': compact }" aria-label="转工单检查">
    <header class="checks-heading">
      <div><strong>{{ title }}</strong><span>{{ subtitle }}</span></div>
      <el-tag
        :type="loading || !data ? 'info' : data.blocked ? 'danger' : 'success'"
        effect="light"
      >
        {{ loading ? '检查中' : !data ? '未核验' : data.blocked ? blockedText : successText }}
      </el-tag>
    </header>
    <div v-if="error" class="check-error" role="alert">{{ error }}</div>
    <div v-if="!loading && !data" class="unchecked">
      校验结果未读取，请重新检查；提交时仍由服务端校验下达条件。
    </div>
    <template v-if="data">
      <section class="check-group">
        <h4>
          {{ conditionsTitle }}
          <small
            >{{ conditions.filter((row) => row.passed).length }} /
            {{ conditions.length }} 项通过</small
          >
        </h4>
        <div class="condition-grid">
          <div
            v-for="item in conditions"
            :key="item.code"
            class="condition"
            :class="{ blocked: !item.passed }"
          >
            <span class="check-dot" :class="item.passed ? 'dot-ok' : 'dot-danger'" />
            <span>{{ item.label }}</span
            ><b :class="{ 'condition-confirm': item.requiresConfirmation }">{{
              item.requiresConfirmation ? '需确认' : item.passed ? '通过' : '需处理'
            }}</b>
            <p v-if="!item.passed || item.requiresConfirmation">{{ item.message }}</p>
          </div>
        </div>
      </section>
      <section class="check-group">
        <div class="materials-heading">
          <h4>{{ materialsTitle }} <small>缺口供备料安排参考</small></h4>
          <el-button v-if="showMaterialCalculation" link type="primary" size="small"
            :disabled="materialCalculationDisabled" @click="emit('material-calculation')">用料计算</el-button>
        </div>
        <div v-for="item in materials" :key="item.code" class="preparation-row">
          <span class="preparation-label">{{ item.label }}</span>
          <el-tag
            size="small"
            :type="
              isUnknown(item)
                ? 'info'
                : item.code === 'FINISHED_STOCK'
                  ? 'primary'
                  : item.passed
                    ? 'success'
                    : 'warning'
            "
          >
            {{
              isUnknown(item)
                ? '未核验'
                : item.code === 'FINISHED_STOCK'
                  ? item.passed
                    ? '现货可满足'
                    : '需生产'
                  : item.passed
                    ? '已满足'
                    : '待备料'
            }}
          </el-tag>
          <details v-if="item.message && item.message.length > 65" class="check-details">
            <summary>
              <span>{{ item.message }}</span
              ><em>展开明细</em>
            </summary>
            <p>{{ item.message }}</p>
          </details>
          <span v-else class="check-message">{{ item.message || '暂无检查结果' }}</span>
        </div>
      </section>
      <section class="check-group">
        <h4>工程资源 <small>按冻结方案核对</small></h4>
        <div class="resource-grid">
          <div v-for="group in resourceGroups" :key="group.type" class="resource-card">
            <div>
              <b>{{ group.label }}</b
              ><span :class="{ 'resource-warning': group.gaps.length }">{{
                !data.resourcesVerified
                  ? '未核验'
                  : group.gaps.length
                    ? `待补 ${group.gaps.length} 项`
                    : group.rows.length
                      ? '未发现缺口'
                      : '本方案无此需求'
              }}</span>
            </div>
            <details v-if="group.rows.length">
              <summary>查看 {{ group.rows.length }} 项</summary>
              <p v-for="(row, index) in group.rows" :key="index">
                {{ row.productCode ? `${row.productCode} · ` : '' }}{{ row.resourceName
                }}<span v-if="row.processName"> · {{ row.processName }}</span
                >：{{
                  row.reason ||
                  (row.coveredByScreen
                    ? '已有可用网版覆盖'
                    : row.gap > 0
                      ? '待补资源'
                      : group.type === 'FILM_COPY'
                        ? '按网版覆盖核对，不单独阻断'
                        : '可用')
                }}
              </p>
            </details>
          </div>
          <div class="resource-card">
            <div>
              <b>刀模</b
              ><span>{{
                !data.resourcesVerified
                  ? '未核验'
                  : data.resourceWarnings?.length
                    ? '需核实'
                    : '未发现提示'
              }}</span>
            </div>
            <details v-if="data.resourceWarnings?.length">
              <summary>查看关联档案提示</summary>
              <p v-for="(message, index) in data.resourceWarnings" :key="index">{{ message }}</p>
            </details>
            <small v-else>按关联档案检查，不将未关联视为必须补刀模</small>
          </div>
        </div>
        <template v-if="showInk">
          <div class="ink-heading">
            <b>{{ inkTitle }}</b><span>需求克数待人工确认；预检不预占、不扣量</span>
          </div>
          <p v-if="!data.ink?.verified" class="unchecked">
            {{ data.ink?.message || '油墨需求未核验，请重试' }}
          </p>
          <p v-else-if="!data.ink.required" class="no-ink">本方案无需油墨</p>
          <el-table v-else :data="data.ink.rows" size="small" class="ink-check-table">
            <el-table-column prop="colorNo" label="冻结色号" min-width="130" />
            <el-table-column label="需求(g)" width="96"
              ><template #default>待填写</template></el-table-column
            >
            <el-table-column prop="reservedGrams" label="已预占(g)" width="105" align="right" />
            <el-table-column prop="availableGrams" label="可用(g)" width="105" align="right" />
            <el-table-column label="准备情况" min-width="175"
              ><template #default="{ row }"
                ><el-tag size="small" :type="row.availableGrams > 0 ? 'info' : 'warning'">{{
                  row.availableGrams > 0 ? '有可用墨，数量待确认' : '缺可用油墨'
                }}</el-tag></template
              ></el-table-column
            >
          </el-table>
        </template>
      </section>
    </template>
  </section>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import type { PlanConvertCheckItem, PlanConvertPrecheck } from '@/types/production/order'
const props = withDefaults(defineProps<{
  data?: PlanConvertPrecheck | null
  compact?: boolean
  loading?: boolean
  error?: string
  title?: string
  subtitle?: string
  successText?: string
  blockedText?: string
  conditionsTitle?: string
  materialsTitle?: string
  inkTitle?: string
  showMaterialCalculation?: boolean
  materialCalculationDisabled?: boolean
  showInk?: boolean
}>(), {
  title: '下达检查',
  subtitle: '资源提醒不阻断转工单',
  successText: '可以转工单',
  blockedText: '暂不能下达',
  conditionsTitle: '下达条件',
  materialsTitle: '材料准备',
  inkTitle: '油墨准备',
  showInk: true,
})
const emit = defineEmits<{ (event: 'material-calculation'): void }>()
const conditions = computed(() =>
  [...(props.data?.blockers || [])].sort((a, b) => Number(a.passed) - Number(b.passed))
)
const materialCodes = [
  'BOM_ROUTING',
  'FINISHED_STOCK',
  'SEMI_AVAILABILITY',
  'MATERIAL_AVAILABILITY',
  'ORDER_KIT',
]
const labels = ['BOM / 工艺路线', '成品', '半成品', '原料', '本单齐套']
const materials = computed(() =>
  materialCodes.map((code, index) => {
    const warning = props.data?.warnings?.find((item) => item.code === code)
    return {
      code,
      label: labels[index],
      passed: warning?.passed ?? false,
      message: warning?.message ?? '',
      requiresConfirmation: warning?.requiresConfirmation,
    }
  })
)
const isUnknown = (item: PlanConvertCheckItem) =>
  !item.message || props.data?.unverifiedCodes?.includes(item.code)
const resourceGroups = computed(() =>
  [
    { type: 'SCREEN_PLATE', label: '网版' },
    { type: 'FILM_COPY', label: '菲林' },
  ].map((group) => {
    const rows = (props.data?.resourceChecks || []).filter((row) => row.resourceType === group.type)
    return { ...group, rows, gaps: rows.filter((row) => row.gap > 0) }
  })
)
</script>
<style scoped>
.conversion-checks {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  margin: 14px 0;
  overflow: hidden;
  background: var(--el-bg-color);
}
.checks-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  background: var(--el-fill-color-extra-light);
}
.checks-heading strong {
  font-size: 15px;
}
.checks-heading span:not(.el-tag) {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-left: 12px;
}
.materials-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.check-group {
  padding: 12px 16px;
  border-top: 1px solid var(--el-border-color-lighter);
}
h4 {
  margin: 0 0 10px;
  font-size: 13px;
}
h4 small {
  font-weight: normal;
  color: var(--el-text-color-secondary);
  margin-left: 8px;
}
.condition-grid,
.resource-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}
.condition {
  display: flex;
  align-items: center;
  gap: 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px 10px;
  font-size: 12px;
  flex-wrap: wrap;
}
.condition b {
  margin-left: auto;
  font-weight: normal;
  color: var(--el-color-success);
}
.condition.blocked {
  background: var(--el-color-danger-light-9);
  border-color: var(--el-color-danger-light-7);
}
.condition.blocked b {
  color: var(--el-color-danger);
}
.condition b.condition-confirm {
  color: var(--el-color-warning);
}
.condition p {
  flex-basis: 100%;
  margin: 0;
  line-height: 1.6;
  color: var(--el-color-danger);
}
.check-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}
.dot-ok {
  background: var(--el-color-success);
}
.dot-danger {
  background: var(--el-color-danger);
}
.preparation-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 0;
  border-bottom: 1px solid var(--el-border-color-extra-light);
  font-size: 12px;
}
.preparation-label {
  flex: 0 0 95px;
  font-weight: 500;
}
.check-message {
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}
.check-details {
  min-width: 0;
  flex: 1;
}
.check-details summary {
  display: flex;
  gap: 8px;
  cursor: pointer;
}
.check-details summary span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-text-color-secondary);
}
.check-details em {
  flex-shrink: 0;
  font-style: normal;
  color: var(--el-color-primary);
}
.check-details[open] summary span {
  display: none;
}
.check-details p {
  overflow-wrap: anywhere;
  line-height: 1.7;
  margin-bottom: 0;
}
.resource-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 10px;
  font-size: 12px;
}
.resource-card > div {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}
.resource-card span,
.resource-card small {
  color: var(--el-text-color-secondary);
}
.resource-card small {
  display: block;
  margin-top: 8px;
}
.resource-card .resource-warning {
  color: var(--el-color-warning);
}
.resource-card details {
  margin-top: 8px;
}
.resource-card summary {
  color: var(--el-color-primary);
  cursor: pointer;
}
.resource-card p {
  line-height: 1.6;
}
.ink-heading {
  display: flex;
  gap: 12px;
  align-items: center;
  margin: 16px 0 8px;
  font-size: 12px;
}
.ink-heading span {
  color: var(--el-text-color-secondary);
}
.unchecked,
.check-error,
.no-ink {
  margin: 10px 16px;
  font-size: 12px;
  line-height: 1.7;
}
.unchecked {
  color: var(--el-text-color-secondary);
}
.check-error {
  color: var(--el-color-danger);
}
.no-ink {
  color: var(--el-color-success);
}
/* 计划转工单采用紧凑布局；其它调用保持默认密度。按面板实际宽度适配列数。 */
.is-compact {
  container-type: inline-size;
  margin: 8px 0;
}
.is-compact .checks-heading {
  padding: 8px 12px;
}
.is-compact .check-group {
  padding: 8px 12px;
}
.is-compact h4 {
  margin-bottom: 6px;
}
.is-compact .materials-heading {
  margin-bottom: 4px;
}
.is-compact .materials-heading h4 {
  margin-bottom: 0;
}
.is-compact .condition-grid,
.is-compact .resource-grid {
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 6px;
}
.is-compact .condition {
  gap: 6px;
  padding: 5px 8px;
}
.is-compact .condition > span:not(.check-dot) {
  min-width: 0;
  overflow-wrap: anywhere;
}
.is-compact .check-dot {
  flex-shrink: 0;
}
.is-compact .preparation-row {
  padding: 5px 0;
  gap: 8px;
}
.is-compact .resource-card {
  padding: 8px;
  overflow-wrap: anywhere;
}
.is-compact .resource-card small,
.is-compact .resource-card details {
  margin-top: 4px;
}
.is-compact .resource-card p {
  margin: 4px 0;
}
.is-compact .ink-heading {
  margin: 8px 0 4px;
  flex-wrap: wrap;
  gap: 4px 10px;
}
.is-compact .ink-check-table :deep(.el-table__cell) {
  padding: 3px 0;
}
.is-compact .check-group > .unchecked,
.is-compact .check-group > .no-ink {
  margin: 4px 0;
}
@container (max-width: 900px) {
  .is-compact .condition-grid,
  .is-compact .resource-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@container (max-width: 600px) {
  .is-compact .condition-grid,
  .is-compact .resource-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 650px) {
  .condition-grid,
  .resource-grid {
    grid-template-columns: 1fr;
  }
  .preparation-row {
    flex-wrap: wrap;
  }
  .check-details {
    flex-basis: 100%;
  }
  .checks-heading div span {
    display: none;
  }
}
</style>
