<template>
  <article v-if="records?.length" class="ink-paper">
    <header>
      <div>精捷信塑胶五金电子制品厂</div>
      <h1>油墨调配记录表</h1>
    </header>
    <table v-for="(record, group) in groups" :key="group" class="ink-grid">
      <colgroup>
        <col style="width: 15%" /><col style="width: 20%" />
        <col style="width: 10%" /><col style="width: 10%" />
        <col style="width: 12%" /><col style="width: 11%" />
        <col style="width: 13%" /><col style="width: 9%" />
      </colgroup>
      <tbody>
        <tr class="machine-row">
          <th>机种</th><td colspan="4" class="machine">{{ record?.machineType || productCode }}</td>
          <th>材料</th><td colspan="2">{{ record?.totalGrams ? record.totalGrams + 'g' : '' }}</td>
        </tr>
        <tr class="labels">
          <th>色号及色样</th><th>原料名称</th><th>重量(g)</th><th>百分比例</th>
          <th>油墨罐号</th><th>调墨员</th><th>调墨日期</th><th>溶剂</th>
        </tr>
        <tr v-for="row in 6" :key="row" class="material-row">
          <td v-if="row === 1" rowspan="2" class="color-label">色号 {{ record?.colorNo }}</td>
          <td v-if="row === 3" rowspan="4" class="color-label">色样 {{ record?.colorSample }}<span v-if="/^#[0-9a-f]{6}$/i.test(record?.colorSample || '')" class="color-swatch" :style="{ backgroundColor: record?.colorSample }"></span><span v-if="record?.colorSampleNote"> {{ record.colorSampleNote }}</span></td>
          <td>{{ record?.materials[row - 1]?.name }}</td><td>{{ record?.materials[row - 1]?.weight }}</td><td>{{ record?.materials[row - 1]?.percentage }}</td>
          <td v-if="row === 1" rowspan="6">{{ record?.tankNo }}</td>
          <td v-if="row === 1" rowspan="6">{{ record?.worker }}</td>
          <td v-if="row === 1" rowspan="6">{{ record?.mixedDate }}</td>
          <td v-if="row === 1" rowspan="6">{{ record?.solvent }}</td>
        </tr>
      </tbody>
    </table>
    <div class="ink-remark">备注：过山洞和U形槽要注意湾形线路能不能穿过，防水结构要注意背胶U形槽大小。</div>
  </article>
  <article v-else class="ink-paper actual-ink-paper">
    <header>
      <div>精捷信塑胶五金电子制品厂</div>
      <h1>{{ inkData?.orderId != null ? '油墨调配记录表' : '色号需求表' }}</h1>
    </header>
    <p class="ink-context">产品：{{ productCode }}<template v-if="inkData?.orderId != null">　工单：{{ inkData.usages?.[0]?.orderNo || inkData.orderId }}</template></p>
    <table v-if="inkData?.orderId != null" class="actual-grid">
      <colgroup><col style="width:18%" /><col style="width:18%" /><col style="width:16%" /><col style="width:18%" /><col style="width:30%" /></colgroup>
      <thead><tr><th>罐号</th><th>色号</th><th>克数(g)</th><th>登记人</th><th>登记时间</th></tr></thead>
      <tbody>
        <tr v-for="row in inkData.usages || []" :key="row.usageId"><td>{{ row.tankNo }}</td><td>{{ row.colorNo }}</td><td>{{ row.grams }}</td><td>{{ row.usedBy }}</td><td>{{ row.usedAt }}</td></tr>
        <tr v-if="!inkData.usages?.length"><td colspan="5">暂无实际用墨记录</td></tr>
      </tbody>
      <tfoot><tr><th colspan="2">工单用墨合计(g)</th><td colspan="3">{{ inkData.totalGrams || '0.000' }}</td></tr></tfoot>
    </table>
    <table v-else class="actual-grid">
      <thead><tr><th>印刷工序</th><th>色号需求</th></tr></thead>
      <tbody>
        <tr v-for="(row, index) in inkData?.requirements || []" :key="index"><td>{{ row.processName }}</td><td>{{ row.colorNo }}</td></tr>
        <tr v-if="!inkData?.requirements?.length"><td colspan="2">未记录印刷色号需求</td></tr>
      </tbody>
    </table>
    <p class="ink-context">{{ inkData?.orderId != null ? '按工单实际用墨登记打印；合计为该工单全部记录总量。' : '仅列印刷行色号需求，实际罐号和克数以工单用墨登记为准。' }}</p>
  </article>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { InkBatch } from '@/api/engineering/inkBatch'
import type { InkPrintData } from './docset'
const props = defineProps<{ productCode?: string; records?: InkBatch[]; inkData?: InkPrintData }>()
const groups = computed(() => props.records?.length ? props.records : Array.from({ length: 5 }, () => undefined))
</script>

<style scoped>
.ink-paper { height: 278mm; box-sizing: border-box; display: flex; flex-direction: column; color: #222; font-family: SimSun, 'Songti SC', serif; border: 1px solid #222; }
header { height: 23mm; flex-shrink: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; font-size: 21px; letter-spacing: 2px; }
h1 { margin: 0; font-size: 23px; font-weight: 400; line-height: 1.4; letter-spacing: 5px; }
.ink-grid { width: 100%; height: 48mm; flex-shrink: 0; table-layout: fixed; border-collapse: collapse; font-size: 13px; }
th, td { border: 1px solid #222; padding: 0 3px; box-sizing: border-box; font-weight: 400; line-height: 1.2; }
th { text-align: center; white-space: nowrap; }
.machine-row, .labels { height: 5.5mm; }
.material-row { height: calc(37mm / 6); }
.machine { overflow-wrap: anywhere; font-size: 12px; }
.color-label { text-align: left; padding-left: 6px; vertical-align: middle; }
.color-swatch { display: block; height: 8mm; width: 15mm; border: 1px solid #222; print-color-adjust: exact; -webkit-print-color-adjust: exact; }
.ink-remark { flex: 1; min-height: 0; border-top: 1px solid #222; padding: 2mm 3mm; box-sizing: border-box; font-size: 13px; line-height: 1.5; overflow-wrap: anywhere; }
.actual-grid { width: 100%; border-collapse: collapse; table-layout: fixed; font-size: 13px; }
.actual-grid th, .actual-grid td { padding: 2mm 1mm; overflow-wrap: anywhere; white-space: normal; }
.ink-context { padding: 0 3mm; font-size: 13px; }
@media print { .ink-paper { break-inside: avoid; } }
</style>
