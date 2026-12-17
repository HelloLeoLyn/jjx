/** Only editable values participate in an edit session or dirty comparison. */
export function materialValues(pc: any): any[] {
  let rows = pc.materialRows
  if (!pc.editing) {
    try { rows = JSON.parse(pc.materials || '[]') } catch { rows = [] }
  }
  if (!Array.isArray(rows)) rows = []
  return (rows || []).filter((m: any) => String(m.name || '').trim()).map((m: any) => {
    const { options, loading, uid, pageNum, total, lastQuery, _matKw, ...value } = m
    return value
  })
}
export function cardDraft(pc: any) {
  return { items: pc.items, category: pc.category, operationRemark: pc.operationRemark, materials: materialValues(pc) }
}
export function planFingerprint(plan: any[], prints: any[]): string {
  return JSON.stringify({ plan: plan.map((pc) => planEditFingerprint(pc)), prints: prints.filter((r) => String(r.printName || '').trim()).map((r) => ({
    filmId: r.filmId, filmStyleJson: r.filmStyleJson, artworkVersionId: r.artworkVersionId, defaultPlateId: r.defaultPlateId, printRequirements: r.printRequirements, processId: r.processId, processOrder: r.processOrder, printName: r.printName, category: r.category, colorNo: r.colorNo,
    colorNoLabel: r.colorNoLabel, inkMaterialId: r.inkMaterialId, inkNo: r.inkNo, screenNo: r.screenNo, materials: r.materials,
  })) })
}
export function createCardEditSessions() {
  const snapshots = new WeakMap<object, any>()
  return {
    begin(pc: any) {
      if (snapshots.has(pc)) return
      snapshots.set(pc, JSON.parse(JSON.stringify({ items: pc.items, category: pc.category, operationRemark: pc.operationRemark, materials: pc.materials, materialRows: pc.materialRows, saveState: pc.saveState })))
    },
    cancel(pc: any) {
      const snapshot = snapshots.get(pc)
      if (snapshot) Object.assign(pc, snapshot)
      pc.editing = false
      snapshots.delete(pc)
    },
    finish(pc: any) {
      const rows = materialValues(pc)
      pc.materials = rows.length ? JSON.stringify(rows) : null
      pc.editing = false
      snapshots.delete(pc)
    },
  }
}

/** 只比较编制值，开始/完成后的执行回写不制造编制脏数据。 */
export function planEditFingerprint(row: any): string {
  if (!row.items) return planFingerprint([], [row])
  return JSON.stringify({ processOrder: row.processOrder, category: row.category, operationRemark: row.operationRemark,
    materials: materialValues(row), items: row.items.map((item: any) => ({
      processId: item.processId, stdProcessId: item.stdProcessId, processName: item.processName,
      indexNumber: item.indexNumber, workInstruction: item.workInstruction,
      dieBindingJson: item.dieBindingJson,
      subProcessRemark: item.subProcessRemark, customProcessParams: item.customProcessParams,
    })) })
}

/** 锁定行使用原始持久化计划字段，避免编辑器补默认值改写历史JSON。 */
export function savedPlanItem(source: any): any {
  if (!source) throw new Error('已执行工序缺少原始计划，请刷新后保存')
  return Object.fromEntries(['processId', 'stdProcessId', 'indexNumber', 'processOrder', 'processCategory',
    'majorCategory', 'customProcessParams', 'artworkVersionId', 'defaultPlateId', 'printRequirements',
    'filmId', 'filmStyleJson', 'dieBindingJson', 'processName', 'materials', 'processNote', 'remark', 'status']
    .map(key => [key, source[key]]))
}
