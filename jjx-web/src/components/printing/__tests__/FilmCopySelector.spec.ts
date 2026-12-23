import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import Selector from '../FilmCopySelector.vue'
const api=vi.hoisted(()=>({copies:vi.fn(),copyEngineering:vi.fn()}))
vi.mock('@/api/product/film',()=>({filmModelApi:api}))
function render(props:any={}) {return shallowMount(Selector,{props:{modelValue:[],...props},global:{stubs:{ElSelect:{template:'<div><slot/><slot name="footer"/></div>'},ElOption:true,ElPagination:true}}})}
const copy=(id:number)=>({copyId:id,copyNo:`CP${id}`,status:'AVAILABLE',covers:[{styleId:id,productCode:`P${id}`}]})
beforeEach(()=>{vi.resetAllMocks();api.copies.mockResolvedValue({data:{records:[],total:0}})})
describe('实体底片公共选择器',()=>{
 it('可翻过前100条、保留已选片，搜索回第一页，原始模式不读其他权限接口',async()=>{
  const first=copy(1),last=copy(126)
  const search=vi.fn().mockResolvedValueOnce({data:{records:[first],total:126}}).mockResolvedValueOnce({data:{records:[last],total:126}}).mockResolvedValue({data:{records:[],total:0}})
  const w=render({mode:'copies',searchMethod:search});await flushPromises();const s=(w.vm as any).$.setupState
  await s.load([1]);await w.setProps({modelValue:w.emitted('update:modelValue')!.at(-1)![0]})
  await s.changePage(7);expect(search).toHaveBeenLastCalledWith({pageNum:7,pageSize:20,keyword:undefined})
  await s.load([1,126]);const selected=w.emitted('update:modelValue')!.at(-1)![0] as any[]
  expect(selected.map(row=>row.copyId)).toEqual([1,126]);await w.setProps({modelValue:selected})
  await s.search('不存在');expect(search).toHaveBeenLastCalledWith({pageNum:1,pageSize:20,keyword:'不存在'})
  expect(s.options.map((row:any)=>row.copyId)).toEqual([1,126]);expect(api.copyEngineering).not.toHaveBeenCalled();w.unmount()
 })
 it('默认来源格式保持工艺路线保存字段',async()=>{
  api.copyEngineering.mockResolvedValue({data:{copyId:1,copyNo:'CP1',filmId:9,film:{filmNo:'F9'},filmVersionId:90,filmVersionNo:3,styles:[{styleId:11,styleNo:'ST11'}]}})
  const w=render();await flushPromises();await (w.vm as any).$.setupState.load([1])
  expect(w.emitted('update:modelValue')!.at(-1)![0]).toEqual([expect.objectContaining({model:'FILM',copyId:1,filmId:9,filmVersionId:90,filmVersionNo:3,versionNo:'V3',styles:[{styleId:11,styleNo:'ST11'}]})]);w.unmount()
 })
 it('迟到搜索不覆盖当前页，失败保留选中项且可以重试',async()=>{
  let finish!:(value:any)=>void
  const provider=vi.fn().mockResolvedValueOnce({data:{records:[],total:0}}).mockImplementationOnce(()=>new Promise(resolve=>finish=resolve)).mockResolvedValueOnce({data:{records:[copy(126)],total:1}}).mockRejectedValueOnce(new Error('断线')).mockResolvedValue({data:{records:[copy(126)],total:1}})
  const w=render({mode:'copies',modelValue:[copy(1)],searchMethod:provider});await flushPromises();const s=(w.vm as any).$.setupState
  const old=s.search('旧');await s.search('新');finish({data:{records:[copy(99)],total:99}});await old
  expect(s.total).toBe(1);expect(s.options.map((row:any)=>row.copyId)).toEqual([1,126])
  await s.search('失败');expect(s.error).toBe('断线');expect(s.options.map((row:any)=>row.copyId)).toEqual([1])
  await s.changePage(1);expect(s.error).toBe('');expect(s.total).toBe(1);w.unmount()
 })
 it('制版带入档案只作为初始筛选，清空关键词可分页浏览全部片',async()=>{
  const provider=vi.fn().mockResolvedValue({data:{records:[],total:0}})
  const w=render({mode:'copies',filmNo:'FILM9',collapseTags:true,searchMethod:provider});await flushPromises()
  expect(provider).toHaveBeenLastCalledWith({keyword:'FILM9',pageNum:1,pageSize:20})
  await (w.vm as any).$.setupState.search('');expect(provider).toHaveBeenLastCalledWith({keyword:undefined,pageNum:1,pageSize:20});w.unmount()
 })

})
