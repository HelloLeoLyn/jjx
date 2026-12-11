<template>
  <div class="spec-head">
    <div class="spec-head-main">
      <ProductBasicInfo :detail="detail" />
      <el-descriptions :column="5" border size="small" class="spec-meta">
        <el-descriptions-item label="规范状态">
          <el-tag size="small" :type="meta.stateType || 'info'">{{ meta.state || '-' }}</el-tag>
          <span v-if="meta.version" class="spec-version">{{ meta.version }}</span>
          <el-tag
            v-if="meta.basisChanged"
            size="small"
            type="danger"
            effect="plain"
            style="margin-left: 4px"
            :title="`依据已变：${(meta.basisLabels || []).join('、')}`"
            >依据已变</el-tag
          >
        </el-descriptions-item>
        <el-descriptions-item label="制定负责人">{{ meta.owner || '-' }}</el-descriptions-item>
        <el-descriptions-item label="定版人">{{ meta.finalizedBy || '-' }}</el-descriptions-item>
        <el-descriptions-item label="定版时间">{{ meta.finalizedAt || '-' }}</el-descriptions-item>
        <el-descriptions-item label="依据摘要">{{ meta.basis || '-' }}</el-descriptions-item>
      </el-descriptions>
    </div>
    <div class="spec-head-actions">
      <el-select
        v-if="!hideVersionSelect"
        :model-value="versionId"
        size="small"
        style="width: 150px; margin-right: 8px"
        title="查看发布版本快照（只读）"
        @update:model-value="(val: number) => emit('update:versionId', val)"
      >
        <el-option v-if="!hideWorkState" label="工作态" :value="0" />
        <el-option
        v-for="v in versions"
        :key="v.id"
        :label="versionLabel(v)"
        :value="v.id"
      />
      </el-select>
      <el-button
        :type="showSubmit ? 'default' : 'primary'"
        icon="View"
        :disabled="loading || !productId"
        @click="emit('preview')"
      >预览 / 打印文档集</el-button>
      <el-button
        v-if="showSubmit"
        type="primary"
        :disabled="submitDisabled"
        :title="submitTitle"
        @click="emit('submit')"
      >提交定版</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import ProductBasicInfo from './ProductBasicInfo.vue'
import { WorkSpecVersionStatus } from '@/enums/product/workSpec'
import type { ProductFullVO } from '@/types/product'

/**
 * 作业规范抽屉 header（公共组件；dev-20261010-032）
 * 组合「产品基本信息 + 发布版本切换 + 预览/打印按钮」，预览打印入口归口于此。
 */
const props = withDefaults(
  defineProps<{
    detail?: ProductFullVO | null
    productId?: number
    versions?: any[]
    versionId?: number
    loading?: boolean
    /** 编辑页隐藏版本切换（dev-20261210-003：详情与编辑拆开后，编辑页只编辑工作态）。 */
    hideVersionSelect?: boolean
    /** 详情页隐藏“工作态”选项，只列已发布版本（dev-20261210-005）。 */
    hideWorkState?: boolean
    /** 页头状态与依据（任务码 dev-20261205-016）：由抽屉汇总后传入，组件不自行查库。 */
    meta?: {
      state?: string
      /** 当前查看/编辑的规范版本，如 V2.0（草稿）；没有版本时显示空。 */
      version?: string
      stateType?: 'success' | 'primary' | 'info' | 'warning' | 'danger'
      owner?: string
      finalizedBy?: string
      finalizedAt?: string
      basis?: string
      basisChanged?: boolean
      basisLabels?: string[]
    }
    /** 编辑抽屉才显示「提交定版」；详情/只读不显示（dev-20261211-038）。 */
    showSubmit?: boolean
    submitDisabled?: boolean
    submitTitle?: string
  }>(),
  {
    productId: 0,
    versions: () => [],
    versionId: 0,
    loading: false,
    hideVersionSelect: false,
    hideWorkState: false,
    meta: () => ({}),
    showSubmit: false,
    submitDisabled: false,
    submitTitle: '',
  }
)
/** 版本下拉带状态：已发布/已停用/待审核/已驳回。 */
function versionLabel(version: any) {
  const label = WorkSpecVersionStatus.getLabel(version?.status)
  return label ? `${version?.versionNo || ''}（${label}）` : version?.versionNo || ''
}

const emit = defineEmits<{
  (e: 'update:versionId', value: number): void
  (e: 'preview'): void
  (e: 'submit'): void
}>()
</script>

<style scoped>
.spec-head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.spec-head-main {
  flex: 1;
  min-width: 0;
}
.spec-meta {
  margin-top: 8px;
}
.spec-version {
  margin-left: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.spec-head-actions {
  flex-shrink: 0;
  display: flex;
  align-items: center;
}
</style>
