import { reactive } from 'vue'
import {
  FilmCenterChangeStatusEnum as ChangeStatus,
  FilmCenterCopyStateEnum as CopyState,
  FilmCenterEffectiveModeEnum as EffectiveMode,
  FilmCenterImpactJudgmentEnum as Judgment,
  FilmCenterKitMatchEnum as KitMatch,
  FilmCenterPlateMarkEnum as PlateMark,
  FilmCenterPlateStateEnum as PlateState,
  FilmCenterSpecGroupEnum as SpecGroup,
  FilmCenterStyleStateEnum as StyleState,
  FilmCenterVersionStateEnum as VersionState,
  FilmCenterWorkOrderStateEnum as WorkOrderState,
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
  surface: string
  mesh: number
  status: string
  effectiveVersion: number
  image: string
  previousName?: string
  previousColorNo?: string
  updatedAt: string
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
}

export interface FilmCopy {
  id: string
  no: string
  productId: string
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
  pendingChangeStyleId: string
  lastIssuedCopyIds: string[]
}

export interface FilmCenterState {
  products: FilmProduct[]
  versions: FilmVersion[]
  styles: FilmStyle[]
  changes: FilmChange[]
  copies: FilmCopy[]
  plates: FilmPlate[]
  routes: FilmRoute[]
  workOrders: FilmWorkOrder[]
  specs: FilmPrintSpec[]
  specRows: FilmSpecRow[]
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
    specs: [
      {
        id: 'SPEC-P-2612-001',
        productId: 'P-2612-001',
        name: '81-0787',
        no: 'JTT-1003MEML',
        issuedAt: '2026-06-10',
        revision: 'A/1',
        pageNo: 2,
        pageTotal: 8,
        notes: [
          '除 7731C 参照 JTT-810，其它颜色参照 JTT-732',
          '颜色印刷公差 ≤3.0，要打色差值',
          '颜色要套准，注意大小边',
          '注意遮蔽力，需强遮光',
          '灯孔隐藏式',
        ],
        revisions: [
          {
            revision: 'A',
            at: '2026-03-12',
            changeNo: 'TC-2603-006',
            note: '初版发行：反印 9 色 + 导光 2 色（打样通过）',
            current: false,
          },
          {
            revision: 'A/1',
            at: '2026-06-10',
            changeNo: 'ECN-2605-018',
            note: '定版：反印 10 色 + 导光 2 色，补 7731C 与覆黑点',
            current: true,
          },
        ],
      },
    ],
    specRows: [
      {
        id: 'SR-0001',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '1',
        printOrder: 1,
        colorNo: '9092',
        inkName: '反印黑色',
        inkArea: '',
        screenArea: '',
        marks: [],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0002',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '2',
        printOrder: 2,
        colorNo: 'Pantone Blue 072C',
        inkName: '反印蓝',
        inkArea: 'E4-10-4',
        screenArea: 'JTT-732 F0537',
        marks: [PlateMark.PASTE.value, PlateMark.SHARED.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0003',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '3',
        printOrder: 3,
        colorNo: 'RAL 7016',
        inkName: '反印深灰',
        inkArea: 'E10-10-4',
        screenArea: 'JTT-732 F0536',
        marks: [PlateMark.PASTE.value, PlateMark.SHARED.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0004',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '4',
        printOrder: 4,
        colorNo: 'Pantone Cool Gray 6C',
        inkName: '反印灰',
        inkArea: 'F8-6-4',
        screenArea: 'JTT-810 F1059',
        marks: [PlateMark.HIDDEN.value, PlateMark.SHARED.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '隐藏式',
      },
      {
        id: 'SR-0005',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '5',
        printOrder: 5,
        colorNo: 'Pantone 1797C',
        inkName: '反印红',
        inkArea: 'E5-11-1',
        screenArea: 'JTT-810 C0021',
        marks: [PlateMark.SHARED.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0006',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '6',
        printOrder: 6,
        colorNo: 'Pantone 7731C',
        inkName: '反印绿',
        inkArea: 'E6-3-2',
        screenArea: 'JTT-810 A0650',
        marks: [PlateMark.SHARED.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '参照 JTT-810',
      },
      {
        id: 'SR-0007',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '7',
        printOrder: 7,
        colorNo: '9007',
        inkName: '反印覆白',
        inkArea: '',
        screenArea: '',
        marks: [PlateMark.SHARED.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '共版',
      },
      {
        id: 'SR-0008',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '8',
        printOrder: 8,
        colorNo: '9092',
        inkName: '反印覆黑',
        inkArea: '',
        screenArea: '',
        marks: [],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0009',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '9',
        printOrder: 9,
        colorNo: 'C3-9-3',
        inkName: '反印透明白',
        inkArea: '',
        screenArea: '',
        marks: [],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0010',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.REVERSE.value,
        plateNo: '10',
        printOrder: 10,
        colorNo: '',
        inkName: '反印覆黑点',
        inkArea: '',
        screenArea: '',
        marks: [],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0011',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.LIGHT_GUIDE.value,
        plateNo: '11',
        printOrder: 1,
        colorNo: '',
        inkName: '反印导光油',
        inkArea: '',
        screenArea: '',
        marks: [PlateMark.LIGHT_GUIDE.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
      {
        id: 'SR-0012',
        specId: 'SPEC-P-2612-001',
        group: SpecGroup.LIGHT_GUIDE.value,
        plateNo: '12',
        printOrder: 2,
        colorNo: '3M7533',
        inkName: '反印水胶',
        inkArea: '',
        screenArea: '',
        marks: [PlateMark.LIGHT_GUIDE.value],
        versionNo: 'A/1',
        copies: 1,
        plates: 1,
        remark: '',
      },
    ],
    ui: {
      focusProductId: 'P-2612-001',
      focusStyleId: 'ST-2612-0001',
      focusChangeId: 'C-2612-001',
      focusCopyId: 'CP-2612-0001',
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
  return filmCenterStore.copies.filter((row) => row.productId === productId)
}

export function productPlates(productId: string): FilmPlate[] {
  return filmCenterStore.plates.filter((row) => row.productId === productId)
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
        reason: `色版 ${style.styleNo} 需要 V${requiredVersion} 的片：有实体片 ${usableAtRequired[0].no}，但 ${washed.no} 已洗版，需重新晒版`,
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
      reason: `色版 ${style.styleNo} 需要 V${requiredVersion} 的片：无可用实体片${immediate ? '（变更立即切换，旧片不可沿用）' : ''}，需重出`,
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

export function issueFilmCopies(input: IssueFilmInput): FilmCopy {
  if (!input.styleIds.length) throw new Error('请至少勾选一个色版行')
  const covers = input.styleIds.map((styleId) => {
    const style = styleById(styleId)
    if (!style || style.productId !== input.productId) throw new Error('色版行不属于当前产品')
    const versionNo =
      input.versionMode === 'ROW' ? style.effectiveVersion : Number(input.versionMode.slice(1))
    return { styleId, versionNo }
  })
  const now = nowStamp()
  const copyNo = nextCopyNo()
  const copy: FilmCopy = {
    id: copyNo,
    no: copyNo,
    productId: input.productId,
    covers,
    status: CopyState.AVAILABLE.value,
    sourceLabel:
      input.versionMode === 'ROW'
        ? `出片 · 按行生效版本（${covers.length} 行）`
        : `出片 · 指定 ${input.versionMode}（${covers.length} 行）`,
    location: 'A 架 · 待上架',
    createdAt: now,
  }
  filmCenterStore.copies.unshift(copy)
  filmCenterStore.ui.lastIssuedCopyIds = [copy.id]
  filmCenterStore.ui.focusProductId = input.productId
  return copy
}

export function plateFromCopy(copyId: string): FilmPlate {
  const copy = copyById(copyId)
  if (!copy) throw new Error('未找到实体片')
  if (copy.status !== CopyState.AVAILABLE.value) throw new Error('只有「可用」实体片才能晒版')
  const now = nowStamp()
  const plateNo = nextPlateNo()
  const plate: FilmPlate = {
    id: plateNo,
    no: plateNo,
    productId: copy.productId,
    copyId: copy.id,
    covers: copy.covers.map((cover) => ({ ...cover })),
    status: PlateState.RELEASED.value,
    createdAt: now,
    releasedAt: now,
  }
  filmCenterStore.plates.unshift(plate)
  filmCenterStore.ui.focusProductId = copy.productId
  filmCenterStore.ui.focusCopyId = copy.id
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

export type TraceNodeKind = 'product' | 'film' | 'style' | 'version' | 'change' | 'copy' | 'plate'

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
      .filter((version) => version.versionNo <= style.effectiveVersion)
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
                { label: '来源实体片', value: copy.no },
                { label: '覆盖色版', value: plate.covers.map((cover) => styleLabel(cover.styleId)).join('、') },
                { label: '晒版时间', value: plate.createdAt },
                { label: '洗版时间', value: plate.washedAt || '—' },
              ],
              children: [],
            }))
          return {
            key: `copy-${copy.id}-${style.id}-V${version.versionNo}`,
            label: `实体片 ${copy.no} · ${CopyState.getLabel(copy.status)}`,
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
        }
        const relatedCopies = copies.filter((copy) =>
          copy.covers.some((cover) => cover.styleId === style.id && cover.versionNo === version.versionNo)
        )
        if (change) {
          const changeCopies = relatedCopies.filter((copy) => copy.sourceChangeNo === change.no)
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
          .filter((copy) => !change || copy.sourceChangeNo !== change.no)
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
  surface: string
  mesh: number
  /** 色版图案（原型用 dataURL，真接口用附件ID） */
  image: string
}

export interface FilmDraftStyle extends NewFilmStyleInput {
  key: number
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

/* ------------------------------------------------------------------ */
/* 印刷规范（文档层，dev-20261208-013）：产品 → 规范 → 色版行          */
/* 文档层与实物层（拼版/底片/晒版/网版）分离：一色一行、一色一版；     */
/* 修订号只服务文档修订与变更，不随实物层升版。                        */
/* ------------------------------------------------------------------ */

/** 规范修订记录。 */
export interface FilmSpecRevision {
  revision: string
  at: string
  changeNo: string
  note: string
  current: boolean
}

/** 印刷规范头：一个产品一份，字段对齐纸质规范单（名称/编号/发行日期/修订/页次）。 */
export interface FilmPrintSpec {
  id: string
  productId: string
  /** 规范名称，如 81-0787 */
  name: string
  /** 规范编号，如 JTT-1003MEML */
  no: string
  /** 发行日期 YYYY-MM-DD */
  issuedAt: string
  /** 修订号，如 A/1 */
  revision: string
  pageNo: number
  pageTotal: number
  notes: string[]
  revisions: FilmSpecRevision[]
  /** 已发起、尚未定版的下一修订号（演示口径） */
  pendingRevision?: string
}

/** 色版行可直接编辑的字段（页面内联编辑用）。 */
export type EditableSpecRowField =
  | 'plateNo'
  | 'printOrder'
  | 'colorNo'
  | 'inkName'
  | 'inkArea'
  | 'screenArea'
  | 'marks'
  | 'versionNo'
  | 'copies'
  | 'plates'
  | 'remark'

/** 色版行：一色一行、一色一版；中文只做展示，键统一英文。 */
export interface FilmSpecRow {
  id: string
  specId: string
  /** 分组：反印 / 导光片印序 / △ 印序，见 FilmCenterSpecGroupEnum */
  group: string
  plateNo: string
  printOrder: number
  colorNo: string
  inkName: string
  inkArea: string
  screenArea: string
  /** 工艺标记，可多选，见 FilmCenterPlateMarkEnum */
  marks: string[]
  versionNo: string
  copies: number
  plates: number
  remark: string
}

export function specById(specId: string): FilmPrintSpec | undefined {
  return filmCenterStore.specs.find((row) => row.id === specId)
}

/** 一个产品一份规范；没有规范返回 undefined（页面走空态）。 */
export function productSpec(productId: string): FilmPrintSpec | undefined {
  return filmCenterStore.specs.find((row) => row.productId === productId)
}

export function specGroupOrder(group: string): number {
  const groups: string[] = [SpecGroup.REVERSE.value, SpecGroup.LIGHT_GUIDE.value, SpecGroup.TRIANGLE.value]
  const index = groups.indexOf(group)
  return index < 0 ? groups.length : index
}

export function specRowsOf(specId: string): FilmSpecRow[] {
  return filmCenterStore.specRows
    .filter((row) => row.specId === specId)
    .slice()
    .sort((left, right) => {
      const groupDiff = specGroupOrder(left.group) - specGroupOrder(right.group)
      return groupDiff !== 0 ? groupDiff : left.printOrder - right.printOrder
    })
}

export function productSpecRows(productId: string): FilmSpecRow[] {
  const spec = productSpec(productId)
  return spec ? specRowsOf(spec.id) : []
}

export function specRowById(rowId: string): FilmSpecRow | undefined {
  return filmCenterStore.specRows.find((row) => row.id === rowId)
}

/** 内联编辑保存：只改色版行当前值，不自动升修订（升版走「发起变更」）。 */
export function updateSpecRow(
  rowId: string,
  patch: Partial<Omit<FilmSpecRow, 'id' | 'specId'>>
): FilmSpecRow {
  const row = specRowById(rowId)
  if (!row) throw new Error('色版行不存在')
  Object.assign(row, patch)
  return row
}

function nextSpecRowId(): string {
  const max = filmCenterStore.specRows.reduce((acc, row) => {
    const value = Number(row.id.replace(/\D/g, ''))
    return Number.isFinite(value) ? Math.max(acc, value) : acc
  }, 0)
  return `SR-${String(max + 1).padStart(4, '0')}`
}

function blankSpecRow(spec: FilmPrintSpec, group: string, printOrder: number): FilmSpecRow {
  const count = filmCenterStore.specRows.filter((row) => row.specId === spec.id).length
  return {
    id: nextSpecRowId(),
    specId: spec.id,
    group,
    plateNo: String(count + 1),
    printOrder,
    colorNo: '',
    inkName: '',
    inkArea: '',
    screenArea: '',
    marks: [],
    versionNo: spec.revision,
    copies: 0,
    plates: 0,
    remark: '',
  }
}

/** 「新建色版」：在指定分组末尾追加一行空色版，印序顺延。 */
export function createSpecRow(specId: string, group = SpecGroup.REVERSE.value): FilmSpecRow {
  const spec = specById(specId)
  if (!spec) throw new Error('规范不存在')
  const groupRows = specRowsOf(specId).filter((row) => row.group === group)
  const printOrder = groupRows.length ? Math.max(...groupRows.map((row) => row.printOrder)) + 1 : 1
  const row = blankSpecRow(spec, group, printOrder)
  filmCenterStore.specRows.push(row)
  return row
}

/** 「插入行」：插到当前行后面，同组后续印序顺延。 */
export function insertSpecRowAfter(rowId: string): FilmSpecRow {
  const current = specRowById(rowId)
  if (!current) throw new Error('色版行不存在')
  const spec = specById(current.specId)
  if (!spec) throw new Error('规范不存在')
  specRowsOf(current.specId)
    .filter((item) => item.group === current.group && item.printOrder > current.printOrder)
    .forEach((item) => {
      item.printOrder += 1
    })
  const row = blankSpecRow(spec, current.group, current.printOrder + 1)
  const index = filmCenterStore.specRows.findIndex((item) => item.id === current.id)
  filmCenterStore.specRows.splice(index + 1, 0, row)
  return row
}

/** 「删除行」：删掉后同组印序重排，保持连续。 */
export function removeSpecRow(rowId: string): void {
  const row = specRowById(rowId)
  if (!row) throw new Error('色版行不存在')
  const index = filmCenterStore.specRows.findIndex((item) => item.id === rowId)
  filmCenterStore.specRows.splice(index, 1)
  specRowsOf(row.specId)
    .filter((item) => item.group === row.group)
    .forEach((item, seq) => {
      item.printOrder = seq + 1
    })
}

export interface NewFilmSpecInput {
  name: string
  no: string
  issuedAt: string
  revision: string
  pageNo: number
  pageTotal: number
}

/** 空态「新建规范」：建规范头（页次从 1/1 起），色版行由「新建色版」逐行录。 */
export function createDemoSpec(productId: string, input: NewFilmSpecInput): FilmPrintSpec {
  const product = productById(productId)
  if (!product) throw new Error('产品不存在')
  if (productSpec(productId)) throw new Error('该产品已有印刷规范')
  if (!input.name.trim()) throw new Error('请填写规范名称')
  if (!input.no.trim()) throw new Error('请填写规范编号')
  const issuedAt = input.issuedAt || nowStamp().slice(0, 10)
  const revision = input.revision.trim() || 'A/1'
  const spec: FilmPrintSpec = {
    id: `SPEC-${productId}`,
    productId,
    name: input.name.trim(),
    no: input.no.trim(),
    issuedAt,
    revision,
    pageNo: Number(input.pageNo) || 1,
    pageTotal: Number(input.pageTotal) || 1,
    notes: [],
    revisions: [
      { revision, at: issuedAt, changeNo: '—', note: '首次发行（演示）', current: true },
    ],
  }
  filmCenterStore.specs.push(spec)
  filmCenterStore.ui.focusProductId = productId
  return spec
}

/** 编辑规范头：名称/编号/发行日期/修订/页次，不改色版行。 */
export function updateDemoSpec(specId: string, patch: Partial<NewFilmSpecInput>): FilmPrintSpec {
  const spec = specById(specId)
  if (!spec) throw new Error('规范不存在')
  if (patch.name !== undefined) {
    if (!patch.name.trim()) throw new Error('规范名称不能为空')
    spec.name = patch.name.trim()
  }
  if (patch.no !== undefined) {
    if (!patch.no.trim()) throw new Error('规范编号不能为空')
    spec.no = patch.no.trim()
  }
  if (patch.issuedAt !== undefined) spec.issuedAt = patch.issuedAt
  if (patch.revision !== undefined) {
    if (!patch.revision.trim()) throw new Error('修订号不能为空')
    spec.revision = patch.revision.trim()
  }
  if (patch.pageNo !== undefined) spec.pageNo = Number(patch.pageNo) || 1
  if (patch.pageTotal !== undefined) spec.pageTotal = Number(patch.pageTotal) || 1
  return spec
}

function nextRevision(revision: string): string {
  const [base, seq] = revision.split('/')
  const num = Number(seq)
  return `${base}/${Number.isFinite(num) ? num + 1 : 1}`
}

/** 「发起变更」：只标记待定版修订号，真正升版待后端变更单能力。 */
export function startSpecRevision(specId: string): FilmPrintSpec {
  const spec = specById(specId)
  if (!spec) throw new Error('规范不存在')
  spec.pendingRevision = nextRevision(spec.revision)
  return spec
}

export interface SpecRowPhysicalSummary {
  copies: FilmCopy[]
  plates: FilmPlate[]
}

/** 行详情「关联底片 / 关联网版」演示摘要：按同产品实物层记录轮取，真关联待后端。 */
export function specRowPhysicalSummary(row: FilmSpecRow): SpecRowPhysicalSummary {
  const spec = specById(row.specId)
  if (!spec) return { copies: [], plates: [] }
  const allCopies = productCopies(spec.productId)
  const allPlates = productPlates(spec.productId)
  const copyOffset = allCopies.length ? (row.printOrder - 1) % allCopies.length : 0
  const plateOffset = allPlates.length ? (row.printOrder - 1) % allPlates.length : 0
  return {
    copies: allCopies.slice(copyOffset, copyOffset + Math.max(0, row.copies)),
    plates: allPlates.slice(plateOffset, plateOffset + Math.max(0, row.plates)),
  }
}

/** 行详情的版本历史：文档修订记录（不是实物层版本）。 */
export function specRowVersionHistory(row: FilmSpecRow): FilmSpecRevision[] {
  const spec = specById(row.specId)
  return spec ? spec.revisions : []
}
