import { ref, type Ref } from 'vue'
import { ElMessage } from 'element-plus'
import { inkDemandApi, type InkDemand, type InkDemandLine } from '@/api/engineering/inkDemand'
import { inkUsageApi, type InkUsage } from '@/api/engineering/inkUsage'
import { newRequestId } from '@/utils/requestId'
import {
  InkDemandNatureEnum,
  InkDemandSourceEnum,
  InkDemandStatusEnum,
} from '@/enums/product/inkDemand'

export interface SampleInkContext {
  orderId: Ref<number>
  roundNo: Ref<number>
}

/** 与后端 ColorCode 同一口径：去首尾、合并空白、大写、去掉数字与 C/U 之间的空白。 */
export function inkColor(value: unknown): string {
  return String(value ?? '')
    .trim()
    .replace(/\s+/g, ' ')
    .toUpperCase()
    .replace(/(\d)\s+([CU])$/, '$1$2')
}

/**
 * 打样油墨闭环前端状态：需求、预占、记用墨、按原记录退回。
 * 来源/轮次/工序归属、色号档案与账本均由服务端校验，本组合只负责调用与回显。
 */
export function useSampleInk(context: SampleInkContext) {
  const demands = ref<InkDemand[]>([])
  const usages = ref<InkUsage[]>([])
  const loading = ref(false)
  const saving = ref(false)
  let generation = 0

  async function load(silent = false) {
    const orderId = Number(context.orderId.value)
    const roundNo = Number(context.roundNo.value)
    if (!orderId || !roundNo) {
      demands.value = []
      usages.value = []
      return
    }
    const current = ++generation
    if (!silent) loading.value = true
    try {
      const [demandResult, usageResult] = await Promise.all([
        inkDemandApi.sample({ sampleOrderId: orderId, roundNo }),
        inkUsageApi.sampleList({ sampleOrderId: orderId, roundNo }),
      ])
      if (current !== generation) return
      demands.value = demandResult.data || []
      usages.value = usageResult.data || []
    } catch (error: any) {
      if (current === generation && !silent)
        ElMessage.error(error?.message || '打样油墨数据读取失败')
    } finally {
      if (current === generation) loading.value = false
    }
  }

  function demandFor(processId: number, colorNo: string) {
    const color = inkColor(colorNo)
    const candidates = demands.value
      .filter((demand) => Number(demand.sourceProcessId) === Number(processId))
      .map((demand) => ({
        demand,
        line: demand.lines.find((line) => inkColor(line.colorNo) === color),
      }))
      .filter((item): item is { demand: InkDemand; line: InkDemandLine } => !!item.line)
    return (
      candidates.find((item) => item.demand.status !== InkDemandStatusEnum.CLOSED.value) ||
      candidates[0] ||
      null
    )
  }

  function usagesFor(lineId: number | null | undefined) {
    if (lineId == null) return []
    return usages.value.filter((usage) => Number(usage.demandLineId) === Number(lineId))
  }

  function useRowsFor(lineId: number | null | undefined) {
    return usagesFor(lineId).filter((usage) => !usage.returnOfUsageId)
  }

  function returnRowsFor(lineId: number | null | undefined) {
    return usagesFor(lineId).filter((usage) => !!usage.returnOfUsageId)
  }

  async function createDemand(input: {
    processId: number
    colorNo: string
    grams: number
    remark?: string
  }): Promise<boolean> {
    const orderId = Number(context.orderId.value)
    const roundNo = Number(context.roundNo.value)
    if (!orderId || !roundNo || saving.value) return false
    saving.value = true
    try {
      await inkDemandApi.create({
        sourceType: InkDemandSourceEnum.ENGINEERING_SAMPLE.value,
        sourceId: orderId,
        sourceNo: '',
        nature: InkDemandNatureEnum.CONSUME.value,
        requestId: newRequestId(),
        remark: input.remark?.trim() || '',
        lines: [{ colorNo: inkColor(input.colorNo), grams: input.grams }],
        sourceRoundNo: roundNo,
        sourceProcessId: input.processId,
      })
      await load(true)
      ElMessage.success('打样油墨需求已创建')
      return true
    } catch (error: any) {
      ElMessage.error(error?.message || '发起油墨需求失败')
      return false
    } finally {
      saving.value = false
    }
  }

  async function reserve(lineId: number, batchId: number, grams: number): Promise<boolean> {
    if (!lineId || !batchId || !(grams > 0) || saving.value) return false
    saving.value = true
    try {
      await inkDemandApi.reserve(lineId, { batchId, grams, requestId: newRequestId() })
      await load(true)
      ElMessage.success('已预占油墨')
      return true
    } catch (error: any) {
      ElMessage.error(error?.message || '预占失败')
      return false
    } finally {
      saving.value = false
    }
  }

  async function recordUsage(input: {
    processId: number
    lineId: number
    batchId: number
    grams: number
    remark?: string
  }): Promise<boolean> {
    const orderId = Number(context.orderId.value)
    const roundNo = Number(context.roundNo.value)
    if (!orderId || !roundNo || !input.lineId || !input.batchId || !(input.grams > 0) || saving.value)
      return false
    saving.value = true
    try {
      await inkUsageApi.recordSample({
        requestId: newRequestId(),
        sampleOrderId: orderId,
        roundNo,
        processId: input.processId,
        lineId: input.lineId,
        batchId: input.batchId,
        grams: input.grams,
        remark: input.remark?.trim() || '',
      })
      await load(true)
      ElMessage.success('打样用墨已登记')
      return true
    } catch (error: any) {
      ElMessage.error(error?.message || '记用墨失败')
      return false
    } finally {
      saving.value = false
    }
  }

  async function returnUsage(usageId: number, grams: number, remark?: string): Promise<boolean> {
    if (!usageId || !(grams > 0) || saving.value) return false
    saving.value = true
    try {
      await inkUsageApi.returnSample(usageId, {
        requestId: newRequestId(),
        grams,
        remark: remark?.trim() || '',
      })
      await load(true)
      ElMessage.success('退回已登记，原领用记录保留')
      return true
    } catch (error: any) {
      ElMessage.error(error?.message || '退回失败')
      return false
    } finally {
      saving.value = false
    }
  }

  async function closeDemand(demandId: number, reason: string): Promise<boolean> {
    if (!demandId || !reason.trim() || saving.value) return false
    saving.value = true
    try {
      await inkDemandApi.close(demandId, reason.trim())
      await load(true)
      ElMessage.success('需求已关闭，未使用预占已释放')
      return true
    } catch (error: any) {
      ElMessage.error(error?.message || '关闭需求失败')
      return false
    } finally {
      saving.value = false
    }
  }

  return {
    demands,
    usages,
    loading,
    saving,
    load,
    demandFor,
    usagesFor,
    useRowsFor,
    returnRowsFor,
    createDemand,
    reserve,
    recordUsage,
    returnUsage,
    closeDemand,
  }
}
