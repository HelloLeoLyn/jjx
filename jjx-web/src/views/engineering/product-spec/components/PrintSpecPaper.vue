<template>
  <div ref="paper" class="print-spec-paper">
    <template v-for="group in page.groups" :key="group.label">
      <table class="print-grid">
      <colgroup>
        <col style="width:31%" />
        <col style="width:17%" />
        <col style="width:18%" />
        <col style="width:18%" />
        <col style="width:16%" />
      </colgroup>
      <thead><tr><th>{{ group.symbol }} {{ group.label }}印序</th><th>色号</th><th>油墨放置区</th><th>网版放置区</th><th>备注</th></tr></thead>
      <tbody>
        <tr v-for="(row, i) in padded(group)" :key="i">
          <td v-for="field in columns" :key="field.key">
            <div class="cell-text" :data-overflow-title="`${group.label}印刷第${sequence(group, i)}道 · ${field.label}`">
              <span v-if="row && field.key === 'name'" class="print-number">{{ sequence(group, i) }}. </span>{{ value(row, field.key) }}
            </div>
          </td>
          <td v-if="i === 0" :rowspan="group.capacity" class="group-remark">
            <div class="remark-text" :style="{ height: `${(group.capacity || 1) * 26 - 8}px` }"
              :data-overflow-title="group.label + '印刷整组备注'" :data-overflow-repeat="Boolean(page.continuation)"
            >{{ group.remark }}</div>
          </td>
        </tr>
      </tbody>
      </table>
      <div v-if="groupImages(group).length" class="group-images">
      <figure v-for="(image, index) in groupImages(group)" :key="index" class="group-image">
        <img :src="image.url" :alt="image.caption" />
        <figcaption>{{ image.caption }}</figcaption>
      </figure>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { printParams, type DocPage, type PaperTextLine } from './docset'
import { useWorkSpecOverflow } from './useWorkSpecOverflow'
import { printingBinding, printingColor, printingRowName } from './workSpecProcessRows'

const props = defineProps<{ page: DocPage }>()
const emit = defineEmits<{ overflow: [lines: PaperTextLine[]] }>()
const paper = ref<HTMLElement>()
type PrintGroup = NonNullable<DocPage['groups']>[number]
const columns = [
  { key: 'name', label: '印序' }, { key: 'colorNo', label: '色号' },
  { key: 'inkNo', label: '油墨放置区' }, { key: 'screenNo', label: '网版放置区' },
]
function padded(group: PrintGroup): (Record<string, any> | null)[] {
  return Array.from({ length: group.capacity || 1 }, (_, i) => group.rows[i] || null)
}
function sequence(group: PrintGroup, index: number) { return (props.page.continuation || 0) * (group.capacity || 1) + index + 1 }
/** 图区按数据出列表（dev-20261211-018）：主图在第 1 张，其后是本页各印序行的色版图；无图不占位。 */
function groupImages(group: PrintGroup): { url: string; caption: string }[] {
  if (group.plates) return group.plates
  const images: { url: string; caption: string }[] = []
  if (group.printImage) images.push({ url: group.printImage.url, caption: '印刷主图' })
  if (group.colorImage) images.push({ url: group.colorImage.url, caption: '色版图' })
  return images
}
function value(row: Record<string, any> | null, key: string): string {
  if (!row) return ''
  if (key === 'colorNo') return printingColor(row) ?? ''
  // 网版放置区只展示网框台账的存放位置；没有位置就留空。
  const source = printingBinding(row)
  const params = printParams(source)
  if (key === 'name') return printingRowName(row)
  if (key === 'screenNo') {
    return String(source.frameLocation ?? '')
  }
  return String(params[key] ?? '')
}
const { measure } = useWorkSpecOverflow(paper, () => JSON.stringify(props.page), lines => emit('overflow', lines))
defineExpose({ measure })
</script>

<style scoped>
.print-grid { width:100%; table-layout:fixed; border-collapse:collapse; font-size:12px; }
.print-grid th { height:34px; font-size:14px; font-weight:500; padding:0 3px; border:1px solid #343434; }
.print-grid td { height:26px; padding:2px 4px; box-sizing:border-box; border:1px solid #343434; }
.print-grid + .print-grid { margin-top:-1px; }
.cell-text { height:21px; line-height:21px; overflow:hidden; white-space:pre-wrap; overflow-wrap:anywhere; position:relative; }
.print-number { font-size:10px; color:#666; }
.group-remark { vertical-align:top; }
.remark-text { line-height:20px; white-space:pre-wrap; overflow-wrap:anywhere; overflow:hidden; position:relative; }
[data-overflowing]::after { content:'续见附页'; position:absolute; bottom:0; right:0; background:#fff; padding-left:3px; color:#555; font-size:9px; line-height:12px; }
.group-images { display:flex; gap:8mm; margin:2mm 0 4mm; page-break-inside:avoid; break-inside:avoid; }
.group-image { flex:1; margin:0; text-align:center; }
.group-image img { display:block; max-width:100%; max-height:90mm; object-fit:contain; margin:0 auto; }
.group-image figcaption { font-size:10px; line-height:14px; color:#555; margin-top:2px; }
</style>
