import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import Dialog from '../index.vue'
import { productionOperations } from '../registry'
vi.mock('@/utils/request', () => ({ default: vi.fn(async () => ({ data: [] })) }))
vi.mock('@/router', () => ({ default: { push: vi.fn() } }))
vi.mock('@/store/modules/user', () => ({ useUserStore: () => ({ userId: 7 }) }))
vi.mock('@/api/system/event-config', () => ({ eventConfigApi: { list: async () => ({ data: [] }) } }))
vi.mock('@/api/system/role', () => ({ roleApi: { list: async () => ({ data: [] }) } }))
vi.mock('@/components/attachment/AttachmentCenter.vue', () => ({ default: defineComponent({
 name: 'EvidenceStub', emits: ['uploaded', 'bound'], setup(_, { expose }) {
  expose({ uploading: false, getPendingEntries: () => [] }); return () => h('div', { class: 'evidence-stub' }, '附件列表')
 }
}) }))
const wrappers: any[] = []
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.clearAllMocks() })
function setup(operation: any = productionOperations.find(op => op.key === 'production.start'), disabled = false) {
 const api = vi.fn(async () => ({}))
 const w = mount(Dialog, { attachTo: document.body, props: { modelValue: true, operation: { ...operation, api }, bizId: 1, currentStatus: 4, statusTextMap: { 4: '已排程', 6: '进行中' }, confirmDisabled: disabled }, global: { stubs: {
 ElDialog: { name: 'ElDialog', props: ['width'], template: '<section><slot/><slot name="footer"/></section>' },
 ElButton: { props: ['disabled'], template: '<button :disabled="disabled"><slot/></button>' },
 ElTag: { template: '<span><slot/></span>' }, ElForm: { template: '<div><slot/></div>' }, ElFormItem: { template: '<div><slot/></div>' },
 ElInput: true, ElAlert: true, ElIcon: true,
 } } }); wrappers.push(w); return { w, api }
}
it('开工宽820px且附件默认折叠，展开收起不丢上传，确认透传备注和证据', async () => {
 const { w, api } = setup(undefined, true); await flushPromises()
 expect(w.findComponent({ name: 'ElDialog' }).props('width')).toBe('820px')
 expect(w.text()).toContain('已排程'); expect(w.text()).toContain('确认开工')
 expect(w.find('.evidence-stub').isVisible()).toBe(false)
 const evidence = w.findComponent({ name: 'EvidenceStub' })
 await w.findAll('button').find(b => b.text().includes('添加开工附件'))!.trigger('click')
 expect(w.find('.evidence-stub').isVisible()).toBe(true)
 evidence.vm.$emit('uploaded', { attachmentId: 3 }); evidence.vm.$emit('bound', { refId: 7 })
 await w.findAll('button').find(b => b.text().includes('收起开工附件'))!.trigger('click')
 expect((w.findComponent({ name: 'EvidenceStub' }).vm as any).$.uid).toBe((evidence.vm as any).$.uid)
 await w.findAll('button').at(-1)!.trigger('click'); expect(api).not.toHaveBeenCalled()
 await w.setProps({ confirmDisabled: false }); (w.vm as any).$.setupState.formValues.remark = '备注'
 await w.findAll('button').at(-1)!.trigger('click'); await flushPromises()
 expect(api.mock.calls[0][0]).toMatchObject({ values: { remark: '备注' }, attachmentIds: [3], attachmentRefIds: [7] })
 await w.setProps({ modelValue: false }); await w.setProps({ modelValue: true })
 expect(w.find('.evidence-stub').isVisible()).toBe(false)
})
it('普通操作保留1200px和展开的证据区', async () => {
 const { w } = setup({ key: 'other', name: '操作', bizType: 'production', evidence: true, fromStatus: [], events: [] })
 await flushPromises(); expect(w.findComponent({ name: 'ElDialog' }).props('width')).toBe('1200px')
 expect(w.find('.evidence-stub').isVisible()).toBe(true)
})
