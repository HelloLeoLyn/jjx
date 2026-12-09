import { reactive } from 'vue'
import { productApi } from '@/api/product'

/**
 * 需求单/变更单列表的产品显示（dev-20261209-004）。
 * 单据只存 product_id；这里按 ID 懒加载产品编码+名称并缓存，避免每行重复请求。
 */
const labels = reactive<Record<number, string>>({})
const pending = new Set<number>()

export function productLabel(productId?: number | null): string {
  if (!productId) return '未指定'
  return labels[productId] || `#${productId}`
}

export async function ensureProductLabels(ids: Array<number | null | undefined>): Promise<void> {
  const targets = [
    ...new Set(
      ids.filter(
        (id): id is number => typeof id === 'number' && id > 0 && !labels[id] && !pending.has(id)
      )
    ),
  ]
  await Promise.all(
    targets.map(async (id) => {
      pending.add(id)
      try {
        const res: any = await productApi.info(id)
        const product = res?.data
        if (product) {
          labels[id] = [product.productCode, product.productName].filter(Boolean).join(' ')
        }
      } catch {
        // 产品档案不可读时保留 #id 兜底，不阻断台账
      } finally {
        pending.delete(id)
      }
    })
  )
}
