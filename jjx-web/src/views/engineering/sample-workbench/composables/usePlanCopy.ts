import { isProcessMaterialBom } from './useSampleBom'
import { mergeProcessMaterials } from './sampleProcessGroups'
import { ref, type Ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { sampleOrderApi } from '@/api/sales/sampleOrder'
import { SampleProcessStatusEnum } from '@/enums/sales'
import { normalizeMaterial } from './sampleMaterials'

interface PlanCopyContext {
  orderId: Readonly<Ref<number>>
  readonlyMode: Readonly<Ref<boolean>>
  card: Ref<any>
  planList: Ref<any[]>
  printList: Ref<any[]>
  standaloneMaterials: Ref<any[]>
  planSources?: Ref<any[]>
  allProcesses: Ref<any[]>
  makeCard: (items: any[], extra?: any) => any
  makePrintRow: (src?: any, order?: number) => any
  genUid: () => string
  parseMaterials: (json?: string | null) => any[]
}

/** 历史轮次、其他样品和成品方案复制；仅写入计划草稿。 */
export function usePlanCopy(context: PlanCopyContext) {
  const { orderId, readonlyMode, card, planList, printList, standaloneMaterials, allProcesses, makeCard, makePrintRow, genUid, parseMaterials } = context
  const planSources = context.planSources || ref<any[]>([])
  function recordSource(source: any, overwrite: boolean) {
    if (overwrite) planSources.value = []
    planSources.value.push({ ...source, sourceKey: `copy-${genUid()}`, importedAt: null })
  }
  // 从历史打样复制
  const historyCopyVisible = ref(false)
  // 追加/覆盖（dev-20261012-012：给用户选择，默认追加）
  const copyOverwrite = ref(false)
  const historyOrders = ref<any[]>([])
  const historyLoading = ref(false)
  const historySelected = ref<any>(null)
  const historyCopying = ref(false)
  async function openHistoryCopy() {
    historyCopyVisible.value = true
    historySelected.value = null
    historySelectedRound.value = null
    copyOverwrite.value = false
    historyLoading.value = true
    loadProductPlan()
    try {
      // 2026-08-12 DEV-988：不再限已转量产(7)——查全部样品单（排除当前单），有工序即可复制
      const res: any = await sampleOrderApi.list({})
      historyOrders.value = (res.data || []).filter((o: any) => o.orderId !== orderId.value)
    } catch {
      historyOrders.value = []
    } finally {
      historyLoading.value = false
    }
  }
  // 共用：把「打样工序行形状」的列表应用到当前轮编辑区（追加或覆盖；印刷→印刷表、其余→卡片）
  function applyCopiedRows(list: any[], overwrite = false) {
    const sorted = [...list].sort(
      (a: any, b: any) =>
        (a.processOrder || 999) - (b.processOrder || 999) ||
        (a.processId || 0) - (b.processId || 0)
    )
    // 2026-08-12 DEV-988：拆分印刷(PRINT)与冲型组装(ASSEMBLY)——印刷行进印刷表格
    const printRows = sorted.filter((p: any) => p.majorCategory === 'PRINT')
    const assemblyRows = sorted.filter((p: any) => p.majorCategory !== 'PRINT')
    if (overwrite) {
      planList.value = []
      printList.value = []
    }
    // 按 processOrder 分组为卡片（不覆盖时追加到当前 planList 后面）
    const groups = new Map<number, any[]>()
    for (const p of assemblyRows) {
      const k = p.processOrder || 999
      if (!groups.has(k)) groups.set(k, [])
      groups.get(k)!.push(p)
    }
    let added = 0
    for (const [, rows] of groups) {
      const first = rows[0]
      const enriched = rows.map((r: any) => {
        const src2 = allProcesses.value.find((x) => x.processId === r.stdProcessId)
        return src2
          ? {
              ...r,
              processId: null,
              actualPlateId: null, durationMinutes: null, operator: '',
              executionSnapshot: null,
              startTime: null, endTime: null, status: SampleProcessStatusEnum.TODO.value,
              planSource: undefined, selectedActualDieBindingJson: undefined,
              processType: src2.processType,
              processCategory: src2.processCategory,
              icon: src2.icon,
            }
          : { ...r, processId: null, actualPlateId: null, durationMinutes: null, operator: '', planSource: undefined, selectedActualDieBindingJson: undefined, executionSnapshot: null, startTime: null, endTime: null, status: SampleProcessStatusEnum.TODO.value }
      })
      const pc = makeCard(enriched, {
        processOrder: 0, // 追加，保存时重新编号
        category: first.processCategory || '',
        status: SampleProcessStatusEnum.TODO.value,
        operationRemark: first.remark || '',
        // 打样材料是「卡片级」：卡片材料 = 卡内各行材料的并集（组合卡片需合并子工序材料，dev-20261012-012 修复）
        materials: mergeProcessMaterials(enriched),
      })
      planList.value.push(pc)
      added++
    }
    // 印刷行追加到 printList（参数色号/油墨/网框随行；重置待做状态 + uid 防 key 冲突）
    let addedPrint = 0
    for (const r of printRows) {
      const row = makePrintRow(r, printList.value.length + 1)
      row.processId = null
      row.planSource = undefined
      row.actualPlateId = null
      row.executionSnapshot = undefined
      row.startTime = null
      row.endTime = null
      row.durationMinutes = null
      row.operator = ''
      row.status = SampleProcessStatusEnum.TODO.value
      row.uid = `new-${genUid()}`
      printList.value.push(row)
      addedPrint++
    }
    return { added, addedPrint }
  }

  /**
   * 把源单/源轮的独立BOM材料（sales_sample_bom）带出到当前编辑区（dev-20261015-024）。
   * 与卡片材料一致：覆盖则先清空；追加则按 materialId|name|spec 去重，不重复计量。
   * 返回本次新增行数。
   */
  async function copyStandaloneMaterials(srcOrderId: number, srcRound: number | null, overwrite: boolean): Promise<number> {
    let rows: any[] = []
    try {
      const res: any = await sampleOrderApi.listBom(srcOrderId)
      rows = res.data || []
    } catch (error) {
      throw new Error(error instanceof Error ? error.message : '来源BOM读取失败，未复制方案')
    }
    // 目标轮次：显式给定则按轮次；否则取源单存在的最大轮次（复制其现行计划）
    const rounds = rows.map((r: any) => Number(r.roundNo) || 1)
    const round = srcRound != null ? srcRound : rounds.length ? Math.max(...rounds) : null
    const roundResponse: any = await sampleOrderApi.getRounds(srcOrderId)
    const sourceRound = (roundResponse.data || []).find((r: any) => Number(r.roundNo) === round)
    const metadata = JSON.parse(sourceRound?.planSourceJson || '{}')
    const mapped = rows
      .filter((r: any) => !isProcessMaterialBom(r) && (round == null || (Number(r.roundNo) || 1) === round))
      .map((row: any) => {
        let projectIds: number[] = []
        try {
          const parsed = JSON.parse(row.projectIds || '[]')
          if (Array.isArray(parsed)) projectIds = parsed
        } catch {
          projectIds = []
        }
        return normalizeMaterial({
          name: row.materialName,
          spec: row.specification,
          qty: row.quantity,
          unit: row.unit,
          materialId: row.materialId,
          materialCode: row.materialCode,
          baseQty: row.baseQty,
          moduleQty: row.moduleQty,
          split: row.split,
          projectIds,
          projectInherited: false,
          layerName: row.layerName || '',
          dieBinding: metadata.materialDies?.[String(row.bomId)] ?? null,
        })
      })
    if (overwrite) standaloneMaterials.value = []
    const keyOf = (m: any) => JSON.stringify([m.materialId, m.name, m.spec, m.unit, m.qty, m.baseQty, m.moduleQty, m.split, m.projectIds, m.dieBinding])
    const existing = new Map<string, number>()
    for (const row of standaloneMaterials.value) { const key=keyOf(row); existing.set(key,(existing.get(key)||0)+1) }
    const occurrences = new Map<string, number>()
    let added = 0
    for (const m of mapped) {
      const key=keyOf(m), count=(occurrences.get(key)||0)+1
      occurrences.set(key,count)
      if (count <= (existing.get(key)||0)) continue
      standaloneMaterials.value.push(m); added++
    }
    return added
  }

  async function confirmHistoryCopy() {
    if (readonlyMode.value) return
    const src = historySelected.value
    if (!src) return
    historyCopying.value = true
    try {
      const res = await sampleOrderApi.listProcesses(src.orderId)
      const sourceRows: any[] = res.data || []
      const sourceRound = src.sampleRound || Math.max(1, ...sourceRows.map((row: any) => row.roundNo || 1))
      const list = sourceRows.filter((row: any) => (row.roundNo || sourceRound) === sourceRound)
      if (!list.length) {
        ElMessage.warning('该样品单没有工序计划')
        return
      }
      const addedStandalone = await copyStandaloneMaterials(src.orderId, sourceRound, copyOverwrite.value)
      const { added, addedPrint } = applyCopiedRows(list, copyOverwrite.value)
      recordSource({ type: 'SAMPLE', orderId: src.orderId, roundNo: sourceRound }, copyOverwrite.value)
      historyCopyVisible.value = false
      ElMessage.success(
        `已复制 ${added} 张卡片${addedPrint ? `、${addedPrint} 道印刷工序` : ''}${addedStandalone ? `、独立材料${addedStandalone}项` : ''}（${copyOverwrite.value ? '覆盖' : '追加到现有后'}，保存后生效）`
      )
    } catch (e: any) {
      ElMessage.error(e?.message || '复制失败')
    } finally {
      historyCopying.value = false
    }
  }

  // 复制本单指定历史轮工艺（同单多轮：Round N→任意历史轮，客户退回重做场景；追加到当前轮编辑区，保存后生效，DEV-20260905-007）
  const copyPrevLoading = ref(false)
  const historySelectedRound = ref<any>(null)
  async function copyRoundFrom(roundNo: number) {
    if (readonlyMode.value) return
    if (!roundNo || roundNo <= 0) return
    copyPrevLoading.value = true
    try {
      const res: any = await sampleOrderApi.listProcesses(orderId.value, roundNo)
      const list: any[] = res.data || []
      if (!list.length) {
        ElMessage.warning(`Round ${roundNo} 没有工序计划，无法复制`)
        return
      }
      // 与跨单复制同语义：PRINT→印刷表，其余→按 processOrder 分组为卡片
      const addedStandalone = await copyStandaloneMaterials(orderId.value, roundNo, copyOverwrite.value)
      const { added, addedPrint } = applyCopiedRows(list, copyOverwrite.value)
      recordSource({ type: 'SAMPLE', orderId: orderId.value, roundNo }, copyOverwrite.value)
      ElMessage.success(
        `已从 Round ${roundNo} 复制 ${added} 张卡片${addedPrint ? `、${addedPrint} 道印刷工序` : ''}${addedStandalone ? `、独立材料${addedStandalone}项` : ''}（${copyOverwrite.value ? '覆盖' : '追加到当前轮'}，保存后生效）`
      )
      historyCopyVisible.value = false
    } catch (e: any) {
      ElMessage.error(e?.message || '复制失败')
    } finally {
      copyPrevLoading.value = false
    }
  }

  // 快捷入口：复制上一轮（同单 Round N→N+1）
  async function copyPreviousRound() {
    const cur = card.value?.sampleRound || 1
    if (cur <= 1) return
    await copyRoundFrom(cur - 1)
  }

  // ===== 复制打样方案：来源3「成品方案」（只读带出，dev-20261012-012）=====
  const productPlan = ref<any>(null)
  const productPlanLoading = ref(false)
  const productPlanCopying = ref(false)
  async function loadProductPlan() {
    if (!orderId.value) return
    productPlanLoading.value = true
    try {
      const res: any = await sampleOrderApi.getProductPlan(orderId.value)
      productPlan.value = res?.data || null
    } catch {
      productPlan.value = null
    } finally {
      productPlanLoading.value = false
    }
  }
  async function confirmProductPlanCopy() {
    if (readonlyMode.value) return
    const pp: any = productPlan.value
    if (!pp?.eligible) return
    const source = JSON.parse(pp.sourceJson)
    const list: any[] = (pp.rows || []).map((r: any) => ({ ...r }))
    if (!list.length) {
      ElMessage.warning('成品方案没有可带出的工序')
      return
    }
    // 材料以 BOM 为准整份带出（dev-20261102-004）：能挂工序的随行挂上，挂不上的放进「独立材料」，不再暂挂首道工序。
    const unlinked: any[] = pp.unlinkedMaterials || []
    const pendingUnlinked = unlinked.filter((m: any) => !m.isCommon) // 未挂工序（待分配）
    const commonMats = unlinked.filter((m: any) => !!m.isCommon) // 整单通用
    let unlinkedNote = ''
    if (copyOverwrite.value) standaloneMaterials.value = []
    if (unlinked.length) {
      const add = unlinked.map((m: any) => ({
        name: m.name,
        spec: m.spec || '',
        unit: m.unit || 'PCS',
        qty: m.qty ?? 1,
        baseQty: m.baseQty ?? null,
        moduleQty: m.moduleQty ?? null,
        split: m.split,
        materialId: m.materialId,
        materialCode: m.materialCode || '',
        layerName: m.layerName || '',
        dieBinding: m.dieBinding ?? null,
        // 项目：接口给了 projectIds 就用它；否则用 BOM 行的 processId 落成单项目（dev-20261104-001）
        projectIds:
          Array.isArray(m.projectIds) && m.projectIds.length
            ? m.projectIds
            : m.processId != null
              ? [Number(m.processId)]
              : [],
        projectInherited: false,
      }))
      standaloneMaterials.value = [...standaloneMaterials.value, ...add]
      const parts: string[] = []
      if (pendingUnlinked.length) {
        parts.push(
          `${pendingUnlinked.length} 条未挂工序材料（${pendingUnlinked.map((m: any) => m.name).join('、')}）`,
        )
      }
      if (commonMats.length) {
        parts.push(`${commonMats.length} 条整单通用材料（${commonMats.map((m: any) => m.name).join('、')}）`)
      }
      if (parts.length) unlinkedNote = `${parts.join('；')}已放入「独立材料」，请按需分配到工序`
    }
    productPlanCopying.value = true
    try {
      const { added, addedPrint } = applyCopiedRows(list, copyOverwrite.value)
      recordSource(source, copyOverwrite.value)
      historyCopyVisible.value = false
      if (unlinkedNote) {
        const hasPending = pendingUnlinked.length > 0
        ElMessageBox.alert(
          `${unlinkedNote.replace(/^；/, '')}`,
          hasPending ? '材料未挂工序提示' : '整单通用材料提示',
          {
            confirmButtonText: '知道了',
            type: hasPending ? 'warning' : 'info',
          },
        ).catch(() => {})
      }
      ElMessage.success(
        `已带出 ${added} 张卡片${addedPrint ? `、${addedPrint} 道印刷工序` : ''}（${copyOverwrite.value ? '覆盖' : '追加到现有后'}，保存后生效；产品后续升版不会自动同步）`
      )
    } finally {
      productPlanCopying.value = false
    }
  }


  return { historyCopyVisible, copyOverwrite, historyOrders, historyLoading, historySelected, historyCopying, openHistoryCopy, confirmHistoryCopy, copyPrevLoading, historySelectedRound, copyRoundFrom, copyPreviousRound, productPlan, productPlanLoading, productPlanCopying, loadProductPlan, confirmProductPlanCopy }
}
