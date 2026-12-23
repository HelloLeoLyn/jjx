import { mount, flushPromises } from '@vue/test-utils'
import { beforeEach, afterEach, it, expect, vi } from 'vitest'
import Picker from '../ProductPicker.vue'
const api = vi.hoisted(() => ({ search: vi.fn(), info: vi.fn() }))
vi.mock('@/api/product', () => ({ productApi: api }))
const row = (id:number) => ({ productId:id, productCode:`GF-00${id}`, productName:`产品${id}` })
const wrappers:any[]=[]
function mountPicker(props:any={}) {
 const w=mount(Picker,{props:{modelValue:null,valueType:'productId',...props},global:{stubs:{
 ElSelect:{name:'ElSelect',props:['remoteMethod','loading','modelValue'],emits:['focus','clear','update:modelValue'],template:'<div><slot/><slot name="footer"/></div>'},
 ElOption:{props:['label','value'],template:'<span>{{label}}</span>'}
 }}});wrappers.push(w);return w
}
function select(w:any) {return w.findComponent({name:'ElSelect'})}
beforeEach(()=>{vi.useFakeTimers();api.search.mockResolvedValue({code:200,data:[row(1)]})})
afterEach(()=>{wrappers.splice(0).forEach(w=>w.unmount());vi.useRealTimers();vi.resetAllMocks()})
it('旧入口仍调用通用产品搜索，自定义入口仅调用注入搜索并可选中产品',async()=>{
 const old=mountPicker();select(old).vm.$emit('focus');await flushPromises();expect(api.search).toHaveBeenCalledWith('',undefined)
 api.search.mockClear();const provider=vi.fn().mockResolvedValue({code:200,data:[row(2)]});const w=mountPicker({searchMethod:provider})
 select(w).vm.$emit('focus');await flushPromises();expect(provider).toHaveBeenCalledWith('',undefined);expect(api.search).not.toHaveBeenCalled();expect(w.text()).toContain('GF-002')
 select(w).props('remoteMethod')('GF-002');await vi.advanceTimersByTimeAsync(301);await flushPromises();expect(provider).toHaveBeenLastCalledWith('GF-002',undefined)
 select(w).vm.$emit('update:modelValue',2);expect(w.emitted('change')!.at(-1)).toEqual([2,row(2)])
})
it('失败后聚焦可重试，清空输入恢复默认候选，清空选项输出null',async()=>{
 const provider=vi.fn().mockRejectedValueOnce(new Error('失败')).mockResolvedValue({code:200,data:[row(1)]})
 const w=mountPicker({searchMethod:provider});select(w).vm.$emit('focus');await flushPromises();select(w).vm.$emit('focus');await flushPromises();expect(w.text()).toContain('GF-001')
 provider.mockResolvedValue({code:200,data:[row(2)]});select(w).props('remoteMethod')('GF-002');await vi.advanceTimersByTimeAsync(301);await flushPromises();expect(w.text()).toContain('GF-002')
 select(w).props('remoteMethod')('');await flushPromises();expect(w.text()).toContain('GF-001')
 select(w).vm.$emit('clear');expect(w.emitted('update:modelValue')!.at(-1)).toEqual([null])
})
it('迟到响应和切换搜索来源不会覆盖当前候选',async()=>{
 let done!:(v:any)=>void
 const provider=vi.fn().mockImplementationOnce(()=>new Promise(resolve=>done=resolve)).mockResolvedValue({code:200,data:[row(2)]})
 const w=mountPicker({searchMethod:provider});select(w).props('remoteMethod')('旧');await vi.advanceTimersByTimeAsync(301)
 select(w).props('remoteMethod')('新');await vi.advanceTimersByTimeAsync(301);await flushPromises();done({code:200,data:[row(1)]});await flushPromises()
 expect(w.text()).toContain('GF-002');expect(w.text()).not.toContain('GF-001')
 const other=vi.fn().mockResolvedValue({code:200,data:[row(3)]});await w.setProps({searchMethod:other});select(w).vm.$emit('focus');await flushPromises();expect(w.text()).toContain('GF-003');expect(w.text()).not.toContain('GF-002')
})

it('分页搜索不限前200产品，翻页带查询条件且选中产品保留标签',async()=>{
 const provider=vi.fn().mockResolvedValueOnce({data:{records:[row(1)],total:235}}).mockResolvedValueOnce({data:{records:[row(201)],total:235}}).mockResolvedValue({data:{records:[row(235)],total:1}})
 const w=mountPicker({pageMethod:provider});select(w).vm.$emit('focus');await flushPromises()
 expect(provider).toHaveBeenLastCalledWith('',1,20)
 const state=(w.vm as any).$.setupState;await state.loadPage(11);expect(w.text()).toContain('GF-00201')
 select(w).vm.$emit('update:modelValue',201);await w.setProps({modelValue:201})
 select(w).props('remoteMethod')('MODEL235');await vi.advanceTimersByTimeAsync(301);await flushPromises()
 expect(provider).toHaveBeenLastCalledWith('MODEL235',1,20);expect(state.total).toBe(1);expect(w.text()).toContain('GF-00201');expect(w.text()).toContain('GF-00235')
 expect(api.search).not.toHaveBeenCalled()
})

it('专用分页按ID回显走同权限查询，不读取通用产品详情',async()=>{
 const resolve=vi.fn().mockResolvedValue({code:200,data:row(235)})
 const w=mountPicker({modelValue:235,pageMethod:vi.fn(),resolveMethod:resolve});await flushPromises()
 expect(resolve).toHaveBeenCalledWith(235);expect(api.info).not.toHaveBeenCalled();expect(w.text()).toContain('GF-00235')
})
