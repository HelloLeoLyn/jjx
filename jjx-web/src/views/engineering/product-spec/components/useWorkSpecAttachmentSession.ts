import {
  computed,
  h,
  inject,
  onBeforeUnmount,
  provide,
  reactive,
  ref,
  watch,
  type InjectionKey,
  type Ref,
} from 'vue'
import { useAttachmentSession, productOwnership } from '@/composables/useAttachmentSession'
import {
  normalizeWorkSpec,
  productWorkSpecApi,
  workSpecContent,
  type ProductWorkSpec,
  type WorkSpecAttachment,
} from '@/api/product/workSpec'
import { ElMessageBox, ElSelect, ElOption } from 'element-plus'
import { WorkSpecDraftState } from '@/enums/product/workSpec'
import { specStateTagType } from '@/utils/workSpecStateColor'
import request from '@/utils/request'
import { useUserStore } from '@/store/modules/user'
import {
  typeBelongsToCategory,
  useAttachmentDocTypes,
} from '@/components/attachment/useAttachmentDocTypes'
import { detectFileKind } from './versionDocset'
import type { PendingEntry } from '@/composables/useAttachmentRefs'
import { attachmentRefApi, type AttachmentRefItem } from '@/api/system/attachmentRef'

const key: InjectionKey<WorkSpecDraftSession> = Symbol('work-spec-draft')
export type WorkSpecDraftSession = ReturnType<typeof createWorkSpecAttachmentSession>

/** 保存前汇总校验最多逐个列出的文件名；其余只报数量（dev-20261020-025）。 */
export const WORK_SPEC_ATTACHMENT_NAME_LIMIT = 5
export function workSpecAttachmentName(file: {
  displayName?: string | null
  fileName?: string
  attachmentId: number
}): string {
  return file.displayName || file.fileName || String(file.attachmentId)
}
export function workSpecAttachmentNames(names: string[]): string {
  const head = names.slice(0, WORK_SPEC_ATTACHMENT_NAME_LIMIT).join('、')
  return names.length > WORK_SPEC_ATTACHMENT_NAME_LIMIT
    ? `${head} 等 ${names.length - WORK_SPEC_ATTACHMENT_NAME_LIMIT} 个`
    : head
}
export interface WorkSpecSaveCheck {
  ok: boolean
  message: string
}

/** 会话选项：图片库维护用 engineering:drawing:edit 且只提交附件清单（dev-20261205-020）。 */
export interface WorkSpecSessionOptions {
  /** 可编辑权限点；默认作业规范的 engineering:work-spec:edit。 */
  editPerm?: string
  /** 图片库维护：不要求是制定负责人，保存只提交附件清单。 */
  imageMaintenance?: boolean
}

/** 每个产品容器一份会话；正文、结构图和图集共享完整草稿保存边界。 */
export function useWorkSpecAttachmentSession(
  productId: Ref<number>,
  productCode: Ref<string>,
  options: WorkSpecSessionOptions = {}
) {
  // 图片库维护是独立入口，既不继承也不占用作业规范容器的共享会话。
  const standalone = !!(options.editPerm || options.imageMaintenance)
  const inherited = standalone ? undefined : inject(key, undefined)
  if (inherited) return inherited
  const draft = createWorkSpecAttachmentSession(productId, productCode, options)
  if (!standalone) provide(key, draft)
  return draft
}

export function createWorkSpecAttachmentSession(
  productId: Ref<number>,
  productCode: Ref<string>,
  options: WorkSpecSessionOptions = {}
) {
  const imageMaintenance = options.imageMaintenance === true
  const spec = ref<ProductWorkSpec>(normalizeWorkSpec())
  const user = useUserStore()
  const loading = ref(false)
  const saving = ref(false)
  const confirming = ref(false)
  const error = ref('')
  const ready = ref(false)
  const conflict = ref(false)
  const recovered = ref(0)
  const recoveryContent = ref<(attempt?: ProductWorkSpec) => ProductWorkSpec | undefined>()
  let failedContent: ProductWorkSpec | undefined
  const baseline = ref('')
  const owner = computed(() => spec.value.preparedById)
  const prints = reactive<Record<number, boolean>>({})
  const ranks = reactive<Record<number, number>>({})
  const removed = ref<number[]>([])
  let generation = 0
  const session = useAttachmentSession({
    sourceType: 'work_spec',
    sourceId: productId,
    rowLevel: true,
    autoLoad: false,
    editPerm: options.editPerm || 'engineering:work-spec:edit',
    viewPerm: 'product:view',
    locked: computed(() => loading.value || saving.value || confirming.value || !ready.value),
  })
  // 状态由定版标记和负责人派生，复用既有版本枚举之外不引入状态码。
  const finalized = computed(() => !!spec.value.finalizedVersionId)
  /** 两步审核（任务码 dev-20261205-014）：已提交待审核期间草稿只读。 */
  const pending = computed(() => !!spec.value.pendingVersionId)
  const isOwner = computed(
    () => !!spec.value.preparedById && spec.value.preparedById === user.userId
  )
  // 图片库维护：engineering:drawing:edit 即可改附件，不要求是制定负责人（dev-20261205-020）。
  const canWrite = computed(() =>
    imageMaintenance
      ? !finalized.value && !pending.value
      : isOwner.value && !finalized.value && !pending.value
  )
  /** 已定版后允许负责人或工程主管升级新草稿；升级后仍由负责人继续编辑。 */
  const canUpgrade = computed(
    () =>
      ready.value &&
      finalized.value &&
      !pending.value &&
      (isOwner.value ||
        (user.hasPermission('engineering:work-spec:edit') &&
          (user.roles.includes('engineering:all') ||
            user.roles.includes('admin') ||
            user.permissions.includes('*') ||
            user.permissions.includes('*:*:*'))))
  )
  const canClaim = computed(
    () =>
      ready.value &&
      !spec.value.preparedById &&
      !finalized.value &&
      !pending.value &&
      user.hasPermission('engineering:work-spec:edit')
  )
  const canTransfer = computed(
    () =>
      ready.value &&
      !!spec.value.preparedById &&
      !finalized.value &&
      user.hasPermission('engineering:work-spec:edit') &&
      (isOwner.value ||
        user.roles.includes('admin') ||
        user.roles.includes('engineering:all') ||
        user.permissions.includes('*') ||
        user.permissions.includes('*:*:*'))
  )
  const transferLabel = computed(() => (isOwner.value ? '转交' : '改派'))
  const draftState = computed(() =>
    finalized.value
      ? WorkSpecDraftState.FINALIZED
      : pending.value
        ? WorkSpecDraftState.PENDING_REVIEW
        : spec.value.preparedById
          ? WorkSpecDraftState.PREPARING
          : WorkSpecDraftState.UNPREPARED
  )
  const stateLabel = computed(() => WorkSpecDraftState.getLabel(draftState.value.value))
  const stateTagType = computed(() => specStateTagType(draftState.value.value))
  const ownerLabel = computed(() => spec.value.preparedByName || '未指定')
  const readOnlyReason = computed(() =>
    pending.value
      ? `已提交定版${spec.value.pendingVersionNo ? ' ' + spec.value.pendingVersionNo : ''}，审核通过前不能修改；被驳回后可继续编辑`
      : finalized.value
      ? '作业规范已定版，请升级新版本后修改'
      : !spec.value.preparedById
        ? '作业规范待制定，需先由有作业规范编辑权限的同事制定规范'
        : imageMaintenance || isOwner.value
          ? ''
          : `当前由 ${ownerLabel.value} 制定，你只能查看`
  )
  // 只读锁同样作用于附件管理区：非负责人看得到清单，但不能上传/移除/排序/改元数据。
  const baseCanEdit = session.canEdit
  session.canEdit = computed(() => baseCanEdit.value && canWrite.value)
  // 来源切换时公共store会刷新通用引用；业务清单单独由work-spec响应接管，避免混入其它产品资料。
  const selectedRefs = ref<AttachmentRefItem[]>([])
  session.refs = selectedRefs
  session.refRows = computed(() => selectedRefs.value)
  const ownership = computed(() =>
    productOwnership({
      rowKey: String(productId.value),
      productId: productId.value,
      productCode: productCode.value,
    })
  )
  const docTypes = useAttachmentDocTypes(session.documentTypes, () => 'work_spec')
  // 三级树（dev-20261211-019）：按祖先链判定，ENGINEERING_DOC → 分组 → 叶子都算工程资料，分组本身不可选。
  const engineeringTypes = computed(() =>
    docTypes.selectableTypes.value.filter((type) =>
      typeBelongsToCategory(session.documentTypes.value, type.code, 'ENGINEERING_DOC', {
        leafOnly: true,
      })
    )
  )
  session.loadDocumentTypes = async () => {
    const response = await attachmentRefApi.documentTypes()
    if (!Array.isArray(response.data) || !response.data.length)
      throw new Error('工程资料字典不可用，请稍后重试，改动已保留')
    session.documentTypes.value = response.data
    // 只保留 ENGINEERING_DOC 及其全部后代（分组 + 叶子）；停用项仍保留用于显式识别失效类型。
    session.documentTypes.value = session.documentTypes.value.filter(
      (type) =>
        type.code === 'ENGINEERING_DOC' ||
        typeBelongsToCategory(session.documentTypes.value, type.code, 'ENGINEERING_DOC'),
    )
    return session.documentTypes.value
  }
  // 通用移除入口只暂存；唯一落库入口是saveDraft的完整清单，不能立即调用通用unbind。
  session.unbind = async (refId) => {
    if (!session.canEdit.value) throw new Error('当前草稿不可编辑')
    const row = session.refs.value.find((file) => file.id === refId)
    if (!row) return
    removed.value.push(row.attachmentId)
    session.refs.value = session.refs.value.filter((file) => file.id !== refId)
    session.clearEdit(refId)
  }
  const setEdit = session.setEdit
  session.setEdit = (refId, patch) => {
    setEdit(refId, patch)
    if ('sortOrder' in patch) {
      const row = session.refs.value.find((file) => file.id === refId)
      if (row) delete ranks[row.attachmentId]
    }
  }
  const files = computed(() =>
    [
      ...session.refs.value.map((row) => ({
        attachmentId: row.attachmentId,
        documentType: session.effectiveDocumentType(row.id, row.documentType),
        displayName: row.displayName,
        remark: Object.prototype.hasOwnProperty.call(session.editOf(row.id) || {}, 'remark')
          ? session.editOf(row.id)?.remark
          : row.remark,
        sortOrder:
          ranks[row.attachmentId] ?? session.editOf(row.id)?.sortOrder ?? row.sortOrder ?? 0,
        fileName: row.fileName || '',
        fileType: row.fileType || '',
        fileSize: row.fileSize,
        sha256: row.sha256,
        print:
          prints[row.attachmentId] ??
          detectFileKind(row.fileName || '', row.fileType || '') !== 'other',
      })),
      ...session.pending.value.map((row, index) => ({
        attachmentId: row.attachmentId,
        documentType: row.documentType || '',
        displayName: row.displayName,
        remark: undefined,
        sortOrder: ranks[row.attachmentId] ?? session.refs.value.length + index,
        fileName: row.fileName,
        fileSize: row.fileSize,
        sha256: row.sha256,
        fileType: '',
        print: prints[row.attachmentId] ?? detectFileKind(row.fileName) !== 'other',
      })),
    ].sort((a, b) => a.sortOrder - b.sortOrder)
  )
  const manifest = computed<WorkSpecAttachment[]>(() =>
    files.value.map(({ attachmentId, documentType, displayName, remark, print }) => ({
      attachmentId,
      documentType,
      displayName,
      remark,
      print,
    }))
  )
  const signature = () => JSON.stringify({ owner: owner.value, files: manifest.value })
  const dirty = computed(() => ready.value && signature() !== baseline.value)
  const busy = computed(
    () => loading.value || saving.value || confirming.value || session.uploading.value
  )

  /**
   * 保存前汇总校验：附件二级类型缺失、类型已停用/非 ENGINEERING_DOC、上传未完成/尚未绑定，
   * 一次性列出问题附件名（最多 5 个，其余只报数量）。两个保存入口共用同一文案口径。
   * 只读/非负责人在此之前被拦截，不进入附件校验。
   */
  async function validateBeforeSave(
    options: { refreshTypes?: boolean } = {}
  ): Promise<WorkSpecSaveCheck> {
    if (!ready.value) return { ok: false, message: '草稿尚未就绪，请稍后重试' }
    if (!imageMaintenance && !isOwner.value)
      return { ok: false, message: readOnlyReason.value || '当前不是制定负责人，不能保存' }
    if (!session.canEdit.value) return { ok: false, message: '无草稿编辑权限' }
    if (options.refreshTypes || !session.documentTypes.value.length) {
      try {
        await session.loadDocumentTypes()
      } catch {
        return { ok: false, message: '资料类型字典不可用，请重新加载后再保存' }
      }
    }
    const issues: string[] = []
    // 状态有效：上传中、绑定中或失败的附件都还没落定，不能随草稿一起提交。
    const unfinished =
      (session.uploadingCount?.value || 0) +
      session.pending.value.filter((entry) => entry.state !== 'pending').length
    if (unfinished > 0)
      issues.push(`仍有 ${unfinished} 个附件上传未完成或尚未绑定，请等待完成或移除后再保存`)
    if (files.value.length) {
      const active = new Set(engineeringTypes.value.map((type) => type.code))
      const invalid = files.value.filter(
        (file) => file.documentType && !active.has(file.documentType)
      )
      if (invalid.length)
        issues.push(
          `以下 ${invalid.length} 个附件资料类型已停用或非工程技术资料，请重新选择：${workSpecAttachmentNames(invalid.map(workSpecAttachmentName))}`
        )
    }
    return issues.length ? { ok: false, message: issues.join('；') } : { ok: true, message: '' }
  }

  function accept(value: Partial<ProductWorkSpec>) {
    conflict.value = false
    error.value = ''
    failedContent = undefined
    spec.value = normalizeWorkSpec(value)
    removed.value = []
    Object.keys(prints).forEach((id) => delete prints[Number(id)])
    Object.keys(ranks).forEach((id) => delete ranks[Number(id)])
    for (const entry of spec.value.draftAttachments || [])
      prints[entry.attachmentId] = entry.print !== false
    session.refs.value = (spec.value.draftFiles || []).map((file, index) => ({
      ...file,
      // 缺 refId 的 legacy/来源行也要有唯一 id；否则 unbind 按 id 过滤会把整表删掉。
      id: file.refId ?? -file.attachmentId,
      sourceType: (file as typeof file & { sourceType?: string }).sourceType || 'product',
      sourceId: productId.value,
      productId: productId.value,
      productCode: productCode.value,
      sortOrder: index,
    }))
    const ids = new Set(session.refs.value.map((file) => file.attachmentId))
    session.pending.value = session.pending.value.filter((file) => !ids.has(file.attachmentId))
    Object.keys(session.edits).forEach((id) => session.clearEdit(Number(id)))
    session.persist()
    ready.value = true
    baseline.value = JSON.stringify({
      owner: owner.value,
      files: manifest.value.filter((file) => ids.has(file.attachmentId)),
    })
  }
  async function load(discard = false) {
    if (!productId.value || busy.value || (dirty.value && !discard)) return
    const current = ++generation
    loading.value = true
    error.value = ''
    try {
      const response = await productWorkSpecApi.get(productId.value)
      if (current !== generation) return
      if (!response.data?.revision) throw new Error('未读取到作业规范草稿')
      accept(response.data)
    } catch (e) {
      if (current === generation) error.value = e instanceof Error ? e.message : '草稿加载失败'
    } finally {
      if (current === generation) loading.value = false
    }
  }
  async function save(content?: ProductWorkSpec) {
    if (!ready.value || loading.value || saving.value || confirming.value)
      throw new Error('草稿尚未就绪或正在处理，请稍后重试')
    // 保存前统一汇总校验；后端 saveDraft 仍保留同样的类型校验，前端只负责提前说清是哪几个附件。
    const check = await validateBeforeSave({ refreshTypes: true })
    if (!check.ok) throw new Error(check.message)
    const current = generation
    const id = productId.value
    saving.value = true
    try {
      const payload = {
        revision: content?.revision || spec.value.revision,
        preparedById: spec.value.preparedById,
        spec: content ? workSpecContent(content) : undefined,
        attachments: manifest.value,
        imageMaintenance: imageMaintenance || undefined,
      }
      const response = await productWorkSpecApi.saveDraft(
        id,
        payload as Parameters<typeof productWorkSpecApi.saveDraft>[1]
      )
      if (!response.data?.revision) throw new Error('草稿保存未返回有效结果')
      if (current !== generation || id !== productId.value)
        throw new Error('保存期间产品已切换，请重新加载原产品草稿确认')
      accept(response.data)
      return response
    } catch (cause) {
      failedContent = content ? normalizeWorkSpec(JSON.parse(JSON.stringify(content))) : undefined
      const message = cause instanceof Error ? cause.message : String(cause)
      if (/revision|冲突|其他入口修改|草稿已变化/i.test(message)) {
        conflict.value = true
        error.value = '草稿已被其他入口修改。本地输入和上传已保留，请比较后重新应用或放弃重读。'
      }
      throw cause
    } finally {
      if (current === generation) saving.value = false
    }
  }
  async function ownershipAction(target?: number, targetName?: string) {
    if (busy.value || dirty.value || session.pendingCount.value)
      throw new Error('请先保存或取消当前草稿改动')
    if (target === undefined ? !canClaim.value : !canTransfer.value)
      throw new Error('当前不可制定或转交/改派')
    const current = generation
    const id = productId.value
    const revision = spec.value.revision
    if (target !== undefined)
      await ElMessageBox.confirm(
        `${transferLabel.value}：${ownerLabel.value} → ${targetName || '新负责人'}。更换后原负责人立即只能查看，确认继续？`,
        transferLabel.value,
        { type: 'warning', confirmButtonText: '确认' + transferLabel.value }
      )
    if (current !== generation || id !== productId.value || revision !== spec.value.revision)
      throw new Error('确认期间产品或草稿已变化，请重新操作')
    if (busy.value || dirty.value || session.pendingCount.value)
      throw new Error('请先保存或取消当前草稿改动')
    saving.value = true
    try {
      const response =
        target === undefined
          ? await request.post(`/product/${id}/work-spec/claim`)
          : await request.post(`/product/${id}/work-spec/transfer`, {
              revision,
              preparedById: target,
              ownerTransferConfirmed: true,
            })
      if (current !== generation || id !== productId.value)
        throw new Error('产品已切换，请重新加载')
      if (!response.data?.revision) throw new Error('负责人操作未返回有效结果')
      accept(response.data)
    } finally {
      if (current === generation) saving.value = false
    }
  }
  async function transfer() {
    // 用独立确认操作转交，不与草稿正文或附件保存混在一起。
    if (!canTransfer.value || busy.value || dirty.value || session.pendingCount.value)
      throw new Error('当前不可转交/改派，请先保存或取消草稿改动')
    const current = generation
    const id = productId.value
    const response = await productWorkSpecApi.responsibleUsers(id)
    const users = (response.data || []) as { id: number; name: string }[]
    const choices = users.filter((person) => person.id !== spec.value.preparedById)
    const selected = ref<number>()
    await ElMessageBox.confirm(
      () =>
        h(
          ElSelect,
          {
            modelValue: selected.value,
            'onUpdate:modelValue': (value: number) => {
              selected.value = value
            },
            placeholder: '请选择新负责人',
            filterable: true,
          },
          () =>
            choices.map((person) =>
              h(ElOption, { key: person.id, value: person.id, label: person.name })
            )
        ),
      transferLabel.value + '作业规范',
      { confirmButtonText: '下一步', cancelButtonText: '取消' }
    )
    if (current !== generation || id !== productId.value) throw new Error('产品已切换，请重新加载')
    const target = choices.find((person) => person.id === selected.value)
    if (!target) throw new Error('请选择有效的新负责人')
    await ownershipAction(target.id, target.name)
  }

  async function recover(discard = false) {
    if (!conflict.value || busy.value) return
    const current = generation
    const id = productId.value
    const localContent = recoveryContent.value?.(failedContent) || failedContent
    loading.value = true
    try {
      const response = await productWorkSpecApi.get(id)
      if (current !== generation || id !== productId.value) return
      if (!response.data?.revision) throw new Error('未读取到最新草稿，改动已保留')
      const latest = normalizeWorkSpec(response.data)
      const names = (
        rows: { displayName?: string | null; fileName?: string; attachmentId: number }[]
      ) =>
        rows
          .map((file) => file.displayName || file.fileName || String(file.attachmentId))
          .join(' → ') || '无'
      await ElMessageBox.confirm(
        discard
          ? '放弃本地文字、附件增删和排序改动，重读服务端草稿？'
          : `服务端附件：${names(latest.draftFiles || [])}；负责人：${latest.preparedByName || latest.preparedById || '未指定'}。\n本地附件：${names(files.value)}；负责人：${owner.value || '未指定'}。\n服务端正文：${JSON.stringify(workSpecContent(latest))}\n本地正文：${JSON.stringify(workSpecContent(localContent || spec.value))}\n重新应用将以本地完整附件清单${localContent ? '和正文' : ''}替换以上服务端内容，可能移除他人新增附件。请核对后明确确认；取消则保留双方内容。`,
        discard ? '放弃并重读' : '冲突比较 · 重新应用本地改动',
        {
          confirmButtonText: discard ? '放弃并重读' : '确认替换并保存',
          cancelButtonText: '继续保留',
          type: 'warning',
        }
      )
      if (current !== generation || id !== productId.value) return
      if (discard) {
        session.pending.value = []
        accept(latest)
        error.value = ''
        recovered.value++
      } else {
        // 只在用户看过两份内容并明确确认后使用最新revision；请求仍接受后端严格并发校验。
        const local = localContent
          ? normalizeWorkSpec({ ...localContent, revision: latest.revision })
          : undefined
        loading.value = false
        // 附件独立保存不覆盖服务端正文；正文提交保持完整的本地输入。
        const originalRevision = spec.value.revision
        spec.value.revision = latest.revision
        try {
          // 保存重试仍只保存正文和附件，不变更负责人。
          await save(local)
          error.value = ''
          recovered.value++
        } catch (cause) {
          spec.value.revision = originalRevision
          throw cause
        }
      }
    } finally {
      if (current === generation) loading.value = false
    }
  }
  async function upgrade(versionId: number) {
    if (!ready.value || busy.value || dirty.value || session.pendingCount.value)
      throw new Error('请先保存或取消当前草稿改动')
    const current = generation
    const id = productId.value
    saving.value = true
    try {
      const response = await productWorkSpecApi.upgradeDraft(id, spec.value.revision, versionId)
      if (!response.data?.revision) throw new Error('升级草稿未返回有效结果')
      if (current !== generation || id !== productId.value)
        throw new Error('升级期间产品已切换，请重新加载原产品草稿确认')
      accept(response.data)
      return response
    } finally {
      if (current === generation) saving.value = false
    }
  }
  /** 只读态「升级新版本并编辑」的唯一入口：固定升级当前定版，避免再翻版本列表。 */
  async function upgradeLatest() {
    const versionId = spec.value.finalizedVersionId
    if (!versionId || !canUpgrade.value)
      throw new Error(readOnlyReason.value || '当前没有可升级的定版版本')
    return upgrade(versionId)
  }
  function register(entry: PendingEntry, documentType?: string) {
    if (session.refs.value.some((row) => row.attachmentId === entry.attachmentId)) return
    // 未指定时保持为空，等待用户在清单逐行选择；不默认任何二级类型。
    entry.documentType = documentType || ''
    session.registerUploaded(entry, ownership.value)
    session.persist()
  }
  /** 清单行内改二级类型：已绑定行进编辑差异，待保存行改队列项；空值不落库由保存校验拦截。 */
  function setDocumentType(attachmentId: number, documentType: string) {
    if (!session.canEdit.value) return
    const row = session.refs.value.find((file) => file.attachmentId === attachmentId)
    if (row) {
      session.setEdit(row.id, { documentType: documentType || null })
      return
    }
    const pending = session.pending.value.find((file) => file.attachmentId === attachmentId)
    if (!pending) return
    pending.documentType = documentType || ''
    session.persist()
  }
  function move(attachmentId: number, delta: number) {
    if (!session.canEdit.value) return
    const ids = files.value.map((file) => file.attachmentId)
    const index = ids.indexOf(attachmentId)
    if (index < 0 || index + delta < 0 || index + delta >= ids.length) return
    ;[ids[index], ids[index + delta]] = [ids[index + delta], ids[index]]
    ids.forEach((id, index) => {
      ranks[id] = index
    })
  }
  function adopt(value: ProductWorkSpec) {
    if (!dirty.value && !busy.value) accept(value)
  }
  session.load = () => load()
  session.refresh = async () => {
    await load()
    return [undefined, undefined]
  }
  watch(
    productId,
    () => {
      generation++
      loading.value = false
      saving.value = false
      ready.value = false
      spec.value = normalizeWorkSpec()
      baseline.value = ''
      session.refs.value = []
      removed.value = []
      void load()
    },
    { immediate: true }
  )
  onBeforeUnmount(() => {
    generation++
  })
  /** 按附件移除一行（不依赖 refId）：兼容没有 ref 的 legacy/来源图片，避免 id=undefined 误删整表。 */
  function removeByAttachment(attachmentId: number) {
    const id = Number(attachmentId)
    const rows = session.refs.value.filter((row) => Number(row.attachmentId) === id)
    rows.forEach((row) => session.clearEdit(row.id))
    if (!removed.value.includes(id)) removed.value.push(id)
    session.refs.value = session.refs.value.filter((row) => Number(row.attachmentId) !== id)
    session.pending.value = session.pending.value.filter((row) => Number(row.attachmentId) !== id)
  }

  return {
    session,
    ownership,
    engineeringTypes,
    spec,
    owner,
    isOwner,
    canWrite,
    canUpgrade,
    canClaim,
    canTransfer,
    transferLabel,
    stateLabel,
    stateTagType,
    draftState,
    imageMaintenance,
    finalized,
    pending,
    claim: () => ownershipAction(),
    transfer,
    ownerLabel,
    readOnlyReason,
    files,
    manifest,
    prints,
    removed,
    dirty,
    busy,
    loading,
    saving,
    confirming,
    ready,
    error,
    conflict,
    recovered,
    recoveryContent,
    recover,
    load,
    validateBeforeSave,
    save,
    upgrade,
    upgradeLatest,
    register,
    removeByAttachment,
    setDocumentType,
    move,
    adopt,
  }
}
