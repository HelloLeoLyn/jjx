import { onBeforeUnmount, ref } from 'vue'
import { colorArchiveApi } from '@/api/engineering/colorSample'

/** 仅供色样展示的检索键；保存仍使用原色号，不在这里改写业务资料。 */
function colorKey(code: string) {
  return code
    .trim()
    .replace(/\s+/g, ' ')
    .toUpperCase()
    .replace(/(\d)\s+([CU])$/, '$1$2')
}

export function useFormulaColors() {
  const hexes = ref<Record<string, string | null>>({})
  const pending = new Map<string, Promise<void>>()
  let disposed = false
  let active = 0
  const waiting: (() => void)[] = []
  async function acquire() {
    while (!disposed && active >= 4) await new Promise<void>((resolve) => waiting.push(resolve))
    if (disposed) return false
    active++
    return true
  }

  function hexOf(code: string) {
    return hexes.value[colorKey(code)]
  }

  async function lookup(code: string) {
    const key = colorKey(code)
    if (!key || disposed || Object.prototype.hasOwnProperty.call(hexes.value, key)) return
    const existing = pending.get(key)
    if (existing) return existing
    const request = Promise.resolve().then(async () => {
      let acquired = false
      try {
        acquired = await acquire()
        if (!acquired) return
        // C/U 的空格写法可能不同，按数字部分检索后再逐项精确匹配；不按近似色号猜颜色。
        const keyword = key.replace(/(\d)[CU]$/, '$1')
        const pageSize = 100
        let pageNum = 1
        while (!disposed) {
          const response = await colorArchiveApi.list({ keyword, pageNum, pageSize })
          if (disposed || Object.prototype.hasOwnProperty.call(hexes.value, key)) return
          const page = response.data
          if (!page) return
          const match = page.records.find((item) => colorKey(item.code) === key)
          if (match) {
            hexes.value[key] = match.hex && /^#[0-9a-f]{6}$/i.test(match.hex) ? match.hex : null
            return
          }
          if (!page.records.length || pageNum * pageSize >= page.total) {
            hexes.value[key] = null
            return
          }
          pageNum++
        }
      } catch {
        // 色样是补充信息；失败保持空色块，不影响列表和配方编辑，下次查询可重试。
      } finally {
        if (acquired) {
          active--
          waiting.shift()?.()
        }
        pending.delete(key)
      }
    })
    pending.set(key, request)
    return request
  }

  async function loadColors(codes: string[]) {
    const queue = [...new Set(codes.map(colorKey).filter(Boolean))]
    let cursor = 0
    async function worker() {
      while (!disposed && cursor < queue.length) await lookup(queue[cursor++]!)
    }
    // 当前页色号去重、缓存命中复用，最多四个查询并行；不拉取全量色号档案。
    await Promise.all(Array.from({ length: Math.min(4, queue.length) }, worker))
  }

  function remember(code: string, hex?: string | null) {
    hexes.value[colorKey(code)] = hex && /^#[0-9a-f]{6}$/i.test(hex) ? hex : null
  }

  onBeforeUnmount(() => {
    disposed = true
    waiting.splice(0).forEach((resolve) => resolve())
  })
  return { hexOf, loadColors, remember }
}
