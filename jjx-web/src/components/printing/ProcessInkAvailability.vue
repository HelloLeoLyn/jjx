<template>
  <div class="process-ink-availability">
    <span v-if="display.error" role="alert">色号资料格式异常，无法查询可用油墨罐</span>
    <template v-else>
      <InkAvailability v-for="color in display.colors" :key="color" :color-no="color" />
    </template>
  </div>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import InkAvailability from './InkAvailability.vue'

const props = defineProps<{ requirements?: string | null; filmStyleJson?: string | null; colorNo?: string | null }>()
// 仅从页面已有工序资料提取展示色号；齐套与开工判断仍由后端负责。
const display = computed(() => {
  try {
    const requirements = JSON.parse(props.requirements || '{}')
    if (!requirements || typeof requirements !== 'object' || Array.isArray(requirements)) throw new Error('requirements')
    const raw = JSON.parse(props.filmStyleJson || '[]')
    const frozen = Array.isArray(raw) ? raw : raw?.styles
    if (!Array.isArray(frozen)) throw new Error('styles')
    const styles = Object.prototype.hasOwnProperty.call(requirements, 'styles') ? requirements.styles : frozen
    if (!Array.isArray(styles)) throw new Error('styles')
    const color = (style: Record<string, any>): string => {
      for (const field of ['inkColor', 'colorNo']) {
        if (Object.prototype.hasOwnProperty.call(style, field)) {
          if (style[field] != null && typeof style[field] !== 'string') throw new Error('color')
          return (style[field] ?? '').trim()
        }
      }
      return ''
    }
    const colors = styles.map((style: Record<string, any>) => {
      if (!style || typeof style !== 'object' || Array.isArray(style)) throw new Error('style')
      if ('inkColor' in style || 'colorNo' in style) return color(style)
      const source = frozen.find((item: Record<string, any>) => item && (
        (style.styleId != null && style.styleId === item.styleId) ||
        (style.styleNo != null && style.styleNo === item.styleNo && (style.versionId == null || style.versionId === item.versionId))
      ))
      return source ? color(source) : ''
    })
    return { colors: [...new Set<string>(colors.length ? colors : [(props.colorNo ?? '').trim()])], error: false }
  } catch {
    return { colors: [], error: true }
  }
})
</script>
