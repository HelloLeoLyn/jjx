import request from '@/utils/request'
import type { R } from '@/types'
import type { InventoryMaterialQueryParams } from '@/types/inventory/material'
import type { SysDictItem, SysDictItemDTO } from '@/types/system/dict'
import type {
  MaterialMasterCategory,
  MaterialMasterConfiguration,
  MaterialMasterDetail,
  MaterialMasterForm,
  MaterialMasterRecord,
  MaterialNamingPreview,
  MaterialRenameReport,
  MaterialDictionaries,
  MaterialImportResult,
  MaterialRequiredFields,
  MaterialPatternSave,
  MaterialTemplateDetail,
  MaterialRuleOptions,
  MaterialRulePreview,
  MaterialRuleApplied,
  MaterialRuleSelection,
  MaterialSpecPattern,
} from '@/types/inventory/materialMaster'

const base = '/inventory/material/master'
export type MaterialDictionaryCode = 'brand' | 'color' | 'form' | 'unit'
type DictionaryMutation =
  | { action: 'CREATE' | 'UPDATE'; item: SysDictItemDTO }
  | { action: 'DELETE'; itemId: number }
  | { action: 'STATUS'; itemId: number; isActive: number }

export const materialMasterApi = {
  ruleChanges: (params: MaterialRuleOptions & { pageNum: number; pageSize: number; keyword?: string }) =>
    request.get<R<MaterialRulePreview>>(`${base}/rules/changes`, { params }),
  applyRules: (options: MaterialRuleOptions, selections: MaterialRuleSelection[]) =>
    request.post<R<MaterialRuleApplied>>(`${base}/rules/apply`, { options, selections }),
  dictionaryItems: (dictCode: MaterialDictionaryCode) =>
    request.get<R<SysDictItem[]>>(`${base}/dictionaries/${dictCode}/items`),
  mutateDictionaryItem: (dictCode: MaterialDictionaryCode, data: DictionaryMutation) =>
    request.post<R<void>>(`${base}/dictionaries/${dictCode}/items`, data),
  categories: (includeDisabled = false) =>
    request.get<R<MaterialMasterCategory[]>>(`${base}/categories`, { params: { includeDisabled } }),
  requiredFields: (categoryId: number) =>
    request.get<R<MaterialRequiredFields>>(`${base}/categories/${categoryId}/required-fields`),
  saveRequiredFields: (categoryId: number, fields: MaterialRequiredFields) =>
    request.put<R<void>>(`${base}/categories/${categoryId}/required-fields`, fields),
  saveColorMulti: (categoryId: number, enabled: boolean) =>
    request.put<R<void>>(`${base}/categories/${categoryId}/color-multi`, { enabled }),
  dictionaries: () => request.get<R<MaterialDictionaries>>(`${base}/dictionaries`),
  configuration: (categoryId: number) =>
    request.get<R<MaterialMasterConfiguration>>(`${base}/configuration/${categoryId}`),
  detail: (id: number, scope?: string) =>
    request.get<R<MaterialMasterDetail>>(`${base}/${id}`, {
      params: scope ? { scope } : undefined,
    }),
  updateNaming: (
    id: number,
    data: { materialName: string; adoptGeneratedModel?: boolean; reason?: string }
  ) =>
    request.put<R<{ material: MaterialMasterRecord; detail: string }>>(
      `${base}/${id}/naming`,
      data
    ),
  save: (data: Omit<MaterialMasterForm, 'color'> & { color?: string | string[] }, scope?: string) =>
    data.materialId
      ? request.put<R<MaterialMasterRecord>>(base, data, { params: scope ? { scope } : undefined })
      : request.post<R<MaterialMasterRecord>>(base, data, { params: scope ? { scope } : undefined }),
  downloadTemplate: (categoryId: number) =>
    request.get<Blob>(`${base}/import-template`, { params: { categoryId }, responseType: 'blob' }),
  importExcel: (file: File, categoryId: number | undefined, preview: boolean, autoClassify = false) => {
    const data = new FormData()
    data.append('file', file)
    return request.post<R<MaterialImportResult>>(`${base}/import`, data, {
      params: { categoryId, preview, autoClassify },
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  },
  exportExcel: (params?: InventoryMaterialQueryParams) =>
    request.get<Blob>(`${base}/export`, { params, responseType: 'blob' }),
  exportMigrationCandidates: () =>
    request.get<Blob>(`${base}/migration-candidates`, { responseType: 'blob' }),
  audit: () =>
    request.get<
      R<{
        total: number
        pendingMigration: number
        newModel: number
        categoryDistribution: Record<string, number>
        problems: { materialId: number; reason: string }[]
      }>
    >(`${base}/audit`),
  saveCategory: (data: unknown) => request.put<R<unknown>>(`${base}/category`, data),
  saveTemplate: (data: unknown) => request.put<R<unknown>>(`${base}/template`, data),
  savePattern: (data: MaterialPatternSave) => request.put<R<MaterialTemplateDetail>>(`${base}/template/pattern`, data),
  saveTemplateFields: (data: unknown) => request.put<R<MaterialTemplateDetail>>(`${base}/template/fields`, data),
  /** 命名规则预览：只读试算，按品类取最近 5 条物料 */
  previewNaming: (categoryId: number, namePattern: unknown) =>
    request.post<R<MaterialNamingPreview>>(`${base}/naming/preview`, { categoryId, namePattern }),
  /** 命名/规格可选字段：公共字段 + 该品类属性字段（后端唯一真源） */
  fieldOptions: (categoryId?: number) =>
    request.get<R<{ key: string; label: string; group: string }[]>>(`${base}/naming/fields`, {
      params: { categoryId },
    }),
  /** 规格模板预览：按品类取最近 5 条物料对照当前规格与模板生成规格 */
  specPreview: (categoryId: number, pattern?: MaterialSpecPattern) =>
    request.post<R<{ samples: { materialId: number; materialCode: string; oldSpec: string | null; newSpec: string | null }[]; message: string }>>(
      pattern ? `${base}/rules/spec-preview` : `${base}/spec/preview`,
      pattern ? { categoryId, pattern } : { categoryId }
    ),
  /** 规格模板渲染：用当前表单值按已保存模板生成规格文本（不写库） */
  renderSpec: (categoryId: number, material: unknown) =>
    request.post<R<string | null>>(`${base}/spec/render`, { categoryId, material }),
  /** 命名规则渲染：用当前表单值按该品类已保存规则生成名称（不写库） */
  renderNaming: (categoryId: number, material: unknown) =>
    request.post<R<string | null>>(`${base}/naming/render`, { categoryId, material }),
  /** 新建表单型号预览：生成逻辑只在后端实现。 */
  /** 型号占用查询（全局唯一，排除自身）：返回占用物料摘要或 null（dev-20261107-012） */
  checkModel: (model: string, excludeId?: number | null) =>
    request.get<R<{ materialId: number; materialCode: string; materialName: string } | null>>(
      `${base}/model/check`,
      { params: { model, excludeId: excludeId ?? undefined } }
    ),
  renderModel: (categoryId: number, material: unknown) =>
    request.post<R<string | null>>(`${base}/model/render`, { categoryId, material }),
  /** 批量改名预演（按品类已保存规则） */
  renameChanges: (categoryId: number, limit = 50) =>
    request.get<R<MaterialRenameReport>>(`${base}/naming/changes`, { params: { categoryId, limit } }),
  /** 批量改名执行（只改差异行，逐条留痕） */
  applyRename: (categoryId: number) =>
    request.post<R<number>>(`${base}/naming/apply`, { categoryId }),
  template: (id: number) =>
    request.get<
      R<{
        template: MaterialMasterConfiguration['template']
        schema: MaterialMasterConfiguration['schema']
      } | null>
    >(`${base}/template/${id}`),
  removeUnusedTemplate: (id: number) => request.delete<R<void>>(`${base}/template/${id}`),
}
