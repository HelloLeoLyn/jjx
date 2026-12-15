import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import ResourcePage from '../index.vue'
vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: { list: vi.fn().mockResolvedValue({ data: [] }), upload: vi.fn(), downloadUrl: () => '', remove: vi.fn() } }))
const mocks=vi.hoisted(()=>({
  api:{dies:vi.fn(),frames:vi.fn(),importDieRegister:vi.fn(),products:vi.fn(),saveDie:vi.fn()},
  message:{error:vi.fn(),success:vi.fn(),warning:vi.fn()},
}))
vi.mock('vue-router',async original=>({...await original<typeof import('vue-router')>(),useRoute:()=>({name:'EngineeringDieResource'})}))
vi.mock('@/api/engineering/resource',()=>({engineeringResourceApi:mocks.api}))
vi.mock('@/api/product',()=>({searchProduct:vi.fn()}))
vi.mock('@/utils/format',()=>({download:vi.fn()}))
vi.mock('element-plus',async original=>({...await original<typeof import('element-plus')>(),ElMessage:mocks.message}))
const wrappers:ReturnType<typeof shallowMount>[]=[]
function render(){
  const w=shallowMount(ResourcePage,{global:{renderStubDefaultSlot:true,directives:{hasPermi:()=>{},loading:()=>{}},stubs:{
    ElCard:{template:'<section><slot name="header"/><slot/></section>'},
    ElDialog:{props:['modelValue'],template:'<aside v-if="modelValue"><slot/><slot name="footer"/></aside>'},
    ElTable:{props:['data'],template:'<div><slot/></div>'},ElTableColumn:{template:'<span/>'},ElDrawer:true,Pagination:true,
    ElAlert:{props:['title'],template:'<p>{{title}}</p>'},
  }}});wrappers.push(w);return w
}
function state(w:ReturnType<typeof render>){return (w.vm as any).$?.setupState || w.vm as any}
beforeEach(()=>{vi.clearAllMocks();mocks.api.dies.mockResolvedValue({data:{records:[],total:0}});mocks.api.products.mockResolvedValue({data:[]})})
afterEach(()=>{wrappers.splice(0).forEach(w=>w.unmount())})
describe('刀模存放登记表与机种关联',()=>{
  it('新入口先预演，完整展示错误/告警/空行，确认才导入',async()=>{
    const result={total:4,groups:1,relations:2,failed:1,errors:[{line:3,machineModel:'A-001',reason:'共用环'}],warnings:[{line:4,machineModel:'B-001',reason:'重复'}],skipped:[{line:5,machineModel:'',reason:'空机种号'}]}
    mocks.api.importDieRegister.mockResolvedValue({data:result})
    const w=render();await flushPromises();const s=state(w);const file=new File(['x'],'登记表.xlsx')
    expect(await s.previewRegister(file)).toBe(false)
    expect(mocks.api.importDieRegister).toHaveBeenCalledWith(file,true)
    expect(s.registerPreview).toBe(true);expect(s.registerIssues).toHaveLength(3)
    expect(w.text()).toContain('1组刀模');expect(w.text()).toContain('确认导入明确组')
    await s.confirmRegisterImport()
    expect(mocks.api.importDieRegister).toHaveBeenLastCalledWith(file,false);expect(s.registerPreview).toBe(false)
  })
  it('产品未建档的机种关联可回显和保存，不转成NaN产品ID',async()=>{
    mocks.api.products.mockResolvedValue({data:[{product_id:null,machine_model:'AD-010'}]})
    mocks.api.saveDie.mockResolvedValue({data:1})
    const w=render();await flushPromises();const s=state(w)
    await s.openDie({die_id:1,die_no:'DM-000001',die_name:'刀模',detail:'外形刀',remark:'原备注',location_id:121,slot_no:2})
    expect(s.dieForm.machineModels).toEqual(['AD-010']);expect(s.dieForm.detail).toBe('外形刀')
    expect(s.dieForm.locationId).toBe(121);expect(s.dieForm.slotNo).toBe(2)
    await s.saveDie();expect(mocks.api.saveDie).toHaveBeenCalledWith(expect.objectContaining({machineModels:['AD-010']}))
    expect(s.dieForm).not.toHaveProperty('productIds')
  })
  it('预演失败保留错误提示，不发导入请求',async()=>{
    mocks.api.importDieRegister.mockRejectedValue(new Error('表头不匹配'))
    const w=render();await flushPromises();const s=state(w)
    await s.previewRegister(new File(['x'],'错误.xlsx'))
    expect(s.registerPreview).toBe(false);expect(mocks.message.error).toHaveBeenCalledWith('表头不匹配');expect(mocks.api.importDieRegister).toHaveBeenCalledTimes(1)
  })
})
