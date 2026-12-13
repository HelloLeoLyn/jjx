<template>
  <div class="label-page">
    <div class="label-card">
      <div class="label-head">半成品批次标签</div>
      <div class="label-row"><span class="label-key">名称</span><span class="label-val">{{ q.name }}</span></div>
      <div class="label-row"><span class="label-key">编码</span><span class="label-val">{{ q.code }}</span></div>
      <div class="label-row"><span class="label-key">批次</span><span class="label-val strong">{{ q.batch }}</span></div>
      <div class="label-row">
        <span class="label-key">数量</span><span class="label-val">{{ q.qty }} {{ q.unit }}</span>
      </div>
      <div class="label-row"><span class="label-key">库位</span><span class="label-val">{{ q.location }}</span></div>
      <div class="label-row"><span class="label-key">入库</span><span class="label-val">{{ q.date }}</span></div>
      <div class="label-foot">JJX 半成品仓</div>
    </div>
    <div class="actions">
      <el-button type="primary" @click="print">打印</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
/** 半成品批次标签打印（dev-20261213-035）：全部取自台账批次行，不额外查库。 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()

const q = computed(() => {
  const qs = route.query
  const str = (key: string) => (typeof qs[key] === 'string' ? (qs[key] as string) : '')
  return {
    name: str('name') || '-',
    code: str('code') || '-',
    batch: str('batch') || '-',
    qty: str('qty') || '-',
    unit: str('unit') || '',
    location: str('location') || '-',
    date: str('date') || '-',
  }
})

function print() {
  window.print()
}
</script>

<style scoped>
.label-page {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 24px;
  gap: 16px;
}
.label-card {
  width: 100mm;
  padding: 6mm;
  border: 1px solid #303133;
  font-size: 12px;
  line-height: 1.6;
}
.label-head {
  font-size: 15px;
  font-weight: 700;
  text-align: center;
  margin-bottom: 3mm;
  letter-spacing: 2px;
}
.label-row {
  display: flex;
  gap: 6px;
}
.label-key {
  width: 34px;
  color: #606266;
  flex: none;
}
.label-val {
  flex: 1;
  word-break: break-all;
}
.label-val.strong {
  font-weight: 700;
  font-size: 14px;
}
.label-foot {
  margin-top: 3mm;
  text-align: right;
  color: #909399;
  font-size: 10px;
}
.actions {
  display: flex;
  gap: 8px;
}
@media print {
  .actions {
    display: none;
  }
  .label-page {
    padding: 0;
  }
}
</style>
