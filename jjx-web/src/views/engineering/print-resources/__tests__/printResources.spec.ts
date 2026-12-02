import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import { reactive } from 'vue'
import PrintResources from '../index.vue'
import FilmCopySelector from '@/components/printing/FilmCopySelector.vue'
import { ArtworkVersionStatusEnum, FilmCopyStatusEnum } from '@/enums/product/film'
import { ScreenFrameStatusEnum, ScreenPlateStatusEnum } from '@/enums/engineering/resource'

const api=vi.hoisted(()=>({listPrintFrames:vi.fn(),getPrintFrame:vi.fn(),createPrintFrame:vi.fn(),stretchPrintFrame:vi.fn(),createPrintPlate:vi.fn(),getPrintPlate:vi.fn(),releasePrintPlate:vi.fn(),failPrintPlate:vi.fn(),washPrintPlate:vi.fn(),scrapPrintPlate:vi.fn(),printPlateImpact:vi.fn(),editPrintFrameRemark:vi.fn()}))
const prompts=vi.hoisted(()=>({prompt:vi.fn()}))
const artworks=vi.hoisted(()=>({detail:vi.fn()}))
const messages=vi.hoisted(()=>({warning:vi.fn(),success:vi.fn(),error:vi.fn()}))
const routing=vi.hoisted(()=>({current:undefined as any}))
vi.mock('@/api/engineering/resource',()=>({engineeringResourceApi:api}))
vi.mock('@/api/product/film',()=>({printingArtworkApi:artworks}))
vi.mock('@/api/engineering/printingSearch',()=>({printingSearchApi:{search:vi.fn()}}))
vi.mock('vue-router',()=>({useRoute:()=>routing.current}))
vi.mock('element-plus',async original=>({...await original<typeof import('element-plus')>(),ElMessage:messages,ElMessageBox:prompts}))

vi.mock('@/components/common-ui/TableActionColumn/index.vue',()=>({default:{template:'<div/>'}}))
const frame={frameId:5,frameNo:'WK-001',revision:2,status:ScreenFrameStatusEnum.READY.value,stretchId:7,plateId:null,stretches:[]}
const artwork={artworkId:11,artworkNo:'PW-001',name:'真实菲林',versions:[
 {versionId:21,versionNo:'V1',stylesJson:JSON.stringify([{styleId:101,styleNo:'A',name:'正面',inkColor:'RED'},{styleId:102,styleNo:'B',name:'背面',inkColor:'BLUE'}]),status:ArtworkVersionStatusEnum.RELEASED.value},
 {versionId:22,versionNo:'V2',status:ArtworkVersionStatusEnum.DRAFT.value},
],films:[
 {model:'FILM',copyId:31,filmId:11,filmNo:'FL-001',status:FilmCopyStatusEnum.AVAILABLE.value},
 {filmId:32,filmNo:'OTHER-VERSION',versionId:22,status:FilmCopyStatusEnum.AVAILABLE.value},
 {filmId:33,filmNo:'ARCHIVED',versionId:21,status:FilmCopyStatusEnum.ARCHIVED.value},
]}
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
 artworks.detail.mockImplementation(async()=>({data:artwork}))
})
describe('网版作业完整录入入口',()=>{
 it.each(['wash','scrap'] as const)('网版%s先预览新增缺版再确认，提交绑定原网版及影响凭证',async(action)=>{
  api.getPrintFrame.mockResolvedValue({data:{...frame,plateId:41}})
  api.getPrintPlate.mockResolvedValue({data:{plateId:41,frameId:5,revision:3}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  await s.wash(frame,action)
  expect(prompts.prompt).toHaveBeenCalledWith(expect.stringContaining('WO-070'),expect.any(String),expect.any(Object))
  expect(api.printPlateImpact.mock.invocationCallOrder[0]).toBeLessThan(prompts.prompt.mock.invocationCallOrder[0])
  expect(action==='wash'?api.washPrintPlate:api.scrapPrintPlate).toHaveBeenCalledWith(41,expect.objectContaining({expectedRevision:3,impactToken:'a'.repeat(64),reason:'损坏'}))
  expect(action==='wash'?api.scrapPrintPlate:api.washPrintPlate).not.toHaveBeenCalled();w.unmount()
 })
 it('取消处置或网版身份不一致时不发送洗版命令',async()=>{
  api.getPrintFrame.mockResolvedValue({data:{...frame,plateId:41}})
  api.getPrintPlate.mockResolvedValue({data:{plateId:41,frameId:5,revision:3}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  prompts.prompt.mockRejectedValueOnce('cancel');await s.wash(frame)
  expect(api.washPrintPlate).not.toHaveBeenCalled()
  api.getPrintPlate.mockResolvedValueOnce({data:{plateId:41,frameId:999,revision:3}});await s.wash(frame)
  expect(prompts.prompt).toHaveBeenCalledOnce();expect(messages.error).toHaveBeenCalledWith(expect.stringContaining('身份已变化'))
  expect(api.washPrintPlate).not.toHaveBeenCalled();w.unmount()
 })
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
 it('列表按网框分页，补读真实网版及张力，框体正常与网版待检验分开',async()=>{
  api.listPrintFrames.mockResolvedValueOnce({data:{records:[{...frame,plateId:41,plateNo:'PL-001'}],total:1}})
  api.getPrintFrame.mockResolvedValue({data:{...frame,stretches:[{stretchId:7,tensionNcm:20}]}})
  api.getPrintPlate.mockResolvedValue({data:{plateId:41,frameId:5,status:ScreenPlateStatusEnum.PENDING.value}})
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  expect(s.statusLabel(ScreenFrameStatusEnum.READY.value)).toBe('正常')
  expect(s.currentPlates.states.value[41].plate.status).toBe(ScreenPlateStatusEnum.PENDING.value)
  expect(s.currentPlates.stretches.value[5].stretch.tensionNcm).toBe(20)
  const visible=(key:string,row:any)=>s.frameActions.find((a:any)=>a.key===key).visible({row})
  expect(visible('inspect',{plateId:41})).toBe(true)
  expect(visible('plate',{...frame,plateId:41})).toBe(false)
  expect(visible('stretch',{...frame,plateId:41})).toBe(false)
  s.currentPlates.states.value[41].plate.status=ScreenPlateStatusEnum.RELEASED.value
  expect(visible('inspect',{plateId:41})).toBe(false)
  expect(visible('wash',{plateId:41})).toBe(true);w.unmount()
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
 it('历史上下文不写旧版本，勾选新实体片后以新来源保存并保留部分样式',async()=>{
  routing.current.query={artworkId:'11',versionId:'21'}
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  expect(s.carriedVersion).toMatchObject({artworkId:11,versionId:21,versionNo:'V1'})
  await s.openPlate(frame);await flushPromises()
  const selector=w.findComponent(FilmCopySelector)
  expect(selector.exists()).toBe(true)
  const sources=[{model:'FILM',copyId:31,filmId:11,filmNo:'FL-001',styles:[{styleId:101,styleNo:'A',name:'正面',inkColor:'RED'},{styleId:102,styleNo:'B',name:'背面',inkColor:'BLUE'}],styleNos:['A','B']},
    {model:'FILM',copyId:41,filmId:12,filmNo:'FL-002',styles:[{styleId:103,styleNo:'C',name:'背面',inkColor:'BLACK'}],styleNos:['C']}]
  selector.vm.$emit('update:modelValue',sources);await flushPromises();s.plateSources[0].styleNos=['A'];await s.submitPlate()
  expect(api.createPrintPlate).toHaveBeenCalledWith(expect.objectContaining({frameId:5,stretchId:7,expectedRevision:2,
    sourcesJson:JSON.stringify([{model:'FILM',copyId:31,styles:[{styleId:101}]},{model:'FILM',copyId:41,styles:[{styleId:103}]}])}))
  expect(w.text()).not.toContain('加入本次制版')
  expect(api.releasePrintPlate).not.toHaveBeenCalled();expect(messages.success).toHaveBeenCalledWith(expect.stringContaining('待另一位'));w.unmount()
 })
 it('样式加载中、未选菲林或某片没有样式时不提交',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState;await s.openPlate(frame);await flushPromises()
  await s.submitPlate();expect(api.createPrintPlate).not.toHaveBeenCalled()
  const selector=w.findComponent(FilmCopySelector)
  selector.vm.$emit('update:modelValue',[{model:'FILM',copyId:31,filmId:11,styleNos:['A'],styles:[]}]);selector.vm.$emit('loading',true);await flushPromises()
  await s.submitPlate();expect(api.createPrintPlate).not.toHaveBeenCalled()
  selector.vm.$emit('loading',false);await flushPromises();s.plateSources[0].styleNos=[];await s.submitPlate();expect(api.createPrintPlate).not.toHaveBeenCalled();w.unmount()
 })
 it('保存失败保留已选片和样式，重试沿用请求号',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState;await s.openPlate(frame);await flushPromises()
  w.findComponent(FilmCopySelector).vm.$emit('update:modelValue',[{model:'FILM',copyId:31,filmId:11,filmNo:'FL-001',styleNos:['A'],styles:[{styleId:101,styleNo:'A',name:'正面',inkColor:'RED'}]}]);await flushPromises()
  api.createPrintPlate.mockRejectedValueOnce(new Error('保存连接失败'));await s.submitPlate()
  expect(s.plateVisible).toBe(true);expect(s.plateSources[0].styleNos).toEqual(['A'])
  const command=api.createPrintPlate.mock.calls[0][0];await s.submitPlate()
  expect(api.createPrintPlate.mock.calls[1][0]).toEqual(command);expect(s.plateVisible).toBe(false);w.unmount()
 })
 it('未绷网不能打开制版，绷网命令带实际数据及合格结论',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  api.getPrintFrame.mockResolvedValueOnce({data:{...frame,stretchId:null}});await s.openPlate(frame);expect(s.plateVisible).toBe(false)
  await s.openStretch(frame);Object.assign(s.stretchForm,{mesh:300,tensionNcm:20,material:'聚酯',qualified:true});await s.submitStretch()
  expect(api.stretchPrintFrame).toHaveBeenCalledWith(5,expect.objectContaining({expectedRevision:2,mesh:300,tensionNcm:20,material:'聚酯',qualified:true}));w.unmount()
 })
 it('草稿及非所属版本不被带入，来源切换迟到响应不能覆盖新来源',async()=>{
  routing.current.query={artworkId:'11',versionId:'22'}
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState;expect(s.carriedVersion).toBe(null);expect(s.contextError).toContain('尚未发布')
  let resolve!:(v:any)=>void;artworks.detail.mockReturnValueOnce(new Promise(done=>{resolve=done}))
  routing.current.query={artworkId:'11',versionId:'21'};await flushPromises()
  routing.current.query={artworkId:'11',versionId:'22'};await flushPromises();resolve({data:artwork});await flushPromises()
  expect(s.carriedVersion).toBe(null);w.unmount()
 })
 it('检验放行沿用原权限，缺检验记录不提交，403失败保留输入和请求号',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState
  expect(s.frameActions.find((a:any)=>a.key==='inspect').permission).toBe('engineering:screen-resource:release')
  expect(s.frameActions.find((a:any)=>a.key==='inspect').visible({row:{plateId:null}})).toBe(false)
  await s.openInspection({plateId:41});await s.submitInspection();expect(api.releasePrintPlate).not.toHaveBeenCalled()
  s.inspectionForm.inspection=' 对位、线条检验合格 '
  api.releasePrintPlate.mockRejectedValueOnce(new Error('制版人不能放行本人制版'));await s.submitInspection()
  expect(s.inspectionVisible).toBe(true);expect(s.inspectionError).toContain('不能放行');expect(s.inspectionForm.inspection).toContain('对位')
  const first=api.releasePrintPlate.mock.calls[0][1];await s.submitInspection()
  expect(api.releasePrintPlate).toHaveBeenLastCalledWith(41,first);expect(first).toMatchObject({expectedRevision:3,inspection:'对位、线条检验合格'});expect(s.inspectionVisible).toBe(false);w.unmount()
 })
 it('不合格走fail接口，已放行版不重复检验',async()=>{
  const w=render();await flushPromises();const s=(w.vm as any).$.setupState;await s.openInspection({plateId:41})
  Object.assign(s.inspectionForm,{passed:false,inspection:'图案缺损'});await s.submitInspection()
  expect(api.failPrintPlate).toHaveBeenCalledWith(41,expect.objectContaining({inspection:'图案缺损'}));expect(api.releasePrintPlate).not.toHaveBeenCalled()
  api.getPrintPlate.mockResolvedValueOnce({data:{plateId:41,status:ScreenPlateStatusEnum.RELEASED.value,revision:4}})
  await s.openInspection({plateId:41});expect(s.canInspect).toBe(false);await s.submitInspection();expect(api.failPrintPlate).toHaveBeenCalledOnce();w.unmount()
 })
})
