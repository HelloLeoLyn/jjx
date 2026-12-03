<template>
  <article class="ink-paper">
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
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { InkBatch } from '@/api/engineering/inkBatch'
const props = defineProps<{ productCode?: string; records?: InkBatch[] }>()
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
@media print { .ink-paper { break-inside: avoid; } }
</style>
