<template>
  <el-card class="col-timeline" shadow="never">
    <template #header>
      <div class="tl-head">
        <span class="tl-title">执行时间线</span>
        <span class="desc">Round {{ round }} · 按计划流转（在此开始/完成工序）</span>
        <span v-if="merged.length" class="progress">已完成 {{ doneCount }} / {{ merged.length }}</span>
      </div>
    </template>
    <div v-if="merged.length" class="timeline">
      <div
        v-for="pc in merged"
        :key="pc.uid"
        class="tl-item"
        :class="{
          done: pc.status === SampleProcessStatusEnum.DONE.value,
          doing: pc.status === SampleProcessStatusEnum.DOING.value,
          current: pc.uid === currentUid,
        }"
      >
        <div class="t">
          {{ pc.items.map((i: any) => i.processName).join(' + ') || '未命名工序' }}
          <el-tag v-if="pc.isPrint" size="small" type="warning" effect="plain">印刷</el-tag>
          <el-tag v-if="pc.status === SampleProcessStatusEnum.DONE.value" size="small" type="success">完成</el-tag>
          <el-tag v-else-if="pc.status === SampleProcessStatusEnum.DOING.value" size="small" type="warning">进行中</el-tag>
          <el-tag v-else size="small" type="info">待做</el-tag>
          <el-tag v-if="pc.uid === currentUid" size="small" type="primary" effect="dark">当前工序</el-tag>
          <el-button
            v-if="pc.isPrint && pc.raw?.processId && openInk"
            size="small"
            link
            type="primary"
            @click.stop="openInk?.(pc.raw.processId)"
            >油墨</el-button
          >
        </div>
        <div class="s">
          <template v-if="pc.operator">{{ pc.operator }} · </template>
          <template v-if="pc.startTime">{{ formatTime(pc.startTime) }}</template>
          <template v-if="pc.endTime"> - {{ formatTime(pc.endTime) }}</template>
          <template v-if="pc.durationMinutes"> · {{ pc.durationMinutes }}分钟</template>
          <template v-if="!pc.startTime && pc.status === SampleProcessStatusEnum.TODO.value">—</template>
        </div>
        <div v-if="pc.processNote" class="n">🔧 {{ pc.processNote }}</div>
        <div v-if="parseMaterials(pc.materials).length" class="n" style="margin-top:2px">
          <el-tag
            v-for="(m, mi) in parseMaterials(pc.materials)"
            :key="mi"
            size="small"
            type="info"
            style="margin-right:4px"
            >{{ m.name }}{{ m.spec ? ' ' + m.spec : '' }}{{ m.qty ? ' ×' + m.qty : '' }}</el-tag
          >
        </div>
        <div v-if="pc.isPrint" class="print-exec">
          <div
            v-if="!readonly && pc.status === SampleProcessStatusEnum.TODO.value && pc.raw.actualPlateId == null"
            class="plate-picker"
          >
            <span class="plate-label">实际网版</span>
            <FilmPlateSelector
              v-if="hasPrintStyle(pc.raw)"
              :film-id="pc.raw.filmId"
              :film-style-json="pc.raw.filmStyleJson"
              :requirements="pc.raw.printRequirements"
              :model-value="pc.raw.selectedActualPlateId ?? null"
              :disabled="pc.raw.advancing"
              @select="(resource) => chooseExecutionPlate(pc.raw, resource)"
            />
            <span v-else class="plate-hint">请先在方案编制选择菲林样式</span>
          </div>
          <div v-else-if="pc.raw.actualPlateId != null" class="plate-readonly">
            实际版：{{ pc.raw.actualPlateId }}
          </div>
          <div v-if="pc.raw.executionSnapshot" class="n">{{ executionSummary(pc.raw) }}</div>
        </div>
        <div v-if="!pc.isPrint" class="die-exec">
          <div v-for="item in pc.items" :key="item.itemKey || item.processId">
            <template v-if="item.executionSnapshot || item.planSource?.executionSnapshot">
              {{ item.processName }} · {{ dieExecutionSummary(item) }}
            </template>
            <template v-else>
              {{ item.processName }} · 计划：{{ dieBindingLabel(item.dieBindingJson) }}
            </template>
          </div>
        </div>
        <!-- 阻断原因直接可见（不能只藏在 tooltip 里），按钮同时禁用 -->
        <div
          v-if="!readonly && pc.status !== SampleProcessStatusEnum.DONE.value && advanceReason(pc)"
          class="block"
        >
          ⚠ {{ advanceReason(pc) }}
        </div>
        <!-- 开始/完成操作（2026-09-04：从表格行统一收口到执行时间线） -->
        <div v-if="!readonly && pc.status !== SampleProcessStatusEnum.DONE.value" class="ops">
          <template v-if="!pc.isPrint && pc.status === SampleProcessStatusEnum.TODO.value">
            <div v-for="item in pc.items" :key="item.itemKey || item.processId" class="actual-die-confirm">
              <span>{{ item.processName }} · 本次：{{ dieBindingLabel(item.selectedActualDieBindingJson ?? item.dieBindingJson) }}</span>
              <el-button size="small" :disabled="pc.advancing" @click="openActualDie(pc, item)">确认 / 更换实际刀模</el-button>
              <el-button size="small" :disabled="pc.advancing" @click="item.selectedActualDieBindingJson = JSON.stringify({ mode: 'NONE' })">本次无刀模</el-button>
            </div>
          </template>
          <el-tooltip :content="advanceReason(pc) || ''" :disabled="!advanceReason(pc)" placement="top">
            <span>
              <el-button
                size="small"
                type="primary"
                :loading="pc.advancing"
                :disabled="!!advanceReason(pc)"
                @click="onAdvance(pc)"
                >{{ pc.status === SampleProcessStatusEnum.DOING.value ? '✓ 完成' : '▶ 开始' }}</el-button
              >
            </span>
          </el-tooltip>
        </div>
      </div>
    </div>
    <div v-else style="color:#999;font-size:13px">暂无工序计划</div>
    <DiePickerDialog v-model="actualDiePickerVisible" title="确认本次实际刀模" :current="parseDieBinding(actualDieItem?.selectedActualDieBindingJson ?? actualDieItem?.dieBindingJson)" @pick="pickActualDie" />
  </el-card>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import DiePickerDialog from '@/components/engineering/DiePickerDialog.vue'
import { dieBindingLabel, parseDieBinding } from '../composables/sampleMaterials'
import { SampleProcessStatusEnum } from '@/enums/sales'
import FilmPlateSelector from '@/components/printing/FilmPlateSelector.vue'

/**
 * 执行时间线（dev-20260811-008 组件化）
 * 展示工序计划的执行状态/时间/材料
 * 2026-08-12：合并印刷工序（printList）按 processOrder 统一排序展示
 * 2026-09-04：操作收口——时间线内开始/完成（组装卡片=advancePlan 聚合推进，印刷行=advancePrint 单行）
 */
const props = defineProps<{
  planList: any[]
  printList?: any[]
  round: number
  formatTime: (t?: string) => string
  parseMaterials: (json?: string | null) => any[]
  advancePrint?: (row: any) => void
  advancePlan?: (pc: any) => void
  execBlockReason?: (pc: any) => string | null
  printBlockReason?: (row: any) => string | null
  readonly?: boolean
  /** 打开打样油墨面板；由父页持有面板状态，本组件不直接请求。 */
  openInk?: (processId?: number) => void
}>()

// 印刷行 → 时间线条目
function toTimelineItem(r: any) {
  const colorText = r.colorNoLabel
    ? `${r.colorNoLabel}${r.colorNo && r.colorNo !== r.colorNoLabel ? `（${r.colorNo}）` : ''}`
    : r.colorNo
  const noteParts = [
    colorText ? `色号：${colorText}` : '',
    r.inkNo ? `油墨：${r.inkNo}` : '',
    r.screenNo ? `网框：${r.screenNo}` : '',
  ].filter(Boolean)
  return {
    uid: `print-${r.uid || r.processId || Math.random()}`,
    items: [{ processName: r.printName || '未命名印刷' }],
    status: r.status ?? 0,
    operator: r.operator || '',
    startTime: r.startTime || null,
    endTime: r.endTime || null,
    durationMinutes: r.durationMinutes ?? null,
    processNote: noteParts.join(' · '),
    materials: r.materials || null,
    processOrder: r.processOrder ?? 999,
    isPrint: true,
    advancing: r.advancing || false,
    raw: r,
  }
}

// 组装卡片 + 印刷行合并，按 processOrder 排序
const merged = computed(() => {
  // 印刷面板会自动补一条未保存的空白录入行；只有已落库且名称有效的工序才进入执行时间线。
  const prints = (props.printList || [])
    .filter((row) => row.processId != null && String(row.printName || '').trim())
    .map(toTimelineItem)
  return [...props.planList, ...prints].sort(
    (a, b) => (a.processOrder ?? 999) - (b.processOrder ?? 999),
  )
})

// 当前工序：与后端 SampleOrderServiceImpl.syncCurrentProcess 同口径——排序后首个「进行中」优先，
// 无进行中取首个「待开始」；全部完成时不存在可执行的当前项（仅呈现强调，不改变推进逻辑）
const currentUid = computed(() => {
  const doing = merged.value.find((pc) => pc.status === SampleProcessStatusEnum.DOING.value)
  if (doing) return doing.uid
  const todo = merged.value.find((pc) => pc.status === SampleProcessStatusEnum.TODO.value)
  return todo?.uid || ''
})
const doneCount = computed(
  () => merged.value.filter((pc) => pc.status === SampleProcessStatusEnum.DONE.value).length,
)

// 统一推进：印刷行走原行（advancePrint 单行），组装卡片走原卡片（advancePlan 聚合）
function advanceReason(pc: any): string | null {
  return pc.isPrint ? (props.printBlockReason?.(pc.raw) || null) : (props.execBlockReason?.(pc) || null)
}

function hasPrintStyle(row: any): boolean {
  if (!row?.filmStyleJson) return false
  try {
    const snapshot = typeof row.filmStyleJson === 'string' ? JSON.parse(row.filmStyleJson) : row.filmStyleJson
    return Array.isArray(snapshot?.styles) && snapshot.styles.length > 0
  } catch {
    return false
  }
}

function chooseExecutionPlate(row: any, resource: any) {
  row.selectedActualResource = resource
  row.selectedActualPlateId = resource?.plateId ?? null
}

function executionSummary(row: any): string {
  try {
    const fact =
      typeof row.executionSnapshot === 'string'
        ? JSON.parse(row.executionSnapshot)
        : row.executionSnapshot || {}
    const style = fact?.filmStyleJson?.styles?.[0]
    return [
      fact.artworkNo && `${fact.artworkNo} / ${fact.versionNo || ''}`,
      style?.styleNo && `样式 ${style.styleNo}`,
      fact.plateNo && `网版 ${fact.plateNo}`,
      fact.frameNo && `网框 ${fact.frameNo}`,
      fact.mesh && `${fact.mesh}目`,
      fact.tensionNcm && `${fact.tensionNcm} N/cm`,
      fact.operator,
      fact.executedAt,
    ]
      .filter(Boolean)
      .join(' · ') || '执行快照'
  } catch {
    return '历史执行信息未核验'
  }
}

function onAdvance(pc: any) {
  if (props.readonly) return
  if (pc.isPrint) {
    props.advancePrint?.(pc.raw)
  } else {
    props.advancePlan?.(pc)
  }
}
const actualDiePickerVisible = ref(false)
const actualDieItem = ref<any>(null)
const actualDieCard = ref<any>(null)
function openActualDie(pc: any, item: any) {
  if (props.readonly || pc.advancing || pc.status !== SampleProcessStatusEnum.TODO.value) return
  actualDieCard.value = pc; actualDieItem.value = item; actualDiePickerVisible.value = true
}
function pickActualDie(die: any) {
  if (props.readonly || actualDieCard.value?.advancing || actualDieCard.value?.status !== SampleProcessStatusEnum.TODO.value) return
  actualDieItem.value.selectedActualDieBindingJson = JSON.stringify({ ...die, mode: 'DIE' })
}
function dieExecutionSummary(item: any): string {
  try {
    const fact = JSON.parse(item.executionSnapshot || item.planSource?.executionSnapshot || '{}')
    return [`实际：${dieBindingLabel(fact.actualDie)}`, fact.operator, fact.executedAt].filter(Boolean).join(' · ')
  } catch { return '历史执行信息未核验' }
}
</script>

<style scoped>
.col-timeline {
  flex: 1.2;
  min-width: 0;
}
.desc {
  font-size: 12px;
  color: #909399;
  font-weight: 400;
  margin-left: 8px;
}
.tl-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}
.tl-title {
  font-weight: 600;
}
.tl-head .progress {
  font-size: 12px;
  color: #606266;
  margin-left: auto;
}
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
.tl-item.current .t {
  font-size: 14px;
}
.tl-item.current {
  background: #f0f7ff;
  border-radius: 4px;
  padding: 6px 8px 10px 8px;
  margin-left: -8px;
}
.tl-item .block {
  font-size: 12px;
  color: #e6a23c;
  margin-top: 4px;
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
.tl-item .ops {
  margin-top: 6px;
}
.print-exec {
  margin-top: 6px;
}
.plate-picker {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.plate-label {
  font-size: 12px;
  color: #606266;
  white-space: nowrap;
}
.plate-hint {
  font-size: 12px;
  color: #e6a23c;
}
.plate-readonly {
  font-size: 12px;
  color: #606266;
  margin-bottom: 2px;
}
</style>
<style scoped>.die-exec,.actual-die-confirm { margin:8px 0; font-size:12px; }.ops { flex-wrap:wrap; }.actual-die-confirm { flex-basis:100%; display:flex; align-items:center; gap:8px; }</style>
