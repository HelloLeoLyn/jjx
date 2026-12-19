import request from '@/utils/request'
import type {
  InventoryStorageLocation,
  InventoryStorageLocationQueryParams,
  StorageLocationSaveDTO,
  StorageLocationUpdateDTO,
  LocationNode,
  LocationLeafOption,
  LocationBatch,
  LocationSubdivision,
  LocationOptionsRequest,
  LocationPlacementOption,
  LocationIncoming,
  LocationPlanCheck,
  InboundPlacementSelection,
  InboundPlacementPreview,
} from '@/types/inventory/location'
import type { PageResult, R } from '@/types'

// 库位管理API
export const locationApi = {
  placementOptions(data: LocationOptionsRequest) {
    return request.post<R<{ records: LocationPlacementOption[]; total: number }>>(
      '/inventory/storage-location/placement/options',
      data
    )
  },
  checkPlacement(data: LocationIncoming[]) {
    return request.post<R<LocationPlanCheck>>('/inventory/storage-location/placement/check', data)
  },
  inboundPlacementPreview(data: InboundPlacementSelection[]) {
    return request.post<R<InboundPlacementPreview>>(
      '/inventory/storage-location/placement/inbound-preview',
      data
    )
  },
  tree(warehouseId: number) {
    return request.get<R<LocationNode[]>>('/inventory/storage-location/tree', {
      params: { warehouseId },
    })
  },
  // 位置树逐层懒加载：不传 parentId 只取区，展开节点后按 parentId 取下一层
  children(warehouseId: number, parentId?: number | null) {
    return request.get<R<LocationNode[]>>('/inventory/storage-location/tree/children', {
      params: parentId == null ? { warehouseId } : { warehouseId, parentId },
    })
  },
  // 叶子位远程搜索：启用且末的格，默认限 50 条
  searchLeaves(warehouseId: number, keyword = '', limit = 50) {
    return request.get<R<LocationLeafOption[]>>('/inventory/storage-location/leaf-search', {
      params: { warehouseId, keyword: keyword || undefined, limit },
    })
  },
  inventory(id: number) {
    return request.get<R<LocationBatch[]>>(`/inventory/storage-location/${id}/inventory`)
  },
  subdivide(id: number, data: LocationSubdivision) {
    return request.post<R<{ transferNo?: string }>>(
      `/inventory/storage-location/${id}/subdivide`,
      data
    )
  },
  // 获取库位列表
  list(params: InventoryStorageLocationQueryParams) {
    return request.get<R<PageResult<InventoryStorageLocation>>>(
      '/inventory/storage-location/page',
      { params }
    )
  },

  // 获取库位详情
  getInfo(id: number) {
    return request.get<R<InventoryStorageLocation>>(`/inventory/storage-location/${id}`)
  },

  // 新增库位
  add(data: StorageLocationSaveDTO) {
    return request.post<R<boolean>>('/inventory/storage-location', data)
  },

  // 修改库位
  update(data: StorageLocationUpdateDTO) {
    return request.put<R<boolean>>('/inventory/storage-location', data)
  },

  // 删除库位
  delete(id: number) {
    return request.delete<R<boolean>>(`/inventory/storage-location/${id}`)
  },

  // 更新库位状态
  updateStatus(id: number, status: string) {
    return request.put<R<boolean>>(`/inventory/storage-location/${id}/status`, null, {
      params: { status },
    })
  },

  // 批量更新状态
  batchUpdateStatus(ids: number[], status: string) {
    return request.put<R<boolean>>('/inventory/storage-location/batch-status', null, {
      params: { ids, status },
    })
  },

  // 获取仓库下的库位列表
  getByWarehouse(warehouseId: number) {
    return request.get<R<InventoryStorageLocation[]>>(
      `/inventory/storage-location/warehouse/${warehouseId}`
    )
  },

  // 导出库位列表
  export(params: InventoryStorageLocationQueryParams) {
    return request.get('/inventory/storage-location/export', {
      params,
      responseType: 'blob',
    })
  },

  // 导入库位数据
  importLocation(data: Record<string, unknown>[], warehouseId: number) {
    return request.post<R<string>>('/inventory/storage-location/import', data, {
      params: { warehouseId },
    })
  },

  // 批量生成标准末级位置（区单选 + 架/层/格各 01–09 起止范围）
  generate(data: {
    warehouseId: number
    areaCode: string
    shelfFrom: number
    shelfTo: number
    levelFrom: number
    levelTo: number
    cellFrom: number
    cellTo: number
  }) {
    return request.post<R<number[]>>('/inventory/storage-location/generate', data)
  },

  // 仓库标准段提示（库位用途前缀）
  naming(warehouseId: number) {
    return request.get<
      R<{
        warehouseId: number
        warehouseCode: string
        codePrefix: string | null
        tempCodePrefix: string
      }>
    >('/inventory/storage-location/naming', { params: { warehouseId } })
  },

  // 下载库位导入模板
  downloadImportTemplate() {
    return request.get('/inventory/storage-location/importTemplate', {
      responseType: 'blob',
    })
  },
}
