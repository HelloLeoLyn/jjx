import request from '@/utils/request'
import type { InkBatch } from '@/api/engineering/inkBatch'
import { ElMessageBox } from 'element-plus'

export interface WorkSpecListStatus {
  productId: number
  preparedById?: number | null
  preparedByName?: string | null
  finalizedVersionId?: number | null
  pendingVersionId?: number | null
  pendingVersionNo?: string | null
  latestVersionId?: number | null
  latestVersionNo?: string | null
  latestPublishedAt?: string | null
  /** 已发布版本总数（status=PUBLISHED、deleted=0）。 */
  versionCount: number
  hasUnpublishedChanges: boolean
}
export interface WorkSpecChangeSource {
  id: number
  date: string
  text: string
  label: string
}
export interface PrintRemarkHistory {
  id: number
  operatorName: string
  changedAt: string
  fields: { field: string; label: string; before: string; after: string }[]
}
export interface WorkSpecChange {
  date?: string | null
  text: string
  color: string
  print: boolean
  reason: string
  sourceLogIds: number[]
  sources?: WorkSpecChangeSource[]
}
export interface ColorCheckItemValue {
  result: string
  reason: string
  by?: string
  at?: string
}
export interface ColorCheck {
  items: Record<string, ColorCheckItemValue>
  updatedBy?: string
  updatedAt?: string
}
export type DieLocationMap = Record<string, string>
/** 项目材料关联的刀模（任务码 dev-20261205-019）：编号/名称/位置随规范存，不依赖台账实时值。 */
export interface DieRef {
  dieId: number
  dieNo: string
  dieName?: string
  location?: string
}
export type DieRefMap = Record<string, DieRef>
export interface WorkSpecAttachment {
  attachmentId: number
  documentType: string
  displayName?: string | null
  remark?: string | null
  print?: boolean
  sortOrder?: number
  sha256?: string | null
}
export interface WorkSpecDraftFile extends WorkSpecAttachment {
  refId: number
  fileName: string
  fileType?: string
  fileSize?: number
}
export interface ProjectMaterial {
  materialId?: number
  materialCode: string
  materialName: string
  processId?: number
  processName: string
  specification: string
  params?: string
  quantity: number
  unit: string
  dieLocation: string
  sortOrder: number
  moduleQty?: number
  baseQty?: number
  split?: string
  widthMm?: number
  lengthMm?: number
  icon?: string
  sourceBom?: Record<string, string>
}
export interface ProjectMaterialGroup {
  groupKey: string
  processId?: number
  projectName: string
  projectIcon: string
  groupNo: number
  materials: Omit<ProjectMaterial, 'processId' | 'processName' | 'icon'>[]
}
/** 兼容历史平铺输入；只按连续项目归组，不改原对象。 */
export function nestProjectMaterials(
  rows: (ProjectMaterial | ProjectMaterialGroup)[]
): ProjectMaterialGroup[] {
  const groups: ProjectMaterialGroup[] = []
  const counts = new Map<string, number>()
  let previous = ''
  let active: ProjectMaterialGroup | undefined
  for (const row of rows) {
    const nested = 'materials' in row
    const name = nested ? row.projectName : row.processName
    const key = `${row.processId ?? ''}|${name || ''}`
    if (!active || !name || key !== previous) {
      const groupNo = (counts.get(key) || 0) + 1
      counts.set(key, groupNo)
      active = {
        groupKey: `${key}|${groupNo}`,
        processId: row.processId,
        projectName: name || '',
        projectIcon: (nested ? row.projectIcon : row.icon) || '',
        groupNo,
        materials: [],
      }
      groups.push(active)
    }
    const copyMaterial = ({ processId, processName, icon, ...material }: ProjectMaterial) => ({
      ...material,
      sourceBom: material.sourceBom && { ...material.sourceBom },
    })
    if (nested) {
      active!.materials.push(
        ...row.materials.map((material) => copyMaterial(material as ProjectMaterial))
      )
    } else active!.materials.push(copyMaterial(row))
    previous = key
  }
  return groups
}
export function flattenProjectMaterials(groups: ProjectMaterialGroup[]): ProjectMaterial[] {
  return groups.flatMap((group) =>
    group.materials.map((material) => ({
      ...material,
      processId: group.processId,
      processName: group.projectName,
      icon: group.projectIcon,
    }))
  )
}
export interface ProjectMaterialsCheck {
  errors: string[]
  warnings: string[]
  token?: string
  bomSources?: Record<string, string>[]
}
export interface ProductWorkSpec {
  inkBatches?: InkBatch[]
  inkWarnings?: string[]
  projectMaterials?: ProjectMaterialGroup[]
  projectMaterialsAcknowledgement?: string
  projectMaterialsCheck?: ProjectMaterialsCheck
  draftManaged?: boolean
  draftAttachments?: WorkSpecAttachment[]
  draftFiles?: WorkSpecDraftFile[]
  preparedById?: number
  preparedByName?: string
  basedOnVersionId?: number
  finalizedVersionId?: number
  finalizedFromRevision?: string
  /** 两步审核（任务码 dev-20261205-014）：待审核版本与驳回信息由服务端维护，保存草稿时不回传。 */
  pendingVersionId?: number
  pendingVersionNo?: string
  rejectReason?: string
  rejectedVersionNo?: string
  rejectedAt?: string
  revision: string
  sourceRevision: string
  emboss: Record<string, string>
  engineeringRequirements: string
  requirementsColor: string
  /** 刀模位置：key = 材料编码|层|工序（dev-20261011-039）。 */
  dieLocation: DieLocationMap
  /** 旧版多行文本（迁移前保留，保存时不丢）。 */
  dieLocationText?: string
  /** 项目材料分组的默认刀模：groupKey → 刀模。 */
  dieRefs?: DieRefMap
  /** 行级单独指定：dieLocationKey → 刀模；未指定时跟随分组默认值。 */
  dieRowRefs?: DieRefMap
  /** 页签“不适用”标记（任务码 dev-20261207-008）：customer/spec/atlas → 标记人/时间。 */
  notApplicable?: Record<string, { by?: string; at?: string }>
  /** 客供资料定版打印选择（附件 id）；缺省=未勾选。 */
  customerPrintAttachmentIds?: number[]
  /** 草稿/版本号（客供上传来源单号用）。 */
  versionNo?: string
  specVersionNo?: string
  structureFileId: number | null
  changes: WorkSpecChange[]
  printRemarks: Record<string, string>
  colorCheck: ColorCheck
  issueUnit: string
  issueDate: string | null
  approved: boolean
  confirmedBy?: string
  confirmedAt?: string
}
export const embossFields = [
  { key: 'setupHeight', label: '凹凸调机高度', unit: 'mm' },
  { key: 'requiredHeight', label: '凹凸要求高度', unit: 'mm' },
  { key: 'upperTemperature', label: '凹凸上模温度', unit: '℃' },
  { key: 'lowerTemperature', label: '凹凸下模温度', unit: '℃' },
  { key: 'pressTime', label: '凹凸下压时间', unit: 's' },
  { key: 'holdTime', label: '凹凸保持时间', unit: 's' },
] as const
export const workSpecColors = [
  { value: '#252525', label: '黑色' },
  { value: '#ed00df', label: '品红' },
  { value: '#e53935', label: '红色' },
  { value: '#1565c0', label: '蓝色' },
]
export function normalizeColorCheck(value?: Partial<ColorCheck> | null): ColorCheck {
  const items: Record<string, ColorCheckItemValue> = {}
  for (const [key, item] of Object.entries(value?.items || {})) {
    if (!item) continue
    items[key] = { result: item.result || '', reason: item.reason || '', by: item.by, at: item.at }
  }
  return { items, updatedBy: value?.updatedBy, updatedAt: value?.updatedAt }
}
function dieLocationMap(value: unknown): DieLocationMap {
  if (!value || typeof value !== 'object') return {}
  return Object.fromEntries(
    Object.entries(value as Record<string, unknown>).map(([key, item]) => [
      key,
      item == null ? '' : String(item),
    ])
  )
}
export function normalizeWorkSpec(
  value: Omit<Partial<ProductWorkSpec>, 'projectMaterials'> & {
    projectMaterials?: (ProjectMaterial | ProjectMaterialGroup)[]
  } = {}
): ProductWorkSpec {
  return {
    projectMaterials: value.projectMaterials && nestProjectMaterials(value.projectMaterials),
    inkBatches: value.inkBatches?.map(record => ({ ...record, materials: record.materials.map(item => ({ ...item })) })),
    inkWarnings: value.inkWarnings,
    projectMaterialsCheck: value.projectMaterialsCheck,
    projectMaterialsAcknowledgement: value.projectMaterialsAcknowledgement,
    draftManaged: value.draftManaged,
    draftAttachments: value.draftAttachments?.map((file) => ({ ...file })),
    draftFiles: value.draftFiles?.map((file) => ({ ...file })),
    preparedById: value.preparedById,
    preparedByName: value.preparedByName,
    basedOnVersionId: value.basedOnVersionId,
    finalizedVersionId: value.finalizedVersionId,
    finalizedFromRevision: value.finalizedFromRevision,
    pendingVersionId: value.pendingVersionId,
    pendingVersionNo: value.pendingVersionNo,
    rejectReason: value.rejectReason,
    rejectedVersionNo: value.rejectedVersionNo,
    rejectedAt: value.rejectedAt,
    revision: value.revision || '',
    sourceRevision: value.sourceRevision || '',
    emboss: Object.fromEntries(
      Object.entries(value.emboss || {}).map(([key, item]) => [key, item ?? ''])
    ),
    engineeringRequirements: value.engineeringRequirements || '',
    requirementsColor: value.requirementsColor || '#ed00df',
    dieLocation: dieLocationMap(value.dieLocation),
    dieRefs: value.dieRefs ? { ...value.dieRefs } : {},
    dieRowRefs: value.dieRowRefs ? { ...value.dieRowRefs } : {},
    notApplicable: value.notApplicable ? { ...value.notApplicable } : {},
    dieLocationText: typeof value.dieLocation === 'string' ? value.dieLocation : '',
    structureFileId: value.structureFileId ?? null,
    printRemarks: { ...(value.printRemarks || {}) },
    colorCheck: normalizeColorCheck(value.colorCheck),
    customerPrintAttachmentIds: value.customerPrintAttachmentIds
      ? [...value.customerPrintAttachmentIds]
      : undefined,
    changes: (value.changes || []).map((row) => ({
      date: row.date || null,
      text: row.text || '',
      color: row.color || '#ed00df',
      print: row.print !== false,
      reason: row.reason || '',
      sourceLogIds: row.sourceLogIds || [],
      sources: row.sources || [],
    })),
    issueUnit: value.issueUnit ?? '工程部',
    issueDate: value.issueDate || null,
    approved: value.approved === true,
    confirmedBy: value.confirmedBy,
    confirmedAt: value.confirmedAt,
  }
}
export function workSpecContent(value: ProductWorkSpec) {
  const {
    inkWarnings,
    revision,
    sourceRevision,
    approved,
    confirmedBy,
    confirmedAt,
    printRemarks,
    colorCheck,
    dieLocationText,
    draftManaged,
    draftAttachments,
    draftFiles,
    preparedById,
    preparedByName,
    basedOnVersionId,
    finalizedVersionId,
    finalizedFromRevision,
    pendingVersionId,
    pendingVersionNo,
    rejectReason,
    rejectedVersionNo,
    rejectedAt,
    projectMaterialsCheck,
    projectMaterialsAcknowledgement,
    ...content
  } = value
  return {
    ...content,
    projectMaterials: content.projectMaterials && nestProjectMaterials(content.projectMaterials),
    structureFileId: value.structureFileId || null,
    issueDate: value.issueDate || null,
    dieLocation: Object.keys(value.dieLocation || {}).length
      ? value.dieLocation
      : dieLocationText || {},
    changes: value.changes.map(({ sources, ...change }) => ({
      ...change,
      date: change.date || null,
    })),
    emboss: Object.fromEntries(
      embossFields
        .map((field) => [field.key, (value.emboss[field.key] || '').trim()])
        .filter(([, item]) => item)
    ),
  }
}
export async function checkProjectMaterialsBeforeSave(id: number, value: ProductWorkSpec) {
  if (!value.projectMaterials) return
  const response = await request.post('/product/' + id + '/work-spec/project-materials/check', {
    projectMaterials: value.projectMaterials,
  })
  const check = response.data as ProjectMaterialsCheck
  if (check.errors.length) throw new Error(check.errors.join('；'))
  value.projectMaterialsAcknowledgement = undefined
  if (check.warnings.length) {
    await ElMessageBox.confirm(check.warnings.join('；'), '项目材料差异提醒', {
      type: 'warning',
      confirmButtonText: '确认继续',
    })
    value.projectMaterialsAcknowledgement = check.token
  }
}
export async function acknowledgeProjectMaterials(
  id: number,
  value: ProductWorkSpec,
  action: '打印' | '定版'
) {
  const check = value.projectMaterialsCheck
  if (check?.errors.length) throw new Error(check.errors.join('；'))
  if (!check?.warnings.length) return value
  await ElMessageBox.confirm(check.warnings.join('；'), '项目材料差异提醒', {
    type: 'warning',
    confirmButtonText: '确认继续',
  })
  const response = await request.post(
    '/product/' + id + '/work-spec/project-materials/acknowledge',
    {
      revision: value.revision,
      token: check.token,
      action,
    }
  )
  return normalizeWorkSpec(response.data)
}
export const productWorkSpecApi = {
  saveDraft: (
    id: number,
    value: {
      revision: string
      preparedById?: number
      spec?: ReturnType<typeof workSpecContent>
      attachments: WorkSpecAttachment[]
      /** 图片库维护（engineering:drawing:edit）：只提交附件清单，后端按该标记放宽负责人校验。 */
      imageMaintenance?: boolean
    }
  ) => {
    return (async () => {
      if (!value.spec) {
        const current = normalizeWorkSpec((await productWorkSpecApi.get(id)).data)
        if (current.projectMaterials) value.spec = workSpecContent(current)
      }
      if (value.spec) await checkProjectMaterialsBeforeSave(id, value.spec as ProductWorkSpec)
      return request.put('/product/' + id + '/work-spec/draft', value)
    })()
  },
  upgradeDraft: (id: number, revision: string, baseVersionId: number) =>
    request.post('/product/' + id + '/work-spec/draft/from-version', { revision, baseVersionId }),
  /** 放弃草稿：删除 DRAFT 版本行，已发布版本不动（dev-20261210-003）。 */
  discardDraft: (id: number) => request.delete('/product/' + id + '/work-spec/draft'),
  responsibleUsers: (id: number) => request.get('/product/' + id + '/work-spec/responsible-users'),
  history: (id: number, before?: number) =>
    request.get('/product/' + id + '/work-spec/history', { params: { before } }),
  get: (id: number) => request.get('/product/' + id + '/work-spec'),
  frameLocations: (id: number, frameNos: string[]) =>
    request.get('/product/' + id + '/work-spec/frame-locations', { params: { frameNos: frameNos.join(',') } }),
  save: async (id: number, value: ProductWorkSpec) => {
    await checkProjectMaterialsBeforeSave(id, value)
    return request.put('/product/' + id + '/work-spec', {
      ...workSpecContent(value),
      revision: value.revision,
      projectMaterialsAcknowledgement: value.projectMaterialsAcknowledgement,
    })
  },
  confirm: (id: number, revision: string, sourceRevision: string) =>
    request.post('/product/' + id + '/work-spec/confirm', { revision, sourceRevision }),
  changeSources: (id: number, before?: number) =>
    request.get('/product/' + id + '/work-spec/change-sources', { params: { before } }),
  savePrintRemarks: (id: number, revision: string, remarks: Record<string, string>) =>
    request.put('/product/' + id + '/work-spec/print-remarks', { revision, remarks }),
  printRemarksHistory: (id: number, before?: number) =>
    request.get('/product/' + id + '/work-spec/print-remarks/history', { params: { before } }),
  saveColorCheck: (id: number, revision: string, items: Record<string, ColorCheckItemValue>) =>
    request.put('/product/' + id + '/work-spec/color-check', { revision, items }),
  saveCustomerPrint: (id: number, revision: string, attachmentIds: number[]) =>
    request.put('/product/' + id + '/work-spec/customer-print', { revision, attachmentIds }),
  // 提交定版（任务码 dev-20261205-014）：生成待审核版本，审核通过才生效。
  submitVersion: (id: number, changeSummary: string, revision: string) =>
    request.post('/product/' + id + '/work-spec/submit', null, {
      params: { changeSummary, revision },
    }),
  // 提交前检查：阻断项 + 本次依据摘要（服务端口径）。
  precheckSubmit: (id: number) => request.get('/product/' + id + '/work-spec/precheck'),
  // 版本快照就绪（dev-20261210-026）：版本视图页签圆点按该版快照判定，不读当前草稿。
  versionReadiness: (versionId: number) =>
    request.get('/product/work-spec/versions/' + versionId + '/readiness'),
  // 审核通过 / 驳回：仅 engineering:review / product:review / admin 角色可用。
  approveVersion: (versionId: number) =>
    request.post('/product/work-spec/versions/' + versionId + '/approve'),
  rejectVersion: (versionId: number, reason: string) =>
    request.post('/product/work-spec/versions/' + versionId + '/reject', null, {
      params: { reason },
    }),
  listVersions: (id: number) => request.get('/product/' + id + '/work-spec/versions'),
  getVersion: (versionId: number) => request.get('/product/work-spec/versions/' + versionId),
  versionDiff: (versionId: number) =>
    request.get('/product/work-spec/versions/' + versionId + '/diff'),
  // 列表用：批量查最新发布版本、已发布版本数 + 有无未发布改动（任务码 dev-20261215-001）
  batchStatus: (productIds: number[]) =>
    request.get<{ data: WorkSpecListStatus[] }>('/product/work-spec/status', {
      params: { productIds: productIds.join(',') },
    }),
  /**
   * 列表筛选分页（任务码 dev-20261205-013）：制定状态/负责人/客户在后端过滤并分页。
   * 响应 { records, total, owners }；产品分页 /product/page 的语义不变。
   */
  filterPage: (params: {
    status?: string
    preparedById?: number
    mine?: boolean
    customerId?: number
    productCode?: string
    productName?: string
    pageNum: number
    pageSize: number
  }) => request.get('/product/work-spec/filter-page', { params }),
  /** 显式制定规范（dev-20261020-016/017）：无负责人时原子占用，返回最新工作态。 */
  claimWorkSpec: (id: number) => request.post('/product/' + id + '/work-spec/claim'),
  /** 转交/改派制定负责人（dev-20261020-016/018）：需当前 revision 与显式确认。 */
  transferWorkSpec: (
    id: number,
    body: { revision: string; preparedById: number; ownerTransferConfirmed: true }
  ) => request.post('/product/' + id + '/work-spec/transfer', body),
  // 任意两个已发布版本比较（dev-20261011-028）
  compareVersions: (versionA: number, versionB: number) =>
    request.get('/product/work-spec/compare', { params: { versionA, versionB } }),
  // 停用 / 恢复发布版本（不硬删；dev-20261011-033）
  retireVersion: (versionId: number) =>
    request.post('/product/work-spec/versions/' + versionId + '/retire'),
  restoreVersion: (versionId: number) =>
    request.post('/product/work-spec/versions/' + versionId + '/restore'),
}
