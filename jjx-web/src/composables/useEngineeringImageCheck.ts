import { ref, type Ref } from 'vue'
import { engineeringImageApi } from '@/api/engineering/images'

export interface EngineeringImageCheck {
  ready: boolean
  missingRequired: string[]
  missingOptional: string[]
  total: number
}

const EMPTY: EngineeringImageCheck = {
  ready: false,
  missingRequired: [],
  missingOptional: [],
  total: 0,
}

/**
 * 工程图片完整性检查（任务码 dev-20261210-011）。
 * 数据取自工程图片页同一接口，缺项名称与定版拦截一致，避免页签圆点与红条两套口径。
 */
export function useEngineeringImageCheck(productId: Ref<number>) {
  const check = ref<EngineeringImageCheck>({ ...EMPTY })
  const loading = ref(false)
  const error = ref('')
  let request = 0
  async function reload() {
    const id = productId.value
    if (!id) {
      check.value = { ...EMPTY }
      loading.value = false
      error.value = ''
      return
    }
    const seq = ++request
    loading.value = true
    error.value = ''
    try {
      const response: any = await engineeringImageApi.list({ productId: id, pageNum: 1, pageSize: 1 })
      if (seq !== request || id !== productId.value) return
      const data = response?.data
      if (
        !data ||
        typeof data !== 'object' ||
        (!Array.isArray(data.missingRequired) && !Array.isArray(data.missingOptional))
      ) {
        check.value = { ...EMPTY }
        error.value = '未获取到图片校验结果，请重试'
        return
      }
      check.value = {
        ready: true,
        missingRequired: data.missingRequired || [],
        missingOptional: data.missingOptional || [],
        total: Number(data.total || 0),
      }
    } catch (cause) {
      if (seq === request) {
        check.value = { ...EMPTY }
        error.value =
          cause instanceof Error && cause.message
            ? `图片校验加载失败：${cause.message}`
            : '图片校验加载失败，请重试'
      }
    } finally {
      if (seq === request) loading.value = false
    }
  }
  return { check, reload, loading, error }
}

/**
 * 页签圆点：未就绪不画点（避免先绿后红）；缺必需图即缺项；爆炸图等建议项只写进提示，不改颜色。
 */
export function atlasSignal(check: EngineeringImageCheck): { status: 'ok' | 'missing'; tip: string } | null {
  if (!check.ready) return null
  if (check.missingRequired.length)
    return { status: 'missing', tip: `缺项：${check.missingRequired.join('、')}` }
  if (check.missingOptional.length)
    return { status: 'ok', tip: `工程图片齐全；建议补充：${check.missingOptional.join('、')}` }
  return { status: 'ok', tip: `工程图片齐全（${check.total} 份）` }
}
