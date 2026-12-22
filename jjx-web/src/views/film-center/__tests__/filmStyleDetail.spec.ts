import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import Drawer from '../components/FilmStyleDetailDrawer.vue'
import Resources from '../components/FilmStyleResources.vue'
import { filmModelApi, filmVersionApi } from '@/api/product/film'
import { colorSampleApi } from '@/api/engineering/colorSample'
vi.mock('@/api/product/film', () => ({ filmModelApi: { styleHistory: vi.fn(), styleResources: vi.fn(), styleDetail: vi.fn() }, filmVersionApi: { detail: vi.fn() } }))
vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: vi.fn() } }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: { downloadUrl: (id: number) => `/file/${id}` } }))
vi.mock('@/directives', () => ({ hasPermi: () => true }))
const wrappers: any[] = []
const global = { stubs: {
 ElDrawer: { name: 'ElDrawer', props: ['modelValue', 'size'], template: '<section v-if="modelValue"><slot name="header"/><slot/></section>' },
 ElDialog: { props: ['modelValue'], template: '<section v-if="modelValue"><slot/></section>' },
 ElButton: { props: ['disabled'], template: '<button :disabled="disabled"><slot/></button>' },
 ElDescriptions: { template: '<div><slot/></div>' },
 ElDescriptionsItem: { props: ['label', 'span'], template: '<div><b>{{label}}</b><slot/></div>' },
 ElTag: { props: ['type'], template: '<span :data-type="type"><slot/></span>' },
 ElTimeline: { template: '<div><slot/></div>' },
 ElTimelineItem: { props: ['timestamp'], template: '<div>{{ timestamp }}<slot/></div>' },
 ElImage: { name: 'ElImage', props: ['src', 'previewSrcList'], template: '<img :src="src"/>' },
 ElPagination: { props: ['currentPage', 'total'], emits: ['current-change'], template: '<button @click="$emit(\'current-change\', currentPage + 1)">下一页</button>' },
} }
const row = (id = 1) => ({ styleId: id, styleNo: `ST-${id}`, name: `色版${id}`, colorNo: 'RAL 1000', printSide: '丝印', printOptions: JSON.stringify({ direction: '反印', tags: ['遮光', '盖面'] }), finish: '较长备注\n需核对', mesh: 300, status: 'ACTIVE', imageFileId: 9, effectiveVersionId: 101, effectiveVersionNo: 1, availableCopyCount: 1, availablePlateCount: 1 })
const history = (name = '张工', total = 1) => ({ data: { records: [{ maintenanceId: 1, actionType: 'VOID', operator: name, description: '核验留痕', operateTime: '2026-12-22T10:00:00' }], total } })
function drawer(style = row()) { const w = mount(Drawer, { props: { modelValue: true, styleRow: style, product: { productId: 7, productCode: 'P7', productName: '产品七' }, latestVersionNo: 2 }, global }); wrappers.push(w); return w }
async function click(w: any, text: string) { const b = w.findAll('button').find((b:any) => b.text().includes(text)); expect(b).toBeTruthy(); await b!.trigger('click'); await flushPromises() }
beforeEach(() => {
 vi.mocked(filmModelApi.styleHistory).mockResolvedValue({ data: { records: [], total: 0 } } as any)
 vi.mocked(filmModelApi.styleResources).mockResolvedValue({ data: { records: [], total: 0, availableCount: 0, pageNum: 1, pageSize: 10 } } as any)
 vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [] } as any)
})
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.resetAllMocks() })
it('展示身份、图案、要求标签和中性版本，完整设计图只读本行生效快照', async () => {
 const w = drawer(); await flushPromises()
 expect(w.findComponent({ name: 'ElDrawer' }).props('size')).toBe('min(640px, 100vw)')
 for (const text of ['P7', '产品七', 'ST-1', '已启用', '丝印', '反印', '遮光', '盖面', '300 目', 'V1', 'V2', '较长备注']) expect(w.text()).toContain(text)
 expect(w.findAll('[data-type="info"]').some(t => t.text() === 'V1')).toBe(true)
 expect(w.findAll('img').map(i => i.attributes('src'))).toContain('/file/9')
 vi.mocked(filmVersionApi.detail).mockResolvedValue({ data: { version: { versionId: 101 }, content: { sourceFilm: { designFileId: 8 } } } } as any)
 await click(w, '查看完整设计图')
 expect(filmVersionApi.detail).toHaveBeenCalledWith(7, 101)
 expect(w.findAll('img').map(i => i.attributes('src'))).toContain('/file/8')
 expect(w.text()).not.toContain('作废色版行'); expect(w.text()).not.toContain('编辑色版')
})
it('无图片/无生效版短提示；手工色号仍可查看，精确匹配档案而非相似色号', async () => {
 const w = drawer({ ...row(), imageFileId: null, effectiveVersionId: null, effectiveVersionNo: null } as any); await flushPromises()
 expect(w.text()).toContain('无图片'); expect(w.text()).toContain('未入版本')
 await click(w, '查看色号档案'); expect(w.text()).toContain('保留原色号：RAL 1000')
 vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [{ code: 'RAL 10001', label: '相似色' }, { code: 'RAL 1000', label: '已建档米色', book: 'RAL Classic' }] } as any)
 await click(w, '查看色号档案'); expect(w.text()).toContain('已建档米色'); expect(w.text()).not.toContain('相似色')
})
it('历史区分加载/失败/空记录，重试和翻页可达20条以后', async () => {
 let reject!: (e:Error) => void
 vi.mocked(filmModelApi.styleHistory).mockImplementationOnce(() => new Promise((_, fail) => { reject = fail }) as any)
 const w = drawer(); expect(w.text()).toContain('正在加载状态记录'); expect(w.text()).not.toContain('暂无状态记录')
 reject(new Error('状态接口不可用')); await flushPromises()
 expect(w.text()).toContain('状态接口不可用'); expect(w.text()).not.toContain('暂无状态记录')
 vi.mocked(filmModelApi.styleHistory).mockResolvedValue(history('张工', 30) as any)
 await click(w, '重试'); expect(w.text()).toContain('张工'); expect(w.text()).toContain('作废'); expect(w.text()).toContain('2026-12-22 10:00:00')
 for (let n = 2; n <= 5; n++) await click(w, '下一页')
 expect(filmModelApi.styleHistory).toHaveBeenLastCalledWith(1, 5, 5)
 vi.mocked(filmModelApi.styleHistory).mockResolvedValue({ data: { records: [], total: 0 } } as any)
 await w.setProps({ styleRow: row(2) }); await flushPromises(); expect(w.text()).toContain('暂无状态记录')
})
it('切换色版、关闭抽屉后忽略旧历史请求，不串记录', async () => {
 let resolve!: (v:any) => void
 vi.mocked(filmModelApi.styleHistory).mockImplementationOnce(() => new Promise(done => { resolve = done }) as any).mockResolvedValueOnce(history('新色版人员') as any)
 const w = drawer(); await w.setProps({ styleRow: row(2) }); await flushPromises()
 resolve(history('旧色版人员')); await flushPromises(); expect(w.text()).toContain('新色版人员'); expect(w.text()).not.toContain('旧色版人员')
 let late!: (v:any) => void
 vi.mocked(filmModelApi.styleHistory).mockImplementationOnce(() => new Promise(done => { late = done }) as any)
 await w.setProps({ styleRow: row(3) }); await w.setProps({ modelValue: false })
 late(history('关闭后响应')); await flushPromises(); await w.setProps({ modelValue: true }); await flushPromises()
 expect(w.text()).not.toContain('关闭后响应')
})
it('资源清单分开显示全部/可用数量，支持翻页、失败重试及网版印刷位置', async () => {
 vi.mocked(filmModelApi.styleResources).mockResolvedValue({ data: { records: [{ id: 1, no: 'CP1', status: 'ARCHIVED', locationCode: 'FL-A1', slotNo: 2 }], total: 23, availableCount: 1, pageNum: 1, pageSize: 10 } } as any)
 const w = mount(Resources, { props: { styleId: 1, kind: 'COPY' }, global }); wrappers.push(w); await flushPromises()
 expect(w.text()).toContain('全部 23 张'); expect(w.text()).toContain('可用 1 张'); expect(w.text()).toContain('FL-A1'); expect(w.text()).toContain('小格 2'); expect(w.text()).toContain('已封存')
 await click(w, '下一页'); expect(filmModelApi.styleResources).toHaveBeenLastCalledWith(1, 'COPY', 2, 10)
 vi.mocked(filmModelApi.styleResources).mockRejectedValueOnce(new Error('资源不可用'))
 await w.setProps({ kind: 'PLATE' }); await flushPromises(); expect(w.text()).toContain('资源不可用'); expect(w.text()).not.toContain('尚无关联网版')
 vi.mocked(filmModelApi.styleResources).mockResolvedValue({ data: { records: [{ id: 1, no: 'PL1', status: 'WASHED', position: '正面' }], total: 1, availableCount: 0, pageNum: 1, pageSize: 10 } } as any)
 await click(w, '重试'); expect(w.text()).toContain('印刷位置'); expect(w.text()).toContain('正面'); expect(w.text()).toContain('已洗版')
})
it('资源切换后旧页不覆盖新页，未展开资源时不拉取清单', async () => {
 const parent = drawer(); await flushPromises(); expect(filmModelApi.styleResources).not.toHaveBeenCalled()
 let resolve!: (v:any) => void
 vi.mocked(filmModelApi.styleResources).mockImplementationOnce(() => new Promise(done => { resolve = done }) as any)
 await click(parent, '底片 ·'); await click(parent, '网版 ·')
 resolve({ data: { records: [{ id: 1, no: '旧片', status: 'AVAILABLE' }], total: 1, availableCount: 1 } }); await flushPromises()
 expect(parent.text()).not.toContain('旧片'); expect(parent.text()).toContain('尚无关联网版')
})
