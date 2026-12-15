import { reactive } from 'vue'
import type { FilmInkHistoryItem } from '@/api/product/film'
import {
  FilmCenterChangeStatusEnum as ChangeStatus,
  FilmCenterCopyStateEnum as CopyState,
  FilmCenterCopySourceEnum as CopySource,
  FilmCenterEffectiveModeEnum as EffectiveMode,
  FilmCenterImpactJudgmentEnum as Judgment,
  FilmCenterKitMatchEnum as KitMatch,
  FilmCenterPlateStateEnum as PlateState,
  FilmCenterStyleActionEnum as StyleAction,
  FilmCenterStyleStateEnum as StyleState,
  FilmCenterVersionStateEnum as VersionState,
  FilmCenterWorkOrderStateEnum as WorkOrderState,
  isStyleSelectable,
} from './enums'

/* ------------------------------------------------------------------ */
/* 类型                                                               */
/* ------------------------------------------------------------------ */

export interface FilmProduct {
  id: string
  code: string
  name: string
  filmNo: string
  category: string
  /** 演示用 ERP 产品主键：跳作业规范 / 打印带参用；真接口应取产品档案的 productId */
  erpProductId?: number
  updatedAt: string
  /** 完整设计图（母图，原型用 dataURL） */
  designImage?: string
}

export interface FilmVersion {
  id: string
  productId: string
  versionNo: number
  status: string
  note: string
  createdAt: string
  changeIds: string[]
}

export interface FilmStyle {
  id: string
  productId: string
  styleNo: string
  name: string
  colorNo: string
  printMethod: string
  printOptions?: string | null
  surface: string
  mesh: number
  status: string
  effectiveVersion: number
  image: string
  previousName?: string
  previousColorNo?: string
  updatedAt: string
}

export interface FilmStyleLifecycle {
  id: string
  styleId: string
  /** 对应 FilmCenterStyleActionEnum：ACTIVATE / DISABLE / VOID */
  action: string
  fromStatus: string
  toStatus: string
  operator: string
  at: string
  reason: string
}

export interface FilmChangeLine {
  id: string
  styleId: string
  oldColorNo: string
  newColorNo: string
  oldImage: string
  newImage: string
  oldVersion: number
  newVersion: number
}

export interface FilmChange {
  id: string
  no: string
  productId: string
  title: string
  status: string
  mode: string
  initiator: string
  createdAt: string
  appliedAt?: string
  lines: FilmChangeLine[]
}

export interface FilmCopyCover {
  styleId: string
  versionNo: number
  sourceChangeNo?: string
}

export interface FilmLayoutRow extends FilmCopyCover {
  x: number
  y: number
  rotation: number
}

export interface FilmImposition {
  id: string
  no: string
  name: string
  covers: FilmLayoutRow[]
  createdAt: string
}

export interface FilmCopy {
  id: string
  no: string
  /** 仅兼容历史种子；新底片不以单个产品作为归属，产品由 covers 派生。 */
  productId: string
  sourceType?: string
  impositionId?: string
  covers: FilmCopyCover[]
  status: string
  sourceLabel: string
  sourceChangeNo?: string
  location: string
  createdAt: string
}

export interface FilmPlate {
  id: string
  no: string
  productId: string
  copyId: string
  covers: FilmCopyCover[]
  status: string
  createdAt: string
  releasedAt?: string
  washedAt?: string
  scrappedAt?: string
  history?: { from: string; to: string; at: string }[]
}

export interface FilmRoute {
  id: string
  no: string
  name: string
  productId: string
  line: string
  styleIds: string[]
}

export interface FilmWorkOrder {
  id: string
  no: string
  productId: string
  quantity: number
  status: string
  dueDate: string
  styleIds: string[]
}

export interface FilmCenterUiState {
  focusProductId: string
  focusStyleId: string
  focusChangeId: string
  focusCopyId: string
  /** 从齐套/工单跳到网版页时预选该档案的可用底片（dev-20261208-164）。 */
  focusFilmNo: string
  pendingChangeStyleId: string
  pendingIssueStyleId: string
  lastIssuedCopyIds: string[]
}

export interface FilmCenterState {
  products: FilmProduct[]
  versions: FilmVersion[]
  styles: FilmStyle[]
  changes: FilmChange[]
  impositions: FilmImposition[]
  copies: FilmCopy[]
  plates: FilmPlate[]
  routes: FilmRoute[]
  workOrders: FilmWorkOrder[]
  /** 色版行状态履历（演示）：谁、何时、原因；作废后仍可查。 */
  styleLifecycle: FilmStyleLifecycle[]
  ui: FilmCenterUiState
}

/* ------------------------------------------------------------------ */
/* 演示图（本地 data URI，不上传、不请求）                             */
/* ------------------------------------------------------------------ */

export type DemoImageVariant = 'solid' | 'stripe' | 'dot' | 'grid'

function escapeXml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

export function demoFilmImage(color: string, label: string, variant: DemoImageVariant = 'stripe'): string {
  const dots = Array.from({ length: 36 }, (_, index) => {
    const cx = 12 + (index % 6) * 20
    const cy = 12 + Math.floor(index / 6) * 20
    return `<circle cx="${cx}" cy="${cy}" r="2.4" />`
  }).join('')
  const pattern =
    variant === 'dot'
      ? `<g fill="rgba(255,255,255,.22)">${dots}</g>`
      : variant === 'grid'
        ? '<path d="M0 20H120M0 40H120M0 60H120M0 80H120M0 100H120M20 0V120M40 0V120M60 0V120M80 0V120M100 0V120" stroke="rgba(255,255,255,.2)" stroke-width="1" />'
        : variant === 'solid'
          ? '<rect x="8" y="8" width="104" height="104" rx="8" fill="none" stroke="rgba(255,255,255,.25)" stroke-width="2" />'
          : '<g fill="rgba(255,255,255,.18)"><path d="M0 16h120v12H0zM0 56h120v12H0zM0 96h120v12H0z" /></g>'
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="120" height="120" viewBox="0 0 120 120"><rect width="120" height="120" rx="10" fill="${color}"/>${pattern}<text x="60" y="70" font-size="18" text-anchor="middle" fill="#ffffff" font-family="Arial, sans-serif">${escapeXml(label)}</text></svg>`
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`
}

/** 变更单「新图」可选演示图，纯本地占位，不调用上传接口。 */
export const FILM_DEMO_IMAGE_OPTIONS = [
  { id: 'gray-solid', label: '深灰实底', image: demoFilmImage('#7f8c8d', '深灰', 'solid') },
  { id: 'gray-stripe', label: '深灰斜纹', image: demoFilmImage('#7f8c8d', '深灰', 'stripe') },
  { id: 'blue-dot', label: '深蓝网点', image: demoFilmImage('#2c3e50', '深蓝', 'dot') },
  { id: 'red-grid', label: '深红网格', image: demoFilmImage('#a93226', '深红', 'grid') },
]

/* ------------------------------------------------------------------ */
/* 种子数据                                                            */
/* ------------------------------------------------------------------ */

const BLACK = '#1f1f1f'
const RED = '#b03a2e'
const SILVER = '#9aa0a6'
const GRAY = '#7f8c8d'
const GOLD = '#c9a227'

export function nowStamp(): string {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())} ${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`
}

function createFilmCenterSeed(): FilmCenterState {
  return {
    impositions: [],
    products: [
      {
        id: 'P-2612-001',
        code: 'P-2612-001',
        name: '覆膜盒',
        filmNo: 'FL-2612-001',
        category: '彩盒',
        erpProductId: 21001,
        updatedAt: '2026-12-01 14:30:00',
      },
      {
        id: 'P-2612-002',
        code: 'P-2612-002',
        name: '天地盖',
        filmNo: 'FL-2612-002',
        category: '礼盒',
        erpProductId: 21002,
        updatedAt: '2026-11-28 16:10:00',
      },
    ],
    versions: [
      {
        id: 'P-2612-001-V1',
        productId: 'P-2612-001',
        versionNo: 1,
        status: VersionState.PUBLISHED.value,
        note: '初始版本：4 个色版行全部 V1',
        createdAt: '2026-11-18 09:00:00',
        changeIds: [],
      },
      {
        id: 'P-2612-001-V2',
        productId: 'P-2612-001',
        versionNo: 2,
        status: VersionState.PUBLISHED.value,
        note: '按色版行生效：仅 ST-2612-0003 切到 V2',
        createdAt: '2026-12-01 14:30:00',
        changeIds: ['C-2612-001'],
      },
      {
        id: 'P-2612-002-V1',
        productId: 'P-2612-002',
        versionNo: 1,
        status: VersionState.PUBLISHED.value,
        note: '初始版本：2 个色版行 V1',
        createdAt: '2026-11-20 10:00:00',
        changeIds: [],
      },
      {
        id: 'P-2612-002-V2',
        productId: 'P-2612-002',
        versionNo: 2,
        status: VersionState.DRAFT.value,
        note: '草稿版本：尚未有变更行生效',
        createdAt: '2026-12-03 11:00:00',
        changeIds: [],
      },
    ],
    styles: [
      {
        id: 'ST-2612-0001',
        productId: 'P-2612-001',
        styleNo: 'ST-2612-0001',
        name: '覆黑',
        colorNo: '9001',
        printMethod: '丝印',
        surface: '哑光',
        mesh: 300,
        status: StyleState.CHANGING.value,
        effectiveVersion: 1,
        image: demoFilmImage(BLACK, '9001'),
        updatedAt: '2026-12-06 09:15:00',
      },
      {
        id: 'ST-2612-0002',
        productId: 'P-2612-001',
        styleNo: 'ST-2612-0002',
        name: '覆红',
        colorNo: '9002',
        printMethod: '丝印',
        surface: '亮光',
        mesh: 350,
        status: StyleState.EFFECTIVE.value,
        effectiveVersion: 1,
        image: demoFilmImage(RED, '9002'),
        updatedAt: '2026-11-18 09:00:00',
      },
      {
        id: 'ST-2612-0003',
        productId: 'P-2612-001',
        styleNo: 'ST-2612-0003',
        name: '深灰',
        previousName: '黑色',
        colorNo: '9005',
        previousColorNo: '9001',
        printMethod: '丝印',
        surface: '哑光',
        mesh: 300,
        status: StyleState.EFFECTIVE.value,
        effectiveVersion: 2,
        image: demoFilmImage(GRAY, '9005'),
        updatedAt: '2026-12-01 14:30:00',
      },
      {
        id: 'ST-2612-0004',
        productId: 'P-2612-001',
        styleNo: 'ST-2612-0004',
        name: '银色',
        colorNo: '9003',
        printMethod: '丝印',
        surface: '金属光',
        mesh: 420,
        status: StyleState.EFFECTIVE.value,
        effectiveVersion: 1,
        image: demoFilmImage(SILVER, '9003'),
        updatedAt: '2026-11-18 09:00:00',
      },
      {
        id: 'ST-2612-0101',
        productId: 'P-2612-002',
        styleNo: 'ST-2612-0101',
        name: '覆黑',
        colorNo: '9001',
        printMethod: '丝印',
        surface: '哑光',
        mesh: 300,
        status: StyleState.EFFECTIVE.value,
        effectiveVersion: 1,
        image: demoFilmImage(BLACK, '9001'),
        updatedAt: '2026-11-20 10:00:00',
      },
      {
        id: 'ST-2612-0102',
        productId: 'P-2612-002',
        styleNo: 'ST-2612-0102',
        name: '烫金',
        colorNo: '9010',
        printMethod: '烫金',
        surface: '亮光',
        mesh: 250,
        status: StyleState.EFFECTIVE.value,
        effectiveVersion: 1,
        image: demoFilmImage(GOLD, '9010'),
        updatedAt: '2026-11-20 10:00:00',
      },
    ],
    changes: [
      {
        id: 'C-2612-001',
        no: 'C-2612-001',
        productId: 'P-2612-001',
        title: 'ST-2612-0003 黑色改深灰',
        status: ChangeStatus.EFFECTIVE.value,
        mode: EffectiveMode.USE_UP.value,
        initiator: '陈工',
        createdAt: '2026-12-01 10:00:00',
        appliedAt: '2026-12-01 14:30:00',
        lines: [
          {
            id: 'CL-2612-001',
            styleId: 'ST-2612-0003',
            oldColorNo: '9001',
            newColorNo: '9005',
            oldImage: demoFilmImage(BLACK, '9001'),
            newImage: demoFilmImage(GRAY, '9005'),
            oldVersion: 1,
            newVersion: 2,
          },
        ],
      },
      {
        id: 'C-2612-002',
        no: 'C-2612-002',
        productId: 'P-2612-001',
        title: 'ST-2612-0001 覆黑改深红',
        status: ChangeStatus.DRAFT.value,
        mode: EffectiveMode.USE_UP.value,
        initiator: '林工',
        createdAt: '2026-12-06 09:15:00',
        lines: [
          {
            id: 'CL-2612-002',
            styleId: 'ST-2612-0001',
            oldColorNo: '9001',
            newColorNo: '9012',
            oldImage: demoFilmImage(BLACK, '9001'),
            newImage: demoFilmImage('#7b241c', '9012'),
            oldVersion: 1,
            newVersion: 2,
          },
        ],
      },
    ],
    copies: [
      {
        id: 'CP-2612-0001',
        no: 'CP-2612-0001',
        productId: 'P-2612-001',
        covers: [
          { styleId: 'ST-2612-0001', versionNo: 1 },
          { styleId: 'ST-2612-0002', versionNo: 1 },
          { styleId: 'ST-2612-0003', versionNo: 1 },
        ],
        status: CopyState.AVAILABLE.value,
        sourceLabel: '初始出片 · 一张片覆盖 3 行',
        location: 'A 架 · 01 格',
        createdAt: '2026-11-20 15:00:00',
      },
      {
        id: 'CP-2612-0002',
        no: 'CP-2612-0002',
        productId: 'P-2612-001',
        covers: [{ styleId: 'ST-2612-0003', versionNo: 2 }],
        status: CopyState.AVAILABLE.value,
        sourceLabel: '变更重出 · ST-2612-0003 V2',
        sourceChangeNo: 'C-2612-001',
        location: 'A 架 · 02 格',
        createdAt: '2026-12-01 15:10:00',
      },
      {
        id: 'CP-2612-0003',
        no: 'CP-2612-0003',
        productId: 'P-2612-001',
        covers: [{ styleId: 'ST-2612-0004', versionNo: 1 }],
        status: CopyState.SCRAPPED.value,
        sourceLabel: '初始出片 · ST-2612-0004 V1（已用完）',
        location: '历史资料柜',
        createdAt: '2026-11-20 15:00:00',
      },
    ],
    plates: [
      {
        id: 'PL-2612-0001',
        no: 'PL-2612-0001',
        productId: 'P-2612-001',
        copyId: 'CP-2612-0001',
        covers: [
          { styleId: 'ST-2612-0001', versionNo: 1 },
          { styleId: 'ST-2612-0002', versionNo: 1 },
          { styleId: 'ST-2612-0003', versionNo: 1 },
        ],
        status: PlateState.RELEASED.value,
        createdAt: '2026-11-21 09:20:00',
        releasedAt: '2026-11-21 09:20:00',
      },
      {
        id: 'PL-2612-0002',
        no: 'PL-2612-0002',
        productId: 'P-2612-001',
        copyId: 'CP-2612-0001',
        covers: [{ styleId: 'ST-2612-0002', versionNo: 1 }],
        status: PlateState.RELEASED.value,
        createdAt: '2026-11-26 13:40:00',
        releasedAt: '2026-11-26 13:40:00',
      },
      {
        id: 'PL-2612-0003',
        no: 'PL-2612-0003',
        productId: 'P-2612-001',
        copyId: 'CP-2612-0002',
        covers: [{ styleId: 'ST-2612-0003', versionNo: 2 }],
        status: PlateState.WASHED.value,
        createdAt: '2026-12-02 08:30:00',
        releasedAt: '2026-12-02 08:30:00',
        washedAt: '2026-12-05 17:00:00',
      },
    ],
    routes: [
      {
        id: 'RT-2612-001',
        no: 'RT-2612-001',
        name: '覆膜盒 · 面纸印刷',
        productId: 'P-2612-001',
        line: '印刷一线',
        styleIds: ['ST-2612-0001', 'ST-2612-0002', 'ST-2612-0003', 'ST-2612-0004'],
      },
      {
        id: 'RT-2612-002',
        no: 'RT-2612-002',
        name: '覆膜盒 · 局部 UV',
        productId: 'P-2612-001',
        line: '印刷二线',
        styleIds: ['ST-2612-0003', 'ST-2612-0004'],
      },
      {
        id: 'RT-2612-003',
        no: 'RT-2612-003',
        name: '天地盖 · 面纸印刷',
        productId: 'P-2612-002',
        line: '印刷一线',
        styleIds: ['ST-2612-0101', 'ST-2612-0102'],
      },
    ],
    workOrders: [
      {
        id: 'WO-2612-0101',
        no: 'WO-2612-0101',
        productId: 'P-2612-001',
        quantity: 12000,
        status: WorkOrderState.IN_PROGRESS.value,
        dueDate: '2026-12-12',
        styleIds: ['ST-2612-0001', 'ST-2612-0002', 'ST-2612-0003'],
      },
      {
        id: 'WO-2612-0102',
        no: 'WO-2612-0102',
        productId: 'P-2612-001',
        quantity: 8000,
        status: WorkOrderState.PLANNED.value,
        dueDate: '2026-12-18',
        styleIds: ['ST-2612-0002', 'ST-2612-0004'],
      },
      {
        id: 'WO-2612-0103',
        no: 'WO-2612-0103',
        productId: 'P-2612-002',
        quantity: 5000,
        status: WorkOrderState.IN_PROGRESS.value,
        dueDate: '2026-12-15',
        styleIds: ['ST-2612-0101', 'ST-2612-0102'],
      },
    ],
    styleLifecycle: [],
    ui: {
      focusProductId: 'P-2612-001',
      focusStyleId: 'ST-2612-0001',
      focusChangeId: 'C-2612-001',
      focusCopyId: 'CP-2612-0001',
      focusFilmNo: '',
      pendingIssueStyleId: '',
      pendingChangeStyleId: '',
      lastIssuedCopyIds: [],
    },
  }
}

/** 模块级 reactive 单例：SPA 内跨页保持；刷新页面即回到种子数据。 */
export const filmCenterStore = reactive<FilmCenterState>(createFilmCenterSeed())

/** 测试 / 重新演示用：恢复种子数据。 */
export function resetFilmDemoData() {
  Object.assign(filmCenterStore, createFilmCenterSeed())
}

/* ------------------------------------------------------------------ */
/* 通用查询                                                            */
/* ------------------------------------------------------------------ */

export function productById(productId: string): FilmProduct | undefined {
  return filmCenterStore.products.find((row) => row.id === productId)
}

export function styleById(styleId: string): FilmStyle | undefined {
  return filmCenterStore.styles.find((row) => row.id === styleId)
}

export function changeById(changeId: string): FilmChange | undefined {
  return filmCenterStore.changes.find((row) => row.id === changeId)
}

export function copyById(copyId: string): FilmCopy | undefined {
  return filmCenterStore.copies.find((row) => row.id === copyId)
}

export function plateById(plateId: string): FilmPlate | undefined {
  return filmCenterStore.plates.find((row) => row.id === plateId)
}

export function productStyles(productId: string): FilmStyle[] {
  return filmCenterStore.styles.filter((row) => row.productId === productId)
}

export function productVersions(productId: string): FilmVersion[] {
  return filmCenterStore.versions
    .filter((row) => row.productId === productId)
    .slice()
    .sort((left, right) => left.versionNo - right.versionNo)
}

export function productChanges(productId?: string): FilmChange[] {
  return filmCenterStore.changes.filter((row) => !productId || row.productId === productId)
}

export function productCopies(productId: string): FilmCopy[] {
  return filmCenterStore.copies.filter((row) => coveredProductIds(row.covers).includes(productId))
}

export function productPlates(productId: string): FilmPlate[] {
  return filmCenterStore.plates.filter((row) => coveredProductIds(row.covers).includes(productId))
}

export function latestVersionNo(productId: string): number {
  return Math.max(1, ...productVersions(productId).map((row) => row.versionNo))
}

export function publishedVersionNo(productId: string): number {
  const rows = productVersions(productId).filter((row) => row.status === VersionState.PUBLISHED.value)
  return rows.length ? Math.max(...rows.map((row) => row.versionNo)) : 1
}

export function versionByNo(productId: string, versionNo: number): FilmVersion | undefined {
  return productVersions(productId).find((row) => row.versionNo === versionNo)
}

export function styleLabel(styleId: string): string {
  const style = styleById(styleId)
  return style ? `${style.styleNo} ${style.name}` : styleId
}

export function copyVersionLabel(copy: FilmCopy): string {
  const versions = Array.from(new Set(copy.covers.map((row) => row.versionNo))).sort((left, right) => left - right)
  return versions.map((row) => `V${row}`).join(' / ')
}

export function plateVersionLabel(plate: FilmPlate): string {
  const versions = Array.from(new Set(plate.covers.map((row) => row.versionNo))).sort((left, right) => left - right)
  return versions.map((row) => `V${row}`).join(' / ')
}

/* ------------------------------------------------------------------ */
/* 覆盖关系查询                                                        */
/* ------------------------------------------------------------------ */

export function copiesCoveringStyle(styleId: string, versionNo: number, includeScrapped = false): FilmCopy[] {
  return filmCenterStore.copies.filter((copy) => {
    if (!includeScrapped && copy.status === CopyState.SCRAPPED.value) return false
    return copy.covers.some((cover) => cover.styleId === styleId && cover.versionNo === versionNo)
  })
}

export function platesCoveringStyle(styleId: string, versionNo: number, includeWashed = false): FilmPlate[] {
  return filmCenterStore.plates.filter((plate) => {
    if (!includeWashed && plate.status !== PlateState.RELEASED.value) return false
    return plate.covers.some((cover) => cover.styleId === styleId && cover.versionNo === versionNo)
  })
}

export function availableCopiesForStyle(style: FilmStyle): FilmCopy[] {
  return copiesCoveringStyle(style.id, style.effectiveVersion).filter(
    (copy) => copy.status === CopyState.AVAILABLE.value
  )
}

export function availablePlatesForStyle(style: FilmStyle): FilmPlate[] {
  return platesCoveringStyle(style.id, style.effectiveVersion)
}

/* ------------------------------------------------------------------ */
/* 版本历史                                                            */
/* ------------------------------------------------------------------ */

export interface StyleVersionHistoryItem {
  versionNo: number
  colorNo: string
  title: string
  at: string
  changeNo?: string
  current: boolean
  effective: boolean
}

export function styleVersionHistory(style: FilmStyle): StyleVersionHistoryItem[] {
  const versions = productVersions(style.productId).filter((row) => row.versionNo <= style.effectiveVersion)
  const changes = productChanges(style.productId)
  const items: StyleVersionHistoryItem[] = []
  versions.forEach((version, index) => {
    const change = changes.find(
      (row) =>
        row.status === ChangeStatus.EFFECTIVE.value &&
        row.lines.some((line) => line.styleId === style.id && line.newVersion === version.versionNo)
    )
    const line = change?.lines.find((row) => row.styleId === style.id)
    if (line && change) {
      items.push({
        versionNo: version.versionNo,
        colorNo: line.newColorNo,
        title: `${change.no} ${change.title}`,
        at: change.appliedAt || version.createdAt,
        changeNo: change.no,
        current: style.effectiveVersion === version.versionNo,
        effective: true,
      })
      return
    }
    if (index === 0) {
      items.push({
        versionNo: version.versionNo,
        colorNo: style.previousColorNo || style.colorNo,
        title: '初始发布',
        at: version.createdAt,
        current: style.effectiveVersion === version.versionNo,
        effective: true,
      })
    }
  })
  return items
}

/* ------------------------------------------------------------------ */
/* 变更影响面                                                          */
/* ------------------------------------------------------------------ */

export interface ChangeImpactJudgment {
  line: FilmChangeLine
  style: FilmStyle
  judgment: string
  reason: string
}

export interface ChangeImpact {
  change: FilmChange
  routes: FilmRoute[]
  workOrders: FilmWorkOrder[]
  plates: FilmPlate[]
  judgments: ChangeImpactJudgment[]
}

export function judgeChangeLine(change: FilmChange, line: FilmChangeLine): ChangeImpactJudgment {
  const style = styleById(line.styleId)
  const oldCopy = copiesCoveringStyle(line.styleId, line.oldVersion, true).find(
    (copy) => copy.status === CopyState.AVAILABLE.value
  )
  if (change.mode === EffectiveMode.IMMEDIATE.value) {
    return {
      line,
      style: style as FilmStyle,
      judgment: Judgment.REMAKE.value,
      reason: `立即切换：V${line.oldVersion} 旧片不可再投，需重制 V${line.newVersion} 片`,
    }
  }
  if (oldCopy) {
    return {
      line,
      style: style as FilmStyle,
      judgment: Judgment.REUSABLE.value,
      reason: `旧料用完：V${line.oldVersion} 旧片 ${oldCopy.no} 仍可用，用完前继续投`,
    }
  }
  return {
    line,
    style: style as FilmStyle,
    judgment: Judgment.REMAKE.value,
    reason: `V${line.oldVersion} 旧片已用完或报废，需重制 V${line.newVersion} 片`,
  }
}

export function changeImpact(changeId: string): ChangeImpact | undefined {
  const change = changeById(changeId)
  if (!change) return undefined
  const styleIds = change.lines.map((line) => line.styleId)
  const routes = filmCenterStore.routes.filter(
    (route) => route.productId === change.productId && route.styleIds.some((id) => styleIds.includes(id))
  )
  const workOrders = filmCenterStore.workOrders.filter(
    (order) => order.productId === change.productId && order.styleIds.some((id) => styleIds.includes(id))
  )
  const plates = productPlates(change.productId).filter((plate) =>
    plate.covers.some((cover) => styleIds.includes(cover.styleId))
  )
  return {
    change,
    routes,
    workOrders,
    plates,
    judgments: change.lines.map((line) => judgeChangeLine(change, line)),
  }
}

/* ------------------------------------------------------------------ */
/* 齐套匹配                                                            */
/* ------------------------------------------------------------------ */

export interface KitMatchRow {
  style: FilmStyle
  requiredVersion: number
  kind: string
  plate?: FilmPlate
  candidates: FilmPlate[]
  reason: string
}

function pickRulePlate(candidates: FilmPlate[]): FilmPlate {
  return candidates
    .slice()
    .sort((left, right) => {
      if (left.covers.length !== right.covers.length) return left.covers.length - right.covers.length
      const timeCompare = left.createdAt.localeCompare(right.createdAt)
      if (timeCompare !== 0) return timeCompare
      return left.no.localeCompare(right.no)
    })[0]
}

export function kitMatches(productId: string): KitMatchRow[] {
  const plates = productPlates(productId).filter((plate) => plate.status === PlateState.RELEASED.value)
  const changes = productChanges(productId)
  return productStyles(productId).map((style) => {
    const requiredVersion = style.effectiveVersion
    const candidates = plates.filter((plate) =>
      plate.covers.some((cover) => cover.styleId === style.id && cover.versionNo === requiredVersion)
    )
    if (candidates.length === 1) {
      const plate = candidates[0]
      return {
        style,
        requiredVersion,
        kind: KitMatch.UNIQUE.value,
        plate,
        candidates,
        reason: `唯一匹配：${plate.no} 覆盖 ${plate.covers.length} 个色版，版本 V${requiredVersion}`,
      }
    }
    if (candidates.length > 1) {
      const plate = pickRulePlate(candidates)
      return {
        style,
        requiredVersion,
        kind: KitMatch.RULE.value,
        plate,
        candidates,
        reason: `多候选（${candidates.map((row) => row.no).join('、')}）：按「覆盖色版最少 + 登记最早」选 ${plate.no}（覆盖 ${plate.covers.length} 个色版）`,
      }
    }

    const useUpChange = changes.find(
      (change) =>
        change.status === ChangeStatus.EFFECTIVE.value &&
        change.mode === EffectiveMode.USE_UP.value &&
        change.lines.some((line) => line.styleId === style.id && line.newVersion === requiredVersion)
    )
    const appliedLine = useUpChange?.lines.find((line) => line.styleId === style.id)
    const oldVersion = appliedLine?.oldVersion ?? requiredVersion - 1
    const oldCopy = copiesCoveringStyle(style.id, oldVersion).find(
      (copy) => copy.status === CopyState.AVAILABLE.value
    )
    const oldPlates = oldVersion < requiredVersion ? platesCoveringStyle(style.id, oldVersion) : []
    if (useUpChange && oldCopy && oldPlates.length) {
      const plate = oldPlates
        .slice()
        .sort((left, right) => left.createdAt.localeCompare(right.createdAt))[0]
      return {
        style,
        requiredVersion,
        kind: KitMatch.CARRY_OVER.value,
        plate,
        candidates: oldPlates,
        reason: `变更单 ${useUpChange.no}（旧料用完）：V${oldVersion} 旧片 ${oldCopy.no} 仍可用，沿用 ${plate.no}，旧料用完前不切换`,
      }
    }

    const atRequired = copiesCoveringStyle(style.id, requiredVersion, true)
    const usableAtRequired = atRequired.filter((copy) => copy.status !== CopyState.SCRAPPED.value)
    const scrappedAtRequired = atRequired.find((copy) => copy.status === CopyState.SCRAPPED.value)
    const washed = productPlates(productId).find(
      (plate) =>
        plate.status === PlateState.WASHED.value &&
        plate.covers.some((cover) => cover.styleId === style.id && cover.versionNo === requiredVersion)
    )
    if (usableAtRequired.length && washed) {
      return {
        style,
        requiredVersion,
        kind: KitMatch.GAP.value,
        candidates: [],
        reason: `色版 ${style.styleNo} 需要 V${requiredVersion} 的片：有底片 ${usableAtRequired[0].no}，但 ${washed.no} 已洗版，需重新晒版`,
      }
    }
    if (scrappedAtRequired) {
      return {
        style,
        requiredVersion,
        kind: KitMatch.GAP.value,
        candidates: [],
        reason: `色版 ${style.styleNo} 需要 V${requiredVersion} 的片：旧片 ${scrappedAtRequired.no} 已用完（报废），需重出`,
      }
    }
    if (useUpChange && oldCopy) {
      return {
        style,
        requiredVersion,
        kind: KitMatch.GAP.value,
        candidates: [],
        reason: `色版 ${style.styleNo} 需要 V${requiredVersion} 的片：V${oldVersion} 旧片 ${oldCopy.no} 可用，但无可用旧网版，需晒版后沿用`,
      }
    }
    const immediate = changes.find(
      (change) =>
        change.status === ChangeStatus.EFFECTIVE.value &&
        change.mode === EffectiveMode.IMMEDIATE.value &&
        change.lines.some((line) => line.styleId === style.id && line.newVersion === requiredVersion)
    )
    return {
      style,
      requiredVersion,
      kind: KitMatch.GAP.value,
      candidates: [],
      reason: `色版 ${style.styleNo} 需要 V${requiredVersion} 的片：无可用底片${immediate ? '（变更立即切换，旧片不可沿用）' : ''}，需重出`,
    }
  })
}

/* ------------------------------------------------------------------ */
/* 出片 / 晒版                                                         */
/* ------------------------------------------------------------------ */

export type IssueVersionMode = 'ROW' | 'V1' | 'V2'

export interface IssueFilmInput {
  productId: string
  styleIds: string[]
  versionMode: IssueVersionMode
}

function nextCopyNo(): string {
  const max = Math.max(
    0,
    ...filmCenterStore.copies.map((row) => Number(row.no.split('-').pop() || 0)).filter((row) => Number.isFinite(row))
  )
  return `CP-2612-${String(max + 1).padStart(4, '0')}`
}

function nextPlateNo(): string {
  const max = Math.max(
    0,
    ...filmCenterStore.plates.map((row) => Number(row.no.split('-').pop() || 0)).filter((row) => Number.isFinite(row))
  )
  return `PL-2612-${String(max + 1).padStart(4, '0')}`
}

function nextChangeNo(): string {
  const max = Math.max(
    0,
    ...filmCenterStore.changes.map((row) => Number(row.no.split('-').pop() || 0)).filter((row) => Number.isFinite(row))
  )
  return `C-2612-${String(max + 1).padStart(3, '0')}`
}

/** 实物可覆盖多个产品，产品仅由色版集合派生。 */
export function coveredProductIds(covers: FilmCopyCover[]): string[] {
  return [...new Set(covers.map((cover) => styleById(cover.styleId)?.productId).filter((id): id is string => !!id))]
}

export function coveredProductLabel(covers: FilmCopyCover[]): string {
  return coveredProductIds(covers).map((id) => productById(id)?.name || id).join('、')
}

export function changeNoForStyle(styleId: string, versionNo: number): string {
  return filmCenterStore.changes.find((change) =>
    change.status === ChangeStatus.EFFECTIVE.value &&
    change.lines.some((line) => line.styleId === styleId && line.newVersion === versionNo)
  )?.no || ''
}

function validateCovers(covers: FilmCopyCover[]) {
  if (!covers.length) throw new Error('请至少选择一个色版行')
  if (new Set(covers.map((row) => row.styleId)).size !== covers.length) throw new Error('色版行不能重复')
  for (const cover of covers) {
    const style = styleById(cover.styleId)
    if (!style) throw new Error('色版行不存在')
    if (style.status === StyleState.DISABLED.value) throw new Error('已停用色版不能出片')
    const version = versionByNo(style.productId, cover.versionNo)
    if (!version || version.status !== VersionState.PUBLISHED.value) throw new Error('来源版本不存在或尚未发布')
  }
}

export function createFilmImposition(name: string, rows: FilmLayoutRow[]): FilmImposition {
  if (!name.trim()) throw new Error('请填写拼版名称')
  validateCovers(rows)
  if (rows.some((row) => ![row.x, row.y, row.rotation].every(Number.isFinite) || row.x < 0 || row.y < 0 || row.rotation < 0 || row.rotation >= 360)) {
    throw new Error('版面坐标必须为非负数，旋转角度需在0至360度之间')
  }
  const no = `IM-2612-${String(filmCenterStore.impositions.length + 1).padStart(4, '0')}`
  const imposition: FilmImposition = {
    id: no, no, name: name.trim(), createdAt: nowStamp(),
    covers: rows.map((row) => ({ ...row, sourceChangeNo: changeNoForStyle(row.styleId, row.versionNo) })),
  }
  filmCenterStore.impositions.unshift(imposition)
  return imposition
}

function createPhysicalCopy(covers: FilmCopyCover[], sourceType: string, imposition?: FilmImposition): FilmCopy {
  validateCovers(covers)
  const no = nextCopyNo()
  const snapshot = covers.map((row) => ({ ...row }))
  const changes = [...new Set(snapshot.map((row) => row.sourceChangeNo).filter(Boolean))]
  const copy: FilmCopy = {
    id: no, no, productId: '', sourceType, impositionId: imposition?.id,
    covers: snapshot, status: CopyState.AVAILABLE.value,
    sourceLabel: imposition ? `拼版 ${imposition.no} · ${imposition.name}` : `色版行出片（${covers.length} 行）`,
    sourceChangeNo: changes.length === 1 ? changes[0] : undefined,
    location: 'A 架 · 待上架', createdAt: nowStamp(),
  }
  filmCenterStore.copies.unshift(copy)
  filmCenterStore.ui.lastIssuedCopyIds = [copy.id]
  filmCenterStore.ui.focusProductId = coveredProductIds(copy.covers)[0] || ''
  filmCenterStore.ui.focusCopyId = copy.id
  return copy
}

export function issueFilmCopies(input: IssueFilmInput): FilmCopy {
  if (!input.styleIds.length) throw new Error('请至少勾选一个色版行')
  const covers = input.styleIds.map((styleId) => {
    const style = styleById(styleId)
    if (!style || style.productId !== input.productId) throw new Error('色版行不属于当前产品')
    const versionNo = input.versionMode === 'ROW' ? style.effectiveVersion : Number(input.versionMode.slice(1))
    return { styleId, versionNo, sourceChangeNo: changeNoForStyle(styleId, versionNo) }
  })
  return createPhysicalCopy(covers, CopySource.STYLE_ROWS.value)
}

export function issueFromImposition(impositionId: string): FilmCopy {
  const imposition = filmCenterStore.impositions.find((row) => row.id === impositionId)
  if (!imposition) throw new Error('请选择已有拼版')
  return createPhysicalCopy(imposition.covers, CopySource.IMPOSITION.value, imposition)
}

export function plateFromCopy(copyId: string, actualStyleIds?: string[]): FilmPlate {
  const copy = copyById(copyId)
  if (!copy) throw new Error('未找到底片')
  if (copy.status !== CopyState.AVAILABLE.value) throw new Error('只有「可用」底片才能晒版')
  const ids = actualStyleIds ?? copy.covers.map((cover) => cover.styleId)
  if (!ids.length) throw new Error('请勾选本次实际覆盖的色版')
  if (new Set(ids).size !== ids.length || ids.some((id) => !copy.covers.some((cover) => cover.styleId === id))) {
    throw new Error('实际覆盖色版必须属于来源底片且不能重复')
  }
  const now = nowStamp()
  const no = nextPlateNo()
  const plate: FilmPlate = {
    id: no, no, productId: '', copyId: copy.id,
    covers: copy.covers.filter((cover) => ids.includes(cover.styleId)).map((cover) => ({ ...cover })),
    status: PlateState.RELEASED.value, createdAt: now, releasedAt: now, history: [],
  }
  filmCenterStore.plates.unshift(plate)
  filmCenterStore.ui.focusProductId = coveredProductIds(plate.covers)[0] || ''
  filmCenterStore.ui.focusCopyId = copy.id
  return plate
}

export function washFilmPlate(plateId: string): FilmPlate {
  const plate = filmCenterStore.plates.find((row) => row.id === plateId)
  if (!plate || plate.status !== PlateState.RELEASED.value) throw new Error('只有已放行网版可以洗版')
  const at = nowStamp()
  plate.history = [...(plate.history || []), { from: plate.status, to: PlateState.WASHED.value, at }]
  plate.status = PlateState.WASHED.value
  plate.washedAt = at
  return plate
}

export function scrapFilmPlate(plateId: string): FilmPlate {
  const plate = filmCenterStore.plates.find((row) => row.id === plateId)
  if (!plate || (plate.status !== PlateState.RELEASED.value && plate.status !== PlateState.WASHED.value)) throw new Error('该网版不能报废')
  const at = nowStamp()
  plate.history = [...(plate.history || []), { from: plate.status, to: PlateState.SCRAPPED.value, at }]
  plate.status = PlateState.SCRAPPED.value
  plate.scrappedAt = at
  return plate
}

/* ------------------------------------------------------------------ */
/* 变更单提交                                                          */
/* ------------------------------------------------------------------ */

export interface SubmitChangeInput {
  styleId: string
  newColorNo: string
  newImage?: string
  mode: string
  applyNow: boolean
  title?: string
}

export function draftChangeForStyle(styleId: string): FilmChange | undefined {
  return filmCenterStore.changes.find(
    (change) => change.status === ChangeStatus.DRAFT.value && change.lines.some((line) => line.styleId === styleId)
  )
}

export function submitStyleChange(input: SubmitChangeInput): FilmChange {
  const style = styleById(input.styleId)
  if (!style) throw new Error('未找到色版行')
  const colorNo = input.newColorNo.trim()
  if (!colorNo) throw new Error('请填写新色号')
  const versionNo = latestVersionNo(style.productId)
  const now = nowStamp()
  const image = input.newImage || demoFilmImage(GRAY, colorNo, 'solid')
  let change = draftChangeForStyle(style.id)
  if (!change) {
    change = {
      id: `C-${now.replace(/[^0-9]/g, '').slice(-8)}-${style.id.slice(-4)}`,
      no: nextChangeNo(),
      productId: style.productId,
      title: `${style.styleNo} ${style.name} 改色`,
      status: ChangeStatus.DRAFT.value,
      mode: input.mode,
      initiator: '当前用户（演示）',
      createdAt: now,
      lines: [],
    }
    filmCenterStore.changes.unshift(change)
  }
  const previousLine = change.lines.find((line) => line.styleId === style.id)
  change.title = input.title?.trim() || `${style.styleNo} ${style.name} 改色`
  change.mode = input.mode
  change.lines = [
    {
      id: previousLine?.id || `CL-${now.replace(/[^0-9]/g, '').slice(-8)}`,
      styleId: style.id,
      oldColorNo: previousLine?.oldColorNo || style.colorNo,
      newColorNo: colorNo,
      oldImage: previousLine?.oldImage || style.image,
      newImage: image,
      oldVersion: previousLine?.oldVersion || style.effectiveVersion,
      newVersion: versionNo,
    },
  ]
  if (input.applyNow) {
    change.status = ChangeStatus.EFFECTIVE.value
    change.appliedAt = now
    style.colorNo = colorNo
    style.image = image
    style.effectiveVersion = versionNo
    style.status = StyleState.EFFECTIVE.value
    style.updatedAt = now
    const version = versionByNo(style.productId, versionNo)
    if (version) {
      version.status = VersionState.PUBLISHED.value
      if (!version.changeIds.includes(change.no)) version.changeIds.push(change.no)
    }
    const product = productById(style.productId)
    if (product) product.updatedAt = now
  } else {
    change.status = ChangeStatus.DRAFT.value
    style.status = StyleState.CHANGING.value
  }
  filmCenterStore.ui.focusChangeId = change.id
  filmCenterStore.ui.pendingChangeStyleId = ''
  return change
}

/** 台账「改色」入口：记录待预选色版行，由变更单页读取。 */
export function openChangeForStyle(styleId: string) {
  const style = styleById(styleId)
  if (!style) return
  filmCenterStore.ui.pendingChangeStyleId = style.id
  filmCenterStore.ui.focusStyleId = style.id
  filmCenterStore.ui.focusProductId = style.productId
}

/* ------------------------------------------------------------------ */
/* 整链追溯                                                            */
/* ------------------------------------------------------------------ */

export type TraceNodeKind = 'product' | 'film' | 'style' | 'version' | 'change' | 'imposition' | 'copy' | 'plate'

export interface TraceNode {
  key: string
  label: string
  kind: TraceNodeKind
  refId: string
  detail: { label: string; value: string }[]
  children?: TraceNode[]
}

export function buildTraceTree(productId: string): TraceNode[] {
  const product = productById(productId)
  if (!product) return []
  const versions = productVersions(productId)
  const changes = productChanges(productId)
  const styles = productStyles(productId)
  const copies = productCopies(productId)
  const plates = productPlates(productId)

  const filmChildren: TraceNode[] = styles.map((style) => {
    const versionNodes: TraceNode[] = versions
      .filter((version) => version.versionNo <= style.effectiveVersion || copies.some((copy) => copy.covers.some((cover) => cover.styleId === style.id && cover.versionNo === version.versionNo)))
      .map((version) => {
        const change = changes.find(
          (row) =>
            row.status === ChangeStatus.EFFECTIVE.value &&
            row.lines.some((line) => line.styleId === style.id && line.newVersion === version.versionNo)
        )
        const children: TraceNode[] = []
        const copyNodeFor = (copy: FilmCopy): TraceNode => {
          const copyChildren: TraceNode[] = plates
            .filter(
              (plate) =>
                plate.copyId === copy.id &&
                plate.covers.some(
                  (cover) => cover.styleId === style.id && cover.versionNo === version.versionNo
                )
            )
            .map((plate) => ({
              key: `plate-${plate.id}-${style.id}-V${version.versionNo}`,
              label: `网版 ${plate.no} · ${PlateState.getLabel(plate.status)}`,
              kind: 'plate',
              refId: plate.id,
              detail: [
                { label: '网版号', value: plate.no },
                { label: '状态', value: PlateState.getLabel(plate.status) },
                { label: '来源底片', value: copy.no },
                { label: '覆盖色版', value: plate.covers.map((cover) => styleLabel(cover.styleId)).join('、') },
                { label: '晒版时间', value: plate.createdAt },
                { label: '洗版时间', value: plate.washedAt || '—' },
                { label: '报废时间', value: plate.scrappedAt || '—' },
                { label: '操作履历', value: (plate.history || []).map((item) => `${PlateState.getLabel(item.from)}→${PlateState.getLabel(item.to)} ${item.at}`).join('；') || '—' },
              ],
              children: [],
            }))
          const node: TraceNode = {
            key: `copy-${copy.id}-${style.id}-V${version.versionNo}`,
            label: `底片 ${copy.no} · ${CopyState.getLabel(copy.status)}`,
            kind: 'copy',
            refId: copy.id,
            detail: [
              { label: '片号', value: copy.no },
              { label: '状态', value: CopyState.getLabel(copy.status) },
              { label: '来源', value: copy.sourceLabel },
              { label: '变更单', value: copy.sourceChangeNo || '—' },
              { label: '覆盖色版', value: copy.covers.map((cover) => `${styleLabel(cover.styleId)} V${cover.versionNo}`).join('、') },
              { label: '登记时间', value: copy.createdAt },
            ],
            children: copyChildren,
          }
          const imposition = filmCenterStore.impositions.find((row) => row.id === copy.impositionId)
          if (!imposition) return node
          return {
            key: `imposition-${imposition.id}-${style.id}-V${version.versionNo}-${copy.id}`,
            kind: 'imposition', refId: imposition.id, label: `拼版 ${imposition.no} ${imposition.name}`,
            detail: [
              { label: '拼版号', value: imposition.no },
              { label: '来源产品', value: coveredProductLabel(imposition.covers) },
              { label: '版面位置', value: imposition.covers.map((row) => `${styleLabel(row.styleId)} V${row.versionNo} (${row.x},${row.y}) ${row.rotation}°`).join('；') },
            ], children: [node],
          }
        }
        const relatedCopies = copies.filter((copy) =>
          copy.covers.some((cover) => cover.styleId === style.id && cover.versionNo === version.versionNo)
        )
        if (change) {
          const changeCopies = relatedCopies.filter((copy) => (copy.sourceChangeNo === change.no || copy.covers.some((cover) => cover.styleId === style.id && cover.sourceChangeNo === change.no)))
          children.push({
            key: `change-${change.id}-${style.id}-V${version.versionNo}`,
            label: `变更单 ${change.no}`,
            kind: 'change',
            refId: change.id,
            detail: [
              { label: '单号', value: change.no },
              { label: '标题', value: change.title },
              { label: '状态', value: ChangeStatus.getLabel(change.status) },
              { label: '生效方式', value: EffectiveMode.getLabel(change.mode) },
              { label: '发起人', value: change.initiator },
              { label: '生效时间', value: change.appliedAt || '—' },
            ],
            children: changeCopies.map((copy) => copyNodeFor(copy)),
          })
        }
        relatedCopies
          .filter((copy) => !change || !(copy.sourceChangeNo === change.no || copy.covers.some((cover) => cover.styleId === style.id && cover.sourceChangeNo === change.no)))
          .forEach((copy) => children.push(copyNodeFor(copy)))
        return {
          key: `version-${style.id}-V${version.versionNo}`,
          label: `V${version.versionNo} · ${VersionState.getLabel(version.status)}`,
          kind: 'version',
          refId: version.id,
          detail: [
            { label: '版本', value: `V${version.versionNo}` },
            { label: '状态', value: VersionState.getLabel(version.status) },
            { label: '版本说明', value: version.note },
            { label: '创建时间', value: version.createdAt },
            { label: '关联变更', value: version.changeIds.join('、') || '—' },
          ],
          children,
        }
      })

    return {
      key: `style-${style.id}`,
      label: `${style.styleNo} ${style.name}`,
      kind: 'style',
      refId: style.id,
      detail: [
        { label: '色版号', value: style.styleNo },
        { label: '名称', value: style.name },
        { label: '色号', value: style.colorNo },
        { label: '印法', value: style.printMethod },
        { label: '表面效果', value: style.surface },
        { label: '目数', value: `${style.mesh} 目` },
        { label: '状态', value: StyleState.getLabel(style.status) },
        { label: '生效版本', value: `V${style.effectiveVersion}` },
      ],
      children: versionNodes,
    }
  })

  const filmNode: TraceNode = {
    key: `film-${product.filmNo}`,
    label: `菲林 ${product.filmNo}`,
    kind: 'film',
    refId: product.filmNo,
    detail: [
      { label: '菲林编号', value: product.filmNo },
      { label: '产品', value: `${product.code} ${product.name}` },
      { label: '版本数', value: `${versions.length} 个` },
      { label: '色版行', value: `${styles.length} 行` },
    ],
    children: filmChildren,
  }

  return [
    {
      key: `product-${product.id}`,
      label: `${product.code} ${product.name}`,
      kind: 'product',
      refId: product.id,
      detail: [
        { label: '产品', value: `${product.code} ${product.name}` },
        { label: '菲林编号', value: product.filmNo },
        { label: '当前生效版本', value: `V${publishedVersionNo(product.id)}（按行生效）` },
        { label: '色版行', value: `${styles.length} 行` },
        { label: '最近更新', value: product.updatedAt },
      ],
      children: [filmNode],
    },
  ]
}

/* ------------------------------------------------------------------ */
/* 新建菲林（原型，dev-20261208-001）：一张表单建主档 + 首版 V1        */
/* ------------------------------------------------------------------ */

/** 可选产品池：演示「尚未建立菲林」的产品 */
export const FILM_CANDIDATE_PRODUCTS = [
  { code: 'P-2612-003', name: '抽屉盒', category: '彩盒' },
  { code: 'P-2612-004', name: '手提袋', category: '纸袋' },
] as const

export interface NewFilmStyleInput {
  /** 复制来源标识，仅用于表单防重复；保存时生成本产品独立色版行。 */
  styleId?: string
  name: string
  colorNo: string
  printMethod: string
  printOptions?: string | null
  surface: string
  mesh: number
  /** 色版图案（原型用 dataURL，真接口用附件ID） */
  image: string
  /** 已落库的图案附件ID；新建草稿为空，删除图片时一并清空（dev-20261208-132） */
  imageFileId?: number | null
  /** 历史油墨字段：兼容旧记录，不提供回填入口 */
  inkNo?: string
}

export interface FilmDraftStyle extends NewFilmStyleInput {
  key: number
  /** 按色号查到的历史油墨（只读参考，不参与保存快照） */
  inkHistory?: FilmInkHistoryItem[]
  inkLoading?: boolean
}

export interface FilmBatchImage {
  key: number
  name: string
  image: string
  rowKeys: number[]
}

export interface FilmBatchApplied {
  rowKey: number
  previousImage: string
  image: string
}

/** 色版库使用现有主数据作为复制来源，不创建第二份库记录。 */
export function searchFilmStyleLibrary(keyword = ''): FilmStyle[] {
  const query = keyword.trim().toLocaleLowerCase()
  return filmCenterStore.styles.filter((style) => {
    const product = productById(style.productId)
    return [style.styleNo, style.name, style.colorNo, product?.code, product?.name]
      .some((value) => value?.toLocaleLowerCase().includes(query))
  })
}

export function copyFilmStyleInput(styleId: string): NewFilmStyleInput {
  const source = styleById(styleId)
  if (!source) throw new Error('色版不存在')
  if (source.status === StyleState.DISABLED.value) throw new Error('已停用色版不能挑选')
  return {
    styleId: source.id,
    name: source.name,
    colorNo: source.colorNo,
    printMethod: source.printMethod,
    surface: source.surface,
    mesh: source.mesh,
    image: source.image,
  }
}

/** 一次校验后再应用；行标识不依赖位置，重分配恢复上次图片，保留用户后来手动换的图。 */
export function applyFilmBatchImages(
  rows: FilmDraftStyle[],
  images: FilmBatchImage[],
  previous: FilmBatchApplied[] = []
): FilmBatchApplied[] {
  const byKey = new Map(rows.map((row) => [row.key, row]))
  const baseImages = new Map(rows.map((row) => [row.key, row.image]))
  for (const applied of previous) {
    if (baseImages.get(applied.rowKey) === applied.image) {
      baseImages.set(applied.rowKey, applied.previousImage)
    }
  }
  const assigned = new Set<number>()
  const next: FilmBatchApplied[] = []
  for (const image of images) {
    if (image.rowKeys.length && !image.image) throw new Error('图片尚未读取完成，请稍后再应用')
    for (const key of image.rowKeys) {
      if (!byKey.has(key)) throw new Error('归属色版行已删除，请重新分配')
      if (assigned.has(key)) throw new Error('一个色版行只能分配一张图片')
      assigned.add(key)
      next.push({ rowKey: key, previousImage: baseImages.get(key) || '', image: image.image })
    }
  }
  // 所有归属都有效后才修改草稿，失败不留下半次分配。
  for (const row of rows) row.image = baseImages.get(row.key) || ''
  for (const item of next) byKey.get(item.rowKey)!.image = item.image
  return next
}

export interface NewFilmInput {
  productCode: string
  productName: string
  category: string
  filmName: string
  /** 完整设计图（母图），必填 */
  designImage: string
  styleRows: NewFilmStyleInput[]
}

function nextStyleSeq(): number {
  return (
    filmCenterStore.styles.reduce((max, style) => {
      const value = Number(style.id.replace(/\D/g, ''))
      return Number.isFinite(value) ? Math.max(max, value) : max
    }, 0) + 1
  )
}

/**
 * 新建菲林：产品 → 主档（filmNo）→ 首版 V1（PUBLISHED）→ 色版行（全部生效指向 V1）。
 * 原型只写模块内状态，不调后端；空校验与后端建单口径一致（至少一个色版行、名称必填）。
 */
export function createDemoFilm(input: NewFilmInput): FilmProduct {
  const code = (input.productCode || '').trim()
  if (!code) throw new Error('请选择产品')
  if (filmCenterStore.products.some((product) => product.id === code)) {
    throw new Error('该产品已有菲林档案')
  }
  if (!input.designImage) throw new Error('请上传完整设计图')
  const rows = (input.styleRows || []).filter((row) => (row.name || '').trim())
  if (!rows.length) throw new Error('至少录一个色版行，名称必填')
  if (rows.some((row) => !row.image)) throw new Error('每个色版都要上传图案')
  const sources = rows.map((row) => row.styleId).filter(Boolean)
  if (new Set(sources).size !== sources.length) throw new Error('同一来源色版不能重复加入表格')

  const seq = filmCenterStore.products.length + 1
  const product: FilmProduct = {
    id: code,
    code,
    name: input.productName,
    filmNo: `FL-2612-${String(seq).padStart(3, '0')}`,
    category: input.category,
    erpProductId: Number(code.replace(/\D/g, '')) || undefined,
    updatedAt: nowStamp(),
    designImage: input.designImage,
  }
  filmCenterStore.products.push(product)
  filmCenterStore.versions.push({
    id: `${code}-V1`,
    productId: code,
    versionNo: 1,
    status: VersionState.PUBLISHED.value,
    note: `首次建档：${rows.length} 个色版行 V1`,
    createdAt: nowStamp(),
    changeIds: [],
  })
  let styleSeq = nextStyleSeq()
  for (const row of rows) {
    const styleNo = `ST-2612-${String(styleSeq++).slice(-4)}`
    filmCenterStore.styles.push({
      id: styleNo,
      productId: code,
      styleNo,
      name: row.name.trim(),
      colorNo: (row.colorNo || '').trim(),
      printMethod: row.printMethod || '丝印',
      surface: (row.surface || '').trim(),
      mesh: Number(row.mesh) > 0 ? Number(row.mesh) : 0,
      status: StyleState.EFFECTIVE.value,
      effectiveVersion: 1,
      image: row.image,
      updatedAt: nowStamp(),
    })
  }
  return product
}

/** 编辑菲林基本信息（名称/类别/母图），不改版本与生效口径。 */
export function updateDemoFilm(
  productId: string,
  patch: { name?: string; category?: string; designImage?: string }
): FilmProduct {
  const product = filmCenterStore.products.find((item) => item.id === productId)
  if (!product) throw new Error('菲林不存在')
  if (patch.name !== undefined) {
    if (!patch.name.trim()) throw new Error('菲林名称不能为空')
    product.name = patch.name.trim()
  }
  if (patch.category !== undefined) product.category = patch.category.trim()
  if (patch.designImage !== undefined) product.designImage = patch.designImage
  product.updatedAt = nowStamp()
  return product
}

/** 编辑已有色版行（名称/色号/印法/目数/表面效果/图案），不产生新版本。 */
export function updateDemoStyle(
  styleId: string,
  patch: { name?: string; colorNo?: string; printMethod?: string; surface?: string; mesh?: number; image?: string }
): FilmStyle {
  const style = filmCenterStore.styles.find((item) => item.id === styleId)
  if (!style) throw new Error('色版不存在')
  if (patch.name !== undefined) {
    if (!patch.name.trim()) throw new Error('色版名称不能为空')
    style.name = patch.name.trim()
  }
  if (patch.colorNo !== undefined) style.colorNo = patch.colorNo.trim()
  if (patch.printMethod !== undefined) style.printMethod = patch.printMethod
  if (patch.surface !== undefined) style.surface = patch.surface.trim()
  if (patch.mesh !== undefined) style.mesh = Number(patch.mesh) > 0 ? Number(patch.mesh) : 0
  if (patch.image !== undefined) {
    if (!patch.image) throw new Error('色版图案不能为空')
    style.image = patch.image
  }
  style.updatedAt = nowStamp()
  return style
}

/** 复制色版：同产品新增一行，生效版本与状态继承原行。 */
export function copyDemoStyle(styleId: string): FilmStyle {
  const source = filmCenterStore.styles.find((item) => item.id === styleId)
  if (!source) throw new Error('色版不存在')
  const styleNo = `ST-2612-${String(nextStyleSeq()).slice(-4)}`
  const copy: FilmStyle = {
    ...source,
    id: styleNo,
    styleNo,
    name: `${source.name}副本`,
    updatedAt: nowStamp(),
  }
  filmCenterStore.styles.push(copy)
  return copy
}

/** 新建色版：在当前产品末尾追加一行空白色版（演示，不写库）。 */
export function createDemoStyle(productId: string): FilmStyle {
  const product = productById(productId)
  if (!product) throw new Error('产品不存在')
  const styleNo = `ST-2612-${String(nextStyleSeq()).slice(-4)}`
  const style: FilmStyle = {
    id: styleNo,
    productId,
    styleNo,
    name: '新色版',
    colorNo: '',
    printMethod: '丝印',
    surface: '',
    mesh: 300,
    status: StyleState.EFFECTIVE.value,
    effectiveVersion: publishedVersionNo(productId),
    image: demoFilmImage(GRAY, 'NEW', 'solid'),
    updatedAt: nowStamp(),
  }
  filmCenterStore.styles.push(style)
  return style
}

/* ------------------------------------------------------------------ */
/* 色版行状态与生命周期（dev-20261208-122）                             */
/* ------------------------------------------------------------------ */

export const FILM_CENTER_DEMO_OPERATOR = '演示操作员'

/** 演示环境没有登录上下文；状态履历统一记演示操作员，真实操作人以接口为准。 */
function recordStyleLifecycle(style: FilmStyle, action: string, fromStatus: string, toStatus: string, reason: string) {
  filmCenterStore.styleLifecycle.push({
    id: `SL-${nowStamp()}-${filmCenterStore.styleLifecycle.length + 1}`,
    styleId: style.id,
    action,
    fromStatus,
    toStatus,
    operator: FILM_CENTER_DEMO_OPERATOR,
    at: nowStamp(),
    reason: reason.trim() || '—',
  })
}

/** 某色版行的状态记录，最新在前。 */
export function styleLifecycleOf(styleId: string): FilmStyleLifecycle[] {
  return filmCenterStore.styleLifecycle
    .filter((row) => row.styleId === styleId)
    .slice()
    .reverse()
}

export interface StyleDisableImpact {
  style: FilmStyle
  copies: FilmCopy[]
  plates: FilmPlate[]
  routes: FilmRoute[]
  workOrders: FilmWorkOrder[]
}

/** 停用影响预检（演示）：已出片底片、已晒版网版、历史路线与在制/待产工单，只读提示，不自动换绑。 */
export function styleDisableImpact(styleId: string): StyleDisableImpact {
  const style = styleById(styleId)
  if (!style) throw new Error('色版不存在')
  const covered = (item: FilmCopy | FilmPlate) => item.covers.some((cover) => cover.styleId === styleId)
  return {
    style,
    copies: filmCenterStore.copies.filter(covered),
    plates: filmCenterStore.plates.filter(covered),
    routes: filmCenterStore.routes.filter(
      (route) => route.productId === style.productId && route.styleIds.includes(styleId)
    ),
    workOrders: filmCenterStore.workOrders.filter(
      (order) => order.productId === style.productId && order.styleIds.includes(styleId)
    ),
  }
}

/** 新建路线/出片可选色版：停用与作废不再出现，历史路线仍保留原引用。 */
export function newRouteStyles(productId: string): FilmStyle[] {
  return productStyles(productId).filter((style) => isStyleSelectable(style.status))
}

/** 停用（演示）：历史版本、路线与实物关系保留，不自动换绑。 */
export function disableDemoStyle(styleId: string, reason: string): FilmStyle {
  const style = styleById(styleId)
  if (!style) throw new Error('色版不存在')
  if (style.status === StyleState.VOID.value) throw new Error('色版行已作废，不能停用')
  if (style.status === StyleState.DISABLED.value) throw new Error('色版行已停用')
  const from = style.status
  style.status = StyleState.DISABLED.value
  style.updatedAt = nowStamp()
  recordStyleLifecycle(style, StyleAction.DISABLE.value, from, style.status, reason)
  return style
}

/** 启用（演示）：只允许已停用的行，作废是终态。 */
export function activateDemoStyle(styleId: string, reason = ''): FilmStyle {
  const style = styleById(styleId)
  if (!style) throw new Error('色版不存在')
  if (style.status === StyleState.VOID.value) throw new Error('色版行已作废，不可启用')
  if (style.status !== StyleState.DISABLED.value) throw new Error('只有已停用的色版行可以启用')
  const from = style.status
  style.status = StyleState.EFFECTIVE.value
  style.updatedAt = nowStamp()
  recordStyleLifecycle(style, StyleAction.ACTIVATE.value, from, style.status, reason)
  return style
}

/** 作废（演示）：终态不可逆，必须填写原因并写入状态记录。 */
export function voidDemoStyle(styleId: string, reason: string): FilmStyle {
  const style = styleById(styleId)
  if (!style) throw new Error('色版不存在')
  if (style.status === StyleState.VOID.value) throw new Error('色版行已作废，不可重复作废')
  const text = (reason || '').trim()
  if (!text) throw new Error('请填写作废原因')
  const from = style.status
  style.status = StyleState.VOID.value
  style.updatedAt = nowStamp()
  recordStyleLifecycle(style, StyleAction.VOID.value, from, style.status, text)
  return style
}

/* ------------------------------------------------------------------ */
/* 演示数据统计（页面头卡 / 工具提示）                                  */
/* ------------------------------------------------------------------ */

export function productSummary(productId: string) {
  const styles = productStyles(productId)
  const changes = productChanges(productId)
  const latest = publishedVersionNo(productId)
  const v2Count = styles.filter((style) => style.effectiveVersion >= latest && latest > 1).length
  const v1Count = styles.length - v2Count
  const effectiveChanges = changes.filter((change) => change.status === ChangeStatus.EFFECTIVE.value).length
  const draftChanges = changes.filter((change) => change.status === ChangeStatus.DRAFT.value).length
  return {
    latest,
    v2Count,
    v1Count,
    effectiveChanges,
    draftChanges,
    styleCount: styles.length,
  }
}
