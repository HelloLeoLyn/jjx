import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { locationApi } from '@/api/inventory/location'
import type { InboundPlacementSelection, InboundPlacementPreview } from '@/types/inventory/location'

/** 两类确认入库共用只读预检；数量/换算/容量均由后端返回，界面只关联当前选位。 */
export function useInboundPlacement(selections: () => InboundPlacementSelection[]) {
  const preview = ref<InboundPlacementPreview>()
  const checking = ref(false)
  const error = ref('')
  let requestId = 0
  let timer: ReturnType<typeof setTimeout> | undefined
  const incoming = computed(() => {
    const positions = new Map<string, number | undefined>(
      selections().flatMap((order) =>
        order.items.map((item) => [`${order.inboundId}:${item.itemId}`, item.locationId] as const)
      )
    )
    return (preview.value?.incoming || []).map((row) => ({
      ...row,
      locationId: positions.get(row.key),
    }))
  })
  async function refresh() {
    if (timer) clearTimeout(timer)
    const rows = selections()
    const current = ++requestId
    if (!rows.length) {
      preview.value = undefined
      checking.value = false
      error.value = ''
      return false
    }
    checking.value = true
    error.value = ''
    try {
      const response = await locationApi.inboundPlacementPreview(rows)
      if (current !== requestId) return false
      if (!response.data) throw new Error('预检未返回数据')
      preview.value = response.data
      return (
        response.data.placement.valid && response.data.measurements.every((row) => !row.problem)
      )
    } catch (cause) {
      if (current === requestId) error.value = '入库预检失败，请重试；已选库位已保留'
      console.error('入库试放预检失败:', cause)
      return false
    } finally {
      if (current === requestId) checking.value = false
    }
  }
  watch(
    selections,
    (rows) => {
      ++requestId
      if (timer) clearTimeout(timer)
      if (!rows.length) {
        preview.value = undefined
        error.value = ''
        checking.value = false
        return
      }
      checking.value = true
      timer = setTimeout(() => {
        void refresh()
      }, 180)
    },
    { deep: true, immediate: true }
  )
  const valid = computed(
    () =>
      !!preview.value &&
      !checking.value &&
      !error.value &&
      preview.value.placement.valid &&
      preview.value.measurements.every((row) => !row.problem)
  )
  const rowCheck = (key: string) => preview.value?.placement.rows.find((row) => row.key === key)
  const measurement = (key: string) => preview.value?.measurements.find((row) => row.key === key)
  const context = (focusKey?: string) => ({ incoming: incoming.value, focusKey })
  onBeforeUnmount(() => {
    requestId++
    if (timer) clearTimeout(timer)
  })
  return { preview, checking, error, valid, incoming, refresh, rowCheck, measurement, context }
}
