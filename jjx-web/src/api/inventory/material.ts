import request from '@/utils/request'
import type {
  InventoryMaterial,
  InventoryMaterialQueryParams,
  MaterialSaveDTO,
  MaterialUpdateDTO,
  MaterialQueryDTO,
} from '@/types/inventory/material'
import type { PageResult, R } from '@/types'
import type { SysTag } from '@/types/system/tag'
import { normalizeTagParams } from '@/utils/tagQuery'

// 物料管理API
export const materialApi = {
  // 获取物料列表（scope=INK 时只返回油墨原料，服务端强制过滤）
  list(params: MaterialQueryDTO, scope?: string) {
    return request.get<R<InventoryMaterial[]>>('/inventory/material/list', {
      params: { ...(normalizeTagParams(params as any) as any), ...(scope ? { scope } : {}) },
    })
  },

  // 获取物料列表
  page(params: InventoryMaterialQueryParams, scope?: string) {
    return request.get<R<PageResult<InventoryMaterial>>>('/inventory/material/page', {
      params: { ...(normalizeTagParams(params as any) as any), ...(scope ? { scope } : {}) },
    })
  },

  /** 半成品按机种+项目集合建档（dev-20261218-005）：已存在则复用，返回档案标识。 */
  ensureSemi(data: { productId: number; processIds: number[] }) {
    return request.post<
      R<{ materialId: number; materialCode: string; materialName: string; created: boolean }>
    >('/inventory/material/semi/ensure', data)
  },

  // 搜索物料（简化版，用于BOM编辑器的自动完成）
  search(params: MaterialQueryDTO, scope?: string) {
    return request.get<R<PageResult<InventoryMaterial>>>(`/inventory/material/search`, {
      params: { ...params, ...(scope ? { scope } : {}) },
    })
  },

  // 根据物料编码获取物料
  getByCode(materialCode: string) {
    const queryParams: {
      current: number
      pageSize: number
      materialCode: string
    } = {
      current: 1,
      pageSize: 1,
      materialCode: materialCode,
    }
    return request
      .get<R<PageResult<InventoryMaterial>>>('/inventory/material/page', { params: queryParams })
      .then((res) => {
        // 返回第一个匹配的物料
        if (res.data?.records && res.data.records.length > 0) {
          return {
            code: 200,
            msg: 'success',
            data: res.data.records[0],
          } as R<InventoryMaterial>
        } else {
          return {
            code: 404,
            msg: '物料不存在',
            data: null,
          } as R<InventoryMaterial>
        }
      })
  },

  // 获取物料详情
  getInfo(id: string, scope?: string) {
    return request.get<R<InventoryMaterial>>(`/inventory/material/${id}`, {
      params: scope ? { scope } : undefined,
    })
  },

  // 新增物料
  add(data: MaterialSaveDTO) {
    return request.post<R<boolean>>('/inventory/material', data)
  },

  // 修改物料
  update(data: MaterialUpdateDTO) {
    return request.put<R<boolean>>('/inventory/material', data)
  },

  // 删除物料（后端为 DELETE /{id} 单删；批量逐个删除）
  delete(ids: string[]) {
    const list = Array.isArray(ids) ? ids : [ids]
    if (list.length === 0) return Promise.resolve(true as unknown as R<boolean>)
    if (list.length === 1) return request.delete<R<boolean>>(`/inventory/material/${list[0]}`)
    return Promise.all(list.map((id) => request.delete<R<boolean>>(`/inventory/material/${id}`))).then(
      () => true as unknown as R<boolean>
    )
  },

  // 更新物料状态
  updateStatus(id: string, status: string, scope?: string) {
    return request.put<R<boolean>>(`/inventory/material/${id}/status`, null, {
      params: { status, ...(scope ? { scope } : {}) },
    })
  },

  // 批量更新状态
  batchUpdateStatus(ids: string[], status: string) {
    return request.put<R<boolean>>('/inventory/material/batch-status', null, {
      params: { ids, status },
    })
  },

  // 检查物料编码是否重复
  checkCode(materialCode: string) {
    return request.get<R<boolean>>('/inventory/material/check-code', {
      params: { materialCode },
    })
  },

  // 获取低库存预警物料
  getLowStock() {
    return request.get<R<InventoryMaterial[]>>('/inventory/material/low-stock')
  },

  // 获取物料总数
  getCount() {
    return request.get<R<number>>('/inventory/material/count')
  },

  getTags() {
    return request.get<R<SysTag[]>>('/inventory/material/tags')
  },

  // 获取物料下拉选项
  getOptions(keyword?: string) {
    return request.get<R<InventoryMaterial[]>>('/inventory/material/options', {
      params: { keyword },
    })
  },

  // 导出物料
  export(params: InventoryMaterialQueryParams) {
    return request.get('/inventory/material/export', {
      params: normalizeTagParams(params as any),
      responseType: 'blob',
    })
  },

  // 导入物料
  importExcel(file: File) {
    const formData = new FormData()
    formData.append('file', file)
    return request.post<MaterialImportResultVO>('/inventory/material/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  },

  // 下载导入模板
  downloadImportTemplate() {
    return request.post('/inventory/material/importTemplate', null, {
      responseType: 'blob',
    })
  },

  // 生成物料编码
  generateCode(categoryId?: number) {
    return request.get<R<string>>('/inventory/material/code', { params: { categoryId } })
  },


}

// 物料导入结果（DEV-702：失败明细可下载）
export interface MaterialImportResultVO {
  successCount: number
  skipCount: number
  failCount: number
  failDetails: MaterialImportFailDetail[]
}

export interface MaterialImportFailDetail {
  rowIndex: number
  materialName: string
  reason: string
}
