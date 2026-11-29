import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import FilmDerivedVersion from '../components/FilmDerivedVersion.vue'
import FilmVersionPanel from '../components/FilmVersionPanel.vue'
import FilmVersionFields from '../components/FilmVersionFields.vue'
import { ArtworkVersionStatusEnum as Status } from '@/enums/product/film'
import type { ArtworkView } from '@/types/engineering/printingArtwork'
const api=vi.hoisted(()=>({nextVersion:vi.fn(),revise:vi.fn(),copy:vi.fn()}))
const messages=vi.hoisted(()=>({warning:vi.fn(),success:vi.fn(),error:vi.fn()}))
vi.mock('@/api/product/film',()=>({printingArtworkApi:api}))
vi.mock('@/api/product',()=>({searchProduct:vi.fn().mockResolvedValue({data:[{productId:20,productCode:'NEW',productName:'新产品'}]}),listProductPage:vi.fn().mockResolvedValue({data:{records:[{productId:20,productCode:'NEW',productName:'新产品'}]}})}))
vi.mock('@/api/inventory/material',()=>({materialApi:{search:vi.fn().mockResolvedValue({data:{records:[]}})}}))
vi.mock('element-plus',async original=>({...await original<typeof import('element-plus')>(),ElMessage:messages}))
vi.mock('@/components/attachment/AttachmentCenter.vue',async()=>{
  const {defineComponent}=await import('vue')
  return {default:defineComponent({name:'AttachmentCenter',setup(_, {expose}){
    expose({uploading:false,getPendingEntries:()=>[],clearPending:vi.fn()});return()=>null
  }})}
})
const art=():ArtworkView=>({artworkId:1,artworkNo:'SOURCE',name:'源菲林',revision:3,defaultVersionId:12,versions:[
  {versionId:11,versionNo:'V1',status:Status.RELEASED.value,revision:4,drawingFileId:91,drawingFileName:'历史图纸.pdf',technicalSpec:'历史技术要求',stylesJson:JSON.stringify([{styleNo:'OLD',name:'历史正面',inkColor:'C001',inkNo:'黑墨',inkMaterialId:501}])},
  {versionId:12,versionNo:'V2',status:Status.RELEASED.value,revision:5,drawingFileId:92,technicalSpec:'当前技术要求',stylesJson:'[]'},
]})
const wrappers:ReturnType<typeof mount>[]=[]
const global={directives:{hasPermi:()=>{}},stubs:{ElDialog:{props:['modelValue'],template:'<aside v-if="modelValue"><slot/><slot name="footer"/></aside>'}}}
function state(w:any){return w.vm.$.setupState}
function render(data=art()) {const w=mount(FilmDerivedVersion,{props:{artwork:data,source:data.versions![0]},global});wrappers.push(w);return w}
beforeEach(()=>{vi.clearAllMocks();api.nextVersion.mockResolvedValue({data:{versionNo:'V10'}});api.revise.mockResolvedValue({data:{versionId:20}});api.copy.mockResolvedValue({data:{versionId:30,artworkId:3}})})
afterEach(()=>wrappers.splice(0).forEach(w=>w.unmount()))

describe('基于明确版本修订',()=>{
  it('继承选中的历史版本且采用后端建议，不按前端版本数量猜号',async()=>{
    const source=art(),w=render(source);await flushPromises()
    expect(state(w).draft).toMatchObject({versionNo:'V10',technicalSpec:'历史技术要求'})
    expect(state(w).styles[0]).toEqual({name:'历史正面',inkColor:'C001',inkNo:'黑墨',inkMaterialId:501})
    state(w).styles[0].name='新名称'
    expect(JSON.parse(source.versions![0].stylesJson!)[0].name).toBe('历史正面')
    expect(w.findComponent(FilmVersionFields).props('sourceId')).toBeUndefined()
    expect(w.text()).toContain('SOURCE / V1')
  })
  it('图纸选择与原因必填；沿用时提交明确来源及独立版本命令',async()=>{
    const w=render();await flushPromises();await state(w).save();expect(api.revise).not.toHaveBeenCalled()
    state(w).drawingMode='REUSE';await state(w).save();expect(api.revise).not.toHaveBeenCalled()
    state(w).reason='修改定位';await state(w).save()
    expect(api.revise).toHaveBeenCalledWith(11,expect.objectContaining({sourceRevision:4,drawingMode:'REUSE',draft:expect.objectContaining({expectedRevision:3,versionNo:'V10',reason:'修改定位',drawingFileId:91,technicalSpec:'历史技术要求'})}))
    expect(w.emitted('saved')).toEqual([[20]])
  })
  it('替换图纸校验资料类型，显式清空技术要求保持空串',async()=>{
    const w=render();await flushPromises()
    const fields=state(w).fields
    fields.getPendingEntries=()=>[{attachmentId:99}]
    state(w).uploaded({attachmentId:99});state(w).reason='换图';state(w).draft.technicalSpec=''
    await state(w).save();expect(api.revise).not.toHaveBeenCalled()
    fields.getPendingEntries=()=>[{attachmentId:99,documentType:'FILM'}]
    await state(w).save()
    expect(api.revise.mock.calls[0][1]).toMatchObject({drawingMode:'REPLACE',draft:{drawingFileId:99,drawingDocumentType:'FILM',technicalSpec:''}})
  })
  it('失败保留输入及请求号，重试不改来源，不自动发布或启用',async()=>{
    const w=render();await flushPromises();state(w).drawingMode='REPLACE';state(w).reason='重试原因'
    api.revise.mockRejectedValueOnce(new Error('附件不可读'))
    await state(w).save();expect(w.emitted('saved')).toBeUndefined();expect(state(w).reason).toBe('重试原因')
    await state(w).save()
    expect(api.revise.mock.calls[0][1].draft.requestId).toBe(api.revise.mock.calls[1][1].draft.requestId)
    expect(api.revise.mock.calls[1][0]).toBe(11)
    expect(api.revise.mock.calls[1][1].draft).not.toHaveProperty('disablePrevious')
  })
  it('编辑面板选历史版本后修订沿用同一版本，重新打开显示审计来源',async()=>{
    const data=art(),w=mount(FilmVersionPanel,{props:{artwork:data},global});wrappers.push(w)
    await state(w).selectVersion(11);await state(w).openRevision();await flushPromises()
    expect(w.findComponent(FilmDerivedVersion).props('source').versionId).toBe(11)
    state(w).deriving=false
    data.versions![0]={...data.versions![0],sourceVersionId:5,sourceArtworkNo:'ORIGINAL',sourceVersionNo:'V0',derivationReason:'旧版修订原因'}
    await w.setProps({artwork:{...data}});await flushPromises()
    expect(w.text()).toContain('ORIGINAL / V0');expect(w.text()).toContain('旧版修订原因')
  })
  it('独立复制不沿用旧编号名称或产品，重新填写后只调用复制接口',async()=>{
    const data={...art(),productIds:[10]},w=mount(FilmDerivedVersion,{props:{artwork:data,source:data.versions![0],independent:true},global});wrappers.push(w);await flushPromises()
    expect(state(w).basic).toMatchObject({artworkNo:'',name:'',productIds:[]});expect(state(w).draft.versionNo).toBe('V1')
    expect(api.nextVersion).not.toHaveBeenCalled()
    state(w).drawingMode='REUSE';state(w).reason='用于新产品';await state(w).save();expect(api.copy).not.toHaveBeenCalled()
    Object.assign(state(w).basic,{artworkNo:'NEW-FILM',name:'新菲林',productIds:[20]})
    await state(w).save()
    expect(api.copy).toHaveBeenCalledWith(11,expect.objectContaining({sourceRevision:4,draft:expect.objectContaining({expectedRevision:0,artworkNo:'NEW-FILM',name:'新菲林',productIds:[20],versionNo:'V1'})}))
    expect(api.copy.mock.calls[0][1].draft).not.toHaveProperty('sampleOrderId')
    expect(api.revise).not.toHaveBeenCalled();expect(w.emitted('saved')).toEqual([[30,3]])
    expect(data.productIds).toEqual([10])
  })
  it('面板复制成功发出新档案身份，原版本选择不被改成新档案版本',async()=>{
    const w=mount(FilmVersionPanel,{props:{artwork:art()},global});wrappers.push(w)
    await state(w).openRevision(true);await flushPromises()
    expect(w.findComponent(FilmDerivedVersion).props('independent')).toBe(true)
    w.findComponent(FilmDerivedVersion).vm.$emit('saved',30,3);await flushPromises()
    expect(w.emitted('copied')).toEqual([[30,3]]);expect(w.emitted('saved')).toBeUndefined()
    expect(state(w).selectedId).toBe(12)
  })
})
