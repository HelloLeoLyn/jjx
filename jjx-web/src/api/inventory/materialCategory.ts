import request from '@/utils/request'
import type {
  MaterialCategoryQueryParams,
  MaterialCategoryFormData,
  MaterialCategoryItem,
  MaterialCategoryListResult,
} from '@/types/inventory/material'
import type { PageResult, R } from '@/types'
// ==================== 材料分类API ====================

export const materialCategoryApi = {
  // 获取材料分类列表
  list(params: MaterialCategoryQueryParams) {
    return request.get<MaterialCategoryListResult>('/inventory/material-category/list', {
      params,
    })
  },

  // 获取材料分类树
  getTree(params: MaterialCategoryQueryParams) {
    return request.get<R<MaterialCategoryItem[]>>('/inventory/material-category/tree', {
      params,
    })
  },

  // 获取材料分类详情
  getInfo(categoryId: number) {
    return request.get<R<MaterialCategoryFormData>>(`/inventory/material-category/${categoryId}`)
  },

  // 新增材料分类：只提交新增 DTO 认可的字段，分类层级由后端按 parentId 计算。
  add(data: MaterialCategoryFormData) {
    return request.post<R<boolean>>('/inventory/material-category', {
      parentId: data.parentId,
      categoryCode: data.categoryCode,
      categoryName: data.categoryName,
      modelPrefix: data.modelPrefix,
      sortOrder: data.sortOrder,
      status: data.status,
      remark: data.remark,
    })
  },

  // 修改材料分类
  update(data: MaterialCategoryFormData) {
    return request.put<R<boolean>>('/inventory/material-category', data)
  },

  // 删除材料分类
  delete(categoryId: number) {
    return request.delete<R<boolean>>(`/inventory/material-category/${categoryId}`)
  },

  // 更新分类状态
  updateStatus(categoryId: number, status: string) {
    return request.put<R<boolean>>(`/inventory/material-category/${categoryId}/status`, null, {
      params: { status },
    })
  },
}
