import {afterEach,beforeEach,describe,it,expect,vi} from 'vitest'
import {shallowMount,mount,flushPromises} from '@vue/test-utils'
import ElementPlus from 'element-plus'
import Editor from '../../order/components/PurchaseProcessingEditor.vue'
import Summary from '../../order/components/PurchaseProcessingSummary.vue'
import Print from '../../order/components/PurchaseItemsPrintTable.vue'
import Receive from '../PurchaseProcessingReceive.vue'
const api=vi.hoisted(()=>({plan:vi.fn(),history:vi.fn(),receipt:vi.fn()}))
vi.mock('@/utils/request',()=>({default:{get:vi.fn(),post:vi.fn()}}))
vi.mock('@/api/purchase/orderEntry',async original=>({...await original<typeof import('@/api/purchase/orderEntry')>(),previewProcessingPlan:api.plan,getProcessingHistory:api.history,previewProcessingReceipt:api.receipt}))
vi.mock('@/api/inventory/material',()=>({materialApi:{search:vi.fn().mockResolvedValue({data:{records:[]}})}}))
const plan={groups:[{groupId:'g1',name:'母卷1',motherRolls:1,slits:[{widthMm:285,rolls:2},{widthMm:315,rolls:1},{widthMm:335,rolls:1}],outputs:[{outputId:'p1',materialId:501,materialCode:'CUT-285',materialName:'EBA180切片',unit:'PCS',widthMm:285,lengthMm:315,quantity:985},{outputId:'r1',materialId:502,materialCode:'ROLL-335',materialName:'EBA180余卷',unit:'ROLL',widthMm:335,rollLengthM:100,quantity:1}]}]}
const snapshot=JSON.stringify(plan)
const item={materialId:354,materialCode:'RM000350',materialName:'EBA180',unit:'㎡',purchaseUnit:'ROLL',priceUnit:'㎡',purchaseQuantity:3,quantity:366,unitPrice:85,taxRate:13,priceTaxInclusive:true,quotedAmount:31110,amount:27530.97,rollWidthMm:1220,rollLengthM:100,processingPlan:snapshot}
const wrappers:any[]=[]
function wrap(component:any,props:any){const w=shallowMount(component,{props});wrappers.push(w);return{w,s:(w.vm as any).$?.setupState}}
beforeEach(()=>{vi.clearAllMocks();api.history.mockResolvedValue({data:{processingPlan:snapshot,receipts:[]}});api.plan.mockResolvedValue({data:{...item,processingPlan:snapshot}});api.receipt.mockResolvedValue({data:{receivedQuantity:44.8875,items:[{materialCode:'CUT-285',quantity:500,unit:'PCS',amount:3376.82}]}})})
afterEach(()=>wrappers.splice(0).forEach(w=>w.unmount()))
describe('母卷加工要求和实际收货',()=>{
 it('只读方案显示所属母卷、分切及切片余卷，打印保留同一快照与含税金额',()=>{const w=mount(Summary,{props:{modelValue:snapshot}});wrappers.push(w);expect(w.text()).toContain('母卷1');expect(w.text()).toContain('985片');expect(w.text()).toContain('余卷交回');const p=mount(Print,{props:{items:[item]}});wrappers.push(p);expect(p.text()).toContain('31110.00');expect(p.text()).toContain('含税');expect(p.text()).toContain('母卷1');expect(p.text()).not.toContain('27530.97')})
 it('编辑在独立草稿中进行，取消不写回采购行',()=>{const {w,s}=wrap(Editor,{item,modelValue:snapshot});s.open();s.groups[0].outputs[0].quantity=20;s.visible=false;expect(w.emitted('update:modelValue')).toBeUndefined();expect(JSON.parse(item.processingPlan).groups[0].outputs[0].quantity).toBe(985)})
 it('校核成功只采用服务端规范化方案，不创建订单',async()=>{const {w,s}=wrap(Editor,{item,modelValue:snapshot});s.open();await s.apply();expect(api.plan).toHaveBeenCalledOnce();expect(w.emitted('update:modelValue')?.[0]).toEqual([snapshot]);expect(s.visible).toBe(false)})
 it('校核失败保留加工草稿和错误，不发采用事件',async()=>{api.plan.mockRejectedValue(new Error('分切宽度超母卷'));const {w,s}=wrap(Editor,{item,modelValue:snapshot});s.open();s.groups[0].slits[0].widthMm=2000;await s.apply();expect(s.error).toContain('超母卷');expect(s.groups[0].slits[0].widthMm).toBe(2000);expect(w.emitted('update:modelValue')).toBeUndefined()})
 it('加工收货打开时不默认填满计划，不虚构余卷长度',async()=>{const {s}=wrap(Receive,{itemId:99});await flushPromises();expect(s.inputs[0].outputs.map((o:any)=>o.quantity)).toEqual([0,0]);expect(s.inputs[0].outputs[1].rollLengthM).toBeUndefined();expect(s.hasInput).toBe(false);expect(api.receipt).not.toHaveBeenCalled()})
 it('只提交本次实际交付的规格，覆盖面积采用后端结果',async()=>{const {s}=wrap(Receive,{itemId:99});await flushPromises();s.inputs[0].outputs[0].quantity=500;s.changed();const result=await s.validate();expect(api.receipt).toHaveBeenCalledWith(99,[expect.objectContaining({outputs:[{outputId:'p1',quantity:500,rollLengthM:undefined}]})]);expect(result.receivedQuantity).toBe(44.8875);expect(result.groups[0].outputs).toHaveLength(1)})
 it('校核失败时保留实收供修正重试',async()=>{api.receipt.mockRejectedValue(new Error('超过计划未收'));const {s}=wrap(Receive,{itemId:99});await flushPromises();s.inputs[0].outputs[0].quantity=1000;s.changed();await expect(s.validate()).rejects.toThrow();expect(s.inputs[0].outputs[0].quantity).toBe(1000);expect(s.error).toContain('超过计划未收');expect(s.preview).toBeUndefined()})
 it('切换采购行后，迟到的试算不能显示为新行结果',async()=>{let done!:(r:any)=>void;api.receipt.mockReturnValueOnce(new Promise(r=>{done=r}));const {w,s}=wrap(Receive,{itemId:99});await flushPromises();s.inputs[0].outputs[0].quantity=500;s.changed();const old=s.validate();await w.setProps({itemId:100});await flushPromises();done({data:{receivedQuantity:999,items:[]}});await old;expect(s.preview).toBeUndefined();expect(s.inputs[0].outputs[0].quantity).toBe(0)})
 it('数量在失焦之前改变，也会使旧试算结果失效',async()=>{let done!:(r:any)=>void;api.receipt.mockReturnValueOnce(new Promise(r=>{done=r}));const {s}=wrap(Receive,{itemId:99});await flushPromises();s.inputs[0].outputs[0].quantity=500;s.changed();const old=s.validate();s.inputs[0].outputs[0].quantity=501;done({data:{receivedQuantity:999,items:[]}});await old;expect(s.preview).toBeUndefined()})
 it('米制母卷收货按米显示折合数量',async()=>{api.receipt.mockResolvedValueOnce({data:{receivedQuantity:300,items:[]}});const {w,s}=wrap(Receive,{itemId:99,baseUnit:'M'});await flushPromises();s.inputs[0].outputs[0].quantity=500;s.changed();await s.validate();await flushPromises();expect(w.text()).toContain('本次折合母卷 300米')})
  it('卷节点只有一个每卷长度输入，本行多卷共用同长；切片行不显示长度',async()=>{
    const custom={groups:[{groupId:'g1',name:'母卷1',motherRolls:1,slits:[],outputs:[
      {outputId:'p1',materialId:501,materialCode:'CUT-285',materialName:'切片',unit:'PCS',widthMm:285,lengthMm:315,quantity:5},
      {outputId:'r1',materialId:502,materialCode:'ROLL-100',materialName:'余卷',unit:'ROLL',widthMm:100,rollLengthM:100,quantity:2}
    ]}]}
    api.history.mockResolvedValue({data:{processingPlan:JSON.stringify(custom),receipts:[]}})
    const w=mount(Receive,{props:{itemId:99},global:{plugins:[ElementPlus]}})
    wrappers.push(w)
    await flushPromises()
    expect(w.text()).toContain('每卷长度(m)（本行各卷同长）')
    expect(w.text()).toContain('本行 2 卷共用该长度')
    expect(w.findAll('input[aria-label="余卷实际长度"]')).toHaveLength(1)
  })
  it('交付与报废节点行内显示计划/已确认/本次最多可填，超量时标红并显示差额',async()=>{
    const custom={groups:[{groupId:'g1',name:'母卷1',motherRolls:1,slits:[],outputs:[
      {outputId:'p1',materialId:501,materialCode:'CUT-285',materialName:'切片',unit:'PCS',widthMm:285,lengthMm:315,quantity:10},
      {outputId:'r1',materialId:502,materialCode:'ROLL-100',materialName:'余卷',unit:'ROLL',widthMm:100,rollLengthM:100,quantity:2},
      {outputId:'s1',materialId:null,materialCode:null,materialName:'',unit:'PCS',widthMm:285,lengthMm:315,quantity:5,delivery:'SCRAP',disposalReason:'不用'}
    ]}]}
    api.history.mockResolvedValue({data:{processingPlan:JSON.stringify(custom),receipts:[
      {groupId:'g1',outputId:'p1',quantity:4,settledArea:0},
      {groupId:'g1',outputId:'r1',quantity:1,settledArea:0},
      {groupId:'g1',outputId:'s1',quantity:2,settledArea:0}
    ]}})
    const w=mount(Receive,{props:{itemId:99},global:{plugins:[ElementPlus]}})
    wrappers.push(w)
    await flushPromises()
    expect(w.text()).toContain('计划 / 已确认 / 本次最多可填')
    expect(w.text()).toContain('10 / 4 / 6 片')
    expect(w.text()).toContain('2 / 1 / 1 卷')
    expect(w.text()).toContain('5 / 2 / 3 片')
    const s=(w.vm as any).$?.setupState
    s.inputs[0].outputs[0].quantity=7
    s.inputs[0].outputs[1].quantity=3
    s.inputs[0].outputs[2].quantity=4
    await flushPromises()
    expect(w.findAll('.over-limit')).toHaveLength(3)
    expect(w.findAll('tr.over-row')).toHaveLength(3)
    const hints=w.findAll('.over-hint').map(x=>x.text())
    expect(hints).toContain('超出本次最多可填 1 片')
    expect(hints).toContain('超出本次最多可填 2 卷')
    expect(hints).toContain('超出本次最多可填 1 片')
    expect(w.text()).toContain('含报废节点，报废面积由系统按报废数量计算，无需手工填写加工损耗')
    expect(w.find('input[aria-label="加工损耗面积"]').exists()).toBe(false)
  })
  it('无报废节点时显示手工损耗输入及条件说明',async()=>{
    const w=mount(Receive,{props:{itemId:99},global:{plugins:[ElementPlus]}})
    wrappers.push(w)
    await flushPromises()
    expect(w.text()).toContain('无报废节点时填写加工损耗及原因')
    expect(w.text()).not.toContain('含报废节点')
    expect(w.find('input[aria-label="加工损耗面积"]').exists()).toBe(true)
  })
})
