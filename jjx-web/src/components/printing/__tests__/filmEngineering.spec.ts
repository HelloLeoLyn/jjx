import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import FilmBindingSelector from '../FilmBindingSelector.vue'
import FilmPlateSelector from '../FilmPlateSelector.vue'
import FilmCopySelector from '../FilmCopySelector.vue'
import { selectPlateStyles } from '../printStyles'
const api=vi.hoisted(()=>({ films:vi.fn(),filmDetail:vi.fn(),filmPlates:vi.fn(),copies:vi.fn(),copyEngineering:vi.fn() }))
vi.mock('@/api/product/film',()=>({filmModelApi:api}))
const wrappers:ReturnType<typeof mount>[]=[]
const state=(w:ReturnType<typeof mount>)=>(w.vm as any).$.setupState
const film=()=>({filmId:10,filmNo:'FL10',name:'档案',styles:[{styleId:20,styleNo:'ST20',name:'正面',colorNo:'RED',status:'DRAFT'},{styleId:21,styleNo:'ST21',name:'背面',colorNo:'BLUE',status:'DISABLED'}]})
const snapshot=()=>JSON.stringify({model:'FILM',filmId:10,filmNo:'FL10',styles:[{styleId:20,styleNo:'ST20',name:'正面',inkColor:'RED'}]})
beforeEach(()=>{
 vi.clearAllMocks();api.films.mockResolvedValue({data:{records:[film()]}});api.filmDetail.mockResolvedValue({data:film()})
 api.filmPlates.mockResolvedValue({data:[{plateId:40,plateNo:'P40',frameNo:'FR40',mesh:100}]})
 api.copies.mockResolvedValue({data:{records:[]}})
 api.copyEngineering.mockResolvedValue({data:{copyId:30,copyNo:'FC30',filmId:10,film:film(),styles:film().styles}})
})
afterEach(()=>wrappers.splice(0).forEach(w=>w.unmount()))
function render(component:any,props:any={}){const w=mount(component,{props});wrappers.push(w);return w}
describe('档案样式工程绑定',()=>{
 it('选档案生成可用样式集合：草稿可选、停用/作废样式不参与且旧身份清空',async()=>{
  const w=render(FilmBindingSelector);await flushPromises()
  api.filmDetail.mockResolvedValueOnce({data:{...film(),styles:[...film().styles,{styleId:22,styleNo:'ST22',name:'作废',colorNo:'GREEN',status:'VOID'}]}})
  await state(w).chooseFilm(10)
  const patch=w.emitted('change')!.at(-1)![0] as any
  expect(patch.artworkVersionId).toBeNull();expect(patch.filmId).toBe(10)
  const styles=JSON.parse(patch.filmStyleJson).styles
  expect(styles.map((row:any)=>row.styleId)).toEqual([20])
  expect(styles.map((row:any)=>row.styleNo)).not.toContain('ST21')
  expect(styles.map((row:any)=>row.styleNo)).not.toContain('ST22')
  expect(JSON.parse(patch.printRequirements).styles[0]).not.toHaveProperty('versionId')
 })
 it('改样式保留同身份显式空色号和固定要求，清空时不恢复旧版本',async()=>{
  const w=render(FilmBindingSelector,{filmId:10,filmStyleJson:snapshot(),requirements:JSON.stringify({meshMin:100,styles:[{styleId:20,styleNo:'ST20',inkColor:''}]})})
  await flushPromises();const s=state(w);s.selected=[20];s.publish()
  const patch=w.emitted('change')!.at(-1)![0] as any
  expect(JSON.parse(patch.printRequirements)).toMatchObject({meshMin:100,styles:[{styleId:20,inkColor:''}]})
  await s.chooseFilm(null);expect(w.emitted('change')!.at(-1)![0]).toMatchObject({filmId:null,filmStyleJson:null,artworkVersionId:null})
 })
 it('迟到档案响应与候选响应均不能覆盖后一次选择',async()=>{
  const w=render(FilmBindingSelector);await flushPromises();let finish!:(v:any)=>void
  api.filmDetail.mockReturnValueOnce(new Promise(resolve=>{finish=resolve}));const first=state(w).chooseFilm(10)
  api.filmDetail.mockResolvedValueOnce({data:{...film(),filmId:11,filmNo:'FL11'}})
  await state(w).chooseFilm(11);finish({data:film()});await first
  expect((w.emitted('change')!.at(-1)![0] as any).filmId).toBe(11)
 })
 it('旧快照缺状态用接口同 ID 样式补全，快照已有资料优先',async()=>{
    const raw=JSON.stringify({model:'FILM',filmId:10,filmNo:'FL10',styles:[{styleId:21,styleNo:'ST21',name:'快照背面',inkColor:'BLUE'}]})
    const w=render(FilmBindingSelector,{filmId:10,filmStyleJson:raw,disabled:true})
    await flushPromises()
    const rows=state(w).styles as any[]
    expect(rows.find((row:any)=>row.styleId===21)).toMatchObject({styleId:21,name:'快照背面',status:'DISABLED'})
    expect(w.text()).toContain('已停用')
    expect(w.text()).not.toContain('未知')
  })
 it('同 ID 快照已有状态优先于接口资料',async()=>{
    const raw=JSON.stringify({model:'FILM',filmId:10,styles:[{styleId:21,styleNo:'ST21',name:'背面',status:'DRAFT',inkColor:'BLUE'}]})
    const w=render(FilmBindingSelector,{filmId:10,filmStyleJson:raw})
    await flushPromises()
    expect((state(w).styles as any[]).find((row:any)=>row.styleId===21).status).toBe('DRAFT')
  })
 it('独立样式也能按样式快照查询实体网版',async()=>{
    const raw=JSON.stringify({model:'STYLE',styles:[{styleId:20,styleNo:'ST20',name:'正面',inkColor:'RED'}]})
    const w=render(FilmPlateSelector,{filmStyleJson:raw,requirements:'{"meshMin":100}'})
    await flushPromises()
    expect(api.filmPlates).toHaveBeenCalledWith(expect.objectContaining({filmId:0,filmStyleJson:raw}))
    expect((state(w).options as any[]).length).toBe(1)
  })
 it('网版查询只提交当前冻结绑定与要求，切换失败不残留旧候选',async()=>{
  const w=render(FilmPlateSelector,{filmId:10,filmStyleJson:snapshot(),requirements:'{"meshMin":100}'})
  await flushPromises();expect(api.filmPlates).toHaveBeenCalledWith(expect.objectContaining({filmId:10,filmStyleJson:snapshot()}))
  api.filmPlates.mockRejectedValueOnce(new Error('读取失败'))
  await w.setProps({requirements:'{"meshMin":200}'});await flushPromises()
  expect(state(w).options).toEqual([]);expect(w.text()).toContain('读取失败')
 })
 it('实体片选择按copyId去重并按实际覆盖回显，失败保留原选择',async()=>{
  const w=render(FilmCopySelector,{modelValue:[]});await flushPromises()
  await state(w).load([30]);const sources=w.emitted('update:modelValue')!.at(-1)![0] as any[]
  expect(sources[0]).toMatchObject({model:'FILM',copyId:30,filmId:10,styleNos:['ST20','ST21']})
  await w.setProps({modelValue:sources});api.copyEngineering.mockRejectedValueOnce(new Error('覆盖读取失败'))
  await state(w).load([30,31]);expect(state(w).selected).toEqual([30])
  expect(w.text()).toContain('覆盖读取失败')
 })
 it('新旧来源身份不混用，同一样式的显式覆盖保留',()=>{
  const raw=selectPlateStyles('{"styles":[{"styleId":20,"styleNo":"ST20","inkColor":""}]}',[{model:'FILM',copyId:30,filmId:10,filmNo:'FL10',styles:[{styleId:20,styleNo:'ST20',name:'正面',inkColor:'RED'}]}])
  expect(JSON.parse(raw).styles).toEqual([{styleId:20,styleNo:'ST20',inkColor:''}])
 })
 it('从齐套缺口进入制版时按档案号筛选底片，切换档案重新查询',async()=>{
  const w=render(FilmCopySelector,{modelValue:[],filmNo:'FL10'});await flushPromises()
  expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({keyword:'FL10'}))
  await w.setProps({filmNo:'FL11'});await flushPromises()
  expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({keyword:'FL11'}))
 })
})
