import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import { reactive } from 'vue'
import PrintResources from '../index.vue'
import { ScreenFrameStatusEnum, ScreenPlateStatusEnum } from '@/enums/engineering/resource'

const api=vi.hoisted(()=>({listPrintFrames:vi.fn(),getPrintFrame:vi.fn(),createPrintFrame:vi.fn(),stretchPrintFrame:vi.fn(),createPrintPlate:vi.fn(),getPrintPlate:vi.fn(),releasePrintPlate:vi.fn(),failPrintPlate:vi.fn(),washPrintPlate:vi.fn(),scrapPrintPlate:vi.fn(),printPlateImpact:vi.fn(),editPrintFrameRemark:vi.fn(),screenFilmCopies:vi.fn()}))
const prompts=vi.hoisted(()=>({prompt:vi.fn()}))
const filmApi=vi.hoisted(()=>({copies:vi.fn()}))
const messages=vi.hoisted(()=>({warning:vi.fn(),success:vi.fn(),error:vi.fn()}))
const routing=vi.hoisted(()=>({current:undefined as any}))
vi.mock('@/api/engineering/resource',()=>({engineeringResourceApi:api}))
vi.mock('@/api/engineering/printingSearch',()=>({printingSearchApi:{search:vi.fn()}}))
vi.mock('@/api/product/film',async importOriginal=>({...await importOriginal<typeof import('@/api/product/film')>(),filmModelApi:{...(await importOriginal<typeof import('@/api/product/film')>()).filmModelApi,copies:filmApi.copies}}))
vi.mock('vue-router',async importOriginal=>({...await importOriginal<typeof import('vue-router')>(),useRoute:()=>routing.current}))
vi.mock('element-plus',async original=>({...await original<typeof import('element-plus')>(),ElMessage:messages,ElMessageBox:prompts}))

vi.mock('@/components/common-ui/TableActionColumn/index.vue',()=>({default:{template:'<div/>'}}))
const frame={frameId:5,frameNo:'WK-001',revision:2,status:ScreenFrameStatusEnum.READY.value,stretchId:7,plateId:null,stretches:[]}
function render() {return shallowMount(PrintResources,{global:{renderStubDefaultSlot:true,directives:{hasPermi:()=>{},loading:()=>{}},stubs:{FilmCopySelector:true,ElDialog:{template:'<aside><slot/><slot name="footer"/></aside>'},ElDrawer:{template:'<aside/>'},ElTable:{template:'<table/>',props:['data']},ElButton:{template:'<button @click="$emit(\'click\')"><slot/></button>'}}}})}
beforeEach(()=>{
 vi.clearAllMocks();routing.current=reactive({query:{}})
 api.listPrintFrames.mockResolvedValue({data:{records:[],total:0}})
 api.getPrintFrame.mockResolvedValue({data:{...frame}})
 api.createPrintFrame.mockResolvedValue({data:{frameId:5}})
 api.stretchPrintFrame.mockResolvedValue({data:{frameId:5}})
 api.createPrintPlate.mockResolvedValue({data:{plateId:41}})
 api.getPrintPlate.mockResolvedValue({data:{plateId:41,plateNo:'PL-001',status:ScreenPlateStatusEnum.PENDING.value,revision:3}})
 api.releasePrintPlate.mockResolvedValue({data:{plateId:41}});api.failPrintPlate.mockResolvedValue({data:{plateId:41}})
 api.printPlateImpact.mockResolvedValue({data:{plateRevision:3,impactToken:'a'.repeat(64),gaps:[{orderId:70,orderNo:'WO-070'}],orderIds:[70],unverified:[]}})
 api.washPrintPlate.mockResolvedValue({data:{plateId:41}});api.scrapPrintPlate.mockResolvedValue({data:{plateId:41}})
 prompts.prompt.mockResolvedValue({value:'  损坏  '})
 api.screenFilmCopies.mockResolvedValue({data:{records:[{copyId:5,copyNo:'FC-1',status:'AVAILABLE',filmNo:'FL-1',filmVersionNo:1,impositionNo:null,covers:[{styleId:11,styleNo:'ST-11',name:'正面',colorNo:'RED'},{styleId:12,styleNo:'ST-12',name:'背面',colorNo:'BLUE'}]}]}})
})
describe('网框与绷网维护入口（制版检验洗版统一在网框行）',()=>{
 it('通知按实体网版ID显示指定历史网版，查看不会自动放行',async()=>{
  api.getPrintPlate.mockResolvedValueOnce({data:{plateId:42,frameId:5,plateNo:'OLD-PLATE',status:ScreenPlateStatusEnum.WASHED.value,history:[]}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState;await s.openNotifiedPlate('42')
  expect(s.noticePlate.plateId).toBe(42);expect(s.noticePlate.status).toBe(ScreenPlateStatusEnum.WASHED.value);expect(s.noticeVisible).toBe(true)
  expect(api.releasePrintPlate).not.toHaveBeenCalled();expect(api.getPrintFrame).not.toHaveBeenCalled();w.unmount()
 })
 it('网版通知迟到响应不覆盖新通知，身份错误明确显示',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState;let old!:(value:any)=>void
  api.getPrintPlate.mockReturnValueOnce(new Promise(resolve=>{old=resolve}));const first=s.openNotifiedPlate(41)
  api.getPrintPlate.mockResolvedValueOnce({data:{plateId:42,frameId:6}});await s.openNotifiedPlate(42);old({data:{plateId:41,frameId:5}});await first;expect(s.noticePlate.plateId).toBe(42)
  api.getPrintPlate.mockResolvedValueOnce({data:{plateId:999}});await s.openNotifiedPlate(43);expect(s.noticeError).toContain('不匹配');w.unmount()
 })
 it('真实表格和详情DOM同时呈现框体正常、网版待检验、多菲林及实测张力',async()=>{
  api.listPrintFrames.mockResolvedValueOnce({data:{records:[{...frame,plateId:41,plateNo:'PL-001',mesh:300}],total:1}})
  api.getPrintFrame.mockResolvedValue({data:{...frame,plateId:41,stretches:[{stretchId:7,mesh:300,tensionNcm:20,qualified:true}]}})
  api.getPrintPlate.mockResolvedValue({data:{plateId:41,frameId:5,plateNo:'PL-001',status:ScreenPlateStatusEnum.PENDING.value,sourcesJson:JSON.stringify([
   {model:'FILM',copyId:31,filmId:11,filmNo:'FL-001',styles:[{styleId:101,styleNo:'A',name:'正面',inkColor:'RED'}]},
   {filmId:32,filmNo:'FL-002',versionId:22,styles:[{styleId:102,styleNo:'B',name:'背面',inkColor:'BLUE'}]},
  ]),history:[]}})
  const w=mount(PrintResources,{global:{directives:{hasPermi:()=>{},loading:()=>{}},stubs:{FilmCopySelector:true,ElDialog:{template:'<aside/>'},ElDrawer:{props:['modelValue'],template:'<aside v-if="modelValue"><slot/></aside>'}}}})
  await flushPromises()
  const table=w.find('.el-table').text()
  for(const value of ['框体状态','网版状态','正常','待检验','PL-001','FL-001','FL-002','正面','背面','20'])expect(table).toContain(value)
  await w.findAll('a').find(link=>link.text()==='PL-001')!.trigger('click');await flushPromises()
  expect(w.text()).toContain('框体正常不代表网版已放行')
  expect(w.text()).toContain('RED');expect(w.text()).toContain('BLUE');expect(w.text()).toContain('20 N/cm');w.unmount()
 })
 it('网框列表分开展示后端汇总的真实生产/打样占用与异常',async()=>{
   api.listPrintFrames.mockResolvedValueOnce({data:{records:[{...frame,plateId:41,plateNo:'PL-001',currentPlate:{plateId:41,frameId:5,status:ScreenPlateStatusEnum.RELEASED.value,usage:{state:'IN_USE',production:[{orderNo:'WO-301',processName:'印刷'}],samples:[{orderNo:'SO-501',processName:'打样印刷'}],anomalies:['同时存在生产占用与打样占用']}},currentStretch:null}],total:1}})
   const w=mount(PrintResources,{global:{directives:{hasPermi:()=>{},loading:()=>{}},stubs:{FilmCopySelector:true,ElDialog:{template:'<aside/>'},ElDrawer:{props:['modelValue'],template:'<aside v-if="modelValue"><slot/></aside>'}}}})
   await flushPromises()
   const table=w.find('.el-table').text()
   for(const value of ['使用情况','异常原因','使用中：生产：WO-301 · 印刷；打样：SO-501 · 打样印刷','同时存在生产占用与打样占用'])expect(table).toContain(value)
   w.unmount()
  })
 it('列表按网框分页，补读真实网版及张力，框体正常与网版待检验分开',async()=>{
  api.listPrintFrames.mockResolvedValueOnce({data:{records:[{...frame,plateId:41,plateNo:'PL-001'}],total:1}})
  api.getPrintFrame.mockResolvedValue({data:{...frame,stretches:[{stretchId:7,tensionNcm:20}]}})
  api.getPrintPlate.mockResolvedValue({data:{plateId:41,frameId:5,status:ScreenPlateStatusEnum.PENDING.value}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  expect(s.statusLabel(ScreenFrameStatusEnum.READY.value)).toBe('正常')
  expect(s.currentPlates.states.value[41].plate.status).toBe(ScreenPlateStatusEnum.PENDING.value)
  expect(s.currentPlates.stretches.value[5].stretch.tensionNcm).toBe(20)
  const action=(key:string)=>s.frameActions.find((a:any)=>a.key===key)
  expect(action('plate')).toBeUndefined()
  expect(action('inspect').permission).toBe('engineering:screen-resource:release')
   expect(action('inspect').visible({row:{plateId:41,currentPlate:{status:ScreenPlateStatusEnum.PENDING.value}}})).toBe(true)
   expect(action('inspect').visible({row:{plateId:41,currentPlate:{status:ScreenPlateStatusEnum.RELEASED.value}}})).toBe(false)
  expect(action('wash').permission).toBe('engineering:screen-resource:wash')
   expect(action('plateScrap').permission).toBe('engineering:resource:maintain')
  expect(action('stretch').visible({row:{...frame,plateId:41}})).toBe(false);w.unmount()
 })
 it('详情优先当前版，失败保留框体且可重试；切换网框忽略旧网版响应',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  api.getPrintFrame.mockResolvedValue({data:{...frame,plateId:41,stretches:[{stretchId:7,tensionNcm:20}]}})
  api.getPrintPlate.mockRejectedValueOnce(new Error('plate offline'))
  await s.openDetail(frame);expect(s.detail.frameNo).toBe('WK-001');expect(s.detailPlateError).toBe('plate offline')
  expect(s.detailPlate).toBe(null);expect(s.currentStretch.tensionNcm).toBe(20)
  let finish!:(value:any)=>void;api.getPrintPlate.mockReturnValueOnce(new Promise(resolve=>{finish=resolve}))
  const first=s.openDetail(frame);await flushPromises()
  api.getPrintFrame.mockResolvedValueOnce({data:{frameId:6,frameNo:'WK-002',plateId:null,stretches:[]}})
  await s.openDetail({frameId:6});finish({data:{plateId:41,frameId:5}});await first
  expect(s.detail.frameNo).toBe('WK-002');expect(s.detailPlate).toBe(null);w.unmount()
 })
 it('详情读取新鲜网版与放行记录，关闭抽屉不写入迟到资料',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  api.getPrintFrame.mockResolvedValue({data:{...frame,plateId:41}})
  api.getPrintPlate.mockResolvedValue({data:{plateId:41,frameId:5,status:ScreenPlateStatusEnum.RELEASED.value,history:[{description:'检验合格'}]}})
  await s.openDetail(frame);expect(s.detailPlate.status).toBe(ScreenPlateStatusEnum.RELEASED.value)
  expect(s.detailPlate.history[0].description).toBe('检验合格')
  let finish!:(value:any)=>void;api.getPrintFrame.mockReturnValueOnce(new Promise(resolve=>{finish=resolve}))
  const pending=s.openDetail(frame);s.detailVisible=false;await flushPromises()
  finish({data:{...frame,plateId:41}});await pending;expect(s.detail).toBe(null);expect(s.detailPlate).toBe(null);w.unmount()
 })
 it('空列表也能新增真实网框；失败保留输入及请求号，成功刷新定位新框',async()=>{
  const w=render();await flushPromises();await w.findAll('button').find(b=>b.text()==='新增网框')!.trigger('click')
  const s=(w.vm as any).$.setupState;expect(s.frameCreateVisible).toBe(true)
  await s.submitFrameCreate();expect(api.createPrintFrame).not.toHaveBeenCalled()
  Object.assign(s.frameForm,{frameNo:' WK-001 ',frameType:' 大框 ',location:' A区 '})
  api.createPrintFrame.mockRejectedValueOnce(new Error('框号已存在'));await s.submitFrameCreate()
  expect(s.frameCreateVisible).toBe(true);expect(s.frameForm.frameNo).toBe(' WK-001 ');expect(s.frameCreateError).toBe('框号已存在')
  const command=api.createPrintFrame.mock.calls[0][0];await s.submitFrameCreate()
  expect(api.createPrintFrame.mock.calls[1][0]).toEqual(command)
  expect(command).toMatchObject({frameNo:'WK-001',frameType:'大框',location:'A区',expectedRevision:0})
  expect(s.frameCreateVisible).toBe(false);expect(api.listPrintFrames).toHaveBeenLastCalledWith(expect.objectContaining({keyword:'WK-001',pageNum:1}));w.unmount()
 })
 it('新增提交中重复点击只发送一次',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState;s.openFrameCreate();s.frameForm.frameNo='WK-001'
  let resolve!:(v:any)=>void;api.createPrintFrame.mockReturnValueOnce(new Promise(done=>{resolve=done}))
  const first=s.submitFrameCreate();await s.submitFrameCreate();expect(api.createPrintFrame).toHaveBeenCalledOnce()
  resolve({data:{frameId:5}});await first;w.unmount()
 })
 it('未绷网不影响打开绷网表单，绷网命令带实际数据及合格结论',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:null}});await s.openStretch(frame)
  Object.assign(s.stretchForm,{mesh:300,tensionNcm:20,material:'聚酯',qualified:true});await s.submitStretch()
  expect(api.stretchPrintFrame).toHaveBeenCalledWith(5,expect.objectContaining({expectedRevision:2,mesh:300,tensionNcm:20,material:'聚酯',qualified:true}));w.unmount()
 })

 it('制版动作带独立权限码；已有网版/未绷网/绷网不合格时置灰并给原因',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  const action=s.frameActions.find((a:any)=>a.key==='make')
  expect(action.permission).toBe('engineering:screen-resource:make')
  const base={...frame,currentStretch:{stretchId:7,qualified:true}}
  expect(action.disabled({row:{...base,currentStretch:undefined}})).toBe(true)
  expect(action.disabledReason({row:{...base,currentStretch:undefined}})).toContain('还没有绷网')
  expect(action.disabledReason({row:{...base,currentStretch:{stretchId:7,qualified:false}}})).toContain('绷网未合格')
  expect(action.disabledReason({row:{...base,plateId:41}})).toContain('已有当前网版')
  expect(action.disabled({row:base})).toBe(false)
  w.unmount()
 })
 it('网框行制版：默认全选底片覆盖色版，提交按实际勾选写来源并刷新当前网版',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:7,stretches:[{stretchId:7,mesh:300,tensionNcm:20,qualified:true}]}})
  const row={...frame,currentStretch:{stretchId:7,qualified:true}}
  await s.openMake(row);await flushPromises()
  expect(s.makeVisible).toBe(true)
  expect(s.makeCopyIds).toEqual([5])
  expect(s.makeStyleIds).toEqual([11,12])
  s.makeSelections[5]=[11]
  await s.submitMake()
  expect(api.createPrintPlate).toHaveBeenCalledTimes(1)
  const payload=api.createPrintPlate.mock.calls[0][0]
  expect(payload).toMatchObject({frameId:5,stretchId:7,position:'居中'})
  expect(JSON.parse(payload.sourcesJson)).toEqual([{model:'FILM',copyId:5,styles:[{styleId:11}]}])
  expect(s.makeVisible).toBe(false)
  w.unmount()
 })
 it('制版弹窗加宽到 1000–1100px，覆盖色版清单独立成固定高度滚动区',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:7,stretches:[{stretchId:7,mesh:300,tensionNcm:20,qualified:true}]}})
  await s.openMake({...frame,currentStretch:{stretchId:7,qualified:true}});await flushPromises()
  const dialogs=w.findAll('aside').filter(node=>node.attributes('width')!==undefined)
  expect(dialogs.some(node=>node.attributes('width')==='1060px')).toBe(true)
  const panel=w.find('.make-covers-panel')
  expect(panel.exists()).toBe(true)
  expect(panel.attributes('role')).toBe('group')
  expect(w.find('.make-body').exists()).toBe(true)
  expect(w.find('.make-footer').exists()).toBe(true)
  w.unmount()
 })
 it('多底片按片分组、默认全选，逐行取消只提交勾选行，覆盖行取并集',async()=>{
  api.screenFilmCopies.mockResolvedValueOnce({data:{records:[
   {copyId:5,copyNo:'FC-1',status:'AVAILABLE',size:'300 × 200 mm',filmId:1,filmNo:'FL-1',filmVersionId:11,filmVersionNo:1,covers:[{styleId:11,styleNo:'ST-11',name:'正面',colorNo:'RED'},{styleId:12,styleNo:'ST-12',name:'背面',colorNo:'BLUE'}]},
   {copyId:6,copyNo:'FC-2',status:'AVAILABLE',size:'300 × 200 mm',filmId:1,filmNo:'FL-1',filmVersionId:11,filmVersionNo:1,covers:[{styleId:13,styleNo:'ST-13',name:'烫金',colorNo:'GOLD'}]},
  ]}})
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:7,stretches:[{stretchId:7,mesh:300,tensionNcm:20,qualified:true}]}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  await s.openMake({...frame,currentStretch:{stretchId:7,qualified:true}});await flushPromises()
  s.makeCopyIds=[5,6];s.syncMakeSelections()
  expect(s.makeGroups.map((group:any)=>group.copyId)).toEqual([5,6])
  expect(s.makeGroups.every((group:any)=>group.allSelected)).toBe(true)
  expect(s.makeGroups.map((group:any)=>group.sizeLabel)).toEqual(['300 × 200 mm','300 × 200 mm'])
  expect(s.makeStyleIds).toEqual([11,12,13])
  expect(s.makeMismatch).toBe(null)
  s.makeSelections[5]=[11]
  expect(s.makeStyleIds).toEqual([11,13])
  expect(s.makeSelectedRowCount).toBe(2)
  await s.submitMake()
  expect(api.createPrintPlate).toHaveBeenCalledTimes(1)
  expect(JSON.parse(api.createPrintPlate.mock.calls[0][0].sourcesJson)).toEqual([
   {model:'FILM',copyId:5,styles:[{styleId:11}]},
   {model:'FILM',copyId:6,styles:[{styleId:13}]},
  ])
  w.unmount()
 })
 it('整张底片色版全部取消时不写入来源，只保留实际勾选片',async()=>{
  api.screenFilmCopies.mockResolvedValueOnce({data:{records:[
   {copyId:5,copyNo:'FC-1',status:'AVAILABLE',filmId:1,filmNo:'FL-1',filmVersionNo:1,covers:[{styleId:11,styleNo:'ST-11'}]},
   {copyId:6,copyNo:'FC-2',status:'AVAILABLE',filmId:1,filmNo:'FL-1',filmVersionNo:1,covers:[{styleId:12,styleNo:'ST-12'}]},
  ]}})
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:7,stretches:[{stretchId:7,mesh:300,tensionNcm:20,qualified:true}]}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  await s.openMake({...frame,currentStretch:{stretchId:7,qualified:true}});await flushPromises()
  s.makeCopyIds=[5,6];s.syncMakeSelections()
  s.makeSelections[6]=[]
  await s.submitMake()
  expect(JSON.parse(api.createPrintPlate.mock.calls[0][0].sourcesJson)).toEqual([{model:'FILM',copyId:5,styles:[{styleId:11}]}])
  w.unmount()
 })
 it('底片尺寸/版式不一致时醒目提醒但允许继续提交',async()=>{
  api.screenFilmCopies.mockResolvedValueOnce({data:{records:[
   {copyId:5,copyNo:'FC-1',status:'AVAILABLE',size:'300 × 200 mm',impositionId:1,impositionNo:'IM-1',covers:[{styleId:11,styleNo:'ST-11'}]},
   {copyId:6,copyNo:'FC-2',status:'AVAILABLE',size:'400 × 300 mm',impositionId:2,impositionNo:'IM-2',covers:[{styleId:12,styleNo:'ST-12'}]},
  ]}})
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:7,stretches:[{stretchId:7,mesh:300,tensionNcm:20,qualified:true}]}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  await s.openMake({...frame,currentStretch:{stretchId:7,qualified:true}});await flushPromises()
  s.makeCopyIds=[5,6];s.syncMakeSelections()
  expect(s.makeMismatch).toContain('尺寸 300 × 200 mm / 400 × 300 mm')
  expect(s.makeMismatch).toContain('版式 拼版 IM-1 / 拼版 IM-2')
  expect(s.makeMismatch).toContain('不会拦截提交')
  await s.submitMake()
  expect(api.createPrintPlate).toHaveBeenCalledTimes(1)
  expect(JSON.parse(api.createPrintPlate.mock.calls[0][0].sourcesJson)).toHaveLength(2)
  w.unmount()
 })
 it('使用专用分页接口，返回可用及剩余可用底片',async()=>{
  api.screenFilmCopies.mockResolvedValueOnce({data:{records:[
   {copyId:5,copyNo:'FC-1',status:'AVAILABLE',covers:[{styleId:11,styleNo:'ST-11'}]},
   {copyId:7,copyNo:'FC-3',status:'REMAINING',covers:[{styleId:13,styleNo:'ST-13'}]},
  ]}})
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:7,stretches:[{stretchId:7,mesh:300,tensionNcm:20,qualified:true}]}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  await s.openMake({...frame,currentStretch:{stretchId:7,qualified:true}});await flushPromises()
  expect(api.screenFilmCopies).toHaveBeenCalledWith({keyword:undefined,pageNum:1,pageSize:20})
   expect(s.makeCopies.map((copy:any)=>copy.copyId)).toEqual([5,7])
  w.unmount()
 })
 it('分页选择新增底片保留原片手工勾选，取消整片清理其行选择',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  await s.openMake({...frame,currentStretch:{stretchId:7,qualified:true}})
  s.makeSelections[5]=[11]
  const existing=s.makeSelectedCopies[0], next={copyId:126,copyNo:'CP126',covers:[{styleId:26}]}
  s.updateMakeCopies([existing,next]);expect(s.makeSelections[5]).toEqual([11]);expect(s.makeSelections[126]).toEqual([26])
  s.updateMakeCopies([next]);expect(s.makeSelections[5]).toBeUndefined();expect(s.makeCopyIds).toEqual([126]);w.unmount()
 })
 it('当前网版已被替换时不打开处置表单',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,plateId:99}})
  await s.operateCurrentPlate({...frame,plateId:41},'wash')
  expect(api.printPlateImpact).not.toHaveBeenCalled();expect(api.washPrintPlate).not.toHaveBeenCalled();expect(messages.error).toHaveBeenCalledWith(expect.stringContaining('已变化'));w.unmount()
 })

 it('从网框操作先读取当前网版，用最新revision打开检验',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  const inspect=vi.fn();s.plateOperations={openInspect:inspect}
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,plateId:41}})
  api.getPrintPlate.mockResolvedValueOnce({data:{plateId:41,frameId:5,revision:9,status:ScreenPlateStatusEnum.PENDING.value}})
  await s.operateCurrentPlate({...frame,plateId:41},'inspect')
  expect(inspect).toHaveBeenCalledWith(expect.objectContaining({plateId:41,revision:9}));w.unmount()
 })

 it('带入菲林无可用片时回退其他可用底片，不把候选误报为空',async()=>{
  routing.current.query={filmNo:'EMPTY-FILM'}
  api.screenFilmCopies.mockResolvedValueOnce({data:{records:[],total:0}}).mockResolvedValueOnce({data:{records:[{copyId:126,copyNo:'CP126',covers:[{styleId:26}]}],total:1}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  await s.openMake({...frame,currentStretch:{stretchId:7,qualified:true}})
  expect(api.screenFilmCopies).toHaveBeenNthCalledWith(1,{keyword:'EMPTY-FILM',pageNum:1,pageSize:20})
  expect(api.screenFilmCopies).toHaveBeenNthCalledWith(2,{pageNum:1,pageSize:20})
  expect(s.makeCopyIds).toEqual([126]);expect(s.makeError).toBe('');w.unmount()
 })

})
